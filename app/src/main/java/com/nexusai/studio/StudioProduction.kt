package com.nexusai.studio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.Locale

@Serializable
enum class StudioVideoProviderKind(val label: String) {
    LOCAL_FFMPEG("Local FFmpeg (animatic)"),
    GEMINI_OMNI("Gemini Omni Flash"),
}

@Serializable
data class StudioVideoProviderConfig(
    val kind: StudioVideoProviderKind = StudioVideoProviderKind.LOCAL_FFMPEG,
    val model: String = "gemini-omni-1.2-flash",
    val aspectRatio: String = "9:16",
    val resolution: String = "720p",
)

@Serializable
data class StudioResearchReference(
    val id: String,
    val title: String,
    val url: String,
    val snippet: String,
    val query: String,
    val retrievedAtMs: Long,
)

@Serializable
data class StudioStoryboardScene(
    val id: String,
    val index: Int,
    val title: String,
    val script: String,
    val visualPrompt: String,
    val durationMs: Long = 3_000,
    val referenceIds: List<String> = emptyList(),
    val visualReferenceAssetIds: List<String> = emptyList(),
    val characterNotes: String = "",
    val timelineSceneIndex: Int? = null,
)

@Serializable
enum class StudioClipStatus { GENERATED, CONFIGURATION_REQUIRED, FAILED }

@Serializable
data class StudioSceneClipVersion(
    val id: String,
    val sceneId: String,
    val version: Int,
    val provider: StudioVideoProviderKind,
    val status: StudioClipStatus,
    val prompt: String,
    val referenceAssetIds: List<String> = emptyList(),
    val outputAssetId: String? = null,
    val referenceFrameAssetId: String? = null,
    val outputPath: String? = null,
    val error: String? = null,
    val createdAtMs: Long,
)

@Serializable
data class StudioProduction(
    val projectId: String,
    val title: String,
    val script: String = "",
    val researchQuery: String = "",
    val references: List<StudioResearchReference> = emptyList(),
    val scenes: List<StudioStoryboardScene> = emptyList(),
    val versions: List<StudioSceneClipVersion> = emptyList(),
    val updatedAtMs: Long,
)

@Serializable
data class StudioProductionSummary(
    val projectId: String,
    val references: Int,
    val scenes: Int,
    val generatedScenes: Int,
    val failedVersions: Int,
    val provider: StudioVideoProviderKind,
    val providerReady: Boolean,
    val configurationDependency: String,
    val timelineScenes: Int,
)

/** File-backed editable production state kept beside the existing Studio project metadata. */
class StudioProductionStore(private val metadataRoot: File) {
    @Synchronized
    fun read(projectId: String): StudioProduction {
        val file = file(projectId)
        if (file.isFile) return studioJson.decodeFromString(file.readText())
        val projectTitle = metadataRoot.resolve("$projectId.json").takeIf { it.isFile }?.let {
            runCatching { studioJson.decodeFromString<StudioProject>(it.readText()).title }.getOrNull()
        } ?: "Produção Studio"
        return StudioProduction(projectId, projectTitle, updatedAtMs = System.currentTimeMillis())
    }

    @Synchronized
    fun save(production: StudioProduction): StudioProduction {
        val next = production.copy(updatedAtMs = System.currentTimeMillis())
        val target = file(next.projectId)
        target.parentFile?.mkdirs()
        val tmp = File.createTempFile("production-", ".tmp", target.parentFile)
        try {
            tmp.writeText(studioJson.encodeToString(next))
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            tmp.delete()
        }
        return next
    }

    private fun file(projectId: String): File {
        require(Regex("[a-f0-9]{16}").matches(projectId)) { "Projeto inválido." }
        return File(metadataRoot, "production-$projectId.json")
    }
}

/**
 * Research → script/storyboard → per-scene clip generation → editable timeline.
 * Gemini Omni is a real provider; the local FFmpeg provider produces a real animatic MP4 and is explicitly not AI video.
 */
class StudioProductionCenter(
    private val projects: StudioWorkspace,
    metadataRoot: File,
    private val http: OkHttpClient,
    private val execute: suspend (List<String>, File) -> StudioCommandResult,
    private val geminiKey: suspend () -> String?,
    private val geminiBaseUrl: String = "https://generativelanguage.googleapis.com",
) {
    private val store = StudioProductionStore(metadataRoot)
    private val configFile = File(metadataRoot, "studio-video-provider.json")

    fun providerConfig(): StudioVideoProviderConfig =
        configFile.takeIf { it.isFile }?.let { runCatching { studioJson.decodeFromString<StudioVideoProviderConfig>(it.readText()) }.getOrNull() }
            ?: StudioVideoProviderConfig()

    fun saveProviderConfig(config: StudioVideoProviderConfig): StudioVideoProviderConfig {
        require(config.aspectRatio in setOf("9:16", "16:9", "1:1")) { "Proporção de vídeo inválida." }
        require(config.resolution in setOf("360p", "720p", "1080p", "4k")) { "Resolução Gemini inválida." }
        require(config.model.isNotBlank() && config.model.length <= 100) { "Modelo de vídeo inválido." }
        configFile.parentFile?.mkdirs()
        configFile.writeText(studioJson.encodeToString(config))
        return config
    }

    suspend fun production(projectId: String): StudioProduction = store.read(projectId)

    suspend fun research(projectId: String, query: String, limit: Int = 6): StudioProduction = withContext(Dispatchers.IO) {
        require(query.isNotBlank() && query.length <= 300) { "Informe uma pesquisa de até 300 caracteres." }
        val current = store.read(projectId)
        val found = searchWeb(query.trim(), limit.coerceIn(1, 8))
        require(found.isNotEmpty()) { "A pesquisa web não retornou fontes utilizáveis." }
        val merged = (found + current.references).distinctBy { it.url }.take(24)
        store.save(current.copy(researchQuery = query.trim(), references = merged))
    }


    /** Adds a vetted/manual source when the user or agent already knows the exact reference URL. */
    suspend fun addReference(projectId: String, title: String, url: String, snippet: String): StudioProduction {
        require(title.isNotBlank() && title.length <= 160) { "Título da fonte inválido." }
        require(url.startsWith("https://") || url.startsWith("http://")) { "A fonte precisa de uma URL http(s)." }
        val current = store.read(projectId)
        val reference = StudioResearchReference(StudioWorkspace.newId(), title.trim(), url.trim(),
            snippet.trim().take(500), "manual", System.currentTimeMillis())
        return store.save(current.copy(references = (listOf(reference) + current.references).distinctBy { it.url }.take(24)))
    }

    suspend fun storyboard(projectId: String, script: String, defaultDurationMs: Long = 3_000): StudioProduction {
        require(script.isNotBlank() && script.length <= 12_000) { "Informe um roteiro de até 12 mil caracteres." }
        val current = store.read(projectId)
        val scenes = parseStoryboard(script, defaultDurationMs, current.references.map { it.id })
        require(scenes.isNotEmpty()) { "O roteiro não produziu nenhuma cena." }
        return store.save(current.copy(script = script, scenes = scenes))
    }

    suspend fun updateScene(
        projectId: String,
        sceneId: String,
        title: String? = null,
        script: String? = null,
        visualPrompt: String? = null,
        durationMs: Long? = null,
        visualReferenceAssetIds: List<String>? = null,
    ): StudioProduction {
        val current = store.read(projectId)
        val scene = current.scenes.firstOrNull { it.id == sceneId } ?: error("Cena do storyboard não encontrada.")
        val nextDuration = durationMs ?: scene.durationMs
        require(nextDuration in 1_000..15_000) { "Cada clipe deve ter entre 1 e 15 segundos." }
        val updated = scene.copy(
            title = title?.take(90)?.ifBlank { scene.title } ?: scene.title,
            script = script?.take(1_500)?.ifBlank { scene.script } ?: scene.script,
            visualPrompt = visualPrompt?.take(2_500)?.ifBlank { scene.visualPrompt } ?: scene.visualPrompt,
            durationMs = nextDuration,
            visualReferenceAssetIds = visualReferenceAssetIds?.distinct()?.take(6) ?: scene.visualReferenceAssetIds,
        )
        return store.save(current.copy(scenes = current.scenes.map { if (it.id == sceneId) updated else it }))
    }

    suspend fun generateClip(projectId: String, sceneId: String): StudioSceneClipVersion {
        val production = store.read(projectId)
        val scene = production.scenes.firstOrNull { it.id == sceneId } ?: error("Cena do storyboard não encontrada.")
        val project = projects.get(projectId)
        val config = providerConfig()
        val versionNumber = production.versions.filter { it.sceneId == sceneId }.maxOfOrNull { it.version }?.plus(1) ?: 1
        val inherited = production.versions
            .filter { it.status == StudioClipStatus.GENERATED && it.sceneId != sceneId }
            .sortedBy { it.createdAtMs }
            .mapNotNull { it.referenceFrameAssetId }
            .takeLast(2)
        val referenceAssets = (scene.visualReferenceAssetIds + inherited).distinct().take(6)
        val prompt = buildPrompt(production, scene, referenceAssets.isNotEmpty())
        val versionId = StudioWorkspace.newId()
        val dir = projects.directory(projectId)
        check(dir.mkdirs() || dir.isDirectory) { "Autorize o acesso à pasta Downloads/NEXUS-Studio." }
        val output = File(dir, "scene-${scene.index + 1}-v$versionNumber-${versionId.take(6)}.mp4")

        val generated = try {
            when (config.kind) {
                StudioVideoProviderKind.LOCAL_FFMPEG -> generateLocalClip(output, scene, project.timeline.format)
                StudioVideoProviderKind.GEMINI_OMNI -> generateGeminiClip(output, prompt, referenceAssets, project, config, scene.durationMs)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failed = StudioSceneClipVersion(versionId, sceneId, versionNumber, config.kind,
                if (e.message?.contains("GEMINI_KEY_MISSING") == true) StudioClipStatus.CONFIGURATION_REQUIRED else StudioClipStatus.FAILED,
                prompt, referenceAssets, error = e.message?.replace("GEMINI_KEY_MISSING", "Configure a chave Gemini nas conexões de IA")?.take(500),
                createdAtMs = System.currentTimeMillis())
            store.save(production.copy(versions = production.versions + failed))
            return failed
        }

        var latestProject = projects.get(projectId)
        latestProject = projects.importMedia(projectId, output.name) { output.inputStream() }
        val videoAsset = latestProject.media.last()
        val frameAsset = extractReferenceFrame(projectId, output, scene, versionNumber)?.let { frame ->
            val before = latestProject.media.size
            latestProject = projects.importMedia(projectId, frame.name) { frame.inputStream() }
            frame.delete()
            latestProject.media.drop(before).lastOrNull()?.id
        }
        output.delete()
        val storedOutputPath = projects.mediaFile(projectId, videoAsset).absolutePath
        val version = StudioSceneClipVersion(versionId, sceneId, versionNumber, config.kind, StudioClipStatus.GENERATED,
            prompt, referenceAssets, videoAsset.id, frameAsset, storedOutputPath, createdAtMs = System.currentTimeMillis())
        val refreshed = store.read(projectId)
        store.save(refreshed.copy(versions = refreshed.versions + version))
        return version
    }

    suspend fun importClipToTimeline(projectId: String, sceneId: String, versionId: String? = null): StudioProject {
        val production = store.read(projectId)
        val scene = production.scenes.firstOrNull { it.id == sceneId } ?: error("Cena do storyboard não encontrada.")
        val candidates = production.versions.filter { it.sceneId == sceneId && it.status == StudioClipStatus.GENERATED }
        val version = (if (versionId == null) candidates.maxByOrNull { it.version } else candidates.firstOrNull { it.id == versionId })
            ?: error("Nenhuma versão gerada desta cena está disponível.")
        val assetId = version.outputAssetId ?: error("A versão não tem clipe importado.")
        val project = projects.get(projectId)
        require(project.media.any { it.id == assetId && it.kind == StudioMediaKind.VIDEO }) { "O clipe não está na biblioteca do projeto." }
        val replacement = StudioScene(assetId, durationMs = scene.durationMs, keepAudio = true)
        val timeline = scene.timelineSceneIndex?.takeIf { it in project.timeline.scenes.indices }?.let { index ->
            project.timeline.copy(scenes = project.timeline.scenes.toMutableList().apply { set(index, replacement) })
        } ?: project.timeline.copy(scenes = project.timeline.scenes + replacement)
        val updated = projects.update(projectId, project.revision, timeline)
        val newIndex = scene.timelineSceneIndex?.takeIf { it in timeline.scenes.indices } ?: (timeline.scenes.lastIndex)
        store.save(production.copy(scenes = production.scenes.map {
            if (it.id == sceneId) it.copy(timelineSceneIndex = newIndex) else it
        }))
        return updated
    }

    suspend fun summary(projectId: String): StudioProductionSummary {
        val production = store.read(projectId)
        val project = projects.get(projectId)
        val config = providerConfig()
        val keyReady = config.kind == StudioVideoProviderKind.LOCAL_FFMPEG || !geminiKey().isNullOrBlank()
        val generatedScenes = production.scenes.count { scene ->
            production.versions.any { it.sceneId == scene.id && it.status == StudioClipStatus.GENERATED }
        }
        return StudioProductionSummary(projectId, production.references.size, production.scenes.size, generatedScenes,
            production.versions.count { it.status != StudioClipStatus.GENERATED }, config.kind, keyReady,
            when {
                config.kind == StudioVideoProviderKind.LOCAL_FFMPEG -> "Depende de FFmpeg/ffprobe no Termux e acesso à pasta compartilhada."
                keyReady -> "Depende de rede, cota Gemini e FFmpeg para extrair referência/validar."
                else -> "Configure a chave Gemini existente nas conexões de IA; nenhum custo será feito sem confirmação."
            }, project.timeline.scenes.size)
    }

    private fun parseStoryboard(script: String, defaultDurationMs: Long, referenceIds: List<String>): List<StudioStoryboardScene> {
        val lines = script.lines().map { it.trim().trimStart('-', '*', '•').trim() }.filter { it.isNotBlank() }
        val chunks = when {
            lines.size >= 2 -> lines
            else -> script.split(Regex("""(?<=[.!?])\s+""")).map { it.trim() }.filter { it.isNotBlank() }
        }.take(8)
        return chunks.mapIndexed { index, raw ->
            val text = raw.replace(Regex("""^(cena|scene|ato|shot)\s*\d+\s*[:.-]\s*""", RegexOption.IGNORE_CASE), "").trim()
            val title = text.take(70).substringBeforeLast(' ', text.take(70)).ifBlank { "Cena ${index + 1}" }
            val stopWords = setOf("Cena", "Quando", "Enquanto", "Depois", "Então", "Agora", "Antes", "The", "Then", "When", "Meanwhile")
            val characters = Regex("""\b[A-ZÁÉÍÓÚÂÊÔÃÕÇ][\p{L}-]{2,}\b""").findAll(text)
                .map { it.value.trim('-', '.', ',') }
                .filter { it !in stopWords }
                .distinct().take(4).joinToString(" e ")
            val prompt = buildString {
                append("Cinematic original anime-inspired action animatic, scene ").append(index + 1).append(". ")
                append(text).append(' ')
                append("Dynamic camera, dramatic lighting, high-energy supernatural battle, consistent character design, no real actor likeness. ")
                if (characters.isNotBlank()) append("Characters: ").append(characters).append(". ")
                append("Use the supplied reference images only to preserve appearance, clothing, colors and powers across shots.")
            }
            StudioStoryboardScene(StudioWorkspace.newId(), index, title, text, prompt,
                defaultDurationMs.coerceIn(1_000, 15_000), referenceIds.take(6), characterNotes = characters)
        }
    }

    private fun buildPrompt(production: StudioProduction, scene: StudioStoryboardScene, hasVisualReferences: Boolean): String = buildString {
        append(scene.visualPrompt).append('\n')
        if (scene.characterNotes.isNotBlank()) append("Character consistency notes: ").append(scene.characterNotes).append(". ")
        if (hasVisualReferences) append("The input images are continuity references from previous takes; preserve the same faces, hair, clothing, colors and abilities. ")
        val refs = production.references.filter { it.id in scene.referenceIds }.take(4)
        if (refs.isNotEmpty()) {
            append("Narrative/research context, use as factual inspiration only: ")
            append(refs.joinToString(" ") { "${it.title}: ${it.snippet.take(180)}" })
        }
    }.take(3_800)

    private suspend fun generateLocalClip(output: File, scene: StudioStoryboardScene, format: StudioFormat) {
        val durationMs = scene.durationMs.coerceIn(1_000, 15_000)
        val width = format.width
        val height = format.height
        val seed = kotlin.math.abs((scene.title + scene.script).hashCode())
        val colors = listOf("0x111827", "0x1e1b4b", "0x082f49", "0x3b0764", "0x450a0a")
        val color = colors[seed % colors.size]
        val freq = 180 + seed % 340
        val font = listOf(
            "/system/fonts/Roboto-Regular.ttf",
            "/system/fonts/NotoSans-Regular.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
        ).firstOrNull { File(it).isFile }
        val titleSize = (width / 21).coerceAtLeast(20)
        val bodySize = (width / 28).coerceAtLeast(15)
        val titleLimit = ((width - 96) / (titleSize * 0.58)).toInt().coerceIn(18, 34)
        val bodyLimit = ((width - 96) / (bodySize * 0.56)).toInt().coerceIn(24, 42)
        val titleLines = wrapDrawText("Cena ${scene.index + 1}: ${scene.title}", titleLimit).take(2)
        val bodyLines = wrapDrawText(scene.script.take(150), bodyLimit).take(3)
        val filters = buildString {
            append("fps=").append(format.fps).append(",noise=alls=7:allf=t,format=yuv420p")
            append(",drawbox=x=0:y=0:w=iw:h=ih:color=black@0.18:t=fill")
            append(",drawbox=x=36:y=36:w=iw-72:h=4:color=cyan@0.8:t=fill")
            if (font != null) {
                titleLines.forEachIndexed { index, line ->
                    append(",drawtext=fontfile='").append(font).append("':text='").append(drawTextEscape(line))
                        .append("':x=48:y=h*0.14+").append(index * (titleSize + 7))
                        .append(":fontsize=").append(titleSize)
                        .append(":fontcolor=white:borderw=3:bordercolor=black@0.75")
                }
                bodyLines.forEachIndexed { index, line ->
                    append(",drawtext=fontfile='").append(font).append("':text='").append(drawTextEscape(line))
                        .append("':x=48:y=h*0.69+").append(index * (bodySize + 7))
                        .append(":fontsize=").append(bodySize)
                        .append(":fontcolor=0xA5F3FC:borderw=2:bordercolor=black@0.8")
                }
            }
        }
        val result = execute(listOf("ffmpeg", "-hide_banner", "-nostdin", "-v", "error", "-y",
            "-f", "lavfi", "-i", "gradients=size=${width}x${height}:c0=$color:c1=0x020617:speed=0.025:duration=${durationMs / 1000.0}",
            "-f", "lavfi", "-i", "sine=frequency=$freq:duration=${durationMs / 1000.0}",
            "-vf", filters, "-c:v", "libx264", "-preset", "veryfast", "-crf", "25", "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-shortest", output.absolutePath), output.parentFile ?: File("."))
        check(result.exit == 0 && output.isFile && output.length() > 1_000) {
            "FFmpeg não gerou o clipe local (${result.exit}): ${result.stderr.takeLast(350)}"
        }
    }

    private suspend fun generateGeminiClip(
        output: File,
        prompt: String,
        referenceAssetIds: List<String>,
        project: StudioProject,
        config: StudioVideoProviderConfig,
        durationMs: Long,
    ) = withContext(Dispatchers.IO) {
        val key = geminiKey()?.takeIf { it.isNotBlank() } ?: error("GEMINI_KEY_MISSING")
        val assets = project.media.associateBy { it.id }
        val input = buildJsonArray {
            referenceAssetIds.mapNotNull { assets[it] }.filter { it.kind == StudioMediaKind.IMAGE }.take(6).forEach { asset ->
                val file = projects.mediaFile(project.id, asset)
                if (file.isFile && file.length() <= 8L * 1024 * 1024) {
                    addJsonObject {
                        put("type", "image")
                        put("data", Base64.getEncoder().encodeToString(file.readBytes()))
                        put("mime_type", if (asset.extension in setOf("jpg", "jpeg")) "image/jpeg" else "image/png")
                    }
                }
            }
            addJsonObject {
                put("type", "text")
                put("text", prompt)
            }
        }
        val body = buildJsonObject {
            put("model", config.model)
            put("input", input)
            put("response_format", buildJsonObject {
                put("type", "video")
                put("duration", "${(durationMs / 1000).coerceIn(3, 15)}s")
                put("aspect_ratio", config.aspectRatio)
                put("resolution", config.resolution)
            })
        }
        val request = Request.Builder()
            .url(geminiBaseUrl.trimEnd('/') + "/v1beta/interactions?key=" + URLEncoder.encode(key, "UTF-8"))
            .post(studioJson.encodeToString(body).toRequestBody("application/json".toMediaType()))
            .build()
        http.newBuilder().callTimeout(600, java.util.concurrent.TimeUnit.SECONDS).readTimeout(600, java.util.concurrent.TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            check(response.isSuccessful) { "Gemini Omni falhou (${response.code}): ${text.take(500)}" }
            val root = studioJson.parseToJsonElement(text) as? JsonObject ?: error("Resposta Gemini inválida.")
            val encoded = findVideoBase64(root) ?: error("A resposta Gemini não trouxe vídeo MP4 utilizável.")
            val bytes = Base64.getDecoder().decode(encoded)
            check(bytes.size > 1_000) { "O vídeo Gemini retornou vazio." }
            output.writeBytes(bytes)
        }
    }

    private fun findVideoBase64(root: JsonObject): String? {
        val steps = root["steps"] as? JsonArray ?: return null
        for (step in steps.reversed()) {
            val obj = step as? JsonObject ?: continue
            if ((obj["type"] as? JsonPrimitive)?.contentOrNull != "model_output") continue
            val content = obj["content"] as? JsonArray ?: continue
            for (part in content) {
                val item = part as? JsonObject ?: continue
                if ((item["type"] as? JsonPrimitive)?.contentOrNull == "video") {
                    val data = (item["data"] as? JsonPrimitive)?.contentOrNull
                    if (!data.isNullOrBlank()) return data
                }
            }
        }
        return null
    }

    private suspend fun extractReferenceFrame(projectId: String, video: File, scene: StudioStoryboardScene, version: Int): File? {
        val frame = File(video.parentFile, "referencia-cena-${scene.index + 1}-v$version.png")
        val result = execute(listOf("ffmpeg", "-hide_banner", "-nostdin", "-v", "error", "-y",
            "-ss", "0.5", "-i", video.absolutePath, "-frames:v", "1", "-threads", "1", frame.absolutePath), video.parentFile ?: File("."))
        return if (result.exit == 0 && frame.isFile && frame.length() > 100) frame else null
    }

    private suspend fun searchWeb(query: String, limit: Int): List<StudioResearchReference> {
        val bing = searchBingRss(query, limit)
        if (bing.isNotEmpty()) return bing
        val url = "https://html.duckduckgo.com/html/?q=" + URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder().url(url).header("User-Agent", "NEXUS-AI-Studio/5.6").build()
        val html = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use ""
            response.body?.string().orEmpty()
        }
        val results = if (html.isBlank()) emptyList() else parseDuckDuckGo(html, query, limit)
        return results.ifEmpty { searchWikipedia(query, limit) }
    }

    private suspend fun searchBingRss(query: String, limit: Int): List<StudioResearchReference> {
        val url = "https://www.bing.com/search?q=" + URLEncoder.encode(query, "UTF-8") + "&format=rss"
        val request = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 NEXUS-AI-Studio").build()
        return try {
            val response = http.newCall(request).execute()
            try {
                if (!response.isSuccessful) return emptyList()
                val xml = response.body?.string().orEmpty()
                val found = mutableListOf<StudioResearchReference>()
                for (item in Regex("""<item>(.*?)</item>""", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
                    val body = item.groupValues[1]
                    fun tag(name: String): String {
                        val match = Regex("""<$name>(.*?)</$name>""", RegexOption.DOT_MATCHES_ALL).find(body)
                        return match?.groupValues?.get(1)?.let {
                            htmlDecode(it.replace("<![CDATA[", "").replace("]]>", "")).trim()
                        }.orEmpty()
                    }
                    val title = tag("title")
                    val link = tag("link")
                    if (title.isNotBlank() && link.startsWith("http")) {
                        found += StudioResearchReference(
                            StudioWorkspace.newId(), title.take(160), link,
                            tag("description").replace(Regex("<[^>]+>"), "").take(500),
                            query, System.currentTimeMillis())
                    }
                }
                found.distinctBy { it.url }.take(limit)
            } finally {
                response.close()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList<StudioResearchReference>()
        }
    }

    internal fun parseDuckDuckGo(html: String, query: String, limit: Int): List<StudioResearchReference> {
        val blocks = Regex("""<div class="result results_links[^>]*>(.*?)</div>\s*</div>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(html).map { it.groupValues[1] }.toList()
        val items = blocks.ifEmpty {
            Regex("""<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(html).map { it.value }.toList()
        }
        return items.mapNotNull { block ->
            val link = Regex("""<a[^>]+class="result__a"[^>]+href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL).find(block)
                ?: Regex("""href="([^"]+)"[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL).find(block) ?: return@mapNotNull null
            val rawUrl = htmlDecode(link.groupValues[1])
            val resolved = if ("uddg=" in rawUrl) {
                runCatching { URLDecoder.decode(rawUrl.substringAfter("uddg=").substringBefore('&'), "UTF-8") }.getOrNull()
            } else rawUrl
            val url = resolved?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return@mapNotNull null
            val title = htmlDecode(link.groupValues[2].replace(Regex("<[^>]+>"), "")).trim()
            val snippet = Regex("""class="result__snippet"[^>]*>(.*?)</a>|class="result__snippet"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
                .find(block)?.let { htmlDecode((it.groupValues[1].ifBlank { it.groupValues[2] }).replace(Regex("<[^>]+>"), "")).trim() }.orEmpty()
            if (title.isBlank()) null else StudioResearchReference(StudioWorkspace.newId(), title.take(160), url, snippet.take(500), query, System.currentTimeMillis())
        }.distinctBy { it.url }.take(limit)
    }

    private suspend fun searchWikipedia(query: String, limit: Int): List<StudioResearchReference> {
        val url = "https://en.wikipedia.org/w/rest.php/v1/search/page?q=" + URLEncoder.encode(query, "UTF-8") + "&limit=$limit"
        val request = Request.Builder().url(url).header("User-Agent", "NEXUS-AI-Studio/5.6").build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use emptyList()
            val root = studioJson.parseToJsonElement(response.body?.string().orEmpty()) as? JsonObject ?: return@use emptyList()
            (root["pages"] as? JsonArray).orEmpty().mapNotNull { page ->
                val obj = page as? JsonObject ?: return@mapNotNull null
                val title = obj.text("title") ?: return@mapNotNull null
                val key = obj.text("key") ?: title.replace(' ', '_')
                StudioResearchReference(StudioWorkspace.newId(), title,
                    "https://en.wikipedia.org/wiki/$key", htmlDecode(obj.text("excerpt").orEmpty().replace(Regex("<[^>]+>"), "")).take(500),
                    query, System.currentTimeMillis())
            }
        }
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun htmlDecode(value: String): String = value
        .replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace(Regex("""\s+"""), " ")

    private fun wrapDrawText(text: String, limit: Int): List<String> {
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in text.split(Regex("\\s+")).filter { it.isNotBlank() }) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (candidate.length <= limit) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines += current.toString()
                current = StringBuilder(word.take(limit))
            }
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines.ifEmpty { listOf(text.take(limit)) }
    }

    private fun drawTextEscape(value: String): String = value
        .replace("\\", "\\\\")
        .replace(":", "\\:")
        .replace("'", "\\'")
        .replace("%", "\\%")
        .replace(",", "\\,")
        .replace("[", "\\[").replace("]", "\\]")
        .replace(";", "\\;")
        .replace("\n", " ")
        .take(160)
}

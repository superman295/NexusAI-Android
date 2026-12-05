package com.nexusai.studio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.roundToLong

internal data class StudioCommandResult(val exit: Int, val stdout: String, val stderr: String)

data class StudioRenderProgress(val projectId: String, val completed: Int, val total: Int, val detail: String)

/** Cancellable FFmpeg stages. A complete, compatible scene is reusable across timeline revisions. */
class StudioRenderer internal constructor(
    private val workspace: StudioWorkspace,
    private val execute: suspend (List<String>, File) -> StudioCommandResult,
) {
    private val renderLock = Mutex()
    @Volatile private var active: Pair<String, Job>? = null
    private val _progress = MutableStateFlow<StudioRenderProgress?>(null)
    val progress = _progress.asStateFlow()

    fun cancel(projectId: String): Boolean {
        val job = active?.takeIf { it.first == projectId }?.second ?: return false
        job.cancel()
        return true
    }

    suspend fun render(id: String): StudioExport = process(id) { export(workspace.get(id)) }

    suspend fun analyze(id: String, assetId: String): StudioMediaAnalysis = process(id) {
        val project = workspace.get(id)
        val asset = project.media.firstOrNull { it.id == assetId } ?: error("Mídia fora deste projeto.")
        require(asset.kind != StudioMediaKind.IMAGE) { "Escolha vídeo ou áudio para analisar." }
        _progress.value = StudioRenderProgress(id, 0, 2, "Lendo a mídia")
        val dir = workspace.directory(id)
        val file = source(id, asset)
        val info = probe(file, dir)
        val duration = info.durationMs ?: info.video?.durationMs ?: info.audio?.durationMs
            ?: error("Duração da mídia indisponível.")
        val inspected = minOf(duration, 90_000)
        require(inspected > 0) { "Duração da mídia inválida." }
        val video = asset.kind == StudioMediaKind.VIDEO && info.video != null
        val audio = info.audio != null
        require(video || audio) { "A mídia não tem trilha de vídeo ou áudio legível." }

        val marks = File(dir, "cuts-${StudioWorkspace.newId()}.txt")
        try {
            _progress.value = StudioRenderProgress(id, 1, 2, "Detectando mudanças de cena e silêncio")
            val result = command(buildList {
                addAll(listOf("ffmpeg", "-nostdin", "-nostats", "-hide_banner", "-v", "info", "-xerror",
                    "-filter_threads", "1", "-t", seconds(inspected)))
                addAll(mediaInput(file))
                if (video) addAll(listOf("-map", "0:v:0", "-vf",
                    "fps=8,scale=320:-2,select='gt(scene,0.35)',metadata=mode=print:key=lavfi.scene_score:file=${marks.name}"))
                if (audio) addAll(listOf("-map", "0:a:0", "-af", "silencedetect=n=-38dB:d=0.65"))
                addAll(listOf("-f", "null", "-"))
            }, dir)
            val cuts = if (!video || !marks.isFile) emptyList() else marks.useLines { lines ->
                lines.mapNotNull { markerTime.find(it)?.groupValues?.get(1)?.toMillis() }
                    .filter { it > 0 && it < inspected }.distinct().take(80).toList()
            }
            StudioMediaAnalysis(assetId, inspected, duration, cuts, silence(result.stderr, inspected), audio)
        } finally {
            marks.delete()
        }
    }

    private suspend fun <T> process(id: String, action: suspend () -> T): T = withContext(Dispatchers.IO) {
        check(renderLock.tryLock()) { "Já existe um processamento de mídia em andamento." }
        active = id to coroutineContext.job
        try {
            action()
        } finally {
            active = null
            _progress.value = null
            renderLock.unlock()
        }
    }

    private suspend fun export(project: StudioProject): StudioExport {
        val timeline = project.timeline
        val duration = timeline.validate(project.media)
        require(duration > 0) { "Adicione pelo menos uma cena à timeline." }
        val dir = workspace.directory(project.id)
        check(dir.mkdirs() || dir.isDirectory) { "Autorize o acesso à pasta Downloads/NEXUS-Studio." }
        // PCM avoids AAC encoder delay accumulating across short cuts.
        val audioCacheBytes = duration * 192
        check(dir.usableSpace >= StudioWorkspace.MIN_FREE_BYTES + audioCacheBytes) { "Pouco espaço disponível para exportar." }
        val assets = project.media.associateBy { it.id }
        val count = timeline.scenes.size + 2
        _progress.value = StudioRenderProgress(project.id, 0, count, "Verificando FFmpeg e FFprobe")
        command(listOf("ffmpeg", "-version"), dir)
        command(listOf("ffprobe", "-version"), dir)

        val stem = "video-r${project.revision}-${StudioWorkspace.newId()}"
        val temporary = File(dir, "$stem.partial.mp4")
        val final = File(dir, "$stem.mp4")
        val concatList = File(dir, "$stem.concat")
        val subtitle = File(dir, "$stem.srt")
        val usedCheckpoints = mutableSetOf<String>()
        var published = false
        try {
            val scenes = alignScenes(timeline)
            val rendered = scenes.mapIndexed { index, scene ->
                val asset = assets.getValue(scene.assetId)
                val input = source(project.id, asset)
                val cache = checkpoint(dir, input, scene, timeline.format)
                usedCheckpoints.add(cache.name)
                if (!validCheckpoint(cache, dir, scene, timeline.format)) {
                    cache.delete()
                    renderScene(dir, input, asset, scene, timeline.format, cache)
                }
                _progress.value = StudioRenderProgress(project.id, index + 1, count, "Cena ${index + 1}/${timeline.scenes.size} pronta")
                cache
            }
            concatList.writeText(rendered.zip(scenes).joinToString("\n", postfix = "\n") { (clip, scene) ->
                "file '${clip.name}'\nduration ${seconds(scene.durationMs)}"
            })
            val trackFiles = timeline.audio.map { track ->
                val file = source(project.id, assets.getValue(track.assetId))
                val info = probe(file, dir)
                require(info.audio != null && (info.audio.durationMs ?: info.durationMs ?: 0) > track.trimStartMs) {
                    "O início do áudio está fora do arquivo: ${file.name}."
                }
                file
            }
            if (timeline.captions.isNotEmpty()) subtitle.writeText(srt(timeline.captions))
            command(assemble(concatList, trackFiles, timeline, duration, subtitle, temporary), dir)
            _progress.value = StudioRenderProgress(project.id, count - 1, count, "Validando vídeo, áudio e sincronização")
            val warnings = verify(temporary, dir, timeline, duration, timeline.audio.isNotEmpty() ||
                timeline.scenes.any { it.keepAudio && assets[it.assetId]?.kind == StudioMediaKind.VIDEO })
            coroutineContext.ensureActive()
            val result = StudioExport(project.id, project.revision, final.absolutePath, duration,
                timeline.format.width, timeline.format.height, warnings)
            withContext(NonCancellable) {
                Files.move(temporary.toPath(), final.toPath())
                workspace.recordExport(result)
                published = true
            }
            // Stale checkpoints remain useful during an unfinished retry, and are trimmed after a successful export.
            dir.listFiles()?.filter { checkpointName.matches(it.name) && it.name !in usedCheckpoints }?.forEach { it.delete() }
            _progress.value = StudioRenderProgress(project.id, count, count, "MP4 verificado")
            return result
        } finally {
            temporary.delete()
            concatList.delete()
            if (!published) {
                final.delete()
                subtitle.delete()
            }
        }
    }

    private fun alignScenes(timeline: StudioTimeline): List<StudioScene> {
        val fps = timeline.format.fps
        var timelineMs = 0L
        var lastBoundaryMs = 0L
        return timeline.scenes.map { scene ->
            timelineMs += scene.durationMs
            val endFrame = (timelineMs * fps / 1_000.0).roundToLong()
            val boundaryMs = (endFrame * 1_000.0 / fps).roundToLong()
            val aligned = boundaryMs - lastBoundaryMs
            lastBoundaryMs = boundaryMs
            scene.copy(durationMs = aligned, fadeMs = minOf(scene.fadeMs, (aligned / 2).toInt()))
        }
    }

    private fun source(id: String, asset: StudioMedia): File = workspace.mediaFile(id, asset).also {
        require(it.isFile && it.length() == asset.bytes) { "Mídia ausente ou alterada, importe novamente: ${asset.name}." }
    }

    private fun checkpoint(dir: File, source: File, scene: StudioScene, format: StudioFormat): File {
        val context = "ffmpeg-scene-v2|${source.name}|${source.lastModified()}|${source.length()}|$scene|$format"
        val digest = MessageDigest.getInstance("SHA-256").digest(context.toByteArray())
            .take(16).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(dir, "clip-$digest.mov")
    }

    private suspend fun validCheckpoint(file: File, dir: File, scene: StudioScene, format: StudioFormat): Boolean {
        if (!file.isFile || file.length() == 0L) return false
        return try {
            val info = probe(file, dir)
            info.valid(format, scene.durationMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun renderScene(dir: File, input: File, asset: StudioMedia, scene: StudioScene, format: StudioFormat, cache: File) {
        val sourceInfo = probe(input, dir)
        require(sourceInfo.video != null) { "Mídia sem vídeo/imagem legível: ${asset.name}." }
        val image = asset.kind == StudioMediaKind.IMAGE
        if (!image) {
            val sourceLength = sourceInfo.video.durationMs ?: sourceInfo.durationMs ?: 0
            require(scene.trimStartMs + scene.durationMs <= sourceLength + 50) { "O corte ultrapassa a duração de ${asset.name} (${sourceLength} ms)." }
        }
        val hasAudio = !image && scene.keepAudio && sourceInfo.audio != null
        val partial = File(dir, "scene-${StudioWorkspace.newId()}.partial.mov")
        try {
            command(buildList {
                addAll(ffmpeg)
                if (image) addAll(listOf("-loop", "1", "-framerate", format.fps.toString()))
                if (scene.trimStartMs != 0L) addAll(listOf("-ss", seconds(scene.trimStartMs)))
                addAll(mediaInput(input))
                if (!hasAudio) addAll(listOf("-f", "lavfi", "-i", "anullsrc=channel_layout=stereo:sample_rate=48000"))
                addAll(listOf("-map", "0:v:0", "-map", if (hasAudio) "0:a:0" else "1:a:0",
                    "-t", seconds(scene.durationMs), "-vf", sceneFilters(scene, format),
                    "-af", "asetpts=PTS-STARTPTS,aresample=48000,apad", "-ac", "2",
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", format.crf.toString(), "-threads", "2",
                    "-pix_fmt", "yuv420p", "-c:a", "pcm_s16le", partial.absolutePath))
            }, dir)
            check(probe(partial, dir).valid(format, scene.durationMs)) { "O clipe renderizado tem formato ou duração incorreta." }
            Files.move(partial.toPath(), cache.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            partial.delete()
        }
    }

    private fun sceneFilters(scene: StudioScene, format: StudioFormat): String = buildList {
        add("setpts=PTS-STARTPTS")
        add("fps=${format.fps}")
        add("scale=${format.width}:${format.height}:force_original_aspect_ratio=decrease:force_divisible_by=2")
        add("pad=${format.width}:${format.height}:(ow-iw)/2:(oh-ih)/2")
        add("setsar=1")
        when (scene.color) {
            StudioColor.ORIGINAL -> Unit
            StudioColor.WARM -> add("eq=saturation=1.12:gamma_r=1.04:gamma_b=0.96")
            StudioColor.MONOCHROME -> add("hue=s=0")
        }
        if (scene.fadeMs > 0) {
            add("fade=t=in:st=0:d=${seconds(scene.fadeMs.toLong())}")
            add("fade=t=out:st=${seconds(scene.durationMs - scene.fadeMs)}:d=${seconds(scene.fadeMs.toLong())}")
        }
    }.joinToString(",")

    private fun assemble(
        concat: File, files: List<File>, timeline: StudioTimeline, duration: Long, subtitle: File, output: File,
    ): List<String> = buildList {
        addAll(ffmpeg)
        addAll(listOf("-protocol_whitelist", "file", "-f", "concat", "-safe", "1", "-i", concat.absolutePath))
        for ((index, file) in files.withIndex()) {
            val clip = timeline.audio[index]
            addAll(listOf("-ss", seconds(clip.trimStartMs)) + mediaInput(file))
        }
        if (timeline.captions.isNotEmpty()) addAll(listOf("-f", "srt", "-i", subtitle.absolutePath))
        addAll(listOf("-map", "0:v:0", "-c:v", "copy"))
        if (files.isEmpty()) {
            addAll(listOf("-map", "0:a:0", "-c:a", "aac", "-b:a", "128k"))
        } else {
            val filters = timeline.audio.mapIndexed { i, a ->
                "[${i + 1}:a:0]asetpts=PTS-STARTPTS,aresample=48000,aformat=channel_layouts=stereo," +
                    "volume=${String.format(Locale.ROOT, "%.2f", a.gainPercent / 100.0)},adelay=${a.startMs}:all=1[a$i];"
            }.joinToString("") + "[0:a:0]" + timeline.audio.indices.joinToString("") { "[a$it]" } +
                "amix=inputs=${files.size + 1}:duration=first:normalize=0,alimiter=limit=0.89:level=0:latency=1[mix]"
            addAll(listOf("-filter_complex_threads", "1", "-filter_complex", filters,
                "-map", "[mix]", "-c:a", "aac", "-b:a", "160k"))
        }
        if (timeline.captions.isNotEmpty()) addAll(listOf("-map", "${files.size + 1}:s:0", "-c:s", "mov_text", "-metadata:s:s:0", "language=por"))
        addAll(listOf("-t", seconds(duration), "-movflags", "+faststart", "-map_metadata", "-1", output.absolutePath))
    }

    private suspend fun verify(file: File, dir: File, timeline: StudioTimeline, duration: Long, expectSound: Boolean): List<String> {
        val info = probe(file, dir)
        check(info.valid(timeline.format, duration)) { "O MP4 não passou na verificação de duração, resolução, taxa de quadros ou áudio." }
        check(timeline.captions.isEmpty() || info.subtitles) { "A faixa de legendas não foi exportada." }
        val decoded = command(listOf("ffmpeg", "-nostdin", "-nostats", "-hide_banner", "-v", "info", "-xerror",
            "-noautorotate", "-protocol_whitelist", "file", "-i", file.absolutePath,
            "-map", "0:v:0", "-map", "0:a:0", "-vf", "blackdetect=d=0.45:pix_th=0.08",
            "-af", "volumedetect", "-f", "null", "-"), dir)
        return buildList {
            if ("black_start:" in decoded.stderr) add("Há trechos de tela escura com pelo menos 0,45 s.")
            val peak = peakVolume.find(decoded.stderr)?.groupValues?.get(1)?.toDoubleOrNull()
            if (expectSound && peak != null && peak <= -35) add("O pico do áudio ficou abaixo de -35 dBFS.")
            if (peak != null && peak >= -0.2) add("O pico do áudio ficou próximo de 0 dBFS.")
            if (timeline.captions.any { it.text.trim().length > 84 }) add("Há legendas longas. Confira a leitura no celular.")
        }
    }

    private fun silence(log: String, durationMs: Long): List<StudioSilence> = buildList {
        var start: Long? = null
        for (match in silenceMarker.findAll(log)) {
            val time = match.groupValues[2].toMillis()?.coerceIn(0, durationMs) ?: continue
            if (match.groupValues[1] == "start") {
                start = time
            } else {
                val from = start
                if (from != null && time > from) add(StudioSilence(from, time))
                start = null
            }
        }
        start?.let { if (durationMs > it) add(StudioSilence(it, durationMs)) }
    }

    private suspend fun probe(file: File, dir: File): Probe {
        val result = command(listOf("ffprobe", "-v", "error", "-protocol_whitelist", "file",
            "-format_whitelist", formats, "-show_entries", "format=duration:stream=codec_type,width,height,duration,avg_frame_rate",
            "-of", "json", file.absolutePath), dir)
        return Probe(studioJson.parseToJsonElement(result.stdout) as JsonObject)
    }

    private suspend fun command(args: List<String>, dir: File): StudioCommandResult {
        coroutineContext.ensureActive()
        val result = execute(args, dir)
        check(result.exit == 0) {
            "${args.first()} falhou (${result.exit}). ${result.stderr.trim().takeLast(850)}"
        }
        return result
    }

    private class Probe(objectValue: JsonObject) {
        private val streams = (objectValue["streams"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val video = streams.firstOrNull { it.text("codec_type") == "video" }
        val audio = streams.firstOrNull { it.text("codec_type") == "audio" }
        val subtitles = streams.any { it.text("codec_type") == "subtitle" }
        val durationMs = (objectValue["format"] as? JsonObject)?.durationMs

        fun valid(format: StudioFormat, duration: Long): Boolean {
            val v = video ?: return false
            val videoLength = v.durationMs ?: return false
            val audioLength = audio?.durationMs ?: return false
            val fpsParts = v.text("avg_frame_rate").orEmpty().split('/')
            val numerator = fpsParts.firstOrNull()?.toDoubleOrNull() ?: return false
            val denominator = fpsParts.getOrNull(1)?.toDoubleOrNull()?.takeIf { it > 0 } ?: return false
            return v.text("width")?.toIntOrNull() == format.width && v.text("height")?.toIntOrNull() == format.height &&
                abs(numerator / denominator - format.fps) < 0.6 &&
                abs(videoLength - duration) <= 200 && abs(videoLength - audioLength) <= 180
        }
    }

    companion object {
        private val ffmpeg = listOf("ffmpeg", "-hide_banner", "-nostdin", "-v", "error", "-y", "-filter_threads", "1")
        private val formats = "mov,matroska,webm,jpeg_pipe,png_pipe,webp_pipe,image2,wav,mp3,aac,ogg,flac"
        private val checkpointName = Regex("clip-[a-f0-9]{32}\\.(mp4|mov)")
        private val peakVolume = Regex("""max_volume:\s*(-?\d+(?:\.\d+)?)\s*dB""")

        private val markerTime = Regex("""pts_time:([-+0-9.eE]+)""")
        private val silenceMarker = Regex("""silence_(start|end):\s*([-+0-9.eE]+)""")

        private fun String.toMillis(): Long? = toDoubleOrNull()?.takeIf { it.isFinite() }?.let { (it * 1_000).roundToLong() }

        private fun mediaInput(file: File) =
            listOf("-protocol_whitelist", "file", "-format_whitelist", formats, "-i", file.absolutePath)

        private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.3f", ms / 1000.0)

        private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        private val JsonObject.durationMs: Long? get() = text("duration")?.toDoubleOrNull()?.takeIf { it.isFinite() }
            ?.let { (it * 1000.0).roundToLong() }

        private fun srt(cues: List<StudioCaption>) = cues.mapIndexed { index, cue ->
            "${index + 1}\n${timestamp(cue.startMs)} --> ${timestamp(cue.endMs)}\n${cue.text.trim().replace(Regex("[\\r\\n]+"), " ")}\n"
        }.joinToString("\n")

        private fun timestamp(ms: Long) = String.format(Locale.ROOT, "%02d:%02d:%02d,%03d",
            ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
    }
}

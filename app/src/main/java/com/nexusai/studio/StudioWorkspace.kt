package com.nexusai.studio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.coroutines.coroutineContext

@Serializable
enum class StudioAspect(val label: String) {
    PORTRAIT("9:16"), LANDSCAPE("16:9"), SQUARE("1:1"),
}

@Serializable
data class StudioFormat(
    val aspect: StudioAspect = StudioAspect.PORTRAIT,
    val resolution: Int = 720,
    val fps: Int = 30,
    val crf: Int = 23,
) {
    init {
        require(resolution in listOf(360, 480, 720, 1080)) { "Resolução disponível: 360, 480, 720 ou 1080." }
        require(fps in listOf(24, 25, 30, 60)) { "FPS disponível: 24, 25, 30 ou 60." }
        require(crf in 18..32) { "Compressão CRF entre 18 e 32." }
    }

    private val wideSide get() = (resolution * 16 / 9) / 2 * 2
    val width get() = if (aspect == StudioAspect.LANDSCAPE) wideSide else resolution
    val height get() = if (aspect == StudioAspect.PORTRAIT) wideSide else resolution
}

@Serializable
enum class StudioMediaKind(val extensions: Set<String>) {
    IMAGE(setOf("jpg", "jpeg", "png", "webp")),
    VIDEO(setOf("mp4", "mov", "mkv", "webm")),
    AUDIO(setOf("wav", "m4a", "mp3", "aac", "ogg", "opus", "flac"));

    companion object {
        fun fromName(name: String) = entries.firstOrNull { name.substringAfterLast('.', "").lowercase() in it.extensions }
    }
}

@Serializable
data class StudioMedia(val id: String, val name: String, val kind: StudioMediaKind, val extension: String, val bytes: Long)

@Serializable
enum class StudioColor { ORIGINAL, WARM, MONOCHROME }

@Serializable
data class StudioScene(
    val assetId: String,
    val durationMs: Long = 3_000,
    val trimStartMs: Long = 0,
    val keepAudio: Boolean = true,
    val fadeMs: Int = 0,
    val color: StudioColor = StudioColor.ORIGINAL,
)

@Serializable
data class StudioAudio(
    val assetId: String,
    val startMs: Long = 0,
    val trimStartMs: Long = 0,
    val gainPercent: Int = 100,
)

@Serializable
data class StudioCaption(val startMs: Long, val endMs: Long, val text: String)

@Serializable
data class StudioTimeline(
    val format: StudioFormat = StudioFormat(),
    val scenes: List<StudioScene> = emptyList(),
    val audio: List<StudioAudio> = emptyList(),
    val captions: List<StudioCaption> = emptyList(),
)

@Serializable
data class StudioProject(
    val id: String,
    val title: String,
    val revision: Int = 1,
    val media: List<StudioMedia> = emptyList(),
    val timeline: StudioTimeline = StudioTimeline(),
)

@Serializable
data class StudioExport(
    val projectId: String,
    val revision: Int,
    val path: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val warnings: List<String>,
)

@Serializable
data class StudioSilence(val startMs: Long, val endMs: Long)

@Serializable
data class StudioMediaAnalysis(
    val assetId: String,
    val inspectedMs: Long,
    val durationMs: Long,
    val cutCandidatesMs: List<Long>,
    val silentIntervals: List<StudioSilence>,
    val hasAudio: Boolean,
)

internal val studioJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal fun StudioTimeline.validate(media: List<StudioMedia>): Long {
    require(scenes.size <= 30 && audio.size <= 8 && captions.size <= 700) { "Limite de cenas, trilhas ou legendas excedido." }
    val assets = media.associateBy { it.id }
    for (scene in scenes) {
        val asset = assets[scene.assetId] ?: error("Cena sem mídia importada.")
        require(asset.kind != StudioMediaKind.AUDIO) { "A cena precisa de uma imagem ou vídeo." }
        require(scene.durationMs in 250..180_000 && scene.trimStartMs in 0..3_600_000) { "Corte de cena fora dos limites." }
        require(asset.kind != StudioMediaKind.IMAGE || scene.trimStartMs == 0L) { "Imagens não têm posição inicial de corte." }
        require(scene.fadeMs in 0..minOf(2_000L, scene.durationMs / 2).toInt()) { "Fade excede o tempo da cena." }
    }
    val duration = scenes.sumOf { it.durationMs }
    require(duration <= 600_000) { "Limite de 10 minutos por edição local." }
    for (clip in audio) {
        require(assets[clip.assetId]?.kind == StudioMediaKind.AUDIO) { "Trilha sem áudio importado." }
        require(clip.startMs in 0 until duration && clip.trimStartMs in 0..3_600_000 && clip.gainPercent in 0..200) {
            "Posição ou ganho da trilha de áudio inválido."
        }
    }
    var previousEnd = 0L
    for (cue in captions) {
        require(cue.startMs >= previousEnd && cue.endMs > cue.startMs && cue.endMs <= duration) { "Legendas devem ser ordenadas, sem sobreposição, e caber na timeline." }
        require(cue.text.isNotBlank() && cue.text.length <= 220 && '\u0000' !in cue.text) { "Texto da legenda inválido." }
        previousEnd = cue.endMs
    }
    return duration
}

/** Private timeline metadata with explicitly imported, Termux-readable media in Downloads. */
class StudioWorkspace(private val metadataRoot: File, private val sharedRoot: File) {
    private val lock = Mutex()
    private val _projects = MutableStateFlow<List<StudioProject>>(emptyList())
    val projects = _projects.asStateFlow()

    suspend fun list(): List<StudioProject> = access {
        metadataRoot.listFiles { f -> f.extension == "json" && identifier.matches(f.nameWithoutExtension) }
            .orEmpty().sortedByDescending(File::lastModified).map {
                studioJson.decodeFromString<StudioProject>(it.readText())
            }.also { _projects.value = it }
    }

    suspend fun create(title: String, format: StudioFormat = StudioFormat()): StudioProject = access {
        require(title.isNotBlank() && title.length <= 100) { "Informe um nome de projeto de até 100 caracteres." }
        save(StudioProject(newId(), title.trim(), timeline = StudioTimeline(format)))
    }

    suspend fun get(id: String): StudioProject = access { read(id) }

    suspend fun update(id: String, expectedRevision: Int, timeline: StudioTimeline): StudioProject = access {
        val project = read(id)
        check(project.revision == expectedRevision) { "A timeline mudou. Reabra o projeto antes de salvar." }
        timeline.validate(project.media)
        save(project.copy(revision = project.revision + 1, timeline = timeline))
    }

    suspend fun importMedia(id: String, name: String, open: () -> InputStream): StudioProject = access {
        val project = read(id)
        require(project.media.size < 100) { "Este projeto já contém 100 mídias." }
        val kind = StudioMediaKind.fromName(name) ?: error("Formato de mídia indisponível neste estúdio.")
        val extension = name.substringAfterLast('.').lowercase()
        val asset = StudioMedia(newId(), name.take(180), kind, extension, 0)
        val target = mediaFile(id, asset)
        val temp = File(target.parentFile, ".import-${asset.id}")
        val jobContext = coroutineContext
        require(target.parentFile?.mkdirs() == true || target.parentFile?.isDirectory == true) {
            "O NEXUS precisa de acesso à pasta Downloads/NEXUS-Studio."
        }
        check(target.parentFile.usableSpace >= MIN_FREE_BYTES) { "Espaço insuficiente para importar mídia." }
        try {
            var bytes = 0L
            open().use { input ->
                temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        jobContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        bytes += count
                        require(bytes <= 250L * 1024 * 1024) { "A mídia excede o limite de 250 MB por arquivo." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            require(bytes > 0) { "Arquivo de mídia vazio." }
            Files.move(temp.toPath(), target.toPath())
            try {
                save(project.copy(media = project.media + asset.copy(bytes = bytes), revision = project.revision + 1))
            } catch (e: Exception) {
                target.delete()
                throw e
            }
        } finally {
            temp.delete()
        }
    }

    suspend fun export(id: String): StudioExport? = access {
        checkId(id)
        val manifest = File(metadataRoot, "export-$id.json")
        if (!manifest.isFile) null else studioJson.decodeFromString<StudioExport>(manifest.readText())
            .takeIf { File(it.path).isFile }
    }

    internal suspend fun recordExport(export: StudioExport) = access {
        checkId(export.projectId)
        write(File(metadataRoot, "export-${export.projectId}.json"), studioJson.encodeToString(export))
    }

    internal fun directory(id: String): File {
        checkId(id)
        val root = sharedRoot.canonicalFile
        val result = File(root, id).canonicalFile
        check(result.parentFile == root) { "Pasta de projeto inválida." }
        return result
    }

    internal fun mediaFile(projectId: String, asset: StudioMedia): File {
        checkId(asset.id)
        require(asset.extension in asset.kind.extensions)
        val dir = directory(projectId)
        val file = File(dir, "${asset.id}.${asset.extension}").canonicalFile
        check(file.parentFile == dir) { "Mídia fora do projeto." }
        return file
    }

    private fun read(id: String): StudioProject {
        checkId(id)
        val file = File(metadataRoot, "$id.json")
        require(file.isFile) { "Projeto de estúdio não encontrado." }
        return studioJson.decodeFromString(file.readText())
    }

    private fun save(project: StudioProject): StudioProject {
        write(File(metadataRoot, "${project.id}.json"), studioJson.encodeToString(project))
        _projects.value = listOf(project) + _projects.value.filterNot { it.id == project.id }
        return project
    }

    private fun write(file: File, value: String) {
        file.parentFile?.mkdirs()
        val tmp = File.createTempFile("studio-", ".tmp", file.parentFile)
        try {
            tmp.writeText(value)
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            tmp.delete()
        }
    }

    private suspend fun <T> access(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock.withLock { block() }
    }

    companion object {
        internal const val MIN_FREE_BYTES = 32L * 1024 * 1024
        private val identifier = Regex("[a-f0-9]{16}")
        internal fun newId() = UUID.randomUUID().toString().replace("-", "").take(16)
        private fun checkId(id: String) = require(identifier.matches(id)) { "Identificador de mídia ou projeto inválido." }
    }
}

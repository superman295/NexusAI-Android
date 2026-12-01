package com.nexusai.persistent

import com.nexusai.app.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

@Serializable
data class FileEventMonitor(
    val id: String,
    val name: String,
    val path: String,
    val event: String = "file.created",
    val intervalMinutes: Int = 15,
    val enabled: Boolean = true,
    val recursive: Boolean = true,
    val includeHidden: Boolean = false,
    val fileSignatures: Map<String, String> = emptyMap(),
    val baselineDone: Boolean = false,
    val lastPollAtMs: Long = 0L,
    val lastError: String = "",
)

/** Durable local file/directory monitor. It emits compact path evidence only; the persistent agent can then read authorized files itself. */
class FileEventMonitorStore(
    private val file: File,
    private val settings: SettingsStore? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val mutex = Mutex()

    suspend fun list(): List<FileEventMonitor> = mutex.withLock { read() }

    suspend fun upsert(m: FileEventMonitor): FileEventMonitor = mutex.withLock {
        validate(m)
        val clean = m.copy(event = normalizeEvent(m.event), path = File(m.path).absolutePath)
        write((read().filterNot { it.id == clean.id } + clean).sortedBy { it.name.lowercase() })
        clean
    }

    suspend fun delete(id: String): Boolean = mutex.withLock {
        val cur = read()
        val found = cur.any { it.id == id }
        write(cur.filterNot { it.id == id })
        found
    }

    suspend fun pollDue(engine: PersistentAgentEngine): Int = withContext(Dispatchers.IO) {
        val now = now()
        var events = 0
        mutex.withLock {
            val cur = read().toMutableList()
            var dirty = false
            for (i in cur.indices) {
                val m = cur[i]
                if (!m.enabled || now - m.lastPollAtMs < m.intervalMinutes * 60_000L) continue
                val scanned = runCatching { scan(m) }
                if (scanned.isFailure) {
                    cur[i] = m.copy(lastPollAtMs = now, lastError = scanned.exceptionOrNull()?.message?.take(180) ?: "falha de leitura")
                    dirty = true
                    continue
                }
                val scanMap = scanned.getOrThrow()
                val result = if (!m.baselineDone) {
                    cur[i] = m.copy(fileSignatures = scanMap, baselineDone = true, lastPollAtMs = now, lastError = "")
                    0
                } else {
                    val added = scanMap.keys - m.fileSignatures.keys
                    val changed = scanMap.filterKeys { it in m.fileSignatures }.filter { scanMap[it.key] != m.fileSignatures[it.key] }.keys
                    val removed = m.fileSignatures.keys - scanMap.keys
                    val interesting = buildList {
                        addAll(added.map { "novo:$it" })
                        addAll(changed.map { "alterado:$it" })
                        addAll(removed.map { "removido:$it" })
                    }.take(40)
                    val count = if (interesting.isNotEmpty()) engine.recordEvent(m.event, interesting.joinToString("; ")) else 0
                    cur[i] = m.copy(fileSignatures = scanMap, lastPollAtMs = now, lastError = "")
                    count
                }
                if (result > 0) events += result
                dirty = true
            }
            if (dirty) write(cur)
        }
        events
    }

    private fun scan(m: FileEventMonitor): Map<String, String> {
        val root = File(m.path)
        if (!root.exists()) throw IllegalArgumentException("caminho monitorado não existe")
        if (!root.canRead()) throw IllegalArgumentException("caminho monitorado sem permissão de leitura")
        val digest = MessageDigest.getInstance("SHA-256")
        val out = LinkedHashMap<String, String>()
        if (root.isFile) {
            digest.update((root.name + root.length() + root.lastModified()).toByteArray())
            out[root.name] = digest.digest().joinToString("") { "%02x".format(it) }
            return out
        }
        val pending = ArrayDeque<File>()
        pending.add(root)
        var count = 0
        var bytes = 0L
        while (pending.isNotEmpty() && count <= 5_000 && bytes <= 128L * 1024 * 1024) {
            val cur = pending.removeFirst()
            if (!m.includeHidden && cur != root && cur.isHidden) continue
            if (cur.isDirectory) {
                if (cur == root || m.recursive) cur.listFiles()?.sortedBy { it.name }?.forEach { pending.add(it) }
                continue
            }
            if (!cur.isFile) continue
            count++
            bytes += cur.length()
            val rel = runCatching { cur.relativeTo(root).path }.getOrDefault(cur.absolutePath)
            val d = MessageDigest.getInstance("SHA-256")
            d.update(rel.toByteArray()); d.update(cur.length().toString().toByteArray()); d.update(cur.lastModified().toString().toByteArray())
            out[rel] = d.digest().joinToString("") { "%02x".format(it) }
        }
        return out
    }

    private fun validate(m: FileEventMonitor) {
        require(m.id.isNotBlank() && m.id.length <= 80) { "id inválido" }
        require(m.name.isNotBlank()) { "nome obrigatório" }
        require(m.path.startsWith("/")) { "caminho deve ser absoluto" }
        require(m.intervalMinutes >= 15) { "intervalo mínimo de 15 minutos" }
        require(m.event.isNotBlank() && m.event.length <= 120) { "evento inválido" }
        require(File(m.path).exists()) { "caminho monitorado não existe" }
    }

    private fun normalizeEvent(s: String) = s.trim().lowercase().replace(Regex("[^a-z0-9_.-]"), "_")

    private fun read(): List<FileEventMonitor> = if (file.exists()) {
        runCatching { json.decodeFromString(ListSerializer(FileEventMonitor.serializer()), file.readText()) }.getOrDefault(emptyList())
    } else emptyList()

    private fun write(v: List<FileEventMonitor>) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(ListSerializer(FileEventMonitor.serializer()), v))
    }

    companion object {
        fun secretKey(id: String) = "file_monitor_" + id.filter { it.isLetterOrDigit() || it == '_' }.take(40)
    }
}

package com.nexusai.memory

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
enum class MemoryScope {
    GLOBAL,
    SEMANTIC,
    PROJECT,
    AGENT,
    DECISION,
    SOLVED_ISSUE,
    EPISODIC,
    PROCEDURAL,
}

@Serializable
data class MemoryConsolidationResult(
    val duplicatesRemoved: Int,
    val episodicCompressed: Int,
    val longTermCreated: Int,
    val totalEntries: Int,
)

@Serializable
data class ScopedMemoryEntry(
    val id: String,
    val scope: MemoryScope,
    val scopeId: String = "", // projectId or agentId (blank for GLOBAL)
    val title: String,
    val content: String,
    val tags: List<String> = emptyList(),
    /** Deterministic local hashing embedding; empty in legacy entries until computed on demand. */
    val embedding: List<Float> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

/**
 * Advanced scoped memory complementing upstream [SqliteMemoryStore].
 * Stores global, per-project, per-agent, architectural decision, and solved-issue entries,
 * supporting selective keyword retrieval to minimize LLM token consumption, plus JSON export/import.
 */
class ScopedMemoryStore(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val _entries = MutableStateFlow<List<ScopedMemoryEntry>>(emptyList())
    val entries: StateFlow<List<ScopedMemoryEntry>> = _entries.asStateFlow()
    private var loaded = false

    suspend fun load(): List<ScopedMemoryEntry> = mutex.withLock {
        ensureLoadedLocked()
        _entries.value
    }

    suspend fun save(
        scope: MemoryScope,
        title: String,
        content: String,
        scopeId: String = "",
        tags: List<String> = emptyList(),
    ): ScopedMemoryEntry = mutex.withLock {
        ensureLoadedLocked()
        val ts = now()
        val normalizedTags = tags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        val duplicate = _entries.value.firstOrNull {
            it.scope == scope && it.scopeId == scopeId.trim() &&
                it.title == title.trim() && it.content == content.trim()
        }
        if (duplicate != null) {
            val mergedTags = (duplicate.tags + normalizedTags).distinct()
            val refreshed = duplicate.copy(
                tags = mergedTags,
                embedding = LocalSemanticEmbedder.embed(title + "\n" + content + "\n" + mergedTags.joinToString(" ")).toList(),
                updatedAtMs = ts,
            )
            _entries.value = _entries.value.map { if (it.id == duplicate.id) refreshed else it }
            persistLocked()
            return@withLock refreshed
        }
        val entry = ScopedMemoryEntry(
            id = "mem_${UUID.randomUUID().toString().take(8)}",
            scope = scope,
            scopeId = scopeId.trim(),
            title = title.trim(),
            content = content.trim(),
            tags = normalizedTags,
            embedding = LocalSemanticEmbedder.embed(title + "\n" + content + "\n" + normalizedTags.joinToString(" ")).toList(),
            createdAtMs = ts,
            updatedAtMs = ts,
        )
        _entries.value = (listOf(entry) + _entries.value).take(500)
        persistLocked()
        entry
    }

    suspend fun update(entryId: String, title: String, content: String, tags: List<String>? = null): ScopedMemoryEntry? = mutex.withLock {
        ensureLoadedLocked()
        var updated: ScopedMemoryEntry? = null
        _entries.value = _entries.value.map { entry ->
            if (entry.id == entryId) {
                val nextTags = tags ?: entry.tags
                entry.copy(
                    title = title.trim(),
                    content = content.trim(),
                    tags = nextTags.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct(),
                    embedding = LocalSemanticEmbedder.embed(title + "\n" + content + "\n" + nextTags.joinToString(" ")).toList(),
                    updatedAtMs = now(),
                ).also { updated = it }
            } else entry
        }
        if (updated != null) persistLocked()
        updated
    }

    suspend fun delete(entryId: String): Boolean = mutex.withLock {
        ensureLoadedLocked()
        val before = _entries.value.size
        _entries.value = _entries.value.filterNot { it.id == entryId }
        val removed = _entries.value.size < before
        if (removed) persistLocked()
        removed
    }

    suspend fun clearScope(scope: MemoryScope, scopeId: String? = null): Int = mutex.withLock {
        ensureLoadedLocked()
        val before = _entries.value.size
        _entries.value = _entries.value.filterNot { e ->
            e.scope == scope && (scopeId == null || e.scopeId == scopeId)
        }
        val removed = before - _entries.value.size
        if (removed > 0) persistLocked()
        removed
    }

    /**
     * Selective context retrieval ranked by keyword overlap + recency, bounded by [maxChars]
     * so prompts stay lean and avoid sending entire files unnecessarily.
     */
    suspend fun retrieveRelevant(
        query: String,
        scope: MemoryScope? = null,
        scopeId: String? = null,
        maxResults: Int = 8,
        maxChars: Int = 4_000,
    ): List<ScopedMemoryEntry> = mutex.withLock {
        ensureLoadedLocked()
        val terms = tokenize(query)
        val filtered = _entries.value.filter { e ->
            (scope == null || e.scope == scope) &&
                (scopeId.isNullOrBlank() || e.scopeId == scopeId || e.scope == MemoryScope.GLOBAL)
        }
        val queryEmbedding = LocalSemanticEmbedder.embed(query)
        val scored = filtered.map { entry ->
            val text = "${entry.title} ${entry.content} ${entry.tags.joinToString(" ")}"
            val hay = tokenize(text)
            val overlap = if (terms.isEmpty()) 1 else terms.count { it in hay }
            val entryEmbedding = if (entry.embedding.size == LocalSemanticEmbedder.DIMENSIONS) {
                entry.embedding.toFloatArray()
            } else {
                LocalSemanticEmbedder.embed(text)
            }
            val semantic = if (query.isBlank()) 0f else LocalSemanticEmbedder.cosine(queryEmbedding, entryEmbedding)
            entry to (overlap.toFloat() + semantic.coerceAtLeast(0f) * 2f)
        }
            .filter { (_, score) -> terms.isEmpty() || score > 0f }
            .sortedWith(compareByDescending<Pair<ScopedMemoryEntry, Float>> { it.second }.thenByDescending { it.first.updatedAtMs })

        val out = mutableListOf<ScopedMemoryEntry>()
        var chars = 0
        for ((entry, _) in scored) {
            if (out.size >= maxResults) break
            val cost = entry.title.length + entry.content.length + 32
            if (chars + cost > maxChars && out.isNotEmpty()) break
            out += entry
            chars += cost
        }
        out
    }

    /**
     * Memory 2.0 deterministic consolidation: removes exact duplicates and compresses old episodic notes
     * into long-term semantic entries without requiring an external model. It is intentionally conservative:
     * project/agent/decision/procedural memories are never deleted by this pass, and compression never truncates
     * away source notes; large groups become multiple complete semantic entries.
     */
    suspend fun consolidate(olderThanMs: Long = 7L * 24L * 60L * 60L * 1000L): MemoryConsolidationResult = mutex.withLock {
        ensureLoadedLocked()
        val cutoff = now() - olderThanMs.coerceAtLeast(60_000L)
        var entries = _entries.value
        val seen = HashSet<List<String>>()
        val deduped = entries.filter { entry ->
            seen.add(listOf(entry.scope.name, entry.scopeId, entry.title, entry.content))
        }
        val duplicatesRemoved = entries.size - deduped.size
        entries = deduped

        val oldEpisodes = entries.filter { it.scope == MemoryScope.EPISODIC && it.updatedAtMs < cutoff }
        val compressed = oldEpisodes.groupBy { it.scopeId }
        val removals = oldEpisodes.map { it.id }.toSet()
        entries = entries.filterNot { it.id in removals }
        val ts = now()
        val longTerm = mutableListOf<ScopedMemoryEntry>()
        compressed.forEach { (scopeId, group) ->
            val baseTitle = "Compressed episodic memory" + if (scopeId.isBlank()) "" else " — $scopeId"
            val segments = group.sortedBy { it.updatedAtMs }.map { entry ->
                "- ${entry.title}: " + entry.content.replace('\n', ' ')
            }
            val chunks = mutableListOf<List<String>>()
            var current = mutableListOf<String>()
            var chars = 0
            segments.forEach { segment ->
                if (current.isNotEmpty() && chars + segment.length + 1 > 2_400) {
                    chunks += current
                    current = mutableListOf()
                    chars = 0
                }
                current += segment
                chars += segment.length + 1
            }
            if (current.isNotEmpty()) chunks += current
            chunks.forEachIndexed { index, lines ->
                val title = if (chunks.size == 1) baseTitle else "$baseTitle (${index + 1}/${chunks.size})"
                val digest = lines.joinToString("\n")
                val allTags = group.flatMap { it.tags }.distinct().take(20) + listOf("compressed", "long-term")
                longTerm += ScopedMemoryEntry(
                    id = "mem_${UUID.randomUUID().toString().take(8)}",
                    scope = MemoryScope.SEMANTIC,
                    scopeId = scopeId,
                    title = title,
                    content = digest,
                    tags = allTags,
                    embedding = LocalSemanticEmbedder.embed(title + "\n" + digest + "\n" + allTags.joinToString(" ")).toList(),
                    createdAtMs = ts,
                    updatedAtMs = ts,
                )
            }
        }
        entries = longTerm + entries
        _entries.value = entries
        persistLocked()
        MemoryConsolidationResult(
            duplicatesRemoved = duplicatesRemoved,
            episodicCompressed = oldEpisodes.size,
            longTermCreated = longTerm.size,
            totalEntries = entries.size,
        )
    }

    suspend fun exportJson(): String = mutex.withLock {
        ensureLoadedLocked()
        json.encodeToString(_entries.value)
    }

    suspend fun importJson(rawJson: String, merge: Boolean = true): Int = mutex.withLock {
        ensureLoadedLocked()
        val incoming = json.decodeFromString<List<ScopedMemoryEntry>>(rawJson)
        _entries.value = if (merge) {
            val existingIds = _entries.value.map { it.id }.toSet()
            (_entries.value + incoming.filterNot { it.id in existingIds }).take(500)
        } else {
            incoming.take(500)
        }
        persistLocked()
        incoming.size
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase().split(Regex("[^a-z0-9_]+")).filter { it.length >= 2 }.toSet()

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    _entries.value = json.decodeFromString<List<ScopedMemoryEntry>>(storeFile.readText())
                }
            }
            loaded = true
        }
    }

    private fun persistLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(json.encodeToString(_entries.value))
        tmp.renameTo(storeFile)
    }
}

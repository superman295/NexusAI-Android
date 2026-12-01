package com.nexusai.devengine

import com.nexusai.memory.LocalSemanticEmbedder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

@Serializable
data class DocumentationChunk(
    val path: String,
    val title: String,
    val text: String,
    val embedding: List<Float>,
)

@Serializable
data class DocumentationIndex(
    val rootPath: String,
    val createdAtMs: Long,
    val chunks: List<DocumentationChunk>,
)

/** Persistent selective technical-documentation index; retrieves small relevant chunks instead of whole documents. */
class DocumentationIndexStore(
    private val indexDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun build(root: File, maxFiles: Int = 300, maxChunks: Int = 1_200): String {
        require(root.isDirectory) { "not a directory: ${root.path}" }
        val files = root.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in DOC_EXTENSIONS && it.length() in 1..MAX_DOC_BYTES }
            .sortedBy { it.path }
            .take(maxFiles.coerceIn(1, 1_000)).toList()
        val chunks = ArrayList<DocumentationChunk>()
        for (file in files) {
            val rel = file.relativeTo(root).path
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            var cursor = 0
            var part = 0
            while (cursor < text.length && chunks.size < maxChunks) {
                val end = minOf(text.length, cursor + 2_200)
                val chunk = text.substring(cursor, end).trim()
                if (chunk.isNotBlank()) {
                    val title = chunk.lineSequence().firstOrNull { it.startsWith("#") }?.removePrefix("#")?.trim().orEmpty()
                        .ifBlank { "$rel part ${++part}" }
                    chunks += DocumentationChunk(rel, title, chunk, LocalSemanticEmbedder.embed("$rel\n$title\n$chunk").toList())
                }
                if (end >= text.length) break
                cursor = end - 300
            }
            if (chunks.size >= maxChunks) break
        }
        indexFile(root).apply { parentFile?.mkdirs() }.writeText(json.encodeToString(DocumentationIndex(root.canonicalPath, now(), chunks)))
        return "documentation indexed: files=${files.size} chunks=${chunks.size}; deterministic local embeddings, not vendor neural embeddings"
    }

    fun search(root: File, query: String, maxResults: Int = 6): String {
        val index = load(root) ?: return "ERROR: no documentation index for ${root.path}; run dev_docs_index first"
        val q = query.trim()
        require(q.isNotEmpty()) { "query must not be empty" }
        val emb = LocalSemanticEmbedder.embed(q)
        val terms = q.lowercase().split(Regex("\\W+")).filter { it.length >= 2 }
        val hits = index.chunks.map { chunk ->
            val lexical = terms.count { chunk.text.lowercase().contains(it) || chunk.title.lowercase().contains(it) } * 0.09f
            LocalSemanticEmbedder.cosine(emb, chunk.embedding.toFloatArray()) + lexical to chunk
        }.filter { it.first > 0.07f }.sortedByDescending { it.first }.take(maxResults.coerceIn(1, 15))
        if (hits.isEmpty()) return "No relevant indexed documentation."
        return hits.joinToString("\n\n") { (score, c) -> "score=${"%.3f".format(score)} ${c.path} — ${c.title}\n${c.text.take(1_100)}" }
    }

    fun stats(root: File): String {
        val index = load(root) ?: return "no documentation index for ${root.path}"
        return "documentation_index root=${index.rootPath} files=${index.chunks.map { it.path }.distinct().size} chunks=${index.chunks.size} createdAt=${index.createdAtMs}"
    }

    private fun load(root: File): DocumentationIndex? {
        val file = indexFile(root)
        if (!file.isFile || file.length() > MAX_INDEX_BYTES) return null
        return runCatching { json.decodeFromString<DocumentationIndex>(file.readText()) }.getOrNull()
    }

    private fun indexFile(root: File): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(root.canonicalPath.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)
        return File(indexDir, "docs_index_$digest.json")
    }

    companion object {
        private val DOC_EXTENSIONS = setOf("md", "markdown", "txt", "rst", "adoc", "html")
        private const val MAX_DOC_BYTES = 800_000L
        private const val MAX_INDEX_BYTES = 20L * 1024 * 1024
    }
}

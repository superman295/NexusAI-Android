package com.phoneuse.codeindex

import com.phoneuse.memory.LocalSemanticEmbedder
import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CodeChunk(
    val path: String,
    val startLine: Int,
    val endLine: Int,
    val text: String,
    val embedding: List<Float>,
)

@Serializable
data class CodeIndex(
    val rootPath: String,
    val createdAtMs: Long,
    val chunks: List<CodeChunk>,
)

/** Persistent lightweight offline code index using deterministic local hashing embeddings. */
class CodeIndexStore(
    private val indexDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    fun build(root: File, maxFiles: Int = 240, maxChunks: Int = 1600): String {
        require(root.isDirectory) { "not a directory: ${root.path}" }
        val files = root.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in SOURCE_EXTENSIONS && it.length() in 1..MAX_FILE_BYTES }
            .sortedBy { it.path }
            .take(maxFiles.coerceIn(1, 1000))
            .toList()
        val chunks = ArrayList<CodeChunk>()
        for (file in files) {
            val relative = file.relativeTo(root).path
            val lines = runCatching { file.readLines(Charsets.UTF_8) }.getOrNull() ?: continue
            var start = 0
            while (start < lines.size && chunks.size < maxChunks) {
                val end = (start + 34).coerceAtMost(lines.size)
                val text = lines.subList(start, end).joinToString("\n").take(MAX_CHUNK_CHARS)
                if (text.isNotBlank()) {
                    chunks += CodeChunk(
                        path = relative,
                        startLine = start + 1,
                        endLine = end,
                        text = text,
                        embedding = LocalSemanticEmbedder.embed("$relative\n$text").toList(),
                    )
                }
                if (end >= lines.size) break
                start = end - 6
            }
            if (chunks.size >= maxChunks) break
        }
        val index = CodeIndex(root.canonicalPath, now(), chunks)
        indexFile(root).apply { parentFile?.mkdirs() }.writeText(json.encodeToString(index))
        return "indexed ${files.size} files / ${chunks.size} chunks from ${root.path}; deterministic offline embeddings (not neural transformer embeddings)"
    }

    fun search(root: File, query: String, maxResults: Int = 8): String {
        val index = load(root) ?: return "ERROR: no code index for ${root.path}; run code_index_build first"
        val q = query.trim()
        require(q.isNotEmpty()) { "query must not be empty" }
        val embedding = LocalSemanticEmbedder.embed(q)
        val terms = q.lowercase().split(Regex("\\W+")).filter { it.length >= 2 }
        val hits = index.chunks.map { chunk ->
            val semantic = LocalSemanticEmbedder.cosine(embedding, chunk.embedding.toFloatArray())
            val lexical = terms.count { chunk.text.lowercase().contains(it) || chunk.path.lowercase().contains(it) } * 0.08f
            (semantic + lexical) to chunk
        }.filter { it.first > 0.06f }
            .sortedByDescending { it.first }
            .take(maxResults.coerceIn(1, 20))
        if (hits.isEmpty()) return "No relevant indexed code chunks."
        return hits.joinToString("\n\n") { (score, c) ->
            "score=${"%.3f".format(score)} ${c.path}:${c.startLine}-${c.endLine}\n${c.text.take(900)}"
        }
    }

    fun clear(root: File): Boolean {
        val file = indexFile(root)
        return file.exists() && file.delete()
    }

    fun stats(root: File): String {
        val index = load(root) ?: return "no index for ${root.path}"
        val files = index.chunks.map { it.path }.distinct().size
        return "root=${index.rootPath} files=$files chunks=${index.chunks.size} createdAt=${index.createdAtMs}"
    }

    private fun load(root: File): CodeIndex? {
        val file = indexFile(root)
        if (!file.isFile || file.length() > MAX_INDEX_BYTES) return null
        return runCatching { json.decodeFromString<CodeIndex>(file.readText()) }.getOrNull()
    }

    private fun indexFile(root: File): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(root.canonicalPath.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(24)
        return File(indexDir, "code_index_$digest.json")
    }

    companion object {
        private const val MAX_FILE_BYTES = 300_000L
        private const val MAX_CHUNK_CHARS = 2600
        private const val MAX_INDEX_BYTES = 18L * 1024 * 1024
        private val SOURCE_EXTENSIONS = setOf(
            "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "json", "xml", "yaml", "yml", "md",
            "cpp", "cc", "cxx", "c", "h", "hpp", "cs", "go", "rs", "swift", "php", "rb", "sh", "bash", "css", "html",
        )
    }
}

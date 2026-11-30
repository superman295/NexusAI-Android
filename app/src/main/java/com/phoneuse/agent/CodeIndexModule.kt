package com.phoneuse.agent

import com.phoneuse.codeindex.CodeIndexStore
import com.phoneuse.files.AdvancedFileTools
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import kotlinx.serialization.json.JsonObject

/** Persistent selective code retrieval. Reduces token use by returning only relevant chunks. */
internal class CodeIndexModule(
    private val files: AdvancedFileTools,
    private val index: CodeIndexStore,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "code_index_build",
            "Build/update a persistent offline index of source chunks in an authorized project directory. Uses deterministic local hashing embeddings, not neural embeddings.",
            schema(required = listOf("path"), props = mapOf("path" to prop("string", "Authorized project directory."))),
        ),
        ToolSpec(
            "code_index_search",
            "Retrieve only relevant indexed source chunks for a query; use before reading whole project files to save tokens.",
            schema(required = listOf("path", "query"), props = mapOf("path" to prop("string", "Indexed project directory."), "query" to prop("string", "Semantic/keyword query."), "max_results" to prop("integer", "1-20, default 8."))),
        ),
        ToolSpec("code_index_stats", "Show offline code index size/date for a project.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Project directory.")))),
        ToolSpec("code_index_clear", "Delete the persisted offline code index after confirmation.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Project directory.")))),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        val root = files.resolve(args.requireStr("path"))
        val text = when (name) {
            "code_index_build" -> index.build(root).also { audit?.record("CODE_INDEX", "build", root.path) }
            "code_index_search" -> index.search(root, args.requireStr("query"), args.int("max_results") ?: 8)
            "code_index_stats" -> index.stats(root)
            "code_index_clear" -> {
                if (!gate.confirm(RiskCategory.DELETE, "Delete offline code index for ${root.path}? Source files are not deleted.")) "DECLINED by user"
                else if (index.clear(root)) "deleted code index" else "no code index existed"
            }
            else -> "ERROR: unknown tool $name"
        }
        ToolResult(text, null, null, null)
    } catch (e: Exception) {
        ToolResult("ERROR: code index failed: ${e.message ?: e.toString()}", null, null, null)
    }
}

package com.nexusai.agent

import com.nexusai.memory.MemoryScope
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Scoped persistent memory tools for the single-model agent. */
internal class ScopedMemoryModule(private val memory: ScopedMemoryStore, private val gate: UserGate? = null) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "scoped_memory_save" -> {
                val scope = runCatching { MemoryScope.valueOf(args.requireStr("scope").uppercase()) }.getOrDefault(MemoryScope.GLOBAL)
                val title = args.requireStr("title")
                val content = args.requireStr("content")
                val scopeId = args.str("scope_id") ?: ""
                val tags = args["tags"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                val entry = memory.save(scope, title, content, scopeId, tags)
                ok("Saved ${entry.scope} memory ${entry.id}: ${entry.title}")
            }
            "scoped_memory_search" -> {
                val query = args.str("query") ?: ""
                val scope = args.str("scope")?.let { runCatching { MemoryScope.valueOf(it.uppercase()) }.getOrNull() }
                val scopeId = args.str("scope_id")
                val hits = memory.retrieveRelevant(query, scope, scopeId)
                if (hits.isEmpty()) ok("No matching scoped memories.")
                else ok(hits.joinToString("\n\n") { e -> "[${e.id}] (${e.scope}${if (e.scopeId.isNotEmpty()) ":${e.scopeId}" else ""}) ${e.title}\n${e.content}" })
            }
            "scoped_memory_delete" -> if (memory.delete(args.requireStr("memory_id"))) ok("Deleted memory.") else fail("Memory not found.")
            "scoped_memory_export" -> ok(memory.exportJson())
            "scoped_memory_import" -> {
                val merge = args.bool("merge") ?: true
                if (!merge && gate?.confirm(RiskCategory.DELETE, "Replace ALL structured scoped memories with the supplied import JSON? Existing entries that are absent from the import will be deleted.") != true) {
                    return ToolResult("DECLINED by user", null, null, null)
                }
                val imported = memory.importJson(args.requireStr("json"), merge = merge)
                ok("Imported $imported scoped memory entries.")
            }
            "scoped_memory_consolidate" -> {
                val olderThanMs = args.num("older_than_ms")?.toLong() ?: (7L * 24L * 60L * 60L * 1000L)
                if (gate?.confirm(RiskCategory.DELETE, "Consolidate episodic memories older than ${olderThanMs / 86_400_000L} day(s) into complete long-term semantic entries? The original episodic entries will be removed after compression.") != true) {
                    return ToolResult("DECLINED by user", null, null, null)
                }
                val result = memory.consolidate(olderThanMs)
                ok("Memory consolidation complete: duplicatesRemoved=${result.duplicatesRemoved}, episodicCompressed=${result.episodicCompressed}, longTermCreated=${result.longTermCreated}, totalEntries=${result.totalEntries}")
            }
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: "memory error")
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "scoped_memory_save",
                "Save a structured memory entry scoped to GLOBAL, PROJECT, AGENT, DECISION, SOLVED_ISSUE, EPISODIC, or PROCEDURAL.",
                obj(
                    "scope" to str("GLOBAL, PROJECT, AGENT, DECISION, SOLVED_ISSUE, EPISODIC, or PROCEDURAL."),
                    "title" to str("Short searchable title."),
                    "content" to str("Concise factual note or decision."),
                    "scope_id" to str("Optional project or scope ID."),
                    "tags" to arr(str("Tag"), "Optional search tags."),
                    required = listOf("scope", "title", "content"),
                ),
            ),
            ToolSpec(
                "scoped_memory_search",
                "Selectively retrieve relevant memories by keywords and scope to save tokens.",
                obj("query" to str("Keywords to search."), "scope" to str("Optional scope filter."), "scope_id" to str("Optional project or scope ID.")),
            ),
            ToolSpec("scoped_memory_delete", "Delete a scoped memory entry by ID.", obj("memory_id" to str("Memory ID."), required = listOf("memory_id"))),
            ToolSpec("scoped_memory_export", "Export all scoped memories as portable JSON.", obj()),
            ToolSpec("scoped_memory_import", "Import scoped memories from portable JSON. merge=true preserves existing entries.", obj("json" to str("Exported memory JSON."), "merge" to prop("boolean", "Whether to merge rather than replace."), required = listOf("json"))),
            ToolSpec("scoped_memory_consolidate", "Run Memory 2.0 deterministic consolidation: remove exact duplicates and compress old episodic notes into long-term semantic entries without using an external model.", obj("older_than_ms" to prop("number", "Age threshold in milliseconds; default 7 days."))),
        )
    }
}

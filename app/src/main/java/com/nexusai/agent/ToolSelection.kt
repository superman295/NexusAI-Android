package com.nexusai.agent

import com.nexusai.model.ToolSpec

/** Dynamic, task-aware selection of registered tools; no functionality is removed from the executor. */
object ToolSelection {

    /** True only for small talk/greetings that need no device, memory, project or external capability. */
    fun simpleConversation(query: String): Boolean {
        val q = query.trim().lowercase().replace(Regex("[!¡?¿.,;:\\s]+"), " ").trim()
        if (q.isEmpty() || q.length > 60) return false
        val simple = setOf(
            "oi", "ola", "olá", "oi tudo bem", "olá tudo bem", "tudo bem", "bom dia", "boa tarde", "boa noite",
            "obrigado", "obrigada", "valeu", "hi", "hello", "hey", "good morning", "good afternoon", "good evening",
            "thanks", "thank you", "how are you", "como vai", "como você está", "como voce esta",
        )
        return q in simple || q.startsWith("oi ") && q.length <= 20 || q.startsWith("olá ") && q.length <= 20
    }
    const val SEARCH_TOOL = "search_tools"
    const val CATALOG_TOOL = "nexus_tool_catalog"

    private val CORE = setOf(
        "finish", "ask_user", "update_plan", "agent_plan", "agent_step", "agent_review", "agent_status", "subagent_start", "subagent_list", "subagent_result", SEARCH_TOOL, CATALOG_TOOL, "remember",
    )

    val searchSpec = ToolSpec(
        SEARCH_TOOL,
        "Discover and activate additional registered tools relevant to a need without sending every tool to the model. Use before saying a capability is unavailable. Returns activated tool names and diagnostics.",
        schema(required = listOf("query"), props = mapOf("query" to prop("string", "Capability or keywords needed, e.g. ssh, Minecraft, OCR, MCP server, browser, documents."))),
    )

    val catalogSpec = ToolSpec(
        CATALOG_TOOL,
        "Inspect the NEXUS-owned universal tool registry: environment, permissions, dependencies, timeout, risk and execution policy. Use for auditing capabilities; it does not activate tools.",
        schema(props = mapOf("query" to prop("string", "Optional filter by name, capability, environment or risk."), "limit" to prop("integer", "Maximum entries, default 80."))),
    )

    fun dedupe(specs: List<ToolSpec>): List<ToolSpec> = specs.distinctBy { it.name }

    fun select(all: List<ToolSpec>, query: String, activated: Set<String>, maxTools: Int): List<ToolSpec> {
        val unique = dedupe(all)
        val limit = maxTools.coerceIn(16, 512)
        val scored = unique.mapNotNull { spec ->
            val score = score(spec, query) + if (spec.name in activated) 100 else 0
            if (score > 0 || spec.name in CORE) spec to score else null
        }.sortedWith(compareByDescending<Pair<ToolSpec, Int>> { it.second }.thenBy { it.first.name })
        val chosen = LinkedHashMap<String, ToolSpec>()
        for (spec in unique) if (spec.name in CORE && chosen.size < limit) chosen[spec.name] = spec
        for ((spec, _) in scored) {
            if (chosen.size >= limit) break
            chosen[spec.name] = spec
        }
        return chosen.values.toList()
    }

    fun matches(all: List<ToolSpec>, query: String, maxResults: Int = 24): List<Pair<ToolSpec, Int>> =
        dedupe(all).mapNotNull { spec ->
            val s = score(spec, query)
            if (s > 0) spec to s else null
        }.sortedWith(compareByDescending<Pair<ToolSpec, Int>> { it.second }.thenBy { it.first.name }).take(maxResults)

    private fun expandQuery(query: String): String {
        var q = query.lowercase()
        if (Regex("aprend|mem[óo]ria|experi[êe]ncia|evolu").containsMatchIn(q)) q += " adaptive learning memory experience evolution"
        if (Regex("estrat[ée]gia|experiment|probe").containsMatchIn(q)) q += " strategy experiment probe compose"
        if (Regex("habilidade|skill").containsMatchIn(q)) q += " skill tool guidance"
        if (Regex("erro|falha|recuper").containsMatchIn(q)) q += " error failure recovery"
        return q
    }

    private fun score(spec: ToolSpec, query: String): Int {
        val q = expandQuery(query)
        if (q.isBlank()) return 0
        val name = spec.name.lowercase()
        val text = (spec.name + " " + spec.description).lowercase()
        var score = 0
        for (token in q.split(Regex("[^\\p{L}\\p{N}_]+")).filter { it.length >= 3 }.distinct().take(20)) {
            if (name.contains(token)) score += 8
            else if (text.contains(token)) score += 3
        }
        for (part in name.split('_').filter { it.length >= 3 }) if (q.contains(part)) score += 7
        return score
    }

    fun toolLimitError(message: String?): Boolean {
        val m = message.orEmpty().lowercase()
        return "tools" in m && ("maximum number" in m || "max" in m && "128" in m || "too many" in m)
    }
}

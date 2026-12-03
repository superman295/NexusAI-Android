package com.nexusai.app

/** Provider-independent reasoning levels. ADAPTIVE is a NEXUS selection, never a provider parameter. */
enum class ReasoningTransport { RESPONSES_REASONING_OBJECT, CLAUDE_OUTPUT_CONFIG, CHAT_COMPLETIONS_REASONING_EFFORT, NONE }

data class ReasoningCapability(
    val configurable: Boolean,
    val supported: List<ReasoningEffort>,
    val defaultLevel: ReasoningEffort?,
    val transport: ReasoningTransport,
    val providerLabel: String,
    val parameterLabel: String,
    val notes: String,
) {
    val uiLevels: List<ReasoningEffort> get() = if (configurable) listOf(ReasoningEffort.ADAPTIVE) + supported else emptyList()
}

data class ReasoningSelection(
    val requested: ReasoningEffort,
    val effective: ReasoningEffort?,
    val adaptive: Boolean,
    val capability: ReasoningCapability,
) {
    val providerValue: String? get() = effective?.name?.lowercase()
}

object ReasoningIntelligence {
    private val rank = mapOf(
        ReasoningEffort.NONE to 0,
        ReasoningEffort.MINIMAL to 1,
        ReasoningEffort.LOW to 2,
        ReasoningEffort.MEDIUM to 3,
        ReasoningEffort.HIGH to 4,
        ReasoningEffort.XHIGH to 5,
        ReasoningEffort.MAX to 6,
    )

    fun rankOf(e: ReasoningEffort): Int = rank[e] ?: -1

    fun maxEffort(a: ReasoningEffort, b: ReasoningEffort): ReasoningEffort =
        if (rankOf(a) >= rankOf(b)) a else b

    fun capability(mode: AuthMode, model: String, endpointBaseUrl: String = ""): ReasoningCapability {
        val id = model.lowercase()
        val base = endpointBaseUrl.lowercase()
        return when {
            mode == AuthMode.CHATGPT || mode == AuthMode.API_KEY -> openAi(id)
            mode == AuthMode.CLAUDE -> claude(id)
            mode == AuthMode.GROK -> grok(id)
            mode == AuthMode.GEMINI || mode == AuthMode.VERTEX -> gemini(id)
            mode == AuthMode.COMPATIBLE && "groq" in base -> groq(id)
            mode == AuthMode.COMPATIBLE && "openrouter" in base -> openRouter(id)
            mode == AuthMode.COMPATIBLE -> compatible(id)
            else -> unsupported("Unknown provider", "No reasoning-control capability is known.")
        }
    }

    private fun openAi(id: String): ReasoningCapability {
        val reasoningModel = id.startsWith("o") || id.contains("gpt-5") || id.contains("gpt-6") || id.contains("reason") || id.contains("codex")
        if (!reasoningModel) return unsupported("OpenAI", "This OpenAI model is not known as a reasoning model; reasoning effort is omitted.")
        val levels = when {
            id.contains("gpt-6.2") || id.contains("gpt-6.1-terra") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.XHIGH, ReasoningEffort.MAX)
            id.contains("gpt-6.1-sol") || id.contains("gpt-6-sol") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            id.contains("gpt-6-luna") -> listOf(ReasoningEffort.NONE, ReasoningEffort.MINIMAL, ReasoningEffort.LOW, ReasoningEffort.MEDIUM)
            else -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
        }
        return supported("OpenAI", levels, ReasoningEffort.MEDIUM, ReasoningTransport.RESPONSES_REASONING_OBJECT, "reasoning.effort", "Model-dependent OpenAI support; invalid future values are learned and reduced safely.")
    }

    private fun claude(id: String): ReasoningCapability {
        val modern = id.contains("claude-opus-5") || id.contains("claude-sonnet-5") || id.contains("claude-haiku-5") || id.contains("claude-fable-5") || id.contains("claude-mythos-5")
        val levels = when {
            modern -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.XHIGH, ReasoningEffort.MAX)
            id.contains("opus-4.8") || id.contains("opus-4.7") || id.contains("sonnet-4.6") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.MAX)
            id.contains("claude-") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            else -> emptyList()
        }
        if (levels.isEmpty()) return unsupported("Claude", "No effort support is known for this Claude model; output_config.effort is omitted.")
        val default = if (id.contains("opus-5-5") || id.contains("haiku-5-5")) ReasoningEffort.MEDIUM else ReasoningEffort.HIGH
        return supported("Claude", levels, default, ReasoningTransport.CLAUDE_OUTPUT_CONFIG, "output_config.effort + adaptive thinking", "Adaptive thinking remains enabled where the model accepts it; effort controls depth and token use.")
    }

    private fun grok(id: String): ReasoningCapability {
        val levels = when {
            id.contains("grok-4.7") || id.contains("grok-4.6") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.XHIGH)
            id.contains("grok-4.5") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            id.contains("grok-4.3") -> listOf(ReasoningEffort.NONE, ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            id.contains("grok-4") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            else -> emptyList()
        }
        if (levels.isEmpty()) return unsupported("xAI Grok", "This Grok model is not known to expose configurable reasoning effort.")
        val default = if (id.contains("grok-4.3")) ReasoningEffort.LOW else ReasoningEffort.HIGH
        return supported("xAI Grok", levels, default, ReasoningTransport.CHAT_COMPLETIONS_REASONING_EFFORT, "reasoning_effort", "Grok support is model-version dependent.")
    }

    private fun gemini(id: String): ReasoningCapability {
        val levels = when {
            id.contains("gemini-4-neon") || id.contains("gemini-4-hydrogen") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.XHIGH)
            id.contains("gemini-4") || id.contains("gemini-3.8") || id.contains("gemini-3.1-pro") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            id.contains("gemini-3-pro") -> listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH)
            id.contains("gemini-3") || id.contains("gemini-2.5-flash-lite") -> listOf(ReasoningEffort.MINIMAL, ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            id.contains("gemini-2.5") -> listOf(ReasoningEffort.NONE, ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            id.contains("gemini") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            else -> emptyList()
        }
        if (levels.isEmpty()) return unsupported("Gemini/Vertex", "No thinking level support is known for this model; reasoning_effort is omitted.")
        val default = if (id.contains("lite") || id.contains("gemini-3.5-flash-lite")) ReasoningEffort.MINIMAL else if (id.contains("pro") || id.contains("neon") || id.contains("hydrogen")) ReasoningEffort.HIGH else ReasoningEffort.MEDIUM
        return supported("Gemini/Vertex", levels, default, ReasoningTransport.CHAT_COMPLETIONS_REASONING_EFFORT, "reasoning_effort", "OpenAI-compatible reasoning_effort maps to Gemini thinking levels/budgets.")
    }

    private fun groq(id: String): ReasoningCapability {
        val levels = when {
            id.contains("gpt-oss") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            id.contains("qwen/qwen3.8") -> listOf(ReasoningEffort.NONE, ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            id.contains("qwen") -> listOf(ReasoningEffort.NONE)
            else -> emptyList()
        }
        if (levels.isEmpty()) return unsupported("Groq", "This Groq model is not documented as supporting reasoning_effort.")
        return supported("Groq", levels, if (id.contains("qwen")) ReasoningEffort.NONE else ReasoningEffort.MEDIUM, ReasoningTransport.CHAT_COMPLETIONS_REASONING_EFFORT, "reasoning_effort", "Groq rejects values outside the exact model-supported set.")
    }

    private fun openRouter(id: String): ReasoningCapability {
        val levels = when {
            id.contains("gpt-6") || id.contains("claude") && (id.contains("5") || id.contains("fable") || id.contains("mythos")) -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.XHIGH, ReasoningEffort.MAX)
            id.contains("gemini-4-neon") || id.contains("gemini-4-hydrogen") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.XHIGH)
            id.contains("reason") || id.contains("gpt-5") || id.contains("claude") || id.contains("gemini") || id.contains("grok") || id.contains("qwen") -> listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH)
            else -> emptyList()
        }
        if (levels.isEmpty()) return unsupported("OpenRouter", "OpenRouter only forwards reasoning controls for reasoning-capable models; none are known for this model.")
        return supported("OpenRouter", levels, ReasoningEffort.MEDIUM, ReasoningTransport.CHAT_COMPLETIONS_REASONING_EFFORT, "reasoning_effort", "OpenRouter normalizes reasoning effort across upstream providers; model-specific failures are learned.")
    }

    private fun compatible(id: String): ReasoningCapability {
        val reasoning = id.contains("r1") || id.contains("qwq") || id.contains("reason") || id.contains("thinking")
        if (!reasoning) return unsupported("OpenAI-compatible/local", "Unknown compatible/local models are treated as non-configurable instead of pretending reasoning effort works.")
        return supported("OpenAI-compatible/local", listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH), null, ReasoningTransport.CHAT_COMPLETIONS_REASONING_EFFORT, "reasoning_effort", "Conservative compatible-server profile; unsupported fields are removed after a provider 400.")
    }

    private fun supported(provider: String, levels: List<ReasoningEffort>, default: ReasoningEffort?, transport: ReasoningTransport, parameter: String, notes: String) =
        ReasoningCapability(true, levels.distinct().sortedBy(::rankOf), default, transport, provider, parameter, notes)

    private fun unsupported(provider: String, notes: String) =
        ReasoningCapability(false, emptyList(), null, ReasoningTransport.NONE, provider, "not configurable", notes)

    fun nearest(target: ReasoningEffort, supported: List<ReasoningEffort>): ReasoningEffort? {
        if (supported.isEmpty() || target == ReasoningEffort.ADAPTIVE) return null
        if (target in supported) return target
        val r = rankOf(target)
        return supported.filter { rankOf(it) <= r }.maxByOrNull(::rankOf) ?: supported.minByOrNull(::rankOf)
    }

    /** Local deterministic adaptation: no extra model call, no token cost. */
    fun adaptiveTarget(userText: String, modeBaseline: ReasoningEffort?, operationLevel: AgentOperationLevel): ReasoningEffort {
        val q = userText.lowercase()
        var target = modeBaseline ?: ReasoningEffort.MEDIUM
        val complex = Regex("expert|arquitet|refator|depurar|debug|crash|otimiz|minecraft|bedrock|levi|preloader|cmake|ndk|arm64|complex|difícil|profundo|longo|agente persistente|autônomo|integra|migra").containsMatchIn(q)
        val simple = q.length < 90 && Regex("^(oi|olá|bom dia|boa tarde|boa noite|resuma|traduza|quanto é|o que é|me diga)").containsMatchIn(q.trim())
        if (complex) target = bump(target, 1)
        if (simple && operationLevel == AgentOperationLevel.CHAT) target = reduce(target, 1)
        if (operationLevel == AgentOperationLevel.AGENT_EXPERT) target = maxEffort(target, ReasoningEffort.HIGH)
        if (operationLevel == AgentOperationLevel.PERSISTENT) target = maxEffort(target, ReasoningEffort.MEDIUM)
        return target
    }

    fun resolve(requested: ReasoningEffort, userText: String, modeBaseline: ReasoningEffort?, operationLevel: AgentOperationLevel, capability: ReasoningCapability): ReasoningSelection {
        if (!capability.configurable) return ReasoningSelection(requested, null, requested == ReasoningEffort.ADAPTIVE, capability)
        val target = if (requested == ReasoningEffort.ADAPTIVE) adaptiveTarget(userText, modeBaseline, operationLevel) else requested
        val effective = nearest(target, capability.supported)
        return ReasoningSelection(requested, effective, requested == ReasoningEffort.ADAPTIVE, capability)
    }

    private fun bump(e: ReasoningEffort, steps: Int): ReasoningEffort = shift(e, steps)
    private fun reduce(e: ReasoningEffort, steps: Int): ReasoningEffort = shift(e, -steps)
    private fun shift(e: ReasoningEffort, delta: Int): ReasoningEffort {
        val ordered = listOf(ReasoningEffort.NONE, ReasoningEffort.MINIMAL, ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.XHIGH, ReasoningEffort.MAX)
        val idx = ordered.indexOf(e).takeIf { it >= 0 } ?: ordered.indexOf(ReasoningEffort.MEDIUM)
        return ordered[(idx + delta).coerceIn(0, ordered.lastIndex)]
    }
}

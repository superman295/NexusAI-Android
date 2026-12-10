package com.nexusai.app

/** Conservative provider/model capability adaptation. Unknown compatible/local models stay usable with safe limits. */
data class ModelCapabilityProfile(
    val supportsTools: Boolean,
    val supportsStreaming: Boolean,
    val supportsReasoning: Boolean,
    val supportsWebSearch: Boolean,
    val contextTokens: Int,
    val maxTools: Int,
    val notes: String,
    val reasoningCapability: ReasoningCapability? = null,
)

object ModelCapabilityAdapter {
    private fun baseProfile(mode: AuthMode, model: String, endpointBaseUrl: String = ""): ModelCapabilityProfile {
        val id = model.lowercase()
        return when (mode) {
            AuthMode.CHATGPT, AuthMode.API_KEY -> ModelCapabilityProfile(
                supportsTools = true,
                supportsStreaming = true,
                supportsReasoning = id.startsWith("o") || id.contains("gpt-5") || id.contains("reason"),
                supportsWebSearch = true,
                contextTokens = when {
                    id.contains("mini") || id.contains("nano") -> 128_000
                    else -> 400_000
                },
                maxTools = 256,
                notes = "OpenAI Responses/backend capabilities",
            )
            AuthMode.CLAUDE -> ModelCapabilityProfile(true, true, true, true, 200_000, 256, "Claude tools/streaming/web-search capable when enabled")
            AuthMode.GROK -> ModelCapabilityProfile(true, true, true, false, 131_072, 128, "Grok chat-completions compatible profile")
            AuthMode.GEMINI -> ModelCapabilityProfile(true, true, true, false, 1_000_000, 128, "Gemini OpenAI-compatible endpoint profile")
            AuthMode.VERTEX -> ModelCapabilityProfile(true, true, id.contains("thinking") || id.contains("pro"), false, 1_000_000, 128, "Vertex AI OpenAI-compatible endpoint profile")
            AuthMode.COMPATIBLE -> {
                val gateway = UniversalModelGateway.capabilities(mode, model, endpointBaseUrl)
                ModelCapabilityProfile(
                    supportsTools = gateway.tools != CapabilityState.NO,
                    supportsStreaming = gateway.streaming != CapabilityState.NO,
                    supportsReasoning = gateway.reasoning == CapabilityState.YES,
                    supportsWebSearch = false,
                    contextTokens = gateway.contextTokens,
                    maxTools = gateway.maxTools,
                    notes = "Gateway ${gateway.providerId}: tools=${gateway.tools}, multimodal=${gateway.multimodal}; ${gateway.confidence}",
                )
            }
        }
    }

    fun profile(mode: AuthMode, model: String, endpointBaseUrl: String = ""): ModelCapabilityProfile {
        val reasoning = ReasoningIntelligence.capability(mode, model, endpointBaseUrl)
        val base = baseProfile(mode, model, endpointBaseUrl)
        return base.copy(supportsReasoning = reasoning.configurable, reasoningCapability = reasoning)
    }

    fun adaptWebSearch(requested: Boolean, profile: ModelCapabilityProfile): Boolean = requested && profile.supportsWebSearch

    fun adaptToolLimit(configured: Int, profile: ModelCapabilityProfile): Int = minOf(configured, profile.maxTools).coerceIn(1, 512)

    /** Compatibility helper for older call sites; new runs use [ReasoningIntelligence.resolve]. */
    fun adaptEffort(effort: ReasoningEffort, profile: ModelCapabilityProfile): ReasoningEffort {
        val capability = profile.reasoningCapability ?: return ReasoningEffort.LOW
        return ReasoningIntelligence.nearest(effort, capability.supported) ?: ReasoningEffort.LOW
    }

    fun diagnostics(mode: AuthMode, model: String, endpointBaseUrl: String = ""): String {
        val p = profile(mode, model, endpointBaseUrl)
        return "tools=${p.supportsTools}, streaming=${p.supportsStreaming}, reasoning=${p.supportsReasoning}, webSearch=${p.supportsWebSearch}, context=${p.contextTokens}, maxTools=${p.maxTools}; reasoningParam=${p.reasoningCapability?.parameterLabel}; ${p.notes}"
    }
}

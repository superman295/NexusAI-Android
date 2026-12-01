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
)

object ModelCapabilityAdapter {
    fun profile(mode: AuthMode, model: String): ModelCapabilityProfile {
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
                val localish = id.contains("ollama") || id.contains("llama") || id.contains("qwen") || id.contains("local")
                ModelCapabilityProfile(
                    supportsTools = true,
                    supportsStreaming = true,
                    supportsReasoning = id.contains("r1") || id.contains("reason") || id.contains("qwq"),
                    supportsWebSearch = false,
                    contextTokens = if (localish) 32_768 else 128_000,
                    maxTools = 128,
                    notes = "Conservative OpenAI-compatible/local profile; exact server capabilities may be lower",
                )
            }
        }
    }

    fun adaptWebSearch(requested: Boolean, profile: ModelCapabilityProfile): Boolean = requested && profile.supportsWebSearch

    fun adaptToolLimit(configured: Int, profile: ModelCapabilityProfile): Int = minOf(configured, profile.maxTools).coerceIn(1, 512)

    /** Reasoning effort is left at LOW for models without a reasoning control; callers still send a valid enum-compatible string. */
    fun adaptEffort(effort: ReasoningEffort, profile: ModelCapabilityProfile): ReasoningEffort =
        if (profile.supportsReasoning) effort else ReasoningEffort.LOW

    fun diagnostics(mode: AuthMode, model: String): String {
        val p = profile(mode, model)
        return "tools=${p.supportsTools}, streaming=${p.supportsStreaming}, reasoning=${p.supportsReasoning}, webSearch=${p.supportsWebSearch}, context=${p.contextTokens}, maxTools=${p.maxTools}; ${p.notes}"
    }
}

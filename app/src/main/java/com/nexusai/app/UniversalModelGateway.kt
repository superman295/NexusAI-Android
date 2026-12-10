package com.nexusai.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** Confidence level for a provider capability; UNKNOWN is shown honestly instead of inventing support. */
enum class CapabilityState { YES, NO, UNKNOWN }

enum class GatewayCostTier { FREE_LOCAL, LOW, MEDIUM, HIGH, USAGE_BASED, UNKNOWN }

data class GatewayProviderSpec(
    val id: String,
    val label: String,
    val baseUrl: String = "",
    val keyPageUrl: String = "",
    val setupSummary: String,
    val supportsModelListing: Boolean,
    val defaultContextTokens: Int,
    val defaultMaxTools: Int,
    val toolSupport: CapabilityState,
    val streamingSupport: CapabilityState,
    val multimodalSupport: CapabilityState,
    val reasoningSupport: CapabilityState,
    val costTier: GatewayCostTier,
    val recommendedEconomy: List<String> = emptyList(),
    val recommendedBalanced: List<String> = emptyList(),
    val recommendedAdvanced: List<String> = emptyList(),
)

data class GatewayModelCapabilities(
    val providerId: String,
    val providerLabel: String,
    val model: String,
    val tools: CapabilityState,
    val streaming: CapabilityState,
    val multimodal: CapabilityState,
    val reasoning: CapabilityState,
    val contextTokens: Int,
    val maxTools: Int,
    val costTier: GatewayCostTier,
    val confidence: String,
    val notes: String,
)

data class GatewayDiscoveredModel(
    val id: String,
    val contextTokens: Int? = null,
    val inputCostPerMillionUsd: Double? = null,
    val outputCostPerMillionUsd: Double? = null,
    val tools: CapabilityState = CapabilityState.UNKNOWN,
    val reasoning: CapabilityState = CapabilityState.UNKNOWN,
)

/** Provider-independent registry and normalization layer. It augments the existing AuthMode backends; it does not pretend unknown compatible servers expose capabilities they have not reported. */
object UniversalModelGateway {
    val providers: List<GatewayProviderSpec> = listOf(
        GatewayProviderSpec(
            "openai", "OpenAI API", keyPageUrl = "https://platform.openai.com/api-keys",
            setupSummary = "Requires an OpenAI API key; a ChatGPT subscription does not automatically include API credit.",
            supportsModelListing = true, defaultContextTokens = 400_000, defaultMaxTools = 256,
            toolSupport = CapabilityState.YES, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.YES, reasoningSupport = CapabilityState.YES,
            costTier = GatewayCostTier.USAGE_BASED,
            recommendedEconomy = listOf("gpt-5-mini"), recommendedBalanced = listOf("gpt-5.1"), recommendedAdvanced = listOf("gpt-5.2"),
        ),
        GatewayProviderSpec(
            "anthropic", "Anthropic Claude", keyPageUrl = "https://console.anthropic.com/settings/keys",
            setupSummary = "Requires an Anthropic Console API key; a Claude subscription is separate.",
            supportsModelListing = true, defaultContextTokens = 200_000, defaultMaxTools = 256,
            toolSupport = CapabilityState.YES, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.YES, reasoningSupport = CapabilityState.YES,
            costTier = GatewayCostTier.USAGE_BASED,
            recommendedEconomy = listOf("claude-haiku-4-5"), recommendedBalanced = listOf("claude-sonnet-4-5"), recommendedAdvanced = listOf("claude-opus-4-5"),
        ),
        GatewayProviderSpec(
            "gemini", "Google Gemini", baseUrl = ModelProviders.GEMINI_BASE_URL, keyPageUrl = "https://aistudio.google.com/app/apikey",
            setupSummary = "Requires a Google AI Studio API key; a Gemini app subscription is not necessarily an API key.",
            supportsModelListing = true, defaultContextTokens = 1_000_000, defaultMaxTools = 128,
            toolSupport = CapabilityState.YES, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.YES, reasoningSupport = CapabilityState.YES,
            costTier = GatewayCostTier.USAGE_BASED,
            recommendedEconomy = listOf("gemini-flash-lite-latest"), recommendedBalanced = listOf("gemini-flash-latest"), recommendedAdvanced = listOf("gemini-pro-latest"),
        ),
        GatewayProviderSpec(
            "xai", "xAI Grok", baseUrl = ModelProviders.XAI_BASE_URL, keyPageUrl = "https://console.x.ai/",
            setupSummary = "Requires an xAI Console API key.",
            supportsModelListing = true, defaultContextTokens = 131_072, defaultMaxTools = 128,
            toolSupport = CapabilityState.YES, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.UNKNOWN, reasoningSupport = CapabilityState.YES,
            costTier = GatewayCostTier.USAGE_BASED,
            recommendedBalanced = listOf("grok-4"), recommendedAdvanced = listOf("grok-4"),
        ),
        GatewayProviderSpec(
            "openrouter", "OpenRouter", baseUrl = "https://openrouter.ai/api/v1/", keyPageUrl = "https://openrouter.ai/settings/keys",
            setupSummary = "Requires an OpenRouter key. Capabilities and prices depend on the exact routed model; NEXUS reads model metadata when OpenRouter exposes it.",
            supportsModelListing = true, defaultContextTokens = 128_000, defaultMaxTools = 128,
            toolSupport = CapabilityState.UNKNOWN, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.UNKNOWN, reasoningSupport = CapabilityState.UNKNOWN,
            costTier = GatewayCostTier.USAGE_BASED,
        ),
        GatewayProviderSpec(
            "groq", "Groq", baseUrl = "https://api.groq.com/openai/v1/", keyPageUrl = "https://console.groq.com/keys",
            setupSummary = "Requires a Groq API key; optimized for fast inference. Exact model capabilities depend on the listed model.",
            supportsModelListing = true, defaultContextTokens = 131_072, defaultMaxTools = 128,
            toolSupport = CapabilityState.UNKNOWN, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.UNKNOWN, reasoningSupport = CapabilityState.UNKNOWN,
            costTier = GatewayCostTier.LOW,
        ),
        GatewayProviderSpec(
            "deepseek", "DeepSeek", baseUrl = "https://api.deepseek.com/v1/", keyPageUrl = "https://platform.deepseek.com/api_keys",
            setupSummary = "Requires a DeepSeek Platform API key.",
            supportsModelListing = true, defaultContextTokens = 128_000, defaultMaxTools = 128,
            toolSupport = CapabilityState.YES, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.NO, reasoningSupport = CapabilityState.UNKNOWN,
            costTier = GatewayCostTier.LOW,
            recommendedEconomy = listOf("deepseek-chat"), recommendedBalanced = listOf("deepseek-chat"), recommendedAdvanced = listOf("deepseek-reasoner"),
        ),
        GatewayProviderSpec(
            "qwen", "Qwen / Alibaba Model Studio", baseUrl = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1/", keyPageUrl = "https://modelstudio.console.alibabacloud.com/",
            setupSummary = "Requires an Alibaba Cloud Model Studio/DashScope key. Use the international endpoint outside mainland China; the mainland endpoint can be entered manually when appropriate.",
            supportsModelListing = true, defaultContextTokens = 131_072, defaultMaxTools = 128,
            toolSupport = CapabilityState.YES, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.UNKNOWN, reasoningSupport = CapabilityState.UNKNOWN,
            costTier = GatewayCostTier.USAGE_BASED,
            recommendedEconomy = listOf("qwen-flash"), recommendedBalanced = listOf("qwen-plus"), recommendedAdvanced = listOf("qwen-max"),
        ),
        GatewayProviderSpec(
            "mistral", "Mistral AI", baseUrl = "https://api.mistral.ai/v1/", keyPageUrl = "https://console.mistral.ai/api-keys",
            setupSummary = "Requires a Mistral La Plateforme API key.",
            supportsModelListing = true, defaultContextTokens = 128_000, defaultMaxTools = 128,
            toolSupport = CapabilityState.YES, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.UNKNOWN, reasoningSupport = CapabilityState.UNKNOWN,
            costTier = GatewayCostTier.USAGE_BASED,
        ),
        GatewayProviderSpec(
            "together", "Together AI", baseUrl = "https://api.together.xyz/v1/", keyPageUrl = "https://api.together.ai/settings/api-keys",
            setupSummary = "Requires a Together API key; exact model capabilities depend on the selected open model.",
            supportsModelListing = true, defaultContextTokens = 128_000, defaultMaxTools = 128,
            toolSupport = CapabilityState.UNKNOWN, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.UNKNOWN, reasoningSupport = CapabilityState.UNKNOWN,
            costTier = GatewayCostTier.USAGE_BASED,
        ),
        GatewayProviderSpec(
            "ollama", "Ollama local", baseUrl = "http://localhost:11434/v1/", keyPageUrl = "",
            setupSummary = "Local OpenAI-compatible endpoint. Tool support depends entirely on the loaded local model and server build.",
            supportsModelListing = true, defaultContextTokens = 32_768, defaultMaxTools = 64,
            toolSupport = CapabilityState.UNKNOWN, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.UNKNOWN, reasoningSupport = CapabilityState.UNKNOWN,
            costTier = GatewayCostTier.FREE_LOCAL,
        ),
        GatewayProviderSpec(
            "lmstudio", "LM Studio local", baseUrl = "http://localhost:1234/v1/", keyPageUrl = "",
            setupSummary = "Local OpenAI-compatible endpoint. Tool support depends on the loaded model and server settings.",
            supportsModelListing = true, defaultContextTokens = 32_768, defaultMaxTools = 64,
            toolSupport = CapabilityState.UNKNOWN, streamingSupport = CapabilityState.YES,
            multimodalSupport = CapabilityState.UNKNOWN, reasoningSupport = CapabilityState.UNKNOWN,
            costTier = GatewayCostTier.FREE_LOCAL,
        ),
    )

    fun providerById(id: String): GatewayProviderSpec? = providers.firstOrNull { it.id == id }

    fun detectProvider(mode: AuthMode, compatibleBaseUrl: String = ""): GatewayProviderSpec? = when (mode) {
        AuthMode.CHATGPT, AuthMode.API_KEY -> providerById("openai")
        AuthMode.CLAUDE -> providerById("anthropic")
        AuthMode.GEMINI, AuthMode.VERTEX -> providerById("gemini")
        AuthMode.GROK -> providerById("xai")
        AuthMode.COMPATIBLE -> detectCompatibleProvider(compatibleBaseUrl)
    }

    fun detectCompatibleProvider(baseUrl: String): GatewayProviderSpec? {
        val normalized = baseUrl.trim().lowercase()
        if (normalized.isBlank()) return null
        return providers.firstOrNull { spec ->
            spec.baseUrl.isNotBlank() && normalized.removeSuffix("/") == spec.baseUrl.removeSuffix("/")
        } ?: when {
            "openrouter.ai" in normalized -> providerById("openrouter")
            "groq.com" in normalized -> providerById("groq")
            "deepseek" in normalized -> providerById("deepseek")
            "dashscope" in normalized || "aliyuncs.com" in normalized -> providerById("qwen")
            "mistral.ai" in normalized -> providerById("mistral")
            "together" in normalized -> providerById("together")
            "11434" in normalized -> providerById("ollama")
            "1234" in normalized -> providerById("lmstudio")
            else -> null
        }
    }

    fun capabilities(mode: AuthMode, model: String, compatibleBaseUrl: String = ""): GatewayModelCapabilities {
        val provider = detectProvider(mode, compatibleBaseUrl)
        val id = model.lowercase()
        val baseTools = provider?.toolSupport ?: CapabilityState.UNKNOWN
        val baseStreaming = provider?.streamingSupport ?: CapabilityState.UNKNOWN
        val baseMultimodal = provider?.multimodalSupport ?: CapabilityState.UNKNOWN
        val baseReasoning = provider?.reasoningSupport ?: CapabilityState.UNKNOWN
        val reasoning = when {
            listOf("deepseek-reasoner", "reasoner", "r1", "qwq", "thinking", "o1", "o3", "o4", "gpt-5", "opus", "sonnet").any { it in id } -> CapabilityState.YES
            baseReasoning == CapabilityState.YES && provider?.id in setOf("openai", "anthropic", "gemini", "xai") -> CapabilityState.YES
            else -> baseReasoning
        }
        val multimodal = when {
            listOf("embedding", "tts", "audio", "transcribe").any { it in id } -> CapabilityState.NO
            listOf("vision", "vl", "image", "gpt-4o", "gpt-5", "gemini", "claude", "pixtral").any { it in id } -> CapabilityState.YES
            provider?.id in setOf("ollama", "lmstudio", "openrouter", "groq", "together") -> baseMultimodal
            else -> baseMultimodal
        }
        val context = when {
            "gemini" in id -> 1_000_000
            listOf("mini", "flash", "haiku").any { it in id } && provider?.id in setOf("openai", "anthropic") -> provider?.defaultContextTokens ?: 32_768
            else -> provider?.defaultContextTokens ?: 32_768
        }
        val confidence = when {
            provider == null -> "unknown custom endpoint; capabilities are conservative"
            provider.toolSupport == CapabilityState.UNKNOWN -> "provider/model dependent; validate with a real tool call"
            else -> "provider-level known capabilities plus conservative model heuristics"
        }
        return GatewayModelCapabilities(
            providerId = provider?.id ?: "custom",
            providerLabel = provider?.label ?: "Custom OpenAI-compatible endpoint",
            model = model,
            tools = baseTools,
            streaming = baseStreaming,
            multimodal = multimodal,
            reasoning = reasoning,
            contextTokens = context,
            maxTools = provider?.defaultMaxTools ?: 64,
            costTier = provider?.costTier ?: GatewayCostTier.UNKNOWN,
            confidence = confidence,
            notes = provider?.setupSummary ?: "Custom endpoint. NEXUS only assumes Chat Completions wire compatibility, not tools/multimodal support.",
        )
    }

    fun profileRecommendation(providerId: String, profile: String): String {
        val spec = providerById(providerId) ?: return ""
        val list = when (profile.lowercase()) {
            "economy", "economic", "econômico", "economico" -> spec.recommendedEconomy
            "advanced", "avançado", "avancado" -> spec.recommendedAdvanced
            else -> spec.recommendedBalanced
        }
        return list.firstOrNull().orEmpty()
    }

    fun renderProviders(): String = providers.joinToString("\n") { p ->
        "- ${p.id}: ${p.label} | listing=${p.supportsModelListing} | tools=${p.toolSupport} | streaming=${p.streamingSupport} | context~${p.defaultContextTokens} | cost=${p.costTier} | ${p.setupSummary}"
    }

    fun renderCapabilities(c: GatewayModelCapabilities): String = buildString {
        append(c.providerLabel).append(" (").append(c.providerId).append(")")
        if (c.model.isNotBlank()) append(" model=").append(c.model)
        append("\ncapabilities: tools=").append(c.tools)
            .append(", streaming=").append(c.streaming)
            .append(", multimodal=").append(c.multimodal)
            .append(", reasoning=").append(c.reasoning)
            .append(", context≈").append(c.contextTokens)
            .append(", maxTools≈").append(c.maxTools)
            .append(", cost=").append(c.costTier)
        append("\nconfidence: ").append(c.confidence)
        append("\nnotes: ").append(c.notes)
    }

    /** Rich model discovery currently uses OpenRouter's documented /models metadata; generic compatible servers only expose ids reliably. */
    suspend fun discoverOpenRouterModels(apiKey: String, http: OkHttpClient, baseUrl: String = "https://openrouter.ai/api/v1/"): List<GatewayDiscoveredModel> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/models")
            .header("Authorization", "Bearer $apiKey")
            .header("User-Agent", "NEXUS AI-Android/6.0")
            .get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("model discovery HTTP ${resp.code}")
            val root = Json { ignoreUnknownKeys = true }.parseToJsonElement(resp.body.string()).jsonObject
            val data = root["data"] as? JsonArray ?: return@use emptyList()
            data.mapNotNull { element ->
                val o = element as? JsonObject ?: return@mapNotNull null
                val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val supported = (o["supported_parameters"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }?.map { it.lowercase() }.orEmpty()
                val pricing = o["pricing"] as? JsonObject
                fun price(name: String): Double? = (pricing?.get(name)?.jsonPrimitive?.doubleOrNull
                    ?: pricing?.get(name)?.jsonPrimitive?.contentOrNull?.toDoubleOrNull())?.let { it * 1_000_000.0 }
                GatewayDiscoveredModel(
                    id = id,
                    contextTokens = o["context_length"]?.jsonPrimitive?.intOrNull,
                    inputCostPerMillionUsd = price("prompt"),
                    outputCostPerMillionUsd = price("completion"),
                    tools = if (supported.isEmpty()) CapabilityState.UNKNOWN else if ("tools" in supported) CapabilityState.YES else CapabilityState.NO,
                    reasoning = if (supported.isEmpty()) CapabilityState.UNKNOWN else if ("reasoning" in supported) CapabilityState.YES else CapabilityState.NO,
                )
            }
        }
    }
}

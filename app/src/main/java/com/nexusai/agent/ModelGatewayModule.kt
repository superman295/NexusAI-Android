package com.nexusai.agent

import com.nexusai.app.AuthMode
import com.nexusai.app.CompatibleEndpoints
import com.nexusai.app.ModelProviders
import com.nexusai.app.SettingsStore
import com.nexusai.app.UniversalModelGateway
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient

/** Agent-facing universal model registry, validation and preset configuration. API keys are never accepted as tool arguments or printed back. */
internal class ModelGatewayModule(
    private val settings: SettingsStore,
    private val http: OkHttpClient,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec("model_gateway_catalog", "Show the provider-independent NEXUS Model Gateway registry: supported providers, honest capability confidence, setup pages and cost/profile hints.", schema()),
        ToolSpec("model_gateway_status", "Inspect the currently selected provider/model through the universal capability adapter without exposing credentials.", schema()),
        ToolSpec("model_gateway_validate", "Validate the saved API credential for an API-key provider by listing available models. Never prints the key. Works for API_KEY, CLAUDE, GROK, GEMINI and COMPATIBLE.", schema(props = mapOf("mode" to prop("string", "Optional provider mode; blank means the currently selected mode.")))),
        ToolSpec("model_gateway_configure_preset", "Configure a known OpenAI-compatible provider endpoint such as openrouter, groq, deepseek, qwen, mistral, together, ollama or lmstudio. Keys must still be pasted only in the secure Settings field.", schema(required = listOf("provider"), props = mapOf("provider" to prop("string", "Gateway provider id."), "model" to prop("string", "Optional exact model id to select."), "reuse_saved_key" to prop("boolean", "Only true when the user intentionally reuses the already saved compatible-provider key at this exact new endpoint.")))),
        ToolSpec("model_gateway_discover", "Discover available models for the configured compatible provider. Uses rich OpenRouter metadata when available; otherwise returns ids only because exact capabilities are unknown.", schema(props = mapOf("limit" to prop("integer", "Maximum models to show, default 20.")))),
    )

    override val userText: Set<String> = emptySet()

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "model_gateway_catalog" -> ok(UniversalModelGateway.renderProviders() + "\n\nSecurity: paste keys only in NEXUS Settings/secure fields; never in chat, prompts, workflow JSON or logs.")
            "model_gateway_status" -> status()
            "model_gateway_validate" -> validate(args.str("mode").orEmpty())
            "model_gateway_configure_preset" -> configurePreset(args.requireStr("provider"), args.str("model").orEmpty(), args.bool("reuse_saved_key") == true)
            "model_gateway_discover" -> discover(args.int("limit") ?: 20)
            else -> fail("unknown tool $name")
        }
    } catch (e: IllegalArgumentException) {
        fail("invalid arguments: ${e.message}")
    } catch (e: Exception) {
        fail(e.message ?: "model gateway error")
    }

    private suspend fun status(): ToolResult {
        val mode = settings.authMode.first()
        val model = settings.modelFor(mode).first()
        val endpoint = if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
        val caps = UniversalModelGateway.capabilities(mode, model, endpoint)
        val chosen = UniversalModelGateway.profileRecommendation(caps.providerId, "balanced")
        return ok(
            UniversalModelGateway.renderCapabilities(caps) +
                "\ncurrent mode=$mode model=${model.ifBlank { "(none selected)" }} endpoint=${endpoint.ifBlank { "(built-in provider)" }}" +
                if (chosen.isNotBlank()) "\nbalanced recommendation=$chosen" else "",
        )
    }

    private suspend fun validate(modeText: String): ToolResult {
        val mode = if (modeText.isBlank()) settings.authMode.first() else runCatching { AuthMode.valueOf(modeText.trim().uppercase()) }.getOrNull()
            ?: return fail("unknown mode '$modeText'")
        if (mode == AuthMode.CHATGPT || mode == AuthMode.VERTEX) return fail("$mode uses its own authenticated flow; use the existing sign-in/token test instead of an API-key validation")
        val key = settings.providerKey(mode).first().trim()
        if (key.isBlank()) return fail("no saved API key for $mode; paste it in the secure Settings field first")
        val base = if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
        if (mode == AuthMode.COMPATIBLE && base.isBlank()) return fail("no compatible endpoint configured")
        val models = ModelProviders.listModels(mode, key, http, base)
        audit?.record("MODEL_GATEWAY", "validate", "$mode models=${models.size}")
        val sample = models.take(12).joinToString(", ")
        return ok("Credential validation succeeded for $mode. Models discovered=${models.size}. Sample: $sample")
    }

    private suspend fun configurePreset(providerId: String, model: String, reuseSavedKey: Boolean): ToolResult {
        val spec = UniversalModelGateway.providerById(providerId.trim().lowercase())
            ?: return fail("unknown provider '$providerId'; use model_gateway_catalog")
        if (spec.baseUrl.isBlank()) return fail("${spec.id} is a first-class provider, not an OpenAI-compatible preset; configure it in Settings")
        val parsed = CompatibleEndpoints.parse(spec.baseUrl)
        val base = (parsed as? CompatibleEndpoints.Parsed.Ok)?.baseUrl ?: return fail("preset endpoint invalid")
        val currentMode = settings.authMode.first()
        val currentEndpoint = settings.compatibleBaseUrl.first().trim().trimEnd('/')
        val normalizedBase = base.trim().trimEnd('/')
        val endpointChanged = normalizedBase != currentEndpoint
        val savedKey = settings.providerKey(AuthMode.COMPATIBLE).first().trim()
        val keyReuseRisk = endpointChanged && savedKey.isNotBlank()
        val keyWarning = if (keyReuseRisk) {
            if (reuseSavedKey) " WARNING: you explicitly chose to reuse the already saved key at this new endpoint." else " WARNING: a saved key exists and reuse was not explicitly approved; the provider will not be activated with that key."
        } else ""
        if (!gate.confirm(RiskCategory.CHANGE, "Configure NEXUS to use ${spec.label} at $base${if (model.isNotBlank()) " with model $model" else ""}? API keys are not accepted in chat and must be pasted only in the secure Settings field.$keyWarning")) {
            return ToolResult("DECLINED by user", null, null, null)
        }
        if (keyReuseRisk && currentMode == AuthMode.COMPATIBLE && !reuseSavedKey) {
            return fail("Refusing to repoint the active compatible endpoint while a saved key exists. Either intentionally approve reuse with reuse_saved_key=true after reading the confirmation, or change/remove the key in Settings first; otherwise the old key could be sent to the wrong server.")
        }
        settings.setCompatibleBaseUrl(base)
        val selectedModel = model.trim()
        val existingModel = settings.modelFor(AuthMode.COMPATIBLE).first().trim()
        val modelReady = selectedModel.isNotBlank() || (!endpointChanged && existingModel.isNotBlank())
        val keyReady = spec.keyPageUrl.isBlank() || (savedKey.isNotBlank() && (!keyReuseRisk || reuseSavedKey))
        val activate = modelReady && keyReady
        if (activate) {
            settings.setAuthMode(AuthMode.COMPATIBLE)
            if (selectedModel.isNotBlank()) settings.setModel(selectedModel)
        }
        audit?.record("MODEL_GATEWAY", "configure_preset", spec.id + if (activate) " activated" else " prepared")
        val keyInstruction = if (spec.keyPageUrl.isBlank()) {
            "No remote key is normally needed for this local endpoint."
        } else {
            "Create/copy the key at ${spec.keyPageUrl} and paste it only in Settings → OpenAI-compatible API."
        }
        val modelInstruction = if (selectedModel.isBlank() && endpointChanged) "Choose an exact model for this endpoint before activation." else "Run model_gateway_validate or choose the model in chat."
        return ok(
            if (activate) {
                "Configured and activated ${spec.label} endpoint $base${if (selectedModel.isNotBlank()) " with model $selectedModel" else ""}. $keyInstruction Then run model_gateway_validate."
            } else {
                "Prepared ${spec.label} endpoint $base but did not activate it yet. $keyInstruction $modelInstruction This prevents sending a saved key to the wrong server or interrupting the current task with an incomplete configuration."
            },
        )
    }

    private suspend fun discover(limit: Int): ToolResult {
        val base = settings.compatibleBaseUrl.first()
        if (base.isBlank()) return fail("no compatible endpoint configured")
        val key = settings.providerKey(AuthMode.COMPATIBLE).first().trim()
        val spec = UniversalModelGateway.detectCompatibleProvider(base)
        if (spec?.id == "openrouter" && key.isNotBlank()) {
            val rich = UniversalModelGateway.discoverOpenRouterModels(key, http, base).take(limit.coerceIn(1, 100))
            if (rich.isNotEmpty()) {
                return ok("OpenRouter rich model discovery (${rich.size} shown):\n" + rich.joinToString("\n") { m ->
                    "- ${m.id}: context=${m.contextTokens ?: "?"} tools=${m.tools} reasoning=${m.reasoning} inputCost/M=${m.inputCostPerMillionUsd?.let { "%.3f".format(it) } ?: "?"} outputCost/M=${m.outputCostPerMillionUsd?.let { "%.3f".format(it) } ?: "?"}"
                })
            }
        }
        val models = ModelProviders.listModels(AuthMode.COMPATIBLE, key, http, base).take(limit.coerceIn(1, 100))
        if (models.isEmpty()) return ok("The endpoint answered but no chat-capable model ids were discovered. Exact capabilities cannot be inferred.")
        val caps = UniversalModelGateway.capabilities(AuthMode.COMPATIBLE, models.first(), base)
        return ok("Model ids discovered (${models.size} shown): ${models.joinToString(", ")}\n" + UniversalModelGateway.renderCapabilities(caps))
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
}

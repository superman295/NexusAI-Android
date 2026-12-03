package com.nexusai.agent

import com.nexusai.app.AuthMode
import com.nexusai.app.ReasoningDiagnosticsCenter
import com.nexusai.app.ReasoningEffort
import com.nexusai.app.ReasoningIntelligence
import com.nexusai.app.SettingsStore
import com.nexusai.security.AuditLogStore
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject

/** Model-facing reasoning control: exact support is exposed, and unsupported values are refused before any request. */
internal class ReasoningControlModule(
    private val settings: SettingsStore,
    private val gate: UserGate,
    private val audit: AuditLogStore?,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            val mode = settings.authMode.first()
            val model = settings.model.first()
            val endpoint = if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
            val capability = ReasoningIntelligence.capability(mode, model, endpoint)
            when (name) {
                "reasoning_status" -> {
                    val selected = settings.reasoningEffortFor(mode, model).first()
                    val levels = capability.supported.joinToString(", ") { it.name.lowercase() }.ifEmpty { "none" }
                    val latest = ReasoningDiagnosticsCenter.latest.value?.summary() ?: "no model request recorded in this app process"
                    ok("provider=${capability.providerLabel}\nmodel=$model\nconfigurable=${capability.configurable}\nsupported_levels=$levels\ncurrent_selection=${selected.name.lowercase()}\nparameter=${capability.parameterLabel}\nnotes=${capability.notes}\n\nlatest_request:\n$latest")
                }
                "reasoning_set_effort" -> {
                    val raw = args.requireStr("effort")
                    val effort = ReasoningEffort.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                        ?: return fail("invalid effort; use adaptive or one of the supported levels")
                    if (effort != ReasoningEffort.ADAPTIVE && effort !in capability.supported) {
                        return fail("${capability.providerLabel} model $model does not support ${effort.name.lowercase()}. Supported: " + capability.supported.joinToString(",") { it.name.lowercase() }.ifEmpty { "none" })
                    }
                    val costly = ReasoningIntelligence.rankOf(effort) >= ReasoningIntelligence.rankOf(ReasoningEffort.HIGH)
                    if (costly && !gate.confirm(RiskCategory.MONEY, "Set reasoning effort for $model to ${effort.name.lowercase()}? This can increase latency, reasoning tokens and paid API usage.")) {
                        return ToolResult("DECLINED by user", null, null, null)
                    }
                    settings.setReasoningEffort(effort)
                    audit?.record("REASONING", "effort_changed", "model=$model effort=${effort.name.lowercase()}")
                    ok("reasoning effort for $model set to ${effort.name.lowercase()}")
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        } catch (e: Exception) {
            fail(e.message ?: e.toString())
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("reasoning_status", "Show current provider/model reasoning support, current per-model selection and latest real request diagnostics.", obj()),
            ToolSpec(
                "reasoning_set_effort",
                "Set the current provider/model reasoning effort. Accepted values are adaptive plus only the exact levels supported by that model.",
                obj("effort" to str("adaptive, none, minimal, low, medium, high, xhigh or max."), required = listOf("effort")),
            ),
        )
    }
}

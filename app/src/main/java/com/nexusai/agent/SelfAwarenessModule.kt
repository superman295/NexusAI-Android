package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.risk.RiskGate
import com.nexusai.selfawareness.NexusSelfAwarenessEngine
import kotlinx.serialization.json.JsonObject

/**
 * Exposes Nexus Self-Awareness Engine as native tools so any connected model can inspect,
 * diagnose, and configure authorized Nexus capabilities directly without UI navigation.
 */
internal class SelfAwarenessModule(
    private val engine: NexusSelfAwarenessEngine,
    private val gate: RiskGate,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "nexus_self_inspect", "nexus_self_capabilities" -> ok(engine.architectureOverview())
                "nexus_self_diagnose" -> {
                    val report = engine.diagnoseAll()
                    ok(
                        buildString {
                            append("NEXUS AI ").append(report.appVersion).append(" (").append(report.applicationId).append(")\n")
                            append("autonomy=").append(report.autonomyLevel).append(" kill_switch=").append(report.killSwitchActive).append("\n")
                            append("counts: plugins=").append(report.activePlugins)
                                .append(" skills=").append(report.activeSkills)
                                .append(" objectives=").append(report.persistentObjectives)
                                .append(" bg_tasks=").append(report.backgroundTasks)
                                .append(" remotes=").append(report.remoteServers).append("\n")
                            append("services:\n")
                            report.services.forEach { s ->
                                append("- [").append(s.status).append("] ").append(s.name).append(": ").append(s.detail).append("\n")
                            }
                            if (report.recentErrors.isNotEmpty()) {
                                append("recent_errors:\n")
                                report.recentErrors.forEach { append("- ").append(it).append("\n") }
                            }
                        }.trimEnd(),
                    )
                }
                "nexus_self_configure" -> {
                    val key = args.requireStr("key")
                    val value = args.requireStr("value")
                    val normKey = key.trim().lowercase()
                    val needsConfirm = when {
                        normKey == "autonomy_level" -> true
                        normKey == "kill_switch" && value.trim().lowercase() !in setOf("true", "1", "on", "yes") -> true
                        normKey.startsWith("plugin:") -> true
                        normKey == "daily_budget_usd" -> true
                        else -> false
                    }
                    if (needsConfirm && !gate.confirm(RiskCategory.CHANGE, "Configure NEXUS setting '$key' = '$value'?")) {
                        return declined()
                    }
                    val res = engine.configureFeature(key, value)
                    if (res.startsWith("ERROR:") || res.startsWith("DENIED:")) ToolResult(res, null, null, null) else ok(res)
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: Exception) {
            fail(e.message ?: "self-awareness error")
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("nexus_self_inspect", "Inspect NEXUS AI internal architecture, subsystems, tool families, and security/Android boundaries.", obj()),
            ToolSpec("nexus_self_diagnose", "Run live diagnostics across Termux, GitHub, remote servers, plugins, skills, autonomy, and recent errors.", obj()),
            ToolSpec(
                "nexus_self_configure",
                "Configure, enable, or disable an authorized NEXUS feature without UI navigation (e.g. autonomy_level, kill_switch, plugin:<id>, skill:<id>). Protected security settings are denied.",
                obj(
                    "key" to str("Feature or setting key."),
                    "value" to str("Desired value (e.g. SUPERVISED, true, false)."),
                    required = listOf("key", "value"),
                ),
            ),
        )
    }
}

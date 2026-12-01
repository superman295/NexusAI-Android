package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.persistent.ExternalEventMonitor
import com.nexusai.persistent.ExternalEventMonitorStore
import com.nexusai.risk.RiskCategory
import kotlinx.serialization.json.JsonObject

/** User/agent-managed external API or webhook-inbox monitors. Changes become persistent events; first poll is baseline. */
internal class ExternalEventMonitorModule(
    private val store: ExternalEventMonitorStore,
    private val gate: UserGate? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "external_monitor_upsert" -> {
                val url = args.requireStr("url")
                val event = args.requireStr("event").lowercase()
                val interval = args.int("interval_minutes") ?: 15
                val bearer = args.str("bearer_secret")
                val desc = "Create/update external event monitor for $url -> $event every ${interval}m. HTTPS response changes can wake the persistent agent."
                if (gate?.confirm(RiskCategory.CHANGE, desc) == false) return declined()
                val saved = store.upsert(
                    ExternalEventMonitor(
                        id = args.str("monitor_id") ?: "",
                        name = args.str("name") ?: event,
                        url = url,
                        event = event,
                        intervalMinutes = interval,
                        enabled = args.bool("enabled") ?: true,
                    ),
                    bearerSecret = bearer,
                )
                ok("External monitor ${saved.id} saved for event ${saved.event}. First poll creates a baseline; later changes activate matching objectives.")
            }
            "external_monitor_list" -> {
                val list = store.load()
                if (list.isEmpty()) ok("No external event monitors configured.")
                else ok(list.joinToString("\n\n") { m ->
                    "[${m.id}] ${if (m.enabled) "enabled" else "disabled"} ${m.name}\nurl=${m.url}\nevent=${m.event} interval=${m.intervalMinutes}m bearerSecret=${m.hasBearerSecret} baseline=${m.baselineDone} lastError=${m.lastError.ifBlank { "-" }}"
                })
            }
            "external_monitor_delete" -> {
                val id = args.requireStr("monitor_id")
                if (gate?.confirm(RiskCategory.DELETE, "Delete external event monitor '$id' and its stored bearer credential?") == false) return declined()
                if (store.delete(id)) ok("Deleted external monitor $id.") else fail("Monitor not found")
            }
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: "external monitor error")
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        val SPECS = listOf(
            ToolSpec(
                "external_monitor_upsert",
                "Create or update an HTTPS external API/webhook-inbox monitor. The app polls it at the configured interval and records a persistent event when the response changes. Optional bearer credentials are stored encrypted; first poll is only a baseline.",
                obj(
                    "monitor_id" to str("Optional existing monitor id."),
                    "name" to str("Human-readable monitor name."),
                    "url" to str("HTTPS endpoint or webhook inbox URL; no embedded userinfo credentials."),
                    "event" to str("Lowercase persistent event trigger to record when content changes."),
                    "interval_minutes" to prop("integer", "Polling interval, minimum 15."),
                    "bearer_secret" to str("Optional bearer token stored encrypted. Pass empty to clear; omit to keep."),
                    "enabled" to prop("boolean", "Whether the monitor is enabled."),
                    required = listOf("url", "event"),
                ),
            ),
            ToolSpec("external_monitor_list", "List external event monitors, intervals, baselines and errors without exposing bearer credentials.", obj()),
            ToolSpec("external_monitor_delete", "Delete an external event monitor and its encrypted credential after confirmation.", obj("monitor_id" to str("Monitor id."), required = listOf("monitor_id"))),
        )
    }
}

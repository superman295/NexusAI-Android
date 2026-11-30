package com.phoneuse.agent

import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import com.phoneuse.webapi.LocalApiServerManager
import kotlinx.serialization.json.JsonObject

/** Controls the authenticated loopback API/panel without exposing its bearer token to the model. */
internal class LocalApiModule(
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec("api_status", "Report whether the authenticated loopback local API/web panel is running and its loopback URL. Never returns the bearer token.", schema()),
        ToolSpec("api_start", "Start the loopback-only authenticated local API and web panel after explicit user confirmation.", schema(props = mapOf("port" to prop("integer", "Loopback port, default 8765.")))),
        ToolSpec("api_stop", "Stop the local API/web panel after confirmation.", schema()),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "api_status" -> ok("running=${LocalApiServerManager.running.value}. URL is loopback-only. Manage/copy the bearer token only in the app's API tab; it is intentionally not exposed to the model.")
            "api_start" -> {
                val port = (args.int("port") ?: 8765).coerceIn(1024, 65535)
                if (!gate.confirm(RiskCategory.CHANGE, "Start the loopback-only authenticated local API/web panel on 127.0.0.1:$port? Remote devices cannot reach it unless you explicitly tunnel/proxy it yourself.")) declined()
                else {
                    val url = LocalApiServerManager.start(port)
                    audit?.record("API", "tool_start", url)
                    ok("Local API started at $url. Open the API tab in the Advanced Hub to copy the tokenized panel URL. The token is never exposed to the model.")
                }
            }
            "api_stop" -> {
                if (!gate.confirm(RiskCategory.CHANGE, "Stop the local API/web panel?")) declined()
                else {
                    LocalApiServerManager.stop()
                    ok("Local API stopped.")
                }
            }
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: "local api error")
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)
}

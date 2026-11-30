package com.phoneuse.agent

import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import com.phoneuse.webhooks.OutboundWebhookStore
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Manages signed outbound webhook subscriptions. Secrets are stored locally and never echoed back. */
internal class WebhookModule(
    private val store: OutboundWebhookStore,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec("webhook_list", "List outbound webhook subscriptions without exposing signing secrets.", schema()),
        ToolSpec("webhook_add", "Subscribe an HTTPS (or loopback test) endpoint to task.enqueued/task.completed/task.failed events with optional HMAC-SHA256 secret.", schema(required = listOf("name", "url"), props = mapOf("name" to prop("string", "Subscription name."), "url" to prop("string", "HTTPS endpoint URL; http only for localhost/127.0.0.1."), "secret" to prop("string", "Optional HMAC signing secret."), "events" to prop("array", "Events; default task lifecycle events.")))),
        ToolSpec("webhook_delete", "Delete an outbound webhook subscription after confirmation.", schema(required = listOf("webhook_id"), props = mapOf("webhook_id" to prop("string", "Webhook id.")))),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "webhook_list" -> {
                val hooks = store.load()
                ok(if (hooks.isEmpty()) "No outbound webhooks configured." else hooks.joinToString("\n") { "[${it.id}] ${it.name} url=${it.url} enabled=${it.enabled} events=${it.events.joinToString(",")} secret=${if (it.secret.isBlank()) "none" else "configured-hidden"}" })
            }
            "webhook_add" -> {
                val url = args.requireStr("url")
                val events = args["events"]?.jsonArray?.map { it.jsonPrimitive.content } ?: listOf("task.completed", "task.failed", "task.enqueued")
                if (!gate.confirm(RiskCategory.CHANGE, "Send OpenPhoneUse task lifecycle webhooks to $url? Payloads contain task id/title/status, not prompts by default.")) declined()
                else {
                    val hook = store.add(args.requireStr("name"), url, args.str("secret").orEmpty(), events)
                    audit?.record("WEBHOOK", "add", hook.id)
                    ok("Added webhook ${hook.id} for ${hook.events.joinToString(",")}. Signature header X-OPUA-Signature is sha256 HMAC when a secret is configured.")
                }
            }
            "webhook_delete" -> {
                val id = args.requireStr("webhook_id")
                if (!gate.confirm(RiskCategory.DELETE, "Delete outbound webhook $id?")) declined()
                else ok(if (store.delete(id)) "Deleted webhook $id." else "ERROR: webhook not found")
            }
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) { fail(e.message ?: "webhook error") }

    private fun ok(s: String) = ToolResult(s, null, null, null)
    private fun fail(s: String) = ToolResult("ERROR: $s", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)
}

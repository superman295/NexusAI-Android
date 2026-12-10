package com.nexusai.agent

import com.nexusai.cloud.DevinCloudClient
import com.nexusai.cloud.DevinCloudSession
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.security.AuditLogStore
import com.nexusai.security.SecretRedactor
import kotlinx.serialization.json.JsonObject

/** Official Devin Cloud agent tools. Credentials are configured only in the Hub UI so they are not pasted into chat/tool arguments. */
internal class DevinCloudModule(
    private val client: DevinCloudClient,
    private val readSecret: suspend (String) -> String?,
    private val writeSecret: suspend (String, String?) -> Unit,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "devin_cloud_status" -> ok(status())
            "devin_cloud_test" -> ok(test())
            "devin_cloud_list" -> ok(listSessions(args))
            "devin_cloud_repos" -> ok(listRepositories(args))
            "devin_cloud_create" -> create(args)
            "devin_cloud_get" -> ok(client.getSession(args.requireStr("session_id")).render())
            "devin_cloud_messages" -> ok(messages(args))
            "devin_cloud_send" -> send(args)
            "devin_cloud_terminate" -> terminate(args)
            "devin_cloud_disconnect" -> disconnect()
            else -> fail("unknown tool $name")
        }
    } catch (e: IllegalArgumentException) {
        fail("invalid arguments: ${e.message}")
    } catch (e: Exception) {
        fail(SecretRedactor.redact(e.message ?: e.toString()))
    }

    private suspend fun status(): String {
        val org = readSecret(DevinCloudClient.SECRET_ORG_ID)?.trim().orEmpty()
        val hasToken = !readSecret(DevinCloudClient.SECRET_API_TOKEN).isNullOrBlank()
        return buildString {
            append("Devin Cloud configuration: org_id=")
            append(if (org.isBlank()) "missing" else org)
            append(" token=")
            append(if (hasToken) "saved encrypted" else "missing")
            append("\nCapability: official Devin API v3 sessions (create/list/status/messages/follow-up/terminate).")
            append("\nNot a shell runtime: no arbitrary command execution, direct file transfer, or invented cloud computer.")
            append("\nConfigure credentials only in NEXUS Hub -> Cloud agents; never paste tokens into chat. Prompts and follow-ups leave this device and may consume paid ACUs.")
        }
    }

    private suspend fun test(): String {
        val probe = client.probe()
        audit?.record("DEVIN_CLOUD", "test", "principal=${probe.self.principalType} orgRead=${probe.orgReadOk}")
        return probe.render()
    }

    private suspend fun listSessions(args: JsonObject): String {
        val sessions = client.listSessions(args.int("limit") ?: 10)
        audit?.record("DEVIN_CLOUD", "list", "count=${sessions.size}")
        if (sessions.isEmpty()) return "No Devin Cloud sessions returned for this organization/credential."
        return sessions.joinToString("\n\n") { it.render() }
    }


    private suspend fun listRepositories(args: JsonObject): String {
        val repos = client.listRepositories(limit = args.int("limit") ?: 50, filterName = args.str("filter_name").orEmpty())
        audit?.record("DEVIN_CLOUD", "repos", "count=${repos.size}")
        return if (repos.isEmpty()) {
            "No repositories returned by the official Devin Cloud API for this organization/filter."
        } else {
            "Devin Cloud repositories (use exact full names in repos when creating sessions):\n" + repos.joinToString("\n") { "- " + it.render() }
        }
    }

    private suspend fun create(args: JsonObject): ToolResult {
        val prompt = args.requireStr("prompt")
        DevinCloudClient.validatePrompt(prompt)
        val repos = splitCsv(args.str("repos"))
        val tags = splitCsv(args.str("tags"))
        val title = args.str("title").orEmpty()
        val maxAcu = args.int("max_acu_limit")
        val org = readSecret(DevinCloudClient.SECRET_ORG_ID)?.trim().orEmpty().ifBlank { "configured org" }
        val confirmText = buildString {
            append("Create an external Devin Cloud coding-agent session in ").append(org).append("?")
            append("\nThe prompt, title, repositories and tags will leave this device and the session may consume paid ACUs. Do not include secrets or credentials.")
            if (maxAcu != null) append("\nRequested max_acu_limit=").append(maxAcu)
            args.bool("memory_enabled")?.let { append("\nExternal memory explicitly=").append(it) }
            args.bool("resumable")?.let { append("\nResumable VM explicitly=").append(it) }
            append("\n\nPrompt:\n").append(prompt.take(1_500))
            if (prompt.length > 1_500) append("\n…")
        }
        if (!gate.confirm(RiskCategory.SEND, confirmText)) return declined()
        val session = client.createSession(
            prompt = prompt,
            title = title,
            repos = repos,
            tags = DevinCloudClient.validateTags(tags + "nexus-android"),
            maxAcuLimit = maxAcu,
            devinMode = args.str("devin_mode").orEmpty(),
            memoryEnabled = args.bool("memory_enabled"),
            resumable = args.bool("resumable"),
        )
        audit?.record("DEVIN_CLOUD", "create", "${session.sessionId} promptChars=${prompt.length} repos=${repos.size} maxAcu=${maxAcu ?: "-"}")
        return ok(session.render() + "\nCreated external Devin Cloud session. Poll with devin_cloud_get/devin_cloud_messages; do not assume the task is complete until status/messages provide evidence.")
    }

    private suspend fun messages(args: JsonObject): String {
        val page = client.listMessages(
            sessionId = args.requireStr("session_id"),
            limit = args.int("limit") ?: 50,
            after = args.str("after").orEmpty(),
        )
        audit?.record("DEVIN_CLOUD", "messages", "count=${page.items.size}")
        if (page.items.isEmpty()) return "No messages returned for this Devin Cloud session page."
        val out = StringBuilder()
        var used = 0
        page.items.forEach { msg ->
            val text = SecretRedactor.redact(msg.message)
                .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), "")
                .trim()
            val remaining = (10_000 - used).coerceAtLeast(0)
            if (remaining < 80) return@forEach
            val clipped = text.take(remaining.coerceAtMost(2_000))
            used += clipped.length
            out.append("[").append(msg.source).append("] event=").append(msg.eventId)
                .append(" at=").append(msg.createdAt)
                .append(if (msg.username.isBlank()) "" else " user=" + msg.username)
                .append("\n").append(clipped).append("\n\n")
        }
        if (page.hasNextPage) out.append("has_next_page=true end_cursor=").append(page.endCursor).append('\n')
        return out.toString().trimEnd()
    }

    private suspend fun send(args: JsonObject): ToolResult {
        val sessionId = DevinCloudClient.normalizeSessionId(args.requireStr("session_id"))
        val message = args.requireStr("message")
        DevinCloudClient.validatePrompt(message, label = "message")
        if (!gate.confirm(RiskCategory.SEND, "Send this follow-up instruction to external Devin Cloud session $sessionId? It leaves this device and may consume additional paid ACUs.\n\n${message.take(1_500)}")) return declined()
        client.sendMessage(sessionId, message)
        audit?.record("DEVIN_CLOUD", "send", "$sessionId chars=${message.length}")
        return ok("Follow-up sent to $sessionId. The session may resume automatically if suspended; verify progress with devin_cloud_get/devin_cloud_messages.")
    }

    private suspend fun terminate(args: JsonObject): ToolResult {
        val sessionId = DevinCloudClient.normalizeSessionId(args.requireStr("session_id"))
        val archive = args.bool("archive") == true
        if (!gate.confirm(RiskCategory.DELETE, "Terminate external Devin Cloud session $sessionId? Once terminated it cannot be resumed. archive=$archive")) return declined()
        client.terminateSession(sessionId, archive)
        audit?.record("DEVIN_CLOUD", "terminate", "$sessionId archive=$archive")
        return ok("Termination request accepted for $sessionId. Verify final state with devin_cloud_get; the API documents terminated sessions cannot be resumed.")
    }

    private suspend fun disconnect(): ToolResult {
        if (!gate.confirm(RiskCategory.SECURITY, "Delete the locally stored Devin Cloud org id and API token from this phone? This does not revoke the key in Devin; revoke it in Devin API settings too if it may be compromised.")) return declined()
        writeSecret(DevinCloudClient.SECRET_ORG_ID, null)
        writeSecret(DevinCloudClient.SECRET_API_TOKEN, null)
        audit?.record("DEVIN_CLOUD", "disconnect", "local credentials deleted")
        return ok("Devin Cloud disconnected locally. The credential was not revoked server-side; revoke it in Devin API settings if needed.")
    }

    private fun splitCsv(raw: String?): List<String> = raw.orEmpty().split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        private fun sessionProps(required: List<String>, extra: Map<String, JsonObject> = emptyMap()) = schema(
            required = required,
            props = mapOf(
                "session_id" to prop("string", "Devin Cloud session id, with or without the devin- prefix."),
            ) + extra,
        )

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("devin_cloud_status", "Show local Devin Cloud configuration status and honest capabilities. Does not expose the encrypted token.", schema()),
            ToolSpec("devin_cloud_test", "Validate the saved Devin Cloud credential with official GET /v3/self and report separately whether organization session listing is readable.", schema()),
            ToolSpec("devin_cloud_list", "List real Devin Cloud sessions visible to the configured organization credential using the official v3 API.", schema(props = mapOf("limit" to prop("integer", "Maximum sessions, default 10, max 200.")))),
            ToolSpec("devin_cloud_repos", "List real repositories available to the configured Devin Cloud organization, optionally filtered by name. Use exact repo_full_name values when creating sessions.", schema(props = mapOf("limit" to prop("integer", "Maximum repositories, default 50, max 100."), "filter_name" to prop("string", "Optional case-insensitive substring filter.")))),
            ToolSpec(
                "devin_cloud_create",
                "Create a real external Devin Cloud coding-agent session after explicit user confirmation. The prompt/repositories/tags leave the phone and may consume paid ACUs. Not an arbitrary shell and never use it for secrets.",
                schema(required = listOf("prompt"), props = mapOf(
                    "prompt" to prop("string", "Task prompt for the external Devin session; maximum 30000 characters; never include secrets."),
                    "title" to prop("string", "Optional short session title."),
                    "repos" to prop("string", "Optional comma-separated exact Devin repository identifiers, preferably repo_full_name values returned by devin_cloud_repos."),
                    "tags" to prop("string", "Optional comma-separated tags; nexus-android is added automatically."),
                    "max_acu_limit" to prop("integer", "Optional positive integer maximum ACU limit passed to the official API."),
                    "devin_mode" to prop("string", "Optional official Devin mode name documented by the API; blank uses organization/default behavior."),
                    "memory_enabled" to prop("boolean", "Optional external Devin memory switch for this session; omitted follows the owner settings."),
                    "resumable" to prop("boolean", "Optional resumable VM setting; false requests a disposable session."),
                )),
            ),
            ToolSpec("devin_cloud_get", "Get status, URL, usage and pull requests of one real Devin Cloud session.", sessionProps(listOf("session_id"))),
            ToolSpec("devin_cloud_messages", "Read a bounded page of real messages from a Devin Cloud session. Output is redacted but may still contain project-sensitive text.", sessionProps(listOf("session_id"), mapOf(
                "limit" to prop("integer", "Maximum messages, default 50, max 200."),
                "after" to prop("string", "Pagination cursor returned as end_cursor."),
            ))),
            ToolSpec("devin_cloud_send", "Send a follow-up instruction to an active Devin Cloud session after explicit confirmation; the text leaves the phone.", sessionProps(listOf("session_id", "message"), mapOf("message" to prop("string", "Follow-up instruction; maximum 30000 characters; never include secrets.")))),
            ToolSpec("devin_cloud_terminate", "Terminate a Devin Cloud session after explicit confirmation. Terminated sessions cannot be resumed.", sessionProps(listOf("session_id"), mapOf("archive" to prop("boolean", "Also archive the session when terminating.")))),
            ToolSpec("devin_cloud_disconnect", "Delete locally stored Devin Cloud credentials after confirmation. Does not revoke the server-side API key.", schema()),
        )
    }
}

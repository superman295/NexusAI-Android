package com.nexusai.runtime

import com.nexusai.cloud.DevinCloudClient
import com.nexusai.security.SecretRedactor

/** Devin Cloud is a managed coding-agent surface, not a shell computer. It exposes real sessions as inspectable/cancellable work items. */
class DevinCloudRuntime(
    private val client: DevinCloudClient,
    private val configured: suspend () -> Boolean,
) : UniversalRuntime {
    override suspend fun capabilities(): RuntimeCapabilities {
        val ready = runCatching { configured() }.getOrDefault(false)
        return RuntimeCapabilities(
            id = "devin-cloud",
            type = RuntimeType.CLOUD_AGENT,
            label = "Devin Cloud coding agent",
            available = ready,
            verified = false,
            canShell = false,
            canTransferFiles = false,
            canCancel = ready,
            canPersistAfterPhoneSleeps = true,
            resourceClass = "managed cloud coding-agent sessions controlled by the official Devin v3 API",
            limitations = "No arbitrary shell, no direct file transfer and no invented VM. Create/message sessions with devin_cloud_* tools; runtime_processes exposes sessions and runtime_cancel terminates one after confirmation. External work may consume paid ACUs.",
        )
    }

    override suspend fun execute(request: RuntimeExecutionRequest): RuntimeExecutionResult = RuntimeExecutionResult(
        "devin-cloud",
        request.command,
        -1,
        "",
        "Devin Cloud is not an arbitrary shell runtime. Use devin_cloud_create to start a coding-agent session, then devin_cloud_get/devin_cloud_messages/devin_cloud_send.",
        "devin-cloud-api",
    )

    override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long): RuntimeExecutionResult = RuntimeExecutionResult(
        "devin-cloud",
        "transfer",
        -1,
        "",
        "Devin Cloud does not expose arbitrary runtime file transfer through this integration; use repositories/artifacts or the official attachments API when explicitly implemented.",
        "devin-cloud-api",
    )

    override suspend fun listProcesses(): String {
        if (!runCatching { configured() }.getOrDefault(false)) {
            return "Devin Cloud is not configured. Save the org id and API token in NEXUS Hub -> Cloud agents."
        }
        val sessions = runCatching { client.listSessions(20) }.getOrElse {
            return "ERROR: Devin Cloud session listing failed: ${SecretRedactor.redact(it.message ?: it.toString()).take(500)}"
        }
        if (sessions.isEmpty()) return "No Devin Cloud sessions returned. No cloud work item will be invented."
        return sessions.joinToString("\n") { s ->
            "process=${s.sessionId} running=${s.status in setOf("new", "claimed", "running", "resuming")} state=${s.status}/${s.statusDetail.ifBlank { "-" }} acu=${s.acusConsumed} title=${s.title.replace('\n', ' ').take(120)}"
        }
    }

    override suspend fun processLogs(processId: String, tailLines: Int): String {
        val id = runCatching { DevinCloudClient.normalizeSessionId(processId) }.getOrElse {
            return "ERROR: process id for devin-cloud must be a Devin session id like devin-..."
        }
        val page = runCatching { client.listMessages(id, tailLines.coerceIn(1, 200)) }.getOrElse {
            return "ERROR: Devin Cloud messages could not be read: ${SecretRedactor.redact(it.message ?: it.toString()).take(500)}"
        }
        if (page.items.isEmpty()) return "No messages returned for $id."
        return page.items.takeLast(tailLines.coerceIn(1, 200)).joinToString("\n\n") { m ->
            "[${m.source}] ${m.eventId}\n${SecretRedactor.redact(m.message).take(2_000)}"
        }
    }

    override suspend fun cancelProcess(processId: String): String {
        val id = runCatching { DevinCloudClient.normalizeSessionId(processId) }.getOrElse {
            return "ERROR: refusing to cancel $processId because it is not a valid Devin session id"
        }
        return try {
            client.terminateSession(id, archive = false)
            "Devin Cloud termination request accepted for $id; verify final status with devin_cloud_get because cloud termination is asynchronous."
        } catch (e: Exception) {
            "ERROR: Devin Cloud termination failed for $id: ${SecretRedactor.redact(e.message ?: e.toString()).take(500)}"
        }
    }
}

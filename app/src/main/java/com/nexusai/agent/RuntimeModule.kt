package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.runtime.RuntimeExecutionRequest
import com.nexusai.runtime.RuntimeType
import com.nexusai.runtime.UniversalRuntimeCenter
import com.nexusai.termux.TermuxRiskClassifier
import kotlinx.serialization.json.JsonObject

/** Agent-facing universal runtime tools. They execute only through real registered environments and report unsupported capabilities explicitly. */
internal class RuntimeModule(
    private val center: UniversalRuntimeCenter,
    private val gate: UserGate,
    private val isFeatureGroupDisabled: (String) -> Boolean = { false },
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "runtime_list",
            "List real execution environments (Android sandbox, Termux, configured SSH servers, controlled Docker containers on those servers, GitHub Actions, configured cloud coding agents) with verified/available capabilities and limitations. Use before choosing where to run shell/build/workflow/container/agent work.",
            schema(),
        ),
        ToolSpec(
            "runtime_exec",
            "Execute a shell command in the best real runtime or an explicitly selected runtime. Heavy/long work prefers configured SSH; local work prefers Termux. With runtime_id=github-actions use official workflow operations: workflows|runs|trigger|run|wait|jobs|logs|artifacts|cancel owner/repo ...; Actions is not an arbitrary shell. With runtime_id=docker:<server-id> use controlled operations: status/images/ps/run/start/logs/stop/remove; Docker is not a host shell. Never reports success without the operation result.",
            schema(required = listOf("command"), props = mapOf(
                "command" to prop("string", "Shell command, GitHub Actions operation when runtime_id=github-actions, or controlled Docker operation when runtime_id=docker:<server-id>."),
                "working_dir" to prop("string", "Optional working directory."),
                "timeout_ms" to prop("integer", "Timeout in milliseconds, capped by the bridge."),
                "runtime_id" to prop("string", "Optional exact runtime id or SSH server id."),
                "prefer_remote" to prop("boolean", "Prefer SSH when configured."),
                "long_running" to prop("boolean", "Task should prefer phone-independent execution."),
                "heavy" to prop("boolean", "Heavy compile/render/test load; prefer a server."),
            )),
        ),
        ToolSpec(
            "runtime_transfer",
            "Transfer a file through a real runtime: local copy through Termux, SCP through a configured SSH server, or SCP staging plus verified docker cp through a Docker runtime. Docker targets must use container://nexus-name/absolute/path. Does not simulate cloud storage.",
            schema(required = listOf("local_path", "remote_path", "upload", "runtime_id"), props = mapOf(
                "local_path" to prop("string", "Local path."),
                "remote_path" to prop("string", "Remote/target path; for docker:<server-id> use container://nexus-name/absolute/path."),
                "upload" to prop("boolean", "true uploads local to remote; false downloads."),
                "runtime_id" to prop("string", "Runtime id from runtime_list."),
                "timeout_ms" to prop("integer", "Timeout in milliseconds."),
            )),
        ),
        ToolSpec(
            "runtime_processes",
            "List real process entries exposed by a selected runtime. Termux uses the authenticated localhost bridge; SSH also probes remote processes owned by the SSH user and labels them remote:<pid>. Docker runtimes list containers as container:<nexus-name> and mark non-NEXUS containers not manageable. Unsupported runtimes say so honestly instead of inventing a process table.",
            schema(required = listOf("runtime_id"), props = mapOf("runtime_id" to prop("string", "Runtime id from runtime_list."))),
        ),
        ToolSpec(
            "runtime_logs",
            "Read a real process log tail from a selected runtime when supported, currently the authenticated Termux localhost bridge or Docker logs for manageable nexus-* containers. Detached remote SSH process stdout is not invented; use worker results or explicit remote log redirection.",
            schema(required = listOf("runtime_id", "process_id"), props = mapOf(
                "runtime_id" to prop("string", "Runtime id from runtime_list."),
                "process_id" to prop("string", "Exact process id from runtime_processes."),
                "tail_lines" to prop("integer", "Maximum log lines, default 200."),
            )),
        ),
        ToolSpec(
            "runtime_cancel",
            "Cancel a real process after explicit confirmation when the selected runtime supports it: authenticated Termux localhost bridge processes, matching local ssh/scp transports, or an exact remote:<pid> owned by the SSH user via SIGTERM. Docker runtimes stop only validated nexus-* containers through docker stop. This does not promise forced cleanup beyond what the real transport/OS reports.",
            schema(required = listOf("runtime_id", "process_id"), props = mapOf(
                "runtime_id" to prop("string", "Runtime id from runtime_list."),
                "process_id" to prop("string", "Exact process id from runtime_processes."),
            )),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "runtime_list" -> ok(center.renderCapabilities(center.list()))
            "runtime_exec" -> exec(args)
            "runtime_transfer" -> transfer(args)
            "runtime_processes" -> processes(args)
            "runtime_logs" -> logs(args)
            "runtime_cancel" -> cancel(args)
            else -> fail("unknown tool $name")
        }
    } catch (e: IllegalArgumentException) {
        fail("invalid arguments: ${e.message}")
    } catch (e: Exception) {
        fail(e.message ?: "runtime error")
    }

    private suspend fun exec(args: JsonObject): ToolResult {
        val command = args.requireStr("command")
        val request = RuntimeExecutionRequest(
            command = command,
            workingDir = args.str("working_dir").orEmpty(),
            timeoutMs = (args.int("timeout_ms") ?: 60000).toLong(),
            runtimeId = args.str("runtime_id").orEmpty(),
            preferRemote = args.bool("prefer_remote") == true,
            longRunning = args.bool("long_running") == true,
            heavy = args.bool("heavy") == true,
        )
        val selected = center.select(request) ?: return fail("No shell-capable runtime is available. Android itself is not a shell; configure Termux or a trusted SSH server.")
        featureBlock(selected.second.type)?.let { return fail(it) }
        if (selected.second.type == RuntimeType.CLOUD_AGENT) {
            return fail("Runtime ${selected.second.id} is a managed cloud coding agent, not a shell. Use devin_cloud_create/devin_cloud_send for external agent work.")
        }
        val commandRisk = TermuxRiskClassifier.classify(command)
        val dockerLifecycleMutation = selected.second.type == RuntimeType.CONTAINER && command.trim().matches(Regex("^(stop|remove)\\s+\\S+"))
        val category = if (commandRisk == com.nexusai.termux.CommandRiskLevel.DESTRUCTIVE || dockerLifecycleMutation) RiskCategory.DELETE else RiskCategory.CHANGE
        val confirmText = "Run command on ${selected.second.label} (${selected.second.id})?\n$command"
        if (!gate.confirm(category, confirmText)) return declined()
        val result = selected.first.execute(request)
        return ok(result.render())
    }

    private suspend fun transfer(args: JsonObject): ToolResult {
        val runtimeId = args.requireStr("runtime_id")
        val selected = center.select(RuntimeExecutionRequest("true", runtimeId = runtimeId))
            ?: return fail("Runtime not found or not shell-capable: $runtimeId")
        if (!selected.second.canTransferFiles) return fail("Runtime $runtimeId does not support file transfer.")
        featureBlock(selected.second.type)?.let { return fail(it) }
        val local = args.requireStr("local_path")
        val remote = args.requireStr("remote_path")
        val upload = args.bool("upload") ?: return fail("upload must be true or false")
        val shownDirection = if (upload) "$local -> $remote" else "$remote -> $local"
        if (!gate.confirm(RiskCategory.CHANGE, "${if (upload) "Upload" else "Download"} file through ${selected.second.label}?\n$shownDirection")) return declined()
        val result = selected.first.transfer(local, remote, upload, (args.int("timeout_ms") ?: 60000).toLong())
        return ok(result.render())
    }

    private suspend fun selectedRuntime(runtimeId: String) = center.select(RuntimeExecutionRequest("true", runtimeId = runtimeId))

    private suspend fun processes(args: JsonObject): ToolResult {
        val runtimeId = args.requireStr("runtime_id")
        val selected = selectedRuntime(runtimeId) ?: return fail("Runtime not found or not shell-capable: $runtimeId")
        featureBlock(selected.second.type)?.let { return fail(it) }
        return ok(selected.first.listProcesses())
    }

    private suspend fun logs(args: JsonObject): ToolResult {
        val runtimeId = args.requireStr("runtime_id")
        val selected = selectedRuntime(runtimeId) ?: return fail("Runtime not found or not shell-capable: $runtimeId")
        featureBlock(selected.second.type)?.let { return fail(it) }
        return ok(selected.first.processLogs(args.requireStr("process_id"), args.int("tail_lines") ?: 200))
    }

    private suspend fun cancel(args: JsonObject): ToolResult {
        val runtimeId = args.requireStr("runtime_id")
        val processId = args.requireStr("process_id")
        val selected = selectedRuntime(runtimeId) ?: return fail("Runtime not found or not shell-capable: $runtimeId")
        featureBlock(selected.second.type)?.let { return fail(it) }
        if (!selected.second.canCancel) return fail("Runtime ${selected.second.id} does not expose real process cancellation.")
        val remoteWarning = when {
            processId.trim().startsWith("remote:") -> "\nThis sends SIGTERM to that numeric PID on the remote server; verify the command shown in runtime_processes because the OS may reuse PIDs and child processes are not guaranteed to exit."
            processId.trim().startsWith("container:") -> "\nThis asks Docker to stop that validated nexus-* container; docker stop may escalate after its timeout and container filesystem state is temporary."
            else -> ""
        }
        if (!gate.confirm(RiskCategory.DELETE, "Cancel process $processId on ${selected.second.label} (${selected.second.id})? This can interrupt incomplete work.$remoteWarning")) return declined()
        return ok(selected.first.cancelProcess(processId))
    }

    private fun featureBlock(type: RuntimeType): String? = when (type) {
        RuntimeType.GITHUB_ACTIONS -> if (isFeatureGroupDisabled("github")) "GitHub is disabled in the chat feature panel; enable GitHub before using GitHub Actions." else null
        RuntimeType.CLOUD_AGENT -> if (isFeatureGroupDisabled("agents")) "Cloud agents are disabled in the chat feature panel; enable multi-agent collaboration before using this runtime." else null
        RuntimeType.TERMUX_LOCAL, RuntimeType.SSH_REMOTE, RuntimeType.CONTAINER -> if (isFeatureGroupDisabled("termux")) "Termux and SSH are disabled in the chat feature panel; enable that group before using this runtime." else null
        else -> null
    }

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)
}

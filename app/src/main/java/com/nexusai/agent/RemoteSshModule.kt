package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.remote.RemoteServerProfile
import com.nexusai.remote.RemoteServerStore
import com.nexusai.remote.RemoteSshSupport
import com.nexusai.risk.RiskCategory
import com.nexusai.security.AuditLogStore
import com.nexusai.termux.CommandRiskLevel
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandRequest
import com.nexusai.termux.TermuxRiskClassifier
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonObject

/**
 * SSH remote-computer tools transported through OpenSSH inside Termux. Key authentication only; passwords are
 * deliberately unsupported because BatchMode prevents interactive credential prompts and secrets are never stored.
 */
internal class RemoteSshModule(
    private val store: RemoteServerStore,
    private val termux: TermuxCommandBridge,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "ssh_servers" -> ok(listServers())
                "ssh_save_server" -> saveServer(args)
                "ssh_delete_server" -> deleteServer(args)
                "ssh_scan_host" -> scanHost(args)
                "ssh_trust_host" -> trustHost(args)
                "ssh_test" -> testServer(args)
                "ssh_exec" -> execRemote(args)
                "ssh_batch_exec" -> execBatch(args)
                "ssh_monitor" -> monitor(args)
                "ssh_upload" -> transfer(args, upload = true)
                "ssh_download" -> transfer(args, upload = false)
                "ssh_worker_install" -> workerInstall(args)
                "ssh_worker_start" -> workerSimple(args, RemoteSshSupport.workerStartCommand(), "worker_start", destructive = false)
                "ssh_worker_status" -> workerSimple(args, RemoteSshSupport.workerStatusCommand(), "worker_status", destructive = false)
                "ssh_worker_jobs" -> workerSimple(args, RemoteSshSupport.workerJobsCommand(), "worker_jobs", destructive = false)
                "ssh_worker_stop" -> workerSimple(args, RemoteSshSupport.workerStopCommand(), "worker_stop", destructive = true)
                "ssh_worker_submit" -> workerSubmit(args)
                "ssh_worker_result" -> workerResult(args)
                "ssh_worker_output" -> workerOutput(args)
                "ssh_worker_cancel" -> workerCancel(args)
                else -> fail("unknown tool $name")
            }
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        } catch (e: Exception) {
            fail(e.message ?: e.toString())
        }
    }

    private suspend fun listServers(): String {
        val servers = store.load()
        if (servers.isEmpty()) return "No SSH servers configured. Use ssh_save_server; key authentication via Termux OpenSSH is required."
        return servers.joinToString("\n") { s ->
            "[${s.id}] ${s.name}: ${s.username}@${s.host}:${s.port} key=${s.keyPath.ifBlank { "default/agent" }} cwd=${s.defaultWorkingDir.ifBlank { "-" }}"
        }
    }

    private suspend fun saveServer(args: JsonObject): ToolResult {
        val existingId = args.str("server_id").orEmpty()
        val existing = if (existingId.isBlank()) null else store.get(existingId)
        val profile = RemoteServerProfile(
            id = existingId.ifBlank { java.util.UUID.randomUUID().toString().take(8) },
            name = args.requireStr("name").trim(),
            host = args.requireStr("host").trim(),
            port = args.int("port") ?: existing?.port ?: 22,
            username = args.requireStr("username").trim(),
            keyPath = args.str("key_path") ?: existing?.keyPath.orEmpty(),
            defaultWorkingDir = args.str("default_working_dir") ?: existing?.defaultWorkingDir.orEmpty(),
            notes = args.str("notes") ?: existing?.notes.orEmpty(),
        )
        RemoteServerStore.validate(profile)
        if (!gate.confirm(RiskCategory.CHANGE, "Save SSH server profile ${profile.name} (${profile.username}@${profile.host})? No password or private key will be stored.")) {
            return declined()
        }
        val saved = store.save(profile)
        audit?.record("SSH", "save_server", "${saved.id} ${saved.username}@${saved.host}:${saved.port}")
        return ok("Saved SSH server [${saved.id}] ${saved.name}. Next: ssh_scan_host, show the fingerprint to the user, then ssh_trust_host and ssh_test.")
    }

    private suspend fun deleteServer(args: JsonObject): ToolResult {
        val server = requireServer(args)
        if (!gate.confirm(RiskCategory.DELETE, "Delete SSH server profile ${server.name}?")) return declined()
        val deleted = store.delete(server.id)
        audit?.record("SSH", "delete_server", server.id)
        return if (deleted) ok("Deleted SSH server ${server.name}.") else fail("server not found")
    }

    private suspend fun scanHost(args: JsonObject): ToolResult {
        val server = requireServer(args)
        val result = executeTermux(RemoteSshSupport.scanHostCommand(server.host, server.port), timeoutSec = 20)
        audit?.record("SSH", "scan_host", "${server.host}:${server.port} exit=${result.exitCode}")
        return ok("Host key scan for ${server.host}:${server.port}. Verify this fingerprint out-of-band before trusting it.\n${result.formatForAgent()}")
    }

    private suspend fun trustHost(args: JsonObject): ToolResult {
        val server = requireServer(args)
        if (!gate.confirm(RiskCategory.CHANGE, "Trust the scanned SSH host key for ${server.host}:${server.port} in Termux known_hosts? Verify the fingerprint first.")) return declined()
        val result = executeTermux(RemoteSshSupport.trustHostCommand(server.host, server.port, args.requireStr("expected_fingerprint").trim()), timeoutSec = 20)
        audit?.record("SSH", "trust_host", "${server.host}:${server.port} exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun testServer(args: JsonObject): ToolResult {
        val server = requireServer(args)
        val result = executeRemote(server, "echo ssh_ok && hostname && whoami", timeoutSec = 20)
        audit?.record("SSH", "test_server", "${server.id} exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun execRemote(args: JsonObject): ToolResult {
        val server = requireServer(args)
        val command = args.requireStr("command")
        val risk = TermuxRiskClassifier.classify(command)
        if (!confirmForRisk(risk, "Remote SSH command on ${server.name}: $command")) return declined()
        val result = executeRemote(
            server,
            command,
            workingDir = args.str("working_dir").orEmpty(),
            timeoutSec = args.int("timeout_sec") ?: 120,
        )
        audit?.record("SSH", "exec", "${server.id} exit=${result.exitCode} cmd=${command.take(120)}")
        return ok(result.formatForAgent())
    }

    private suspend fun execBatch(args: JsonObject): ToolResult {
        val ids = (args.str("server_ids") ?: throw ArgException("server_ids required"))
            .split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(ids.size in 2..4) { "server_ids must contain 2-4 comma-separated ids" }
        val servers = ids.map { id -> store.get(id) ?: throw ArgException("SSH server not found: $id") }
        val command = args.requireStr("command")
        val risk = TermuxRiskClassifier.classify(command)
        if (!confirmForRisk(risk, "Run the same remote SSH command on ${servers.joinToString { it.name }}: $command")) return declined()
        val parallel = args.int("parallel") != 0
        val timeoutSec = args.int("timeout_sec") ?: 120
        val results = if (parallel) {
            coroutineScope {
                servers.map { server ->
                    async {
                        server to runCatching {
                            executeRemote(server, command, workingDir = args.str("working_dir").orEmpty(), timeoutSec = timeoutSec)
                        }.getOrElse { throw it }
                    }
                }.map { it.await() }
            }
        } else {
            servers.map { server -> server to executeRemote(server, command, workingDir = args.str("working_dir").orEmpty(), timeoutSec = timeoutSec) }
        }
        audit?.record("SSH", "batch_exec", "${ids.joinToString()} parallel=$parallel")
        return ok(results.joinToString("\n\n") { (server, result) ->
            "===== ${server.name} (${server.id}) exit=${result.exitCode} =====\n${result.formatForAgent(6_000)}"
        })
    }

    private suspend fun monitor(args: JsonObject): ToolResult {
        val server = requireServer(args)
        val result = executeRemote(server, RemoteSshSupport.monitorCommand(), timeoutSec = 30)
        audit?.record("SSH", "monitor", "${server.id} exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun transfer(args: JsonObject, upload: Boolean): ToolResult {
        val server = requireServer(args)
        val localPath = args.requireStr("local_path")
        val remotePath = args.requireStr("remote_path")
        val direction = if (upload) "Upload local file to" else "Download remote file from"
        if (!gate.confirm(RiskCategory.CHANGE, "$direction ${server.name}: local=$localPath remote=$remotePath. SCP uses the verified host key and key authentication.")) return declined()
        val result = executeTermux(RemoteSshSupport.scpCommand(server, localPath, remotePath, upload), timeoutSec = args.int("timeout_sec") ?: 120)
        audit?.record("SSH", if (upload) "upload" else "download", "${server.id} exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun workerInstall(args: JsonObject): ToolResult {
        val server = requireServer(args)
        if (!gate.confirm(RiskCategory.CHANGE, "Install the NEXUS AI file-queue worker under ~/.opua-worker on ${server.name}?")) return declined()
        val result = executeRemote(server, RemoteSshSupport.workerInstallCommand(), timeoutSec = 60)
        audit?.record("SSH", "worker_install", "${server.id} exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun workerSimple(args: JsonObject, remoteCommand: String, action: String, destructive: Boolean): ToolResult {
        val server = requireServer(args)
        if (destructive && !gate.confirm(RiskCategory.CHANGE, "Stop the remote worker on ${server.name}?")) return declined()
        val result = executeRemote(server, remoteCommand, timeoutSec = 40)
        audit?.record("SSH", action, "${server.id} exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun workerSubmit(args: JsonObject): ToolResult {
        val server = requireServer(args)
        val command = args.requireStr("command")
        val jobId = args.str("job_id")?.takeIf { it.isNotBlank() } ?: RemoteSshSupport.newJobId()
        val script = "#!/bin/sh\nset -eu\n${args.str("working_dir")?.takeIf { it.isNotBlank() }?.let { "cd ${RemoteServerStore.shellQuote(it)}\n" }.orEmpty()}$command\n"
        val risk = TermuxRiskClassifier.classify(command)
        if (!confirmForRisk(risk, "Submit remote worker job on ${server.name}: $command")) return declined()
        val result = executeRemote(server, RemoteSshSupport.workerSubmitCommand(jobId, script), timeoutSec = 60)
        audit?.record("SSH", "worker_submit", "${server.id} $jobId exit=${result.exitCode}")
        return ok("worker_job_id=$jobId\n${result.formatForAgent()}")
    }

    private suspend fun workerResult(args: JsonObject): ToolResult {
        val server = requireServer(args)
        val jobId = args.requireStr("job_id")
        val result = executeRemote(server, RemoteSshSupport.workerResultCommand(jobId), timeoutSec = 30)
        audit?.record("SSH", "worker_result", "${server.id} $jobId exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun workerOutput(args: JsonObject): ToolResult {
        val server = requireServer(args)
        val jobId = args.requireStr("job_id")
        val result = executeRemote(server, RemoteSshSupport.workerOutputCommand(jobId, args.int("max_bytes") ?: 12_000), timeoutSec = 30)
        audit?.record("SSH", "worker_output", "${server.id} $jobId exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun workerCancel(args: JsonObject): ToolResult {
        val server = requireServer(args)
        val jobId = args.requireStr("job_id")
        if (!gate.confirm(RiskCategory.DELETE, "Cancel remote worker job $jobId on ${server.name}? This can interrupt incomplete work. The worker sends SIGTERM to the job process group and SIGKILL after a grace period if it does not exit; descendants outside that group may survive.")) return declined()
        val result = executeRemote(server, RemoteSshSupport.workerCancelCommand(jobId), timeoutSec = 30)
        audit?.record("SSH", "worker_cancel", "${server.id} $jobId exit=${result.exitCode}")
        return ok(result.formatForAgent() + "\nCancellation is a request processed by the updated file-queue worker: queued jobs are removed before execution; running jobs receive SIGTERM in their process group, with SIGKILL only after a grace period. Reinstall/restart older workers before relying on cancellation.")
    }

    private suspend fun executeRemote(server: RemoteServerProfile, remoteCommand: String, workingDir: String = "", timeoutSec: Int) =
        executeTermux(
            RemoteSshSupport.sshCommand(server, remoteCommand, workingDir),
            timeoutSec = timeoutSec,
        )

    private suspend fun executeTermux(command: String, timeoutSec: Int) = termux.execute(
        TermuxCommandRequest(
            command = command,
            timeoutMs = (timeoutSec.toLong() * 1000L).coerceIn(5_000L, TermuxCommandRequest.MAX_TIMEOUT_MS),
        ),
    )

    private suspend fun requireServer(args: JsonObject): RemoteServerProfile {
        val id = args.str("server_id") ?: throw ArgException("server_id required")
        return store.get(id) ?: throw ArgException("SSH server not found: $id")
    }

    private suspend fun confirmForRisk(risk: CommandRiskLevel, description: String): Boolean = when (risk) {
        CommandRiskLevel.SAFE -> true
        CommandRiskLevel.MODIFY -> gate.confirm(RiskCategory.CHANGE, description)
        CommandRiskLevel.INSTALL -> gate.confirm(RiskCategory.CHANGE, "Package installation/change requested. $description")
        CommandRiskLevel.DESTRUCTIVE -> gate.confirm(RiskCategory.DELETE, "Potentially destructive remote operation. $description")
    }

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        private fun serverProps(required: List<String>) = schema(
            required = required,
            props = mapOf(
                "server_id" to prop("string", "SSH server id from ssh_servers."),
                "command" to prop("string", "Command or shell script to execute remotely."),
                "working_dir" to prop("string", "Optional remote working directory."),
                "timeout_sec" to prop("integer", "Local execution timeout in seconds."),
                "job_id" to prop("string", "Worker job id."),
                "max_bytes" to prop("integer", "Maximum bytes per live output tail, clamped to 1000-20000."),
                "local_path" to prop("string", "Path visible to Termux on the phone, e.g. shared storage or Termux home."),
                "remote_path" to prop("string", "Path on the remote computer."),
            ),
        )

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("ssh_servers", "List configured SSH remote computers. Uses key authentication through Termux OpenSSH; passwords are not supported or stored.", schema()),
            ToolSpec(
                "ssh_save_server",
                "Create or update an SSH server profile (host, port, user, optional private-key path in Termux). Stores no password/private key.",
                schema(
                    required = listOf("name", "host", "username"),
                    props = mapOf(
                        "server_id" to prop("string", "Existing id to update; blank creates a new server."),
                        "name" to prop("string", "Display name."),
                        "host" to prop("string", "Hostname or IP."),
                        "port" to prop("integer", "SSH port (default 22)."),
                        "username" to prop("string", "Remote username."),
                        "key_path" to prop("string", "Optional private key path inside Termux, e.g. ~/.ssh/id_ed25519 expanded in Termux."),
                        "default_working_dir" to prop("string", "Default remote working directory."),
                        "notes" to prop("string", "Optional notes."),
                    ),
                ),
            ),
            ToolSpec("ssh_delete_server", "Delete an SSH server profile after confirmation.", serverProps(listOf("server_id"))),
            ToolSpec("ssh_scan_host", "Scan and display host key fingerprints for out-of-band verification before trust.", serverProps(listOf("server_id"))),
            ToolSpec("ssh_trust_host", "Append the scanned host key to Termux known_hosts only if it matches the expected SHA256 fingerprint after explicit user confirmation.", schema(required = listOf("server_id", "expected_fingerprint"), props = mapOf("server_id" to prop("string", "SSH server id."), "expected_fingerprint" to prop("string", "SHA256 fingerprint copied from ssh_scan_host after out-of-band verification.")))),
            ToolSpec("ssh_test", "Test SSH connectivity and authentication with a read-only remote command.", serverProps(listOf("server_id"))),
            ToolSpec(
                "ssh_exec",
                "Execute a command on a configured SSH remote computer and return stdout/stderr/exit code. Risky remote commands require user confirmation.",
                serverProps(listOf("server_id", "command")),
            ),
            ToolSpec(
                "ssh_batch_exec",
                "Run the same command across 2-4 configured SSH servers, optionally in parallel (default). Useful for distributed workers/monitoring; not a consensus or distributed filesystem.",
                schema(
                    required = listOf("server_ids", "command"),
                    props = mapOf(
                        "server_ids" to prop("string", "Comma-separated server ids, 2-4."),
                        "command" to prop("string", "Command to execute on every server."),
                        "working_dir" to prop("string", "Optional remote working directory."),
                        "timeout_sec" to prop("integer", "Per-server timeout."),
                        "parallel" to prop("integer", "1 parallel (default), 0 sequential."),
                    ),
                ),
            ),
            ToolSpec("ssh_monitor", "Read remote hostname, uptime, CPU count, load, memory, disk and process count.", serverProps(listOf("server_id"))),
            ToolSpec("ssh_upload", "Upload a file visible to Termux to the remote computer using authenticated SCP after user confirmation.", serverProps(listOf("server_id", "local_path", "remote_path"))),
            ToolSpec("ssh_download", "Download a remote file to a path visible to Termux using authenticated SCP after user confirmation.", serverProps(listOf("server_id", "local_path", "remote_path"))),
            ToolSpec("ssh_worker_install", "Install the small persistent file-queue Python worker under ~/.opua-worker on the remote computer. It opens no network listener.", serverProps(listOf("server_id"))),
            ToolSpec("ssh_worker_start", "Start the remote persistent worker with nohup.", serverProps(listOf("server_id"))),
            ToolSpec("ssh_worker_status", "Read remote worker process, queue/running counts, result counts, and recent log.", serverProps(listOf("server_id"))),
            ToolSpec("ssh_worker_jobs", "List queued, running/orphaned and cancellation-requested remote worker jobs, including PID verification state when metadata exists, without inventing states.", serverProps(listOf("server_id"))),
            ToolSpec("ssh_worker_stop", "Stop the remote worker process after confirmation. This does not promise cleanup of a job already running; use ssh_worker_cancel first when the job itself must stop.", serverProps(listOf("server_id"))),
            ToolSpec("ssh_worker_submit", "Submit a shell command/script to the persistent remote worker queue and return a worker_job_id. Captured output is bounded; jobs that flood output are terminated instead of filling disk.", serverProps(listOf("server_id", "command"))),
            ToolSpec("ssh_worker_result", "Read a queued/running/completed/failed/cancelled/interrupted remote worker job result as JSON.", serverProps(listOf("server_id", "job_id"))),
            ToolSpec("ssh_worker_output", "Read a bounded raw stdout/stderr tail for a worker job while it is still running; final JSON from ssh_worker_result remains authoritative.", serverProps(listOf("server_id", "job_id"))),
            ToolSpec("ssh_worker_cancel", "Request cancellation of a queued/running remote worker job after confirmation; best-effort process-group cleanup, not a guarantee for descendants outside the group.", serverProps(listOf("server_id", "job_id"))),
        )
    }
}

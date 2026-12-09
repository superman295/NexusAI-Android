package com.nexusai.runtime

import com.nexusai.remote.RemoteServerProfile
import com.nexusai.remote.RemoteServerStore
import com.nexusai.remote.RemoteSshSupport
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandResult
import com.nexusai.termux.TermuxCommandRequest
import com.nexusai.github.GitHubClient
import com.nexusai.github.GitHubActionsRunCoordinator
import com.nexusai.security.SecretRedactor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

enum class RuntimeType { ANDROID_LOCAL, TERMUX_LOCAL, SSH_REMOTE, GITHUB_ACTIONS, CUSTOM_REMOTE }

data class RuntimeCapabilities(
    val id: String,
    val type: RuntimeType,
    val label: String,
    val available: Boolean,
    val verified: Boolean,
    val canShell: Boolean,
    val canTransferFiles: Boolean,
    val canCancel: Boolean,
    val canPersistAfterPhoneSleeps: Boolean,
    val resourceClass: String,
    val limitations: String,
)

data class RuntimeExecutionRequest(
    val command: String,
    val workingDir: String = "",
    val timeoutMs: Long = 60_000,
    val runtimeId: String = "",
    val preferRemote: Boolean = false,
    val longRunning: Boolean = false,
    val heavy: Boolean = false,
)

data class RuntimeExecutionResult(
    val runtimeId: String,
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val transport: String,
    val cancelled: Boolean = false,
) {
    val success: Boolean get() = exitCode == 0
    fun render(): String = "runtime=$runtimeId transport=$transport exit=$exitCode\n" +
        (if (stdout.isNotBlank()) "stdout:\n${stdout.take(6000)}\n" else "") +
        (if (stderr.isNotBlank()) "stderr:\n${stderr.take(4000)}" else "")
}

interface UniversalRuntime {
    suspend fun capabilities(): RuntimeCapabilities
    suspend fun execute(request: RuntimeExecutionRequest): RuntimeExecutionResult
    suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long): RuntimeExecutionResult

    /** Real process table exposed by this runtime, or a concise unsupported reason. */
    suspend fun listProcesses(): String = "process listing is not supported by this runtime"

    /** Real process log tail exposed by this runtime, or a concise unsupported reason. */
    suspend fun processLogs(processId: String, tailLines: Int = 200): String = "process logs are not supported by this runtime"

    /** Real process cancellation exposed by this runtime, or a concise unsupported reason. */
    suspend fun cancelProcess(processId: String): String = "process cancellation is not supported by this runtime"
}

/** Android itself is not a POSIX shell runtime. This entry exists to keep capability reporting honest instead of simulating a computer. */
class AndroidLocalRuntime : UniversalRuntime {
    override suspend fun capabilities() = RuntimeCapabilities(
        id = "android",
        type = RuntimeType.ANDROID_LOCAL,
        label = "Android app sandbox",
        available = true,
        verified = true,
        canShell = false,
        canTransferFiles = false,
        canCancel = false,
        canPersistAfterPhoneSleeps = false,
        resourceClass = "constrained mobile app sandbox",
        limitations = "No general shell, no root, no promise of background execution while Android/OEM policy suspends the app.",
    )

    override suspend fun execute(request: RuntimeExecutionRequest) = RuntimeExecutionResult(
        "android", request.command, -1, "", "Android app sandbox does not provide a general shell runtime; select Termux or SSH.", "unsupported",
    )

    override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long) = RuntimeExecutionResult(
        "android", "transfer", -1, "", "Generic file transfer is not implemented as a fake Android shell; use file tools, Termux or SSH.", "unsupported",
    )
}

class TermuxRuntime(private val bridge: TermuxCommandBridge) : UniversalRuntime {
    override suspend fun capabilities(): RuntimeCapabilities {
        val st = runCatching { bridge.status() }.getOrNull()
        val available = st?.let { it.httpBridgeReachable || (it.termuxInstalled && it.runCommandPermissionGranted) } == true
        return RuntimeCapabilities(
            id = "termux",
            type = RuntimeType.TERMUX_LOCAL,
            label = "Termux on this phone",
            available = available,
            verified = st != null,
            canShell = available,
            canTransferFiles = available,
            canCancel = st?.httpBridgeReachable == true,
            canPersistAfterPhoneSleeps = false,
            resourceClass = "mobile ARM64 user-space Linux",
            limitations = when {
                st == null -> "Status probe failed."
                !st.termuxInstalled -> "Termux is not installed."
                !st.runCommandPermissionGranted -> "RUN_COMMAND/allow-external-apps permission is missing."
                !st.httpBridgeReachable -> "RUN_COMMAND fallback works, but process cancellation/log streaming need the authenticated localhost bridge."
                else -> "No root; Android can still suspend or kill long-running local work."
            },
        )
    }

    override suspend fun execute(request: RuntimeExecutionRequest): RuntimeExecutionResult {
        val res = bridge.execute(
            TermuxCommandRequest(
                command = request.command,
                workingDir = request.workingDir,
                timeoutMs = request.timeoutMs.coerceIn(1_000, TermuxCommandRequest.MAX_TIMEOUT_MS),
            ),
        )
        return RuntimeExecutionResult("termux", request.command, res.exitCode, res.stdout, res.stderr, res.transport)
    }

    override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long): RuntimeExecutionResult {
        val (src, dst) = if (upload) localPath to remotePath else remotePath to localPath
        val cmd = "cp -- ${RemoteServerStore.shellQuote(src)} ${RemoteServerStore.shellQuote(dst)}"
        return execute(RuntimeExecutionRequest(cmd, timeoutMs = timeoutMs))
    }

    override suspend fun listProcesses(): String {
        val processes = bridge.listProcesses().sortedWith(compareByDescending<com.nexusai.termux.TermuxProcessInfo> { it.running }.thenByDescending { it.startedAtMs })
        if (processes.isEmpty()) return "No Termux bridge processes are currently known. RUN_COMMAND fallback executions do not expose process handles."
        return processes.joinToString("\n") { p ->
            "process=${p.id} running=${p.running} pid=${p.pid ?: "-"} exit=${p.exitCode ?: "-"} cwd=${p.workingDir.ifBlank { "-" }} command=${p.command.take(220)}"
        }
    }

    override suspend fun processLogs(processId: String, tailLines: Int): String =
        bridge.getProcessLogs(processId, tailLines.coerceIn(1, 1000))

    override suspend fun cancelProcess(processId: String): String = bridge.cancelProcess(processId)
}

internal object SshTransportProcessMatcher {
    fun matches(command: String, target: String, port: Int): Boolean {
        val tokens = shellTokens(command)
        val executable = tokens.firstOrNull() ?: return false
        val isSsh = executable == "ssh"
        val isScp = executable == "scp"
        if (!isSsh && !isScp) return false
        val portFlag = if (isSsh) "-p" else "-P"
        val valueOptions = if (isSsh) SSH_VALUE_OPTIONS else SCP_VALUE_OPTIONS
        val noArgOptions = if (isSsh) SSH_NO_ARG_OPTIONS else SCP_NO_ARG_OPTIONS
        val positional = mutableListOf<String>()
        var correctPort = false
        var index = 1
        while (index < tokens.size) {
            val token = tokens[index]
            when {
                token == portFlag -> {
                    correctPort = tokens.getOrNull(index + 1)?.toIntOrNull() == port
                    index += 2
                }
                token.startsWith(portFlag) && token.length > portFlag.length -> {
                    correctPort = token.removePrefix(portFlag).toIntOrNull() == port
                    index++
                }
                token in valueOptions -> index += 2
                token in noArgOptions -> index++
                token.startsWith("-") -> return false
                else -> {
                    positional += token
                    positional += tokens.drop(index + 1)
                    break
                }
            }
        }
        return correctPort && if (isSsh) {
            positional.firstOrNull() == target
        } else {
            positional.any { it.startsWith("$target:") }
        }
    }

    private fun shellTokens(input: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var escaping = false
        var hasToken = false
        input.forEach { c ->
            when {
                escaping -> {
                    current.append(c)
                    escaping = false
                    hasToken = true
                }
                c == '\\' && quote != '\'' -> {
                    escaping = true
                    hasToken = true
                }
                quote != null -> {
                    if (c == quote) quote = null else current.append(c)
                    hasToken = true
                }
                c == '\'' || c == '"' -> {
                    quote = c
                    hasToken = true
                }
                c.isWhitespace() -> {
                    if (hasToken) {
                        tokens += current.toString()
                        current.clear()
                        hasToken = false
                    }
                }
                else -> {
                    current.append(c)
                    hasToken = true
                }
            }
        }
        if (escaping) current.append('\\')
        if (hasToken) tokens += current.toString()
        return tokens
    }

    private val SSH_VALUE_OPTIONS = setOf("-b", "-c", "-D", "-E", "-e", "-F", "-I", "-i", "-J", "-L", "-l", "-m", "-O", "-o", "-p", "-R", "-S", "-W", "-w")
    private val SCP_VALUE_OPTIONS = setOf("-c", "-D", "-F", "-i", "-J", "-l", "-o", "-P", "-S", "-X")
    private val SSH_NO_ARG_OPTIONS = setOf("-4", "-6", "-A", "-a", "-C", "-f", "-g", "-K", "-k", "-M", "-N", "-n", "-q", "-T", "-t", "-V", "-v", "-x", "-y")
    private val SCP_NO_ARG_OPTIONS = setOf("-3", "-4", "-6", "-A", "-B", "-p", "-q", "-r", "-v")
}

internal object SshRemoteProcessSupport {
    data class RemoteProcess(val pid: Int, val ppid: Int, val state: String, val elapsed: String, val command: String)

    const val BUSYBOX_MARKER = "__NEXUS_BUSYBOX_PS__"
    const val LIST_USER_PROCESSES_COMMAND =
        "tmp=\"${'$'}(mktemp 2>/dev/null)\" || { echo 'ERROR: mktemp failed' >&2; exit 1; }; " +
        "trap 'rm -f \"${'$'}tmp\"' EXIT; " +
        "user=\"${'$'}(id -un 2>/dev/null || id -u 2>/dev/null)\"; " +
        "if ps -u \"${'$'}(id -u)\" -o pid=,ppid=,stat=,etime=,args= >\"${'$'}tmp\" 2>&1; then head -80 \"${'$'}tmp\"; exit 0; fi; " +
        "if [ -n \"${'$'}user\" ] && ps >\"${'$'}tmp\" 2>&1; then echo '$BUSYBOX_MARKER'; { head -1 \"${'$'}tmp\"; awk -v u=\"${'$'}user\" 'NR>1 && ${'$'}2==u' \"${'$'}tmp\"; } | head -80; exit 0; fi; " +
        "echo 'ERROR: remote ps command failed or unsupported' >&2; cat \"${'$'}tmp\" >&2; exit 1"

    fun parseProcessTable(output: String, limit: Int = 40): List<RemoteProcess> {
        val lines = output.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        if (lines.firstOrNull() == BUSYBOX_MARKER) return parseBusyBoxProcessTable(lines.drop(1), limit)
        return lines.mapNotNull { line ->
            val parts = line.split(Regex("\\s+"), limit = 5)
            if (parts.size < 5) return@mapNotNull null
            val pid = parts[0].toIntOrNull() ?: return@mapNotNull null
            val ppid = parts[1].toIntOrNull() ?: return@mapNotNull null
            RemoteProcess(pid, ppid, parts[2], parts[3], parts[4])
        }
            .take(limit)
            .toList()
    }

    /** Parses the common BusyBox `ps` compatibility table. Missing ppid is represented as -1 and missing state/elapsed as -. */
    fun parseBusyBoxProcessTable(lines: List<String>, limit: Int = 40): List<RemoteProcess> {
        val header = lines.firstOrNull()?.split(Regex("\\s+"))?.filter { it.isNotBlank() } ?: return emptyList()
        val pidIndex = header.indexOf("PID")
        val userIndex = header.indexOf("USER")
        val commandIndex = header.indexOfFirst { it == "COMMAND" || it == "CMD" }
        if (pidIndex != 0 || userIndex != 1 || commandIndex <= userIndex) return emptyList()
        val timeIndex = header.indexOf("TIME")
        val statIndex = header.indexOf("STAT")
        return lines.drop(1).mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = commandIndex + 1)
            if (parts.size <= commandIndex) return@mapNotNull null
            val pid = parts[pidIndex].toIntOrNull() ?: return@mapNotNull null
            RemoteProcess(
                pid = pid,
                ppid = -1,
                state = if (statIndex in 0 until commandIndex) parts[statIndex] else "-",
                elapsed = if (timeIndex in 0 until commandIndex) parts[timeIndex] else "-",
                command = parts[commandIndex],
            )
        }
            .take(limit)
            .toList()
    }

    /** Requires the explicit remote: prefix so a numeric remote pid can never be confused with a local bridge handle. */
    fun remotePid(processId: String): Int? {
        val raw = processId.trim().removePrefix("remote:")
        if (raw == processId.trim()) return null
        return raw.toIntOrNull()?.takeIf { it in 2..4_194_304 }
    }

    fun isRemoteId(processId: String): Boolean = processId.trim().startsWith("remote:")

    fun terminateCommand(pid: Int): String {
        require(pid in 2..4_194_304) { "remote pid out of supported range" }
        return "owner=\"${'$'}(stat -c '%u' /proc/$pid 2>/dev/null)\"; " +
            "current=\"${'$'}(id -u 2>/dev/null)\"; " +
            "if [ -z \"${'$'}owner\" ] || [ -z \"${'$'}current\" ]; then echo 'ERROR: remote:$pid not found or process owner cannot be verified' >&2; exit 1; fi; " +
            "if [ \"${'$'}owner\" != \"${'$'}current\" ]; then echo 'ERROR: refusing to signal remote:$pid because it is not owned by the authenticated SSH user' >&2; exit 1; fi; " +
            "if ! kill -TERM $pid 2>/dev/null; then echo 'ERROR: unable to signal remote:$pid (not found or not permitted)' >&2; exit 1; fi; sleep 1; if kill -0 $pid 2>/dev/null; then echo 'remote:$pid termination requested; process still exists and may be ignoring SIGTERM or finishing cleanup'; else echo 'remote:$pid terminated or no longer exists after SIGTERM'; fi"
    }
}

/** SSH runtime executed through the validated local Termux OpenSSH client; passwords are unsupported by design. */
class SshRuntime(
    private val profile: RemoteServerProfile,
    private val termux: TermuxCommandBridge,
    private val termuxRunner: suspend (TermuxCommandRequest) -> TermuxCommandResult = { request -> termux.execute(request) },
) : UniversalRuntime {
    override suspend fun capabilities(): RuntimeCapabilities {
        val termuxStatus = runCatching { termux.status() }.getOrNull()
        val termuxExecutable = termuxStatus?.let { it.httpBridgeReachable || (it.termuxInstalled && it.runCommandPermissionGranted) } == true
        return RuntimeCapabilities(
        id = "ssh:${profile.id}",
        type = RuntimeType.SSH_REMOTE,
        label = "SSH ${profile.name} (${profile.username}@${profile.host})",
        available = true,
        verified = false,
        canShell = true,
        canTransferFiles = true,
        canCancel = termuxExecutable,
        canPersistAfterPhoneSleeps = true,
        resourceClass = "remote Linux server (unknown CPU/memory until probed)",
        limitations = "Configured but not probed; requires network, trusted host key and key/agent auth. Can list and SIGTERM remote processes owned by the SSH user as remote:<pid>; stdout of detached remote processes cannot be recovered unless the command or worker redirected it.",
        )
    }

    override suspend fun execute(request: RuntimeExecutionRequest): RuntimeExecutionResult {
        val ssh = RemoteSshSupport.sshCommand(profile, request.command, request.workingDir)
        val res = termuxRunner(TermuxCommandRequest(ssh, timeoutMs = request.timeoutMs.coerceIn(1_000, TermuxCommandRequest.MAX_TIMEOUT_MS)))
        return RuntimeExecutionResult("ssh:${profile.id}", request.command, res.exitCode, res.stdout, res.stderr, "termux-openssh")
    }

    override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long): RuntimeExecutionResult {
        val scp = RemoteSshSupport.scpCommand(profile, localPath, remotePath, upload)
        val res = termuxRunner(TermuxCommandRequest(scp, timeoutMs = timeoutMs.coerceIn(1_000, TermuxCommandRequest.MAX_TIMEOUT_MS)))
        return RuntimeExecutionResult("ssh:${profile.id}", "scp", res.exitCode, res.stdout, res.stderr, "termux-scp")
    }

    private fun isProfileTransportCommand(command: String): Boolean =
        SshTransportProcessMatcher.matches(command, RemoteServerStore.target(profile), profile.port)

    private suspend fun profileProcess(processId: String) = termux.listProcesses().firstOrNull { p ->
        p.id == processId && isProfileTransportCommand(p.command)
    }

    override suspend fun listProcesses(): String {
        val target = RemoteServerStore.target(profile)
        val local = termux.listProcesses().filter { isProfileTransportCommand(it.command) }
            .sortedWith(compareByDescending<com.nexusai.termux.TermuxProcessInfo> { it.running }.thenByDescending { it.startedAtMs })
        val sections = mutableListOf<String>()
        if (local.isNotEmpty()) {
            sections += local.joinToString("\n") { p ->
                "process=${p.id} running=${p.running} pid=${p.pid ?: "-"} exit=${p.exitCode ?: "-"} transport=termux-openssh command=${SecretRedactor.redactProcessCommand(p.command).take(220)}"
            }
        } else {
            sections += "No local ssh/scp process for $target is currently known to the authenticated Termux bridge."
        }
        val probe = execute(RuntimeExecutionRequest(SshRemoteProcessSupport.LIST_USER_PROCESSES_COMMAND, workingDir = ".", timeoutMs = 25_000))
        if (probe.success) {
            val remote = SshRemoteProcessSupport.parseProcessTable(probe.stdout)
            sections += if (remote.isEmpty() && probe.stdout.lineSequence().firstOrNull()?.trim() == SshRemoteProcessSupport.BUSYBOX_MARKER) {
                "Remote ps fallback on $target returned output in an unsupported or unparseable BusyBox format; no remote process will be invented."
            } else if (remote.isEmpty()) {
                "No remote processes owned by ${profile.username} were reported by ps on $target."
            } else {
                "Remote processes owned by ${profile.username} on $target (bounded ps sample; up to 40 shown; use exact remote:<pid> for cancellation after confirmation):\n" +
                    remote.joinToString("\n") { p ->
                        "process=remote:${p.pid} ppid=${if (p.ppid > 0) p.ppid.toString() else "unknown"} state=${p.state} elapsed=${p.elapsed} command=${SecretRedactor.redactProcessCommand(p.command).take(220)}"
                    }
            }
        } else {
            sections += "Remote process probe failed: ${SecretRedactor.redact((probe.stderr.ifBlank { probe.stdout }).ifBlank { "unknown SSH/ps error" }).take(500)}"
        }
        return sections.joinToString("\n")
    }

    override suspend fun processLogs(processId: String, tailLines: Int): String {
        if (SshRemoteProcessSupport.isRemoteId(processId)) {
            return "ERROR: stdout/stderr of detached remote process $processId is not recoverable through ps/SSH. Use the SSH worker result tools or redirect output to a remote log file when launching long work."
        }
        profileProcess(processId) ?: return "ERROR: process $processId is not a known ssh/scp process for ${RemoteServerStore.target(profile)}"
        return termux.getProcessLogs(processId, tailLines.coerceIn(1, 1000))
    }

    override suspend fun cancelProcess(processId: String): String {
        val remotePid = SshRemoteProcessSupport.remotePid(processId)
        if (remotePid != null) {
            val result = execute(RuntimeExecutionRequest(SshRemoteProcessSupport.terminateCommand(remotePid), workingDir = ".", timeoutMs = 20_000))
            val detail = SecretRedactor.redact((result.stdout + if (result.stderr.isNotBlank()) "\n" + result.stderr else "").trim())
            return if (result.success) detail.ifBlank { "remote:$remotePid SIGTERM sent" } else {
                "ERROR: remote cancellation failed for remote:$remotePid: ${detail.ifBlank { "unknown SSH/kill error" }}"
            }
        }
        if (SshRemoteProcessSupport.isRemoteId(processId)) return "ERROR: invalid remote process id $processId; use remote:<numeric pid> from runtime_processes"
        profileProcess(processId) ?: return "ERROR: refusing to cancel $processId because it is not a known ssh/scp process for ${RemoteServerStore.target(profile)}"
        return termux.cancelProcess(processId)
    }
}


internal data class GitHubActionsCommand(val operation: String, val repo: String, val argument: String = "", val ref: String = "", val limit: Int = 10, val inputsJson: String = "", val waitSeconds: Int = 600)

private fun normalizeWorkflowInputs(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.length >= 2 && trimmed.first() == '\'' && trimmed.last() == '\'') {
        val inner = trimmed.substring(1, trimmed.length - 1).trim()
        if (inner.startsWith("{")) return inner
    }
    if (trimmed.length >= 2 && trimmed.first() == '"' && trimmed.last() == '"') {
        val inner = trimmed.substring(1, trimmed.length - 1).trim()
        if (inner.startsWith("{")) return inner
    }
    return trimmed
}

private fun looksLikeWorkflowInputs(rest: String): Boolean {
    val x = rest.trimStart()
    return x.startsWith("{") || x.startsWith("'{") || x.startsWith("\"{")
}

internal fun parseGitHubActionsCommand(command: String): GitHubActionsCommand? {
    val trimmedCommand = command.trim()
    val t = trimmedCommand.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (t.size < 2) return null
    val op = t[0].lowercase()
    val repo = t[1]
    if (!repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) return null
    if (op == "trigger" || op == "run") {
        val match = Regex("^(?:trigger|run)\\s+(\\S+)\\s+(\\S+)(?:\\s+([\\s\\S]+))?$", RegexOption.IGNORE_CASE).find(trimmedCommand) ?: return null
        val workflow = match.groupValues[2]
        var rest = match.groupValues.getOrNull(3).orEmpty().trim()
        var waitSeconds = 600
        val waitMatch = Regex("(?:^|\\s+)wait=(\\d+)$", RegexOption.IGNORE_CASE).find(rest)
        if (waitMatch != null) {
            waitSeconds = waitMatch.groupValues[1].toIntOrNull() ?: 600
            rest = rest.substring(0, waitMatch.range.first).trimEnd()
        }
        var ref = ""
        var inputs = ""
        if (rest.isNotBlank()) {
            if (looksLikeWorkflowInputs(rest)) {
                inputs = rest
            } else {
                val splitAt = rest.indexOfFirst { it.isWhitespace() }
                if (splitAt < 0) {
                    ref = rest
                } else {
                    ref = rest.substring(0, splitAt)
                    inputs = rest.substring(splitAt).trim()
                }
            }
        }
        return GitHubActionsCommand(
            operation = op,
            repo = repo,
            argument = workflow,
            ref = ref,
            inputsJson = normalizeWorkflowInputs(inputs),
            waitSeconds = waitSeconds,
        )
    }
    return when (op) {
        "workflows", "runs", "jobs", "logs", "artifacts", "cancel", "wait" -> GitHubActionsCommand(
            operation = op,
            repo = repo,
            argument = t.getOrNull(2).orEmpty(),
            ref = t.getOrNull(3).orEmpty(),
            limit = t.getOrNull(2)?.toIntOrNull() ?: 10,
        )
        else -> null
    }
}

/** Official GitHub Actions execution surface. It is intentionally workflow oriented, not a fake arbitrary remote shell. */
class GitHubActionsRuntime(
    private val client: GitHubClient,
    private val hasToken: suspend () -> Boolean,
) : UniversalRuntime {
    private val runCoordinator = GitHubActionsRunCoordinator(client)
    override suspend fun capabilities(): RuntimeCapabilities {
        val token = runCatching { hasToken() }.getOrDefault(false)
        return RuntimeCapabilities(
            id = "github-actions",
            type = RuntimeType.GITHUB_ACTIONS,
            label = "GitHub Actions cloud workflows",
            available = token,
            verified = false,
            canShell = false,
            canTransferFiles = false,
            canCancel = token,
            canPersistAfterPhoneSleeps = true,
            resourceClass = "GitHub-hosted or self-hosted CI runners selected by the repository workflow",
            limitations = "Official workflow API only; no arbitrary shell or file transfer. Commands use: workflows|runs|trigger|run|wait|jobs|logs|artifacts|cancel owner/repo ...; trigger/run accept optional compact/quoted inputs-json after ref; run accepts trailing wait=seconds and matches the newest workflow/branch run after dispatch",
        )
    }

    override suspend fun execute(request: RuntimeExecutionRequest): RuntimeExecutionResult {
        val parsed = parseGitHubActionsCommand(request.command)
            ?: return RuntimeExecutionResult("github-actions", request.command, -1, "", "Use one of: workflows owner/repo; runs owner/repo [limit]; trigger owner/repo workflow.yml [ref] [inputs-json]; run owner/repo workflow.yml [ref] [inputs-json] [wait=seconds]; wait owner/repo runId [seconds]; jobs owner/repo runId; logs owner/repo jobId; artifacts owner/repo runId; cancel owner/repo runId.", "github-actions-api")
        val (owner, repo) = parsed.repo.split('/', limit = 2)
        return try {
            val output = when (parsed.operation) {
                "workflows" -> client.listWorkflows(owner, repo, parsed.argument.toIntOrNull() ?: 30).joinToString("\n") { "workflow=${it.path.substringAfterLast('/')} name=${it.name} state=${it.state} ${it.htmlUrl}" }.ifBlank { "No workflows found." }
                "runs" -> client.listWorkflowRuns(owner, repo, parsed.limit).joinToString("\n") { "run=${it.id} ${it.name} [${it.status}/${it.conclusion ?: "-"}] branch=${it.branch} ${it.htmlUrl}" }.ifBlank { "No workflow runs found." }
                "trigger" -> {
                    val workflow = parsed.argument.ifBlank { return RuntimeExecutionResult("github-actions", request.command, -1, "", "workflow file is required", "github-actions-api") }
                    val inputs = if (parsed.inputsJson.isBlank()) {
                        null
                    } else {
                        runCatching { Json.parseToJsonElement(parsed.inputsJson) as? JsonObject }.getOrNull()
                            ?: return RuntimeExecutionResult("github-actions", request.command, -1, "", "inputs-json must be a JSON object", "github-actions-api")
                    }
                    val ref = parsed.ref.ifBlank { client.getRepo(owner, repo).defaultBranch.ifBlank { "main" } }
                    client.triggerWorkflow(owner, repo, workflow, ref, inputs)
                }
                "run" -> {
                    val workflow = parsed.argument.ifBlank { return RuntimeExecutionResult("github-actions", request.command, -1, "", "workflow file is required", "github-actions-api") }
                    val inputs = if (parsed.inputsJson.isBlank()) {
                        null
                    } else {
                        runCatching { Json.parseToJsonElement(parsed.inputsJson) as? JsonObject }.getOrNull()
                            ?: return RuntimeExecutionResult("github-actions", request.command, -1, "", "inputs-json must be a JSON object", "github-actions-api")
                    }
                    val ref = parsed.ref.ifBlank { client.getRepo(owner, repo).defaultBranch.ifBlank { "main" } }
                    "workflow dispatch accepted; matched newest workflow/branch run created after dispatch\n" +
                        runCoordinator.dispatchAndWait(owner, repo, workflow, ref, inputs, parsed.waitSeconds).render()
                }
                "wait" -> {
                    val runId = parsed.argument.toLongOrNull() ?: return RuntimeExecutionResult("github-actions", request.command, -1, "", "numeric run id is required", "github-actions-api")
                    runCoordinator.waitForRun(owner, repo, runId, parsed.ref.toIntOrNull() ?: 600).render()
                }
                "jobs" -> {
                    val runId = parsed.argument.toLongOrNull() ?: return RuntimeExecutionResult("github-actions", request.command, -1, "", "numeric run id is required", "github-actions-api")
                    client.getWorkflowJobs(owner, repo, runId)
                }
                "logs" -> {
                    val jobId = parsed.argument.toLongOrNull() ?: return RuntimeExecutionResult("github-actions", request.command, -1, "", "numeric job id is required", "github-actions-api")
                    client.getJobLogs(owner, repo, jobId)
                }
                "cancel" -> {
                    val runId = parsed.argument.toLongOrNull() ?: return RuntimeExecutionResult("github-actions", request.command, -1, "", "numeric run id is required", "github-actions-api")
                    client.cancelWorkflowRun(owner, repo, runId)
                }
                "artifacts" -> {
                    val runId = parsed.argument.toLongOrNull() ?: return RuntimeExecutionResult("github-actions", request.command, -1, "", "numeric run id is required", "github-actions-api")
                    client.listArtifacts(owner, repo, runId).joinToString("\n") { "artifact=${it.id} name=${it.name} bytes=${it.sizeInBytes} expired=${it.expired}" }.ifBlank { "No artifacts for run $runId." }
                }
                else -> "unsupported operation"
            }
            RuntimeExecutionResult("github-actions", request.command, 0, output, "", "github-actions-api")
        } catch (e: Exception) {
            RuntimeExecutionResult("github-actions", request.command, -1, "", e.message ?: "GitHub Actions request failed", "github-actions-api")
        }
    }

    override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long): RuntimeExecutionResult =
        RuntimeExecutionResult("github-actions", "artifact transfer", -1, "", "GitHub Actions does not expose arbitrary runtime file transfer; use github_actions_artifacts with owner/repo for real artifact downloads.", "github-actions-api")
}

class UniversalRuntimeCenter(
    private val localRuntimes: List<UniversalRuntime> = emptyList(),
    private val runtimeProvider: suspend () -> List<UniversalRuntime> = { localRuntimes },
) {
    suspend fun list(): List<RuntimeCapabilities> = runtimeProvider().map { runCatching { it.capabilities() }.getOrElse { AndroidLocalRuntime().capabilities() } }

    suspend fun select(request: RuntimeExecutionRequest): Pair<UniversalRuntime, RuntimeCapabilities>? {
        val withCaps = runtimeProvider().mapNotNull { rt ->
            runCatching { rt to rt.capabilities() }.getOrNull()
        }
        if (request.runtimeId.isNotBlank()) {
            return withCaps.firstOrNull { it.second.id == request.runtimeId || it.second.id.removePrefix("ssh:") == request.runtimeId }
        }
        val shellCapable = withCaps.filter { it.second.available && it.second.canShell }
        if (shellCapable.isEmpty()) return null
        val remote = shellCapable.firstOrNull { it.second.type == RuntimeType.SSH_REMOTE }
        val termux = shellCapable.firstOrNull { it.second.type == RuntimeType.TERMUX_LOCAL }
        return when {
            request.preferRemote || request.heavy || request.longRunning -> remote ?: termux ?: shellCapable.first()
            else -> termux ?: remote ?: shellCapable.first()
        }
    }

    fun renderCapabilities(items: List<RuntimeCapabilities>): String = buildString {
        append("NEXUS universal runtime registry\n")
        items.forEach { c ->
            append("- ").append(c.id).append(" [").append(c.type).append("] available=").append(c.available)
                .append(" verified=").append(c.verified)
                .append(" shell=").append(c.canShell)
                .append(" transfer=").append(c.canTransferFiles)
                .append(" cancel=").append(c.canCancel)
                .append(" phoneIndependent=").append(c.canPersistAfterPhoneSleeps)
                .append(" resource=").append(c.resourceClass)
                .append("\n  limitations: ").append(c.limitations).append('\n')
        }
    }.trimEnd()
}

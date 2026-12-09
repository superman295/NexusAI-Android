package com.nexusai.runtime

import com.nexusai.remote.RemoteServerProfile
import com.nexusai.remote.RemoteServerStore
import com.nexusai.remote.RemoteSshSupport
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandRequest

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
}

/** SSH runtime executed through the validated local Termux OpenSSH client; passwords are unsupported by design. */
class SshRuntime(private val profile: RemoteServerProfile, private val termux: TermuxCommandBridge) : UniversalRuntime {
    override suspend fun capabilities(): RuntimeCapabilities {
        val termuxStatus = runCatching { termux.status() }.getOrNull()
        return RuntimeCapabilities(
        id = "ssh:${profile.id}",
        type = RuntimeType.SSH_REMOTE,
        label = "SSH ${profile.name} (${profile.username}@${profile.host})",
        available = true,
        verified = false,
        canShell = true,
        canTransferFiles = true,
        canCancel = termuxStatus?.httpBridgeReachable == true,
        canPersistAfterPhoneSleeps = true,
        resourceClass = "remote Linux server (unknown CPU/memory until probed)",
        limitations = "Configured but not probed; requires network, trusted host key and key/agent auth. Cancellation needs the authenticated localhost Termux bridge; exact remote process cleanup depends on the remote shell.",
        )
    }

    override suspend fun execute(request: RuntimeExecutionRequest): RuntimeExecutionResult {
        val ssh = RemoteSshSupport.sshCommand(profile, request.command, request.workingDir)
        val res = termux.execute(TermuxCommandRequest(ssh, timeoutMs = request.timeoutMs.coerceIn(1_000, TermuxCommandRequest.MAX_TIMEOUT_MS)))
        return RuntimeExecutionResult("ssh:${profile.id}", request.command, res.exitCode, res.stdout, res.stderr, "termux-openssh")
    }

    override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long): RuntimeExecutionResult {
        val scp = RemoteSshSupport.scpCommand(profile, localPath, remotePath, upload)
        val res = termux.execute(TermuxCommandRequest(scp, timeoutMs = timeoutMs.coerceIn(1_000, TermuxCommandRequest.MAX_TIMEOUT_MS)))
        return RuntimeExecutionResult("ssh:${profile.id}", "scp", res.exitCode, res.stdout, res.stderr, "termux-scp")
    }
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

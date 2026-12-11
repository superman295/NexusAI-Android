package com.nexusai.termux

import kotlinx.serialization.Serializable

enum class TermuxTransportMode {
    AUTO,
    HTTP_BRIDGE,
    RUN_COMMAND_INTENT,
}

enum class CommandRiskLevel {
    SAFE,
    MODIFY,
    INSTALL,
    DESTRUCTIVE,
}

@Serializable
data class TermuxCommandRequest(
    val command: String,
    val args: List<String> = emptyList(),
    val workingDir: String = DEFAULT_WORKDIR,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val background: Boolean = false,
    val env: Map<String, String> = emptyMap(),
) {
    companion object {
        const val DEFAULT_WORKDIR = "/data/data/com.termux/files/home"
        const val DEFAULT_TIMEOUT_MS = 60_000L
        const val MAX_TIMEOUT_MS = 600_000L
    }
}

@Serializable
data class TermuxCommandResult(
    val id: String,
    val command: String,
    val workingDir: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean = false,
    val cancelled: Boolean = false,
    val durationMs: Long = 0L,
    val transport: String = "http",
    val backgroundPid: Int? = null,
) {
    val isSuccess: Boolean get() = exitCode == 0 && !timedOut && !cancelled

    fun formatForAgent(maxChars: Int = 16_000): String {
        val sb = StringBuilder()
        sb.append("id: ").append(id)
        sb.append(" | exit: ").append(exitCode)
        sb.append(" | duration: ").append(durationMs).append("ms")
        sb.append(" | transport: ").append(transport)
        if (backgroundPid != null) sb.append(" | pid: ").append(backgroundPid)
        if (timedOut) sb.append(" | TIMED_OUT")
        if (cancelled) sb.append(" | CANCELLED")
        if (stdout.isNotBlank()) {
            sb.append("\n--- stdout ---\n").append(truncate(stdout, maxChars / 2))
        }
        if (stderr.isNotBlank()) {
            sb.append("\n--- stderr ---\n").append(truncate(stderr, maxChars / 2))
        }
        if (stdout.isBlank() && stderr.isBlank()) {
            sb.append("\n(no output)")
        }
        return sb.toString()
    }

    private fun truncate(text: String, limit: Int): String =
        if (text.length <= limit) text
        else text.take(limit / 2) + "\n... [${text.length - limit} chars omitted] ...\n" + text.takeLast(limit / 2)
}

@Serializable
data class TermuxMcpBridgeResult(
    val success: Boolean,
    val httpCode: Int = 0,
    val body: String = "",
    val error: String = "",
)

@Serializable
data class TermuxBinaryWriteResult(
    val success: Boolean,
    val path: String = "",
    val bytes: Long = 0L,
    val sha256: String = "",
    val error: String = "",
)

@Serializable
data class TermuxBinaryReadResult(
    val success: Boolean,
    val path: String = "",
    val localPath: String = "",
    val bytes: Long = 0L,
    val sha256: String = "",
    val error: String = "",
)

@Serializable
data class TermuxProcessInfo(
    val id: String,
    val command: String,
    val workingDir: String,
    val pid: Int? = null,
    val running: Boolean,
    val startedAtMs: Long,
    val exitCode: Int? = null,
    val recovered: Boolean = false,
    val completionUnknown: Boolean = false,
    val cancelled: Boolean = false,
    val timedOut: Boolean = false,
    val journalLimited: Boolean = false,
    val queued: Boolean = false,
)

@Serializable
data class TermuxProcessLog(
    val id: String,
    val running: Boolean,
    val exitCode: Int?,
    val stdout: String,
    val stderr: String,
    val recovered: Boolean = false,
    val completionUnknown: Boolean = false,
    val cancelled: Boolean = false,
    val timedOut: Boolean = false,
    val journalLimited: Boolean = false,
    val queued: Boolean = false,
)

@Serializable
data class TermuxBridgeConfig(
    val mode: TermuxTransportMode = TermuxTransportMode.AUTO,
    val bridgeUrl: String = DEFAULT_BRIDGE_URL,
    val enabled: Boolean = true,
    val defaultTimeoutMs: Long = TermuxCommandRequest.DEFAULT_TIMEOUT_MS,
    val defaultWorkingDir: String = TermuxCommandRequest.DEFAULT_WORKDIR,
) {
    companion object {
        const val DEFAULT_BRIDGE_URL = "http://127.0.0.1:18765"
        const val SECRET_BRIDGE_TOKEN = "termux_bridge_token"
    }
}

@Serializable
data class TermuxStatus(
    val termuxInstalled: Boolean,
    val runCommandPermissionGranted: Boolean,
    val httpBridgeReachable: Boolean,
    val httpBridgeUrl: String,
    val activeProcesses: Int,
)

/**
 * Classifies shell commands so destructive or package-installing operations always ask the user first.
 */
object TermuxRiskClassifier {
    private val destructivePatterns = listOf(
        Regex("""(?i)\brm\s+(-[a-zA-Z]*r[a-zA-Z]*|-[a-zA-Z]*f[a-zA-Z]*|--recursive|--force)\b"""),
        Regex("""(?i)\b(mkfs|dd\s+if=|shred|wipefs|fdisk|parted|reboot|poweroff|shutdown)\b"""),
        Regex("""(?i)\bchmod\s+(-R\s+)?777\s+/"""),
        Regex("""(?i)\bgit\s+(push\s+.*(-f|--force)|reset\s+--hard|clean\s+-[a-zA-Z]*f|branch\s+-D)\b"""),
        Regex("""(?i)\b(curl|wget)\b[^|]*\|\s*(sh|bash|zsh|python3?)\b"""),
        Regex("""(?i)\bkill\s+-9\s+(-1|1)\b"""),
        Regex("""(?i)>\s*/dev/(sd|mmc|block|null\s*;\s*rm)"""),
        Regex("""(?i):\s*\(\s*\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;\s*:"""),
    )

    private val installPatterns = listOf(
        Regex("""(?i)\b(pkg|apt|apt-get)\s+(install|upgrade|dist-upgrade|uninstall|remove|purge)\b"""),
        Regex("""(?i)\b(pip|pip3|uv\s+pip)\s+(install|uninstall)\b"""),
        Regex("""(?i)\b(npm|pnpm|yarn|bun)\s+(install|add|i|remove|uninstall|update)\b"""),
        Regex("""(?i)\b(cargo|go)\s+install\b"""),
        Regex("""(?i)\bgem\s+install\b"""),
    )

    private val safeReadOnlyPrefixes = setOf(
        "ls", "pwd", "whoami", "id", "uname", "date", "echo", "cat", "head", "tail", "wc",
        "find", "rg", "grep", "which", "whereis", "env", "printenv", "df", "du", "free",
        "ps", "uptime", "stat", "file", "realpath", "dirname", "basename", "tree",
    )

    fun classify(command: String): CommandRiskLevel {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return CommandRiskLevel.SAFE
        if (destructivePatterns.any { it.containsMatchIn(trimmed) }) return CommandRiskLevel.DESTRUCTIVE
        if (installPatterns.any { it.containsMatchIn(trimmed) }) return CommandRiskLevel.INSTALL
        val hasWriteOp = trimmed.contains(">") || trimmed.contains("&&") || trimmed.contains(";") || trimmed.contains("|")
        val firstToken = trimmed.split(Regex("\\s+")).firstOrNull()?.lowercase().orEmpty()
        if (!hasWriteOp && firstToken in safeReadOnlyPrefixes) return CommandRiskLevel.SAFE
        if (!hasWriteOp && trimmed.matches(Regex("""(?i)^git\s+(status|log|diff|branch|show|remote|rev-parse)\b.*"""))) {
            return CommandRiskLevel.SAFE
        }
        return CommandRiskLevel.MODIFY
    }
}

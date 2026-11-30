package com.phoneuse.agent

import com.phoneuse.diagnostics.AdvancedAndroidSupport
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.termux.CommandRiskLevel
import com.phoneuse.termux.TermuxCommandBridge
import com.phoneuse.termux.TermuxCommandRequest
import com.phoneuse.termux.TermuxRiskClassifier
import kotlinx.serialization.json.JsonObject

/**
 * Real Android diagnostics and optional ADB access through tools available in Termux.
 * This does not claim direct Shizuku binder integration; Shizuku support is currently detection/diagnostics only.
 */
internal class AndroidDiagnosticsModule(
    private val termux: TermuxCommandBridge,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "android_diagnostics" -> diagnostics()
                "adb_exec" -> adbExec(args)
                "adb_logcat" -> adbLogcat(args)
                "shizuku_status" -> shizukuStatus()
                else -> fail("unknown tool $name")
            }
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        } catch (e: Exception) {
            fail(e.message ?: "android diagnostics failed")
        }
    }

    private suspend fun diagnostics(): ToolResult {
        val result = execute(AdvancedAndroidSupport.diagnosticsCommand(), 45)
        val app = buildString {
            append("[app]\n")
            append("accessibility_connected=").append(PhoneUseAccessibilityService.connected).append('\n')
        }
        audit?.record("ANDROID", "diagnostics", "exit=${result.exitCode}")
        return ok(app + result.formatForAgent())
    }

    private suspend fun adbExec(args: JsonObject): ToolResult {
        val command = args.requireStr("command")
        val serial = args.str("serial").orEmpty()
        val risk = TermuxRiskClassifier.classify(command)
        if (!confirmForRisk(risk, "ADB shell command on ${serial.ifBlank { "default device" }}: $command")) {
            return declined()
        }
        val result = execute(AdvancedAndroidSupport.adbShellCommand(command, serial), args.int("timeout_sec") ?: 60)
        audit?.record("ANDROID", "adb_exec", "exit=${result.exitCode} cmd=${command.take(120)}")
        return ok(result.formatForAgent())
    }

    private suspend fun adbLogcat(args: JsonObject): ToolResult {
        val result = execute(AdvancedAndroidSupport.adbLogcatCommand(args.int("lines") ?: 200, args.str("serial").orEmpty()), 30)
        audit?.record("ANDROID", "adb_logcat", "exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun shizukuStatus(): ToolResult {
        val result = execute(AdvancedAndroidSupport.shizukuStatusCommand(), 30)
        audit?.record("ANDROID", "shizuku_status", "exit=${result.exitCode}")
        return ok(
            result.formatForAgent() + "\n\nNote: direct Shizuku binder IPC is not integrated yet. This tool honestly detects installation/ADB visibility only; it does not simulate Shizuku control.",
        )
    }

    private suspend fun execute(command: String, timeoutSec: Int) = termux.execute(
        TermuxCommandRequest(command = command, timeoutMs = timeoutSec * 1000L),
    )

    private suspend fun confirmForRisk(risk: CommandRiskLevel, description: String): Boolean = when (risk) {
        CommandRiskLevel.SAFE -> true
        CommandRiskLevel.MODIFY -> gate.confirm(RiskCategory.CHANGE, description)
        CommandRiskLevel.INSTALL -> gate.confirm(RiskCategory.CHANGE, "Package installation/change requested. $description")
        CommandRiskLevel.DESTRUCTIVE -> gate.confirm(RiskCategory.DELETE, "Potentially destructive device operation. $description")
    }

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "android_diagnostics",
                "Collect real Android/Termux diagnostics: model, Android build, memory, storage, processes, package count, ADB availability/devices, and accessibility connection state. Read-only.",
                schema(),
            ),
            ToolSpec(
                "adb_exec",
                "Execute an adb shell command through adb installed in Termux. Requires wireless debugging/ADB authorization already configured by the user. Risky commands ask for confirmation.",
                schema(
                    required = listOf("command"),
                    props = mapOf(
                        "command" to prop("string", "Command passed to adb shell."),
                        "serial" to prop("string", "Optional adb device serial."),
                        "timeout_sec" to prop("integer", "Timeout seconds (default 60)."),
                    ),
                ),
            ),
            ToolSpec(
                "adb_logcat",
                "Read recent device logcat through authorized ADB when available. Permission-dependent; returns real errors instead of pretending access.",
                schema(props = mapOf("lines" to prop("integer", "Lines (20-2000)."), "serial" to prop("string", "Optional adb serial."))),
            ),
            ToolSpec(
                "shizuku_status",
                "Detect whether Shizuku is installed/visible locally or through authorized ADB. Direct Shizuku IPC is not implemented and is explicitly reported as unavailable.",
                schema(),
            ),
        )
    }
}

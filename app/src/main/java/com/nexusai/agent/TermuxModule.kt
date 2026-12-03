package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.termux.CommandRiskLevel
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandRequest
import com.nexusai.termux.TermuxRiskClassifier
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Exposes direct Termux command execution, background process management, log inspection, and cancellation
 * as native agent tools without relying on screen automation or root.
 */
internal class TermuxModule(
    private val bridge: TermuxCommandBridge,
    private val gate: UserGate,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "termux_exec" -> exec(args)
                "termux_processes" -> {
                    val procs = bridge.listProcesses()
                    if (procs.isEmpty()) {
                        ok("No tracked Termux background processes.")
                    } else {
                        ok(procs.joinToString("\n") { p ->
                            val state = if (p.running) "RUNNING" else "EXITED(${p.exitCode})"
                            "[${p.id}] $state pid=${p.pid ?: "-"} cwd=${p.workingDir} cmd=${p.command}"
                        })
                    }
                }
                "termux_process_logs" -> {
                    val id = args.requireStr("process_id")
                    val tail = args.int("tail_lines") ?: 200
                    ok(bridge.getProcessLogs(id, tail))
                }
                "termux_cancel" -> {
                    val id = args.requireStr("process_id")
                    ok(bridge.cancelProcess(id))
                }
                "termux_status" -> {
                    val st = bridge.status()
                    ok(
                        buildString {
                            append("termux_installed: ").append(st.termuxInstalled)
                            append("\nrun_command_permission: ").append(st.runCommandPermissionGranted)
                            append("\nhttp_bridge_reachable: ").append(st.httpBridgeReachable)
                            append("\nhttp_bridge_url: ").append(st.httpBridgeUrl)
                            append("\nactive_processes: ").append(st.activeProcesses)
                        },
                    )
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        } catch (e: Exception) {
            fail(e.message ?: e.toString())
        }
    }

    private suspend fun exec(args: JsonObject): ToolResult {
        val command = args.requireStr("command")
        val workingDir = args.str("working_dir").orEmpty()
        val timeoutMs = ((args.int("timeout_sec") ?: 60).toLong() * 1000L)
            .coerceIn(1_000L, TermuxCommandRequest.MAX_TIMEOUT_MS)
        val background = args.bool("background") ?: false
        val envObj = args["env"] as? JsonObject
        val env = envObj?.entries?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
        }?.toMap().orEmpty()

        when (TermuxRiskClassifier.classify(command)) {
            CommandRiskLevel.DESTRUCTIVE -> {
                if (!gate.confirm(RiskCategory.DELETE, "Termux destructive command: $command")) {
                    return ToolResult("DECLINED by user", null, null, null)
                }
            }
            CommandRiskLevel.INSTALL -> {
                if (!gate.confirm(RiskCategory.CHANGE, "Termux package install/remove: $command")) {
                    return ToolResult("DECLINED by user", null, null, null)
                }
            }
            CommandRiskLevel.MODIFY -> {
                if (!gate.confirm(RiskCategory.CHANGE, "Termux modifying command: $command")) {
                    return ToolResult("DECLINED by user", null, null, null)
                }
            }
            CommandRiskLevel.SAFE -> Unit
        }

        var preflight = "preflight: not_checked"
        if (bridge.hasAndroidContext()) {
            val st = runCatching { bridge.status() }.getOrNull()
            if (st == null) {
                return ToolResult("ERROR: RESULT_NOT_VERIFIED: Termux preflight could not be checked; command was not executed.", null, null, null)
            }
            if (!st.termuxInstalled) {
                return ToolResult("ERROR: TOOL_UNAVAILABLE: Termux is not installed or not visible to NEXUS. Install/open Termux and allow external apps before terminal tasks.", null, null, null)
            }
            if (!st.runCommandPermissionGranted) {
                return ToolResult("ERROR: PERMISSION_DENIED: Termux RUN_COMMAND permission is not granted to NEXUS. Enable it in Termux/Android app settings, then retry.", null, null, null)
            }
            preflight = "preflight: installed=true permission=true bridge=${st.httpBridgeReachable} active_processes=${st.activeProcesses}"
        }
        val result = bridge.execute(
            TermuxCommandRequest(
                command = command,
                workingDir = workingDir,
                timeoutMs = timeoutMs,
                background = background,
                env = env,
            ),
        )
        return ok(preflight + "\n" + result.formatForAgent())
    }

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "termux_exec",
                "Execute a shell command directly in Termux (Python, Node, Bash, Git, Gradle, C++, etc.) without touching the UI. Returns stdout, stderr, and exit code. Destructive commands and package installs ask the user for confirmation.",
                schema(
                    required = listOf("command"),
                    props = mapOf(
                        "command" to prop("string", "Shell command to run in Termux bash."),
                        "working_dir" to prop("string", "Working directory (default: Termux home)."),
                        "timeout_sec" to prop("integer", "Timeout in seconds (default 60, max 600)."),
                        "background" to prop("boolean", "Run asynchronously and return a process id (default false)."),
                        "env" to prop("object", "Optional environment variable key/value pairs."),
                    ),
                ),
            ),
            ToolSpec(
                "termux_processes",
                "List active and recent background Termux processes.",
                schema(required = emptyList(), props = emptyMap()),
            ),
            ToolSpec(
                "termux_process_logs",
                "Read stdout/stderr logs of a background Termux process.",
                schema(
                    required = listOf("process_id"),
                    props = mapOf(
                        "process_id" to prop("string", "Process id returned by termux_exec."),
                        "tail_lines" to prop("integer", "Number of trailing lines to return (default 200)."),
                    ),
                ),
            ),
            ToolSpec(
                "termux_cancel",
                "Cancel/terminate a running Termux background process.",
                schema(
                    required = listOf("process_id"),
                    props = mapOf("process_id" to prop("string", "Process id to cancel.")),
                ),
            ),
            ToolSpec(
                "termux_status",
                "Check whether Termux is installed, RUN_COMMAND permission is granted, and the local Termux bridge is reachable.",
                schema(required = emptyList(), props = emptyMap()),
            ),
        )
    }
}

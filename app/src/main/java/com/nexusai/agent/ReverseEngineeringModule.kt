package com.nexusai.agent

import com.nexusai.memory.MemoryScope
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.model.ToolSpec
import com.nexusai.reverse.CraftCliBridge
import com.nexusai.reverse.CraftCliCommands
import com.nexusai.reverse.CraftMcpBridge
import com.nexusai.reverse.CraftMcpPolicy
import com.nexusai.risk.RiskCategory
import com.nexusai.security.AuditLogStore
import kotlinx.serialization.json.JsonObject

/**
 * First real NEXUS→Craft Anything bridge. It deliberately exposes a small curated surface instead of hundreds of
 * upstream tools: dynamic discovery reports what exists, while execution is limited to bounded read-only CLI analyses.
 */
internal class ReverseEngineeringModule(
    private val craft: CraftCliBridge,
    private val mcp: CraftMcpBridge,
    private val gate: UserGate,
    private val memory: ScopedMemoryStore?,
    private val audit: AuditLogStore?,
    private val backendConfigProvider: (suspend () -> com.nexusai.reverse.CraftBackendConfig?)? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "craft_status",
            "Check whether a verified Craft Anything Android/NDK CLI is available in Termux, its version, doctor health and missing optional engines. Use before APK/binary/game reverse-engineering work. The official Linux ARM64 release is not assumed Android-compatible.",
            schema(),
        ),
        ToolSpec(
            "craft_setup",
            "Install or verify the pinned Craft Anything Android/NDK command-line build in Termux. Uses a checksum-pinned download built from the audited upstream commit, reports ABI/version/hash, and never assumes a normal Linux ARM64 binary works on Android. Installation downloads a binary and requires explicit approval.",
            schema(props = mapOf(
                "install" to prop("boolean", "true installs when missing; false only checks whether the pinned binary is already present."),
            )),
        ),
        ToolSpec(
            "craft_capabilities",
            "Dynamically discover the real Craft Anything capability inventory through the CLI instead of hard-coding hundreds of tools. Reports host, total tool count and optional engine availability in a compact form.",
            schema(),
        ),
        ToolSpec(
            "craft_analyze",
            "Analyze an authorized APK, DEX, native ELF/.so or other file with Craft Anything built-in static parsers through Termux. Copies the target into a controlled case workspace, verifies the copy hash, stores Craft .cany evidence and returns evidence id, summary, confidence, authority and limitations. Analysis types: triage, apk, components, classes, native_sections, native_functions. Deep mode reads inside the target and requires explicit approval.",
            schema(required = listOf("target_path", "analysis"), props = mapOf(
                "target_path" to prop("string", "Absolute path of the target file visible to Termux."),
                "analysis" to prop("string", "triage, apk, components, classes, native_sections or native_functions."),
                "deep" to prop("boolean", "true allows internal target bytes/code/resources to be read; false requests Clean room."),
                "query" to prop("string", "Optional class-name query for classes analysis."),
                "limit" to prop("integer", "Maximum rows for paged tools, default 50."),
                "case_id" to prop("string", "Optional existing case id to continue; otherwise deterministic from analysis/path."),
                "timeout_ms" to prop("integer", "Analysis timeout up to 600000 ms."),
            )),
        ),
        ToolSpec(
            "craft_compare",
            "Compare two authorized archives, APKs, app bundles or folders file by file with Craft Anything. Copies both inputs into a controlled case workspace with hash verification and returns evidence id, summary and limitations.",
            schema(required = listOf("left_path", "right_path"), props = mapOf(
                "left_path" to prop("string", "Absolute path of the older/reference artifact visible to Termux."),
                "right_path" to prop("string", "Absolute path of the newer/candidate artifact visible to Termux."),
                "deep" to prop("boolean", "true allows internal artifact content comparison; false requests Clean room."),
                "max_rows" to prop("integer", "Maximum rows per comparison list, default 100."),
                "case_id" to prop("string", "Optional existing case id to continue."),
                "timeout_ms" to prop("integer", "Comparison timeout up to 600000 ms."),
            )),
        ),
        ToolSpec(
            "craft_bg_analyze",
            "Start a real Craft Anything analysis as a managed Termux background process instead of blocking the agent. Returns a process id for craft_bg_status/craft_bg_cancel; evidence is still persisted in the .cany case. Requires the authenticated HTTP bridge because the RUN_COMMAND fallback cannot expose a cancellable process id. Deep mode requires explicit approval.",
            schema(required = listOf("target_path", "analysis"), props = mapOf(
                "target_path" to prop("string", "Absolute path of the target file visible to Termux."),
                "analysis" to prop("string", "triage, apk, components, classes, native_sections or native_functions."),
                "deep" to prop("boolean", "true allows internal target bytes/code/resources to be read; false requests Clean room."),
                "query" to prop("string", "Optional class-name query for classes analysis."),
                "limit" to prop("integer", "Maximum rows for paged tools, default 50."),
                "case_id" to prop("string", "Optional existing case id to continue; otherwise deterministic from analysis/path."),
            )),
        ),
        ToolSpec(
            "craft_bg_compare",
            "Start a real Craft Anything artifact comparison as a managed Termux background process. Returns a process id for craft_bg_status/craft_bg_cancel; evidence is persisted in the .cany case. Deep mode requires explicit approval.",
            schema(required = listOf("left_path", "right_path"), props = mapOf(
                "left_path" to prop("string", "Absolute path of the older/reference artifact visible to Termux."),
                "right_path" to prop("string", "Absolute path of the newer/candidate artifact visible to Termux."),
                "deep" to prop("boolean", "true allows internal artifact content comparison; false requests Clean room."),
                "max_rows" to prop("integer", "Maximum rows per comparison list, default 100."),
                "case_id" to prop("string", "Optional existing case id to continue."),
            )),
        ),
        ToolSpec(
            "craft_bg_status",
            "List managed Craft background processes or inspect one process id. When a process has finished, parses the final evidence JSON instead of inventing status; if the bridge restarted, reports uncertainty honestly and points to persisted case evidence.",
            schema(props = mapOf(
                "process_id" to prop("string", "Optional process id returned by craft_bg_analyze/craft_bg_compare."),
            )),
        ),
        ToolSpec(
            "craft_bg_cancel",
            "Cancel a managed Craft background Termux process by exact process id. This terminates the analysis process; persisted evidence already written in the .cany case remains available.",
            schema(required = listOf("process_id"), props = mapOf(
                "process_id" to prop("string", "Exact process id returned by craft_bg_analyze/craft_bg_compare."),
            )),
        ),
        ToolSpec(
            "craft_rebuild_backends",
            "Inspect Craft Anything rebuild coding backends. Lists configured backend metadata and locally detected suggestions without printing API keys. Use before craft_rebuild_start; a real upstream rebuild requires a configured coding backend or officially supported agent CLI.",
            schema(),
        ),
        ToolSpec(
            "craft_rebuild_configure",
            "Copy the currently active NEXUS provider key into Craft Anything's own owner-only backend store after explicit user approval, using the authenticated bridge environment so the key is never inserted into shell command text. Supported API providers map to Craft anthropic/openai/gemini/openai_compatible backends; subscription tokens and unsupported providers are honestly refused.",
            schema(),
        ),
        ToolSpec(
            "craft_rebuild_start",
            "Start Craft Anything's real upstream rebuild workflow as a managed background process: Study → Build → Check → Refine → Ready. Target may be an authorized absolute local file/folder path, an http(s) URL, or '-' for a target-free build. Requires a configured rebuild backend and explicit approval because the build may use paid provider quota and write inside the controlled project. The run is unattended, persists craft.json/check evidence, and never claims perfect reconstruction.",
            schema(required = listOf("target", "request"), props = mapOf(
                "target" to prop("string", "Authorized absolute local path, http(s) URL, or '-' for target-free rebuild."),
                "request" to prop("string", "What to build or reconstruct, in specific bounded terms."),
                "deep" to prop("boolean", "true allows Deep study of target internals and requires explicit approval; false uses Clean room."),
                "rounds" to prop("integer", "Maximum refine rounds, 0-6."),
                "backend" to prop("string", "Optional exact Craft backend name; otherwise Craft's selected/automatic builder backend."),
                "build_with" to prop("string", "Optional exact stack override passed to upstream --build-with."),
                "case_id" to prop("string", "Optional existing case id to continue; otherwise deterministic."),
            )),
        ),
        ToolSpec(
            "craft_rebuild_status",
            "Read the persisted Craft rebuild manifest craft.json for a controlled case and report upstream status, note, stack and recorded checks. Ready is reported only when upstream persisted it; no result is inferred from a running process.",
            schema(required = listOf("case_id"), props = mapOf(
                "case_id" to prop("string", "Controlled case id used by craft_rebuild_start."),
            )),
        ),
        ToolSpec(
            "craft_mcp_discover",
            "Use Craft Anything's real progressive MCP protocol through the authenticated Termux stdio proxy: initialize a case, list toolsets, optionally enable a safe analysis toolset (android, native, formats, java, managed, database), and report the currently visible tools compactly without loading hundreds of schemas into model context.",
            schema(required = listOf("case_id"), props = mapOf(
                "case_id" to prop("string", "Controlled case id."),
                "deep" to prop("boolean", "true starts the MCP server in Deep mode; false uses Clean room."),
                "toolset" to prop("string", "Optional safe toolset to enable before listing visible tools."),
            )),
        ),
        ToolSpec(
            "craft_mcp_call",
            "Call one allowlisted read/analysis-oriented Craft Anything MCP tool by exact name after discovering it. Arguments must be a JSON object string. Machine-acting, browser/capture, adb/frida/runtime, setup/build/rebuild and other side-effecting tool families are intentionally blocked in this first integration. Deep mode requires explicit approval.",
            schema(required = listOf("case_id", "tool", "arguments_json"), props = mapOf(
                "case_id" to prop("string", "Controlled case id."),
                "tool" to prop("string", "Exact MCP tool name returned by craft_mcp_discover."),
                "arguments_json" to prop("string", "JSON object with the tool arguments."),
                "deep" to prop("boolean", "true allows internal target content and requires explicit approval."),
                "timeout_ms" to prop("integer", "Call timeout up to 600000 ms."),
            )),
        ),
        ToolSpec(
            "craft_cases",
            "List existing persistent Craft Anything reverse-engineering cases in the controlled Termux workspace. Use this before repeating analysis: an old case can be continued or inspected with craft_evidence.",
            schema(),
        ),
        ToolSpec(
            "craft_artifacts",
            "Inventory files inside a controlled Craft reverse-engineering case without reading or claiming their contents. Reports relative path, kind, size and SHA-256 when hashed; symlinks and files outside the controlled workspace are not followed. Use this before downloading/exporting artifacts in the Reverse Engineering Studio.",
            schema(required = listOf("case_id"), props = mapOf(
                "case_id" to prop("string", "Controlled case id returned by craft_cases or an analysis."),
            )),
        ),
        ToolSpec(
            "craft_evidence",
            "Read persisted Craft Anything evidence from an existing reverse-engineering case. Default detail is summary; full detail can expose internal target content and requires explicit approval.",
            schema(required = listOf("case_id"), props = mapOf(
                "case_id" to prop("string", "Case id returned by craft_analyze or craft_compare."),
                "evidence_id" to prop("string", "Optional exact ev_... evidence id."),
                "detail" to prop("string", "summary or full; default summary."),
            )),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "craft_status" -> result(craft.status(includeCapabilities = false))
            "craft_setup" -> setup(args)
            "craft_capabilities" -> result(craft.status(includeCapabilities = true))
            "craft_analyze" -> analyze(args)
            "craft_compare" -> compare(args)
            "craft_bg_analyze" -> bgAnalyze(args)
            "craft_bg_compare" -> bgCompare(args)
            "craft_bg_status" -> bgStatus(args)
            "craft_bg_cancel" -> bgCancel(args)
            "craft_rebuild_backends" -> rebuildBackends()
            "craft_rebuild_configure" -> rebuildConfigure()
            "craft_rebuild_start" -> rebuildStart(args)
            "craft_rebuild_status" -> rebuildStatus(args)
            "craft_mcp_discover" -> mcpDiscover(args)
            "craft_mcp_call" -> mcpCall(args)
            "craft_cases" -> cases()
            "craft_artifacts" -> artifacts(args)
            "craft_evidence" -> evidence(args)
            else -> fail("unknown tool $name")
        }
    } catch (e: IllegalArgumentException) {
        fail("invalid arguments: ${e.message}")
    } catch (e: Exception) {
        fail(e.message ?: "reverse-engineering bridge error")
    }

    private suspend fun setup(args: JsonObject): ToolResult {
        val install = args.bool("install") == true
        if (!install) {
            val binary = craft.detectBinary()
            return if (binary != null) {
                result(com.nexusai.reverse.CraftRunResult(true, "Pinned Craft Anything CLI detected at $binary", binary))
            } else {
                result(com.nexusai.reverse.CraftRunResult(false, "Craft Anything CLI is not installed in Termux. Call craft_setup with install=true after user approval."))
            }
        }
        if (!gate.confirm(
                RiskCategory.SECURITY,
                "Install the pinned Craft Anything Android/NDK CLI in Termux? It downloads a verified binary from the NEXUS release assets, checks SHA-256 before use, and does not use the incompatible normal Linux ARM64 release.",
            )
        ) return declined()
        val out = craft.installPinnedBinary()
        audit?.record("REVERSE_ENGINEERING", "craft_setup", out.output.take(500), out.success)
        return result(out)
    }

    private suspend fun analyze(args: JsonObject): ToolResult {
        val target = args.requireStr("target_path")
        val analysis = args.requireStr("analysis").trim().lowercase()
        val deep = args.bool("deep") == true
        val caseId = args.str("case_id")?.takeIf { it.isNotBlank() }
            ?: CraftCliCommands.stableCaseId(analysis, target)
        CraftCliCommands.requireValidCaseId(caseId)
        CraftCliCommands.requireValidAbsolutePath(target, "target")
        if (deep && !gate.confirm(
                RiskCategory.SECURITY,
                "Allow Craft Anything Deep mode to read inside this target for static reverse engineering?\n$target\nThe file is copied into a controlled Termux case workspace first.",
            )
        ) return declined()
        val out = craft.analyze(
            caseId = caseId,
            targetPath = target,
            analysis = analysis,
            deep = deep,
            query = args.str("query").orEmpty(),
            limit = args.int("limit") ?: 50,
            timeoutMs = (args.int("timeout_ms") ?: 120_000).toLong(),
        )
        audit?.record("REVERSE_ENGINEERING", "craft_analyze", "$analysis case=$caseId success=${out.success}", out.success)
        if (out.success) rememberEvidence("Craft analysis $analysis", out.output, caseId)
        return result(out)
    }

    private suspend fun compare(args: JsonObject): ToolResult {
        val left = args.requireStr("left_path")
        val right = args.requireStr("right_path")
        val deep = args.bool("deep") == true
        val caseId = args.str("case_id")?.takeIf { it.isNotBlank() }
            ?: CraftCliCommands.stableCaseId("compare", left, right)
        CraftCliCommands.requireValidCaseId(caseId)
        CraftCliCommands.requireValidAbsolutePath(left, "left target")
        CraftCliCommands.requireValidAbsolutePath(right, "right target")
        if (deep && !gate.confirm(
                RiskCategory.SECURITY,
                "Allow Craft Anything Deep mode to read inside both artifacts for comparison?\nleft: $left\nright: $right\nBoth are copied into a controlled Termux case workspace first.",
            )
        ) return declined()
        val out = craft.compare(
            caseId = caseId,
            leftPath = left,
            rightPath = right,
            deep = deep,
            maxRows = args.int("max_rows") ?: 100,
            timeoutMs = (args.int("timeout_ms") ?: 120_000).toLong(),
        )
        audit?.record("REVERSE_ENGINEERING", "craft_compare", "case=$caseId success=${out.success}", out.success)
        if (out.success) rememberEvidence("Craft artifact comparison", out.output, caseId)
        return result(out)
    }

    private suspend fun rebuildBackends(): ToolResult {
        val report = craft.backendReport()
        val out = buildString {
            append("Craft rebuild backends\n")
            append("configured:\n")
            if (report.configured.isEmpty()) append("- none configured\n")
            report.configured.forEach { backend ->
                append("- ${backend.name} · kind=${backend.kind.ifBlank { "unknown" }} · model=${backend.model.ifBlank { "default" }} · enabled=${backend.enabled} · key_stored=${backend.keyStored}")
                if (backend.baseUrl.isNotBlank()) append(" · base_url=${backend.baseUrl}")
                append('\n')
            }
            append("detected suggestions:\n")
            if (report.detected.isEmpty()) append("- none detected locally\n")
            report.detected.take(12).forEach { backend ->
                append("- ${backend.name} · kind=${backend.kind.ifBlank { "unknown" }} · model=${backend.model.ifBlank { "default" }}")
                if (backend.baseUrl.isNotBlank()) append(" · base_url=${backend.baseUrl}")
                append('\n')
            }
            append("Keys are never printed. A configured backend or an officially supported coding-agent CLI is required before rebuild; absence is a blocker, not a successful reconstruction.")
        }.trimEnd()
        audit?.record("REVERSE_ENGINEERING", "craft_rebuild_backends", "configured=${report.configured.size} detected=${report.detected.size}", true)
        return ok(out)
    }

    private suspend fun rebuildConfigure(): ToolResult {
        val provider = backendConfigProvider
            ?: return fail("This runtime has no secure provider-key bridge configured.")
        val config = provider()
            ?: return fail("The active NEXUS provider cannot be copied to Craft automatically. Supported pasted-key providers are OpenAI API, Claude, Gemini, Grok/xAI and OpenAI-compatible endpoints; subscription sign-ins and Vertex service-account auth are not copied.")
        if (!gate.confirm(
                RiskCategory.SECURITY,
                "Copy the active NEXUS ${config.kind} provider key into Craft Anything's owner-only backend store as '${config.name}'?\nThe key is passed only through the authenticated bridge environment, never inserted into shell commands or shown here. Craft may use this backend for rebuilds and provider usage may incur cost.",
            )
        ) return declined()
        val out = craft.configureBackend(config)
        audit?.record("REVERSE_ENGINEERING", "craft_rebuild_configure", "backend=${config.name} success=${out.success}", out.success)
        return result(out)
    }

    private suspend fun rebuildStart(args: JsonObject): ToolResult {
        val target = args.requireStr("target")
        val request = args.requireStr("request")
        val deep = args.bool("deep") == true
        val backend = args.str("backend").orEmpty()
        val buildWith = args.str("build_with").orEmpty()
        val caseId = args.str("case_id")?.takeIf { it.isNotBlank() }
            ?: CraftCliCommands.stableCaseId("rebuild", target, request.take(160), backend, buildWith)
        CraftCliCommands.requireValidCaseId(caseId)
        if (deep && !gate.confirm(
                RiskCategory.SECURITY,
                "Allow Craft Anything Deep mode to inspect target internals before reconstruction?\n$target\nStudy evidence stays inside the controlled case workspace.",
            )
        ) return declined()
        if (!gate.confirm(
                RiskCategory.SECURITY,
                "Start a real upstream Craft rebuild in the controlled case '$caseId'?\nThis uses Craft's Study → Build → Check → Refine workflow, may consume configured provider quota/cost, and writes generated project files under the controlled case. It is unattended: external approvals are refused. Reconstruction is bounded and not promised to be perfect.",
            )
        ) return declined()
        val job = craft.startRebuildBackground(
            caseId = caseId,
            target = target,
            request = request,
            deep = deep,
            rounds = args.int("rounds") ?: 2,
            backend = backend,
            buildWith = buildWith,
        )
        audit?.record("REVERSE_ENGINEERING", "craft_rebuild_start", "case=$caseId process=${job.processId}", true)
        return ok(renderJob(job) + "\nUse craft_rebuild_status with case_id=$caseId for persisted Study/Build/Check/Ready state. Do not claim completion until the process exits and craft.json records the final status.")
    }

    private suspend fun rebuildStatus(args: JsonObject): ToolResult {
        val caseId = args.requireStr("case_id")
        CraftCliCommands.requireValidCaseId(caseId)
        val manifest = craft.rebuildManifest(caseId)
        audit?.record("REVERSE_ENGINEERING", "craft_rebuild_status", "case=$caseId status=${manifest.status}", true)
        return ok(craft.renderRebuildManifest(manifest, caseId))
    }

    private suspend fun bgAnalyze(args: JsonObject): ToolResult {
        val target = args.requireStr("target_path")
        val analysis = args.requireStr("analysis").trim().lowercase()
        val deep = args.bool("deep") == true
        val caseId = args.str("case_id")?.takeIf { it.isNotBlank() }
            ?: CraftCliCommands.stableCaseId(analysis, target)
        CraftCliCommands.requireValidCaseId(caseId)
        CraftCliCommands.requireValidAbsolutePath(target, "target")
        if (deep && !gate.confirm(
                RiskCategory.SECURITY,
                "Allow Craft Anything Deep mode to read inside this target in a managed background analysis?\n$target\nThe file is copied into a controlled Termux case workspace first.",
            )
        ) return declined()
        val job = craft.startAnalysisBackground(
            caseId = caseId,
            targetPath = target,
            analysis = analysis,
            deep = deep,
            query = args.str("query").orEmpty(),
            limit = args.int("limit") ?: 50,
        )
        audit?.record("REVERSE_ENGINEERING", "craft_bg_analyze", "$analysis case=$caseId process=${job.processId}", true)
        return ok(renderJob(job))
    }

    private suspend fun bgCompare(args: JsonObject): ToolResult {
        val left = args.requireStr("left_path")
        val right = args.requireStr("right_path")
        val deep = args.bool("deep") == true
        val caseId = args.str("case_id")?.takeIf { it.isNotBlank() }
            ?: CraftCliCommands.stableCaseId("compare", left, right)
        CraftCliCommands.requireValidCaseId(caseId)
        CraftCliCommands.requireValidAbsolutePath(left, "left target")
        CraftCliCommands.requireValidAbsolutePath(right, "right target")
        if (deep && !gate.confirm(
                RiskCategory.SECURITY,
                "Allow Craft Anything Deep mode to read inside both artifacts in a managed background comparison?\nleft: $left\nright: $right\nBoth are copied into a controlled Termux case workspace first.",
            )
        ) return declined()
        val job = craft.startCompareBackground(caseId, left, right, deep, args.int("max_rows") ?: 100)
        audit?.record("REVERSE_ENGINEERING", "craft_bg_compare", "case=$caseId process=${job.processId}", true)
        return ok(renderJob(job))
    }

    private suspend fun bgStatus(args: JsonObject): ToolResult {
        val processId = args.str("process_id")?.trim().orEmpty()
        if (processId.isBlank()) {
            val jobs = craft.listBackgroundJobs()
            val out = buildString {
                append("Managed Craft background processes: ").append(jobs.size).append('\n')
                if (jobs.isEmpty()) {
                    append("No Craft process is currently known to the authenticated Termux bridge. Persisted cases remain available through craft_cases.\n")
                } else {
                    jobs.take(30).forEach { job ->
                        append("- ").append(job.processId)
                            .append(" case=").append(job.caseId)
                            .append(" pid=").append(job.pid?.toString() ?: "unknown")
                            .append(" status=").append(if (job.running) "running" else "exited(${job.exitCode})")
                            .append('\n')
                    }
                    append("Use craft_bg_status with one process id for final evidence or logs.\n")
                }
            }.trimEnd()
            audit?.record("REVERSE_ENGINEERING", "craft_bg_status", "jobs=${jobs.size}", true)
            return ok(out)
        }
        val status = craft.backgroundStatus(processId)
        var completedEvidence: com.nexusai.reverse.CraftRunResult? = null
        val out = buildString {
            append("Craft background process ").append(status.processId).append('\n')
            append("case: ").append(status.caseId.ifBlank { "not identified" }).append('\n')
            append("status: ").append(if (status.running) "running" else "exited(${status.exitCode})").append('\n')
            val result = status.result
            if (result != null) {
                append(if (result.success) "result: completed\n" else "result: failed\n")
                append(result.output.take(3_500)).append('\n')
                if (result.success) completedEvidence = result
            } else if (status.running) {
                append("The process is still running; no final result is claimed.\n")
                if (status.stdoutTail.isNotBlank()) append("stdout tail:\n").append(status.stdoutTail.takeLast(800)).append('\n')
                if (status.stderrTail.isNotBlank()) append("stderr tail:\n").append(status.stderrTail.takeLast(800)).append('\n')
            }
        }.trimEnd()
        completedEvidence?.let { rememberEvidence("Craft background result", it.output, it.caseId) }
        audit?.record("REVERSE_ENGINEERING", "craft_bg_status", "process=$processId running=${status.running}", true)
        return ok(out)
    }

    private suspend fun bgCancel(args: JsonObject): ToolResult {
        val processId = args.requireStr("process_id")
        val out = craft.cancelBackground(processId)
        audit?.record("REVERSE_ENGINEERING", "craft_bg_cancel", "process=$processId", !out.startsWith("ERROR"))
        return if (out.startsWith("ERROR")) fail(out) else ok(out + "\nPersisted case evidence already written remains available through craft_cases/craft_evidence.")
    }

    private fun renderJob(job: com.nexusai.reverse.CraftBackgroundJob): String = buildString {
        append("Craft background process started.\n")
        append("process_id: ").append(job.processId).append('\n')
        append("pid: ").append(job.pid?.toString() ?: "unknown").append('\n')
        append("case: ").append(job.caseId).append('\n')
        append("project: ").append(job.casePath).append('\n')
        append("Use craft_bg_status with this process id. The result is not claimed until the process exits and valid Craft evidence is parsed; if interrupted, inspect the persisted case instead of assuming success.")
    }

    private suspend fun mcpDiscover(args: JsonObject): ToolResult {
        val caseId = args.requireStr("case_id")
        CraftCliCommands.requireValidCaseId(caseId)
        val deep = args.bool("deep") == true
        val toolset = args.str("toolset")?.trim()?.lowercase().orEmpty()
        if (toolset.isNotEmpty() && toolset !in CraftMcpPolicy.SAFE_TOOLSETS) {
            return fail("Toolset '$toolset' is not enabled in this first safe integration. Allowed: " + CraftMcpPolicy.SAFE_TOOLSETS.joinToString(", "))
        }
        if (deep && !gate.confirm(RiskCategory.SECURITY, "Start Craft Anything MCP in Deep mode for case $caseId? Deep mode can read inside targets you explicitly analyze.")) return declined()
        return try {
            val sets = mcp.listToolsets(caseId, deep)
            val enableResult = if (toolset.isNotEmpty()) mcp.enableToolset(caseId, deep, toolset) else ""
            val tools = mcp.listTools(caseId, deep)
            val out = buildString {
                append("Craft MCP progressive discovery\n")
                append("case: ").append(caseId).append(" | mode: ").append(if (deep) "Deep" else "Clean room").append('\n')
                append("toolsets: ").append(sets.joinToString("; ") { "${it.id}=${it.tools}${if (it.enabled) " enabled" else ""}" }).append('\n')
                if (enableResult.isNotBlank()) append("enabled result: ").append(enableResult.take(800)).append('\n')
                append("visible_tools: ").append(tools.size).append('\n')
                tools.take(60).forEach { append("- ").append(it.name).append(if (it.description.isNotBlank()) " — " + it.description.take(110) else "").append('\n') }
                if (tools.size > 60) append("… ").append(tools.size - 60).append(" more tools not shown to protect model context\n")
            }.trimEnd()
            audit?.record("REVERSE_ENGINEERING", "craft_mcp_discover", "case=$caseId tools=${tools.size}", true)
            ok(out)
        } catch (e: Exception) {
            fail(e.message ?: "Craft MCP discovery failed")
        }
    }

    private suspend fun mcpCall(args: JsonObject): ToolResult {
        val caseId = args.requireStr("case_id")
        CraftCliCommands.requireValidCaseId(caseId)
        val tool = args.requireStr("tool")
        val deep = args.bool("deep") == true
        if (!CraftMcpPolicy.isAllowedTool(tool)) {
            return fail("Tool '$tool' is outside the first safe MCP allowlist. Discover android/native/formats/java/managed/database/core evidence/target/archive analysis tools; machine-acting families remain blocked.")
        }
        val rawArgs = args.requireStr("arguments_json")
        val parsedArgs = try {
            kotlinx.serialization.json.Json.parseToJsonElement(rawArgs) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return fail("arguments_json must be a valid JSON object")
        CraftMcpPolicy.validatePaths(caseId, parsedArgs)?.let { return fail(it) }
        if (deep && !gate.confirm(RiskCategory.SECURITY, "Allow Craft Anything MCP tool $tool to run in Deep mode for case $caseId? Deep mode can read inside the target content passed in its arguments.")) return declined()
        return try {
            val out = mcp.callTool(caseId, deep, tool, parsedArgs, (args.int("timeout_ms") ?: 180_000).toLong())
            audit?.record("REVERSE_ENGINEERING", "craft_mcp_call", "$tool case=$caseId success=${out.success}", out.success)
            if (out.success) ok(out.output) else fail(out.output)
        } catch (e: Exception) {
            fail(e.message ?: "Craft MCP call failed")
        }
    }

    private suspend fun cases(): ToolResult {
        val cases = craft.listCases()
        val out = buildString {
            append("Persistent Craft reverse-engineering cases: ").append(cases.size).append('\n')
            if (cases.isEmpty()) {
                append("No controlled cases exist yet. Run craft_analyze or craft_compare first.\n")
            } else {
                cases.take(80).forEach { append("- ").append(it).append('\n') }
                if (cases.size > 80) append("… ").append(cases.size - 80).append(" additional cases omitted to protect context\n")
                append("Use craft_evidence with one of these case ids instead of repeating an analysis.\n")
            }
        }.trimEnd()
        audit?.record("REVERSE_ENGINEERING", "craft_cases", "cases=${cases.size}", true)
        return ok(out)
    }

    private suspend fun artifacts(args: JsonObject): ToolResult {
        val caseId = args.requireStr("case_id")
        CraftCliCommands.requireValidCaseId(caseId)
        val inventory = craft.artifacts(caseId)
        val out = buildString {
            append("Craft case artifacts for ").append(caseId).append('\n')
            append("files: ").append(inventory.total).append(" | skipped unsafe/symlink entries: ").append(inventory.skipped).append('\n')
            if (inventory.artifacts.isEmpty()) {
                append("No controlled files were found in this case yet.\n")
            } else {
                inventory.artifacts.take(60).forEach { artifact ->
                    append("- ").append(artifact.relativePath)
                        .append(" [").append(artifact.kind).append("] ")
                        .append(artifact.sizeBytes).append(" bytes")
                    if (artifact.sha256.isNotBlank()) append(" sha256=").append(artifact.sha256.take(16)).append('…') else append(" sha256=not hashed")
                    append('\n')
                }
                if (inventory.total > inventory.artifacts.size) append("… additional files omitted to protect context\n")
                append("Binary contents are not printed here. Use Reverse Engineering Studio export/share for controlled recovery.\n")
            }
        }.trimEnd()
        audit?.record("REVERSE_ENGINEERING", "craft_artifacts", "case=$caseId files=${inventory.total}", true)
        return ok(out)
    }

    private suspend fun evidence(args: JsonObject): ToolResult {
        val caseId = args.requireStr("case_id")
        val evidenceId = args.str("evidence_id").orEmpty()
        val detail = args.str("detail")?.ifBlank { null } ?: "summary"
        require(detail == "summary" || detail == "full") { "detail must be summary or full" }
        if (detail == "full" && !gate.confirm(
                RiskCategory.SECURITY,
                "Show full Craft evidence details for case $caseId? Full evidence can contain internal target content.",
            )
        ) return declined()
        val out = craft.evidence(caseId, evidenceId, detail)
        audit?.record("REVERSE_ENGINEERING", "craft_evidence", "case=$caseId detail=$detail success=${out.success}", out.success)
        return result(out)
    }

    private suspend fun rememberEvidence(title: String, output: String, caseId: String) {
        memory?.save(
            MemoryScope.EPISODIC,
            title,
            output.take(1_500),
            scopeId = caseId,
            tags = listOf("reverse-engineering", "craft-anything", caseId),
        )
    }

    private fun result(out: com.nexusai.reverse.CraftRunResult): ToolResult =
        if (out.success) ok(out.output) else fail(out.output)

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)
}

package com.nexusai.agent

import com.nexusai.app.SubagentCenter
import com.nexusai.app.SubagentEditOperation
import com.nexusai.app.SubagentStatus
import com.nexusai.app.SubagentTooling
import com.nexusai.app.SubagentWriteExecutor
import com.nexusai.app.SubagentWriteRequest
import com.nexusai.model.ModelClient
import com.nexusai.model.ToolSpec
import com.nexusai.projects.SemanticFileLockStore
import com.nexusai.risk.RiskCategory
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.UUID

/** Model-facing controls for bounded supervised headless subagents using configured provider connections. */
internal class SubagentModule(
    private val center: SubagentCenter,
    private val model: ModelClient,
    private val gate: UserGate,
    private val tooling: SubagentTooling? = null,
    private val modelFactory: (suspend (String) -> Pair<com.nexusai.model.ModelClient, String>?)? = null,
    private val writeExecutor: SubagentWriteExecutor? = null,
    private val isFeatureGroupDisabled: (String) -> Boolean = { false },
    private val writeGate: UserGate = gate,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            START,
            "Start a bounded headless supervised subagent using the same or another configured provider/model connection. Use for parallel research, analysis, code review, comparison or planning. By default it has only bounded read-only tools and no side effects. If write_paths is supplied, an executor/coder may write only those exact approved files with backups/locks; it still cannot use shell, secrets, messaging or device control.",
            obj(
                "role" to str("Short role, e.g. researcher, reviewer, coder, comparator."),
                "task" to str("Self-contained task with needed context, expected evidence and output format."),
                "model_mode" to str("Optional configured provider mode such as OPENAI, GEMINI or COMPATIBLE; default uses the supervising model connection."),
                "write_paths" to str("Optional comma-separated exact files an executor/coder may write. Maximum 8 files; never directories or broad roots. User confirmation is required."),
                required = listOf("role", "task"),
            ),
        ),
        ToolSpec(
            DELEGATE_TEAM,
            "Delegate a complex objective to distinct planner/executor/auditor supervised subagents. By default runs a structured pipeline: executor waits for the planner report, auditor waits for planner/executor evidence, and dependency reports are injected as data rather than instructions. Planner and auditor remain read-only. Executor may receive exact approved file write scope through executor_write_paths, while destructive commands/shell remain unavailable. Prevents duplicate active tasks and may use different configured provider modes.",
            obj(
                "objective" to str("Complex objective requiring coordinated analysis."),
                "include_executor" to prop("boolean", "Include implementation-focused executor; default true."),
                "planner_model" to str("Optional configured provider mode for planner."),
                "executor_model" to str("Optional configured provider mode for executor."),
                "auditor_model" to str("Optional configured provider mode for auditor."),
                "executor_write_paths" to str("Optional comma-separated exact files the executor may write. Maximum 8 files; never directories or broad roots. User confirmation is required."),
                "pipeline" to prop("boolean", "Run planner→executor→auditor with structured dependency reports; default true. false starts independent parallel agents."),
                "team_token_budget" to prop("integer", "Optional maximum combined provider-reported input+output tokens for the whole team. If present, use 1-1000000; omit it to disable the cap. When reached, new turns stop and remaining members are cancelled best-effort; in-flight provider calls may already have consumed tokens. Providers that omit usage cannot be capped accurately."),
                required = listOf("objective"),
            ),
        ),
        ToolSpec(LIST, "List supervised subagents with status, tokens and errors.", obj()),
        ToolSpec(RESULT, "Read one subagent's status and report. By default waits up to 20 seconds for a queued/running worker so the supervising agent can incorporate evidence before finishing.", obj("id" to str("Subagent id."), "wait_seconds" to prop("integer", "Optional wait, 0-60 seconds; default 20."), required = listOf("id"))),
        ToolSpec(TEAM_RESULT, "Consolidate all reports from one delegated team by team_id. Waits briefly for active members, then returns per-role evidence, aggregate status and token usage. This is structured evidence consolidation, not automatic consensus; the supervising agent must resolve conflicts and verify claims.", obj("team_id" to str("Team id returned by subagent_delegate_team."), "wait_seconds" to prop("integer", "Optional wait, 0-60 seconds; default 20."), required = listOf("team_id"))),
        ToolSpec(CANCEL, "Cancel a queued or running supervised subagent.", obj("id" to str("Subagent id."), required = listOf("id"))),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            START -> startSingle(args, context)
            DELEGATE_TEAM -> delegateTeam(args, context)
            LIST -> ok(render(center.list()))
            RESULT -> {
                val id = args.requireStr("id")
                var rec = center.get(id) ?: return fail("subagent not found")
                val waitMs = (args["wait_seconds"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(0, 60) * 1_000L
                val deadline = System.currentTimeMillis() + waitMs
                while ((rec.status == SubagentStatus.QUEUED || rec.status == SubagentStatus.RUNNING) && System.currentTimeMillis() < deadline) {
                    delay(500)
                    rec = center.get(id) ?: return fail("subagent not found")
                }
                ok(render(rec))
            }
            TEAM_RESULT -> {
                val teamId = args.requireStr("team_id")
                var members = center.list().filter { it.teamId == teamId }
                if (members.isEmpty()) return fail("team not found")
                val waitMs = (args["wait_seconds"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(0, 60) * 1_000L
                val deadline = System.currentTimeMillis() + waitMs
                while (members.any { it.status == SubagentStatus.QUEUED || it.status == SubagentStatus.RUNNING } && System.currentTimeMillis() < deadline) {
                    delay(250)
                    members = center.list().filter { it.teamId == teamId }
                }
                ok(renderTeam(teamId, members))
            }
            CANCEL -> ok(if (center.cancel(args.requireStr("id"))) "subagent cancellation requested" else "subagent not active or not found")
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: e.toString())
    }

    private suspend fun startSingle(args: JsonObject, context: ToolContext): ToolResult {
        val role = args.requireStr("role")
        val task = args.requireStr("task")
        val writeScope = writeScope(args.str("write_paths").orEmpty(), role)
        val requestedMode = args.str("model_mode").orEmpty()
        val selected = if (requestedMode.isBlank()) null else modelFactory?.invoke(requestedMode.uppercase())
        if (requestedMode.isNotBlank() && selected == null) return fail("model_mode $requestedMode is not configured or supported")
        val selectedModel = selected?.first ?: model
        val modelLabel = selected?.second ?: "supervising model"
        val ownerToken = subagentOwner(context)
        val selectedTooling = if (writeScope.isEmpty()) tooling else scopedWriteTooling(writeScope, ownerToken)
        val writeNote = writeScopeNote(writeScope)
        val hasWriteScope = writeScope.isNotEmpty()
        val category = if (hasWriteScope) RiskCategory.CHANGE else RiskCategory.MONEY
        val confirmationGate = if (hasWriteScope) writeGate else gate
        if (!confirmationGate.confirm(category, "Start a supervised headless subagent using $modelLabel? This consumes tokens/quota from the configured provider account.$writeNote")) {
            return ToolResult("DECLINED by user", null, null, null)
        }
        val effectiveTask = if (writeScope.isEmpty()) task else task + "\n\nScoped write access: you may modify only these exact files through subagent_write_file/subagent_edit_file/subagent_multi_edit:\n" + writeScope.joinToString("\n") { "- $it" } + WRITE_REPORT_REQUIREMENT
        val rec = center.start(selectedModel, role, effectiveTask, selectedTooling, modelLabel)
        return ok("subagent ${rec.id} ${rec.status.name.lowercase()} (${rec.role}, model=$modelLabel); max ${SubagentCenter.MAX_ACTIVE_TOTAL} active/queued, ${center.activeOrQueued()} now" + if (writeScope.isEmpty()) "" else "; scoped file writes enabled=${writeScope.size}")
    }

    private suspend fun delegateTeam(args: JsonObject, context: ToolContext): ToolResult {
        val objective = args.requireStr("objective")
        val includeExecutor = args.bool("include_executor") ?: true
        val executorPaths = args.str("executor_write_paths").orEmpty()
        if (!includeExecutor && executorPaths.isNotBlank()) return fail("executor_write_paths requires include_executor=true")
        val executorScope = writeScope(executorPaths, if (includeExecutor) "executor" else "")
        val pipeline = args.bool("pipeline") ?: true
        val teamTokenBudget = if (args.containsKey("team_token_budget")) {
            args["team_token_budget"]?.jsonPrimitive?.intOrNull ?: return fail("team_token_budget must be an integer between 1 and 1000000; omit it to disable the cap")
        } else 0
        if (args.containsKey("team_token_budget") && (teamTokenBudget < 1 || teamTokenBudget > 1_000_000)) return fail("team_token_budget must be between 1 and 1000000; omit it to disable the cap")
        val assignments = com.nexusai.app.SubagentOrchestrator.assignments(objective, includeExecutor, executorScope.isNotEmpty(), pipeline)
        val ownerToken = subagentOwner(context)
        val resolved = assignments.map { assignment ->
            val requested = args.str(assignment.role + "_model").orEmpty()
            val selected = if (requested.isBlank()) null else modelFactory?.invoke(requested.uppercase())
            if (requested.isNotBlank() && selected == null) return fail("model mode for ${assignment.role} is not configured or supported: $requested")
            val isWriteExecutor = assignment.role == "executor" && executorScope.isNotEmpty()
            val effectiveAssignment = if (!isWriteExecutor) assignment else assignment.copy(
                task = assignment.task + "\n\nScoped write access: you may modify only these exact files through subagent_write_file/subagent_edit_file/subagent_multi_edit:\n" + executorScope.joinToString("\n") { "- $it" } + WRITE_REPORT_REQUIREMENT,
            )
            ResolvedAgent(
                assignment = effectiveAssignment,
                model = selected?.first ?: model,
                label = selected?.second ?: "supervising model",
                tooling = if (isWriteExecutor) scopedWriteTooling(executorScope, ownerToken) else tooling,
            )
        }
        val summary = resolved.joinToString("; ") { "${it.assignment.role}=${it.label}" }
        val writeNote = writeScopeNote(executorScope)
        val hasWriteScope = executorScope.isNotEmpty()
        val category = if (hasWriteScope) RiskCategory.CHANGE else RiskCategory.MONEY
        val confirmationGate = if (hasWriteScope) writeGate else gate
        if (!confirmationGate.confirm(category, "Start ${resolved.size} supervised subagents ($summary)? This can consume tokens/quota from multiple configured providers.$writeNote")) return ToolResult("DECLINED by user", null, null, null)
        if (center.activeOrQueued() + resolved.size > com.nexusai.app.SubagentCenter.MAX_ACTIVE_TOTAL) {
            return fail("Not enough subagent slots: ${center.activeOrQueued()} active/queued, ${resolved.size} requested, maximum ${com.nexusai.app.SubagentCenter.MAX_ACTIVE_TOTAL}. Nothing was started.")
        }
        val started = mutableListOf<com.nexusai.app.SubagentRecord>()
        val teamId = "team_" + UUID.randomUUID().toString().take(8)
        try {
            resolved.forEach { item ->
                val dependencies = if (!pipeline) emptyList() else when (item.assignment.role) {
                    "executor" -> started.filter { it.role == "planner" }.map { it.id }
                    "auditor" -> started.map { it.id }
                    else -> emptyList()
                }
                started += center.start(item.model, item.assignment.role, item.assignment.task, item.tooling, item.label, teamId = teamId, dependsOn = dependencies, teamTokenBudget = teamTokenBudget, teamExpectedSize = resolved.size)
            }
        } catch (e: Exception) {
            started.forEach { center.cancel(it.id) }
            return fail("delegation rolled back after partial start failure: ${e.message}; started ids cancelled=${started.joinToString(",") { it.id }.ifBlank { "none" }}")
        }
        val budgetNote = if (teamTokenBudget > 0) "; team_token_budget=$teamTokenBudget provider-reported input+output tokens" else ""
        return ok("delegated team $teamId (${if (pipeline) "structured pipeline" else "parallel"}): " + started.joinToString(", ") { "${it.role}=${it.id}(${it.status.name.lowercase()}, ${it.modelLabel})" } + budgetNote + "; use subagent_team_result with team_id=$teamId for consolidated evidence or subagent_result for each id")
    }

    private fun writeScope(raw: String, role: String): List<String> {
        if (raw.isBlank()) return emptyList()
        if (writeExecutor == null) throw IllegalArgumentException("scoped executor writes are not available in this runtime")
        require(!isFeatureGroupDisabled("files")) { "advanced file tools are disabled in the chat feature panel" }
        val normalizedRole = role.lowercase()
        require(normalizedRole == "executor" || normalizedRole == "coder" || normalizedRole == "implementer") {
            "write_paths may only be granted to executor/coder/implementer roles"
        }
        val parts = raw.split(',').map { it.trim() }.filter { it.isNotBlank() }
        require(parts.isNotEmpty() && parts.size <= MAX_WRITE_SCOPE_FILES) { "write_paths must name 1-$MAX_WRITE_SCOPE_FILES exact files" }
        val result = parts.map { part ->
            require(part.length <= 500 && part.none { it == '*' || it == '?' || it == '[' || it == ']' || it == '\n' || it == '\r' }) { "write_paths entries must be literal file paths" }
            val canonical = File(SemanticFileLockStore.externalPath(part)).canonicalFile.path
            require(canonical.length > 2 && !File(canonical).isDirectory) { "write_paths entries must be exact files, not directories or broad roots: $part" }
            require(writeExecutor.isPathAuthorized(canonical)) { "write path is outside authorized file roots: $part" }
            canonical
        }.distinct()
        require(result.size == parts.size) { "write_paths contains duplicate files" }
        return result
    }

    private fun scopedWriteTooling(scope: List<String>, ownerToken: String): SubagentTooling {
        val executor = writeExecutor ?: throw IllegalStateException("scoped executor writes are unavailable")
        val writeSpecs = listOf(
            ToolSpec(
                WRITE_FILE,
                "Replace the complete text content of one exact approved file. Creates a backup. Maximum $MAX_SCOPE_WRITES writes total in this subagent; paths outside the approved scope are rejected.",
                obj("path" to str("Exact approved file path."), "content" to str("Complete replacement file content."), required = listOf("path", "content")),
            ),
            ToolSpec(
                EDIT_FILE,
                "Replace one unique exact text fragment in one exact approved file. Creates a backup. Maximum $MAX_SCOPE_WRITES writes total in this subagent; paths outside the approved scope are rejected.",
                obj("path" to str("Exact approved file path."), "oldText" to str("Unique existing text fragment."), "newText" to str("Replacement text."), required = listOf("path", "oldText", "newText")),
            ),
            ToolSpec(
                MULTI_EDIT,
                "Apply multiple exact text replacements transactionally across exact approved files. All edits are validated before writing; if any edit fails, prior files are restored. Maximum $MAX_SCOPE_WRITES operations total in this subagent; paths outside the approved scope are rejected.",
                obj(
                    "edits" to arr(
                        obj(
                            "path" to str("Exact approved file path."),
                            "oldText" to str("Unique existing text fragment unless replaceAll is true."),
                            "newText" to str("Replacement text."),
                            "replaceAll" to prop("boolean", "Replace every occurrence; default false."),
                            required = listOf("path", "oldText", "newText"),
                        ),
                        "Array of edit objects. Every path must be inside the approved exact-file scope.",
                    ),
                    required = listOf("edits"),
                ),
            ),
        )
        var writeAttempts = 0
        val base = tooling
        return SubagentTooling(base?.specs.orEmpty() + writeSpecs) { name, args ->
            when (name) {
                MULTI_EDIT -> {
                    val editsArray = args["edits"] as? JsonArray ?: throw ArgException("edits array required")
                    require(editsArray.isNotEmpty()) { "edits array must not be empty" }
                    val ops = editsArray.mapIndexed { index, element ->
                        val edit = element as? JsonObject ?: throw ArgException("edit #${index + 1} must be an object")
                        val canonical = File(SemanticFileLockStore.externalPath(edit.requireStr("path"))).canonicalFile.path
                        if (canonical !in scope) throw IllegalArgumentException("edit #${index + 1}: path is outside the approved executor write scope")
                        SubagentEditOperation(
                            path = canonical,
                            oldText = edit.requireStr("oldText"),
                            newText = edit.requireStr("newText"),
                            replaceAll = edit.bool("replaceAll") ?: false,
                        )
                    }
                    if (writeAttempts + ops.size > MAX_SCOPE_WRITES) throw IllegalStateException("scoped write limit reached ($MAX_SCOPE_WRITES)")
                    writeAttempts += ops.size
                    executor.executeMultiEdit(ownerToken, ops)
                }
                WRITE_FILE, EDIT_FILE -> {
                    if (writeAttempts >= MAX_SCOPE_WRITES) throw IllegalStateException("scoped write limit reached ($MAX_SCOPE_WRITES)")
                    writeAttempts++
                    val canonical = File(SemanticFileLockStore.externalPath(args.requireStr("path"))).canonicalFile.path
                    if (canonical !in scope) throw IllegalArgumentException("path is outside the approved executor write scope")
                    executor.execute(
                        SubagentWriteRequest(
                            ownerToken = ownerToken,
                            operation = if (name == WRITE_FILE) "write" else "edit",
                            path = canonical,
                            content = if (name == WRITE_FILE) args.requireStr("content") else "",
                            oldText = if (name == EDIT_FILE) args.requireStr("oldText") else "",
                            newText = if (name == EDIT_FILE) args.requireStr("newText") else "",
                        ),
                    )
                }
                else -> base?.execute(name, args) ?: "ERROR: tool not available to this subagent"
            }
        }
    }

    private fun writeScopeNote(scope: List<String>): String = if (scope.isEmpty()) "" else buildString {
        append("\nApproved write scope for executor file tools (exact files only):")
        scope.forEach { append("\n- ").append(it) }
        append("\nWrites are file-only, backed up, semantically locked, audited and limited to ").append(MAX_SCOPE_WRITES).append(" operations. No shell, secrets, messaging or device control is granted.")
    }

    private fun subagentOwner(context: ToolContext): String = context.ownerToken + ":subagent:" + UUID.randomUUID().toString().take(8)

    private data class ResolvedAgent(
        val assignment: com.nexusai.app.SubagentOrchestrator.Assignment,
        val model: ModelClient,
        val label: String,
        val tooling: SubagentTooling?,
    )

    private fun render(rec: com.nexusai.app.SubagentRecord): String = buildString {
        append("[${rec.id}] ${rec.status.name.lowercase()} role=${rec.role} tokens=${rec.inputTokens}/${rec.outputTokens}\n")
        if (rec.teamId.isNotBlank()) append("team: ").append(rec.teamId).append('\n')
        if (rec.dependsOn.isNotEmpty()) append("depends_on: ").append(rec.dependsOn.joinToString(",")).append('\n')
        append("task: ").append(rec.task.take(500)).append('\n')
        if (rec.actions.isNotEmpty()) append("actions: ").append(rec.actions.joinToString(", ")).append('\n')
        if (rec.result.isNotBlank()) append("result:\n").append(rec.result)
        if (rec.error.isNotBlank()) append("error: ").append(rec.error)
    }.trimEnd()

    private fun renderTeam(teamId: String, list: List<com.nexusai.app.SubagentRecord>): String = buildString {
        val active = list.count { it.status == SubagentStatus.QUEUED || it.status == SubagentStatus.RUNNING }
        val failed = list.count { it.status == SubagentStatus.FAILED || it.status == SubagentStatus.CANCELLED }
        val done = list.count { it.status == SubagentStatus.DONE }
        val expected = list.map { it.teamExpectedSize }.firstOrNull { it > 0 } ?: 0
        val missing = if (expected > 0) (expected - list.size).coerceAtLeast(0) else 0
        val state = if (missing > 0) " partial_history" else if (active == 0 && failed == 0) " complete" else if (active == 0) " finished_with_failures" else " running"
        append("team ").append(teamId).append(state)
        append(" members=").append(list.size).append(" done=").append(done).append(" failed_or_cancelled=").append(failed).append(" active=").append(active)
        if (expected > 0) append(" expected_members=").append(expected).append(" missing_reports=").append(missing)
        append(" tokens=").append(list.sumOf { it.inputTokens }).append('/').append(list.sumOf { it.outputTokens })
        list.map { it.teamTokenBudget }.firstOrNull { it > 0 }?.let { budget -> append(" team_token_budget=").append(budget).append(" used=").append(center.teamTokensUsed(teamId)) }
        append('\n')
        append("consolidated evidence below is not consensus; resolve contradictions and verify claims through the supervising agent.\n")
        val roleOrder = mapOf("planner" to 0, "executor" to 1, "auditor" to 2)
        list.sortedWith(compareBy({ roleOrder[it.role] ?: 9 }, { it.createdAtMs })).forEach { rec ->
            append("\n[").append(rec.role).append('/').append(rec.id).append("] ").append(rec.status.name.lowercase()).append('\n')
            if (rec.dependsOn.isNotEmpty()) append("depends_on: ").append(rec.dependsOn.joinToString(",")).append('\n')
            if (rec.actions.isNotEmpty()) append("actions: ").append(rec.actions.joinToString(", ")).append('\n')
            if (rec.result.isNotBlank()) {
                append("result:\n").append(rec.result.take(1_500)).append('\n')
                if (rec.result.length > 1_500) append("[result truncated: showing 1500 of ").append(rec.result.length).append(" chars; use subagent_result for ").append(rec.id).append(" to read the full report]\n")
            }
            if (rec.error.isNotBlank()) {
                append("error: ").append(rec.error.take(500)).append('\n')
                if (rec.error.length > 500) append("[error truncated: showing 500 of ").append(rec.error.length).append(" chars; use subagent_result for ").append(rec.id).append("]\n")
            }
        }
    }.trimEnd()

    private fun render(list: List<com.nexusai.app.SubagentRecord>): String =
        if (list.isEmpty()) "no supervised subagents in this app process" else list.joinToString("\n\n", transform = ::render)

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        const val START = "subagent_start"
        const val DELEGATE_TEAM = "subagent_delegate_team"
        const val LIST = "subagent_list"
        const val RESULT = "subagent_result"
        const val TEAM_RESULT = "subagent_team_result"
        const val CANCEL = "subagent_cancel"
        const val WRITE_FILE = "subagent_write_file"
        const val EDIT_FILE = "subagent_edit_file"
        const val MULTI_EDIT = "subagent_multi_edit"
        const val MAX_WRITE_SCOPE_FILES = 8
        const val MAX_SCOPE_WRITES = 12
        private const val WRITE_REPORT_REQUIREMENT = "\n\nAfter any write, report exactly which files changed and what verification the supervising agent must run. Never claim build/test verification you did not perform."
    }
}

package com.nexusai.agent

import com.nexusai.app.SubagentCenter
import com.nexusai.app.SubagentStatus
import com.nexusai.app.SubagentTooling
import com.nexusai.model.ModelClient
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Model-facing controls for bounded supervised headless subagents using the same authenticated model connection. */
internal class SubagentModule(
    private val center: SubagentCenter,
    private val model: ModelClient,
    private val gate: UserGate,
    private val tooling: SubagentTooling? = null,
    private val modelFactory: (suspend (String) -> Pair<com.nexusai.model.ModelClient, String>?)? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            START,
            "Start a bounded headless supervised subagent using the same authenticated provider/model connection. Use for parallel research, analysis, code review, comparison or planning. It cannot control the device, use secrets or perform side effects, but may use bounded read-only headless tools; you remain responsible for decisions and actions.",
            obj(
                "role" to str("Short role, e.g. researcher, reviewer, coder, comparator."),
                "task" to str("Self-contained task with needed context, expected evidence and output format."),
                "model_mode" to str("Optional configured provider mode such as OPENAI, GEMINI or COMPATIBLE; default uses the supervising model connection."),
                required = listOf("role", "task"),
            ),
        ),
        ToolSpec(
            DELEGATE_TEAM,
            "Delegate a complex objective to distinct planner/executor/auditor supervised subagents (executor analysis remains read-only; the supervising NEXUS agent performs real writes). Prevents duplicate active tasks and may use different configured provider modes.",
            obj(
                "objective" to str("Complex objective requiring coordinated analysis."),
                "include_executor" to prop("boolean", "Include implementation-focused executor analyst; default true."),
                "planner_model" to str("Optional configured provider mode for planner."),
                "executor_model" to str("Optional configured provider mode for executor analyst."),
                "auditor_model" to str("Optional configured provider mode for auditor."),
                required = listOf("objective"),
            ),
        ),
        ToolSpec(LIST, "List supervised subagents with status, tokens and errors.", obj()),
        ToolSpec(RESULT, "Read one subagent's status and report. By default waits up to 20 seconds for a queued/running worker so the supervising agent can incorporate evidence before finishing.", obj("id" to str("Subagent id."), "wait_seconds" to prop("integer", "Optional wait, 0-60 seconds; default 20."), required = listOf("id"))),
        ToolSpec(CANCEL, "Cancel a queued or running supervised subagent.", obj("id" to str("Subagent id."), required = listOf("id"))),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            START -> {
                val role = args.requireStr("role")
                val task = args.requireStr("task")
                val requestedMode = args.str("model_mode").orEmpty()
                val selected = if (requestedMode.isBlank()) null else modelFactory?.invoke(requestedMode.uppercase())
                if (requestedMode.isNotBlank() && selected == null) return fail("model_mode $requestedMode is not configured or supported")
                val selectedModel = selected?.first ?: model
                val modelLabel = selected?.second ?: "supervising model"
                if (!gate.confirm(RiskCategory.MONEY, "Start a supervised headless subagent using $modelLabel? This consumes tokens/quota from the configured provider account.")) {
                    ToolResult("DECLINED by user", null, null, null)
                } else {
                    val rec = center.start(selectedModel, role, task, tooling, modelLabel)
                    ok("subagent ${rec.id} ${rec.status.name.lowercase()} (${rec.role}, model=$modelLabel); max ${SubagentCenter.MAX_ACTIVE_TOTAL} active/queued, ${center.activeOrQueued()} now")
                }
            }
            DELEGATE_TEAM -> delegateTeam(args)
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
            CANCEL -> ok(if (center.cancel(args.requireStr("id"))) "subagent cancellation requested" else "subagent not active or not found")
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: e.toString())
    }

    private suspend fun delegateTeam(args: JsonObject): ToolResult {
        val objective = args.requireStr("objective")
        val includeExecutor = args.bool("include_executor") ?: true
        val assignments = com.nexusai.app.SubagentOrchestrator.assignments(objective, includeExecutor)
        val resolved = assignments.map { assignment ->
            val requested = args.str(assignment.role + "_model").orEmpty()
            val selected = if (requested.isBlank()) null else modelFactory?.invoke(requested.uppercase())
            if (requested.isNotBlank() && selected == null) return fail("model mode for ${assignment.role} is not configured or supported: $requested")
            Triple(assignment, selected?.first ?: model, selected?.second ?: "supervising model")
        }
        val summary = resolved.joinToString("; ") { "${it.first.role}=${it.third}" }
        if (!gate.confirm(RiskCategory.MONEY, "Start ${resolved.size} supervised subagents ($summary)? This can consume tokens/quota from multiple configured providers.")) return ToolResult("DECLINED by user", null, null, null)
        if (center.activeOrQueued() + resolved.size > com.nexusai.app.SubagentCenter.MAX_ACTIVE_TOTAL) {
            return fail("Not enough subagent slots: ${center.activeOrQueued()} active/queued, ${resolved.size} requested, maximum ${com.nexusai.app.SubagentCenter.MAX_ACTIVE_TOTAL}. Nothing was started.")
        }
        val started = mutableListOf<com.nexusai.app.SubagentRecord>()
        try {
            resolved.forEach { (assignment, selectedModel, label) ->
                started += center.start(selectedModel, assignment.role, assignment.task, tooling, label)
            }
        } catch (e: Exception) {
            started.forEach { center.cancel(it.id) }
            return fail("delegation rolled back after partial start failure: ${e.message}; started ids cancelled=${started.joinToString(",") { it.id }.ifBlank { "none" }}")
        }
        return ok("delegated team: " + started.joinToString(", ") { "${it.role}=${it.id}(${it.status.name.lowercase()}, ${it.modelLabel})" } + "; use subagent_result for each id")
    }

    private fun render(rec: com.nexusai.app.SubagentRecord): String = buildString {
        append("[${rec.id}] ${rec.status.name.lowercase()} role=${rec.role} tokens=${rec.inputTokens}/${rec.outputTokens}\n")
        append("task: ").append(rec.task.take(500)).append('\n')
        if (rec.actions.isNotEmpty()) append("actions: ").append(rec.actions.joinToString(", ")).append('\n')
        if (rec.result.isNotBlank()) append("result:\n").append(rec.result)
        if (rec.error.isNotBlank()) append("error: ").append(rec.error)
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
        const val CANCEL = "subagent_cancel"
    }
}

package com.nexusai.agent

import com.nexusai.app.AgenticCenter
import com.nexusai.app.AgenticStepStatus
import com.nexusai.model.ToolSpec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Structured Plan-Execute-Review controls available to every connected model; state is deterministic and user-visible. */
internal class AgenticCognitionModule(private val center: AgenticCenter, private val ownerToken: String = "") : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            PLAN,
            "Create or replace the structured execution plan for a non-trivial task. Include the objective, observable success criteria and ordered steps. Use before acting; keep it updated.",
            obj(
                "objective" to str("User-visible objective in one sentence."),
                "success_criteria" to arr(str("Observable result that must be true before finishing.")),
                "steps" to arr(str("Ordered concise execution/verification step.")),
                "step_dependencies" to arr(str("Optional dependency map in the form s3:s1,s2; dependencies must finish before that step starts.")),
                "step_parents" to arr(str("Optional hierarchy map in the form s3:s1 for subtasks.")),
                required = listOf("objective", "success_criteria", "steps"),
            ),
        ),
        ToolSpec(
            STEP,
            "Update one structured plan step with its real status and evidence. Never mark done without evidence.",
            obj(
                "step_id" to str("Step id returned by agent_plan, such as s1."),
                "status" to enumProp("New step status.", listOf("pending", "in_progress", "done", "blocked", "failed", "skipped")),
                "evidence" to str("Concrete evidence/result for this status."),
                required = listOf("step_id", "status", "evidence"),
            ),
        ),
        ToolSpec(
            REVIEW,
            "Review executed work before finishing a multi-step task: compare evidence with the success criteria, identify gaps and choose the next action.",
            obj(
                "evidence" to str("Concrete verified evidence gathered so far."),
                "gaps" to str("Remaining gaps, or 'none' only when every success criterion is satisfied."),
                "next_action" to str("What you will do next, or 'finish' when complete."),
                required = listOf("evidence", "gaps", "next_action"),
            ),
        ),
        ToolSpec(
            RECORD,
            "Record provider-neutral operational memory for continuity across models/process restarts.",
            obj(
                "kind" to enumProp("Type of durable operational note.", listOf("decision", "artifact", "error")),
                "text" to str("Concise factual note. For artifacts include file/result path or concrete output; never include secrets."),
                required = listOf("kind", "text"),
            ),
        ),
        ToolSpec(HANDOFF, "Return the provider-neutral handoff state that lets another model continue this task without losing objective, plan, evidence, decisions, artifacts, errors and next steps.", obj()),
        ToolSpec(STATUS, "Show the current structured agentic plan, evidence, review notes and phase.", obj()),
    )

    override val userText: Set<String> = setOf(PLAN, STEP, REVIEW, RECORD, HANDOFF, STATUS)

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            PLAN -> {
                val objective = args.requireStr("objective")
                val criteria = strings(args["success_criteria"])
                val steps = strings(args["steps"])
                val p = center.begin(objective, criteria, steps, strings(args["step_dependencies"]), strings(args["step_parents"]), ownerToken)
                ok("agentic plan created\n" + render(p))
            }
            STEP -> {
                val status = AgenticStepStatus.entries.firstOrNull { it.name.equals(args.requireStr("status"), true) }
                    ?: return ToolResult("ERROR: invalid step status", null, null, null)
                val p = center.updateStep(args.requireStr("step_id"), status, args.requireStr("evidence"))
                ok("step updated\n" + render(p))
            }
            REVIEW -> {
                val p = center.review(args.requireStr("evidence"), args.requireStr("gaps"), args.requireStr("next_action"))
                ok("review recorded\n" + render(p))
            }
            RECORD -> {
                val kind = args.requireStr("kind").lowercase()
                val text = args.requireStr("text")
                val p = when (kind) {
                    "decision" -> center.recordDecision(text)
                    "artifact" -> center.recordArtifact(text)
                    "error" -> center.recordError(text)
                    else -> return ToolResult("ERROR: invalid record kind", null, null, null)
                }
                ok("operational memory recorded\n" + render(p))
            }
            HANDOFF -> ok(center.handoff(ownerToken).ifBlank { "no active structured agentic plan for this run" })
            STATUS -> ok((center.plan.value?.let(::render) ?: "no active structured agentic plan") + "\n" + com.nexusai.model.ModelRoutingCenter.render())
            else -> ToolResult("ERROR: unknown tool $name", null, null, null)
        }
    } catch (e: Exception) {
        ToolResult("ERROR: " + (e.message ?: e.toString()), null, null, null)
    }

    private fun strings(v: kotlinx.serialization.json.JsonElement?): List<String> = when (v) {
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.content }
        is JsonPrimitive -> v.content.split('\n', ';').map { it.trim() }.filter { it.isNotBlank() }
        else -> emptyList()
    }

    private fun render(p: com.nexusai.app.AgenticRunPlan): String = buildString {
        append("objective: ").append(p.objective).append('\n')
        append("phase: ").append(p.phase.name.lowercase()).append('\n')
        append("success criteria:\n")
        p.successCriteria.forEach { append("- ").append(it).append('\n') }
        append("steps:\n")
        p.steps.forEach { s ->
            append("- ").append(s.id).append(' ').append(s.status.name.lowercase()).append(": ").append(s.text)
            if (s.dependsOn.isNotEmpty()) append(" | deps: ").append(s.dependsOn.joinToString(","))
            append(" | attempts: ").append(s.attempts).append('/').append(s.maxAttempts)
            if (s.evidence.isNotBlank()) append(" | evidence: ").append(s.evidence)
            append('\n')
        }
        if (p.decisions.isNotEmpty()) append("decisions:\n").append(p.decisions.takeLast(4).joinToString("\n") { "- $it" }).append('\n')
        if (p.artifacts.isNotEmpty()) append("artifacts:\n").append(p.artifacts.takeLast(5).joinToString("\n") { "- $it" }).append('\n')
        if (p.errors.isNotEmpty()) append("errors:\n").append(p.errors.takeLast(3).joinToString("\n") { "- $it" }).append('\n')
        if (p.reviewNotes.isNotEmpty()) append("reviews:\n").append(p.reviewNotes.takeLast(2).joinToString("\n"))
    }.trimEnd()

    private fun ok(text: String) = ToolResult(text, null, null, null)

    companion object {
        const val PLAN = "agent_plan"
        const val STEP = "agent_step"
        const val REVIEW = "agent_review"
        const val RECORD = "agent_record"
        const val HANDOFF = "agent_handoff"
        const val STATUS = "agent_status"
    }
}

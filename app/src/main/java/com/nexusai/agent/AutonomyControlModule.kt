package com.nexusai.agent

import com.nexusai.autonomy.AutonomyController
import com.nexusai.autonomy.AutonomyLevel
import com.nexusai.autonomy.PermanentCategoryGrant
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.risk.RiskGate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Exposes autonomy level control, permanent category grants, emergency kill-switch,
 * and verifiable operational learning tools to the main NEXUS agent.
 */
internal class AutonomyControlModule(
    private val controller: AutonomyController,
    private val gate: RiskGate,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "autonomy_status" -> {
                    val cfg = controller.config()
                    ok(
                        buildString {
                            append("level=").append(cfg.level.name)
                                .append(" kill_switch=").append(cfg.killSwitchActive)
                                .append(" spend=$").append(String.format("%.4f", cfg.spentTodayUsd))
                                .append("/$").append(String.format("%.2f", cfg.dailyBudgetUsd))
                                .append(" learnings=").append(cfg.learnings.size)
                            if (cfg.permanentGrants.isNotEmpty()) {
                                append("\npermanent_grants:\n")
                                cfg.permanentGrants.forEach { g ->
                                    append("- ").append(g.category)
                                        .append(" maxCost=$").append(g.maxDailyCostUsd)
                                        .append(" hours=").append(g.startHour).append("-").append(g.endHour)
                                        .append("\n")
                                }
                            }
                        }.trimEnd(),
                    )
                }
                "autonomy_set_level" -> {
                    val lvl = AutonomyLevel.valueOf(args.requireStr("level").uppercase())
                    if (!gate.confirm(RiskCategory.CHANGE, "Change NEXUS autonomy level to ${lvl.name}?")) return declined()
                    controller.setLevel(lvl)
                    ok("Autonomy level set to ${lvl.name}")
                }
                "autonomy_kill_switch" -> {
                    val active = args.bool("active") ?: true
                    val reason = args.str("reason") ?: ""
                    if (!active && !gate.confirm(RiskCategory.CHANGE, "Disable NEXUS emergency kill-switch and resume autonomous execution?")) {
                        return declined()
                    }
                    controller.setKillSwitch(active, reason)
                    ok("Kill-switch active=$active")
                }
                "autonomy_grant_category" -> {
                    val cat = args.requireStr("category")
                    val maxCost = args["max_daily_cost_usd"]?.jsonPrimitive?.doubleOrNull ?: 2.0
                    val startH = args.int("start_hour") ?: 0
                    val endH = args.int("end_hour") ?: 23
                    if (!gate.confirm(RiskCategory.CHANGE, "Grant permanent authorization for category '$cat' (maxDailyCost=$$maxCost, hours=$startH-$endH)?")) {
                        return declined()
                    }
                    val grant = PermanentCategoryGrant(
                        category = cat,
                        maxDailyCostUsd = maxCost,
                        startHour = startH.coerceIn(0, 23),
                        endHour = endH.coerceIn(0, 23),
                    )
                    controller.grantCategory(grant)
                    ok("Granted permanent category '$cat' (maxDailyCost=$maxCost, hours=$startH-$endH)")
                }
                "operational_learn" -> {
                    val tags = args["tags"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                    val entry = controller.recordLearning(
                        kind = args.str("kind") ?: "error_fix",
                        title = args.requireStr("title"),
                        problemOrContext = args.requireStr("context"),
                        verifiedSolution = args.requireStr("solution"),
                        evidence = args.str("evidence") ?: "",
                        tags = tags,
                    )
                    ok("Recorded operational learning [${entry.id}] (${entry.kind}, count=${entry.successCount}): ${entry.title}")
                }
                "operational_recall" -> {
                    val hits = controller.recallLearnings(args.str("query") ?: "", args.str("kind"))
                    if (hits.isEmpty()) ok("No operational learnings matched.")
                    else ok(hits.joinToString("\n\n") { e ->
                        "[${e.id}] (${e.kind}, ${e.successCount}x) ${e.title}\nContext: ${e.problemOrContext}\nVerified solution: ${e.verifiedSolution}" +
                            if (e.evidence.isNotBlank()) "\nEvidence: ${e.evidence}" else ""
                    })
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: Exception) {
            fail(e.message ?: "autonomy error")
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("autonomy_status", "Show active autonomy level (MANUAL/SUPERVISED/AUTONOMOUS/PROACTIVE), kill-switch, daily spend, and permanent category grants.", obj()),
            ToolSpec("autonomy_set_level", "Set autonomy level: MANUAL, SUPERVISED, AUTONOMOUS, or PROACTIVE.", obj("level" to str("MANUAL, SUPERVISED, AUTONOMOUS, or PROACTIVE."), required = listOf("level"))),
            ToolSpec("autonomy_kill_switch", "Immediately halt or resume autonomous/proactive/evolution execution.", obj("active" to buildJsonObject { put("type", "boolean"); put("description", "True to halt, false to resume.") }, "reason" to str("Optional reason."), required = listOf("active"))),
            ToolSpec(
                "autonomy_grant_category",
                "Create or update a permanent category authorization with cost and schedule bounds (only when explicitly requested by the user).",
                obj(
                    "category" to str("Category ID (e.g. coding, media_studio, social_read, self_evolution)."),
                    "max_daily_cost_usd" to buildJsonObject { put("type", "number"); put("description", "Max daily spend USD.") },
                    "start_hour" to buildJsonObject { put("type", "integer"); put("description", "Start hour 0-23.") },
                    "end_hour" to buildJsonObject { put("type", "integer"); put("description", "End hour 0-23.") },
                    required = listOf("category"),
                ),
            ),
            ToolSpec(
                "operational_learn",
                "Store a verified operational learning (error_fix, procedure, strategy, preference) with evidence so future runs improve without model weight training.",
                obj(
                    "kind" to str("error_fix, procedure, strategy, or preference."),
                    "title" to str("Short searchable title."),
                    "context" to str("Problem or task context."),
                    "solution" to str("Verified working solution or procedure."),
                    "evidence" to str("Test output or verification evidence."),
                    "tags" to arr(str("Tag"), "Optional search tags."),
                    required = listOf("title", "context", "solution"),
                ),
            ),
            ToolSpec("operational_recall", "Recall verified past error fixes, procedures, and strategies before solving a problem.", obj("query" to str("Keywords."), "kind" to str("Optional kind filter."))),
        )
    }
}

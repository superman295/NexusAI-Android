package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.persistent.PersistentAgentEngine
import com.nexusai.persistent.PersistentAgentStore
import com.nexusai.persistent.PersistentExecutionEnvironment
import com.nexusai.persistent.PersistentObjective
import com.nexusai.persistent.PersistentObjectiveStatus
import com.nexusai.risk.RiskCategory
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** Native tools exposing the real durable persistent-agent engine to the single model. */
internal class PersistentAgentModule(
    private val store: PersistentAgentStore,
    private val engine: PersistentAgentEngine,
    private val onStartService: () -> Unit,
    private val gate: UserGate? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "persistent_objective_upsert" -> {
                val objective = args.requireStr("objective")
                val title = args.str("title") ?: objective.take(56)
                val interval = args.int("interval_minutes") ?: 60
                val env = when (args.str("environment")?.trim()?.uppercase()) {
                    "REMOTE" -> PersistentExecutionEnvironment.REMOTE
                    "HYBRID" -> PersistentExecutionEnvironment.HYBRID
                    else -> PersistentExecutionEnvironment.LOCAL
                }
                val triggers = args["event_triggers"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                val desc = "Create/update persistent objective '$title' interval=${interval}m env=$env triggers=${triggers.joinToString()}. It can run later in background within the configured budget."
                if (gate?.confirm(RiskCategory.CHANGE, desc) == false) return declined()
                val existing = args.str("objective_id")?.let { store.get(it) }
                val saved = store.upsert(
                    (existing ?: PersistentObjective(id = args.str("objective_id") ?: "", title = title, objective = objective)).copy(
                        title = title,
                        objective = objective,
                        responsibilities = args.str("responsibilities") ?: "",
                        projectId = args.str("project_id") ?: "",
                        status = PersistentObjectiveStatus.QUEUED,
                        priority = args.int("priority") ?: 0,
                        autonomyLevel = args.int("autonomy_level") ?: 2,
                        environment = env,
                        workerServerId = args.str("worker_server_id") ?: "",
                        intervalMinutes = interval,
                        eventTriggers = triggers,
                        nextRunAtMs = 0L,
                        maxDurationMinutes = args.int("max_duration_minutes") ?: 45,
                        maxTokenBudget = args.int("max_tokens") ?: 160_000,
                        maxCorrections = args.int("max_corrections") ?: 2,
                    ),
                )
                engine.tick()
                runCatching { onStartService() }
                ok("Persistent objective ${saved.id} saved and queued: ${saved.title}")
            }
            "persistent_objective_list" -> {
                val list = store.load()
                if (list.isEmpty()) ok("No persistent objectives configured.")
                else ok(list.joinToString("\n\n") { o ->
                    "[${o.id}] ${o.status} priority=${o.priority} env=${o.environment} interval=${o.intervalMinutes}m next=${o.nextRunAtMs} task=${o.activeTaskId.ifBlank { "-" }}\n${o.title}\nlast=${o.lastResult.ifBlank { o.lastError.ifBlank { "-" }}}"
                })
            }
            "persistent_objective_pause" -> store.pause(args.requireStr("objective_id"))?.let { ok("Paused ${it.id}.") } ?: fail("Objective not found")
            "persistent_objective_resume" -> {
                val obj = store.resume(args.requireStr("objective_id")) ?: return fail("Objective not found")
                engine.tick()
                runCatching { onStartService() }
                ok("Resumed ${obj.id}.")
            }
            "persistent_objective_cancel" -> {
                val id = args.requireStr("objective_id")
                if (gate?.confirm(RiskCategory.DELETE, "Cancel persistent objective '$id'? The durable objective will stop future activations.") == false) return declined()
                store.cancel(id)?.let { ok("Cancelled ${it.id}.") } ?: fail("Objective not found")
            }
            "persistent_event" -> {
                val event = args.requireStr("event").lowercase()
                val matches = engine.recordEvent(event, args.str("detail") ?: "")
                if (matches > 0) {
                    engine.tick()
                    runCatching { onStartService() }
                }
                ok("Event $event recorded; matched $matches persistent objective(s).")
            }
            "persistent_tick" -> {
                val count = engine.tick()
                if (count > 0) runCatching { onStartService() }
                ok("Persistent engine tick complete; activated $count objective(s). No model work is performed while idle.")
            }
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: "persistent agent error")
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        private fun intProp(desc: String) = kotlinx.serialization.json.buildJsonObject {
            put("type", kotlinx.serialization.json.JsonPrimitive("integer"))
            put("description", kotlinx.serialization.json.JsonPrimitive(desc))
        }

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "persistent_objective_upsert",
                "Create or update a durable persistent objective for the single agent. It activates later by schedule/events through the real background queue with checkpoints/recovery. Requires confirmation.",
                obj(
                    "objective_id" to str("Optional existing objective id to update."),
                    "title" to str("Short objective title."),
                    "objective" to str("Permanent authorized objective and expected outcome."),
                    "responsibilities" to str("Explicit allowed responsibilities/boundaries."),
                    "project_id" to str("Optional project id."),
                    "priority" to intProp("Priority -100..100."),
                    "autonomy_level" to intProp("1 supervised, 2 balanced, 3 prolonged."),
                    "environment" to str("LOCAL, REMOTE or HYBRID."),
                    "worker_server_id" to str("Optional configured remote server/worker id."),
                    "interval_minutes" to intProp("Minutes between activations; 0 means one activation unless events trigger it."),
                    "event_triggers" to arr(str("Lowercase event trigger such as github.workflow.failed or task.completed."), "Events that activate this objective."),
                    "max_duration_minutes" to intProp("Maximum runtime per activation."),
                    "max_tokens" to intProp("Token budget per activation."),
                    "max_corrections" to intProp("Maximum automatic correction attempts before blocking."),
                    required = listOf("objective"),
                ),
            ),
            ToolSpec("persistent_objective_list", "List persistent objectives, state, schedule, active background task and latest result/error.", obj()),
            ToolSpec("persistent_objective_pause", "Pause future activations of a persistent objective.", obj("objective_id" to str("Objective id."), required = listOf("objective_id"))),
            ToolSpec("persistent_objective_resume", "Resume and queue a paused/blocked/completed persistent objective.", obj("objective_id" to str("Objective id."), required = listOf("objective_id"))),
            ToolSpec("persistent_objective_cancel", "Cancel future activations of a persistent objective after confirmation.", obj("objective_id" to str("Objective id."), required = listOf("objective_id"))),
            ToolSpec(
                "persistent_event",
                "Record a real external/system event and activate matching durable objectives. Use exact lowercase event names such as github.workflow.failed, github.push, task.completed or custom.project.event.",
                obj("event" to str("Lowercase event name."), "detail" to str("Optional concise event detail."), required = listOf("event")),
            ),
            ToolSpec("persistent_tick", "Check due persistent objectives once and enqueue real background activations; does not call the model when idle.", obj()),
        )
    }
}

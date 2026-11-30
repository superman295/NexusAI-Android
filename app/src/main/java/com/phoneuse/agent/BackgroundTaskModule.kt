package com.phoneuse.agent

import com.phoneuse.background.BackgroundTaskStore
import com.phoneuse.background.TaskExecutionMode
import com.phoneuse.model.ToolSpec
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Exposes persistent background task queue management (enqueue, list, pause, resume, cancel, checkpoint)
 * as native agent tools.
 */
internal class BackgroundTaskModule(
    private val store: BackgroundTaskStore,
    private val onStartService: () -> Unit = {},
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "bg_enqueue" -> {
                    val title = args.requireStr("title")
                    val prompt = args.requireStr("prompt")
                    val mode = when (args.str("mode")?.uppercase()) {
                        "UI_DEPENDENT", "UI" -> TaskExecutionMode.UI_DEPENDENT
                        else -> TaskExecutionMode.HEADLESS
                    }
                    val rec = store.enqueue(
                        title = title,
                        prompt = prompt,
                        executionMode = mode,
                        projectId = args.str("project_id"),
                        maxDurationMinutes = args.int("max_duration_min") ?: 30,
                        maxTokenBudget = args.int("max_tokens") ?: 120_000,
                        priority = args.int("priority") ?: 0,
                        dependsOn = args.str("depends_on")?.split(',', ';')?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList(),
                        recurrenceMinutes = args.int("recurrence_minutes") ?: 0,
                        delayMinutes = args.int("delay_minutes") ?: 0,
                    )
                    runCatching { onStartService() }
                    ok("Queued background task ${rec.id} (${rec.executionMode}): ${rec.title}")
                }
                "bg_list" -> {
                    val list = store.load()
                    if (list.isEmpty()) ok("Background task queue is empty.")
                    else ok(list.take(25).joinToString("\n") { t ->
                        "[${t.id}] ${t.status} (${t.executionMode}, ${t.progressPercent}%, priority=${t.priority}) ${t.title} — checkpoints=${t.checkpoints.size}${if (t.recurrenceMinutes > 0) " recurrence=${t.recurrenceMinutes}m" else ""}${t.lastError?.let { " err=$it" }.orEmpty()}"
                    })
                }
                "bg_pause" -> {
                    val rec = store.pause(args.requireStr("task_id")) ?: return fail("Task not found")
                    ok("Paused ${rec.id} (${rec.status})")
                }
                "bg_resume" -> {
                    val rec = store.resume(args.requireStr("task_id")) ?: return fail("Task not found")
                    runCatching { onStartService() }
                    ok("Resumed ${rec.id} (${rec.status})")
                }
                "bg_cancel" -> {
                    val rec = store.cancel(args.requireStr("task_id")) ?: return fail("Task not found")
                    ok("Cancelled ${rec.id}")
                }
                "bg_checkpoint" -> {
                    val id = args.requireStr("task_id")
                    val summary = args.requireStr("summary")
                    val pct = args.int("progress_percent")
                    val cur = store.get(id) ?: return fail("Task not found")
                    store.addCheckpoint(id, cur.checkpoints.size + 1, summary, progressPercent = pct)
                    ok("Checkpoint saved for $id.")
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: Exception) {
            fail(e.message ?: "background task error")
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        private fun intProp(desc: String) = buildJsonObject {
            put("type", JsonPrimitive("integer"))
            put("description", JsonPrimitive(desc))
        }

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "bg_enqueue",
                "Enqueue a long-running autonomous task into the persistent background queue (Foreground Service + WorkManager recovery).",
                obj(
                    "title" to str("Short task title."),
                    "prompt" to str("Full autonomous instructions."),
                    "mode" to str("'HEADLESS' (default, works with screen off) or 'UI_DEPENDENT' (requires unlocked screen)."),
                    "project_id" to str("Optional associated project ID."),
                    "max_duration_min" to intProp("Max runtime in minutes (default 30)."),
                    "max_tokens" to intProp("Max token budget (default 120000)."),
                    "priority" to intProp("Priority -100..100; higher runs first (default 0)."),
                    "depends_on" to str("Optional comma-separated task ids that must complete first."),
                    "recurrence_minutes" to intProp("Requeue a copy this many minutes after completion; 0 disables."),
                    "delay_minutes" to intProp("Wait this many minutes before first execution; 0 means now."),
                    required = listOf("title", "prompt"),
                ),
            ),
            ToolSpec("bg_list", "List background tasks, their statuses, progress, and checkpoint counts.", obj()),
            ToolSpec("bg_pause", "Pause a queued or running background task.", obj("task_id" to str("Task ID."), required = listOf("task_id"))),
            ToolSpec("bg_resume", "Resume a paused or failed background task.", obj("task_id" to str("Task ID."), required = listOf("task_id"))),
            ToolSpec("bg_cancel", "Cancel a background task.", obj("task_id" to str("Task ID."), required = listOf("task_id"))),
            ToolSpec(
                "bg_checkpoint",
                "Save a progress checkpoint for a running background task.",
                obj(
                    "task_id" to str("Task ID."),
                    "summary" to str("What was completed so far."),
                    "progress_percent" to intProp("0..100 progress percentage."),
                    required = listOf("task_id", "summary"),
                ),
            ),
        )
    }
}

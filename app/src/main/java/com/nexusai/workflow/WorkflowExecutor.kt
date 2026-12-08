package com.nexusai.workflow

import android.content.Context
import com.nexusai.background.BackgroundTaskStore
import com.nexusai.background.TaskExecutionMode
import com.nexusai.memory.MemoryScope
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.notify.AppScreen
import com.nexusai.notify.Notifier
import com.nexusai.notify.Tap
import com.nexusai.remote.RemoteServerStore
import com.nexusai.remote.RemoteSshSupport
import com.nexusai.security.AuditLogStore
import com.nexusai.studio.CreativeStudioEngine
import com.nexusai.studio.SocialCommercialConnectors
import com.nexusai.termux.CommandRiskLevel
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandRequest
import com.nexusai.termux.TermuxRiskClassifier
import kotlinx.coroutines.CancellationException
import java.io.File
import java.security.MessageDigest


/** Stable signature of the externally meaningful action. Display title and failure policy do not change the side effect. */
internal fun workflowStepSignature(step: WorkflowStep, workflowName: String = ""): String {
    fun part(builder: StringBuilder, value: String) {
        builder.append(value.length).append(':').append(value).append('\u0000')
    }
    val canonical = StringBuilder()
    val type = step.type.trim().uppercase()
    part(canonical, type)
    step.params.toSortedMap().forEach { (key, value) ->
        val effectiveValue = if ((type == WorkflowTypes.AGENT_TASK && key == "prompt") || (type == WorkflowTypes.NOTIFY && key == "message")) {
            value.replace("{{workflow}}", workflowName)
        } else {
            value
        }
        part(canonical, key)
        part(canonical, effectiveValue)
    }
    return MessageDigest.getInstance("SHA-256").digest(canonical.toString().toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/**
 * Executes user-approved workflows deterministically. AI work is delegated to the durable background-task queue;
 * built-in steps execute directly and record exact outputs. No hidden provider calls happen while a workflow is idle.
 */
class WorkflowExecutor(
    private val store: WorkflowStore,
    private val backgroundTasks: BackgroundTaskStore,
    private val termux: TermuxCommandBridge,
    private val social: SocialCommercialConnectors,
    private val studio: CreativeStudioEngine,
    private val memory: ScopedMemoryStore,
    private val remoteServers: RemoteServerStore? = null,
    private val audit: AuditLogStore? = null,
    private val context: Context? = null,
    private val isHalted: () -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Executes due interval/event workflows serially; returns how many workflow runs were started and finished here. */
    suspend fun runDue(maxWorkflows: Int = 1): Int {
        val nowMs = now()
        val due = (store.dueWorkflows(nowMs) + store.eventDueWorkflows(nowMs)).distinctBy { it.id }.take(maxWorkflows.coerceIn(1, 4))
        var count = 0
        for (workflow in due) {
            if (runWorkflow(workflow.id, if (workflow.trigger == WorkflowTypes.TRIGGER_EVENT) "EVENT" else "INTERVAL") != null) count++
        }
        return count
    }

    /** Runs one workflow now if it is not already running; null means it was missing, halted or already active. */
    suspend fun runWorkflow(workflowId: String, trigger: String = WorkflowTypes.TRIGGER_MANUAL): WorkflowRun? {
        if (isHalted()) {
            audit?.record("WORKFLOW", "run_blocked", "$workflowId emergency kill-switch active", allowed = false)
            return null
        }
        val workflow = store.get(workflowId) ?: return null
        val started = store.startRun(workflow.id, trigger) ?: return null
        val workflowRunId = started.recoveryRootRunId.ifBlank { started.id }
        val resumedFrom = started.resumedFromRunId.takeIf { it.isNotBlank() }?.let { store.runById(it) }
        val successfulCheckpoints = resumedFrom?.stepResults.orEmpty()
            .filter { result ->
                result.ok && result.stepSignature.isNotBlank() &&
                    workflow.steps.firstOrNull { it.id == result.stepId }?.let { workflowStepSignature(it, workflow.name) == result.stepSignature } == true
            }
            .associateBy { it.stepId }
        val results = mutableListOf<WorkflowStepResult>()
        suspend fun checkpoint() {
            // Carry inherited successful checkpoints forward immediately. If this resumed attempt is also
            // interrupted, nothing completed in an earlier attempt is lost merely because this run had not reached it yet.
            val merged = linkedMapOf<String, WorkflowStepResult>()
            successfulCheckpoints.forEach { (id, result) -> merged[id] = result }
            results.forEach { merged[it.stepId] = it }
            val ordered = workflow.steps.mapNotNull { merged[it.id] }
            store.finishRun(started.copy(status = WorkflowTypes.STATUS_RUNNING, stepResults = ordered, finishedAtMs = 0L))
        }
        checkpoint()
        var failed = ""
        var cancellation: CancellationException? = null
        try {
            for (step in workflow.steps) {
                val start = now()
                val signature = workflowStepSignature(step, workflow.name)
                val recovered = successfulCheckpoints[step.id]?.takeIf { it.stepSignature == signature }
                val output = if (recovered != null) {
                    "Recovered checkpoint without repeating side effects. Original output: " + recovered.output.take(2_800)
                } else try {
                    if (isHalted()) {
                        "BLOCKED: NEXUS emergency kill-switch is active; workflow step was not executed."
                    } else {
                        executeStep(step, workflow, workflowRunId)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "ERROR: " + (e.message ?: e.javaClass.simpleName)
                }
                val ok = !output.startsWith("ERROR:") && !output.startsWith("BLOCKED:") && !output.startsWith("NOT_CONFIGURED:")
                results += WorkflowStepResult(
                    stepId = step.id,
                    type = step.type,
                    title = step.title.ifBlank { step.type },
                    ok = ok,
                    output = output.take(3_500),
                    startedAtMs = start,
                    finishedAtMs = now(),
                    stepSignature = signature,
                )
                checkpoint()
                if (!ok) {
                    audit?.record("WORKFLOW", "step_failed", "${workflow.id}/${step.id}: ${output.take(160)}", allowed = false)
                    if (!step.continueOnError) {
                        failed = "step ${step.id}: " + output.take(500)
                        break
                    }
                }
            }
        } catch (e: CancellationException) {
            cancellation = e
        }
        val ts = now()
        if (cancellation != null) {
            val interrupted = started.copy(
                status = WorkflowTypes.STATUS_FAILED,
                stepResults = results,
                error = "workflow execution cancelled; partial results preserved",
                finishedAtMs = ts,
            )
            store.finishRun(interrupted)
            audit?.record("WORKFLOW", "run_cancelled", workflow.id, allowed = false)
            throw cancellation
        }
        val status = if (failed.isBlank()) WorkflowTypes.STATUS_COMPLETED else WorkflowTypes.STATUS_FAILED
        val finished = started.copy(
            status = status,
            stepResults = results,
            error = failed,
            finishedAtMs = ts,
        )
        store.finishRun(finished)
        store.update(workflow.id) { wf ->
            wf.copy(
                lastRunAtMs = ts,
                lastRunStatus = status,
                runCount = wf.runCount + 1,
                nextRunAtMs = when (wf.trigger) {
                    WorkflowTypes.TRIGGER_INTERVAL -> ts + wf.intervalMinutes.coerceAtLeast(15) * 60_000L
                    WorkflowTypes.TRIGGER_EVENT -> 0L
                    else -> wf.nextRunAtMs
                },
            )
        }
        audit?.record("WORKFLOW", "run_finished", "${workflow.id} status=$status steps=${results.size}", allowed = status == WorkflowTypes.STATUS_COMPLETED)
        if (trigger != WorkflowTypes.TRIGGER_MANUAL) postCompletionNotification(workflow, finished)
        return finished
    }

    private suspend fun executeStep(step: WorkflowStep, workflow: WorkflowDefinition, workflowRunId: String): String {
        val p = step.params
        return when (step.type) {
            WorkflowTypes.AGENT_TASK -> {
                val prompt = p.getValue("prompt").replace("{{workflow}}", workflow.name).trim()
                val task = backgroundTasks.enqueue(
                    title = p["title"]?.takeIf { it.isNotBlank() } ?: "Workflow: ${workflow.name}",
                    prompt = prompt,
                    executionMode = if (p["ui_dependent"] == "true") TaskExecutionMode.UI_DEPENDENT else TaskExecutionMode.HEADLESS,
                    maxDurationMinutes = p["max_duration_minutes"]?.toIntOrNull() ?: 30,
                    maxTokenBudget = p["max_token_budget"]?.toIntOrNull() ?: 120_000,
                    priority = p["priority"]?.toIntOrNull() ?: 0,
                    idempotencyKey = "workflow:$workflowRunId:${step.id}:${workflowStepSignature(step, workflow.name)}",
                )
                audit?.record("WORKFLOW", "enqueue_agent_task", "${workflow.id}/${step.id}->${task.id}")
                "Queued durable agent task ${task.id}. The workflow step is complete when queued; open Background jobs to inspect execution."
            }
            WorkflowTypes.NOTIFY -> {
                val message = p.getValue("message").replace("{{workflow}}", workflow.name)
                val posted = postStepNotification(workflow.name, message)
                if (posted) "Notification posted." else "ERROR: notification permission unavailable; message was not posted: ${message.take(240)}"
            }
            WorkflowTypes.TERMUX_COMMAND -> {
                val command = p.getValue("command")
                val risk = TermuxRiskClassifier.classify(command)
                if (risk == CommandRiskLevel.DESTRUCTIVE) {
                    return "BLOCKED: destructive commands are never executed unattended by workflows."
                }
                if (risk == CommandRiskLevel.INSTALL && p["allow_install"] != "true") {
                    return "BLOCKED: install/upgrade commands require step parameter allow_install=true in a user-reviewed workflow."
                }
                val result = termux.execute(
                    TermuxCommandRequest(
                        command = command,
                        workingDir = p["working_dir"].orEmpty().ifBlank { TermuxCommandRequest.DEFAULT_WORKDIR },
                        timeoutMs = (p["timeout_sec"]?.toLongOrNull() ?: 120L).coerceIn(5, 600) * 1000L,
                    ),
                )
                audit?.record("WORKFLOW", "termux_step", "${workflow.id}/${step.id} exit=${result.exitCode}", allowed = result.isSuccess)
                if (result.isSuccess) result.formatForAgent(3_000) else "ERROR: Termux exit ${result.exitCode}: ${result.formatForAgent(1_200)}"
            }
            WorkflowTypes.SSH_WORKER_SUBMIT -> {
                val servers = remoteServers ?: return "ERROR: SSH remote server store unavailable in this runtime."
                val server = servers.get(p.getValue("server_id")) ?: return "ERROR: SSH server not found: ${p.getValue("server_id")}"
                val command = p.getValue("command")
                val risk = TermuxRiskClassifier.classify(command)
                if (risk == CommandRiskLevel.DESTRUCTIVE) {
                    return "BLOCKED: destructive remote worker commands are never executed unattended by workflows."
                }
                if (risk != CommandRiskLevel.SAFE && p["allow_write"] != "true") {
                    return "BLOCKED: write/build remote commands require step parameter allow_write=true in a user-reviewed workflow."
                }
                val jobId = RemoteSshSupport.newJobId(now())
                val remoteCommand = RemoteSshSupport.workerSubmitCommand(jobId, command)
                val sshCommand = RemoteSshSupport.sshCommand(server, remoteCommand)
                val result = termux.execute(TermuxCommandRequest(command = sshCommand, timeoutMs = 60_000))
                audit?.record("WORKFLOW", "ssh_worker_submit", "${workflow.id}/${step.id} server=${server.id} job=$jobId exit=${result.exitCode}", allowed = result.isSuccess)
                if (result.isSuccess) "Submitted distributed remote worker job $jobId on ${server.name}. Use ssh_worker_result to inspect completion.\n" + result.formatForAgent(1_200)
                else "ERROR: remote worker submit failed exit ${result.exitCode}: ${result.formatForAgent(1_000)}"
            }
            WorkflowTypes.SOCIAL_YOUTUBE_TRENDS -> social.youtubeSearchTrends(p.getValue("query"), p["max_results"]?.toIntOrNull() ?: 5)
            WorkflowTypes.SOCIAL_INSTAGRAM_INSIGHTS -> social.instagramInsights(p.getValue("ig_user_id"))
            WorkflowTypes.SOCIAL_TIKTOK_METRICS -> social.tiktokUserMetrics()
            WorkflowTypes.STUDIO_RENDER_VIDEO -> {
                val (asset, message) = studio.produceVideoMp4(
                    filename = p.getValue("filename"),
                    durationSec = p["duration_sec"]?.toIntOrNull() ?: 5,
                    width = p["width"]?.toIntOrNull() ?: 720,
                    height = p["height"]?.toIntOrNull() ?: 1280,
                    bgColor = p["bg_color"] ?: "0x0F172A",
                    audioFile = p["audio_path"]?.takeIf { it.isNotBlank() }?.let(::File),
                    subtitleFile = p["subtitle_path"]?.takeIf { it.isNotBlank() }?.let(::File),
                )
                if (asset == null) message else message
            }
            WorkflowTypes.MEMORY_NOTE -> {
                val scope = MemoryScope.entries.firstOrNull { it.name.equals(p["scope"] ?: "EPISODIC", ignoreCase = true) } ?: MemoryScope.EPISODIC
                val entry = memory.save(
                    scope,
                    p.getValue("title").replace("{{workflow}}", workflow.name),
                    p.getValue("content").replace("{{workflow}}", workflow.name),
                    scopeId = p["scope_id"].orEmpty(),
                    tags = (p["tags"].orEmpty().split(',', ';').map { it.trim() }.filter { it.isNotEmpty() } + "workflow").distinct(),
                )
                "Saved scoped memory ${entry.id} in ${entry.scope}."
            }
            else -> "ERROR: unsupported step type ${step.type}"
        }
    }

    private fun postStepNotification(title: String, message: String): Boolean {
        val ctx = context ?: return false
        val notification = Notifier.builder(ctx, Notifier.Channel.ROUTINES, quiet = false)
            .setContentTitle(title.take(80))
            .setContentText(message.take(160))
            .setStyle(android.app.Notification.BigTextStyle().bigText(message.take(1_500)))
            .setContentIntent(Notifier.open(ctx, Tap.Screen(AppScreen.HOME)))
            .setAutoCancel(true)
            .build()
        return Notifier.post(ctx, "workflow", (title + message).hashCode(), notification)
    }

    private fun postCompletionNotification(workflow: WorkflowDefinition, run: WorkflowRun) {
        val message = if (run.status == WorkflowTypes.STATUS_COMPLETED) {
            "Workflow concluído com ${run.stepResults.size} etapas."
        } else {
            "Workflow falhou: ${run.error.take(180)}"
        }
        postStepNotification("NEXUS Workflow: ${workflow.name}", message)
    }
}

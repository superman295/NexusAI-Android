package com.nexusai.persistent

import com.nexusai.background.BackgroundTaskStore
import com.nexusai.background.TaskExecutionMode
import com.nexusai.memory.MemoryScope
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.security.AuditLogStore

/**
 * Event-driven persistent engine for one continuous agent. It never polls the model while idle:
 * activations are materialized as durable background tasks only when a schedule/event/recovery says work exists.
 */
class PersistentAgentEngine(
    private val objectives: PersistentAgentStore,
    private val backgroundTasks: BackgroundTaskStore,
    private val memory: ScopedMemoryStore,
    private val audit: AuditLogStore,
    /** Workflow Builder and other durable automation listeners; invoked after the objective matcher. */
    private val eventListeners: List<suspend (String, String) -> Unit> = emptyList(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Enqueues due objectives. Returns the number of new background activations. */
    suspend fun tick(maxActivations: Int = 2): Int {
        objectives.recoverInterrupted()
        var count = 0
        for (objective in objectives.dueObjectives().take(maxActivations.coerceIn(1, 5))) {
            val prompt = buildActivationPrompt(objective)
            val task = backgroundTasks.enqueue(
                title = "Persistent: ${objective.title}",
                prompt = prompt,
                executionMode = TaskExecutionMode.HEADLESS,
                projectId = objective.projectId.ifBlank { null },
                maxDurationMinutes = objective.maxDurationMinutes,
                maxTokenBudget = objective.maxTokenBudget,
                priority = objective.priority + 10,
            )
            objectives.update(objective.id) {
                it.copy(
                    status = PersistentObjectiveStatus.RUNNING,
                    activeTaskId = task.id,
                    lastRunAtMs = now(),
                    nextRunAtMs = 0L,
                    history = (it.history + PersistentAgentEvent(now(), "activation", "Activated as background task ${task.id}.")).takeLast(80),
                )
            }
            audit.record("PERSISTENT", "objective_activate", "${objective.id} -> ${task.id}")
            count++
        }
        return count
    }

    /** Marks an external event and queues matching objectives without calling the model unless there is matching work. */
    suspend fun recordEvent(event: String, detail: String = ""): Int {
        val normalized = event.trim().lowercase()
        if (normalized.isBlank()) return 0
        val matches = objectives.eventMatches(normalized)
        matches.forEach { obj ->
            objectives.update(obj.id) {
                it.copy(
                    status = PersistentObjectiveStatus.QUEUED,
                    nextRunAtMs = 0L,
                    history = (it.history + PersistentAgentEvent(now(), "event", "Event $normalized matched.", detail)).takeLast(80),
                )
            }
        }
        if (matches.isNotEmpty()) audit.record("PERSISTENT", "event_match", "$normalized matched=${matches.size}")
        eventListeners.forEach { listener ->
            runCatching { listener(normalized, detail) }
                .onFailure { audit.record("PERSISTENT", "event_listener_failed", "$normalized: ${it.message?.take(120)}", allowed = false) }
        }
        return matches.size
    }

    /** Completion callback from the background queue. Success is recorded as an execution-cycle result, not fake proof. */
    suspend fun taskFinished(taskId: String, success: Boolean, summary: String, toolsUsed: List<String> = emptyList(), filesModified: List<String> = emptyList(), tokensUsed: Int = 0, estimatedCostUsd: Double = 0.0) {
        val objective = objectives.load().firstOrNull { it.activeTaskId == taskId } ?: return
        val ts = now()
        if (success) {
            memory.save(
                MemoryScope.EPISODIC,
                "Persistent objective cycle: ${objective.title}",
                summary.take(1800),
                scopeId = objective.projectId.ifBlank { objective.id },
                tags = listOf("persistent-agent", objective.id),
            )
            objectives.update(objective.id) {
                val recurring = it.intervalMinutes > 0 || it.eventTriggers.isNotEmpty()
                it.copy(
                    status = if (recurring) PersistentObjectiveStatus.WAITING else PersistentObjectiveStatus.COMPLETED,
                    activeTaskId = "",
                    correctionCount = 0,
                    lastResult = summary.take(1200),
                    lastError = "",
                    toolsUsed = (it.toolsUsed + toolsUsed).distinct().takeLast(80),
                    filesModified = (it.filesModified + filesModified).distinct().takeLast(120),
                    tokensUsed = it.tokensUsed + tokensUsed,
                    estimatedCostUsd = it.estimatedCostUsd + estimatedCostUsd,
                    nextRunAtMs = if (it.intervalMinutes > 0) ts + it.intervalMinutes * 60_000L else 0L,
                    history = (it.history + PersistentAgentEvent(ts, "result", "Execution cycle completed.", summary)).takeLast(80),
                )
            }
            audit.record("PERSISTENT", "objective_cycle_completed", objective.id)
        } else {
            val blocked = isBlockingFailure(summary)
            val corrections = objective.correctionCount + 1
            memory.save(
                MemoryScope.SOLVED_ISSUE,
                "Persistent objective failure: ${objective.title}",
                summary.take(1800),
                scopeId = objective.projectId.ifBlank { objective.id },
                tags = listOf("persistent-agent", "failure", objective.id),
            )
            objectives.update(objective.id) {
                it.copy(
                    status = if (blocked || corrections > it.maxCorrections) PersistentObjectiveStatus.BLOCKED else PersistentObjectiveStatus.QUEUED,
                    activeTaskId = "",
                    correctionCount = corrections,
                    lastError = summary.take(1200),
                    toolsUsed = (it.toolsUsed + toolsUsed).distinct().takeLast(80),
                    filesModified = (it.filesModified + filesModified).distinct().takeLast(120),
                    tokensUsed = it.tokensUsed + tokensUsed,
                    estimatedCostUsd = it.estimatedCostUsd + estimatedCostUsd,
                    nextRunAtMs = if (blocked || corrections > it.maxCorrections) 0L else ts + 5 * 60_000L,
                    history = (it.history + PersistentAgentEvent(ts, if (blocked) "blocked" else "correction", "Execution cycle failed; correction $corrections/${it.maxCorrections}.", summary)).takeLast(80),
                )
            }
            audit.record("PERSISTENT", "objective_cycle_failed", "${objective.id}: ${summary.take(160)}", allowed = false)
        }
    }

    suspend fun buildActivationPrompt(objective: PersistentObjective): String {
        val relevantMemory = memory.retrieveRelevant(
            objective.title + "\n" + objective.objective + "\n" + objective.responsibilities,
            scopeId = objective.projectId.ifBlank { null },
            maxResults = 6,
            maxChars = 2_400,
        )
        val memoryText = if (relevantMemory.isEmpty()) {
            "No relevant persistent memory was selected."
        } else {
            relevantMemory.joinToString("\n") { "- [${it.scope}] ${it.title}: ${it.content.take(320)}" }
        }
        val envText = when (objective.environment) {
            PersistentExecutionEnvironment.LOCAL -> "LOCAL: use Android/Termux/local files and tools."
            PersistentExecutionEnvironment.REMOTE -> "REMOTE: prefer the configured SSH worker/server ${objective.workerServerId.ifBlank { "(select configured worker)"}}; use local tools only for coordination. Submit long-running shell work with ssh_worker_submit so the worker can continue while the phone is off; use ssh_worker_jobs/ssh_worker_output/ssh_worker_result/checkpoints when the phone returns and ssh_worker_cancel after confirmation when a queued/running job must stop."
            PersistentExecutionEnvironment.HYBRID -> "HYBRID: divide work deliberately between local Android/Termux and configured remote workers/servers. Put long-running compile/render/download jobs on the remote worker when continuity with the phone off is required, and keep coordination checkpoints in the persistent queue."
        }
        return buildString {
            append("PERSISTENT AGENT ACTIVATION — one single-model agent, not a multiagent system.\n")
            append("Objective: ").append(objective.objective).append('\n')
            if (objective.responsibilities.isNotBlank()) append("Authorized responsibilities: ").append(objective.responsibilities).append('\n')
            append("Environment: ").append(envText).append('\n')
            append("Execution rules: plan adaptively; use only relevant tools; verify results objectively with tests/logs/files when available; save checkpoints with bg_checkpoint; compact context; do not make redundant calls; stop when blocked and state exactly what user action/permission/credential is needed. Never expand permissions beyond the authorized objective.\n")
            append("Programming priority when relevant: JavaScript, TypeScript, Node/npm, C/C++, Clang, CMake, Android NDK, ARM64, Minecraft Bedrock, LeviLauncher/Preloader only with verified SDK/API evidence.\n")
            append("Relevant memory (selective retrieval, not full memory):\n").append(memoryText).append('\n')
            append("Recent persistent history:\n")
            objective.history.takeLast(8).forEach { append("- ").append(it.kind).append(": ").append(it.summary).append('\n') }
            append("At the end, provide objective evidence: tools used, files modified, tests/checks run, remaining blockers and next scheduled action.")
        }
    }

    private fun isBlockingFailure(text: String): Boolean {
        val q = text.lowercase()
        return listOf("permission", "credential", "unauthorized", "authentication", "api key", "not configured", "user action", "blocked", "denied").any { it in q }
    }
    @Volatile private var lastGitHubPollAtMs: Long = 0L

    /** Poll GitHub Actions at most once per interval and convert newly observed workflow conclusions into durable events. */
    suspend fun pollGitHubEvents(github: com.nexusai.github.GitHubClient, minIntervalMs: Long = 5 * 60_000L): Int {
        val t = now()
        if (t - lastGitHubPollAtMs < minIntervalMs) return 0
        lastGitHubPollAtMs = t
        var count = 0
        objectives.load().filter { obj ->
            obj.status != PersistentObjectiveStatus.PAUSED && obj.status != PersistentObjectiveStatus.CANCELLED &&
                obj.eventTriggers.any { it.startsWith("github.workflow.") }
        }.forEach { obj ->
            val repo = parseGitHubRepo(listOf(obj.projectId, obj.responsibilities, obj.objective).joinToString(" ")) ?: return@forEach
            val runs = runCatching { github.listWorkflowRuns(repo.first, repo.second, perPage = 3) }.getOrElse { return@forEach }
            val run = runs.firstOrNull { it.status.equals("completed", true) } ?: return@forEach
            val marker = "github.run.${run.id}"
            if (obj.history.any { it.detail.contains(marker) }) return@forEach
            val failed = run.conclusion.equals("failure", true) || run.conclusion.equals("timed_out", true) || run.conclusion.equals("cancelled", true)
            val wanted = if (failed) "github.workflow.failed" else "github.workflow.completed"
            if (obj.eventTriggers.any { wanted == it || wanted.startsWith("$it.") || it.startsWith("$wanted.") }) {
                val detail = "${repo.first}/${repo.second} run ${run.id} ${run.name} conclusion=${run.conclusion} $marker ${run.htmlUrl}"
                count += recordEvent(wanted, detail)
            }
        }
        return count
    }

    companion object {
        private val REPO = Regex("(?<![A-Za-z0-9_.-])([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)(?![A-Za-z0-9_.-])")
        fun parseGitHubRepo(text: String): Pair<String, String>? = REPO.find(text)?.destructured?.let { (owner, repo) -> owner to repo.removeSuffix(".git") }
    }

}

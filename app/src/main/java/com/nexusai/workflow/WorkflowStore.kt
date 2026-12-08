package com.nexusai.workflow

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

object WorkflowValidation {
    private val ID = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]{0,60}$")

    fun normalize(input: WorkflowDefinition, now: Long): WorkflowDefinition {
        val id = input.id.trim().ifBlank { "wf_" + UUID.randomUUID().toString().take(8) }
        require(ID.matches(id)) { "workflow id must use letters, numbers, dot, underscore or hyphen" }
        val name = input.name.trim()
        require(name.isNotBlank() && name.length <= 90) { "workflow name is required (max 90 chars)" }
        val trigger = input.trigger.trim().uppercase()
        require(trigger in WorkflowTypes.triggers) { "trigger must be MANUAL, INTERVAL or EVENT" }
        val interval = input.intervalMinutes
        if (trigger == WorkflowTypes.TRIGGER_INTERVAL) require(interval in 15..(7 * 24 * 60)) { "intervalMinutes must be 15..10080; Android minimum reliable periodic interval is 15 minutes" }
        if (trigger == WorkflowTypes.TRIGGER_EVENT) {
            val ev = input.eventName.trim().lowercase()
            require(ev.matches(Regex("^[a-z0-9][a-z0-9_.-]{2,100}$"))) { "event workflows need a lowercase eventName such as github.workflow.failed" }
        }
        require(input.steps.isNotEmpty() && input.steps.size <= 16) { "workflow needs 1..16 steps" }
        val seen = mutableSetOf<String>()
        val steps = input.steps.mapIndexed { index, step ->
            val sid = step.id.trim().ifBlank { "step_${index + 1}" }
            require(ID.matches(sid)) { "invalid step id $sid" }
            require(seen.add(sid)) { "duplicate step id $sid" }
            val type = step.type.trim().uppercase()
            require(type in WorkflowTypes.steps) { "unsupported step type $type" }
            val params = step.params.mapKeys { it.key.trim().lowercase() }.filterKeys { it.isNotBlank() }
            validateStep(type, params)
            step.copy(id = sid, type = type, title = step.title.trim().take(90), params = params)
        }
        return input.copy(
            id = id,
            name = name,
            description = input.description.trim().take(500),
            trigger = trigger,
            intervalMinutes = interval.coerceIn(0, 7 * 24 * 60),
            eventName = input.eventName.trim().lowercase(),
            steps = steps,
            nextRunAtMs = if (input.nextRunAtMs > 0) input.nextRunAtMs else if (trigger == WorkflowTypes.TRIGGER_INTERVAL) now + interval * 60_000L else 0L,
            updatedAtMs = now,
            createdAtMs = if (input.createdAtMs > 0) input.createdAtMs else now,
        )
    }

    private fun validateStep(type: String, params: Map<String, String>) {
        fun required(key: String) = require(params[key]?.isNotBlank() == true) { "$type requires parameter '$key'" }
        when (type) {
            WorkflowTypes.AGENT_TASK -> required("prompt")
            WorkflowTypes.NOTIFY -> required("message")
            WorkflowTypes.TERMUX_COMMAND -> required("command")
            WorkflowTypes.SSH_WORKER_SUBMIT -> {
                required("server_id")
                required("command")
            }
            WorkflowTypes.SOCIAL_YOUTUBE_TRENDS -> required("query")
            WorkflowTypes.SOCIAL_INSTAGRAM_INSIGHTS -> required("ig_user_id")
            WorkflowTypes.SOCIAL_TIKTOK_METRICS -> Unit
            WorkflowTypes.STUDIO_RENDER_VIDEO -> required("filename")
            WorkflowTypes.MEMORY_NOTE -> {
                required("title")
                required("content")
            }
        }
    }
}

/** Atomic JSON persistence for workflow definitions and bounded execution history. */
class WorkflowStore(
    private val definitionsFile: File,
    private val historyFile: File = File(definitionsFile.parentFile, "workflow_history.json"),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val _workflows = MutableStateFlow<List<WorkflowDefinition>>(emptyList())
    val workflows: StateFlow<List<WorkflowDefinition>> = _workflows.asStateFlow()
    private val _runs = MutableStateFlow<List<WorkflowRun>>(emptyList())
    val runs: StateFlow<List<WorkflowRun>> = _runs.asStateFlow()
    private var loaded = false

    suspend fun load(): List<WorkflowDefinition> = mutex.withLock {
        ensureLoadedLocked()
        _workflows.value
    }

    suspend fun upsert(input: WorkflowDefinition): WorkflowDefinition = mutex.withLock {
        ensureLoadedLocked()
        val normalized = WorkflowValidation.normalize(input, now())
        val existing = _workflows.value.firstOrNull { it.id == normalized.id }
        if (existing == null && _workflows.value.size >= MAX_WORKFLOWS) {
            throw IllegalStateException("workflow limit reached ($MAX_WORKFLOWS); delete one before saving another")
        }
        val merged = if (existing != null) {
            normalized.copy(
                createdAtMs = existing.createdAtMs,
                runCount = existing.runCount,
                lastRunAtMs = existing.lastRunAtMs,
                lastRunStatus = existing.lastRunStatus,
                // Editing an interval workflow recomputes its next fire time; otherwise a changed interval could keep a stale schedule.
                nextRunAtMs = normalized.nextRunAtMs,
            )
        } else normalized
        _workflows.value = (_workflows.value.filterNot { it.id == merged.id } + merged).sortedBy { it.name.lowercase() }
        saveDefinitionsLocked()
        merged
    }

    suspend fun get(id: String): WorkflowDefinition? = mutex.withLock {
        ensureLoadedLocked()
        _workflows.value.firstOrNull { it.id == id }
    }

    suspend fun delete(id: String): Boolean = mutex.withLock {
        ensureLoadedLocked()
        val before = _workflows.value.size
        _workflows.value = _workflows.value.filterNot { it.id == id }
        val changed = before != _workflows.value.size
        if (changed) saveDefinitionsLocked()
        changed
    }

    suspend fun setEnabled(id: String, enabled: Boolean): Boolean {
        return update(id) { it.copy(enabled = enabled) } != null
    }

    suspend fun update(id: String, transform: (WorkflowDefinition) -> WorkflowDefinition): WorkflowDefinition? = mutex.withLock {
        ensureLoadedLocked()
        var updated: WorkflowDefinition? = null
        _workflows.value = _workflows.value.map { wf ->
            if (wf.id == id) {
                WorkflowValidation.normalize(transform(wf).copy(updatedAtMs = now()), now()).also { updated = it }
            } else wf
        }
        if (updated != null) saveDefinitionsLocked()
        updated
    }

    suspend fun dueWorkflows(nowMs: Long = now()): List<WorkflowDefinition> = mutex.withLock {
        ensureLoadedLocked()
        _workflows.value.filter { it.enabled && it.trigger == WorkflowTypes.TRIGGER_INTERVAL && it.nextRunAtMs in 1..nowMs }
            .sortedBy { it.nextRunAtMs }
    }

    /** Marks matching event workflows due. Execution is deliberately serialized by the executor. */
    suspend fun markEvent(event: String): Int = mutex.withLock {
        ensureLoadedLocked()
        val normalized = event.trim().lowercase()
        if (normalized.isBlank()) return@withLock 0
        var count = 0
        val ts = now()
        _workflows.value = _workflows.value.map { wf ->
            val match = wf.enabled && wf.trigger == WorkflowTypes.TRIGGER_EVENT &&
                (wf.eventName == normalized || normalized.startsWith(wf.eventName + ".") || wf.eventName.startsWith(normalized + "."))
            if (match) {
                count++
                wf.copy(nextRunAtMs = ts, updatedAtMs = ts)
            } else wf
        }
        if (count > 0) saveDefinitionsLocked()
        count
    }

    suspend fun eventDueWorkflows(nowMs: Long = now()): List<WorkflowDefinition> = mutex.withLock {
        ensureLoadedLocked()
        _workflows.value.filter { it.enabled && it.trigger == WorkflowTypes.TRIGGER_EVENT && it.nextRunAtMs in 1..nowMs }
            .sortedBy { it.nextRunAtMs }
    }

    suspend fun startRun(workflowId: String, trigger: String): WorkflowRun? = mutex.withLock {
        ensureLoadedLocked()
        val ts = now()
        // A RUNNING row owned by another process invocation is orphaned history, not a live lock. Finalize it
        // before deciding whether this workflow is free; otherwise process death would disable the automation forever.
        val stale = _runs.value.filter { it.status == WorkflowTypes.STATUS_RUNNING && it.ownerToken != PROCESS_TOKEN }
        if (stale.isNotEmpty()) {
            val staleIds = stale.map { it.id }.toSet()
            _runs.value = _runs.value.map { run ->
                if (run.id in staleIds) run.copy(status = WorkflowTypes.STATUS_FAILED, error = INTERRUPTED_ERROR, finishedAtMs = ts) else run
            }
        }
        // Any interrupted run remains resumable even if another workflow is the first to run after process restart.
        // Marking it consumed prevents old checkpoints from being reused by unrelated future runs.
        val resumeSource = _runs.value.firstOrNull {
            it.workflowId == workflowId && it.status == WorkflowTypes.STATUS_FAILED && it.error == INTERRUPTED_ERROR && !it.recoveryConsumed
        }
        if (_runs.value.any { it.workflowId == workflowId && it.status == WorkflowTypes.STATUS_RUNNING && it.ownerToken == PROCESS_TOKEN }) return@withLock null
        val run = WorkflowRun(
            id = "wr_" + UUID.randomUUID().toString().take(10),
            workflowId = workflowId,
            trigger = trigger,
            status = WorkflowTypes.STATUS_RUNNING,
            startedAtMs = ts,
            ownerToken = PROCESS_TOKEN,
            resumedFromRunId = resumeSource?.id.orEmpty(),
            recoveryRootRunId = resumeSource?.let { it.recoveryRootRunId.ifBlank { it.id } }.orEmpty(),
        )
        _runs.value = (listOf(run) + _runs.value.map {
            if (it.id == resumeSource?.id) it.copy(recoveryConsumed = true) else it
        }).take(MAX_RUNS)
        saveHistoryLocked()
        run
    }

    suspend fun finishRun(run: WorkflowRun): WorkflowRun = mutex.withLock {
        ensureLoadedLocked()
        _runs.value = _runs.value.map { if (it.id == run.id) run else it }
        saveHistoryLocked()
        run
    }

    suspend fun history(limit: Int = 30): List<WorkflowRun> = mutex.withLock {
        ensureLoadedLocked()
        _runs.value.take(limit.coerceIn(1, MAX_RUNS))
    }

    suspend fun runById(id: String): WorkflowRun? = mutex.withLock {
        ensureLoadedLocked()
        _runs.value.firstOrNull { it.id == id }
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (definitionsFile.isFile) runCatching { _workflows.value = json.decodeFromString(definitionsFile.readText()) }
            if (historyFile.isFile) runCatching { _runs.value = json.decodeFromString(historyFile.readText()) }
            loaded = true
        }
    }

    private fun saveDefinitionsLocked() = saveAtomic(definitionsFile, json.encodeToString(_workflows.value))
    private fun saveHistoryLocked() = saveAtomic(historyFile, json.encodeToString(_runs.value))

    private fun saveAtomic(file: File, text: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file)
    }

    companion object {
        const val MAX_WORKFLOWS = 60
        const val MAX_RUNS = 120
        const val INTERRUPTED_ERROR = "interrupted by process restart"
        private val PROCESS_TOKEN = UUID.randomUUID().toString()
    }
}

package com.nexusai.background

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Persistent queue and execution history for long-running background tasks.
 * Supports atomic persistence, checkpoints, pause/resume/cancel, and automatic
 * recovery of interrupted tasks after Android process termination.
 */
class BackgroundTaskStore(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val mutex = Mutex()
    private val _tasks = MutableStateFlow<List<BackgroundTaskRecord>>(emptyList())
    val tasks: StateFlow<List<BackgroundTaskRecord>> = _tasks.asStateFlow()
    private var loaded = false

    suspend fun load(): List<BackgroundTaskRecord> = mutex.withLock {
        ensureLoadedLocked()
        _tasks.value
    }

    suspend fun enqueue(
        title: String,
        prompt: String,
        executionMode: TaskExecutionMode = TaskExecutionMode.HEADLESS,
        projectId: String? = null,
        maxDurationMinutes: Int = 30,
        maxTokenBudget: Int = 120_000,
        priority: Int = 0,
        dependsOn: List<String> = emptyList(),
        recurrenceMinutes: Int = 0,
        delayMinutes: Int = 0,
        idempotencyKey: String = "",
    ): BackgroundTaskRecord = mutex.withLock {
        ensureLoadedLocked()
        val cleanKey = idempotencyKey.trim().take(180)
        if (cleanKey.isNotBlank()) {
            _tasks.value.firstOrNull { task ->
                task.idempotencyKey == cleanKey && task.status !in setOf(BackgroundTaskStatus.FAILED, BackgroundTaskStatus.CANCELLED)
            }?.let { return@withLock it }
        }
        val ts = now()
        val rec = BackgroundTaskRecord(
            id = "bg_${UUID.randomUUID().toString().take(8)}",
            title = title.trim().ifEmpty { prompt.take(48) },
            prompt = prompt.trim(),
            projectId = projectId,
            executionMode = executionMode,
            status = BackgroundTaskStatus.QUEUED,
            maxDurationMinutes = maxDurationMinutes.coerceIn(1, 240),
            maxTokenBudget = maxTokenBudget.coerceIn(10_000, 2_000_000),
            priority = priority.coerceIn(-100, 100),
            dependsOn = dependsOn.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(10),
            recurrenceMinutes = recurrenceMinutes.coerceIn(0, 7 * 24 * 60),
            idempotencyKey = cleanKey,
            nextRunAtMs = if (delayMinutes > 0) ts + delayMinutes.coerceAtMost(7 * 24 * 60) * 60_000L else 0L,
            createdAtMs = ts,
            updatedAtMs = ts,
        )
        _tasks.value = (listOf(rec) + _tasks.value).take(200)
        saveLocked()
        rec
    }

    suspend fun get(taskId: String): BackgroundTaskRecord? = mutex.withLock {
        ensureLoadedLocked()
        _tasks.value.firstOrNull { it.id == taskId }
    }

    suspend fun nextRunnable(isScreenUnlocked: Boolean): BackgroundTaskRecord? = mutex.withLock {
        ensureLoadedLocked()
        val nowMs = now()
        _tasks.value.filter { t ->
            val timingReady = t.nextRunAtMs == 0L || t.nextRunAtMs <= nowMs
            val depsReady = t.dependsOn.all { dep -> _tasks.value.firstOrNull { it.id == dep }?.status == BackgroundTaskStatus.COMPLETED }
            timingReady && depsReady && when (t.status) {
                BackgroundTaskStatus.QUEUED ->
                    t.executionMode == TaskExecutionMode.HEADLESS || isScreenUnlocked
                BackgroundTaskStatus.WAITING_SCREEN_UNLOCK ->
                    isScreenUnlocked
                BackgroundTaskStatus.WAITING_NETWORK -> true
                else -> false
            }
        }.sortedWith(compareByDescending<BackgroundTaskRecord> { it.priority }.thenBy { it.createdAtMs }).firstOrNull()
    }

    /** Earliest future run time among queue states that should wake again; null when no timed wake is needed. */
    suspend fun nextScheduledRunAtMs(): Long? = mutex.withLock {
        ensureLoadedLocked()
        val nowMs = now()
        _tasks.value.filter { t ->
            t.nextRunAtMs > nowMs && t.status in setOf(
                BackgroundTaskStatus.QUEUED,
                BackgroundTaskStatus.WAITING_NETWORK,
                BackgroundTaskStatus.WAITING_SCREEN_UNLOCK,
            )
        }.minOfOrNull { it.nextRunAtMs }
    }

    suspend fun update(taskId: String, transform: (BackgroundTaskRecord) -> BackgroundTaskRecord): BackgroundTaskRecord? = mutex.withLock {
        ensureLoadedLocked()
        var updated: BackgroundTaskRecord? = null
        _tasks.value = _tasks.value.map { t ->
            if (t.id == taskId) {
                transform(t).copy(updatedAtMs = now()).also { updated = it }
            } else {
                t
            }
        }
        if (updated != null) saveLocked()
        updated
    }

    suspend fun addCheckpoint(taskId: String, stepIndex: Int, summary: String, contextSnapshot: String = "", progressPercent: Int? = null): BackgroundTaskRecord? {
        val cp = BackgroundTaskCheckpoint(stepIndex, summary, contextSnapshot.take(4000), now())
        return update(taskId) { t ->
            t.copy(
                checkpoints = (t.checkpoints + cp).takeLast(30),
                progressPercent = progressPercent?.coerceIn(0, 100) ?: t.progressPercent,
            )
        }
    }

    suspend fun pause(taskId: String): BackgroundTaskRecord? = update(taskId) { t ->
        if (t.status in setOf(BackgroundTaskStatus.QUEUED, BackgroundTaskStatus.RUNNING, BackgroundTaskStatus.WAITING_NETWORK, BackgroundTaskStatus.WAITING_SCREEN_UNLOCK)) {
            t.copy(status = BackgroundTaskStatus.PAUSED)
        } else {
            t
        }
    }

    suspend fun resume(taskId: String): BackgroundTaskRecord? = update(taskId) { t ->
        if (t.status in setOf(BackgroundTaskStatus.PAUSED, BackgroundTaskStatus.WAITING_NETWORK, BackgroundTaskStatus.WAITING_SCREEN_UNLOCK, BackgroundTaskStatus.FAILED)) {
            t.copy(status = BackgroundTaskStatus.QUEUED, lastError = null)
        } else {
            t
        }
    }

    suspend fun cancel(taskId: String): BackgroundTaskRecord? = update(taskId) { t ->
        if (t.status !in setOf(BackgroundTaskStatus.COMPLETED, BackgroundTaskStatus.CANCELLED)) {
            t.copy(status = BackgroundTaskStatus.CANCELLED)
        } else {
            t
        }
    }

    /**
     * Called on process/service startup: any task left in RUNNING state from a previous
     * process death is safely moved back to QUEUED with a recovery checkpoint.
     */
    suspend fun recoverInterruptedTasks(): Int = mutex.withLock {
        ensureLoadedLocked()
        var recovered = 0
        val ts = now()
        _tasks.value = _tasks.value.map { t ->
            if (t.status == BackgroundTaskStatus.RUNNING) {
                recovered++
                val cp = BackgroundTaskCheckpoint(
                    stepIndex = t.checkpoints.size,
                    summary = "Recovered after process interruption; re-queued safely.",
                    timestampMs = ts,
                )
                t.copy(
                    status = BackgroundTaskStatus.QUEUED,
                    checkpoints = (t.checkpoints + cp).takeLast(30),
                    updatedAtMs = ts,
                )
            } else {
                t
            }
        }
        if (recovered > 0) saveLocked()
        recovered
    }

    /** Queues the next occurrence after a completed recurring task, preserving a completed history row. */
    suspend fun scheduleNextRecurrence(completed: BackgroundTaskRecord): BackgroundTaskRecord? = mutex.withLock {
        ensureLoadedLocked()
        if (completed.recurrenceMinutes <= 0) return@withLock null
        val ts = now()
        val next = completed.copy(
            id = "bg_" + UUID.randomUUID().toString().take(8),
            status = BackgroundTaskStatus.QUEUED,
            progressPercent = 0,
            tokensUsed = 0,
            retryCount = 0,
            checkpoints = emptyList(),
            lastError = null,
            resultSummary = null,
            nextRunAtMs = ts + completed.recurrenceMinutes * 60_000L,
            createdAtMs = ts,
            updatedAtMs = ts,
        )
        _tasks.value = (listOf(next) + _tasks.value).take(200)
        saveLocked()
        next
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    _tasks.value = json.decodeFromString<List<BackgroundTaskRecord>>(storeFile.readText())
                }
            }
            loaded = true
        }
    }

    private fun saveLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(json.encodeToString(_tasks.value))
        tmp.renameTo(storeFile)
    }
}

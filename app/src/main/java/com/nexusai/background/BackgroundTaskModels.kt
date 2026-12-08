package com.nexusai.background

import kotlinx.serialization.Serializable

/**
 * Explicitly distinguishes tasks that can run headlessly (screen off / app minimized)
 * from tasks that require visual UI automation via AccessibilityService on an unlocked screen.
 */
@Serializable
enum class TaskExecutionMode {
    /** Shell (Termux), MCP, GitHub, coding, file analysis, research — runs with screen off. */
    HEADLESS,

    /** Visual AccessibilityService control — requires unlocked screen; pauses safely if locked. */
    UI_DEPENDENT,
}

@Serializable
enum class BackgroundTaskStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    WAITING_NETWORK,
    WAITING_SCREEN_UNLOCK,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
data class BackgroundTaskCheckpoint(
    val stepIndex: Int,
    val summary: String,
    val contextSnapshot: String = "",
    val timestampMs: Long = 0L,
)

@Serializable
data class BackgroundTaskRecord(
    val id: String,
    val title: String,
    val prompt: String,
    val projectId: String? = null,
    val executionMode: TaskExecutionMode = TaskExecutionMode.HEADLESS,
    val status: BackgroundTaskStatus = BackgroundTaskStatus.QUEUED,
    val progressPercent: Int = 0,
    val maxDurationMinutes: Int = 30,
    val maxTokenBudget: Int = 120_000,
    val tokensUsed: Int = 0,
    val retryCount: Int = 0,
    val maxRetries: Int = 3,
    /** Higher priority runs first among runnable queued tasks. */
    val priority: Int = 0,
    /** Task ids that must be COMPLETED before this task may run. */
    val dependsOn: List<String> = emptyList(),
    /** Minutes after completion when a copy of the task is re-queued; 0 disables recurrence. */
    val recurrenceMinutes: Int = 0,
    /** Optional caller-owned idempotency key used to avoid duplicating a side-effectful enqueue across process recovery. */
    val idempotencyKey: String = "",
    /** Earliest time the task may run; 0 means immediately. */
    val nextRunAtMs: Long = 0L,
    val checkpoints: List<BackgroundTaskCheckpoint> = emptyList(),
    val lastError: String? = null,
    val resultSummary: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

package com.nexusai.workflow

import kotlinx.serialization.Serializable

/** Durable, user-approved automation graph. Textual type names keep old JSON forward/backward compatible. */
@Serializable
data class WorkflowStep(
    val id: String,
    val type: String,
    val title: String = "",
    val params: Map<String, String> = emptyMap(),
    val continueOnError: Boolean = false,
)

@Serializable
data class WorkflowDefinition(
    val id: String,
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
    /** MANUAL, INTERVAL or EVENT. */
    val trigger: String = "MANUAL",
    /** Minimum spacing for INTERVAL workflows. Android/WorkManager may delay execution. */
    val intervalMinutes: Int = 0,
    /** Exact lowercase event name such as github.workflow.failed or custom.project.event for EVENT workflows. */
    val eventName: String = "",
    val steps: List<WorkflowStep> = emptyList(),
    val nextRunAtMs: Long = 0L,
    val lastRunAtMs: Long = 0L,
    val lastRunStatus: String = "",
    val runCount: Int = 0,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class WorkflowStepResult(
    val stepId: String,
    val type: String,
    val title: String,
    val ok: Boolean,
    val output: String,
    val startedAtMs: Long,
    val finishedAtMs: Long,
    /** Stable hash of the exact step definition whose side effect succeeded; empty means legacy/untrusted. */
    val stepSignature: String = "",
)

@Serializable
data class WorkflowRun(
    val id: String,
    val workflowId: String,
    val trigger: String,
    val status: String,
    val stepResults: List<WorkflowStepResult> = emptyList(),
    val error: String = "",
    val startedAtMs: Long,
    val finishedAtMs: Long = 0L,
    /** Process-local owner used to distinguish a live run from one orphaned by process death. */
    val ownerToken: String = "",
    /** Orphaned run whose successful step checkpoints are being resumed without repeating side effects. */
    val resumedFromRunId: String = "",
    /** Original interrupted attempt at the root of a recovery chain; blank for a fresh/non-recovered run. */
    val recoveryRootRunId: String = "",
    /** True once another run has consumed this interrupted run as its recovery source. */
    val recoveryConsumed: Boolean = false,
)

object WorkflowTypes {
    const val TRIGGER_MANUAL = "MANUAL"
    const val TRIGGER_INTERVAL = "INTERVAL"
    const val TRIGGER_EVENT = "EVENT"

    const val AGENT_TASK = "AGENT_TASK"
    const val NOTIFY = "NOTIFY"
    const val TERMUX_COMMAND = "TERMUX_COMMAND"
    const val SSH_WORKER_SUBMIT = "SSH_WORKER_SUBMIT"
    const val SOCIAL_YOUTUBE_TRENDS = "SOCIAL_YOUTUBE_TRENDS"
    const val SOCIAL_INSTAGRAM_INSIGHTS = "SOCIAL_INSTAGRAM_INSIGHTS"
    const val SOCIAL_TIKTOK_METRICS = "SOCIAL_TIKTOK_METRICS"
    const val STUDIO_RENDER_VIDEO = "STUDIO_RENDER_VIDEO"
    const val MEMORY_NOTE = "MEMORY_NOTE"

    val triggers = setOf(TRIGGER_MANUAL, TRIGGER_INTERVAL, TRIGGER_EVENT)
    val steps = setOf(
        AGENT_TASK,
        NOTIFY,
        TERMUX_COMMAND,
        SSH_WORKER_SUBMIT,
        SOCIAL_YOUTUBE_TRENDS,
        SOCIAL_INSTAGRAM_INSIGHTS,
        SOCIAL_TIKTOK_METRICS,
        STUDIO_RENDER_VIDEO,
        MEMORY_NOTE,
    )

    const val STATUS_RUNNING = "RUNNING"
    const val STATUS_COMPLETED = "COMPLETED"
    const val STATUS_FAILED = "FAILED"
}

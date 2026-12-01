package com.nexusai.persistent

import kotlinx.serialization.Serializable

@Serializable
enum class PersistentObjectiveStatus {
    ACTIVE,
    QUEUED,
    RUNNING,
    WAITING,
    PAUSED,
    BLOCKED,
    COMPLETED,
    CANCELLED,
}

@Serializable
enum class PersistentExecutionEnvironment {
    LOCAL,
    REMOTE,
    HYBRID,
}

@Serializable
data class PersistentAgentEvent(
    val timestampMs: Long,
    val kind: String,
    val summary: String,
    val detail: String = "",
)

@Serializable
data class PersistentObjective(
    val id: String,
    val title: String,
    val objective: String,
    val responsibilities: String = "",
    val projectId: String = "",
    val status: PersistentObjectiveStatus = PersistentObjectiveStatus.ACTIVE,
    val priority: Int = 0,
    val autonomyLevel: Int = 2,
    val environment: PersistentExecutionEnvironment = PersistentExecutionEnvironment.LOCAL,
    val workerServerId: String = "",
    /** Minutes between autonomous activations; 0 means one activation unless re-enabled/event-triggered. */
    val intervalMinutes: Int = 60,
    /** Lowercase event names that activate this objective, e.g. github.workflow.failed or task.completed. */
    val eventTriggers: List<String> = emptyList(),
    val nextRunAtMs: Long = 0L,
    val activeTaskId: String = "",
    val maxDurationMinutes: Int = 45,
    val maxTokenBudget: Int = 160_000,
    val maxCorrections: Int = 2,
    val correctionCount: Int = 0,
    val lastRunAtMs: Long = 0L,
    val lastResult: String = "",
    val lastError: String = "",
    val toolsUsed: List<String> = emptyList(),
    val filesModified: List<String> = emptyList(),
    val tokensUsed: Int = 0,
    val estimatedCostUsd: Double = 0.0,
    val history: List<PersistentAgentEvent> = emptyList(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

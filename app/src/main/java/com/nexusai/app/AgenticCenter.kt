package com.nexusai.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class AgenticPhase { PLANNING, EXECUTING, REVIEWING, COMPLETED, BLOCKED }

@Serializable
enum class AgenticStepStatus { PENDING, IN_PROGRESS, DONE, BLOCKED, FAILED, SKIPPED }

@Serializable
data class AgenticStepState(
    val id: String,
    val text: String,
    val status: AgenticStepStatus = AgenticStepStatus.PENDING,
    val evidence: String = "",
)

@Serializable
data class AgenticRunPlan(
    val objective: String,
    val successCriteria: List<String>,
    val steps: List<AgenticStepState>,
    val phase: AgenticPhase,
    val reviewNotes: List<String> = emptyList(),
    val createdAtMs: Long,
    val updatedAtMs: Long,
) {
    val doneCount: Int get() = steps.count { it.status == AgenticStepStatus.DONE || it.status == AgenticStepStatus.SKIPPED }
    val currentStep: AgenticStepState? get() = steps.firstOrNull { it.status == AgenticStepStatus.IN_PROGRESS }
}

/** Durable, provider-independent cognitive state for the single agent: objective, success criteria, execution evidence and review. */
class AgenticCenter(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val _plan = MutableStateFlow<AgenticRunPlan?>(null)
    val plan: StateFlow<AgenticRunPlan?> = _plan

    suspend fun load() = mutex.withLock {
        _plan.value = withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString<AgenticRunPlan>(file.readText()) }.getOrNull()
        }
    }

    suspend fun begin(objective: String, successCriteria: List<String>, steps: List<String>): AgenticRunPlan = mutex.withLock {
        val t = now()
        val cleanSteps = steps.mapIndexed { i, text ->
            AgenticStepState("s" + (i + 1), text.trim().take(180), if (i == 0) AgenticStepStatus.IN_PROGRESS else AgenticStepStatus.PENDING)
        }.filter { it.text.isNotBlank() }.take(12)
        require(cleanSteps.isNotEmpty()) { "at least one step is required" }
        val p = AgenticRunPlan(
            objective = objective.trim().take(300),
            successCriteria = successCriteria.map { it.trim().take(220) }.filter { it.isNotBlank() }.take(8),
            steps = cleanSteps,
            phase = AgenticPhase.EXECUTING,
            createdAtMs = t,
            updatedAtMs = t,
        )
        saveLocked(p)
        p
    }

    suspend fun updateStep(id: String, status: AgenticStepStatus, evidence: String): AgenticRunPlan = mutex.withLock {
        val p = _plan.value ?: throw IllegalStateException("no active agentic plan")
        var found = false
        val updatedSteps = p.steps.map { step ->
            if (step.id == id) {
                found = true
                step.copy(status = status, evidence = evidence.trim().take(500))
            } else step
        }
        require(found) { "unknown step $id" }
        val nextPending = updatedSteps.firstOrNull { it.status == AgenticStepStatus.PENDING }
        val progressed = if (status == AgenticStepStatus.DONE || status == AgenticStepStatus.SKIPPED) {
            updatedSteps.map { step ->
                if (nextPending != null && step.id == nextPending.id && step.status == AgenticStepStatus.PENDING) step.copy(status = AgenticStepStatus.IN_PROGRESS) else step
            }
        } else updatedSteps
        val phase = when {
            updatedSteps.any { it.status == AgenticStepStatus.BLOCKED || it.status == AgenticStepStatus.FAILED } -> AgenticPhase.REVIEWING
            progressed.all { it.status == AgenticStepStatus.DONE || it.status == AgenticStepStatus.SKIPPED } -> AgenticPhase.REVIEWING
            else -> AgenticPhase.EXECUTING
        }
        val next = p.copy(steps = progressed, phase = phase, updatedAtMs = now())
        saveLocked(next)
        next
    }

    suspend fun review(evidence: String, gaps: String, nextAction: String): AgenticRunPlan = mutex.withLock {
        val p = _plan.value ?: throw IllegalStateException("no active agentic plan")
        val note = buildString {
            append("evidence=").append(evidence.trim().take(700))
            append("\ngaps=").append(gaps.trim().ifBlank { "none" }.take(500))
            append("\nnext=").append(nextAction.trim().ifBlank { "finish or explain blockage" }.take(300))
        }
        val unfinished = gaps.isNotBlank() && !gaps.trim().equals("none", true) && !gaps.trim().equals("nenhum", true)
        val next = p.copy(
            phase = if (unfinished) AgenticPhase.EXECUTING else AgenticPhase.REVIEWING,
            reviewNotes = (p.reviewNotes + note).takeLast(8),
            updatedAtMs = now(),
        )
        saveLocked(next)
        next
    }

    suspend fun finish(blocked: Boolean = false) = mutex.withLock {
        val p = _plan.value ?: return@withLock null
        val next = p.copy(phase = if (blocked) AgenticPhase.BLOCKED else AgenticPhase.COMPLETED, updatedAtMs = now())
        saveLocked(next)
        next
    }

    suspend fun clear() = mutex.withLock {
        _plan.value = null
        withContext(Dispatchers.IO) { file.delete() }
    }

    private suspend fun saveLocked(p: AgenticRunPlan) {
        _plan.value = p
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(p))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(p))
                tmp.delete()
            }
        }
    }
}

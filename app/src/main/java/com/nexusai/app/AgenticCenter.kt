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
    /** Optional parent for hierarchical decomposition; blank for root steps. */
    val parentId: String = "",
    /** Step ids that must be DONE or SKIPPED before this step may start/complete. */
    val dependsOn: List<String> = emptyList(),
    val attempts: Int = 0,
    val maxAttempts: Int = 2,
)

@Serializable
data class AgenticRunPlan(
    val objective: String,
    val successCriteria: List<String>,
    val steps: List<AgenticStepState>,
    val phase: AgenticPhase,
    val reviewNotes: List<String> = emptyList(),
    /** Provider-neutral operational memory used when the active model changes or the process resumes. */
    val decisions: List<String> = emptyList(),
    val artifacts: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
    val modelTransitions: List<String> = emptyList(),
    val revision: Int = 1,
    /** Owning conversation/run token; empty for legacy state. Cross-owner handoff is never injected into another provider. */
    val ownerToken: String = "",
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

    suspend fun begin(
        objective: String,
        successCriteria: List<String>,
        steps: List<String>,
        stepDependencies: List<String> = emptyList(),
        stepParents: List<String> = emptyList(),
        ownerToken: String = "",
    ): AgenticRunPlan = mutex.withLock {
        val t = now()
        fun mapping(entries: List<String>): Map<String, List<String>> = entries.mapNotNull { entry ->
            val left = entry.substringBefore(':', "").trim()
            val right = entry.substringAfter(':', "").trim()
            if (left.isBlank() || right.isBlank()) null else left to right.split(',').map { it.trim() }.filter { it.isNotBlank() }.distinct().take(6)
        }.toMap()
        val dependencyMap = mapping(stepDependencies)
        val parentMap = mapping(stepParents).mapValues { it.value.firstOrNull().orEmpty() }
        val cleanSteps = steps.mapIndexed { i, text ->
            val id = "s" + (i + 1)
            AgenticStepState(
                id = id,
                text = text.trim().take(180),
                status = if (i == 0) AgenticStepStatus.IN_PROGRESS else AgenticStepStatus.PENDING,
                parentId = parentMap[id].orEmpty(),
                dependsOn = dependencyMap[id].orEmpty(),
                attempts = if (i == 0) 1 else 0,
            )
        }.filter { it.text.isNotBlank() }.take(12)
        require(cleanSteps.isNotEmpty()) { "at least one step is required" }
        val ids = cleanSteps.map { it.id }.toSet()
        cleanSteps.forEach { step ->
            require(step.dependsOn.all { it in ids }) { "step ${step.id} depends on an unknown step" }
            require(step.dependsOn.none { it == step.id }) { "step ${step.id} cannot depend on itself" }
            require(step.parentId.isBlank() || step.parentId in ids) { "step ${step.id} has an unknown parent" }
        }
        val p = AgenticRunPlan(
            objective = objective.trim().take(300),
            successCriteria = successCriteria.map { it.trim().take(220) }.filter { it.isNotBlank() }.take(8),
            steps = cleanSteps,
            phase = AgenticPhase.EXECUTING,
            ownerToken = ownerToken.take(160),
            createdAtMs = t,
            updatedAtMs = t,
        )
        saveLocked(p)
        p
    }

    suspend fun updateStep(id: String, status: AgenticStepStatus, evidence: String): AgenticRunPlan = mutex.withLock {
        val p = _plan.value ?: throw IllegalStateException("no active agentic plan")
        val existing = p.steps.firstOrNull { it.id == id } ?: throw IllegalArgumentException("unknown step $id")
        if (status == AgenticStepStatus.IN_PROGRESS || status == AgenticStepStatus.DONE) {
            val unfinishedDeps = existing.dependsOn.filter { dep ->
                p.steps.firstOrNull { it.id == dep }?.status !in setOf(AgenticStepStatus.DONE, AgenticStepStatus.SKIPPED)
            }
            require(unfinishedDeps.isEmpty()) { "step $id is waiting on dependencies: ${unfinishedDeps.joinToString(", ")}" }
        }
        if (status == AgenticStepStatus.IN_PROGRESS && existing.attempts >= existing.maxAttempts && existing.status == AgenticStepStatus.FAILED) {
            throw IllegalStateException("step $id reached its retry limit (${existing.maxAttempts}); replan or skip it instead of looping")
        }
        val nextAttempts = if (status == AgenticStepStatus.IN_PROGRESS && existing.status != AgenticStepStatus.IN_PROGRESS) existing.attempts + 1 else existing.attempts
        val updatedSteps = p.steps.map { step ->
            if (step.id == id) {
                step.copy(status = status, evidence = evidence.trim().take(500), attempts = nextAttempts)
            } else step
        }
        val nextPending = updatedSteps.firstOrNull { candidate ->
            candidate.status == AgenticStepStatus.PENDING && candidate.dependsOn.all { dep ->
                updatedSteps.firstOrNull { it.id == dep }?.status in setOf(AgenticStepStatus.DONE, AgenticStepStatus.SKIPPED)
            }
        }
        val progressed = if (status == AgenticStepStatus.DONE || status == AgenticStepStatus.SKIPPED) {
            updatedSteps.map { step ->
                if (nextPending != null && step.id == nextPending.id && step.status == AgenticStepStatus.PENDING) step.copy(status = AgenticStepStatus.IN_PROGRESS, attempts = step.attempts + 1) else step
            }
        } else updatedSteps
        val phase = when {
            updatedSteps.any { it.status == AgenticStepStatus.BLOCKED || it.status == AgenticStepStatus.FAILED } -> AgenticPhase.REVIEWING
            progressed.all { it.status == AgenticStepStatus.DONE || it.status == AgenticStepStatus.SKIPPED } -> AgenticPhase.REVIEWING
            else -> AgenticPhase.EXECUTING
        }
        val next = p.copy(steps = progressed, phase = phase, revision = p.revision + 1, updatedAtMs = now())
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
            revision = p.revision + 1,
            updatedAtMs = now(),
        )
        saveLocked(next)
        next
    }


    suspend fun recordDecision(text: String): AgenticRunPlan = appendOperational(decisions = listOf(text))
    suspend fun recordArtifact(text: String): AgenticRunPlan = appendOperational(artifacts = listOf(text))
    suspend fun recordError(text: String): AgenticRunPlan = appendOperational(errors = listOf(text))
    suspend fun recordModelTransition(fromModel: String, toModel: String, reason: String): AgenticRunPlan =
        appendOperational(modelTransitions = listOf("$fromModel -> $toModel: $reason"))

    private suspend fun appendOperational(
        decisions: List<String> = emptyList(),
        artifacts: List<String> = emptyList(),
        errors: List<String> = emptyList(),
        modelTransitions: List<String> = emptyList(),
    ): AgenticRunPlan = mutex.withLock {
        val p = _plan.value ?: throw IllegalStateException("no active agentic plan")
        val next = p.copy(
            decisions = (p.decisions + decisions.map { it.trim().take(500) }.filter { it.isNotBlank() }).takeLast(16),
            artifacts = (p.artifacts + artifacts.map { it.trim().take(500) }.filter { it.isNotBlank() }).takeLast(24),
            errors = (p.errors + errors.map { it.trim().take(500) }.filter { it.isNotBlank() }).takeLast(16),
            modelTransitions = (p.modelTransitions + modelTransitions.map { it.trim().take(300) }.filter { it.isNotBlank() }).takeLast(12),
            revision = p.revision + 1,
            updatedAtMs = now(),
        )
        saveLocked(next)
        next
    }

    /** Compact provider-neutral continuation state; this is the shared agent memory a replacement model can safely use. */
    suspend fun handoff(ownerToken: String? = null): String = mutex.withLock {
        val p = _plan.value ?: return@withLock "no active structured agentic plan"
        if (ownerToken != null && p.ownerToken != ownerToken) return@withLock ""
        buildString {
            append("NEXUS provider-neutral task handoff revision=").append(p.revision).append('\n')
            append("objective: ").append(p.objective).append('\n')
            append("phase: ").append(p.phase.name).append('\n')
            append("success criteria:\n")
            p.successCriteria.forEach { append("- ").append(it).append('\n') }
            append("steps:\n")
            p.steps.forEach { step ->
                append("- ").append(step.id).append(' ').append(step.status.name)
                if (step.parentId.isNotBlank()) append(" parent=").append(step.parentId)
                if (step.dependsOn.isNotEmpty()) append(" dependsOn=").append(step.dependsOn.joinToString(","))
                append(" attempts=").append(step.attempts).append('/').append(step.maxAttempts)
                append(": ").append(step.text)
                if (step.evidence.isNotBlank()) append(" | evidence: ").append(step.evidence.take(260))
                append('\n')
            }
            if (p.decisions.isNotEmpty()) append("decisions:\n").append(p.decisions.takeLast(8).joinToString("\n") { "- $it" }).append('\n')
            if (p.artifacts.isNotEmpty()) append("artifacts/files:\n").append(p.artifacts.takeLast(10).joinToString("\n") { "- $it" }).append('\n')
            if (p.errors.isNotEmpty()) append("errors:\n").append(p.errors.takeLast(6).joinToString("\n") { "- $it" }).append('\n')
            if (p.modelTransitions.isNotEmpty()) append("model transitions:\n").append(p.modelTransitions.takeLast(5).joinToString("\n") { "- $it" }).append('\n')
            append("next responsibility: continue from the first pending/in_progress step whose dependencies are satisfied; verify evidence before declaring completion.")
        }.trimEnd()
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

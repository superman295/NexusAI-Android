package com.nexusai.adaptive

import kotlinx.serialization.Serializable

@Serializable
enum class ExperienceCategory {
    CONVERSATION,
    PREFERENCE,
    PROJECT,
    FACTUAL,
    PROCEDURAL,
    ERROR,
    TOOL,
    STRATEGY,
    EVALUATION,
    CRAFT,
}

@Serializable
enum class ExperienceStatus {
    CONFIRMED,
    PARTIALLY_CONFIRMED,
    UNVERIFIED,
    FAILURE,
    HYPOTHESIS,
    REJECTED,
}

@Serializable
enum class ExperienceTrust {
    TRUSTED,
    UNTRUSTED,
    QUARANTINED,
}

@Serializable
enum class LearningMode {
    DISABLED,
    ECONOMY,
    ADAPTIVE,
    DEEP,
}

@Serializable
enum class EvolutionComponentType {
    SYSTEM_PROMPT,
    GUARDRAIL,
    MEMORY,
    TOOL_GUIDANCE,
    SUBAGENT,
    SKILL,
    SCRIPT,
    PLUGIN,
}

@Serializable
enum class EvolutionStatus {
    PROPOSED,
    IN_EVALUATION,
    IN_TEST,
    APPROVED,
    ACTIVE,
    REJECTED,
    SUSPENDED,
    REVERTED,
}

@Serializable
enum class ApprovalState {
    PENDING,
    APPROVED,
    REJECTED,
    NOT_REQUIRED,
}

@Serializable
enum class ExperimentMode {
    PARALLEL,
    SEQUENTIAL,
}

@Serializable
enum class ExperimentStatus {
    PROPOSED,
    RUNNING,
    COMPOSED,
    COMPLETED,
    FAILED,
    CANCELLED,
}

@Serializable
enum class EvaluationResult {
    CONFIRMED,
    PARTIALLY_CONFIRMED,
    UNVERIFIED,
    FAILURE,
    HYPOTHESIS,
}

@Serializable
data class AdaptiveExperience(
    val id: String,
    val category: ExperienceCategory,
    val title: String,
    val description: String,
    val cue: String,
    val lesson: String,
    val evidence: String,
    val confidence: String,
    val status: ExperienceStatus,
    val taskOrigin: String,
    val conversationId: Long? = null,
    val projectId: String = "",
    val provider: String = "",
    val model: String = "",
    val tools: List<String> = emptyList(),
    val environment: String = "android",
    val problem: String = "",
    val solution: String = "",
    val result: String = "",
    val scope: String = "global",
    val version: Int = 1,
    val trust: ExperienceTrust = ExperienceTrust.UNTRUSTED,
    val tags: List<String> = emptyList(),
    val validation: Map<String, String> = emptyMap(),
    val embedding: List<Float> = emptyList(),
    val useCount: Int = 0,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val active: Boolean = true,
    val createdAtMs: Long = 0,
    val updatedAtMs: Long = 0,
    val contentHash: String = "",
) {
    val retrievalText: String
        get() = listOf(title, description, cue, lesson, evidence, problem, solution, tags.joinToString(" "))
            .filter { it.isNotBlank() }
            .joinToString("\n")
}

@Serializable
data class AdaptiveExperienceDraft(
    val category: ExperienceCategory,
    val title: String,
    val description: String = "",
    val cue: String,
    val lesson: String,
    val evidence: String,
    val confidence: String = "low",
    val status: ExperienceStatus = ExperienceStatus.UNVERIFIED,
    val taskOrigin: String = "",
    val conversationId: Long? = null,
    val projectId: String = "",
    val provider: String = "",
    val model: String = "",
    val tools: List<String> = emptyList(),
    val environment: String = "android",
    val problem: String = "",
    val solution: String = "",
    val result: String = "",
    val scope: String = "global",
    val tags: List<String> = emptyList(),
)

@Serializable
data class EvolutionComponent(
    val id: String,
    val componentType: EvolutionComponentType,
    val componentId: String,
    val name: String,
    val status: EvolutionStatus,
    val approval: ApprovalState,
    val version: Int,
    val parentVersion: Int? = null,
    val content: String,
    val metadata: Map<String, String> = emptyMap(),
    val evidenceIds: List<String> = emptyList(),
    val metrics: Map<String, Double> = emptyMap(),
    val requiresApproval: Boolean = true,
    val risk: String = "low",
    val active: Boolean = false,
    val createdAtMs: Long = 0,
    val updatedAtMs: Long = 0,
)

@Serializable
data class AdaptiveBudget(
    val maxExperimentsPerTask: Int = 1,
    val maxParallelAgents: Int = 3,
    val maxTokensPerExperiment: Int = 8_000,
    val maxMillisPerExperiment: Long = 120_000,
    val maxMemoryMb: Int = 256,
    val maxCostUsd: Double = 0.0,
    val maxToolCalls: Int = 24,
)

@Serializable
data class AdaptiveSettings(
    val mode: LearningMode = LearningMode.ECONOMY,
    val budget: AdaptiveBudget = AdaptiveBudget(),
    val wifiOnlyBackground: Boolean = true,
    val chargingOnlyBackground: Boolean = false,
    val crossModelTransfer: Boolean = false,
)

@Serializable
data class AdaptiveRunRecord(
    val id: String,
    val conversationId: Long? = null,
    val taskHash: String,
    val taskText: String,
    val domain: String,
    val provider: String,
    val model: String,
    val mode: String,
    val status: String,
    val startedAtMs: Long,
    val finishedAtMs: Long? = null,
    val steps: Int = 0,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val costUsd: Double = 0.0,
    val toolCalls: Int = 0,
    val tools: List<String> = emptyList(),
    val files: List<String> = emptyList(),
    val errorCategory: String = "",
    val summary: String = "",
    val strategyId: String = "",
    val metadata: Map<String, String> = emptyMap(),
)

@Serializable
data class AdaptiveEvaluation(
    val id: String,
    val targetType: String,
    val targetId: String,
    val evaluator: String,
    val dimension: String,
    val result: EvaluationResult,
    val quality: Double = 0.0,
    val reliability: Double = 0.0,
    val timeMs: Long = 0,
    val tokens: Int = 0,
    val costUsd: Double = 0.0,
    val safety: Double = 1.0,
    val userFeedback: String = "",
    val details: String = "",
    val createdAtMs: Long = 0,
)


@Serializable
data class RegressionReversionAction(
    val componentId: String,
    val componentType: String,
    val action: String,
    val details: String,
    val createdAtMs: Long,
)

@Serializable
data class ModeEfficiencyComparison(
    val mode: String,
    val runs: Int,
    val successRate: Double,
    val avgTokens: Double,
    val avgTimeMs: Double,
    val avgCostUsd: Double,
)

@Serializable
data class ProbeProposal(
    val id: String,
    val name: String,
    val content: String,
    val editableSurface: String,
    val invariants: List<String> = emptyList(),
    val status: String = "PENDING",
    val probeId: String = "",
)

@Serializable
data class ProbeResult(
    val probeId: String,
    val status: String,
    val summary: String,
    val score: Double,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val evidence: String = "",
)

@Serializable
data class AdaptiveExperiment(
    val id: String,
    val task: String,
    val mode: String,
    val status: String,
    val proposals: List<ProbeProposal> = emptyList(),
    val results: List<ProbeResult> = emptyList(),
    val winnerProbeId: String = "",
    val composed: String = "",
    val score: Double = 0.0,
    val metadata: Map<String, String> = emptyMap(),
    val createdAtMs: Long = 0,
    val updatedAtMs: Long = 0,
)

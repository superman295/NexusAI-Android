package com.nexusai.adaptive

import java.util.UUID

data class RegressionSignal(
    val scope: String,
    val baselineRuns: Int,
    val recentRuns: Int,
    val baselineSuccessRate: Double,
    val recentSuccessRate: Double,
    val baselineTokens: Double,
    val recentTokens: Double,
    val regressed: Boolean,
    val details: String,
)

/** Objective evaluation records. Agent self-report alone is never treated as confirmed success. */
class SelfEvaluationEngine(
    private val db: AdaptiveDb,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun evaluateRun(
        run: AdaptiveRunRecord,
        objectiveEvidence: Map<String, Boolean>,
        evaluator: String = "deterministic_objective_evidence",
    ): AdaptiveEvaluation {
        val independent = objectiveEvidence.values
        val result = when {
            run.status != "FINISHED" -> EvaluationResult.FAILURE
            independent.isEmpty() -> EvaluationResult.UNVERIFIED
            independent.all { it } -> EvaluationResult.CONFIRMED
            independent.any { it } -> EvaluationResult.PARTIALLY_CONFIRMED
            else -> EvaluationResult.FAILURE
        }
        val reliability = if (independent.isEmpty()) 0.0 else independent.count { it }.toDouble() / independent.size
        val quality = when (result) {
            EvaluationResult.CONFIRMED -> 0.9
            EvaluationResult.PARTIALLY_CONFIRMED -> 0.55
            EvaluationResult.UNVERIFIED -> 0.25
            EvaluationResult.HYPOTHESIS -> 0.1
            EvaluationResult.FAILURE -> 0.0
        }
        val evaluation = AdaptiveEvaluation(
            id = "eval_" + UUID.randomUUID().toString().take(12),
            targetType = "run",
            targetId = run.id,
            evaluator = evaluator,
            dimension = "completion",
            result = result,
            quality = quality,
            reliability = reliability,
            timeMs = ((run.finishedAtMs ?: now()) - run.startedAtMs).coerceAtLeast(0L),
            tokens = run.inputTokens + run.outputTokens,
            costUsd = run.costUsd,
            safety = 1.0,
            details = "evidência objetiva=" + objectiveEvidence.entries.joinToString(",") { "${it.key}:${it.value}" } + "; autorrelato do agente não é suficiente para confirmação",
            createdAtMs = now(),
        )
        insert(evaluation)
        return evaluation
    }

    fun record(evaluation: AdaptiveEvaluation) = insert(evaluation)

    fun list(targetType: String = "", targetId: String = "", limit: Int = 100): List<AdaptiveEvaluation> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any?>()
        if (targetType.isNotBlank()) { clauses += "target_type = ?"; args += targetType }
        if (targetId.isNotBlank()) { clauses += "target_id = ?"; args += targetId }
        val sql = "SELECT id, target_type, target_id, evaluator, dimension, result, quality, reliability, time_ms, tokens, cost_usd, safety, user_feedback, details, created_at FROM adaptive_evaluations" +
            (if (clauses.isEmpty()) "" else " WHERE " + clauses.joinToString(" AND ")) + " ORDER BY created_at DESC LIMIT ?"
        args += limit.coerceIn(1, 300)
        return db.query(sql, args) { row(it) }
    }

    /** Regression detection compares persisted runs in the same scope. It reports evidence; rollback still requires governance. */
    /** Deterministic measured comparison; it never invents quality or savings when equivalent samples are absent. */
    fun compareModes(runs: List<AdaptiveRunRecord>, taskHash: String? = null): List<ModeEfficiencyComparison> {
        return runs.filter { taskHash == null || it.taskHash == taskHash }
            .filter { it.finishedAtMs != null }
            .groupBy { it.mode.ifBlank { "UNKNOWN" } }
            .map { (mode, group) ->
                ModeEfficiencyComparison(
                    mode = mode,
                    runs = group.size,
                    successRate = group.count { it.status == "FINISHED" }.toDouble() / group.size,
                    avgTokens = group.map { it.inputTokens + it.outputTokens }.average(),
                    avgTimeMs = group.map { ((it.finishedAtMs ?: it.startedAtMs) - it.startedAtMs).coerceAtLeast(0) }.average(),
                    avgCostUsd = group.map { it.costUsd }.average(),
                )
            }
            .sortedBy { it.mode }
    }

    fun regressionSignals(runs: List<AdaptiveRunRecord>, minRuns: Int = 4): List<RegressionSignal> {
        return runs.groupBy { it.taskHash + "|" + it.domain + "|" + it.provider + "|" + it.model }.mapNotNull { (scope, group) ->
            if (group.size < minRuns) return@mapNotNull null
            val ordered = group.sortedBy { it.startedAtMs }
            val half = (ordered.size / 2).coerceAtLeast(1)
            val baseline = ordered.take(half)
            val recent = ordered.takeLast(half)
            fun success(rows: List<AdaptiveRunRecord>) = rows.count { it.status == "FINISHED" }.toDouble() / rows.size
            fun tokens(rows: List<AdaptiveRunRecord>) = rows.map { it.inputTokens + it.outputTokens }.average()
            val bs = success(baseline)
            val rs = success(recent)
            val bt = tokens(baseline)
            val rt = tokens(recent)
            val successDrop = bs - rs
            val tokenGrowth = if (bt > 0) (rt - bt) / bt else 0.0
            val regressed = successDrop >= 0.25 || (rs <= bs && tokenGrowth >= 0.5)
            if (!regressed) null else RegressionSignal(
                scope = scope,
                baselineRuns = baseline.size,
                recentRuns = recent.size,
                baselineSuccessRate = bs,
                recentSuccessRate = rs,
                baselineTokens = bt,
                recentTokens = rt,
                regressed = true,
                details = "sucesso ${(bs * 100).toInt()}%→${(rs * 100).toInt()}%, tokens médios ${bt.toInt()}→${rt.toInt()}",
            )
        }
    }

    private fun insert(e: AdaptiveEvaluation) {
        db.execute(
            "INSERT INTO adaptive_evaluations (id, target_type, target_id, evaluator, dimension, result, quality, reliability, time_ms, tokens, cost_usd, safety, user_feedback, details, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            listOf(e.id, e.targetType, e.targetId, e.evaluator, e.dimension, e.result.name, e.quality, e.reliability, e.timeMs, e.tokens, e.costUsd, e.safety, e.userFeedback, e.details, e.createdAtMs),
        )
    }

    private fun row(r: AdaptiveRow): AdaptiveEvaluation {
        val resultText = r.string(5)
        return AdaptiveEvaluation(
            id = r.string(0), targetType = r.string(1), targetId = r.string(2), evaluator = r.string(3), dimension = r.string(4),
            result = enumValues<EvaluationResult>().firstOrNull { it.name == resultText } ?: EvaluationResult.UNVERIFIED,
            quality = r.double(6), reliability = r.double(7), timeMs = r.long(8), tokens = r.int(9), costUsd = r.double(10), safety = r.double(11),
            userFeedback = r.string(12), details = r.string(13), createdAtMs = r.long(14),
        )
    }
}

data class RecoveryPlan(
    val category: String,
    val action: String,
    val backoffMs: Long,
    val attempt: Int,
    val maxAttempts: Int,
    val stop: Boolean,
    val reason: String,
)

object AutoRecoveryPlanner {
    fun plan(errorText: String, status: String, attempt: Int, maxAttempts: Int = 3): RecoveryPlan {
        val category = AdaptiveLearningController.categorizeError(errorText, status)
        val action = AdaptiveLearningController.recoveryLesson(category)
        val stop = attempt >= maxAttempts || category in setOf("authentication", "permission", "cancelled")
        val backoff = when (category) {
            "rate_limit" -> 30_000L * (1L shl (attempt - 1).coerceIn(0, 3))
            "network", "timeout" -> 5_000L * (1L shl (attempt - 1).coerceIn(0, 3))
            else -> 1_000L * attempt.coerceAtLeast(1)
        }
        val reason = when {
            category == "authentication" || category == "permission" -> "credenciais/permissões oficiais precisam ser corrigidas pelo usuário; bypass é proibido"
            attempt >= maxAttempts -> "orçamento de tentativas esgotado sem progresso mensurável"
            else -> "nova tentativa limitada é permitida somente após mudança de estratégia"
        }
        return RecoveryPlan(category, action, backoff.coerceAtMost(120_000L), attempt, maxAttempts, stop, reason)
    }
}

package com.nexusai.autonomy

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Calendar
import java.util.UUID

@Serializable
enum class AutonomyLevel {
    /** Every non-read action requires explicit user confirmation. */
    MANUAL,
    /** Local coding/research allowed; external/destructive/evolution actions require approval or permanent grant. */
    SUPERVISED,
    /** Multi-step local execution, checkpoints, and dynamic self-evolution allowed within budgets; external publishing/transactions still gated. */
    AUTONOMOUS,
    /** Event monitors and schedules can wake the agent proactively for pre-authorized categories within resource/time/cost limits. */
    PROACTIVE,
}

@Serializable
data class PermanentCategoryGrant(
    val category: String,
    val maxDailyCostUsd: Double = 2.0,
    val maxRunsPerDay: Int = 20,
    val startHour: Int = 0,
    val endHour: Int = 23,
    val allowedTools: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class OperationalLearningEntry(
    val id: String = "lrn_${UUID.randomUUID().toString().take(8)}",
    val kind: String, // error_fix, procedure, strategy, preference
    val title: String,
    val problemOrContext: String,
    val verifiedSolution: String,
    val evidence: String = "",
    val tags: List<String> = emptyList(),
    val successCount: Int = 1,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class AutonomyConfig(
    val level: AutonomyLevel = AutonomyLevel.SUPERVISED,
    val killSwitchActive: Boolean = false,
    val killSwitchReason: String = "",
    val dailyBudgetUsd: Double = 5.0,
    val spentTodayUsd: Double = 0.0,
    val categorySpendTodayUsd: Map<String, Double> = emptyMap(),
    val spendDay: String = "",
    val categoryRunsToday: Map<String, Int> = emptyMap(),
    val permanentGrants: List<PermanentCategoryGrant> = emptyList(),
    val learnings: List<OperationalLearningEntry> = emptyList(),
)

/**
 * Controls NEXUS AI's 4 autonomy levels, permanent category authorizations, resource/budget/time
 * boundaries, global emergency kill-switch, and verifiable operational learning ledger.
 */
class AutonomyController(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val currentHour: () -> Int = { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) },
    private val dayKeyProvider: () -> String = {
        val c = Calendar.getInstance()
        "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    },
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val lock = Any()

    private val externalApprovalCategories = setOf(
        "social_publish",
        "external_message",
        "financial_transaction",
        "apk_install",
        "native_update",
        "smart_setup",
        "environment_setup",
    )

    fun config(): AutonomyConfig = synchronized(lock) {
        val raw = if (!storeFile.isFile) AutonomyConfig() else {
            runCatching { json.decodeFromString<AutonomyConfig>(storeFile.readText()) }
                .getOrDefault(AutonomyConfig())
        }
        val day = dayKey()
        if (raw.spendDay == day) return raw
        val reset = raw.copy(
            spentTodayUsd = 0.0,
            categorySpendTodayUsd = emptyMap(),
            categoryRunsToday = emptyMap(),
            spendDay = day,
        )
        save(reset)
        reset
    }

    private fun dayKey(): String = dayKeyProvider()

    private fun recordRunLocked(category: String, cfg: AutonomyConfig): AutonomyConfig {
        val runs = cfg.categoryRunsToday + (category to ((cfg.categoryRunsToday[category] ?: 0) + 1))
        val next = cfg.copy(categoryRunsToday = runs)
        save(next)
        return next
    }

    private fun save(cfg: AutonomyConfig) = synchronized(lock) {
        storeFile.parentFile?.mkdirs()
        storeFile.writeText(json.encodeToString(cfg))
    }

    fun setLevel(level: AutonomyLevel): AutonomyConfig = synchronized(lock) {
        val next = config().copy(level = level)
        save(next)
        next
    }

    fun setKillSwitch(active: Boolean, reason: String = ""): AutonomyConfig = synchronized(lock) {
        val next = config().copy(killSwitchActive = active, killSwitchReason = if (active) reason else "")
        save(next)
        next
    }

    fun isKillSwitchActive(): Boolean = config().killSwitchActive

    fun checkDailyBudget(estimatedCostUsd: Double = 0.0): String? {
        val cfg = config()
        if (cfg.dailyBudgetUsd > 0.0 && (cfg.spentTodayUsd >= cfg.dailyBudgetUsd || (cfg.spentTodayUsd + estimatedCostUsd) > cfg.dailyBudgetUsd)) {
            return "BLOCKED: daily budget limit ($${cfg.dailyBudgetUsd}) reached (spent=$${String.format("%.4f", cfg.spentTodayUsd)})."
        }
        return null
    }

    fun setDailyBudget(usd: Double): AutonomyConfig = synchronized(lock) {
        val next = config().copy(dailyBudgetUsd = usd.coerceAtLeast(0.0))
        save(next)
        next
    }

    fun recordSpend(usd: Double, category: String? = null): AutonomyConfig = synchronized(lock) {
        val cfg = config()
        val delta = usd.coerceAtLeast(0.0)
        val normCat = category?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        val nextCatSpend = if (normCat != null) {
            cfg.categorySpendTodayUsd + (normCat to ((cfg.categorySpendTodayUsd[normCat] ?: 0.0) + delta))
        } else {
            cfg.categorySpendTodayUsd
        }
        val next = cfg.copy(
            spentTodayUsd = cfg.spentTodayUsd + delta,
            categorySpendTodayUsd = nextCatSpend,
        )
        save(next)
        next
    }

    fun grantCategory(grant: PermanentCategoryGrant): AutonomyConfig = synchronized(lock) {
        val cfg = config()
        val next = cfg.copy(
            permanentGrants = cfg.permanentGrants.filterNot { it.category.equals(grant.category, ignoreCase = true) } + grant,
        )
        save(next)
        next
    }

    fun revokeCategory(category: String): Boolean = synchronized(lock) {
        val cfg = config()
        val filtered = cfg.permanentGrants.filterNot { it.category.equals(category, ignoreCase = true) }
        if (filtered.size == cfg.permanentGrants.size) return false
        save(cfg.copy(permanentGrants = filtered))
        true
    }

    /**
     * Checks whether [category] / [action] may proceed automatically under the active autonomy level,
     * kill-switch, budget, time window, and permanent grants.
     * Returns null if allowed, or a concrete refusal/approval-required message if blocked.
     */
    fun checkAllowed(
        category: String,
        action: String,
        estimatedCostUsd: Double = 0.0,
        userApproved: Boolean = false,
    ): String? {
        val cfg = config()
        if (cfg.killSwitchActive) {
            return "BLOCKED: NEXUS emergency kill-switch is active (${cfg.killSwitchReason.ifBlank { "manual halt" }})."
        }
        if (cfg.dailyBudgetUsd > 0.0 && (cfg.spentTodayUsd >= cfg.dailyBudgetUsd || (cfg.spentTodayUsd + estimatedCostUsd) > cfg.dailyBudgetUsd)) {
            return "BLOCKED: daily budget limit ($${cfg.dailyBudgetUsd}) would be exceeded."
        }
        val normCat = category.trim().lowercase()
        val grant = cfg.permanentGrants.firstOrNull { it.category.equals(normCat, ignoreCase = true) }
        if (grant != null) {
            val h = currentHour()
            val inWindow = if (grant.startHour <= grant.endHour) h in grant.startHour..grant.endHour
            else h >= grant.startHour || h <= grant.endHour
            if (!inWindow) {
                return "BLOCKED: category '$normCat' is outside its authorized hours (${grant.startHour}:00-${grant.endHour}:00)."
            }
            val catSpent = cfg.categorySpendTodayUsd[normCat] ?: 0.0
            if (grant.maxDailyCostUsd > 0.0 && (catSpent + estimatedCostUsd) > grant.maxDailyCostUsd) {
                return "BLOCKED: category '$normCat' exceeds its maxDailyCostUsd ($${grant.maxDailyCostUsd})."
            }
            val catRuns = cfg.categoryRunsToday[normCat] ?: 0
            if (grant.maxRunsPerDay > 0 && catRuns >= grant.maxRunsPerDay) {
                return "BLOCKED: category '$normCat' reached maxRunsPerDay (${grant.maxRunsPerDay})."
            }
            synchronized(lock) { recordRunLocked(normCat, config()) }
            return null
        }

        if (userApproved) return null

        if (normCat in externalApprovalCategories) {
            return "APPROVAL_REQUIRED: '$normCat' ($action) requires explicit user authorization or a permanent category grant."
        }

        return when (cfg.level) {
            AutonomyLevel.MANUAL -> "APPROVAL_REQUIRED: autonomy level is MANUAL ($normCat / $action)."
            AutonomyLevel.SUPERVISED -> null
            AutonomyLevel.AUTONOMOUS -> null
            AutonomyLevel.PROACTIVE -> null
        }
    }

    /**
     * Records a verifiable operational learning (error fix, procedure, strategy, preference).
     * This is persistent operational memory — never model weight training.
     */
    fun recordLearning(
        kind: String,
        title: String,
        problemOrContext: String,
        verifiedSolution: String,
        evidence: String = "",
        tags: List<String> = emptyList(),
    ): OperationalLearningEntry = synchronized(lock) {
        val cfg = config()
        val existing = cfg.learnings.firstOrNull {
            it.kind.equals(kind, ignoreCase = true) && it.title.equals(title.trim(), ignoreCase = true)
        }
        val entry = if (existing != null) {
            existing.copy(
                problemOrContext = problemOrContext.trim(),
                verifiedSolution = verifiedSolution.trim(),
                evidence = evidence.trim().ifEmpty { existing.evidence },
                tags = (existing.tags + tags).map { it.lowercase() }.distinct(),
                successCount = existing.successCount + 1,
                updatedAtMs = now(),
            )
        } else {
            OperationalLearningEntry(
                kind = kind.trim().lowercase(),
                title = title.trim(),
                problemOrContext = problemOrContext.trim(),
                verifiedSolution = verifiedSolution.trim(),
                evidence = evidence.trim(),
                tags = tags.map { it.lowercase() }.distinct(),
                updatedAtMs = now(),
            )
        }
        val updated = (cfg.learnings.filterNot { it.id == entry.id } + entry).takeLast(400)
        save(cfg.copy(learnings = updated))
        entry
    }

    fun clearLearnings(): AutonomyConfig = synchronized(lock) {
        val next = config().copy(learnings = emptyList())
        save(next)
        next
    }

    fun recallLearnings(query: String, kind: String? = null, limit: Int = 6): List<OperationalLearningEntry> {
        val terms = query.lowercase().split(Regex("[^\\p{L}\\p{N}_-]+")).filter { it.length >= 2 }.toSet()
        val all = config().learnings.filter { kind.isNullOrBlank() || it.kind.equals(kind, ignoreCase = true) }
        if (terms.isEmpty()) return all.sortedByDescending { it.updatedAtMs }.take(limit)
        return all.map { e ->
            val hay = "${e.title} ${e.problemOrContext} ${e.verifiedSolution} ${e.tags.joinToString(" ")}".lowercase()
            e to terms.count { it in hay }
        }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<OperationalLearningEntry, Int>> { it.second }.thenByDescending { it.first.successCount })
            .take(limit)
            .map { it.first }
    }
}

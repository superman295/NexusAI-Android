package com.nexusai.adaptive

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nexusai.app.AppGraph
import java.util.concurrent.TimeUnit

/** Authorized local background consolidation. It performs no provider calls and respects Android/WorkManager constraints. */
class AdaptiveLearningWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = runCatching {
        val settings = AppGraph.adaptiveIntelligence.settings()
        if (settings.mode != LearningMode.DISABLED) {
            AppGraph.adaptiveExperiences.consolidate()
            // Measured regression reversal restores approved previous guidance or suspends a harmful first version;
            // it never expands permissions or edits security policy.
            AppGraph.adaptiveIntelligence.auditRegressionReversions()
            val experiments = ExperimentationEngine(
                AppGraph.adaptiveDb,
                startProbe = { _, _, _, _, _, _ -> error("background consolidation never starts new paid probes") },
                cancelProbe = { probeId -> AppGraph.cancelAdaptiveProbe(probeId) },
                probeSnapshot = { probeId -> AppGraph.adaptiveProbeSnapshot(probeId) },
            )
            experiments.list(30).filter { it.status == "RUNNING" }.forEach { experiments.refresh(it.id, startPending = false) }
        }
        Result.success()
    }.getOrElse { Result.retry() }

    companion object {
        private const val WORK_NAME = "nexus_adaptive_learning_consolidation"

        fun schedule(context: Context) {
            val settings = runCatching { AppGraph.adaptiveIntelligence.settings() }.getOrNull() ?: return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (settings.wifiOnlyBackground) androidx.work.NetworkType.UNMETERED else androidx.work.NetworkType.NOT_REQUIRED)
                .setRequiresCharging(settings.chargingOnlyBackground)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<AdaptiveLearningWorker>(6, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}

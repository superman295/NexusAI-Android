package com.nexusai.background

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.ForegroundInfo
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import com.nexusai.R
import com.nexusai.app.AppGraph
import com.nexusai.i18n.tr

/**
 * WorkManager recovery worker that restarts [AutonomousTaskService] once network
 * connectivity is restored or after Android kills and restarts the app process.
 */
class BackgroundTaskWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = AppGraph.backgroundTasks
        // A RUNNING task is only crash/interruption recovery when the service is not alive in this process.
        // Otherwise a timer firing during execution would requeue the very task being executed.
        if (!AutonomousTaskService.isActive) {
            store.recoverInterruptedTasks()
            // Persistent objectives are materialized into real queue tasks only at their due time.
            // A timer recovery may therefore fire while the queue is still empty; evaluate objectives here
            // before deciding there is no work, otherwise a durable objective could sleep past its schedule.
            runCatching { AppGraph.persistentAgent.pollGitHubEvents(AppGraph.github) }
            runCatching {
                com.nexusai.connectors.GmailEventPoller(java.io.File(applicationContext.filesDir, "gmail_event_poll.json")).poll(
                    AppGraph.http,
                    AppGraph.connectors,
                    AppGraph.persistentObjectives,
                    AppGraph.persistentAgent,
                    AppGraph.audit,
                )
            }
            runCatching { AppGraph.externalEventMonitors.pollDue(AppGraph.http, AppGraph.persistentAgent, AppGraph.audit) }
            runCatching { AppGraph.fileEventMonitors.pollDue(AppGraph.persistentAgent) }
            runCatching { AppGraph.persistentAgent.tick() }
        }
        // Workflow Builder schedules/events are independent of whether the task service happens to be active.
        // Execution is serialized by the store's RUNNING marker, so overlapping recovery workers cannot duplicate a run.
        runCatching { AppGraph.workflowExecutor.runDue(maxWorkflows = 1) }
        val hasPending = store.load().any {
            it.status in setOf(
                BackgroundTaskStatus.QUEUED,
                BackgroundTaskStatus.WAITING_NETWORK,
                BackgroundTaskStatus.WAITING_SCREEN_UNLOCK,
            )
        }
        if (!hasPending || AutonomousTaskService.isActive) return Result.success()

        // put the worker itself in foreground before asking Android to start the service. This is the
        // supported pattern for recovery work and avoids silently swallowing background-start restrictions.
        return try {
            promoteToForeground()
            AutonomousTaskService.start(applicationContext)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }

    private suspend fun promoteToForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = applicationContext.getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(
                NotificationChannel(
                    AutonomousTaskService.CHANNEL_ID,
                    tr("Autonomous Background Tasks", "자율 백그라운드 작업", "Tarefas autônomas em segundo plano"),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, AutonomousTaskService.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(tr("Autonomous Background Tasks", "자율 백그라운드 작업", "Tarefas autônomas em segundo plano"))
            .setContentText(tr("Recovering task queue...", "작업 큐 복구 중...", "Recuperando fila de tarefas..."))
            .setOngoing(true)
            .build()
        val foreground = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                AutonomousTaskService.NOTIFICATION_ID + 100,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(AutonomousTaskService.NOTIFICATION_ID + 100, notification)
        }
        setForeground(foreground)
    }

    companion object {
        private const val UNIQUE_NETWORK_WORK = "opennexusai_bg_network_recovery"
        private const val UNIQUE_BOOT_WORK = "opennexusai_bg_boot_recovery"
        private const val UNIQUE_TIMER_WORK = "opennexusai_bg_timer_recovery"

        fun scheduleRecovery(context: Context) {
            val req = OneTimeWorkRequestBuilder<BackgroundTaskWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_NETWORK_WORK, ExistingWorkPolicy.REPLACE, req)
        }

        /** Boot/update recovery may run without network; the service itself re-queues network-dependent work. */
        fun scheduleBootRecovery(context: Context) {
            val req = OneTimeWorkRequestBuilder<BackgroundTaskWorker>()
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_BOOT_WORK, ExistingWorkPolicy.REPLACE, req)
        }


        /** Minimum-frequency event recovery: Gmail/API polling and persistent schedules. Android may delay this under Doze/OEM policy. */
        fun schedulePeriodicRecovery(context: Context) {
            val req = PeriodicWorkRequestBuilder<BackgroundTaskWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("opennexusai_bg_periodic_events", ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        /** Wakes the queue when a delayed/recurring task becomes due, even if no user action happens meanwhile. */
        fun scheduleDelayedRecovery(context: Context, delayMs: Long) {
            val req = OneTimeWorkRequestBuilder<BackgroundTaskWorker>()
                .setInitialDelay(delayMs.coerceAtLeast(1_000L), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(UNIQUE_TIMER_WORK, ExistingWorkPolicy.REPLACE, req)
        }
    }
}

package com.nexusai.background

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.nexusai.R
import com.nexusai.i18n.tr
import com.nexusai.app.AppGraph
import com.nexusai.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/**
 * Foreground Service (dataSync) that executes queued autonomous background tasks
 * while the app is minimized or the screen is turned off (for HEADLESS tasks).
 *
 * - Enforces battery guard (pauses if battery < 10% and not charging).
 * - Enforces screen-lock guard for UI_DEPENDENT tasks (pauses to WAITING_SCREEN_UNLOCK rather than promising locked-screen UI control).
 * - Detects network loss and transitions tasks to WAITING_NETWORK, scheduling WorkManager recovery.
 */
class AutonomousTaskService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var workerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isActive = true
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                workerJob?.cancel()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_ALL -> {
                scope.launch {
                    val store = AppGraph.backgroundTasks
                    store.load().filter { it.status == BackgroundTaskStatus.RUNNING || it.status == BackgroundTaskStatus.QUEUED }
                        .forEach { store.pause(it.id) }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
        }

        startForeground(NOTIFICATION_ID, buildNotification("NEXUS AI", tr("Checking autonomous task queue...", "백그라운드 작업을 확인하는 중...", "Verificando fila de tarefas autônomas..."), 0))

        if (workerJob?.isActive != true) {
            workerJob = scope.launch {
                processQueue()
            }
        }
        return START_STICKY
    }

    private suspend fun processQueue() {
        val store = AppGraph.backgroundTasks
        store.recoverInterruptedTasks()
        // Persistent objectives only activate when there is scheduled/event-driven work; no idle model polling.
        runCatching { AppGraph.persistentAgent.pollGitHubEvents(AppGraph.github) }
    runCatching { AppGraph.persistentAgent.tick() }

        while (true) {
            val unlocked = isScreenUnlocked()
            val task = store.nextRunnable(unlocked)
            if (task == null) {
                val taskWake = store.nextScheduledRunAtMs()
                val objectiveWake = runCatching { AppGraph.persistentObjectives.nextWakeAtMs() }.getOrNull()
                listOfNotNull(taskWake, objectiveWake).minOrNull()?.let { dueAt ->
                    BackgroundTaskWorker.scheduleDelayedRecovery(applicationContext, dueAt - System.currentTimeMillis())
                }
                break
            }

            if (isBatteryCriticallyLow()) {
                store.update(task.id) {
                    it.copy(status = BackgroundTaskStatus.PAUSED, lastError = "Paused: battery below 10% and not charging.")
                }
                notifyProgress(task.title, tr("Paused due to low battery (<10%)", "배터리 부족으로 일시 중지(<10%)", "Pausado por bateria fraca (<10%)"), task.progressPercent)
                break
            }

            if (task.executionMode == TaskExecutionMode.UI_DEPENDENT && !unlocked) {
                store.update(task.id) {
                    it.copy(status = BackgroundTaskStatus.WAITING_SCREEN_UNLOCK)
                }
                notifyProgress(task.title, tr("Waiting for screen unlock (UI task)", "화면 잠금 해제 대기 중(UI 작업)", "Aguardando desbloqueio da tela (tarefa de interface)"), task.progressPercent)
                delay(5_000L)
                continue
            }

            if (!isNetworkAvailable()) {
                store.update(task.id) {
                    it.copy(status = BackgroundTaskStatus.WAITING_NETWORK, lastError = "Waiting for network connectivity.")
                }
                BackgroundTaskWorker.scheduleRecovery(applicationContext)
                notifyProgress(task.title, tr("Waiting for internet connection...", "인터넷 연결 대기 중...", "Aguardando conexão com a internet..."), task.progressPercent)
                break
            }

            store.update(task.id) { it.copy(status = BackgroundTaskStatus.RUNNING, lastError = null) }
            store.addCheckpoint(task.id, task.checkpoints.size, "Started in AutonomousTaskService", progressPercent = 10)
            notifyProgress(task.title, tr("Running autonomously...", "자율 실행 중...", "Executando autonomamente..."), 15)

            val promptWithResume = buildString {
                append(task.prompt)
                if (task.checkpoints.isNotEmpty()) {
                    append("\n\n[Previous checkpoints]\n")
                    task.checkpoints.takeLast(5).forEach { cp ->
                        append("- Step ").append(cp.stepIndex).append(": ").append(cp.summary).append('\n')
                    }
                }
                if (task.executionMode == TaskExecutionMode.HEADLESS) {
                    append("\n[Execution mode: HEADLESS background. Prefer Termux, MCP, GitHub, and File tools; do not rely on screen taps.]")
                }
            }

            try {
                val runResult = AppGraph.runner.runBackgroundTask(task.id, promptWithResume) { pct, statusText ->
                    scope.launch {
                        store.addCheckpoint(task.id, task.checkpoints.size + 1, statusText, progressPercent = pct)
                        notifyProgress(task.title, statusText, pct)
                    }
                }
                val latest = store.get(task.id)
                if (latest?.status == BackgroundTaskStatus.RUNNING) {
                    val completed = store.update(task.id) {
                        it.copy(status = BackgroundTaskStatus.COMPLETED, progressPercent = 100, resultSummary = runResult.reply.take(1200).ifBlank { "Completed" }, tokensUsed = it.tokensUsed + runResult.tokensUsed)
                    }
                    completed?.let { store.scheduleNextRecurrence(it) }
                    runCatching { AppGraph.persistentAgent.taskFinished(task.id, success = true, summary = runResult.reply.ifBlank { "Completed" }, toolsUsed = runResult.toolsUsed, filesModified = runResult.filesModified, tokensUsed = runResult.tokensUsed, estimatedCostUsd = runResult.estimatedCostUsd) }
                    AppGraph.webhookDispatcher.emit("task.completed", "{\"id\":\"${task.id}\",\"title\":\"${task.title.replace("\"", "'")}\"}")
                }
            } catch (e: CancellationException) {
                withContext(NonCancellable) {
                    store.update(task.id) {
                        it.copy(status = BackgroundTaskStatus.QUEUED, lastError = "Execução interrompida; será retomada sem consumir tentativa.")
                    }
                    BackgroundTaskWorker.scheduleRecovery(applicationContext)
                }
                throw e
            } catch (e: Exception) {
                val cur = store.get(task.id)
                val retries = (cur?.retryCount ?: 0) + 1
                val isNet = !isNetworkAvailable()
                store.update(task.id) {
                    it.copy(
                        status = when {
                            isNet -> BackgroundTaskStatus.WAITING_NETWORK
                            retries <= it.maxRetries -> BackgroundTaskStatus.QUEUED
                            else -> BackgroundTaskStatus.FAILED
                        },
                        retryCount = retries,
                        lastError = e.message ?: "Execution error",
                    )
                }
                if (retries > (cur?.maxRetries ?: 0) && !isNet) {
                    runCatching { AppGraph.persistentAgent.taskFinished(task.id, success = false, summary = cur?.lastError ?: e.message ?: "Execution error") }
                    AppGraph.webhookDispatcher.emit("task.failed", "{\"id\":\"${task.id}\",\"title\":\"${task.title.replace("\"", "'")}\"}")
                }
                if (isNet) {
                    BackgroundTaskWorker.scheduleRecovery(applicationContext)
                    break
                }
            }
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun isScreenUnlocked(): Boolean {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return true
        return !km.isKeyguardLocked
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isBatteryCriticallyLow(): Boolean {
        val bm = getSystemService(Context.BATTERY_SERVICE) as? BatteryManager ?: return false
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = bm.isCharging
        return level in 1..9 && !charging
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                tr("Autonomous Background Tasks", "자율 백그라운드 작업", "Tarefas autônomas em segundo plano"),
                NotificationManager.IMPORTANCE_LOW,
            )
            mgr.createNotificationChannel(channel)
        }
    }

    private fun notifyProgress(title: String, text: String, progress: Int) {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIFICATION_ID, buildNotification(title, text, progress))
    }

    private fun buildNotification(title: String, text: String, progress: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, AutonomousTaskService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .addAction(0, tr("Pause", "일시 중지", "Pausar"), pauseIntent)
            .build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        isActive = false
        workerJob?.cancel()
        BackgroundTaskWorker.scheduleRecovery(applicationContext)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        isActive = false
        workerJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "opennexusai_autonomous_bg"
        const val NOTIFICATION_ID = 4102
        const val ACTION_START = "com.nexusai.android.ACTION_START_BG"
        const val ACTION_STOP = "com.nexusai.android.ACTION_STOP_BG"
        const val ACTION_PAUSE_ALL = "com.nexusai.android.ACTION_PAUSE_ALL_BG"

        /** Process-local liveness marker so recovery workers do not requeue a task that this service is actively running. */
        @Volatile var isActive: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, AutonomousTaskService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}

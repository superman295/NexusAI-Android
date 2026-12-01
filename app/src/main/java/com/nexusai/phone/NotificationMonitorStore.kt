package com.nexusai.phone

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class NotificationMonitorConfig(
    val enabled: Boolean = true,
    /** Empty means every non-sensitive app may be monitored. Otherwise exact package names only. */
    val packages: List<String> = emptyList(),
    /** Sender usually appears in the notification title on Android. */
    val senderKeywords: List<String> = emptyList(),
    val includeKeywords: List<String> = emptyList(),
    val excludeKeywords: List<String> = emptyList(),
    /** Minutes of day; -1 disables the window. Events outside the allowed window are ignored. */
    val quietStartMinute: Int = -1,
    val quietEndMinute: Int = -1,
    val blockSensitiveContent: Boolean = true,
    val maxEventsPerHour: Int = 8,
)

@Serializable
data class NotificationEventRecord(
    val atMs: Long,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val decision: String,
    val events: List<String> = emptyList(),
    val reason: String = "",
)

@Serializable
private data class MonitorDisk(
    val config: NotificationMonitorConfig = NotificationMonitorConfig(),
    val history: List<NotificationEventRecord> = emptyList(),
    val recentEventTimes: Map<String, List<Long>> = emptyMap(),
)

data class NotificationMonitorDecision(val accepted: Boolean, val reason: String, val events: List<String> = emptyList())

/** User-configured notification monitoring rules and a durable, privacy-limited decision history. */
class NotificationMonitorStore(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()
    private var disk = MonitorDisk()
    private var loaded = false
    private val _config = MutableStateFlow(NotificationMonitorConfig())
    val config: StateFlow<NotificationMonitorConfig> = _config.asStateFlow()
    private val _history = MutableStateFlow<List<NotificationEventRecord>>(emptyList())
    val history: StateFlow<List<NotificationEventRecord>> = _history.asStateFlow()

    suspend fun load() = mutex.withLock {
        ensureLoaded()
    }

    suspend fun saveConfig(config: NotificationMonitorConfig) = mutex.withLock {
        ensureLoaded()
        val clean = config.copy(
            packages = config.packages.map { it.trim().lowercase() }.filter { it.matches(Regex("^[a-z0-9_]+(\\.[a-z0-9_]+)+$")) }.distinct().take(80),
            senderKeywords = cleanTerms(config.senderKeywords),
            includeKeywords = cleanTerms(config.includeKeywords),
            excludeKeywords = cleanTerms(config.excludeKeywords),
            maxEventsPerHour = config.maxEventsPerHour.coerceIn(1, 60),
        )
        disk = disk.copy(config = clean)
        _config.value = clean
        write()
    }

    /** Evaluates without writing. Pure enough for unit tests; time-window input is minute-of-day. */
    fun evaluate(config: NotificationMonitorConfig, n: StoredNotification, minuteOfDay: Int, nowMs: Long = now(), recentEventTimes: Map<String, List<Long>> = disk.recentEventTimes): NotificationMonitorDecision {
        if (!config.enabled) return NotificationMonitorDecision(false, "monitoring disabled")
        if (config.blockSensitiveContent && looksSensitive(n)) return NotificationMonitorDecision(false, "sensitive content excluded")
        val pkg = n.packageName.lowercase()
        if (config.packages.isNotEmpty() && pkg !in config.packages) return NotificationMonitorDecision(false, "app not selected")
        val title = n.title.lowercase()
        val all = (n.title + "\n" + n.text + "\n" + n.appLabel).lowercase()
        if (config.senderKeywords.isNotEmpty() && config.senderKeywords.none { it in title }) return NotificationMonitorDecision(false, "sender filter did not match")
        if (config.includeKeywords.isNotEmpty() && config.includeKeywords.none { it in all }) return NotificationMonitorDecision(false, "keyword filter did not match")
        if (config.excludeKeywords.any { it in all }) return NotificationMonitorDecision(false, "excluded keyword matched")
        if (!insideAllowedWindow(config, minuteOfDay)) return NotificationMonitorDecision(false, "outside allowed hours")
        val events = NotificationEventBridge.eventNames(n)
        val hourAgo = nowMs - 3_600_000L
        val total = recentEventTimes.values.flatten().count { it >= hourAgo }
        if (total >= config.maxEventsPerHour) return NotificationMonitorDecision(false, "hourly event budget reached")
        if (!NotificationEventBridge.passedDedupeAndRateLimit(n, events, nowMs)) return NotificationMonitorDecision(false, "duplicate or rate-limited")
        return NotificationMonitorDecision(true, "accepted", events)
    }

    suspend fun evaluateAndRecord(n: StoredNotification, minuteOfDay: Int): NotificationMonitorDecision = mutex.withLock {
        ensureLoaded()
        val nowMs = now()
        val decision = evaluate(disk.config, n, minuteOfDay, nowMs)
        val rec = NotificationEventRecord(
            atMs = nowMs,
            packageName = n.packageName,
            appLabel = n.appLabel.take(60),
            title = n.title.take(120),
            decision = if (decision.accepted) "accepted" else "ignored",
            events = if (decision.accepted) decision.events else emptyList(),
            reason = decision.reason.take(180),
        )
        val times = disk.recentEventTimes.toMutableMap()
        if (decision.accepted) {
            for (event in decision.events) times[event] = ((times[event].orEmpty()) + nowMs).filter { it >= nowMs - 3_600_000L }.takeLast(40)
        }
        disk = disk.copy(
            history = (disk.history + rec).filter { nowMs - it.atMs < NotificationStore.RETENTION_MS }.takeLast(200),
            recentEventTimes = times,
        )
        _history.value = disk.history
        write()
        decision
    }

    private fun insideAllowedWindow(config: NotificationMonitorConfig, minute: Int): Boolean {
        val start = config.quietStartMinute
        val end = config.quietEndMinute
        if (start !in 0 until 1440 || end !in 0 until 1440 || start == end) return true
        val inQuiet = if (start < end) minute in start until end else minute >= start || minute < end
        return !inQuiet
    }

    private fun looksSensitive(n: StoredNotification): Boolean {
        val text = (n.packageName + "\n" + n.appLabel + "\n" + n.title + "\n" + n.text).lowercase()
        val sensitive = listOf("otp", "2fa", "verification code", "código de verificação", "authentication", "bank", "banco", "payment", "pagamento", "password", "senha", "health", "saúde")
        return sensitive.any { it in text }
    }

    private fun cleanTerms(values: List<String>) = values.map { it.trim().lowercase() }.filter { it.length in 2..80 }.distinct().take(30)

    private suspend fun ensureLoaded() {
        if (loaded) return
        loaded = true
        disk = withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString<MonitorDisk>(file.readText()) }.getOrDefault(MonitorDisk())
        }
        _config.value = disk.config
        _history.value = disk.history
    }

    private suspend fun write() = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(disk))
        if (!tmp.renameTo(file)) {
            file.writeText(json.encodeToString(disk))
            tmp.delete()
        }
    }

    companion object {
        @Volatile private var instance: NotificationMonitorStore? = null
        fun get(context: Context): NotificationMonitorStore = instance ?: synchronized(this) {
            instance ?: NotificationMonitorStore(File(context.filesDir, "notification_monitor.json")).also { instance = it }
        }
    }
}

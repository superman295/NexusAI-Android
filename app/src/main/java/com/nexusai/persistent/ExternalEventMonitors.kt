package com.nexusai.persistent

import com.nexusai.app.SettingsStore
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

@Serializable
data class ExternalEventMonitor(
    val id: String,
    val name: String,
    val url: String,
    val event: String,
    val intervalMinutes: Int = 15,
    val enabled: Boolean = true,
    val hasBearerSecret: Boolean = false,
    val lastHash: String = "",
    val lastCheckedAtMs: Long = 0L,
    val baselineDone: Boolean = false,
    val lastError: String = "",
)

@Serializable
private data class ExternalMonitorDisk(val monitors: List<ExternalEventMonitor> = emptyList())

/** HTTPS endpoint/inbox polling that turns real response changes into persistent-agent events, with first-run baselines. */
class ExternalEventMonitorStore(
    private val file: File,
    private val settings: SettingsStore? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()
    private var loaded = false
    private var monitors = listOf<ExternalEventMonitor>()

    suspend fun load(): List<ExternalEventMonitor> = mutex.withLock { ensure(); monitors }

    suspend fun upsert(monitor: ExternalEventMonitor, bearerSecret: String? = null): ExternalEventMonitor = mutex.withLock {
        ensure()
        validate(monitor.url)
        require(monitor.event.matches(Regex("^[a-z0-9][a-z0-9_.-]{1,80}$"))) { "invalid event" }
        require(monitor.intervalMinutes >= 15) { "interval must be at least 15 minutes" }
        val clean = monitor.copy(
            id = monitor.id.ifBlank { "ext_" + java.util.UUID.randomUUID().toString().take(8) },
            name = monitor.name.trim().ifBlank { monitor.event },
            url = monitor.url.trim(),
            event = monitor.event.trim().lowercase(),
            intervalMinutes = monitor.intervalMinutes.coerceIn(15, 24 * 60),
            hasBearerSecret = bearerSecret?.isNotBlank() == true || (bearerSecret == null && monitor.hasBearerSecret),
        )
        if (bearerSecret != null) settings?.writeSecret(secretKey(clean.id), bearerSecret.ifBlank { null })
        monitors = (monitors.filterNot { it.id == clean.id } + clean).take(30)
        save()
        clean
    }

    suspend fun delete(id: String): Boolean = mutex.withLock {
        ensure()
        val before = monitors.size
        monitors = monitors.filterNot { it.id == id }
        settings?.writeSecret(secretKey(id), null)
        val changed = monitors.size != before
        if (changed) save()
        changed
    }

    suspend fun pollDue(http: OkHttpClient, engine: PersistentAgentEngine, audit: AuditLogStore): Int {
        val due = mutex.withLock {
            ensure()
            val t = now()
            monitors.filter { it.enabled && it.baselineDone || it.enabled && !it.baselineDone }
                .filter { t - it.lastCheckedAtMs >= it.intervalMinutes * 60_000L }
        }
        var count = 0
        for (monitor in due) count += pollOne(http, monitor, engine, audit)
        return count
    }

    private suspend fun pollOne(http: OkHttpClient, monitor: ExternalEventMonitor, engine: PersistentAgentEngine, audit: AuditLogStore): Int {
        val t = now()
        val secret = settings?.readSecret(secretKey(monitor.id)).orEmpty()
        val request = Request.Builder().url(monitor.url).header("Accept", "application/json, text/plain;q=0.8, */*;q=0.5").apply {
            if (secret.isNotBlank()) header("Authorization", "Bearer $secret")
        }.build()
        val outcome = withContext(Dispatchers.IO) {
            runCatching {
                http.newBuilder().connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS).readTimeout(15, java.util.concurrent.TimeUnit.SECONDS).callTimeout(25, java.util.concurrent.TimeUnit.SECONDS).build()
                    .newCall(request).execute().use { r ->
                        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                        sha256(r.body?.byteStream()?.readBytes()?.take(128_000)?.toByteArray() ?: ByteArray(0))
                    }
            }
        }
        return mutex.withLock {
            ensure()
            val current = monitors.firstOrNull { it.id == monitor.id } ?: return@withLock 0
            val hash = outcome.getOrNull()
            var count = 0
            val updated = if (hash == null) {
                audit.record("PERSISTENT", "external_monitor_failed", "${current.name}: ${outcome.exceptionOrNull()?.message?.take(160)}", allowed = false)
                current.copy(lastCheckedAtMs = t, lastError = (outcome.exceptionOrNull()?.message ?: "network error").take(180))
            } else if (!current.baselineDone) {
                audit.record("PERSISTENT", "external_monitor_baseline", current.name)
                current.copy(lastCheckedAtMs = t, lastHash = hash, baselineDone = true, lastError = "")
            } else if (hash != current.lastHash) {
                count = engine.recordEvent(current.event, "External monitor ${current.name} changed")
                audit.record("PERSISTENT", "external_monitor_event", "${current.name} event=${current.event} matched=$count")
                current.copy(lastCheckedAtMs = t, lastHash = hash, lastError = "")
            } else {
                current.copy(lastCheckedAtMs = t, lastError = "")
            }
            monitors = monitors.map { if (it.id == updated.id) updated else it }
            save()
            count
        }
    }

    private suspend fun ensure() {
        if (loaded) return
        loaded = true
        monitors = withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString<ExternalMonitorDisk>(file.readText()).monitors }.getOrDefault(emptyList())
        }
    }

    private suspend fun save() = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(ExternalMonitorDisk(monitors)))
        if (!tmp.renameTo(file)) {
            file.writeText(json.encodeToString(ExternalMonitorDisk(monitors)))
            tmp.delete()
        }
    }

    companion object {
        fun validate(url: String) {
            val u = url.trim().toHttpUrlOrNull() ?: throw IllegalArgumentException("invalid HTTPS URL")
            require(u.scheme == "https" || u.host in setOf("localhost", "127.0.0.1")) { "external monitors require HTTPS, except loopback" }
            require(u.username.isBlank() && u.password.isBlank()) { "credentials must not be embedded in the URL" }
        }
        fun secretKey(id: String) = "external_monitor_bearer_" + id.filter { it.isLetterOrDigit() || it == '_' }.take(40)
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

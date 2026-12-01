package com.nexusai.connectors

import com.nexusai.persistent.PersistentAgentEngine
import com.nexusai.persistent.PersistentObjectiveStatus
import com.nexusai.persistent.PersistentAgentStore
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File

@Serializable
private data class GmailPollState(
    val seenIds: List<String> = emptyList(),
    val lastPollAtMs: Long = 0L,
    val baselineDone: Boolean = false,
    val lastError: String = "",
)

/**
 * Official Gmail API polling for persistent objectives. It creates no model work when Gmail is disconnected or no
 * objective listens to gmail.message; the first poll only establishes a baseline so old mail is not reprocessed.
 */
class GmailEventPoller(
    private val stateFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()

    suspend fun poll(
        http: OkHttpClient,
        connectors: Connectors,
        objectives: PersistentAgentStore,
        engine: PersistentAgentEngine,
        audit: AuditLogStore,
        minIntervalMs: Long = 15 * 60_000L,
    ): Int = mutex.withLock {
        val t = now()
        var state = read()
        if (t - state.lastPollAtMs < minIntervalMs) return@withLock 0
        val listeners = objectives.load().filter {
            it.status !in setOf(PersistentObjectiveStatus.PAUSED, PersistentObjectiveStatus.CANCELLED) &&
                it.eventTriggers.any { trg -> "gmail.message" == trg || "gmail.message".startsWith("$trg.") || trg.startsWith("gmail.message.") }
        }
        connectors.store.load()
        if (listeners.isEmpty() || connectors.store.google.value?.connected != true) {
            write(state.copy(lastPollAtMs = t))
            return@withLock 0
        }
        val api = GoogleApi(http, token = { connectors.google.accessToken() })
        val result = runCatching { api.searchMail("newer_than:2d", max = 10) }
        val mails = result.getOrElse { e ->
            write(state.copy(lastPollAtMs = t, lastError = (e.message ?: e.javaClass.simpleName).take(240)))
            audit.record("PERSISTENT", "gmail_poll_failed", (e.message ?: e.javaClass.simpleName).take(180), allowed = false)
            return@withLock 0
        }
        val ids = mails.map { it.id }
        if (!state.baselineDone) {
            write(GmailPollState(seenIds = ids.take(50), lastPollAtMs = t, baselineDone = true))
            audit.record("PERSISTENT", "gmail_poll_baseline", "baseline ids=${ids.size}")
            return@withLock 0
        }
        val fresh = mails.filter { it.id !in state.seenIds }
        var count = 0
        if (fresh.isNotEmpty()) {
            val detail = fresh.take(4).joinToString("; ") { "${it.from.take(80)} — ${it.subject.take(120)}" }
            count = engine.recordEvent("gmail.message", detail)
            audit.record("PERSISTENT", "gmail_message_event", "fresh=${fresh.size} matched=$count")
        }
        write(state.copy(seenIds = (ids + state.seenIds).distinct().take(80), lastPollAtMs = t, lastError = ""))
        count
    }

    private suspend fun read(): GmailPollState = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString<GmailPollState>(stateFile.readText()) }.getOrDefault(GmailPollState())
    }

    private suspend fun write(state: GmailPollState) = withContext(Dispatchers.IO) {
        stateFile.parentFile?.mkdirs()
        val tmp = File(stateFile.parentFile, stateFile.name + ".tmp")
        tmp.writeText(json.encodeToString(state))
        if (!tmp.renameTo(stateFile)) {
            stateFile.writeText(json.encodeToString(state))
            tmp.delete()
        }
    }
}

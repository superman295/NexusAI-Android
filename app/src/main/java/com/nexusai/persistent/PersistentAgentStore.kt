package com.nexusai.persistent

import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Durable single-agent persistent objectives. Atomic JSON writes survive process death and reboot recovery. */
class PersistentAgentStore(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val _objectives = MutableStateFlow<List<PersistentObjective>>(emptyList())
    val objectives: StateFlow<List<PersistentObjective>> = _objectives.asStateFlow()
    private var loaded = false

    suspend fun load(): List<PersistentObjective> = mutex.withLock {
        ensureLoaded()
        _objectives.value
    }

    suspend fun upsert(objective: PersistentObjective): PersistentObjective = mutex.withLock {
        ensureLoaded()
        val ts = now()
        val clean = objective.copy(
            id = objective.id.ifBlank { "obj_" + UUID.randomUUID().toString().take(8) },
            title = objective.title.trim().ifBlank { objective.objective.take(56) },
            objective = objective.objective.trim(),
            responsibilities = objective.responsibilities.trim(),
            projectId = objective.projectId.trim(),
            priority = objective.priority.coerceIn(-100, 100),
            autonomyLevel = objective.autonomyLevel.coerceIn(1, 3),
            intervalMinutes = objective.intervalMinutes.coerceIn(0, 7 * 24 * 60),
            eventTriggers = objective.eventTriggers.map { it.trim().lowercase() }.filter { it.matches(Regex("^[a-z0-9][a-z0-9_.-]{1,80}$")) }.distinct().take(12),
            maxDurationMinutes = objective.maxDurationMinutes.coerceIn(1, 240),
            maxTokenBudget = objective.maxTokenBudget.coerceIn(10_000, 2_000_000),
            maxCorrections = objective.maxCorrections.coerceIn(0, 6),
            createdAtMs = if (objective.createdAtMs == 0L) ts else objective.createdAtMs,
            updatedAtMs = ts,
        )
        require(clean.objective.isNotBlank()) { "objective is required" }
        val existing = _objectives.value.indexOfFirst { it.id == clean.id }
        _objectives.value = if (existing >= 0) {
            _objectives.value.map { if (it.id == clean.id) clean else it }
        } else {
            (listOf(clean) + _objectives.value).take(30)
        }
        save()
        clean
    }

    suspend fun get(id: String): PersistentObjective? = mutex.withLock {
        ensureLoaded()
        _objectives.value.firstOrNull { it.id == id }
    }

    suspend fun update(id: String, transform: (PersistentObjective) -> PersistentObjective): PersistentObjective? = mutex.withLock {
        ensureLoaded()
        var out: PersistentObjective? = null
        _objectives.value = _objectives.value.map { obj ->
            if (obj.id == id) transform(obj).copy(updatedAtMs = now()).also { out = it } else obj
        }
        if (out != null) save()
        out
    }

    suspend fun addEvent(id: String, kind: String, summary: String, detail: String = ""): PersistentObjective? =
        update(id) { obj ->
            obj.copy(history = (obj.history + PersistentAgentEvent(now(), kind, summary.take(240), detail.take(1200))).takeLast(80))
        }

    suspend fun dueObjectives(nowMs: Long = now()): List<PersistentObjective> = mutex.withLock {
        ensureLoaded()
        _objectives.value.filter { obj ->
            obj.activeTaskId.isBlank() && when {
                // QUEUED means explicit/event/recovery activation is already authorized now.
                obj.status == PersistentObjectiveStatus.QUEUED -> true
                // WAITING/ACTIVE only reactivate on a positive schedule. Event-only objectives must wait for recordEvent;
                // otherwise interval=0 would create an infinite no-idle-work loop.
                obj.status in setOf(PersistentObjectiveStatus.ACTIVE, PersistentObjectiveStatus.WAITING) ->
                    obj.intervalMinutes > 0 && (obj.nextRunAtMs == 0L || obj.nextRunAtMs <= nowMs)
                else -> false
            }
        }.sortedWith(compareByDescending<PersistentObjective> { it.priority }.thenBy { it.createdAtMs })
    }

    suspend fun nextWakeAtMs(): Long? = mutex.withLock {
        ensureLoaded()
        val nowMs = now()
        _objectives.value.filter {
            it.nextRunAtMs > nowMs && it.status in setOf(PersistentObjectiveStatus.ACTIVE, PersistentObjectiveStatus.QUEUED, PersistentObjectiveStatus.WAITING)
        }.minOfOrNull { it.nextRunAtMs }
    }

    suspend fun pause(id: String): PersistentObjective? = update(id) { obj ->
        if (obj.status in setOf(PersistentObjectiveStatus.ACTIVE, PersistentObjectiveStatus.QUEUED, PersistentObjectiveStatus.RUNNING, PersistentObjectiveStatus.WAITING, PersistentObjectiveStatus.BLOCKED)) {
            obj.copy(status = PersistentObjectiveStatus.PAUSED)
        } else obj
    }

    suspend fun resume(id: String): PersistentObjective? = update(id) { obj ->
        if (obj.status in setOf(PersistentObjectiveStatus.PAUSED, PersistentObjectiveStatus.BLOCKED, PersistentObjectiveStatus.COMPLETED)) {
            obj.copy(status = PersistentObjectiveStatus.QUEUED, nextRunAtMs = 0L)
        } else obj
    }

    suspend fun cancel(id: String): PersistentObjective? = update(id) { obj ->
        obj.copy(status = PersistentObjectiveStatus.CANCELLED, activeTaskId = "", nextRunAtMs = 0L)
    }

    suspend fun eventMatches(event: String): List<PersistentObjective> = mutex.withLock {
        ensureLoaded()
        val normalized = event.trim().lowercase()
        _objectives.value.filter { obj ->
            obj.status !in setOf(PersistentObjectiveStatus.PAUSED, PersistentObjectiveStatus.CANCELLED) &&
                obj.eventTriggers.any { trigger -> normalized == trigger || normalized.startsWith("$trigger.") }
        }
    }

    suspend fun recoverInterrupted(): Int = mutex.withLock {
        ensureLoaded()
        var recovered = 0
        _objectives.value = _objectives.value.map { obj ->
            if (obj.status == PersistentObjectiveStatus.RUNNING) {
                recovered++
                obj.copy(
                    status = PersistentObjectiveStatus.QUEUED,
                    activeTaskId = "",
                    nextRunAtMs = 0L,
                    history = (obj.history + PersistentAgentEvent(now(), "recovery", "Recovered after process interruption; objective re-queued.")).takeLast(80),
                )
            } else obj
        }
        if (recovered > 0) save()
        recovered
    }

    private fun ensureLoaded() {
        if (!loaded) {
            if (file.isFile) runCatching { _objectives.value = json.decodeFromString(file.readText()) }
            loaded = true
        }
    }

    private fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(_objectives.value))
        tmp.renameTo(file)
    }
}

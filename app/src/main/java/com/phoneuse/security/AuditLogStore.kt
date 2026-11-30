package com.phoneuse.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class AuditEvent(
    val timestampMs: Long,
    val category: String, // TOOL, TERMUX, GITHUB, MCP, BACKGROUND, SECURITY
    val action: String,
    val detail: String,
    val allowed: Boolean = true,
)

/**
 * Persistent, automatically secret-redacted audit log of agent actions and security events.
 */
class AuditLogStore(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val _events = MutableStateFlow<List<AuditEvent>>(emptyList())
    val events: StateFlow<List<AuditEvent>> = _events.asStateFlow()
    private var loaded = false

    suspend fun load(): List<AuditEvent> = mutex.withLock {
        ensureLoadedLocked()
        _events.value
    }

    suspend fun record(category: String, action: String, detail: String, allowed: Boolean = true) = mutex.withLock {
        ensureLoadedLocked()
        val ev = AuditEvent(
            timestampMs = now(),
            category = category,
            action = SecretRedactor.redact(action).take(120),
            detail = SecretRedactor.redact(detail).take(500),
            allowed = allowed,
        )
        _events.value = (listOf(ev) + _events.value).take(300)
        saveLocked()
    }

    suspend fun clear() = mutex.withLock {
        _events.value = emptyList()
        if (storeFile.exists()) storeFile.delete()
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    _events.value = json.decodeFromString<List<AuditEvent>>(storeFile.readText())
                }
            }
            loaded = true
        }
    }

    private fun saveLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(json.encodeToString(_events.value))
        tmp.renameTo(storeFile)
    }
}

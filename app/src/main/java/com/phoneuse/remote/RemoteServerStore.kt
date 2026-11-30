package com.phoneuse.remote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class RemoteServerProfile(
    val id: String = UUID.randomUUID().toString().take(8),
    val name: String,
    val host: String,
    val port: Int = 22,
    val username: String,
    /** Private-key path inside Termux; blank uses OpenSSH defaults/agent. Passwords are intentionally unsupported. */
    val keyPath: String = "",
    val defaultWorkingDir: String = "",
    val notes: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

/** Persistent SSH server profiles. No passwords or private keys are stored here. */
class RemoteServerStore(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val mutex = Mutex()
    private val _servers = MutableStateFlow<List<RemoteServerProfile>>(emptyList())
    val servers: StateFlow<List<RemoteServerProfile>> = _servers.asStateFlow()
    private var loaded = false

    suspend fun load(): List<RemoteServerProfile> = mutex.withLock {
        ensureLoadedLocked()
        _servers.value
    }

    suspend fun save(profile: RemoteServerProfile): RemoteServerProfile = mutex.withLock {
        ensureLoadedLocked()
        validate(profile)
        val ts = now()
        val existing = _servers.value.firstOrNull { it.id == profile.id }
        val saved = profile.copy(
            createdAtMs = existing?.createdAtMs ?: if (profile.createdAtMs > 0) profile.createdAtMs else ts,
            updatedAtMs = ts,
        )
        _servers.value = (_servers.value.filterNot { it.id == saved.id } + saved).sortedBy { it.name.lowercase() }
        saveLocked()
        saved
    }

    suspend fun delete(id: String): Boolean = mutex.withLock {
        ensureLoadedLocked()
        val before = _servers.value.size
        _servers.value = _servers.value.filterNot { it.id == id }
        val changed = _servers.value.size != before
        if (changed) saveLocked()
        changed
    }

    suspend fun get(id: String): RemoteServerProfile? = load().firstOrNull { it.id == id }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    _servers.value = json.decodeFromString<List<RemoteServerProfile>>(storeFile.readText())
                }
            }
            loaded = true
        }
    }

    private fun saveLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(json.encodeToString(_servers.value))
        tmp.renameTo(storeFile)
    }

    companion object {
        private val HOST = Regex("""^[A-Za-z0-9.\-:\[\]]{1,253}$""")
        private val USER = Regex("""^[A-Za-z0-9._%+\-]{1,64}$""")

        fun validate(profile: RemoteServerProfile) {
            require(profile.name.isNotBlank()) { "server name is required" }
            require(HOST.matches(profile.host)) { "host contains unsupported characters" }
            require(!profile.host.startsWith("-")) { "host must not start with '-'" }
            require(profile.port in 1..65535) { "port must be 1-65535" }
            require(USER.matches(profile.username)) { "username contains unsupported characters" }
            require(!profile.username.startsWith("-")) { "username must not start with '-'" }
            require(profile.keyPath.none { it == '\n' || it == '\r' }) { "key path must be one line" }
            require(profile.defaultWorkingDir.none { it == '\n' || it == '\r' }) { "working directory must be one line" }
        }

        /** POSIX-shell single-quote escaping for values passed through the local and remote shells. */
        fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

        fun target(profile: RemoteServerProfile): String = "${profile.username}@${profile.host}"
    }
}

package com.nexusai.projects

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class SemanticFileLock(
    val id: String,
    val path: String,
    val ownerToken: String,
    val label: String,
    val createdAtMs: Long,
    val expiresAtMs: Long,
)

/** Durable semantic write leases for project files/directories, used to prevent simultaneous owners editing overlapping paths. */
class SemanticFileLockStore(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()
    private var loaded = false
    private val locks = mutableListOf<SemanticFileLock>()

    suspend fun list(includeExpired: Boolean = false): List<SemanticFileLock> = mutex.withLock {
        ensureLoadedLocked()
        sweepExpiredLocked()
        if (includeExpired) locks.toList() else locks.filter { it.expiresAtMs > now() }
    }

    suspend fun conflicts(ownerToken: String, paths: List<String>): List<SemanticFileLock> = mutex.withLock {
        ensureLoadedLocked()
        sweepExpiredLocked()
        val normalized = paths.map(::normalizePath).filter { it.isNotBlank() }
        locks.filter { lock ->
            lock.ownerToken != ownerToken && normalized.any { overlaps(it, lock.path) }
        }
    }

    /** An active lock already held by this owner that covers [path] exactly or through a parent directory. */
    suspend fun coveringLock(ownerToken: String, path: String): SemanticFileLock? = mutex.withLock {
        ensureLoadedLocked()
        sweepExpiredLocked()
        val normalized = normalizePath(path)
        locks.firstOrNull { it.ownerToken == ownerToken && covers(it.path, normalized) }
    }

    suspend fun acquire(ownerToken: String, path: String, label: String = "", ttlMs: Long = 30 * 60_000L): Pair<SemanticFileLock?, String> = mutex.withLock {
        ensureLoadedLocked()
        sweepExpiredLocked()
        val normalized = normalizePath(path)
        if (normalized.isBlank()) return@withLock null to "invalid empty path"
        val conflict = locks.firstOrNull { it.ownerToken != ownerToken && overlaps(normalized, it.path) }
        if (conflict != null) {
            return@withLock null to "conflicts with lock ${conflict.id} owner=${conflict.ownerToken} path=${conflict.path}"
        }
        val existing = locks.firstOrNull { it.ownerToken == ownerToken && it.path == normalized }
        val t = now()
        val lock = existing?.copy(label = label.ifBlank { existing.label }, expiresAtMs = t + ttlMs.coerceIn(5_000L, 24 * 60 * 60_000L))
            ?: SemanticFileLock(
                id = "lock_" + UUID.randomUUID().toString().take(10),
                path = normalized,
                ownerToken = ownerToken.take(160),
                label = label.take(180),
                createdAtMs = t,
                expiresAtMs = t + ttlMs.coerceIn(5_000L, 24 * 60 * 60_000L),
            )
        locks.removeAll { it.id == lock.id }
        locks += lock
        saveLocked()
        lock to "acquired"
    }

    suspend fun release(ownerToken: String, idOrPath: String, force: Boolean = false): Pair<Boolean, String> = mutex.withLock {
        ensureLoadedLocked()
        sweepExpiredLocked()
        val normalized = normalizePath(idOrPath)
        val match = locks.firstOrNull { it.id == idOrPath || it.path == normalized }
            ?: return@withLock false to "lock not found"
        if (!force && match.ownerToken != ownerToken) return@withLock false to "lock belongs to another owner"
        locks.removeAll { it.id == match.id }
        saveLocked()
        true to "released ${match.id}"
    }

    private fun sweepExpiredLocked() {
        val t = now()
        if (locks.removeAll { it.expiresAtMs <= t }) saveLocked()
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    locks.clear()
                    locks += json.decodeFromString<List<SemanticFileLock>>(storeFile.readText())
                }
            }
            loaded = true
        }
    }

    private fun saveLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, storeFile.name + ".tmp")
        tmp.writeText(json.encodeToString(locks.toList()))
        tmp.renameTo(storeFile)
    }

    companion object {
        fun normalizePath(path: String): String = runCatching {
            File(path.trim()).absoluteFile.canonicalFile.path.replace('\\', '/').removeSuffix("/").ifBlank { "/" }
        }.getOrDefault(path.trim().replace('\\', '/').removeSuffix("/"))

        fun overlaps(a: String, b: String): Boolean {
            val aa = normalizePath(a)
            val bb = normalizePath(b)
            return aa == bb || covers(aa, bb) || covers(bb, aa)
        }

        /** Whether [lockPath] covers [targetPath] as the same file or a parent directory. */
        fun covers(lockPath: String, targetPath: String): Boolean {
            val lock = normalizePath(lockPath)
            val target = normalizePath(targetPath)
            return lock == target || lock == "/" || target.startsWith("$lock/")
        }

        /** User-facing relative file paths in this app refer to shared storage, not the JVM process cwd. */
        fun externalPath(path: String): String {
            val trimmed = path.trim()
            return if (trimmed.startsWith("/")) trimmed else "/storage/emulated/0/" + trimmed.trimStart('/')
        }
    }
}

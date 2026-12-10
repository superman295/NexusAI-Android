package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.projects.SemanticFileLockStore
import com.nexusai.risk.RiskCategory
import kotlinx.serialization.json.JsonObject

/** Agent-visible semantic file locks. Explicit locks coordinate longer multiagent/project work; short automatic locks also guard simultaneous writes centrally. */
internal class FileLockModule(
    private val store: SemanticFileLockStore,
    private val gate: UserGate,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec("file_lock_list", "List active semantic file/directory write locks with owner, path, label and expiry.", schema()),
        ToolSpec("file_lock_check", "Check whether paths conflict with another owner's active semantic write lock before editing.", schema(required = listOf("paths"), props = mapOf("paths" to prop("string", "Comma-separated file or directory paths.")))),
        ToolSpec("file_lock_acquire", "Acquire or refresh semantic write locks for file/directory paths under the current run owner. Locks expire automatically.", schema(required = listOf("paths"), props = mapOf(
            "paths" to prop("string", "Comma-separated file or directory paths."),
            "label" to prop("string", "Why this owner needs the lock."),
            "ttl_minutes" to prop("integer", "Lock lease in minutes, default 30, max 1440."),
        ))),
        ToolSpec("file_lock_release", "Release locks owned by the current run owner by id or path. force=true can release another owner's lock only after security confirmation.", schema(required = listOf("id_or_path"), props = mapOf(
            "id_or_path" to prop("string", "Lock id or locked path."),
            "force" to prop("boolean", "Release another owner's lock after explicit security confirmation."),
        ))),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "file_lock_list" -> {
                val locks = store.list()
                ok(if (locks.isEmpty()) "no active semantic file locks" else locks.joinToString("\n") {
                    "${it.id} owner=${it.ownerToken} path=${it.path} expires_in=${(it.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0) / 1000}s label=${it.label}"
                })
            }
            "file_lock_check" -> {
                val paths = paths(args)
                val conflicts = store.conflicts(context.ownerToken, paths)
                ok(if (conflicts.isEmpty()) "no semantic file-lock conflicts for ${paths.size} path(s)" else conflicts.joinToString("\n") { "conflict ${it.id}: owner=${it.ownerToken} path=${it.path}" })
            }
            "file_lock_acquire" -> {
                val ttl = ((args.int("ttl_minutes") ?: 30).coerceIn(1, 1440) * 60_000L)
                val label = args.str("label").orEmpty()
                val acquired = mutableListOf<String>()
                val results = mutableListOf<String>()
                for (path in paths(args)) {
                    val (lock, msg) = store.acquire(context.ownerToken, path, label, ttl)
                    if (lock == null) {
                        acquired.forEach { runCatching { store.release(context.ownerToken, it) } }
                        results += "ERROR $path: $msg; transaction rolled back"
                        return ToolResult(results.joinToString("\n"), null, null, null)
                    }
                    acquired += lock.id
                    results += "acquired ${lock.id}: ${lock.path}"
                }
                ok(results.joinToString("\n"))
            }
            "file_lock_release" -> {
                val rawTarget = args.requireStr("id_or_path")
                val idOrPath = if (rawTarget.matches(Regex("lock_[0-9a-fA-F-]{6,}"))) rawTarget else SemanticFileLockStore.externalPath(rawTarget)
                val force = args.bool("force") == true
                if (force && !gate.confirm(RiskCategory.SECURITY, "Force-release semantic file lock $idOrPath belonging to another owner? Only do this when that owner is stuck or finished.")) {
                    return ToolResult("DECLINED by user", null, null, null)
                }
                val (released, msg) = store.release(context.ownerToken, idOrPath, force)
                if (released) ok(msg) else fail(msg)
            }
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: "file lock operation failed")
    }

    private fun paths(args: JsonObject): List<String> = args.requireStr("paths").split(',')
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .map(SemanticFileLockStore::externalPath)
        .distinct()
        .take(30)
    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
}

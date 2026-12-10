package com.nexusai.app

import com.nexusai.files.AdvancedFileTools
import com.nexusai.files.FileEditOp
import com.nexusai.projects.SemanticFileLockStore
import com.nexusai.security.AuditLogStore
import java.io.File

/** One exact file mutation requested by a bounded executor subagent after the user approved its exact write scope. */
data class SubagentWriteRequest(
    val ownerToken: String,
    val operation: String,
    val path: String,
    val content: String = "",
    val oldText: String = "",
    val newText: String = "",
)

/** One exact replacement inside an approved file, batched transactionally with other approved edits. */
data class SubagentEditOperation(
    val path: String,
    val oldText: String,
    val newText: String,
    val replaceAll: Boolean = false,
)

/**
 * Applies executor-subagent file writes through the same confined file engine, backups, semantic locks
 * and audit trail used by supervised NEXUS Code writes. It is intentionally file-only: no shell, secrets,
 * network, messaging or device control capability is exposed here.
 */
class SubagentWriteExecutor(
    private val files: AdvancedFileTools,
    private val locks: SemanticFileLockStore,
    private val audit: AuditLogStore? = null,
) {
    fun isPathAuthorized(path: String): Boolean = runCatching { files.resolve(path); true }.getOrDefault(false)

    suspend fun execute(request: SubagentWriteRequest): String {
        val canonical = File(request.path).canonicalFile.path
        require(canonical.length > 2) { "write path is too broad" }
        require(!File(canonical).isDirectory) { "write path must be an exact file, not a directory" }
        when (request.operation) {
            "write" -> require(request.content.length <= MAX_CONTENT_CHARS) { "content exceeds $MAX_CONTENT_CHARS characters" }
            "edit" -> {
                require(request.oldText.isNotEmpty()) { "oldText is required" }
                require(request.oldText.length <= MAX_CONTENT_CHARS && request.newText.length <= MAX_CONTENT_CHARS) { "edit text exceeds $MAX_CONTENT_CHARS characters" }
            }
            else -> throw IllegalArgumentException("unsupported subagent write operation")
        }
        locks.conflicts(request.ownerToken, listOf(canonical)).firstOrNull()?.let { conflict ->
            throw IllegalStateException("semantic file lock conflict: ${conflict.id} owner=${conflict.ownerToken} path=${conflict.path}")
        }
        val acquired = locks.acquire(request.ownerToken, canonical, "executor subagent file write", 2 * 60_000L)
        val lock = acquired.first ?: throw IllegalStateException("semantic file lock conflict: ${acquired.second}")
        return try {
            val result = when (request.operation) {
                "write" -> files.writeFile(canonical, request.content, createBackup = true)
                else -> files.editFile(canonical, request.oldText, request.newText, replaceAll = false, createBackup = true)
            }
            audit?.record("subagent", "executor_" + request.operation + "_file", "owner=${request.ownerToken} path=$canonical result=${result.take(160)}")
            result
        } catch (e: Exception) {
            audit?.record("subagent", "executor_" + request.operation + "_file_failed", "owner=${request.ownerToken} path=$canonical error=${e.message}", allowed = false)
            throw e
        } finally {
            runCatching { locks.release(request.ownerToken, lock.id) }
        }
    }

    /**
     * Applies exact edits across approved files transactionally. [AdvancedFileTools.multiEdit] computes all
     * replacements before writing and restores snapshots if any edit is invalid, so a failed batch does not
     * leave a half-applied cross-file change.
     */
    suspend fun executeMultiEdit(ownerToken: String, operations: List<SubagentEditOperation>): String {
        require(operations.isNotEmpty() && operations.size <= MAX_MULTI_EDIT_OPS) { "multi-edit requires 1-$MAX_MULTI_EDIT_OPS operations" }
        val canonicalOps = operations.mapIndexed { index, op ->
            val canonical = File(op.path).canonicalFile.path
            require(canonical.length > 2) { "edit #${index + 1}: write path is too broad" }
            require(!File(canonical).isDirectory) { "edit #${index + 1}: write path must be an exact file, not a directory" }
            require(op.oldText.isNotEmpty()) { "edit #${index + 1}: oldText is required" }
            require(op.oldText != op.newText) { "edit #${index + 1}: oldText and newText are identical" }
            require(op.oldText.length <= MAX_CONTENT_CHARS && op.newText.length <= MAX_CONTENT_CHARS) { "edit #${index + 1}: edit text exceeds $MAX_CONTENT_CHARS characters" }
            canonical to op
        }
        val filesToLock = canonicalOps.map { it.first }.distinct().sorted()
        locks.conflicts(ownerToken, filesToLock).firstOrNull()?.let { conflict ->
            throw IllegalStateException("semantic file lock conflict: ${conflict.id} owner=${conflict.ownerToken} path=${conflict.path}")
        }
        val acquired = mutableListOf<com.nexusai.projects.SemanticFileLock>()
        try {
            for (path in filesToLock) {
                val result = locks.acquire(ownerToken, path, "executor subagent transactional multi-edit", 2 * 60_000L)
                val lock = result.first ?: throw IllegalStateException("semantic file lock conflict: ${result.second}")
                acquired += lock
            }
            val result = files.multiEdit(
                canonicalOps.map { (canonical, op) -> FileEditOp(canonical, op.oldText, op.newText, op.replaceAll) },
                createBackup = true,
            )
            audit?.record("subagent", "executor_multi_edit_file", "owner=$ownerToken files=${filesToLock.size} operations=${operations.size} result=${result.take(160)}")
            return result
        } catch (e: Exception) {
            audit?.record("subagent", "executor_multi_edit_file_failed", "owner=$ownerToken files=${filesToLock.size} operations=${operations.size} error=${e.message}", allowed = false)
            throw e
        } finally {
            acquired.asReversed().forEach { lock -> runCatching { locks.release(ownerToken, lock.id) } }
        }
    }

    companion object {
        const val MAX_CONTENT_CHARS = 200_000
        const val MAX_MULTI_EDIT_OPS = 12
    }
}

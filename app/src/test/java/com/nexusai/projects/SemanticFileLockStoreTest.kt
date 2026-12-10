package com.nexusai.projects

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SemanticFileLockStoreTest {
    @Test
    fun overlappingDirectoryAndFileConflictAcrossOwnersButSameOwnerCanRefresh() = runBlocking {
        val dir = Files.createTempDirectory("locks").toFile()
        val store = SemanticFileLockStore(File(dir, "locks.json"))
        val root = File(dir, "project").absolutePath
        val file = File(dir, "project/src/App.kt").absolutePath

        val (first, firstMessage) = store.acquire("owner-a", root, "implementation", 60_000)
        assertNotNull(firstMessage, first)
        val conflicts = store.conflicts("owner-b", listOf(file))
        assertEquals(1, conflicts.size)
        val (blocked, message) = store.acquire("owner-b", file)
        assertNull(message, blocked)
        assertTrue(message.contains(first!!.id))

        val (sameOwner, sameMessage) = store.acquire("owner-a", file)
        assertNotNull(sameMessage, sameOwner)
    }

    @Test
    fun releaseAndExpiryAllowOtherOwners() = runBlocking {
        var now = 1_000L
        val dir = Files.createTempDirectory("locks").toFile()
        val path = File(dir, "a.txt").absolutePath
        val store = SemanticFileLockStore(File(dir, "locks.json"), now = { now })
        val (lock, _) = store.acquire("owner-a", path, ttlMs = 5_000)
        assertNotNull(lock)

        assertTrue(store.conflicts("owner-b", listOf(path)).isNotEmpty())
        now += 6_000
        assertTrue(store.conflicts("owner-b", listOf(path)).isEmpty())
        val (afterExpiry, msg) = store.acquire("owner-b", path)
        assertNotNull(msg, afterExpiry)

        val (released, releaseMessage) = store.release("owner-b", lock!!.id, force = false)
        assertTrue(releaseMessage, !released)
        val (ownerReleased, ownerMessage) = store.release("owner-b", afterExpiry!!.id)
        assertTrue(ownerMessage, ownerReleased)
    }
    @Test
    fun filesystemRootOverlapsEveryNormalizedPath() {
        assertTrue(SemanticFileLockStore.overlaps("/", "/storage/emulated/0/project/file.txt"))
    }

    @Test
    fun relativeLockPathsUseSharedStorageLikeFileWriteTools() {
        assertEquals("/storage/emulated/0/Documents/a.txt", SemanticFileLockStore.externalPath("Documents/a.txt"))
        assertEquals("/storage/emulated/0/Documents/a.txt", SemanticFileLockStore.externalPath("/storage/emulated/0/Documents/a.txt"))
    }

    @Test
    fun lockPrefixedRelativePathIsStoredAsAPathNotAnId() = runBlocking {
        val dir = Files.createTempDirectory("locks").toFile()
        val store = SemanticFileLockStore(File(dir, "locks.json"))
        val relative = SemanticFileLockStore.externalPath("lock_notes.txt")
        val (lock, _) = store.acquire("owner-a", relative)
        assertNotNull(lock)
        val (released, message) = store.release("owner-a", relative)
        assertTrue(message, released)
    }
}

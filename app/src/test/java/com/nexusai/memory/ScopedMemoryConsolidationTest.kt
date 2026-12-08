package com.nexusai.memory

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScopedMemoryConsolidationTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun saveMergesExactDuplicateAndConsolidatesOldEpisodicMemories() = runBlocking {
        var now = 10_000_000L
        val store = ScopedMemoryStore(tmp.newFile("memory.json"), now = { now })
        val first = store.save(MemoryScope.EPISODIC, "Build fix", "Use assembleFullDebug for validation", "proj", listOf("build"))
        val duplicate = store.save(MemoryScope.EPISODIC, "Build fix", "Use assembleFullDebug for validation", "proj", listOf("build", "android"))
        assertEquals(first.id, duplicate.id)
        assertEquals(1, store.load().size)

        now += 8L * 24L * 60L * 60L * 1000L
        val result = store.consolidate(olderThanMs = 7L * 24L * 60L * 60L * 1000L)
        assertEquals(1, result.episodicCompressed)
        assertEquals(1, result.longTermCreated)
        val entries = store.load()
        assertEquals(1, entries.size)
        assertEquals(MemoryScope.SEMANTIC, entries.single().scope)
        assertTrue(entries.single().tags.contains("compressed"))
    }
}

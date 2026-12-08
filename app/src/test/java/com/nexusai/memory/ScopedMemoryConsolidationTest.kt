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
    @Test
    fun nearDuplicatesAndLongEpisodesAreNotDiscarded() = runBlocking {
        var now = 10_000_000L
        val store = ScopedMemoryStore(tmp.newFile("memory-long.json"), now = { now })
        val prefix = "x".repeat(650)
        store.save(MemoryScope.EPISODIC, "Nota", prefix + "-A", "proj")
        store.save(MemoryScope.EPISODIC, "Nota", prefix + "-B", "proj")
        assertEquals(2, store.load().size)

        repeat(20) { index ->
            store.save(MemoryScope.EPISODIC, "Episódio $index", "conteúdo completo $index " + "x".repeat(180), "proj")
        }
        now += 8L * 24L * 60L * 60L * 1000L
        val result = store.consolidate()
        assertTrue(result.longTermCreated > 1)
        val consolidated = store.load().filter { it.scope == MemoryScope.SEMANTIC }
        val joined = consolidated.joinToString("\n") { it.content }
        assertTrue(joined.contains("conteúdo completo 19"))
        assertTrue(joined.contains(prefix + "-A"))
        assertTrue(joined.contains(prefix + "-B"))
    }

}

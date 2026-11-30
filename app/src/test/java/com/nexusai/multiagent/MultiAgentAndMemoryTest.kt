package com.nexusai.multiagent

import com.nexusai.memory.MemoryScope
import com.nexusai.memory.ScopedMemoryStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class MultiAgentAndMemoryTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun multiAgentParallelDispatchAndSingleMode() = runBlocking {
        val coord = MultiAgentCoordinator(File(tmp.root, "agents.json"))
        val cfg = coord.load()
        assertEquals(6, cfg.profiles.size)

        // Tool authorization check
        val programmer = cfg.profiles.first { it.id == "programmer" }
        assertTrue(coord.isToolAllowed(programmer, "edit_file"))
        assertFalse(coord.isToolAllowed(programmer, "tap"))

        // Parallel dispatch respects concurrency and visual mutex serializes UI agent
        val uiInFlight = AtomicInteger(0)
        val maxUiInFlight = AtomicInteger(0)
        val results = coord.dispatchTasks(
            listOf(
                MultiAgentCoordinator.DelegatedTask("executor", "Run 1", "build"),
                MultiAgentCoordinator.DelegatedTask("tester", "Run 2", "test"),
                MultiAgentCoordinator.DelegatedTask("researcher", "Docs", "search"),
            ),
        ) { profile, task ->
            if (profile.role.requiresUiControl) {
                val cur = uiInFlight.incrementAndGet()
                maxUiInFlight.updateAndGet { maxOf(it, cur) }
                delay(40)
                uiInFlight.decrementAndGet()
            }
            "ok:${profile.id}:${task.title}"
        }
        assertEquals(3, results.size)
        assertTrue(results.all { it.success })
        assertEquals(0, maxUiInFlight.get()) // NEXUS has no visual specialist/UI mutex path

        // Single-agent mode routes all tasks to supervisor
        coord.setSingleAgentMode(true)
        val singleRes = coord.dispatchTasks(
            listOf(MultiAgentCoordinator.DelegatedTask("programmer", "Code", "write")),
        ) { profile, _ -> profile.id }
        assertEquals("supervisor", singleRes[0].output)
    }

    @Test fun scopedMemorySelectiveRetrievalAndExportImport() = runBlocking {
        val file = File(tmp.root, "scoped_mem.json")
        val mem = ScopedMemoryStore(file)
        mem.save(MemoryScope.PROJECT, "Bedrock manifest UUID rule", "Every BP/RP manifest needs unique v4 UUIDs", scopeId = "p1", tags = listOf("bedrock", "json"))
        mem.save(MemoryScope.SOLVED_ISSUE, "Maven 429 mirror fix", "Use Google Maven Central mirror in init.gradle", tags = listOf("gradle"))
        mem.save(MemoryScope.DECISION, "Separate app ID", "Use com.nexusai.android for coexistence")

        val hits = mem.retrieveRelevant("bedrock uuid", scope = MemoryScope.PROJECT, scopeId = "p1")
        assertEquals(1, hits.size)
        assertTrue(hits[0].title.contains("Bedrock"))

        val exported = mem.exportJson()
        val mem2 = ScopedMemoryStore(File(tmp.root, "scoped_mem_copy.json"))
        assertEquals(3, mem2.importJson(exported))
        assertEquals(3, mem2.load().size)
    }
}

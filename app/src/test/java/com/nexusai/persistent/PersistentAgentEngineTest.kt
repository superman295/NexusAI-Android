package com.nexusai.persistent

import com.nexusai.background.BackgroundTaskStatus
import com.nexusai.background.BackgroundTaskStore
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.security.AuditLogStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PersistentAgentEngineTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun fixture(nowMs: Long = 1000L): Triple<PersistentAgentStore, BackgroundTaskStore, PersistentAgentEngine> {
        val objectives = PersistentAgentStore(File(tmp.root, "objectives.json")) { nowMs }
        val tasks = BackgroundTaskStore(File(tmp.root, "tasks.json")) { nowMs }
        val memory = ScopedMemoryStore(File(tmp.root, "memory.json")) { nowMs }
        val audit = AuditLogStore(File(tmp.root, "audit.json")) { nowMs }
        return Triple(objectives, tasks, PersistentAgentEngine(objectives, tasks, memory, audit) { nowMs })
    }

    @Test fun dueObjectiveBecomesRealPersistentBackgroundTask() = runBlocking {
        val (objectives, tasks, engine) = fixture()
        val objective = objectives.upsert(PersistentObjective(id = "", title = "Build", objective = "Compile project and run tests", intervalMinutes = 30))
        assertEquals(1, engine.tick())
        val updated = objectives.get(objective.id)!!
        assertEquals(PersistentObjectiveStatus.RUNNING, updated.status)
        val task = tasks.get(updated.activeTaskId)!!
        assertEquals(BackgroundTaskStatus.QUEUED, task.status)
        assertTrue(task.prompt.contains("PERSISTENT AGENT ACTIVATION"))
        assertTrue(task.prompt.contains("Compile project"))
    }

    @Test fun interruptionRecoveryRequeuesObjectiveWithoutDuplication() = runBlocking {
        val (objectives, _, engine) = fixture()
        val objective = objectives.upsert(PersistentObjective(id = "", title = "Recover", objective = "Recover me", intervalMinutes = 30))
        engine.tick()
        assertEquals(1, objectives.recoverInterrupted())
        val recovered = objectives.get(objective.id)!!
        assertEquals(PersistentObjectiveStatus.QUEUED, recovered.status)
        assertTrue(recovered.activeTaskId.isBlank())
        assertTrue(recovered.history.any { it.kind == "recovery" })
    }

    @Test fun eventOnlyActivatesMatchingObjective() = runBlocking {
        val (objectives, _, engine) = fixture()
        objectives.upsert(PersistentObjective(id = "", title = "CI", objective = "Inspect failures", eventTriggers = listOf("github.workflow.failed"), intervalMinutes = 0))
        val other = objectives.upsert(PersistentObjective(id = "", title = "Other", objective = "Ignore", eventTriggers = listOf("custom.other"), intervalMinutes = 0))
        objectives.pause(other.id)
        assertEquals(1, engine.recordEvent("github.workflow.failed", "run 42"))
        assertEquals(1, engine.tick())
        assertTrue(objectives.load().first { it.title == "CI" }.activeTaskId.isNotBlank())
        assertTrue(objectives.load().first { it.title == "Other" }.activeTaskId.isBlank())
    }

    @Test fun completionStoresEpisodicMemoryAndSchedulesNextCycle() = runBlocking {
        val (objectives, tasks, engine) = fixture(nowMs = 5000L)
        val memoryField = engine.javaClass.getDeclaredField("memory").apply { isAccessible = true }
        val memory = memoryField.get(engine) as ScopedMemoryStore
        val objective = objectives.upsert(PersistentObjective(id = "", title = "Cycle", objective = "Verify project", intervalMinutes = 15))
        engine.tick()
        val active = objectives.get(objective.id)!!.activeTaskId
        assertTrue(tasks.get(active) != null)
        engine.taskFinished(active, success = true, summary = "Tests passed in file evidence")
        val done = objectives.get(objective.id)!!
        assertEquals(PersistentObjectiveStatus.WAITING, done.status)
        assertEquals(5000L + 15 * 60_000L, done.nextRunAtMs)
        assertTrue(memory.load().any { it.content.contains("Tests passed") })
    }
    @Test fun eventOnlyWaitingObjectiveDoesNotReactivateWithoutEvent() = runBlocking {
        val (objectives, _, engine) = fixture()
        val objective = objectives.upsert(PersistentObjective(id = "", title = "Events", objective = "Only react", eventTriggers = listOf("custom.go"), intervalMinutes = 0))
        engine.tick()
        val task = objectives.get(objective.id)!!.activeTaskId
        engine.taskFinished(task, success = true, summary = "cycle complete")
        assertEquals(0, engine.tick())
        assertTrue(objectives.get(objective.id)!!.activeTaskId.isBlank())
        assertEquals(1, engine.recordEvent("custom.go"))
        assertEquals(1, engine.tick())
    }

    @Test fun objectiveStateSurvivesStoreReinitialization() = runBlocking {
        val file = File(tmp.root, "reload-objectives.json")
        val first = PersistentAgentStore(file) { 1000L }
        val saved = first.upsert(PersistentObjective(id = "", title = "Durable", objective = "Continue after restart", intervalMinutes = 20))
        first.update(saved.id) { it.copy(status = PersistentObjectiveStatus.WAITING, nextRunAtMs = 9999L, lastResult = "checkpoint result") }
        val second = PersistentAgentStore(file) { 1000L }
        val loaded = second.get(saved.id)!!
        assertEquals(PersistentObjectiveStatus.WAITING, loaded.status)
        assertEquals(9999L, loaded.nextRunAtMs)
        assertEquals("checkpoint result", loaded.lastResult)
    }

    @Test fun githubRepositoryIsParsedFromObjectiveText() {
        assertEquals("owner" to "repo", PersistentAgentEngine.parseGitHubRepo("watch owner/repo for CI"))
        assertEquals("superman295" to "NexusAI-Android", PersistentAgentEngine.parseGitHubRepo("projectId superman295/NexusAI-Android"))
    }

}

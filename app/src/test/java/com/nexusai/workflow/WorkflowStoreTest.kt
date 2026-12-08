package com.nexusai.workflow

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkflowStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private fun definition(
        id: String = "wf_test",
        trigger: String = WorkflowTypes.TRIGGER_MANUAL,
        interval: Int = 0,
        event: String = "",
    ) = WorkflowDefinition(
        id = id,
        name = "Teste",
        trigger = trigger,
        intervalMinutes = interval,
        eventName = event,
        steps = listOf(
            WorkflowStep("memory", WorkflowTypes.MEMORY_NOTE, params = mapOf("title" to "t", "content" to "c")),
        ),
    )

    @Test
    fun validatesAndPersistsWorkflowDefinitions() = runBlocking {
        val file = temp.newFile("workflows.json")
        val store = WorkflowStore(file, now = { 1_000L })
        val saved = store.upsert(definition(trigger = WorkflowTypes.TRIGGER_INTERVAL, interval = 60))
        assertEquals(3_601_000L, saved.nextRunAtMs)
        val reloaded = WorkflowStore(file, now = { 1_000L })
        assertEquals(saved.id, reloaded.load().single().id)
        assertEquals(listOf(saved.id), reloaded.dueWorkflows(3_601_000L).map { it.id })
    }

    @Test
    fun rejectsMissingStepParametersAndShortIntervals() = runBlocking {
        assertThrows(IllegalArgumentException::class.java) {
            WorkflowValidation.normalize(definition().copy(steps = listOf(WorkflowStep("x", WorkflowTypes.AGENT_TASK))), 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            WorkflowValidation.normalize(definition(trigger = WorkflowTypes.TRIGGER_INTERVAL, interval = 5), 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            WorkflowValidation.normalize(definition().copy(steps = emptyList()), 1)
        }
        Unit
    }

    @Test
    fun eventWorkflowsBecomeDueAndRunsDoNotOverlap() = runBlocking {
        var now = 10_000L
        val store = WorkflowStore(temp.newFile("wf.json"), temp.newFile("history.json"), now = { now })
        val wf = store.upsert(definition(trigger = WorkflowTypes.TRIGGER_EVENT, event = "github.workflow.failed"))
        assertEquals(1, store.markEvent("GitHub.Workflow.Failed"))
        assertEquals(listOf(wf.id), store.eventDueWorkflows(now).map { it.id })
        val run = store.startRun(wf.id, "EVENT")
        assertNotNull(run)
        assertNull(store.startRun(wf.id, "EVENT"))
        store.finishRun(run!!.copy(status = WorkflowTypes.STATUS_COMPLETED, finishedAtMs = now))
        assertNotNull(store.startRun(wf.id, "MANUAL"))
    }
    @Test
    fun editingIntervalWorkflowRecomputesStaleNextRunAndUpdateIsValidated() = runBlocking {
        var now = 10_000L
        val store = WorkflowStore(temp.newFile("workflows-reschedule.json"), now = { now })
        val original = store.upsert(definition(trigger = WorkflowTypes.TRIGGER_INTERVAL, interval = 60))
        assertEquals(now + 3_600_000L, original.nextRunAtMs)
        now += 1_000L
        val edited = store.upsert(original.copy(intervalMinutes = 120, nextRunAtMs = 0L))
        assertEquals(now + 7_200_000L, edited.nextRunAtMs)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { store.update(edited.id) { it.copy(steps = emptyList()) } }
        }
        Unit
    }

    @Test
    fun orphanedRunningRowsDoNotBlockFutureRuns() = runBlocking {
        var now = 10_000L
        val store = WorkflowStore(temp.newFile("wf-stale.json"), temp.newFile("history-stale.json"), now = { now })
        val wf = store.upsert(definition())
        val run = store.startRun(wf.id, "MANUAL")!!
        // Simulate a row written by a process that died before finishing it.
        store.finishRun(run.copy(ownerToken = "dead-process"))
        val next = store.startRun(wf.id, "MANUAL")
        assertNotNull(next)
        val rows = store.history(5)
        assertTrue(rows.any { it.id == run.id && it.status == WorkflowTypes.STATUS_FAILED && it.error.contains("process restart") })
    }

    @Test
    fun workflowLimitFailsInsteadOfDiscardingAutomation() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-limit.json"), temp.newFile("history-limit.json"), now = { 1_000L })
        repeat(WorkflowStore.MAX_WORKFLOWS) { index -> store.upsert(definition(id = "wf_$index")) }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { store.upsert(definition(id = "wf_overflow")) }
        }
        assertEquals(WorkflowStore.MAX_WORKFLOWS, store.load().size)
    }

}

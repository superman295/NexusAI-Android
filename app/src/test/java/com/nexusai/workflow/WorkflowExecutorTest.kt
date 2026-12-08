package com.nexusai.workflow

import com.nexusai.background.BackgroundTaskStore
import com.nexusai.background.BackgroundTaskStatus
import com.nexusai.memory.MemoryScope
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.studio.CreativeStudioEngine
import com.nexusai.studio.SocialCommercialConnectors
import com.nexusai.termux.TermuxBridgeConfig
import com.nexusai.termux.TermuxCommandBridge
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WorkflowExecutorTest {
    @get:Rule val temp = TemporaryFolder()

    private fun executor(store: WorkflowStore, background: BackgroundTaskStore, memory: ScopedMemoryStore, halted: Boolean = false): WorkflowExecutor {
        val dir = temp.newFolder("studio")
        val studio = CreativeStudioEngine(dir) { _, _ -> 1 to "not used in these tests" }
        val social = SocialCommercialConnectors(
            OkHttpClient(),
            secretReader = { null },
            autonomy = com.nexusai.autonomy.AutonomyController(temp.newFile("autonomy.json")),
            audit = com.nexusai.security.AuditLogStore(temp.newFile("audit.json")),
        )
        val termux = TermuxCommandBridge(
            context = null,
            http = OkHttpClient(),
            configProvider = { TermuxBridgeConfig(enabled = false) },
        )
        return WorkflowExecutor(store, background, termux, social, studio, memory, context = null, isHalted = { halted }, now = { 20_000L })
    }

    @Test
    fun agentMemoryAndBlockedShellStepsProduceDurableEvidence() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf.json"), temp.newFile("runs.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val wf = store.upsert(
            WorkflowDefinition(
                id = "wf_ops",
                name = "Operações",
                steps = listOf(
                    WorkflowStep("agent", WorkflowTypes.AGENT_TASK, params = mapOf("prompt" to "Analise o projeto")),
                    WorkflowStep("memory", WorkflowTypes.MEMORY_NOTE, params = mapOf("title" to "Resultado", "content" to "Fluxo executado", "scope" to "EPISODIC")),
                    WorkflowStep("shell", WorkflowTypes.TERMUX_COMMAND, params = mapOf("command" to "rm -rf /tmp/x"), continueOnError = true),
                ),
            ),
        )
        val run = exec.runWorkflow(wf.id)!!
        assertEquals(WorkflowTypes.STATUS_COMPLETED, run.status)
        assertEquals(3, run.stepResults.size)
        assertTrue(run.stepResults[0].output.contains("Queued durable agent task"))
        assertTrue(run.stepResults[2].output.startsWith("BLOCKED:"))
        assertEquals(1, background.load().count { it.status == BackgroundTaskStatus.QUEUED })
        assertTrue(memory.load().any { it.scope == MemoryScope.EPISODIC && it.title == "Resultado" })
        assertEquals(WorkflowTypes.STATUS_COMPLETED, store.get(wf.id)?.lastRunStatus)
    }

    @Test
    fun notificationFailureFailsWithoutPermissionInsteadOfPretending() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf2.json"), temp.newFile("runs2.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg2.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory2.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val wf = store.upsert(
            WorkflowDefinition(
                id = "wf_notify",
                name = "Aviso",
                steps = listOf(WorkflowStep("notify", WorkflowTypes.NOTIFY, params = mapOf("message" to "olá"))),
            ),
        )
        val run = exec.runWorkflow(wf.id)!!
        assertEquals(WorkflowTypes.STATUS_FAILED, run.status)
        assertFalse(run.stepResults.single().ok)
        assertTrue(run.stepResults.single().output.contains("notification permission unavailable"))
    }
    @Test
    fun emergencyHaltPreventsWorkflowExecution() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-halt.json"), temp.newFile("runs-halt.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg-halt.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory-halt.json"), now = { 10_000L })
        val exec = executor(store, background, memory, halted = true)
        val wf = store.upsert(definitionForHalt())
        assertEquals(null, exec.runWorkflow(wf.id))
        assertEquals(0, background.load().size)
        assertTrue(store.history(5).none { it.status == WorkflowTypes.STATUS_RUNNING })
    }


    @Test
    fun recoveredRunSkipsSuccessfulSideEffectCheckpoint() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-resume.json"), temp.newFile("runs-resume.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg-resume.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory-resume.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val wf = store.upsert(definitionForHalt().copy(id = "wf_resume", name = "Resume"))
        val orphaned = store.startRun(wf.id, "EVENT")!!
        store.finishRun(
            orphaned.copy(
                ownerToken = "dead-process",
                stepResults = listOf(
                    WorkflowStepResult("agent", WorkflowTypes.AGENT_TASK, "agent", true, "Queued durable agent task old", 1L, 2L, stepSignature = workflowStepSignature(wf.steps[0])),
                ),
            ),
        )
        val run = exec.runWorkflow(wf.id, "EVENT")!!
        assertTrue(run.stepResults.single().output.contains("without repeating side effects"))
        assertEquals(0, background.load().size)
    }


    @Test
    fun recoveredRunUsesTaskIdempotencyWhenCheckpointWasNotWritten() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-idem.json"), temp.newFile("runs-idem.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg-idem.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory-idem.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val wf = store.upsert(definitionForHalt().copy(id = "wf_idem", name = "Idempotent"))
        val orphaned = store.startRun(wf.id, "EVENT")!!
        store.finishRun(orphaned.copy(ownerToken = "dead-process"))
        val existing = background.enqueue(
            title = "Workflow: Idempotent",
            prompt = "must not run",
            idempotencyKey = "workflow:${orphaned.id}:agent:${workflowStepSignature(wf.steps[0])}",
        )
        val run = exec.runWorkflow(wf.id, "EVENT")!!
        assertTrue(run.stepResults.single().output.contains(existing.id))
        assertEquals(1, background.load().size)
    }


    @Test
    fun interruptedWorkflowStillRecoversAfterAnotherWorkflowRunsFirst() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-order.json"), temp.newFile("runs-order.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg-order.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory-order.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val interruptedWf = store.upsert(definitionForHalt().copy(id = "wf_interrupted", name = "Interrupted"))
        val otherWf = store.upsert(definitionForHalt().copy(id = "wf_other", name = "Other"))
        val orphaned = store.startRun(interruptedWf.id, "EVENT")!!
        store.finishRun(
            orphaned.copy(
                ownerToken = "dead-process",
                stepResults = listOf(
                    WorkflowStepResult("agent", WorkflowTypes.AGENT_TASK, "agent", true, "Queued durable agent task old", 1L, 2L, stepSignature = workflowStepSignature(interruptedWf.steps[0])),
                ),
            ),
        )
        assertEquals(WorkflowTypes.STATUS_COMPLETED, exec.runWorkflow(otherWf.id, "EVENT")!!.status)
        val recovered = exec.runWorkflow(interruptedWf.id, "EVENT")!!
        assertTrue(recovered.stepResults.single().output.contains("without repeating side effects"))
        assertEquals(1, background.load().size)
    }

    @Test
    fun editedStepDoesNotReuseCheckpointWithSameId() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-edit.json"), temp.newFile("runs-edit.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg-edit.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory-edit.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val original = store.upsert(definitionForHalt().copy(id = "wf_edit", name = "Edited"))
        val orphaned = store.startRun(original.id, "EVENT")!!
        store.finishRun(
            orphaned.copy(
                ownerToken = "dead-process",
                stepResults = listOf(
                    WorkflowStepResult("agent", WorkflowTypes.AGENT_TASK, "agent", true, "Queued durable agent task old", 1L, 2L, stepSignature = workflowStepSignature(original.steps[0])),
                ),
            ),
        )
        store.upsert(original.copy(steps = listOf(original.steps[0].copy(params = mapOf("prompt" to "changed after interruption")))))
        val run = exec.runWorkflow(original.id, "EVENT")!!
        assertFalse(run.stepResults.single().output.contains("without repeating side effects"))
        assertEquals(1, background.load().size)
    }


    @Test
    fun editedPromptDoesNotReuseIdempotentTaskFromInterruptedAttempt() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-edit-idem.json"), temp.newFile("runs-edit-idem.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg-edit-idem.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory-edit-idem.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val original = store.upsert(definitionForHalt().copy(id = "wf_edit_idem", name = "Edited idempotent"))
        val orphaned = store.startRun(original.id, "EVENT")!!
        background.enqueue(
            title = "Workflow: Edited idempotent",
            prompt = "must not run",
            idempotencyKey = "workflow:${orphaned.id}:agent:${workflowStepSignature(original.steps[0])}",
        )
        store.finishRun(orphaned.copy(ownerToken = "dead-process"))
        val edited = original.copy(steps = listOf(original.steps[0].copy(params = mapOf("prompt" to "changed after interruption"))))
        store.upsert(edited)
        val run = exec.runWorkflow(original.id, "EVENT")!!
        assertTrue(run.stepResults.single().output.contains("Queued durable agent task"))
        assertEquals(2, background.load().size)
        assertTrue(background.load().any { it.prompt == "changed after interruption" })
    }


    @Test
    fun renamedTitleStillUsesIdempotentTaskFromInterruptedAttempt() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-title-idem.json"), temp.newFile("runs-title-idem.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg-title-idem.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory-title-idem.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val original = store.upsert(definitionForHalt().copy(id = "wf_title_idem", name = "Renamed"))
        val orphaned = store.startRun(original.id, "EVENT")!!
        val existing = background.enqueue(
            title = "Workflow: Renamed",
            prompt = "must not run",
            idempotencyKey = "workflow:${orphaned.id}:agent:${workflowStepSignature(original.steps[0])}",
        )
        store.finishRun(orphaned.copy(ownerToken = "dead-process"))
        store.upsert(original.copy(steps = listOf(original.steps[0].copy(title = "Only the display title changed"))))
        val run = exec.runWorkflow(original.id, "EVENT")!!
        assertTrue(run.stepResults.single().output.contains(existing.id))
        assertEquals(1, background.load().size)
    }


    @Test
    fun renamedWorkflowInvalidatesTemplateExpandedPromptIdempotency() = runBlocking {
        val store = WorkflowStore(temp.newFile("wf-template-idem.json"), temp.newFile("runs-template-idem.json"), now = { 10_000L })
        val background = BackgroundTaskStore(temp.newFile("bg-template-idem.json"), now = { 10_000L })
        val memory = ScopedMemoryStore(temp.newFile("memory-template-idem.json"), now = { 10_000L })
        val exec = executor(store, background, memory)
        val templateStep = WorkflowStep("agent", WorkflowTypes.AGENT_TASK, params = mapOf("prompt" to "Investigate {{workflow}}"))
        val original = store.upsert(definitionForHalt().copy(id = "wf_template_idem", name = "Old workflow", steps = listOf(templateStep)))
        val orphaned = store.startRun(original.id, "EVENT")!!
        background.enqueue(
            title = "Workflow: Old workflow",
            prompt = "Investigate Old workflow",
            idempotencyKey = "workflow:${orphaned.id}:agent:${workflowStepSignature(templateStep, "Old workflow")}",
        )
        store.finishRun(orphaned.copy(ownerToken = "dead-process"))
        store.upsert(original.copy(name = "New workflow"))
        val run = exec.runWorkflow(original.id, "EVENT")!!
        assertTrue(run.stepResults.single().output.contains("Queued durable agent task"))
        assertEquals(2, background.load().size)
        assertTrue(background.load().any { it.prompt == "Investigate New workflow" })
    }

    private fun definitionForHalt() = WorkflowDefinition(
        id = "wf_halted",
        name = "Halted",
        steps = listOf(WorkflowStep("agent", WorkflowTypes.AGENT_TASK, params = mapOf("prompt" to "must not run"))),
    )

}

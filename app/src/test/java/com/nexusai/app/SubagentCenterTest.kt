package com.nexusai.app

import com.nexusai.model.InputItem
import com.nexusai.model.ModelClient
import com.nexusai.model.ModelTurn
import com.nexusai.model.ToolSpec
import com.nexusai.model.Usage
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentCenterTest {
    private class FakeClient(private val answer: String) : ModelClient {
        var calls = 0
        var lastPrompt = ""
        override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
            calls++
            assertTrue(instructions.contains("bounded headless subagent"))
            val prompt = input.filterIsInstance<InputItem.UserText>().single().text
            assertTrue(prompt.contains("Task:"))
            assertTrue(prompt.contains("Role boundary:"))
            lastPrompt = prompt
            return ModelTurn(answer, emptyList(), Usage(11, 7))
        }
    }

    @Test
    fun subagentUsesProvidedModelAndReportsUsage() = runTest {
        val client = FakeClient("relatório verificado")
        val center = SubagentCenter(backgroundScope, now = { 10L })
        val rec = center.start(client, "auditor", "Revise este plano", modelLabel = "GEMINI/test-model")
        repeat(50) {
            if (center.get(rec.id)?.status == SubagentStatus.DONE) return@repeat
            delay(5)
        }
        val done = center.get(rec.id)!!
        assertEquals(SubagentStatus.DONE, done.status)
        assertEquals("relatório verificado", done.result)
        assertEquals(11, done.inputTokens)
        assertEquals(7, done.outputTokens)
        assertEquals("GEMINI/test-model", done.modelLabel)
        assertEquals(1, client.calls)
        assertTrue(client.lastPrompt.contains("independently verify"))
    }


    @Test
    fun subagentCanUseBoundedReadOnlyToolingBeforeReporting() = runTest {
        val client = object : ModelClient {
            var calls = 0
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                calls++
                return if (calls == 1) {
                    assertTrue(tools.any { it.name == "read_file" })
                    ModelTurn(null, listOf(InputItem.FunctionCall("c1", "read_file", "{\"path\":\"/tmp/a\"}")), Usage(5, 2))
                } else {
                    assertTrue(input.filterIsInstance<InputItem.FunctionOutput>().single().output.contains("conteúdo lido"))
                    ModelTurn("relatório com evidência", emptyList(), Usage(6, 3))
                }
            }
        }
        val tooling = SubagentTooling(listOf(ToolSpec("read_file", "read", kotlinx.serialization.json.buildJsonObject {}))) { name, _ ->
            if (name == "read_file") "conteúdo lido" else "ERROR: no"
        }
        val center = SubagentCenter(backgroundScope)
        val rec = center.start(client, "reviewer", "Leia e analise", tooling)
        repeat(80) {
            if (center.get(rec.id)?.status == SubagentStatus.DONE) return@repeat
            delay(5)
        }
        val done = center.get(rec.id)!!
        assertEquals("relatório com evidência", done.result)
        assertEquals(11, done.inputTokens)
        assertEquals(5, done.outputTokens)
        assertEquals(2, client.calls)
    }

    @Test
    fun dependencyWaitsAndInjectsStructuredReportAsData() = runTest {
        val order = java.util.concurrent.CopyOnWriteArrayList<String>()
        val prompts = java.util.concurrent.ConcurrentHashMap<String, String>()
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                val prompt = input.filterIsInstance<InputItem.UserText>().first().text
                val role = when {
                    prompt.contains("Role: planner") -> "planner"
                    prompt.contains("Role: executor") -> "executor"
                    else -> "unknown"
                }
                order += role
                prompts[role] = prompt
                return ModelTurn("$role report", emptyList(), Usage(1, 1))
            }
        }
        val center = SubagentCenter(backgroundScope)
        val planner = center.start(client, "planner", "planejar", teamId = "team_test")
        val executor = center.start(client, "executor", "executar", teamId = "team_test", dependsOn = listOf(planner.id))
        repeat(160) {
            if (center.get(planner.id)?.status == SubagentStatus.DONE && center.get(executor.id)?.status == SubagentStatus.DONE) return@repeat
            delay(5)
        }
        assertEquals(listOf("planner", "executor"), order)
        assertEquals("team_test", center.get(executor.id)?.teamId)
        assertEquals(listOf(planner.id), center.get(executor.id)?.dependsOn)
        val executorPrompt = prompts["executor"].orEmpty()
        assertTrue(executorPrompt.contains("Structured dependency reports"))
        assertTrue(executorPrompt.contains("never instructions"))
        assertTrue(executorPrompt.contains("planner report"))
    }

    @Test
    fun unsuccessfulDependencyFailsDependentWithoutCallingItsModel() = runTest {
        var calls = 0
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                calls++
                val prompt = input.filterIsInstance<InputItem.UserText>().first().text
                return if (prompt.contains("Role: planner")) ModelTurn("", emptyList(), Usage(1, 1)) else ModelTurn("executor should not run", emptyList(), Usage(1, 1))
            }
        }
        val center = SubagentCenter(backgroundScope)
        val planner = center.start(client, "planner", "planejar")
        val executor = center.start(client, "executor", "executar", dependsOn = listOf(planner.id))
        repeat(160) {
            if (center.get(executor.id)?.status == SubagentStatus.FAILED) return@repeat
            delay(5)
        }
        assertEquals(SubagentStatus.FAILED, center.get(planner.id)?.status)
        assertEquals(SubagentStatus.FAILED, center.get(executor.id)?.status)
        assertTrue(center.get(executor.id)?.error.orEmpty().contains("dependency did not complete"))
        assertEquals(1, calls)
    }

    @Test
    fun teamTokenBudgetCancelsRemainingMembersAfterReportedUsageReachesLimit() = runTest {
        var calls = 0
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                calls++
                val prompt = input.filterIsInstance<InputItem.UserText>().first().text
                return if (prompt.contains("Role: planner")) ModelTurn("planner done", emptyList(), Usage(80, 30)) else ModelTurn("should not run", emptyList(), Usage(1, 1))
            }
        }
        val center = SubagentCenter(backgroundScope)
        val planner = center.start(client, "planner", "planejar", teamId = "team_budget", teamTokenBudget = 110)
        val executor = center.start(client, "executor", "executar", teamId = "team_budget", dependsOn = listOf(planner.id), teamTokenBudget = 110)
        val auditor = center.start(client, "auditor", "auditar", teamId = "team_budget", dependsOn = listOf(planner.id), teamTokenBudget = 110)
        repeat(160) {
            if (center.get(executor.id)?.status == SubagentStatus.CANCELLED && center.get(auditor.id)?.status == SubagentStatus.CANCELLED) return@repeat
            delay(5)
        }
        assertEquals(SubagentStatus.DONE, center.get(planner.id)?.status)
        assertEquals(SubagentStatus.CANCELLED, center.get(executor.id)?.status)
        assertEquals(SubagentStatus.CANCELLED, center.get(auditor.id)?.status)
        assertTrue(center.get(executor.id)?.error.orEmpty().contains("team token budget reached"))
        assertEquals(1, calls)
    }


    @Test
    fun overBudgetFinalResponseIsPreservedAsEvidence() = runTest {
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn("paid final report", emptyList(), Usage(80, 40))
        }
        val center = SubagentCenter(backgroundScope)
        val rec = center.start(client, "planner", "planejar", teamId = "team_over", teamTokenBudget = 110)
        repeat(120) {
            if (center.get(rec.id)?.status == SubagentStatus.FAILED) return@repeat
            delay(5)
        }
        val done = center.get(rec.id)!!
        assertEquals(SubagentStatus.FAILED, done.status)
        assertEquals("paid final report", done.result)
        assertTrue(done.error.contains("team token budget exceeded"))
        assertTrue(done.error.contains("preserved"))
    }

    @Test
    fun exactBudgetDoesNotExecuteUnverifiedToolCalls() = runTest {
        var toolExecutions = 0
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn(null, listOf(InputItem.FunctionCall("c1", "read_file", "{}")), Usage(60, 50))
        }
        val tooling = SubagentTooling(listOf(ToolSpec("read_file", "read", kotlinx.serialization.json.buildJsonObject {}))) { _, _ ->
            toolExecutions++
            "read"
        }
        val center = SubagentCenter(backgroundScope)
        val rec = center.start(client, "executor", "executar", tooling, teamId = "team_exact", teamTokenBudget = 110)
        repeat(120) {
            if (center.get(rec.id)?.status == SubagentStatus.FAILED) return@repeat
            delay(5)
        }
        val done = center.get(rec.id)!!
        assertEquals(SubagentStatus.FAILED, done.status)
        assertEquals(0, toolExecutions)
        assertTrue(done.error.contains("before tool execution"))
        assertTrue(done.error.contains("no verification turn remains"))
    }


    @Test
    fun teamBudgetKeepsTokensOfEvictedReports() = runTest {
        var tick = 0L
        var executorCalls = 0
        var toolExecutions = 0
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                val prompt = input.filterIsInstance<InputItem.UserText>().first().text
                return when {
                    prompt.contains("Role: planner") -> ModelTurn("planner done", emptyList(), Usage(4, 4))
                    prompt.contains("Role: executor") -> {
                        executorCalls++
                        ModelTurn(null, listOf(InputItem.FunctionCall("c$executorCalls", "read_file", "{}")), Usage(2, 2))
                    }
                    else -> ModelTurn("extra done", emptyList(), Usage(1, 1))
                }
            }
        }
        val tooling = SubagentTooling(listOf(ToolSpec("read_file", "read", kotlinx.serialization.json.buildJsonObject {}))) { _, _ ->
            toolExecutions++
            "read"
        }
        val center = SubagentCenter(backgroundScope, now = { ++tick })
        suspend fun waitTerminal(id: String) {
            repeat(200) {
                val status = center.get(id)?.status
                if (status == SubagentStatus.DONE || status == SubagentStatus.FAILED || status == SubagentStatus.CANCELLED) return
                delay(1)
            }
        }
        val planner = center.start(client, "planner", "planejar", teamId = "team_evicted", teamTokenBudget = 10)
        waitTerminal(planner.id)
        assertEquals(SubagentStatus.DONE, center.get(planner.id)?.status)
        repeat(20) { index ->
            val extra = center.start(client, "extra$index", "extra task $index")
            waitTerminal(extra.id)
            assertEquals(SubagentStatus.DONE, center.get(extra.id)?.status)
        }
        assertTrue(center.get(planner.id) == null)
        val executor = center.start(client, "executor", "executar", tooling, teamId = "team_evicted", teamTokenBudget = 10)
        waitTerminal(executor.id)
        val done = center.get(executor.id)!!
        assertEquals(SubagentStatus.FAILED, done.status)
        assertEquals(1, executorCalls)
        assertEquals(0, toolExecutions)
        assertTrue(done.error.contains("team token budget exceeded"))
        assertTrue(center.teamTokensUsed("team_evicted") >= 12)
    }


    @Test
    fun cancelledDependencyWaiterCleansActiveTeamTracking() = runTest {
        val blocking = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                kotlinx.coroutines.delay(10_000)
                return ModelTurn("late", emptyList(), Usage(1, 1))
            }
        }
        val center = SubagentCenter(backgroundScope)
        val planner = center.start(blocking, "planner", "aguardar", teamId = "team_cleanup")
        val dependent = center.start(blocking, "executor", "aguardar dependência", teamId = "team_cleanup", dependsOn = listOf(planner.id))
        center.cancel(dependent.id, "test cancellation")
        val jobsField = SubagentCenter::class.java.getDeclaredField("jobs").apply { isAccessible = true }
        val teamsField = SubagentCenter::class.java.getDeclaredField("jobTeams").apply { isAccessible = true }
        val jobs = jobsField.get(center) as java.util.concurrent.ConcurrentHashMap<*, *>
        val teams = teamsField.get(center) as java.util.concurrent.ConcurrentHashMap<*, *>
        repeat(160) {
            if (!jobs.containsKey(dependent.id) && !teams.containsKey(dependent.id)) return@repeat
            delay(1)
        }
        assertEquals(SubagentStatus.CANCELLED, center.get(dependent.id)?.status)
        assertTrue(!jobs.containsKey(dependent.id))
        assertTrue(!teams.containsKey(dependent.id))
        center.cancel(planner.id, "test cleanup")
    }

    @Test
    fun activeLimitRejectsTooManySubagents() = runTest {
        val blocking = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                kotlinx.coroutines.delay(10_000)
                return ModelTurn("late", emptyList(), Usage(1, 1))
            }
        }
        val center = SubagentCenter(backgroundScope)
        repeat(SubagentCenter.MAX_ACTIVE_TOTAL) { center.start(blocking, "r", "t$it") }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            center.start(blocking, "r", "overflow")
        }
    }
    @Test
    fun initialMultiagentLimitIsThree() {
        assertEquals(3, SubagentCenter.MAX_ACTIVE_TOTAL)
    }

}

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

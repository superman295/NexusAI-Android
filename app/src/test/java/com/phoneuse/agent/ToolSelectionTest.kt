package com.phoneuse.agent

import com.phoneuse.model.ToolSpec
import com.phoneuse.model.InputItem
import com.phoneuse.screen.ScreenSnapshot
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolSelectionTest {
    private fun spec(name: String, description: String = "tool $name") = ToolSpec(name, description, JsonObject(emptyMap()))

    private fun largeRegistry(): List<ToolSpec> {
        val filler = (1..150).map { spec("filler_tool_$it", "generic filler utility $it") }
        return filler + listOf(
            spec("coding_plan_start", "plan programming implementation project coding"),
            spec("termux_exec", "execute shell command in Termux for builds and programming"),
            spec("screenshot", "capture visual image of screen for vision"),
            spec("mcp__alpha__search", "MCP alpha server search"),
            spec("agent_delegate", "delegate work to multiagent specialists"),
            spec("ssh_exec", "run command on remote SSH computer"),
            spec("search_tools"),
            spec("finish"),
            spec("coding_plan_start", "duplicate registration must be removed"),
        )
    }

    private class StaticModule(private val tools: List<ToolSpec>) : ToolModule {
        override val specs = tools
        override suspend fun run(name: String, args: JsonObject, context: ToolContext) = ToolResult("ok", null, null, null)
    }

    private fun executorWithLargeRegistry(): Pair<ToolExecutor, List<ToolSpec>> {
        val extra = largeRegistry().filter { it.name != "search_tools" }
        val executor = ToolExecutor(
            FakeDeviceController(listOf(ScreenSnapshot("com.app", 1080, 2400, emptyList()))),
            FakeUserGate(),
            registry = { listOf(StaticModule(extra)) },
            maxOfferedTools = 128,
        )
        return executor to extra
    }

    @Test
    fun executorWithMoreThan128RegisteredToolsKeepsSimpleConversationSmall() {
        val (executor, extra) = executorWithLargeRegistry()
        assertTrue(extra.size > 128)
        assertTrue(executor.registeredToolCount > 128)
        executor.selectForTask("Olá")
        assertTrue(executor.modelSpecs.size < 20)
        assertTrue(executor.modelSpecs.size <= 128)
    }

    @Test
    fun executorDiscoversActivatedRelevantToolsWithoutFirst128Truncation() = runBlocking {
        val (executor, _) = executorWithLargeRegistry()
        executor.selectForTask("Olá")
        val result = executor.execute(
            InputItem.FunctionCall("c1", "search_tools", """{"query":"remote ssh computer"}"""),
            null,
        )
        assertTrue(result.output, result.output.contains("ssh_exec"))
        assertTrue(executor.modelSpecs.any { it.name == "ssh_exec" })
        assertTrue(executor.modelSpecs.size <= 128)
    }

    @Test
    fun controlledOverflowRetryReducesCapWithoutLosingRegistry() {
        val (executor, _) = executorWithLargeRegistry()
        executor.selectForTask("programming build project")
        assertTrue(executor.modelSpecs.size <= 128)
        assertTrue(executor.reduceModelToolLimit())
        assertTrue(executor.modelSpecs.size <= 64)
        assertTrue(executor.registeredToolCount > 128)
    }

    @Test
    fun simpleConversationDoesNotSendMoreThanProviderCap() {
        val selected = ToolSelection.select(largeRegistry(), "Olá", emptySet(), 128)
        assertTrue(selected.size < 20)
        assertTrue(selected.any { it.name == "search_tools" })
        assertTrue(selected.any { it.name == "finish" })
        assertFalse(selected.any { it.name == "filler_tool_140" })
    }

    @Test
    fun taskRelevantProgrammingVisionMcpAndMultiagentToolsArePrioritized() {
        val all = largeRegistry()
        assertTrue(ToolSelection.select(all, "programming build project in Termux", emptySet(), 128).any { it.name == "termux_exec" })
        assertTrue(ToolSelection.select(all, "vision image screenshot", emptySet(), 128).any { it.name == "screenshot" })
        assertTrue(ToolSelection.select(all, "use MCP alpha search", emptySet(), 128).any { it.name == "mcp__alpha__search" })
        assertTrue(ToolSelection.select(all, "multiagent delegate specialist", emptySet(), 128).any { it.name == "agent_delegate" })
    }

    @Test
    fun discoveryKeepsDynamicallyActivatedToolsAndDeduplicatesRegistry() {
        val all = largeRegistry()
        assertEquals(158, ToolSelection.dedupe(all).size)
        val hits = ToolSelection.matches(all, "remote ssh computer")
        assertEquals("ssh_exec", hits.first().first.name)
        val selected = ToolSelection.select(all, "Olá", setOf("ssh_exec"), 128)
        assertTrue(selected.any { it.name == "ssh_exec" })
    }

    @Test
    fun capIsRespectedWithoutSimplyTakingRegistryPrefix() {
        val selected = ToolSelection.select(largeRegistry(), "remote ssh computer", emptySet(), 32)
        assertTrue(selected.size <= 32)
        assertTrue(selected.any { it.name == "ssh_exec" })
        assertFalse(selected.take(32).all { it.name.startsWith("filler_tool_") })
    }

    @Test
    fun detectsCompatibleProviderToolLimitError() {
        assertTrue(ToolSelection.toolLimitError("'tools': maximum number of items is 128"))
    }
}

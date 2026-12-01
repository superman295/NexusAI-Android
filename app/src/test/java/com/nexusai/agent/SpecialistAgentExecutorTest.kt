package com.nexusai.agent

import com.nexusai.model.InputItem
import com.nexusai.model.ModelClient
import com.nexusai.model.ModelTurn
import com.nexusai.model.ToolSpec
import com.nexusai.model.Usage
import com.nexusai.multiagent.MultiAgentCoordinator
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpecialistAgentExecutorTest {
    @get:Rule val temp = TemporaryFolder()

    private class EchoModule(private val output: String = "echo ok") : ToolModule {
        var ran = false
        override val specs = listOf(ToolSpec("echo_test", "test echo", obj()))
        override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
            ran = true
            return ToolResult(output, null, null, null)
        }
    }

    private class ScriptedModel : ModelClient {
        var calls = 0
        var sawEchoOutput = false
        override suspend fun next(
            instructions: String,
            input: List<InputItem>,
            tools: List<ToolSpec>,
            onTextDelta: (String) -> Unit,
        ): ModelTurn {
            calls++
            sawEchoOutput = sawEchoOutput || input.filterIsInstance<InputItem.FunctionOutput>().any { it.output.contains("echo ok") }
            return if (calls == 1) {
                ModelTurn(null, listOf(InputItem.FunctionCall("c1", "echo_test", "{}")), Usage(10, 2))
            } else {
                ModelTurn("specialist finished", emptyList(), Usage(4, 2))
            }
        }
    }

    @Test
    fun delegatedSpecialistUsesRealModelAndAllowedTool() = runTest {
        val coordinator = MultiAgentCoordinator(temp.newFile("agents.json"))
        coordinator.updateProfile("programmer") { it.copy(allowedTools = listOf("echo_test")) }
        val module = EchoModule()
        val model = ScriptedModel()
        val executor = SpecialistAgentExecutor(
            modelFactory = { _, _ -> model },
            moduleFactory = { listOf(module) },
            coordinator = coordinator,
        )

        val out = executor.run(
            listOf(SpecialistAgentExecutor.Request("programmer", "Test", "Run the echo tool and report.")),
        )

        assertTrue(module.ran)
        assertTrue(model.sawEchoOutput)
        assertTrue(out.contains("[OK] programmer"))
        assertTrue(out.contains("specialist finished"))
    }

    @Test
    fun profileToolRestrictionsAreEnforced() = runTest {
        val coordinator = MultiAgentCoordinator(temp.newFile("agents.json"))
        coordinator.updateProfile("programmer") { it.copy(allowedTools = listOf("other_tool")) }
        val module = EchoModule()
        val model = ScriptedModel()
        val executor = SpecialistAgentExecutor(
            modelFactory = { _, _ -> model },
            moduleFactory = { listOf(module) },
            coordinator = coordinator,
        )

        val out = executor.run(
            listOf(SpecialistAgentExecutor.Request("programmer", "Test", "Try the echo tool.")),
        )

        assertFalse(module.ran)
        assertTrue(out.contains("[OK] programmer"))
    }


    @Test
    fun agentDelegateToolParsesTasksAndInvokesExecutor() = runTest {
        val coordinator = MultiAgentCoordinator(temp.newFile("agents.json"))
        val memory = com.nexusai.memory.ScopedMemoryStore(temp.newFile("memory.json"))
        var received: List<SpecialistAgentExecutor.Request> = emptyList()
        val module = MultiAgentAndMemoryModule(
            coordinator,
            memory,
            delegateExecutor = { requests ->
                received = requests
                "delegated ${requests.size} task(s)"
            },
        )
        val context = object : ToolContext {
            override val screen = null
            override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
        }
        val args = buildJsonObject {
            putJsonArray("tasks") {
                add(
                    buildJsonObject {
                        put("agent_id", "programmer")
                        put("title", "Edit parser")
                        put("prompt", "Inspect and patch the parser.")
                        putJsonArray("target_files") { add(kotlinx.serialization.json.JsonPrimitive("src/Parser.kt")) }
                    },
                )
            }
        }

        val result = module.run("agent_delegate", args, context)

        assertTrue(result.output.contains("delegated 1 task"))
        assertTrue(received.single().targetFiles.contains("src/Parser.kt"))
    }


    @Test
    fun coordinatorSerializesTasksDeclaringTheSameFileLock() = runTest {
        val coordinator = MultiAgentCoordinator(temp.newFile("agents.json"))
        var active = 0
        var maxActive = 0
        val tasks = listOf(
            MultiAgentCoordinator.DelegatedTask("researcher", "one", "first", targetFiles = listOf("src/Shared.kt")),
            MultiAgentCoordinator.DelegatedTask("reviewer", "two", "second", targetFiles = listOf("src/Shared.kt")),
        )

        coordinator.dispatchTasks(tasks) { _, _ ->
            active++
            maxActive = maxOf(maxActive, active)
            delay(30)
            active--
            "done"
        }

        assertEquals(1, maxActive)
    }

    @Test
    fun failedPrimaryIsSubstitutedAndProgressContextIsPassedToFallback() = runTest {
        val coordinator = MultiAgentCoordinator(temp.newFile("agents.json"))
        val prompts = mutableMapOf<String, String>()
        val executor = SpecialistAgentExecutor(
            modelFactory = { profile, _ ->
                object : ModelClient {
                    override suspend fun next(
                        instructions: String,
                        input: List<InputItem>,
                        tools: List<ToolSpec>,
                        onTextDelta: (String) -> Unit,
                    ): ModelTurn {
                        val user = input.filterIsInstance<InputItem.UserText>().lastOrNull()?.text.orEmpty()
                        prompts[profile.id] = user
                        if (profile.id == "researcher") throw IllegalStateException("primary model unavailable")
                        return ModelTurn("fallback completed", emptyList(), Usage(8, 3))
                    }
                }
            },
            moduleFactory = { emptyList() },
            coordinator = coordinator,
        )

        val out = executor.run(listOf(SpecialistAgentExecutor.Request("researcher", "Research", "Investigate the API.")))

        assertTrue(out, out.contains("Substituted for failed researcher"))
        assertTrue(out, out.contains("fallback completed"))
        assertTrue(prompts["programmer"].orEmpty(), prompts["programmer"].orEmpty().contains("Substitution context"))
        assertTrue(prompts["programmer"].orEmpty(), prompts["programmer"].orEmpty().contains("primary model unavailable"))
        assertTrue(coordinator.activity.value.any { it.kind == "substitution" })
    }


    @Test
    fun threeIndependentAgentsCanRunSimultaneously() = runTest {
        val coordinator = MultiAgentCoordinator(temp.newFile("agents.json"))
        coordinator.setMaxConcurrentAgents(3)
        val active = java.util.concurrent.atomic.AtomicInteger(0)
        val maxActive = java.util.concurrent.atomic.AtomicInteger(0)
        val executor = SpecialistAgentExecutor(
            modelFactory = { _, _ ->
                object : ModelClient {
                    override suspend fun next(
                        instructions: String,
                        input: List<InputItem>,
                        tools: List<ToolSpec>,
                        onTextDelta: (String) -> Unit,
                    ): ModelTurn {
                        val nowActive = active.incrementAndGet()
                        maxActive.updateAndGet { maxOf(it, nowActive) }
                        delay(60)
                        active.decrementAndGet()
                        return ModelTurn("done", emptyList(), Usage(1, 1))
                    }
                }
            },
            moduleFactory = { emptyList() },
            coordinator = coordinator,
        )

        val out = executor.run(
            listOf(
                SpecialistAgentExecutor.Request("supervisor", "one", "task one"),
                SpecialistAgentExecutor.Request("researcher", "two", "task two"),
                SpecialistAgentExecutor.Request("tester", "three", "task three"),
            ),
        )

        assertTrue(out, out.contains("[OK] supervisor"))
        assertTrue(out, out.contains("[OK] researcher"))
        assertTrue(out, out.contains("[OK] tester"))
        assertEquals(3, maxActive.get())
    }

}

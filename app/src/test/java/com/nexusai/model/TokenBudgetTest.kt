package com.nexusai.model

import com.nexusai.agent.FeatureToggles
import com.nexusai.agent.ToolSelection
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenBudgetTest {
    private fun spec(name: String, chars: Int = 600) = ToolSpec(
        name,
        "x".repeat(chars),
        JsonObject(mapOf("type" to JsonPrimitive("object"))),
    )

    @Test fun simplePortugueseGreetingNeedsNoTools() {
        assertTrue(ToolSelection.simpleConversation("Olá"))
        assertTrue(ToolSelection.simpleConversation("bom dia!"))
        assertFalse(ToolSelection.simpleConversation("Olá, abra o WhatsApp e envie uma mensagem"))
    }

    @Test fun fitDefersToolSchemasAndCompactsInputBelowGroqBudget() {
        val instructions = "system rules ".repeat(500)
        val history = buildList {
            repeat(12) {
                add(InputItem.UserText("older user message ".repeat(120)))
                add(InputItem.AssistantText("older answer ".repeat(120)))
                add(InputItem.FunctionOutput("c$it", "tool output ".repeat(200)))
            }
            add(InputItem.UserText("pergunta atual"))
        }
        val tools = (1..40).map { spec("tool_$it") }
        val fitted = TokenEstimator.fit(instructions, history, tools, maxInputTokens = 7_000)

        assertTrue("after=${fitted.after.inputTotal}", fitted.after.inputTotal <= 7_000)
        assertTrue(fitted.before.inputTotal > 7_000)
        assertTrue(fitted.tools.size < tools.size)
        assertTrue(fitted.actions.any { it.startsWith("tool_schema_deferred") })
        assertTrue(fitted.input.last() is InputItem.UserText)
        assertTrue(fitted.instructions.length <= instructions.length)
    }

    @Test fun imageOmissionDoesNotEraseCurrentUserRequest() {
        val history = listOf(
            InputItem.UserText("contexto antigo ".repeat(400)),
            InputItem.UserText("pedido atual importante"),
            InputItem.UserImage("x".repeat(2_000), "image/jpeg"),
        )
        val fitted = TokenEstimator.fit("instruções ".repeat(500), history, (1..20).map { spec("vision_tool_$it") }, maxInputTokens = 2_000)
        assertTrue(fitted.input.filterIsInstance<InputItem.UserText>().any { it.text.contains("pedido atual importante") })
    }

    @Test fun groqWrapperFitsLargeRequestBeforeSending() = runTest {
        TokenBudgetManager.reset()
        var sentInstructions = ""
        var sentInput = emptyList<InputItem>()
        var sentTools = emptyList<ToolSpec>()
        val fake = object : ModelClient {
            override suspend fun next(
                instructions: String,
                input: List<InputItem>,
                tools: List<ToolSpec>,
                onTextDelta: (String) -> Unit,
            ): ModelTurn {
                sentInstructions = instructions
                sentInput = input
                sentTools = tools
                return ModelTurn("ok", emptyList(), Usage(100, 20))
            }
        }
        val client = TokenBudgetManager.wrap(
            "COMPATIBLE/qwen/qwen3.8-27b",
            RateLimits(inputTokensPerMinute = 7_000, totalTokensPerMinute = 7_000, requestsPerMinute = 30, requestsPerDay = 14_400),
            fake,
        )
        val largeInput = listOf(InputItem.UserText("histórico grande ".repeat(1_500)))
        val largeTools = (1..40).map { spec("token_tool_$it", 900) }
        client.next("regras operacionais ".repeat(1_500), largeInput, largeTools)
        val sent = TokenEstimator.estimate(sentInstructions, sentInput, sentTools)
        assertTrue("sent=${sent.inputTotal}", sent.inputTotal <= 6_488)
        TokenBudgetManager.reset()
    }

    @Test fun groqLimiterSharesMinuteAcrossConcurrentAgents() = runTest {
        TokenBudgetManager.reset()
        val calls = mutableListOf<String>()
        val fake = object : ModelClient {
            override suspend fun next(
                instructions: String,
                input: List<InputItem>,
                tools: List<ToolSpec>,
                onTextDelta: (String) -> Unit,
            ): ModelTurn {
                calls += Thread.currentThread().name
                delay(20)
                return ModelTurn("ok", emptyList(), Usage(2_000, 20))
            }
        }
        val limits = RateLimits(inputTokensPerMinute = 7_000, totalTokensPerMinute = 7_000, requestsPerMinute = 30, requestsPerDay = 14_400)
        val client = TokenBudgetManager.wrap("COMPATIBLE/qwen/qwen3", limits, fake)
        val input = listOf(InputItem.UserText("x".repeat(5_500))) // roughly 1.7k estimated input tokens
        var fakeNow = 1_000L
        var advancedMs = 0L
        TokenBudgetManager.nowMs = { fakeNow }
        TokenBudgetManager.sleepMs = { wait -> fakeNow += wait; advancedMs += wait }

        coroutineScope {
            (1..5).map {
                async { client.next("", input, emptyList()) }
            }.awaitAll()
        }
        assertEquals(5, calls.size)
        assertTrue("5 x ~1.7k estimated input must wait for the shared 7000-ITPM minute", advancedMs > 0)
        assertTrue(TokenBudgetManager.panel.value.minuteInput <= 7_000)
        TokenBudgetManager.reset()
    }

    @Test fun conversationalPromptIsSmallEnoughForGroqFreeMinute() {
        val prompt = com.nexusai.agent.AgentPrompt.buildConversational(com.nexusai.agent.Personalization())
        val estimate = TokenEstimator.estimate(prompt, listOf(InputItem.UserText("Olá")), listOf(ToolSelection.searchSpec))
        assertTrue("simple estimate=${estimate.inputTotal}", estimate.inputTotal < 1_000)
    }

    @Test fun impossibleTotalTokenBudgetFailsFastInsteadOfWaiting() = runTest {
        TokenBudgetManager.reset()
        val fake = object : ModelClient {
            override suspend fun next(
                instructions: String,
                input: List<InputItem>,
                tools: List<ToolSpec>,
                onTextDelta: (String) -> Unit,
            ): ModelTurn = ModelTurn("ok", emptyList(), Usage(1, 1))
        }
        val client = TokenBudgetManager.wrap("COMPATIBLE/model", RateLimits(totalTokensPerMinute = 512), fake)
        try {
            client.next("", listOf(InputItem.UserText("oi")), emptyList())
            org.junit.Assert.fail("expected local_invalid_token_budget")
        } catch (e: ModelException) {
            assertEquals("local_invalid_token_budget", e.code)
        }
        TokenBudgetManager.reset()
    }


    @Test fun highReasoningOutputReservationCanRejectTooSmallTotalBudget() = runTest {
        TokenBudgetManager.reset()
        val fake = object : ModelClient {
            override suspend fun next(
                instructions: String,
                input: List<InputItem>,
                tools: List<ToolSpec>,
                onTextDelta: (String) -> Unit,
            ): ModelTurn = ModelTurn("ok", emptyList(), Usage(1, 1))
        }
        val client = TokenBudgetManager.wrap("OPENAI/model", RateLimits(totalTokensPerMinute = 2_000), fake, outputReservationTokens = 3_072)
        val err = runCatching { client.next("", listOf(InputItem.UserText("oi")), emptyList()) }.exceptionOrNull()
        assertTrue(err is ModelException)
        assertEquals("local_invalid_token_budget", (err as ModelException).code)
        TokenBudgetManager.reset()
    }

    @Test fun featureToggleMatchesCapabilityGroups() {
        assertTrue(FeatureToggles.isDisabled("termux_exec", setOf("termux")))
        assertTrue(FeatureToggles.isDisabled("vision_verify", setOf("vision")))
        assertTrue(FeatureToggles.isDisabled("tap", setOf("device")))
        assertFalse(FeatureToggles.isDisabled("finish", setOf("device")))
        assertTrue(FeatureToggles.isDisabled("reasoning_benchmark", setOf("benchmark")))
        assertTrue(FeatureToggles.isDisabled("subagent_delegate_team", setOf("agents")))
        assertTrue(FeatureToggles.isDisabled("subagent_write_file", setOf("agents")))
        assertFalse(FeatureToggles.isDisabled("subagent_delegate_team", setOf("device")))
    }
}

class TokenBudgetContextWindowTest {
    @Test fun modelContextWindowIsEnforcedEvenWithoutMinuteLimits() = kotlinx.coroutines.runBlocking {
        TokenBudgetManager.reset()
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn =
                ModelTurn("ok", emptyList(), Usage(10, 1))
        }
        val wrapped = TokenBudgetManager.wrap("ctx", RateLimits(), client, contextWindowTokens = 1200)
        val huge = "x".repeat(20_000)
        val err = runCatching { wrapped.next("inst", listOf(InputItem.UserText(huge)), emptyList()) {} }.exceptionOrNull()
        org.junit.Assert.assertTrue(err is ModelException)
    }
}

package com.nexusai.model

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FallbackModelClientTest {
    private fun ok(text: String) = object : ModelClient {
        override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
            ModelTurn(text, emptyList(), Usage(1, 1))
    }

    @Test
    fun fallsBackWhenPrimaryFailsBeforeOutput() = runTest {
        val failing = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                throw ModelException(500, "provider down")
            }
        }
        val turn = FallbackModelClient(failing, listOf(ok("fallback answer"))).next("", emptyList(), emptyList())
        assertEquals("fallback answer", turn.text)
    }

    @Test
    fun doesNotFallbackAfterVisibleOutputStarted() = runTest {
        val partial = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                onTextDelta("partial")
                throw ModelException(null, "stream broke", afterOutput = true)
            }
        }
        assertThrows(ModelException::class.java) {
            kotlinx.coroutines.runBlocking {
                FallbackModelClient(partial, listOf(ok("must not duplicate"))).next("", emptyList(), emptyList())
            }
        }
    }

    @Test
    fun fallbackCallbackReceivesProviderTransitionEvidence() = runTest {
        val failing = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                throw ModelException(429, "rate limited")
            }
        }
        val transitions = mutableListOf<Triple<String, String, String>>()
        val turn = FallbackModelClient(
            failing,
            listOf(ok("fallback answer")),
            listOf("GEMINI/gemini", "CLAUDE/claude"),
        ) { from, to, reason -> transitions += Triple(from, to, reason) }.next("", emptyList(), emptyList())
        assertEquals("fallback answer", turn.text)
        assertEquals(listOf(Triple("GEMINI/gemini", "CLAUDE/claude", "rate limited")), transitions)
    }
}

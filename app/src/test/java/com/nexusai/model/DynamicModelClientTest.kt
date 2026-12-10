package com.nexusai.model

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicModelClientTest {
    private class NamedClient(private val text: String) : ModelClient {
        override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn =
            ModelTurn(text, emptyList(), Usage(1, 1))
    }

    @Test
    fun resolverCanChangeProviderMidTaskAndRecordsEvidence() = runTest {
        var label = "OPENAI/gpt-a"
        val transitions = mutableListOf<Pair<String, String>>()
        var seenContinuity = false
        val dynamic = DynamicModelClient(
            resolve = { DynamicModelClient.Resolved(object : ModelClient {
                override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                    if (input.filterIsInstance<InputItem.DeveloperText>().any { it.text.contains("continuity handoff") }) seenContinuity = true
                    return ModelTurn(label.substringAfter('/'), emptyList(), Usage(1, 1))
                }
            }, label) },
            onSwitch = { from, to -> transitions += from to to },
            continuityState = { _, _ -> "objective and completed tool evidence" },
        )
        val first = dynamic.next("i", emptyList(), emptyList())
        label = "GEMINI/gemini-b"
        val second = dynamic.next("i", emptyList(), emptyList())
        assertEquals("gpt-a", first.text)
        assertEquals("gemini-b", second.text)
        assertEquals(listOf("OPENAI/gpt-a" to "GEMINI/gemini-b"), transitions)
        assertEquals("GEMINI/gemini-b", dynamic.currentLabel)
        assertTrue(seenContinuity)
    }


    @Test
    fun cacheKeyChangeCreatesFreshDelegateEvenWhenLabelIsUnchanged() = runTest {
        var cacheKey = "endpoint-a/key-a"
        var builds = 0
        val dynamic = DynamicModelClient({
            builds++
            DynamicModelClient.Resolved(NamedClient("build$builds"), "COMPATIBLE/same-model", cacheKey)
        })
        assertEquals("build1", dynamic.next("i", emptyList(), emptyList()).text)
        assertEquals("build1", dynamic.next("i", emptyList(), emptyList()).text)
        cacheKey = "endpoint-b/key-a"
        assertEquals("build3", dynamic.next("i", emptyList(), emptyList()).text)
        assertEquals(3, builds)
    }

    @Test
    fun unchangedProviderDoesNotCreateTransitionNoise() = runTest {
        val transitions = mutableListOf<Pair<String, String>>()
        val dynamic = DynamicModelClient({ DynamicModelClient.Resolved(NamedClient("ok"), "CLAUDE/c") }, { f, t -> transitions += f to t })
        dynamic.next("i", emptyList(), emptyList())
        dynamic.next("i", emptyList(), emptyList())
        assertTrue(transitions.isEmpty())
    }
}

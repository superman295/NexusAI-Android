package com.phoneuse.model

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelBenchmarkerTest {
    @Test
    fun measuresSuccessAndFailureWithoutClaimingQuality() = runTest {
        val okClient = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn("benchmark-ok", emptyList(), Usage(5, 2))
        }
        val badClient = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn =
                throw ModelException(503, "offline")
        }
        val result = ModelBenchmarker.run(listOf("ok-model" to okClient, "bad-model" to badClient))
        assertTrue(result.contains("OK | ok-model"))
        assertTrue(result.contains("FAIL | bad-model"))
        assertTrue(result.contains("not an intelligence"))
    }
}

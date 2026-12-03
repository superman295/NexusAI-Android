package com.nexusai.model

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelBenchmarkerTest {
    @Test fun reasoningBenchmarkTasksCoverRequiredDomains() {
        val ids = ModelBenchmarker.REASONING_TASKS.map { it.id }
        assertTrue("javascript" in ids)
        assertTrue("cpp" in ids)
        assertTrue("problem_solving" in ids)
        assertTrue("minecraft_bedrock" in ids)
    }

    @Test fun validatorsRejectEmptyOrUnrelatedOutput() {
        ModelBenchmarker.REASONING_TASKS.forEach { task ->
            assertFalse(task.id + " accepted empty output", task.validator(""))
            assertFalse(task.id + " accepted unrelated output", task.validator("hello world"))
        }
    }

    @Test fun minecraftValidatorRequiresRealLeviLauncherPreloaderSignals() {
        val task = ModelBenchmarker.REASONING_TASKS.first { it.id == "minecraft_bedrock" }
        assertTrue(task.validator("LeviLauncher loads the ARM64 native library through Preloader SDK; the hook resolves symbols safely."))
        assertFalse(task.validator("A Minecraft mod with a hook"))
    }
    @Test fun reasoningBenchmarkRunsRealClientCallsAndReportsLatencyTokens() = runTest {
        var calls = 0
        val client = object : ModelClient {
            override suspend fun next(
                instructions: String,
                input: List<InputItem>,
                tools: List<ToolSpec>,
                onTextDelta: (String) -> Unit,
            ): ModelTurn {
                calls++
                val prompt = (input.last() as InputItem.UserText).text
                val output = when {
                    "sumPrimesBelow" in prompt -> "function sumPrimesBelow(n){}; console.log(77)"
                    "C++17" in prompt -> "#include <iostream> int main(){ std::cout << 88; }"
                    "ANSWER:" in prompt -> "The best schedule pairs the 4h and 5h modules. ANSWER: 9"
                    else -> "LeviLauncher with Preloader SDK on ARM64 uses a checked native hook."
                }
                return ModelTurn(output, emptyList(), Usage(10, 5), responseModel = "fake-model")
            }
        }
        val report = ModelBenchmarker.runReasoningBenchmark(listOf("low"), { listOf("fake/model/low" to client) }, maxCandidates = 1)
        assertTrue(calls == 4)
        assertTrue(report.contains("reasoning_benchmark"))
        assertTrue(report.contains("javascript"))
        assertTrue(report.contains("minecraft_bedrock"))
        assertTrue(report.contains("PASS"))
        assertFalse(report.contains("static validation failed"))
    }

}

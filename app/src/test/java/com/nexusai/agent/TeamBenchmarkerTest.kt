package com.nexusai.agent

import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.multiagent.MultiAgentCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TeamBenchmarkerTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun comparesSingleAndTeamWithDeterministicScore() = runBlocking {
        val coordinator = MultiAgentCoordinator(tmp.newFile("agents.json"))
        val memory = ScopedMemoryStore(tmp.newFile("memory.json"))
        var now = 1_000L
        val output = TeamBenchmarker(coordinator, memory).run(
            task = "Fix the sample project and report test evidence",
            requiredKeywords = listOf("tests passed", "evidence"),
            maxAgents = 2,
            executor = { requests ->
                when {
                    requests.any { it.title.contains("Benchmark single") } -> "work done but no verification"
                    requests.any { it.title == "Post-correction verification" } -> "VERDICT: PASS tests passed with evidence"
                    else -> "team evidence gathered"
                }
            },
            conventional = {
                TeamBenchmarker.ConventionalRun("direct answer with partial evidence", inputTokens = 120, outputTokens = 40)
            },
            now = { now.also { now += 25 } },
        )
        assertTrue(output, output.contains("enhanced_single:supervisor"))
        assertTrue(output, output.contains("collective_team"))
        assertTrue(output, output.contains("winner_quality="))
        assertTrue(output, output.contains("input_tokens"))
        assertTrue(output, output.contains("conventional_direct_model"))
    }
}

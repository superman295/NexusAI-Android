package com.phoneuse.agent

import com.phoneuse.memory.MemoryScope
import com.phoneuse.memory.ScopedMemoryStore
import com.phoneuse.multiagent.AgentRole
import com.phoneuse.multiagent.MultiAgentCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CollectiveOrchestratorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun stack(): Pair<CollectiveOrchestrator, ScopedMemoryStore> {
        val coordinator = MultiAgentCoordinator(tmp.newFile("agents.json"))
        val memory = ScopedMemoryStore(tmp.newFile("memory.json"))
        return CollectiveOrchestrator(coordinator, memory) to memory
    }

    @Test fun complexitySelectsRelevantEnabledAgentsWithinCap() = runBlocking {
        val (orchestrator, _) = stack()
        val plan = orchestrator.plan("Implement and compile the Kotlin Android project, fix errors, test it, and review the architecture")
        assertTrue(plan.complexity >= 5)
        assertTrue(plan.agents.any { it.role == AgentRole.PROGRAMMER })
        assertTrue(plan.agents.size <= 4)
    }

    @Test fun collectiveRunReviewsCorrectsVerifiesAndPersistsStrategy() = runBlocking {
        val (orchestrator, memory) = stack()
        val calls = mutableListOf<String>()
        val output = orchestrator.orchestrate(
            objective = "Implement the project fix, compile it, run tests, and correct any failures",
            executor = { requests ->
                calls += requests.joinToString("|") { it.title }
                when {
                    requests.any { it.title == "Independent collective review" } -> "VERDICT: NEEDS_CORRECTION\nMissing real test evidence."
                    requests.any { it.title == "Autocorrection round" } -> "Investigated cause and corrected the implementation; evidence: compile output ok."
                    requests.any { it.title == "Post-correction verification" } -> "VERDICT: PASS\nTests passed."
                    else -> "specialist work completed with tool evidence"
                }
            },
        )
        assertTrue(output.contains("# Independent review"))
        assertTrue(output.contains("# Autocorrection"))
        assertTrue(output.contains("VERDICT: PASS"))
        val entries = memory.load()
        assertTrue(entries.any { it.scope == MemoryScope.EPISODIC })
        assertTrue(entries.any { it.scope == MemoryScope.PROCEDURAL })
        assertTrue(calls.any { it.contains("Independent collective review") })
    }

    @Test fun simpleObjectiveStaysSingleAgentToReduceCost() = runBlocking {
        val (orchestrator, _) = stack()
        val plan = orchestrator.plan("Olá")
        assertEquals(1, plan.agents.size)
        assertEquals(AgentRole.SUPERVISOR, plan.agents.single().role)
    }
}

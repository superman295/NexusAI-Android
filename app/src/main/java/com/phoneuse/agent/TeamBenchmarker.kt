package com.phoneuse.agent

import com.phoneuse.memory.ScopedMemoryStore
import com.phoneuse.multiagent.AgentRole
import com.phoneuse.multiagent.MultiAgentCoordinator

/** Bounded, explicit comparison of one specialist versus the collective team on the same user-supplied real task. */
class TeamBenchmarker(
    private val coordinator: MultiAgentCoordinator,
    private val memory: ScopedMemoryStore,
) {
    suspend fun run(
        task: String,
        requiredKeywords: List<String>,
        maxAgents: Int,
        executor: suspend (List<SpecialistAgentExecutor.Request>) -> String,
        now: () -> Long = System::currentTimeMillis,
    ): String {
        val clean = task.trim().take(4_000)
        require(clean.isNotEmpty()) { "benchmark task is required" }
        val cfg = coordinator.load()
        val single = cfg.profiles.firstOrNull { it.enabled && it.role == AgentRole.SUPERVISOR }
            ?: cfg.profiles.firstOrNull { it.enabled }
            ?: error("no enabled agents")

        suspend fun tokenTotal() = coordinator.load().profiles.sumOf { it.tokensUsedTotal }

        val beforeSingleTokens = tokenTotal()
        val singleStart = now()
        val singleOut = executor(listOf(SpecialistAgentExecutor.Request(single.id, "Benchmark single-agent run", clean)))
        val singleMs = (now() - singleStart).coerceAtLeast(1)
        val singleTokens = (tokenTotal() - beforeSingleTokens).coerceAtLeast(0)

        val beforeTeamTokens = tokenTotal()
        val teamStart = now()
        val teamOut = CollectiveOrchestrator(coordinator, memory).orchestrate(
            objective = clean,
            executor = executor,
            maxAgents = maxAgents,
            verify = true,
            autoCorrect = true,
        )
        val teamMs = (now() - teamStart).coerceAtLeast(1)
        val teamTokens = (tokenTotal() - beforeTeamTokens).coerceAtLeast(0)

        val singleScore = quality(singleOut, requiredKeywords)
        val teamScore = quality(teamOut, requiredKeywords)
        return buildString {
            append("agent_team_benchmark: same user-supplied task, deterministic keyword/evidence scoring. Scores are comparative evidence, not a universal intelligence measure.\n")
            append("mode | quality% | latency_ms | tokens_delta | output_chars\n")
            append("single:${single.id} | ").append(singleScore).append(" | ").append(singleMs).append(" | ").append(singleTokens).append(" | ").append(singleOut.length).append('\n')
            append("collective_team | ").append(teamScore).append(" | ").append(teamMs).append(" | ").append(teamTokens).append(" | ").append(teamOut.length).append('\n')
            append("winner_quality=").append(if (teamScore == singleScore) "tie" else if (teamScore > singleScore) "collective_team" else "single").append('\n')
            append("winner_speed=").append(if (teamMs == singleMs) "tie" else if (teamMs < singleMs) "collective_team" else "single").append('\n')
            append("required_keywords=").append(requiredKeywords.joinToString()).ifBlank { "none" }
            append("\n\n# Single output digest\n").append(singleOut.take(1000))
            append("\n\n# Team output digest\n").append(teamOut.take(1500))
        }
    }

    private fun quality(output: String, requiredKeywords: List<String>): Int {
        val lower = output.lowercase()
        val required = requiredKeywords.map { it.lowercase() }.filter { it.isNotBlank() }.distinct()
        val keywordScore = if (required.isEmpty()) 70 else required.count { it in lower } * 70 / required.size
        var evidence = 0
        if (Regex("pass|passed|verified|verificado|exit 0|tests? passed|build.*success").containsMatchIn(lower)) evidence += 20
        if (Regex("error|erro|failed|falha|blocked|limitation").containsMatchIn(lower)) evidence += 10 // honest blocker reporting is better than silence
        return (keywordScore + evidence).coerceIn(0, 100)
    }
}

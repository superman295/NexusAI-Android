package com.nexusai.agent

import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.multiagent.AgentRole
import com.nexusai.multiagent.MultiAgentCoordinator

/** Bounded, explicit comparison of one specialist versus the collective team on the same user-supplied real task. */
class TeamBenchmarker(
    private val coordinator: MultiAgentCoordinator,
    private val memory: ScopedMemoryStore,
) {
    data class ConventionalRun(
        val output: String,
        val inputTokens: Int = 0,
        val outputTokens: Int = 0,
    )

    suspend fun run(
        task: String,
        requiredKeywords: List<String>,
        maxAgents: Int,
        executor: suspend (List<SpecialistAgentExecutor.Request>) -> String,
        conventional: suspend (String) -> ConventionalRun,
        now: () -> Long = System::currentTimeMillis,
    ): String {
        val clean = task.trim().take(4_000)
        require(clean.isNotEmpty()) { "benchmark task is required" }
        val cfg = coordinator.load()
        val single = cfg.profiles.firstOrNull { it.enabled && it.role == AgentRole.SUPERVISOR }
            ?: cfg.profiles.firstOrNull { it.enabled }
            ?: error("no enabled agents")

        suspend fun tokenTotal() = coordinator.load().profiles.sumOf { it.tokensUsedTotal }


        val conventionalStart = now()
        val conventionalRun = runCatching { conventional(clean) }.getOrElse {
            ConventionalRun("ERROR: conventional baseline failed: ${it.message}")
        }
        val conventionalMs = (now() - conventionalStart).coerceAtLeast(1)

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

        val conventionalScore = quality(conventionalRun.output, requiredKeywords)
        val singleScore = quality(singleOut, requiredKeywords)
        val teamScore = quality(teamOut, requiredKeywords)
        return buildString {
            append("agent_team_benchmark: same user-supplied task and same configured model family, deterministic keyword/evidence scoring. Scores are comparative evidence, not a universal intelligence measure. Conventional baseline uses one direct model request with no tools, memory, index, review or retries.\n")
            append("mode | quality% | latency_ms | input_tokens | output_tokens | output_chars | errors_visible\n")
            append("conventional_direct_model | ").append(conventionalScore).append(" | ").append(conventionalMs).append(" | ").append(conventionalRun.inputTokens).append(" | ").append(conventionalRun.outputTokens).append(" | ").append(conventionalRun.output.length).append(" | ").append(errorCount(conventionalRun.output)).append('\n')
            append("enhanced_single:${single.id} | ").append(singleScore).append(" | ").append(singleMs).append(" | ").append(singleTokens).append(" | unknown-mixed | ").append(singleOut.length).append(" | ").append(errorCount(singleOut)).append('\n')
            append("collective_team | ").append(teamScore).append(" | ").append(teamMs).append(" | ").append(teamTokens).append(" | unknown-mixed | ").append(teamOut.length).append(" | ").append(errorCount(teamOut)).append('\n')
            val modes = listOf("conventional" to conventionalScore, "single" to singleScore, "team" to teamScore)
            append("winner_quality=").append(modes.maxByOrNull { it.second }?.first ?: "unknown").append(if (modes.distinctBy { it.second }.size == 1) " (tie)" else "").append('\n')
            append("winner_speed=").append(listOf("conventional" to conventionalMs, "single" to singleMs, "team" to teamMs).minByOrNull { it.second }?.first ?: "unknown").append('\n')
            append("cost_note=specialist input/output split and USD are not exact when provider rates are unset; configure per-agent rates for cost decisions.\n")
            append("required_keywords=").append(requiredKeywords.joinToString()).ifBlank { "none" }
            append("\n\n# Conventional digest\n").append(conventionalRun.output.take(800))
            append("\n\n# Single output digest\n").append(singleOut.take(1000))
            append("\n\n# Team output digest\n").append(teamOut.take(1500))
        }
    }

    private fun errorCount(output: String): Int = Regex("(?i)\b(error|failed|failure|exception|erro|falha)\b").findAll(output).count().coerceAtMost(99)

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

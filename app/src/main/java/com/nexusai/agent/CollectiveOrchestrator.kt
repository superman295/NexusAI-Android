package com.nexusai.agent

import com.nexusai.memory.MemoryScope
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.multiagent.AgentProfile
import com.nexusai.multiagent.AgentRole
import com.nexusai.multiagent.MultiAgentCoordinator

/**
 * Bounded collective orchestration for complex tasks. It is deliberately deterministic about budgets and rounds:
 * specialists execute real model calls through the existing executor, share evidence through scoped memory, receive
 * independent review, and get at most one correction round instead of looping indefinitely.
 */
class CollectiveOrchestrator(
    private val coordinator: MultiAgentCoordinator,
    private val memory: ScopedMemoryStore,
) {
    data class Plan(
        val complexity: Int,
        val agents: List<AgentProfile>,
        val reason: String,
    )

    suspend fun plan(objective: String, maxAgents: Int = 0): Plan {
        val cfg = coordinator.load()
        val enabled = cfg.profiles.filter { it.enabled }
        val complexity = complexity(objective)
        val configuredCap = if (cfg.singleAgentMode) 1 else cfg.maxConcurrentAgents.coerceIn(1, 3)
        val cap = (if (maxAgents > 0) maxAgents else when {
            complexity >= 8 -> 3
            complexity >= 5 -> 3
            complexity >= 3 -> 2
            else -> 1
        }).coerceIn(1, configuredCap)
        val selected = selectAgents(objective, enabled, complexity, cap)
        val reason = "complexity=$complexity cap=$cap selected=${selected.joinToString { it.id }}"
        return Plan(complexity, selected, reason)
    }

    suspend fun orchestrate(
        objective: String,
        executor: suspend (List<SpecialistAgentExecutor.Request>) -> String,
        maxAgents: Int = 0,
        verify: Boolean = true,
        autoCorrect: Boolean = true,
    ): String {
        val cleanObjective = objective.trim().take(8_000)
        require(cleanObjective.isNotEmpty()) { "objective is required" }
        val plan = plan(cleanObjective, maxAgents)
        val context = memory.retrieveRelevant(cleanObjective, maxResults = 5, maxChars = 2_500)
            .joinToString("\n") { "- [${it.scope}] ${it.title}: ${it.content.take(350)}" }
            .ifBlank { "No relevant collective memory." }

        val initialRequests = plan.agents.map { profile ->
            SpecialistAgentExecutor.Request(
                agentId = profile.id,
                title = titleFor(profile.role, cleanObjective),
                prompt = promptFor(profile, cleanObjective, context),
                complexity = plan.complexity,
            )
        }
        val initial = executor(initialRequests)
        memory.save(
            MemoryScope.EPISODIC,
            "Collective execution: ${cleanObjective.take(80)}",
            "Plan ${plan.reason}\n${initial.take(1200)}",
            tags = listOf("collective", "orchestration", "evidence"),
        )

        var review = ""
        var correction = ""
        var verification = ""
        var corrected = false
        if (verify && plan.complexity >= 3 && hasAgent(AgentRole.REVIEWER)) {
            review = executor(listOf(
                SpecialistAgentExecutor.Request(
                    agentId = agentId(AgentRole.REVIEWER),
                    title = "Independent collective review",
                    prompt = "Independently review the collective work below. Begin exactly with VERDICT: PASS or VERDICT: NEEDS_CORRECTION. Then list concrete defects, missing evidence, security issues, or incorrect claims.\n\nObjective:\n$cleanObjective\n\nWork evidence:\n$initial",
                ),
            ))
        }

        if (autoCorrect && needsCorrection(review)) {
            corrected = true
            val correctorRole = if (isCodingTask(cleanObjective)) AgentRole.PROGRAMMER else AgentRole.EXECUTOR
            if (hasAgent(correctorRole)) {
                correction = executor(listOf(
                    SpecialistAgentExecutor.Request(
                        agentId = agentId(correctorRole),
                        title = "Autocorrection round",
                        prompt = "Correct the concrete problems identified by the independent reviewer. Investigate causes before changing anything, use real tools where needed, and report exactly what evidence verifies the correction. Do not claim success without evidence.\n\nObjective:\n$cleanObjective\n\nOriginal work:\n$initial\n\nReview:\n$review",
                    ),
                ))
            }
            if (hasAgent(AgentRole.TESTER)) {
                verification = executor(listOf(
                    SpecialistAgentExecutor.Request(
                        agentId = agentId(AgentRole.TESTER),
                        title = "Post-correction verification",
                        prompt = "Independently verify whether the correction resolves the review findings. Prefer real tests, builds, exact output checks, or reproducible evidence. Begin with VERDICT: PASS or VERDICT: FAIL.\n\nObjective:\n$cleanObjective\n\nReview:\n$review\n\nCorrection:\n$correction",
                    ),
                ))
            }
        }

        val synthesis = if (hasAgent(AgentRole.SUPERVISOR) && plan.complexity >= 5) {
            executor(listOf(
                SpecialistAgentExecutor.Request(
                    agentId = agentId(AgentRole.SUPERVISOR),
                    title = "Collective synthesis",
                    prompt = "Synthesize the final answer from the evidence. Separate verified facts from assumptions, include remaining blockers, and do not repeat unverified claims.\n\nObjective:\n$cleanObjective\n\nInitial work:\n$initial\n\nReview:\n$review\n\nCorrection:\n$correction\n\nVerification:\n$verification",
                ),
            ))
        } else {
            ""
        }

        val outcome = buildString {
            append("collective_orchestration: ").append(plan.reason).append('\n')
            append("\n# Initial specialist work\n").append(initial)
            if (review.isNotBlank()) append("\n\n# Independent review\n").append(review)
            if (correction.isNotBlank()) append("\n\n# Autocorrection\n").append(correction)
            if (verification.isNotBlank()) append("\n\n# Verification\n").append(verification)
            if (synthesis.isNotBlank()) append("\n\n# Supervisor synthesis\n").append(synthesis)
        }.trim()

        val failed = outcome.contains("VERDICT: FAIL") || outcome.contains("[FAILED]")
        memory.save(
            if (failed) MemoryScope.SOLVED_ISSUE else MemoryScope.PROCEDURAL,
            (if (failed) "Collective failure pattern" else "Collective successful strategy") + ": " + cleanObjective.take(70),
            "Objective: ${cleanObjective.take(250)}\nPlan: ${plan.reason}\nCorrected=$corrected\nOutcome digest:\n${outcome.take(1200)}",
            tags = listOf("collective", if (failed) "error" else "strategy"),
        )
        return outcome
    }

    private suspend fun hasAgent(role: AgentRole): Boolean =
        coordinator.load().profiles.any { it.role == role && it.enabled }

    private suspend fun agentId(role: AgentRole): String =
        coordinator.load().profiles.first { it.role == role && it.enabled }.id

    private fun selectAgents(objective: String, enabled: List<AgentProfile>, complexity: Int, cap: Int): List<AgentProfile> {
        fun first(role: AgentRole) = enabled.firstOrNull { it.role == role }
        val out = LinkedHashSet<AgentProfile>()
        val coding = isCodingTask(objective)
        val research = Regex("research|pesquis|document|documentação|compare|analis|investig").containsMatchIn(objective.lowercase())
        val visual = Regex("screen|tela|android|app|aplicativo|clique|tap|visual").containsMatchIn(objective.lowercase())
        val execution = Regex("termux|ssh|command|comando|build|test|teste|github|workflow|arquivo|file").containsMatchIn(objective.lowercase())
        val javascript = Regex("""javascript|typescript|node\.js|nodejs|npm|eslint|react|react native""").containsMatchIn(objective.lowercase())
        val cpp = Regex("""c\+\+|\bcpp\b|\bclang\b|cmake|android ndk|\babi\b|\.so\b|native mod|levi|preloader""").containsMatchIn(objective.lowercase())

        if (complexity < 3) first(AgentRole.SUPERVISOR)?.let { out += it }
        if (javascript) first(AgentRole.JAVASCRIPT_SPECIALIST)?.let { out += it }
        if (cpp) first(AgentRole.CPP_SPECIALIST)?.let { out += it }
        if (coding && !javascript && !cpp) first(AgentRole.PROGRAMMER)?.let { out += it }
        if (research || complexity >= 5) first(AgentRole.RESEARCHER)?.let { out += it }
        if (execution || coding) first(AgentRole.EXECUTOR)?.let { out += it }
        if (visual) first(AgentRole.ANDROID_SPECIALIST)?.let { out += it }
        if (complexity >= 5) first(AgentRole.TESTER)?.let { out += it }
        if (out.isEmpty()) first(AgentRole.SUPERVISOR)?.let { out += it }
        val chosen = out.toList().take(cap)
        return if (chosen.isEmpty()) enabled.take(1) else chosen
    }

    private fun complexity(objective: String): Int {
        val q = objective.lowercase()
        var score = 1 + q.length / 500
        val hardWords = listOf("implement", "integrate", "corrig", "correction", "debug", "build", "test", "multiagent", "architecture", "refactor", "project", "projeto", "autonomous", "autônom")
        score += hardWords.count { it in q }
        score += Regex("[,;]|\\band\\b|\\be\\b").findAll(q).count().coerceAtMost(3)
        return score.coerceIn(1, 10)
    }

    private fun isCodingTask(objective: String): Boolean =
        Regex("code|código|program|implement|kotlin|python|javascript|typescript|android|compile|build|bug|erro|projeto|project").containsMatchIn(objective.lowercase())

    private fun titleFor(role: AgentRole, objective: String): String = when (role) {
        AgentRole.SUPERVISOR -> "Plan and supervise"
        AgentRole.PROGRAMMER -> "Implement or inspect code"
        AgentRole.RESEARCHER -> "Research relevant facts"
        AgentRole.REVIEWER -> "Review solution"
        AgentRole.TESTER -> "Test and verify"
        AgentRole.EXECUTOR -> "Execute operational steps"
        AgentRole.JAVASCRIPT_SPECIALIST -> "Implement or inspect JavaScript/TypeScript"
        AgentRole.CPP_SPECIALIST -> "Implement or inspect C/C++ native code"
        AgentRole.ANDROID_SPECIALIST -> "Inspect Android/UI path"
    } + ": " + objective.take(42)

    private fun promptFor(profile: AgentProfile, objective: String, context: String): String =
        "Role: ${profile.role.displayName}. Work on your part of the shared objective below. Use real tools when needed, report concrete evidence, and explicitly state uncertainty or blockers. Relevant collective memory:\n$context\n\nShared objective:\n$objective"

    private fun needsCorrection(review: String): Boolean {
        if (review.isBlank()) return false
        val head = review.take(500).uppercase()
        return "NEEDS_CORRECTION" in head || "VERDICT: FAIL" in head || ("VERDICT: PASS" !in head && Regex("error|erro|missing|falta|incorrect|incorreto|security|segurança").containsMatchIn(head))
    }
}

package com.nexusai.app

/** Autonomy depth orthogonal to intelligence mode: a user can combine e.g. Programmer Expert + Agent Expert. */
enum class AgentOperationLevel { CHAT, AGENT, AGENT_EXPERT, PERSISTENT }

data class AgentOperationPolicy(
    val instructions: String,
    val maxStepsDelta: Int,
    val minimumEffort: ReasoningEffort?,
)

object AgentOperationLevels {
    fun policy(level: AgentOperationLevel): AgentOperationPolicy = when (level) {
        AgentOperationLevel.CHAT -> AgentOperationPolicy(
            "Operation level CHAT: prioritize the conversation itself. Use tools only when needed for the user's actual request; avoid autonomous expansion.",
            maxStepsDelta = -70,
            minimumEffort = null,
        )
        AgentOperationLevel.AGENT -> AgentOperationPolicy(
            "Operation level AGENT: plan, use relevant tools, execute the authorized task and verify the outcome proportionally to risk.",
            maxStepsDelta = 0,
            minimumEffort = null,
        )
        AgentOperationLevel.AGENT_EXPERT -> AgentOperationPolicy(
            "Operation level AGENT EXPERT: use deeper planning, research/retrieval, objective verification, bounded self-correction and explicit evidence before completion. Investigate causes instead of repeating the same failing action.",
            maxStepsDelta = 70,
            minimumEffort = ReasoningEffort.MEDIUM,
        )
        AgentOperationLevel.PERSISTENT -> AgentOperationPolicy(
            "Operation level PERSISTENT: preserve continuity through durable objectives, checkpoints, scoped memory and background tasks. Do not depend on this conversation remaining open. Use event/schedule-driven activation rather than idle model polling.",
            maxStepsDelta = 35,
            minimumEffort = null,
        )
    }

    fun maxEffort(a: ReasoningEffort, b: ReasoningEffort): ReasoningEffort =
        if (a.ordinal >= b.ordinal) a else b
}

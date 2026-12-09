package com.nexusai.app

/** Builds non-overlapping role assignments for bounded supervised subagents; the main agent remains the only side-effecting actor. */
object SubagentOrchestrator {
    data class Assignment(val role: String, val task: String)

    fun assignments(objective: String, includeExecutor: Boolean = true): List<Assignment> {
        val clean = objective.trim().take(2_500)
        require(clean.isNotBlank()) { "objective required" }
        val list = mutableListOf(
            Assignment(
                "planner",
                "Coordinate only the plan for this objective; do not implement or repeat review work. Objective:\n$clean\n\nReturn: ordered phases, dependencies, risks, stop conditions, and exactly what evidence the executor/auditor must produce.",
            ),
            Assignment(
                "auditor",
                "Independently audit the objective before implementation; do not produce a general plan or implementation. Objective:\n$clean\n\nReturn: test matrix, regression risks, security/permission concerns, verification commands, and concrete acceptance evidence that must not be fabricated.",
            ),
        )
        if (includeExecutor) {
            list.add(
                1,
                Assignment(
                    "executor",
                    "Analyze implementation execution only; do not duplicate planning or auditing. Objective:\n$clean\n\nReturn: concrete file-level implementation sequence, likely edit points, dependency/setup commands, and patch-oriented details. You are read-only: the supervising NEXUS agent performs actual writes and commands.",
                ),
            )
        }
        return list
    }

    fun normalizedTask(task: String): String = task.lowercase().replace(Regex("\\s+"), " ").trim().take(500)
}

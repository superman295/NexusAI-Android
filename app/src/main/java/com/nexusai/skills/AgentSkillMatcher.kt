package com.nexusai.skills

/** Deterministic task-to-skill matching; installed skill bodies stay unloaded until one is actually relevant. */
object AgentSkillMatcher {
    data class Match(val skill: InstalledAgentSkill, val score: Int)

    fun recommend(skills: List<InstalledAgentSkill>, task: String, maxResults: Int = 3): List<Match> {
        val tokens = tokenize(task)
        if (tokens.isEmpty()) return emptyList()
        return skills.filter { it.enabled }.mapNotNull { skill ->
            val m = skill.manifest
            var score = 0
            val idParts = tokenize(m.id.replace('-', ' ') + " " + m.name)
            for (token in tokens) {
                if (token in idParts) score += 10
                if (m.tags.any { it == token || it.contains(token) || token.contains(it) }) score += 12
                if (m.id.contains(token) || m.name.lowercase().contains(token)) score += 6
                if (m.description.lowercase().contains(token)) score += 2
                if (m.dependencies.any { it.contains(token) }) score += 3
            }
            if (score > 0) Match(skill, score) else null
        }.sortedWith(compareByDescending<Match> { it.score }.thenBy { it.skill.manifest.id }).take(maxResults.coerceIn(1, 10))
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}_+.#-]+"))
            .map { it.trim('-', '_', '.') }
            .filter { it.length >= 3 }
            .toSet()
}

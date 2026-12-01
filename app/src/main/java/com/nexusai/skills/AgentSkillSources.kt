package com.nexusai.skills

data class SkillDownloadTarget(val url: String, val preferredSkillDir: String = "")

object AgentSkillSources {
    /** Accepts raw HTTPS files/zips plus direct GitHub repo or tree URLs. */
    fun resolve(input: String): SkillDownloadTarget {
        val trimmed = input.trim().removeSuffix("/")
        val m = Regex("^https://github\\.com/([^/]+)/([^/]+)(?:/tree/([^/]+)(?:/(.*))?)?/?$").find(trimmed)
            ?: return SkillDownloadTarget(trimmed)
        val owner = m.groupValues[1]
        val repo = m.groupValues[2].removeSuffix(".git")
        val branch = m.groupValues.getOrNull(3).orEmpty().ifBlank { "main" }
        val path = m.groupValues.getOrNull(4).orEmpty().trim('/')
        if (path.endsWith("SKILL.md")) {
            return SkillDownloadTarget("https://raw.githubusercontent.com/$owner/$repo/$branch/$path", path.substringBeforeLast('/'))
        }
        if (path.isNotBlank()) {
            // A tree URL identifies a concrete skill folder. Prefer its raw SKILL.md over downloading a
            // potentially very large monorepo zip that would exceed the installer safety cap.
            return SkillDownloadTarget("https://raw.githubusercontent.com/$owner/$repo/$branch/$path/SKILL.md", path)
        }
        return SkillDownloadTarget("https://codeload.github.com/$owner/$repo/zip/refs/heads/$branch", path)
    }
}

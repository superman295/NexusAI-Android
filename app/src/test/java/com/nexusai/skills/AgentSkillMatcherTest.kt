package com.nexusai.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentSkillMatcherTest {
    private fun skill(id: String, tags: List<String>, description: String = "") = InstalledAgentSkill(
        AgentSkillManifest(id = id, name = id.replace('-', ' '), description = description, tags = tags, dependencies = listOf("ffmpeg")),
    )

    @Test
    fun tagsAndDependenciesRankRelevantSkill() {
        val video = skill("ffmpeg-video", listOf("video", "mp4", "ffmpeg"))
        val python = skill("python-tests", listOf("python", "pytest"))
        val matches = AgentSkillMatcher.recommend(listOf(python, video), "render an mp4 video with ffmpeg")
        assertEquals("ffmpeg-video", matches.first().skill.manifest.id)
        assertTrue(matches.first().score > matches.getOrNull(1)?.score ?: -1)
    }

    @Test
    fun disabledSkillsAreNotAutoActivated() {
        val video = skill("ffmpeg-video", listOf("video")).copy(enabled = false)
        assertTrue(AgentSkillMatcher.recommend(listOf(video), "video").isEmpty())
    }
}

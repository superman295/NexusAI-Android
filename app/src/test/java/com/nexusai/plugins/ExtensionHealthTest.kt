package com.nexusai.plugins

import com.nexusai.skills.AgentSkillManifest
import com.nexusai.skills.InstalledAgentSkill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionHealthTest {
    @Test
    fun detectsMissingDependenciesAndRemoteRecommendations() {
        val skill = InstalledAgentSkill(
            manifest = AgentSkillManifest(
                id = "video",
                name = "Video",
                description = "video workflows",
                dependencies = listOf("ffmpeg", "python"),
                remoteRecommended = true,
            ),
            files = emptyList(),
            enabled = true,
        )
        val report = ExtensionHealth.analyze(emptyList(), listOf(skill), setOf("ffmpeg"))
        assertEquals(listOf("python"), report.missingDependencies["video"])
        assertEquals(listOf("video"), report.remoteRecommended)
        assertTrue(report.dependencyProbeAvailable)
    }

    @Test
    fun exposesNoCollisionWhenToolOwnersAreDistinct() {
        val report = ExtensionHealth.analyze(emptyList(), emptyList(), emptySet())
        assertTrue(report.toolNameCollisions.isEmpty())
        assertTrue(report.render().isNotBlank())
    }
}

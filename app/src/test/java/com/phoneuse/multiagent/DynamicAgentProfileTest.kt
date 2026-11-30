package com.phoneuse.multiagent

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DynamicAgentProfileTest {
    @Test
    fun addsValidatesPersistsAndDeletesCustomAgent() = runTest {
        val file = File.createTempFile("agents", ".json")
        val coordinator = MultiAgentCoordinator(file)
        val profile = coordinator.addProfile(
            AgentProfile(
                id = "security-reviewer",
                role = AgentRole.REVIEWER,
                name = "Security Reviewer",
                instructions = "Review only authorized security changes.",
                allowedTools = listOf("read_", "grep_"),
                maxTokensPerRun = 20_000,
                maxToolCallsPerTurn = 3,
            ),
        )
        assertEquals("security-reviewer", profile.id)
        assertNotNull(MultiAgentCoordinator(file).load().profiles.firstOrNull { it.id == profile.id })
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { coordinator.addProfile(profile) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            kotlinx.coroutines.runBlocking { coordinator.deleteProfile("programmer") }
        }
        assertEquals(true, coordinator.deleteProfile(profile.id))
        file.delete()
    }
}

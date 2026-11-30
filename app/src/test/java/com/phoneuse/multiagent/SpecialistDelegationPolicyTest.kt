package com.phoneuse.multiagent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpecialistDelegationPolicyTest {
    @Test
    fun androidSpecialistUsesRealVisualToolNamesAndConfigurableLimit() {
        val android = MultiAgentSettings.defaultProfiles().first { it.id == "android_specialist" }
        assertEquals(4, android.maxToolCallsPerTurn)
        assertTrue(android.allowedTools.containsAll(listOf("get_screen", "tap", "type_text", "batch")))
    }

    @Test
    fun nonVisualSpecialistsStillDoNotUseUiTools() {
        val coder = MultiAgentSettings.defaultProfiles().first { it.id == "programmer" }
        assertTrue(coder.allowedTools.none { it in listOf("get_screen", "tap", "swipe", "screenshot") })
    }
}

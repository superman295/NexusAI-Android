package com.phoneuse.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupAssistantTest {
    @Test
    fun marksCompleteEnvironmentOk() {
        val steps = SetupAssistant.evaluate(SetupAssistant.Input(true, true, true, true, true, true, 1, true))
        assertTrue(steps.all { it.status == SetupAssistant.Status.OK })
    }

    @Test
    fun offersAutomaticFixOnlyForLocalApi() {
        val steps = SetupAssistant.evaluate(SetupAssistant.Input(false, false, false, false, false, false, 0, false))
        assertEquals(listOf("api"), steps.filter { it.automaticFix }.map { it.id })
        assertEquals(SetupAssistant.Status.MANUAL_REQUIRED, steps.first { it.id == "termux" }.status)
    }
}

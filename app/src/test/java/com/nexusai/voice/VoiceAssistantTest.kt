package com.nexusai.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAssistantTest {
    @Test
    fun threeMainVoiceProfilesAreDistinctAndMultilingual() {
        assertEquals(3, VoicePersona.entries.size)
        assertTrue(VoicePersona.JARVIS.pitch < VoicePersona.NOVA.pitch)
        assertTrue(VoicePersona.ATLAS.pitch < VoicePersona.JARVIS.pitch)
        assertEquals("en-GB", VoicePersona.JARVIS.localeTag)
        assertEquals("pt-BR", VoicePersona.NOVA.localeTag)
        assertTrue(VoicePersona.entries.map { it.style }.toSet().size == 3)
    }

    @Test
    fun wakePhraseMatchingIgnoresCaseAndPunctuation() {
        assertTrue(wakePhraseMatches("olá, nexus, você está aí?", "Olá Nexus"))
        assertTrue(wakePhraseMatches("hey nexus", "Hey, Nexus"))
        assertFalse(wakePhraseMatches("olá mundo", "JARVIS"))
    }

    @Test
    fun privacyDefaultsDoNotEnableContinuousWakeOrProactiveSpeech() {
        val c = VoiceAssistantConfig()
        assertFalse(c.continuous)
        assertFalse(c.wakeWordEnabled)
        assertFalse(c.proactiveSpeech)
        assertTrue(c.speakReplies)
        assertFalse(c.customEnabled)
    }
}

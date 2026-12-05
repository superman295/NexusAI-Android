package com.nexusai.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAssistantTest {
    @Test
    fun threeMainVoiceProfilesHaveDistinctStylesAndBrazilianPreviews() {
        assertEquals(3, VoicePersona.entries.size)
        assertTrue(VoicePersona.JARVIS.pitch < VoicePersona.NOVA.pitch)
        assertTrue(VoicePersona.ATLAS.pitch < VoicePersona.JARVIS.pitch)
        assertTrue(VoicePersona.JARVIS.preview.contains("senhor"))
        assertEquals(3, VoicePersona.entries.map { it.preview }.toSet().size)
        assertTrue(VoicePersona.entries.map { it.style }.toSet().size == 3)
    }

    @Test
    fun elevenLabsIsOptInAndAppliesOnlyToJarvis() {
        val local = VoiceAssistantConfig()
        assertFalse(local.usesElevenLabs())
        val cloud = local.copy(jarvisCloudSpeech = true)
        assertTrue(cloud.usesElevenLabs())
        assertFalse(cloud.copy(persona = VoicePersona.NOVA).usesElevenLabs())
        assertFalse(cloud.copy(persona = VoicePersona.ATLAS).usesElevenLabs())
        assertTrue(cloud.voiceInstructions().contains("Senhor"))
        assertTrue(cloud.voiceInstructions().contains("humor seco"))
    }

    @Test
    fun everyModeRequestsBrazilianPortugueseWithACustomPersonality() {
        for (mode in VoiceConversationMode.entries) {
            val config = VoiceAssistantConfig(mode = mode, customEnabled = true, customPersonality = "Use humor leve.")
            val instructions = config.voiceInstructions()
            assertTrue(instructions.contains("português do Brasil (pt-BR)"))
            assertTrue(instructions.contains("Preserve o nível de raciocínio"))
            assertTrue(instructions.contains("Use humor leve."))
        }
    }

    @Test
    fun changingProfilesUsesTheSavedVoiceForEachProfile() {
        val config = VoiceAssistantConfig(voiceNames = mapOf(VoicePersona.JARVIS to "voice-a", VoicePersona.NOVA to "voice-b"))
        val jarvis = config.speechVoice()
        val nova = config.copy(persona = VoicePersona.NOVA).speechVoice()
        assertEquals("voice-a", jarvis.name)
        assertEquals("voice-b", nova.name)
        assertTrue(jarvis.preferMale)
        assertFalse(nova.preferMale)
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

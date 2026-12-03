package com.nexusai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReasoningIntelligenceTest {
    @Test fun openAiFrontierExposesOnlyDocumentedHighLevels() {
        val c = ReasoningIntelligence.capability(AuthMode.API_KEY, "gpt-6.2-astra")
        assertTrue(c.configurable)
        assertEquals(listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH, ReasoningEffort.XHIGH, ReasoningEffort.MAX), c.supported)
        assertEquals("reasoning.effort", c.parameterLabel)
    }

    @Test fun claudeAndGrokCapabilitiesAreProviderSpecific() {
        val claude = ReasoningIntelligence.capability(AuthMode.CLAUDE, "claude-opus-5-5")
        assertTrue(ReasoningEffort.MAX in claude.supported)
        val grok = ReasoningIntelligence.capability(AuthMode.GROK, "grok-4.7")
        assertTrue(ReasoningEffort.XHIGH in grok.supported)
        assertFalse(ReasoningEffort.MAX in grok.supported)
        assertFalse(ReasoningEffort.NONE in grok.supported)
    }

    @Test fun compatibleEndpointDetectionSeparatesGroqOpenRouterAndUnknownLocal() {
        val groq = ReasoningIntelligence.capability(AuthMode.COMPATIBLE, "openai/gpt-oss-120b", "https://api.groq.com/openai/v1")
        assertEquals("Groq", groq.providerLabel)
        assertEquals(listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH), groq.supported)
        val router = ReasoningIntelligence.capability(AuthMode.COMPATIBLE, "openai/gpt-6.2-astra", "https://openrouter.ai/api/v1")
        assertEquals("OpenRouter", router.providerLabel)
        assertTrue(ReasoningEffort.MAX in router.supported)
        val local = ReasoningIntelligence.capability(AuthMode.COMPATIBLE, "llama3-local", "http://127.0.0.1:11434/v1")
        assertFalse(local.configurable)
    }

    @Test fun adaptiveIsResolvedLocallyToASupportedRealLevel() {
        val c = ReasoningIntelligence.capability(AuthMode.GROK, "grok-4.7")
        val sel = ReasoningIntelligence.resolve(
            ReasoningEffort.ADAPTIVE,
            "Depure uma falha complexa ARM64 NDK CMake no Minecraft Bedrock LeviLauncher Preloader SDK",
            ReasoningEffort.MEDIUM,
            AgentOperationLevel.AGENT_EXPERT,
            c,
        )
        assertTrue(sel.adaptive)
        assertEquals(ReasoningEffort.HIGH, sel.effective)
        assertEquals("high", sel.providerValue)
    }

    @Test fun unsupportedModelsOmitReasoningInsteadOfPretending() {
        val c = ReasoningIntelligence.capability(AuthMode.COMPATIBLE, "plain-local-model")
        val sel = ReasoningIntelligence.resolve(ReasoningEffort.MAX, "hard task", ReasoningEffort.HIGH, AgentOperationLevel.AGENT, c)
        assertFalse(c.configurable)
        assertNull(sel.providerValue)
    }
}

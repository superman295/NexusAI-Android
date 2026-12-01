package com.nexusai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentOperationAndCapabilityTest {
    @Test fun levelsAreOrthogonalAndChangeBudget() {
        assertTrue(AgentOperationLevels.policy(AgentOperationLevel.CHAT).maxStepsDelta < 0)
        assertTrue(AgentOperationLevels.policy(AgentOperationLevel.AGENT_EXPERT).maxStepsDelta > 0)
        assertEquals(ReasoningEffort.HIGH, AgentOperationLevels.maxEffort(ReasoningEffort.LOW, ReasoningEffort.HIGH))
    }

    @Test fun compatibleModelsUseConservativeCapabilities() {
        val p = ModelCapabilityAdapter.profile(AuthMode.COMPATIBLE, "qwen-local")
        assertEquals(128, p.maxTools)
        assertFalse(p.supportsWebSearch)
        assertEquals(ReasoningEffort.LOW, ModelCapabilityAdapter.adaptEffort(ReasoningEffort.HIGH, p))
    }

    @Test fun openAiAccountAndApiRemainSeparateButCapable() {
        assertTrue(ModelCapabilityAdapter.profile(AuthMode.CHATGPT, "gpt-5").supportsWebSearch)
        assertTrue(ModelCapabilityAdapter.profile(AuthMode.API_KEY, "gpt-5").supportsTools)
    }
}

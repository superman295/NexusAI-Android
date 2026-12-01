package com.nexusai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligenceModesTest {
    @Test fun autoChoosesProgrammingForCodeTasks() {
        val r = IntelligenceModes.resolve(OperationMode.AUTO, "Corrija este projeto TypeScript e execute npm test")
        assertEquals(OperationMode.PROGRAMMER, r.effective)
        assertTrue(r.inferred)
    }

    @Test fun autoChoosesExpertForArchitectureNativeAndCompileEvidence() {
        val r = IntelligenceModes.resolve(OperationMode.AUTO, "Analise a arquitetura, crash nativo e símbolos .so ARM64 do mod LeviLauncher")
        assertEquals(OperationMode.PROGRAMMER_EXPERT, r.effective)
    }

    @Test fun autoChoosesResearchAndAutomation() {
        assertEquals(OperationMode.RESEARCH, IntelligenceModes.infer("pesquise e compare documentação oficial com fontes"))
        assertEquals(OperationMode.AUTOMATION, IntelligenceModes.infer("automatize em segundo plano e agende o monitoramento"))
    }

    @Test fun manualModesAreNotReplacedByInference() {
        val r = IntelligenceModes.resolve(OperationMode.FAST, "compile um projeto CMake completo")
        assertEquals(OperationMode.FAST, r.effective)
        assertFalse(r.inferred)
    }

    @Test fun modePoliciesChangeRealExecutionParameters() {
        val fast = IntelligenceModes.policy(OperationMode.FAST)
        val expert = IntelligenceModes.policy(OperationMode.PROGRAMMER_EXPERT)
        val research = IntelligenceModes.policy(OperationMode.RESEARCH)
        val automation = IntelligenceModes.policy(OperationMode.AUTOMATION)
        assertEquals(ReasoningEffort.LOW, fast.effort)
        assertTrue(fast.maxSteps < expert.maxSteps)
        assertEquals(false, fast.webSearch)
        assertEquals(true, research.webSearch)
        assertTrue(expert.instructions.contains("never invent APIs"))
        assertTrue(automation.toolQueryHints.contains("background"))
    }
}

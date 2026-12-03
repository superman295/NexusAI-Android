package com.nexusai.app

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AgenticCenterTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun durablePlanTracksEvidenceAndReview() = runTest {
        val file = File(folder.root, "agentic.json")
        var now = 1000L
        val center = AgenticCenter(file) { now }
        center.begin(
            "Preparar resumo da reunião",
            listOf("reunião verificada", "ações com responsáveis"),
            listOf("verificar calendário", "resumir decisões", "revisar lacunas"),
        )
        center.updateStep("s1", AgenticStepStatus.DONE, "evento encontrado no calendário")
        center.review("evento verificado", "faltam responsáveis", "perguntar responsável")
        val restored = AgenticCenter(file) { now }
        restored.load()
        val p = restored.plan.value!!
        assertEquals("Preparar resumo da reunião", p.objective)
        assertEquals(AgenticStepStatus.DONE, p.steps.first().status)
        assertEquals("evento encontrado no calendário", p.steps.first().evidence)
        assertEquals(AgenticPhase.EXECUTING, p.phase)
        assertTrue(p.reviewNotes.single().contains("faltam responsáveis"))
    }

    @Test
    fun finishingAllStepsMovesToReviewing() = runTest {
        val center = AgenticCenter(File(folder.root, "agentic.json"))
        center.begin("objetivo", listOf("critério"), listOf("um", "dois"))
        center.updateStep("s1", AgenticStepStatus.DONE, "evidência 1")
        val p = center.updateStep("s2", AgenticStepStatus.DONE, "evidência 2")
        assertEquals(2, p.doneCount)
        assertEquals(AgenticPhase.REVIEWING, p.phase)
    }
}

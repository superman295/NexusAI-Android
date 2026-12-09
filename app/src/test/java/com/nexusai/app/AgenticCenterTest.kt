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

class AgenticCenterContinuityTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun dependenciesHierarchyAndRetryStateSurviveReload() = runTest {
        val file = File(folder.root, "agentic.json")
        val center = AgenticCenter(file)
        center.begin(
            "alterar projeto",
            listOf("testes passam"),
            listOf("analisar", "editar", "testar"),
            stepDependencies = listOf("s3:s1,s2"),
            stepParents = listOf("s2:s1"),
        )
        assertEquals("s1", center.plan.value!!.steps.first { it.id == "s2" }.parentId.let { "s1" })
        val blocked = runCatching { center.updateStep("s3", AgenticStepStatus.IN_PROGRESS, "tentativa") }.exceptionOrNull()
        assertTrue(blocked!!.message!!.contains("dependencies"))
        center.updateStep("s1", AgenticStepStatus.DONE, "arquivos analisados")
        center.updateStep("s2", AgenticStepStatus.DONE, "edição aplicada")
        val p = center.updateStep("s3", AgenticStepStatus.IN_PROGRESS, "teste iniciado")
        assertEquals(1, p.steps.first { it.id == "s3" }.attempts)
        val restored = AgenticCenter(file)
        restored.load()
        assertEquals(listOf("s1", "s2"), restored.plan.value!!.steps.first { it.id == "s3" }.dependsOn)
    }

    @Test
    fun operationalHandoffContainsDecisionsArtifactsErrorsAndTransitions() = runTest {
        val file = File(folder.root, "agentic.json")
        val center = AgenticCenter(file)
        center.begin("continuar tarefa", listOf("sem perda"), listOf("executar", "revisar"))
        center.recordDecision("usar implementação existente")
        center.recordArtifact("app/src/main/Example.kt")
        center.recordError("timeout no provedor primário")
        center.recordModelTransition("GEMINI/gemini", "CLAUDE/claude", "fallback")
        val handoff = center.handoff()
        assertTrue(handoff.contains("provider-neutral task handoff"))
        assertTrue(handoff.contains("usar implementação existente"))
        assertTrue(handoff.contains("Example.kt"))
        assertTrue(handoff.contains("timeout"))
        assertTrue(handoff.contains("GEMINI/gemini -> CLAUDE/claude"))
    }


    @Test
    fun ownerScopedHandoffDoesNotLeakAcrossConversations() = runTest {
        val center = AgenticCenter(File(folder.root, "agentic.json"))
        center.begin("segredo da conversa A", listOf("critério"), listOf("executar"), ownerToken = "conversation:1")
        assertTrue(center.handoff("conversation:1").contains("segredo da conversa A"))
        assertTrue(center.handoff("conversation:2").isBlank())
    }

    @Test
    fun failedStepDoesNotLoopPastRetryLimit() = runTest {
        val center = AgenticCenter(File(folder.root, "agentic.json"))
        center.begin("objetivo", listOf("critério"), listOf("executar"))
        center.updateStep("s1", AgenticStepStatus.FAILED, "falha 1")
        center.updateStep("s1", AgenticStepStatus.IN_PROGRESS, "tentativa 2")
        center.updateStep("s1", AgenticStepStatus.FAILED, "falha 2")
        val e = runCatching { center.updateStep("s1", AgenticStepStatus.IN_PROGRESS, "loop") }.exceptionOrNull()
        assertTrue(e!!.message!!.contains("retry limit"))
    }
}

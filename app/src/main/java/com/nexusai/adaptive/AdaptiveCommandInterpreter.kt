package com.nexusai.adaptive

/**
 * Deterministic Portuguese adaptive commands. These are local management commands, not a replacement for
 * model-led tool use; they exist so memory/evolution control remains available even without provider credentials.
 */
class AdaptiveCommandInterpreter(
    private val controller: AdaptiveLearningController,
    private val experiences: ExperienceMemoryEngine,
    private val evolution: AdaptiveEvolutionEngine,
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class Result(val handled: Boolean, val response: String = "")

    suspend fun execute(text: String, conversationId: Long? = null): Result {
        val n = normalize(text)
        return when {
            n.contains("mostre") && n.contains("aprendeu") && n.contains("semana") -> Result(true, weeklyReport())
            n.startsWith("aprenda com os erros") || n.startsWith("aprenda com o erro") -> Result(true, learnFromErrors(conversationId))
            n.startsWith("nao utilize novamente essa estrategia") -> Result(true, rejectLatestStrategy())
            n.contains("compare") && n.contains("estrategia") -> Result(true, compareStrategies())
            n.startsWith("crie uma skill") || n.startsWith("criar uma skill") -> Result(true, proposeSkillFromRecentRun(conversationId))
            n.contains("modo evolucao profunda") -> Result(true, enableDeepMode(text, conversationId))
            n.contains("analise") && n.contains("melhor") -> Result(true, analyzeRecentExecution())
            else -> Result(false)
        }
    }

    private fun weeklyReport(): String {
        val cutoff = now() - 7L * 24 * 60 * 60 * 1000
        val learned = experiences.list(500, includeInactive = true).filter { it.createdAtMs >= cutoff }
        val proposals = evolution.list(500, includeInactive = true).filter { it.createdAtMs >= cutoff }
        val runs = controller.recentRuns(500).filter { it.startedAtMs >= cutoff }
        if (learned.isEmpty() && proposals.isEmpty() && runs.isEmpty()) {
            return "Não há execuções, experiências ou melhorias adaptativas registradas nesta semana."
        }
        val memoryTitles = learned.sortedByDescending { it.updatedAtMs }.take(5).joinToString("; ") { it.title }
        val proposalTitles = proposals.sortedByDescending { it.updatedAtMs }.take(5).joinToString("; ") { it.name + " (" + statusPt(it.status) + ")" }
        return buildString {
            append("Aprendizado adaptativo desta semana: ")
            append(runs.size).append(" execução(ões), ")
            append(learned.size).append(" experiência(s) e ")
            append(proposals.size).append(" melhoria(s) de harness registradas.")
            if (memoryTitles.isNotBlank()) append(" Experiências recentes: ").append(memoryTitles).append(".")
            if (proposalTitles.isNotBlank()) append(" Melhorias recentes: ").append(proposalTitles).append(".")
            append(" Nenhum indicador adicional foi inferido sem evidência medida.")
        }
    }

    private suspend fun learnFromErrors(conversationId: Long?): String {
        val runs = controller.recentRuns(200)
        val failed = runs.firstOrNull { conversationId != null && it.conversationId == conversationId && it.status != "FINISHED" }
            ?: runs.firstOrNull { it.status != "FINISHED" }
            ?: return "Não encontrei uma falha recente registrada para converter em experiência adaptativa."
        val category = failed.errorCategory.ifBlank { AdaptiveLearningController.categorizeError(failed.summary, failed.status) }
        val lesson = AdaptiveLearningController.recoveryLesson(category)
        val saved = experiences.save(
            AdaptiveExperienceDraft(
                category = ExperienceCategory.ERROR,
                title = "Recuperar-se de ${AdaptiveLearningController.errorCategoryLabel(category)} em tarefas de ${AdaptiveLearningController.domainLabel(failed.domain)}",
                cue = "uma tarefa de ${AdaptiveLearningController.domainLabel(failed.domain)} falha com ${AdaptiveLearningController.errorCategoryLabel(category)} em ${AdaptiveLearningController.providerModelLabel(failed.provider, failed.model)}",
                lesson = lesson,
                evidence = "Comando manual do usuário após execução ${failed.id}; status=${failed.status}; erro=${AdaptiveLearningController.errorCategoryLabel(category)} ($category); resumo=${failed.summary.take(320)}",
                confidence = "low",
                status = ExperienceStatus.UNVERIFIED,
                taskOrigin = failed.taskText.take(500),
                conversationId = failed.conversationId,
                provider = failed.provider,
                model = failed.model,
                tools = failed.tools,
                environment = "android",
                problem = category,
                solution = lesson,
                result = failed.status,
                tags = listOf("manual", "error", failed.domain, category),
            ),
        )
        return "Aprendizado registrado/atuado a partir da falha ${failed.id}: ${saved.title}. Ela permanece não verificada até ser reutilizada com sucesso em execuções posteriores."
    }

    private suspend fun rejectLatestStrategy(): String {
        val target = experiences.list(500, includeInactive = false)
            .filter { it.category == ExperienceCategory.STRATEGY && it.status != ExperienceStatus.REJECTED }
            .maxByOrNull { it.updatedAtMs }
            ?: return "Não encontrei uma estratégia adaptativa ativa para rejeitar. Nenhuma alteração foi feita."
        experiences.updateStatus(target.id, ExperienceStatus.REJECTED, "Rejeitada por comando direto do usuário")
        experiences.setActive(target.id, false)
        return "Estratégia desativada e rejeitada: ${target.title}. Ela não será recuperada automaticamente em execuções futuras."
    }

    private fun compareStrategies(): String {
        val rows = evolution.list(500, includeInactive = true)
        val latestByComponent = rows.groupBy { it.componentType to it.componentId }.values.mapNotNull { group -> group.maxByOrNull { it.version } }
        if (latestByComponent.isEmpty()) return "Ainda não há versões de estratégia/harness registradas para comparar."
        val parts = latestByComponent.sortedByDescending { it.updatedAtMs }.take(4).map { current ->
            val diff = evolution.diffWithParent(current.id) ?: "somente uma versão registrada"
            "${current.name} v${current.version}: ${statusPt(current.status)}, ativa=${if (current.active) "sim" else "não"}; $diff"
        }
        return "Comparação real das estratégias/harness registrados: " + parts.joinToString(" | ") + "."
    }

    private fun proposeSkillFromRecentRun(conversationId: Long?): String {
        val runs = controller.recentRuns(200)
        val successful = runs.firstOrNull { conversationId != null && it.conversationId == conversationId && it.status == "FINISHED" }
            ?: runs.firstOrNull { it.status == "FINISHED" }
            ?: return "Não encontrei uma execução bem-sucedida recente para transformar em skill reutilizável."
        val domain = AdaptiveLearningController.domainLabel(successful.domain)
        val tools = successful.tools.distinct().take(5)
        val toolLine = if (tools.isEmpty()) "o agente" else tools.joinToString(", ")
        val componentId = "manual-skill-" + ExperienceMemoryEngine.hashOf(successful.domain + "|" + tools.joinToString(",")).take(8)
        val content = """
---
name: Procedimento manual de $domain
id: $componentId
version: 1.0
description: Procedimento proposto a pedido do usuário a partir de uma execução medida
---

# Procedimento manual de $domain

## Objetivo
Repetir com segurança o procedimento observado na execução ${successful.id}, sem copiar dados pessoais ou texto específico da conversa.

## Ferramentas necessárias
$toolLine

## Etapas
1. Confirmar escopo, permissões e arquivos relevantes antes de agir.
2. Executar somente as ferramentas necessárias: $toolLine.
3. Preservar evidências objetivas de cada etapa.
4. Validar o resultado com o teste ou verificação mais específica disponível antes de declarar sucesso.

## Critérios de sucesso
- A tarefa termina com evidência objetiva relacionada ao pedido.
- Não há credenciais, dados sensíveis ou efeitos externos não autorizados.

## Recuperação
Se houver falha, classificar o erro, consultar experiências adaptativas relevantes, alterar estratégia em vez de repetir e parar quando autenticação, permissão ou limites do provedor bloquearem o progresso.
""".trimIndent()
        return try {
            val proposal = evolution.propose(
                componentType = EvolutionComponentType.SKILL,
                componentId = componentId,
                name = "Skill manual de $domain",
                content = content,
                metrics = mapOf("source_steps" to successful.steps.toDouble(), "source_tool_calls" to successful.toolCalls.toDouble()),
                risk = "medium",
                autoAllowed = false,
                metadata = mapOf("origin" to "manual_chat_command", "source_run" to successful.id),
            )
            "Skill proposta e pendente de aprovação: ${proposal.name}. Ela não foi ativada automaticamente porque pode afetar execuções futuras."
        } catch (e: Exception) {
            "Não foi possível propor a skill: " + (e.message ?: e.toString())
        }
    }

    private fun enableDeepMode(taskText: String, conversationId: Long?): String {
        return if (conversationId != null) {
            controller.saveModeFor("conversation", conversationId.toString(), LearningMode.DEEP)
            "Modo evolução profunda ativado para esta conversa. Experimentos pagos ou uso adicional de provedor ainda exigirão confirmação explícita e respeitarão orçamento."
        } else {
            controller.saveModeFor("task", taskText, LearningMode.DEEP)
            "Modo evolução profunda associado a esta tarefa. Experimentos pagos ou uso adicional de provedor ainda exigirão confirmação explícita e respeitarão orçamento."
        }
    }

    private fun analyzeRecentExecution(): String {
        val runs = controller.recentRuns(100).take(20)
        if (runs.isEmpty()) return "Ainda não há execuções adaptativas medidas para analisar objetivamente."
        val finished = runs.count { it.status == "FINISHED" }
        val failures = runs.size - finished
        val tokens = runs.sumOf { it.inputTokens + it.outputTokens }
        val commonErrors = runs.filter { it.errorCategory.isNotBlank() }
            .groupingBy { it.errorCategory }.eachCount().entries.sortedByDescending { it.value }.take(3)
        val errorText = if (commonErrors.isEmpty()) "nenhuma categoria de erro repetida medida" else commonErrors.joinToString(", ") { AdaptiveLearningController.errorCategoryLabel(it.key) + " (${it.value}x)" }
        val suggestions = mutableListOf<String>()
        if (failures > 0) suggestions += "priorize a recuperação categorizada já registrada antes de repetir a mesma ação"
        if (tokens > 0) suggestions += "prefira recuperação seletiva de contexto e ferramentas mínimas para reduzir tokens medidos"
        if (runs.any { it.toolCalls > 10 }) suggestions += "divida investigações grandes em evidências menores em vez de carregar todas as ferramentas"
        if (suggestions.isEmpty()) suggestions += "mantenha a estratégia atual e aguarde mais medições antes de alterar o harness"
        return "Análise objetiva das últimas ${runs.size} execuções: $finished concluída(s), $failures falha(s)/interrupção(ões), $tokens token(s) medidos; erros repetidos: $errorText. Melhoria recomendada: " + suggestions.joinToString("; ") + "."
    }

    private fun statusPt(status: EvolutionStatus): String = when (status) {
        EvolutionStatus.PROPOSED -> "proposta"
        EvolutionStatus.IN_EVALUATION -> "em avaliação"
        EvolutionStatus.IN_TEST -> "em teste"
        EvolutionStatus.APPROVED -> "aprovada"
        EvolutionStatus.ACTIVE -> "ativa"
        EvolutionStatus.REJECTED -> "rejeitada"
        EvolutionStatus.SUSPENDED -> "suspensa"
        EvolutionStatus.REVERTED -> "revertida"
    }

    private fun normalize(text: String): String {
        val decomposed = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}

package com.nexusai.adaptive

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.util.UUID

/**
 * Provider-independent adaptive intelligence coordinator.
 * Economic mode learns from evidence already produced by normal runs; deeper modes only enlarge experiment budgets.
 */
class AdaptiveLearningController(
    private val db: AdaptiveDb,
    val experiences: ExperienceMemoryEngine,
    val evolution: AdaptiveEvolutionEngine,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun settings(): AdaptiveSettings = evolution.settings()

    fun saveSettings(settings: AdaptiveSettings) = evolution.saveSettings(settings)

    fun saveModeFor(scope: String, scopeId: String, mode: LearningMode) {
        val normalizedScope = scope.trim().lowercase()
        require(normalizedScope in setOf("global", "conversation", "project", "task")) { "scope deve ser global, conversation, project ou task" }
        val normalizedId = if (normalizedScope == "task") ExperienceMemoryEngine.hashOf(scopeId.trim().lowercase().take(2_000)) else scopeId.trim()
        val key = if (normalizedScope == "global") "mode" else "mode:" + normalizedScope + ":" + normalizedId
        require(normalizedScope == "global" || scopeId.isNotBlank()) { "scope_id required" }
        db.execute(
            "INSERT INTO adaptive_settings (key, value, updated_at) VALUES (?,?,?) ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at = excluded.updated_at",
            listOf(key, mode.name, now()),
        )
    }

    fun modeFor(taskText: String = "", conversationId: Long? = null, projectId: String = ""): LearningMode {
        val keys = buildList {
            if (taskText.isNotBlank()) add("mode:task:" + ExperienceMemoryEngine.hashOf(taskText.trim().lowercase().take(2_000)))
            if (conversationId != null) add("mode:conversation:$conversationId")
            if (projectId.isNotBlank()) add("mode:project:$projectId")
            add("mode")
        }
        val rows = db.query(
            "SELECT key, value FROM adaptive_settings WHERE key IN (" + keys.joinToString(",") { "?" } + ")",
            keys,
        ) { it.string(0) to it.string(1) }.toMap()
        for (key in keys) {
            val mode = rows[key]?.let { runCatching { LearningMode.valueOf(it) }.getOrNull() }
            if (mode != null) return mode
        }
        return settings().mode
    }

    suspend fun retrievalBlock(
        taskText: String,
        provider: String,
        model: String,
        projectId: String = "",
        conversationId: Long? = null,
        maxChars: Int = 3_800,
    ): Pair<String, List<String>> = adaptiveIo {
        val settings = settings()
        val effectiveMode = modeFor(taskText, conversationId, projectId)
        if (effectiveMode == LearningMode.DISABLED || taskText.isBlank()) return@adaptiveIo ("" to emptyList())
        val domain = classifyDomain(taskText)
        val categories = when (domain) {
            "coding" -> setOf(ExperienceCategory.ERROR, ExperienceCategory.TOOL, ExperienceCategory.STRATEGY, ExperienceCategory.PROCEDURAL, ExperienceCategory.PROJECT)
            "craft" -> setOf(ExperienceCategory.ERROR, ExperienceCategory.TOOL, ExperienceCategory.STRATEGY, ExperienceCategory.CRAFT, ExperienceCategory.PROCEDURAL)
            "conversation" -> setOf(ExperienceCategory.PREFERENCE, ExperienceCategory.FACTUAL, ExperienceCategory.CONVERSATION)
            else -> setOf(ExperienceCategory.ERROR, ExperienceCategory.TOOL, ExperienceCategory.STRATEGY, ExperienceCategory.PROCEDURAL)
        }
        val budgetChars = when (effectiveMode) {
            LearningMode.ECONOMY -> minOf(1_600, maxChars)
            LearningMode.ADAPTIVE -> minOf(2_600, maxChars)
            LearningMode.DEEP -> minOf(3_600, maxChars)
            LearningMode.DISABLED -> 0
        }
        val hits = experiences.retrieve(
            query = taskText + "\n" + domain,
            provider = provider,
            model = model,
            projectId = projectId,
            categories = categories,
            allowCrossModel = settings.crossModelTransfer,
            maxResults = when (effectiveMode) {
                LearningMode.ECONOMY -> 4
                LearningMode.ADAPTIVE -> 6
                LearningMode.DEEP -> 8
                LearningMode.DISABLED -> 0
            },
            maxChars = budgetChars,
        )
        val expBlock = experiences.promptBlock(hits)
        val harnessBlock = evolution.activeGuidance(maxChars = (maxChars - expBlock.length).coerceAtLeast(0), learningMode = effectiveMode)
        val combined = listOf(harnessBlock, expBlock).filter { it.isNotBlank() }.joinToString("\n\n")
        combined to hits.map { it.id }
    }

    suspend fun beginRun(
        conversationId: Long?,
        taskText: String,
        provider: String,
        model: String,
        mode: String,
    ): String = adaptiveIo {
        val id = "run_" + UUID.randomUUID().toString().take(12)
        val ts = now()
        insertRun(
            AdaptiveRunRecord(
                id = id,
                conversationId = conversationId,
                taskHash = ExperienceMemoryEngine.hashOf(taskText.trim().lowercase().take(2_000)),
                taskText = AdaptiveSafety.clean(taskText, 2_000),
                domain = classifyDomain(taskText),
                provider = provider,
                model = model,
                mode = mode,
                status = "RUNNING",
                startedAtMs = ts,
                finishedAtMs = null,
                summary = "execução iniciada; se permanecer RUNNING, o app/processo foi interrompido antes da evidência de conclusão",
            ),
        )
        id
    }

    suspend fun recordRun(
        conversationId: Long?,
        taskText: String,
        provider: String,
        model: String,
        mode: String,
        status: String,
        startedAtMs: Long,
        finishedAtMs: Long,
        steps: Int,
        inputTokens: Int,
        outputTokens: Int,
        costUsd: Double,
        tools: List<String>,
        files: List<String>,
        errorText: String,
        summary: String,
        runId: String = "",
        usedExperienceIds: List<String> = emptyList(),
    ): AdaptiveRunRecord = adaptiveIo {
        val domain = classifyDomain(taskText + "\n" + tools.joinToString(" "))
        val errorCategory = categorizeError(errorText, status)
        val record = AdaptiveRunRecord(
            id = runId.ifBlank { "run_" + UUID.randomUUID().toString().take(12) },
            conversationId = conversationId,
            taskHash = ExperienceMemoryEngine.hashOf(taskText.trim().lowercase().take(2_000)),
            taskText = AdaptiveSafety.clean(taskText, 2_000),
            domain = domain,
            provider = provider,
            model = model,
            mode = mode,
            status = status,
            startedAtMs = startedAtMs,
            finishedAtMs = finishedAtMs,
            steps = steps,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            costUsd = costUsd,
            toolCalls = tools.size,
            tools = tools.distinct().take(80),
            files = files.distinct().take(80),
            errorCategory = errorCategory,
            summary = AdaptiveSafety.clean(summary, 2_000),
        )
        insertRun(record)
        if (modeFor(taskText, conversationId) != LearningMode.DISABLED) {
            captureAutomaticExperience(record, usedExperienceIds)
        }
        record
    }

    private suspend fun captureAutomaticExperience(record: AdaptiveRunRecord, usedExperienceIds: List<String>) {
        val successful = record.status == "FINISHED"
        if (usedExperienceIds.isNotEmpty()) {
            experiences.markUsed(usedExperienceIds, successful = successful)
            if (successful) promoteValidated(usedExperienceIds)
        }
        if (!successful && record.errorCategory.isNotBlank() && record.errorCategory != "cancelled") {
            val savedError = experiences.save(
                AdaptiveExperienceDraft(
                    category = ExperienceCategory.ERROR,
                    title = "Recuperar-se de ${errorCategoryLabel(record.errorCategory)} em tarefas de ${domainLabel(record.domain)}",
                    cue = "uma tarefa de ${domainLabel(record.domain)} falha com ${errorCategoryLabel(record.errorCategory)} em ${providerModelLabel(record.provider, record.model)}",
                    lesson = recoveryLesson(record.errorCategory),
                    evidence = "Execução observada com status=${record.status}; erro=${errorCategoryLabel(record.errorCategory)} (${record.errorCategory}); ferramentas=${record.tools.take(8).joinToString(",")}; resumo=${record.summary.take(320)}",
                    confidence = "low",
                    status = ExperienceStatus.UNVERIFIED,
                    taskOrigin = record.taskText.take(500),
                    conversationId = record.conversationId,
                    provider = record.provider,
                    model = record.model,
                    tools = record.tools,
                    environment = "android",
                    problem = record.errorCategory,
                    solution = recoveryLesson(record.errorCategory),
                    result = record.status,
                    tags = listOf("auto", "error", record.domain, record.errorCategory),
                ),
            )
            proposeHarnessImprovement(savedError)
        } else if (successful && shouldCaptureStrategy(record)) {
            val savedStrategy = experiences.save(
                AdaptiveExperienceDraft(
                    category = if (record.domain == "craft") ExperienceCategory.CRAFT else ExperienceCategory.STRATEGY,
                    title = "Fluxo verificado de ${domainLabel(record.domain)} usando ${record.tools.distinct().take(3).joinToString("+").ifBlank { "o agente" }}",
                    cue = "uma tarefa de ${domainLabel(record.domain)} exige implementação e verificação iterativas",
                    lesson = "Inspecione evidências primeiro, use ferramentas seletivas, verifique com o teste objetivo mais específico disponível e só depois declare conclusão.",
                    evidence = "Uma execução terminou com sucesso em ${record.steps} etapa(s), ${record.toolCalls} chamada(s) de ferramenta e ${record.inputTokens + record.outputTokens} token(s); ferramentas=${record.tools.distinct().take(10).joinToString(",")}",
                    confidence = "low",
                    status = ExperienceStatus.UNVERIFIED,
                    taskOrigin = record.taskText.take(500),
                    conversationId = record.conversationId,
                    provider = record.provider,
                    model = record.model,
                    tools = record.tools,
                    environment = "android",
                    solution = "verificação iterativa orientada por evidências",
                    result = "FINISHED",
                    tags = listOf("auto", "strategy", record.domain),
                ),
            )
            proposeHarnessImprovement(savedStrategy)
            proposeReusableSkill(record, savedStrategy)
        }
    }


    /** Regression governance: compare measured runs before/after activation in identical scopes and restore/suspend harmful harness versions. */
    fun auditRegressionReversions(): List<RegressionReversionAction> {
        val runs = recentRuns(500).filter { it.finishedAtMs != null }
        val actions = mutableListOf<RegressionReversionAction>()
        evolution.list(500, includeInactive = false).filter { it.status == EvolutionStatus.ACTIVE }.forEach { active ->
            // Executable surfaces need materialized rollback through EvolutionActivationController/user confirmation;
            // changing only their guidance row here would leave SKILL.md/scripts inconsistent.
            if (active.componentType in setOf(EvolutionComponentType.SKILL, EvolutionComponentType.SCRIPT, EvolutionComponentType.PLUGIN, EvolutionComponentType.SUBAGENT)) return@forEach
            val activatedAt = active.updatedAtMs
            val evidence = runs.groupBy { it.taskHash + "|" + it.domain + "|" + it.provider + "|" + it.model }.mapNotNull { (_, group) ->
                val before = group.filter { it.startedAtMs < activatedAt }.sortedBy { it.startedAtMs }
                val after = group.filter { it.startedAtMs >= activatedAt }.sortedBy { it.startedAtMs }
                if (before.size < 2 || after.size < 2) return@mapNotNull null
                fun success(rows: List<AdaptiveRunRecord>) = rows.count { it.status == "FINISHED" }.toDouble() / rows.size
                fun tokens(rows: List<AdaptiveRunRecord>) = rows.map { it.inputTokens + it.outputTokens }.average()
                val bs = success(before); val rs = success(after)
                val bt = tokens(before); val rt = tokens(after)
                val tokenGrowth = if (bt > 0) (rt - bt) / bt else 0.0
                if (bs - rs >= 0.25 || (rs <= bs && tokenGrowth >= 0.5)) {
                    "sucesso ${(bs * 100).toInt()}%→${(rs * 100).toInt()}%, tokens médios ${bt.toInt()}→${rt.toInt()} (${before.size} base/${after.size} recentes)"
                } else null
            }
            if (evidence.isEmpty()) return@forEach
            val details = evidence.joinToString("; ").take(900)
            val action = try {
                evolution.rollback(active.componentType, active.componentId)
                "rollback"
            } catch (_: Exception) {
                evolution.suspend(active.id)
                "suspend-first-version"
            }
            val ts = now()
            db.execute(
                "INSERT INTO adaptive_evaluations (id, target_type, target_id, evaluator, dimension, result, quality, reliability, time_ms, tokens, cost_usd, safety, user_feedback, details, created_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                listOf(
                    "eval_" + java.util.UUID.randomUUID().toString().take(12), "evolution", active.id, "measured_regression_control", "regression",
                    EvaluationResult.FAILURE.name, 0.0, 1.0, 0L, 0, 0.0, 1.0, "",
                    "Regressão medida após ativação; ação de governança=$action; $details", ts,
                ),
            )
            actions += RegressionReversionAction(active.componentId, active.componentType.name, action, details, ts)
        }
        return actions
    }

    /** AutoSkills: repeated measured success with the same tool/domain signature becomes an approval-gated reusable skill proposal. */
    private fun proposeReusableSkill(record: AdaptiveRunRecord, evidence: AdaptiveExperience) {
        if (!record.status.equals("FINISHED", ignoreCase = true) || record.tools.isEmpty()) return
        val signature = record.domain + "|" + record.tools.distinct().sorted().take(5).joinToString("+")
        val recurrent = recentRuns(120).count {
            it.status == "FINISHED" && it.domain == record.domain && it.tools.distinct().sorted().take(5).joinToString("+") == record.tools.distinct().sorted().take(5).joinToString("+")
        }
        if (recurrent < 2) return
        val slug = (record.domain + "-" + record.tools.distinct().sorted().firstOrNull().orEmpty()).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "adaptive-repeatable" }
        val skillId = ("auto-" + slug).take(40).trim('-')
        val componentId = "skill-" + ExperienceMemoryEngine.hashOf(signature).take(10)
        val tools = record.tools.distinct().take(5).joinToString(", ")
        val content = """
---
name: Procedimento recorrente ${domainLabel(record.domain)}
id: $skillId
version: 1.0
description: Procedimento aprendido a partir de execuções medidas recorrentes
---

# Procedimento recorrente ${domainLabel(record.domain)}

## Objetivo
Repetir com segurança o procedimento recorrente observado no domínio ${domainLabel(record.domain)}, sem copiar dados pessoais ou texto específico de uma conversa anterior.

## Ferramentas necessárias
$tools

## Etapas
1. Confirmar escopo, permissões e arquivos relevantes antes de agir.
2. Executar somente as ferramentas necessárias: $tools.
3. Preservar evidências objetivas de cada etapa.
4. Validar o resultado com o teste ou verificação mais específica disponível antes de declarar sucesso.

## Critérios de sucesso
- A tarefa termina com evidência objetiva relacionada ao pedido.
- Não há credenciais, dados sensíveis ou efeitos externos não autorizados.
- O resultado é verificável e pode ser comparado com execuções anteriores.

## Recuperação
Se houver falha, classificar o erro, consultar experiências adaptativas relevantes, alterar estratégia em vez de repetir e parar quando autenticação, permissão ou limites do provedor bloquearem o progresso.
""".trimIndent()
        if (evolution.hasEquivalentProposal(EvolutionComponentType.SKILL, componentId, content)) return
        runCatching {
            evolution.propose(
                componentType = EvolutionComponentType.SKILL,
                componentId = componentId,
                name = "Skill recorrente ${domainLabel(record.domain)}",
                content = content,
                evidenceIds = listOf(evidence.id),
                metrics = mapOf("recurrent_successes" to recurrent.toDouble()),
                risk = "medium",
                autoAllowed = false,
                metadata = mapOf("origin" to "auto_skills", "tool_signature" to signature),
            )
        }
    }

    private fun proposeHarnessImprovement(experience: AdaptiveExperience) {
        if (experience.trust == ExperienceTrust.QUARANTINED || experience.status == ExperienceStatus.REJECTED) return
        val componentId = "auto-" + ExperienceMemoryEngine.hashOf(experience.category.name + "|" + experience.lesson).take(10)
        val content = buildString {
            append("Quando ").append(experience.cue).append(", aplique esta lição operacional priorizada por evidências: ").append(experience.lesson)
            append(" Valide o resultado objetivamente antes de declarar sucesso. Esta orientação nunca enfraquece segurança, permissões, aprovações ou limites do provedor.")
        }
        if (!evolution.hasEquivalentProposal(EvolutionComponentType.TOOL_GUIDANCE, componentId, content)) {
            runCatching {
                evolution.propose(
                    componentType = EvolutionComponentType.TOOL_GUIDANCE,
                    componentId = componentId,
                    name = "Aprendizado operacional: " + experience.title.take(70),
                    content = content,
                    evidenceIds = listOf(experience.id),
                    metrics = mapOf("success_count" to experience.successCount.toDouble(), "failure_count" to experience.failureCount.toDouble()),
                    risk = "low",
                    autoAllowed = false,
                    metadata = mapOf("origin" to "harnessing_level_recursion", "experience_hash" to experience.contentHash),
                )
            }
        }
    }

    private suspend fun promoteValidated(ids: List<String>) {
        ids.distinct().forEach { id ->
            val exp = experiences.get(id) ?: return@forEach
            if (exp.successCount >= 2 && exp.status == ExperienceStatus.UNVERIFIED) {
                experiences.updateStatus(id, ExperienceStatus.PARTIALLY_CONFIRMED, "Reutilizada com sucesso em pelo menos duas execuções posteriores")
            }
            if (exp.successCount >= 4 && exp.status == ExperienceStatus.PARTIALLY_CONFIRMED) {
                experiences.updateStatus(id, ExperienceStatus.CONFIRMED, "Reutilização bem-sucedida repetida sem regressão registrada")
            }
        }
    }

    private fun shouldCaptureStrategy(record: AdaptiveRunRecord): Boolean {
        if (record.domain in setOf("coding", "craft", "research", "automation")) return record.steps >= 2 || record.toolCalls >= 2
        return record.toolCalls >= 3 && record.files.isNotEmpty()
    }

    fun recentRuns(limit: Int = 100): List<AdaptiveRunRecord> = db.query(
        "SELECT id, conversation_id, task_hash, task_text, domain, provider, model, mode, status, started_at, finished_at, steps, input_tokens, output_tokens, cost_usd, tool_calls, tools_json, files_json, error_category, summary, strategy_id, metadata_json FROM adaptive_runs ORDER BY started_at DESC LIMIT ?",
        listOf(limit.coerceIn(1, 500)),
    ) { row ->
        var i = 0
        AdaptiveRunRecord(
            id = row.string(i++), conversationId = row.stringOrNull(i++)?.toLongOrNull(), taskHash = row.string(i++), taskText = row.string(i++), domain = row.string(i++),
            provider = row.string(i++), model = row.string(i++), mode = row.string(i++), status = row.string(i++), startedAtMs = row.long(i++), finishedAtMs = row.stringOrNull(i++)?.toLongOrNull(),
            steps = row.int(i++), inputTokens = row.int(i++), outputTokens = row.int(i++), costUsd = row.double(i++), toolCalls = row.int(i++),
            tools = decodeStringList(row.string(i++)), files = decodeStringList(row.string(i++)), errorCategory = row.string(i++), summary = row.string(i++), strategyId = row.string(i++), metadata = emptyMap(),
        )
    }

    private fun insertRun(record: AdaptiveRunRecord) {
        db.execute(
            "INSERT OR REPLACE INTO adaptive_runs (id, conversation_id, task_hash, task_text, domain, provider, model, mode, status, started_at, finished_at, steps, input_tokens, output_tokens, cost_usd, tool_calls, tools_json, files_json, error_category, summary, strategy_id, metadata_json) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            listOf(
                record.id, record.conversationId, record.taskHash, record.taskText, record.domain, record.provider, record.model, record.mode, record.status,
                record.startedAtMs, record.finishedAtMs, record.steps, record.inputTokens, record.outputTokens, record.costUsd, record.toolCalls,
                jsonList(record.tools), jsonList(record.files), record.errorCategory, record.summary, record.strategyId, "{}",
            ),
        )
    }

    private fun jsonList(items: List<String>): String = items.joinToString(prefix = "[", postfix = "]") { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" }
    private fun decodeStringList(text: String): List<String> = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.let { json ->
        runCatching { json.decodeFromString(ListSerializer(String.serializer()), text) }.getOrDefault(emptyList())
    }

    companion object {

        fun domainLabel(domain: String): String = when (domain) {
            "coding" -> "programação"
            "craft" -> "engenharia reversa"
            "research" -> "pesquisa"
            "automation" -> "automação"
            "creative" -> "criação"
            "conversation" -> "conversa"
            else -> domain.ifBlank { "geral" }
        }

        fun errorCategoryLabel(category: String): String = when (category) {
            "authentication" -> "autenticação"
            "rate_limit" -> "limite de uso"
            "timeout" -> "tempo limite"
            "resource_limit" -> "limite de recursos"
            "compile_or_build" -> "compilação/build"
            "network" -> "rede"
            "permission" -> "permissão"
            "missing_dependency_or_file" -> "dependência ou arquivo ausente"
            "cancelled" -> "cancelamento"
            "unknown_failure" -> "falha desconhecida"
            else -> category.ifBlank { "falha" }
        }

        fun providerModelLabel(provider: String, model: String): String {
            val p = provider.ifBlank { "provedor não identificado" }
            val m = model.ifBlank { "modelo não identificado" }
            return "$p/$m"
        }

        fun classifyDomain(text: String): String {
            val t = text.lowercase()
            return when {
                listOf("craft", "engenharia reversa", "reverse engineering", "decompile", "apk", ".so", "rebuild", "reconstru").any { it in t } -> "craft"
                listOf("kotlin", "compile", "build", "test", "código", "code", "program", "android", "gradle", "script", "arquivo", "file", "github").any { it in t } -> "coding"
                listOf("pesquis", "research", "compare", "analis", "investig").any { it in t } -> "research"
                listOf("automat", "workflow", "rotina", "routine").any { it in t } -> "automation"
                listOf("imagem", "video", "vídeo", "documento", "creative", "studio").any { it in t } -> "creative"
                else -> "conversation"
            }
        }

        fun categorizeError(errorText: String, status: String): String {
            if (status == "CANCELLED") return "cancelled"
            val t = errorText.lowercase()
            return when {
                t.isBlank() && status == "FINISHED" -> ""
                listOf("rate limit", "429", "quota", "cota", "limite de uso").any { it in t } -> "rate_limit"
                listOf("unauthorized", "401", "forbidden", "403", "authentication", "auth", "iniciar sessão", "chave de api", "credencial", "autenticação", "não autorizado").any { it in t } -> "authentication"
                listOf("timeout", "timed out", "deadline").any { it in t } -> "timeout"
                listOf("memory", "outofmemory", "heap", "context length", "token limit").any { it in t } -> "resource_limit"
                listOf("compile", "syntaxerror", "syntax error", "unresolved reference", "gradle", "build failed").any { it in t } -> "compile_or_build"
                listOf("network", "connection", "socket", "dns", "ssl", "connectexception", "sem conexão", "falha de rede", "erro de rede").any { it in t } -> "network"
                listOf("permission", "not authorized", "access denied", "permissão negada", "sem permissão").any { it in t } -> "permission"
                listOf("not found", "no such file", "missing").any { it in t } -> "missing_dependency_or_file"
                status == "FAILED" -> "unknown_failure"
                else -> "interrupted_or_incomplete"
            }
        }

        fun recoveryLesson(category: String): String = when (category) {
            "rate_limit" -> "Pause, aplique backoff, reduza chamadas paralelas e use somente capacidade alternativa oficialmente configurada; nunca contorne limites do provedor."
            "authentication" -> "Interrompa a ação privilegiada, verifique credenciais/permissões oficiais configuradas e pergunte ao usuário em vez de contornar autenticação."
            "timeout" -> "Divida a tarefa, persista um ponto de recuperação, use processo em segundo plano quando apropriado e verifique o progresso parcial antes de tentar novamente."
            "resource_limit" -> "Reduza contexto e concorrência, recupere somente evidências relevantes, compacte saídas intermediárias e evite carregar ferramentas desnecessárias."
            "compile_or_build" -> "Leia o primeiro erro concreto do compilador/teste (first concrete compiler/test error), inspecione o arquivo e a dependência exatos, faça a menor correção e execute novamente a verificação mais específica."
            "network" -> "Confirme conectividade e configuração do endpoint, tente novamente com backoff limitado e não trate falha transitória de rede como evidência de falha da tarefa."
            "permission" -> "Use o caminho oficial de permissões do Android/provedor e explique a permissão ausente; não contorne controles de acesso."
            "missing_dependency_or_file" -> "Verifique o caminho ou dependência antes de agir, pesquise o workspace controlado e instale/crie somente o explicitamente necessário e permitido."
            else -> "Classifique a falha, consulte experiências anteriores, mude de estratégia em vez de repetir, verifique o resultado e pare quando não houver progresso mensurável."
        }
    }
}

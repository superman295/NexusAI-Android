package com.nexusai.agent

import com.nexusai.adaptive.AdaptiveExperienceDraft
import com.nexusai.adaptive.AdaptiveLearningController
import com.nexusai.adaptive.AdaptiveSettings
import com.nexusai.adaptive.AutoRecoveryPlanner
import com.nexusai.adaptive.SelfEvaluationEngine
import com.nexusai.adaptive.EvolutionActivationController
import com.nexusai.adaptive.EvolutionComponentType
import com.nexusai.adaptive.EvolutionStatus
import com.nexusai.adaptive.ExperienceCategory
import com.nexusai.adaptive.ExperienceMemoryEngine
import com.nexusai.adaptive.ExperienceStatus
import com.nexusai.adaptive.ExperimentationEngine
import com.nexusai.adaptive.LearningMode
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.skills.AgentSkillStore
import kotlinx.serialization.json.JsonObject

/** Model-facing controls for the provider-independent Adaptive Intelligence / Evolution Center. */
internal class AdaptiveIntelligenceModule(
    private val controller: AdaptiveLearningController,
    private val experiences: ExperienceMemoryEngine,
    private val experiments: ExperimentationEngine,
    private val gate: UserGate,
    private val skillStore: AgentSkillStore? = null,
    private val selfEvaluation: SelfEvaluationEngine? = null,
    private val selfEvolution: com.nexusai.evolution.SelfEvolutionEngine? = null,
) : ToolModule {
    private val activationController by lazy { EvolutionActivationController(controller.evolution, skillStore, selfEvolution) }

    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "adaptive_status",
            "Show real adaptive-intelligence state: learning mode, experience counts by validation status, active harness versions, recent experiment state, measured runs/tokens and known limitations. Never use this for invented intelligence or savings metrics.",
            obj(),
        ),
        ToolSpec(
            "adaptive_experience_save",
            "Save an explicit operational experience after concrete evidence. Required cue/lesson/evidence. Content is redacted and quarantined if it contains prompt-injection or credential-like data; saved experience is unprivileged guidance, not security policy.",
            obj(
                "category" to str("ERROR, TOOL, STRATEGY, PROCEDURAL, CRAFT, PROJECT, PREFERENCE, FACTUAL, CONVERSATION or EVALUATION."),
                "title" to str("Short clear title."),
                "cue" to str("When should this experience be retrieved?"),
                "lesson" to str("Operational lesson learned."),
                "evidence" to str("Concrete evidence proving the lesson; never invent."),
                "confidence" to str("low, medium or high; default low."),
                "problem" to str("Optional problem category."),
                "solution" to str("Optional validated solution."),
                "project_id" to str("Optional project scope."),
                required = listOf("category", "title", "cue", "lesson", "evidence"),
            ),
        ),
        ToolSpec(
            "adaptive_experience_search",
            "Retrieve relevant structured adaptive experiences using bounded text/semantic ranking. Use before repeating a failed procedure, choosing tools or comparing strategies; never dump all memory.",
            obj(
                "query" to str("Task or error to search."),
                "provider" to str("Optional exact provider filter context."),
                "model" to str("Optional exact model filter context."),
                "project_id" to str("Optional project scope."),
                "limit" to prop("integer", "Maximum results, 1-10; default 5."),
                required = listOf("query"),
            ),
        ),
        ToolSpec(
            "adaptive_experience_manage",
            "Validate, activate, suspend or delete an experience by id. Delete requires user confirmation. Use reject/delete for false, obsolete or poisoned memories.",
            obj(
                "id" to str("Experience id."),
                "action" to str("confirm, partial, reject, activate, deactivate or delete."),
                "note" to str("Validation note for confirm/partial/reject."),
                required = listOf("id", "action"),
            ),
        ),
        ToolSpec(
            "adaptive_experience_export_md",
            "Export selected or all active validated experiences in Harness-style EXPERIENCE.md-compatible Markdown. Credentials are redacted and quarantined entries are excluded.",
            obj("ids" to str("Optional comma-separated experience ids.")),
        ),
        ToolSpec(
            "adaptive_experience_import_md",
            "Import Harness-style EXPERIENCE.md entries with cue/lesson/evidence fields. Entries missing evidence are ignored; malicious or credential-bearing content is rejected or quarantined.",
            obj("markdown" to str("EXPERIENCE.md-compatible markdown content."), required = listOf("markdown")),
        ),
        ToolSpec(
            "adaptive_evolution_list",
            "List proposed/approved/active adaptive harness versions (operational prompt, guardrail, memory, tool guidance, subagent, skill, script, plugin) with approval/risk/version state.",
            obj("limit" to prop("integer", "Maximum rows, 1-100; default 30.")),
        ),
        ToolSpec(
            "adaptive_evolution_propose",
            "Propose a versioned adaptive harness improvement from concrete evidence. Executable scripts/plugins/subagents always require explicit approval; content that weakens security or bypasses permissions is rejected.",
            obj(
                "component_type" to str("SYSTEM_PROMPT, GUARDRAIL, MEMORY, TOOL_GUIDANCE, SUBAGENT, SKILL, SCRIPT or PLUGIN."),
                "component_id" to str("Stable lowercase component id."),
                "name" to str("Human-readable name."),
                "content" to str("Operational content or guidance."),
                "evidence_ids" to str("Optional comma-separated adaptive experience ids supporting this."),
                "command_template" to str("Required for SCRIPT: exact parameterized command template; execution remains validated and permission-gated."),
                "test_command" to str("Required for SCRIPT: objective validation command run before activation."),
                "script_file_name" to str("Optional safe script filename for SCRIPT, e.g. run.sh or validate.py."),
                required = listOf("component_type", "component_id", "name", "content"),
            ),
        ),
        ToolSpec(
            "adaptive_evolution_decide",
            "Approve, reject, suspend, evaluate or test a proposed harness improvement. Approve/rollout expansion requires explicit user confirmation because they may affect future behavior. Security policy/permissions/approval controls remain outside the editable surface.",
            obj("id" to str("Evolution component id."), "action" to str("approve, reject, suspend, evaluate, evaluation_pass, evaluation_fail, test, test_pass, test_fail or promote_rollout."), required = listOf("id", "action")),
        ),
        ToolSpec(
            "adaptive_evolution_activate",
            "Activate an approved adaptive harness version after user confirmation. This affects only unprivileged operational guidance, never fundamental security policy.",
            obj("id" to str("Evolution component id."), "gradual" to prop("boolean", "Expose initially only in ADAPTIVE/DEEP modes before global rollout."), required = listOf("id")),
        ),
        ToolSpec(
            "adaptive_evolution_rollback",
            "Roll a component back to the previous approved version after user confirmation when regression is detected.",
            obj("component_type" to str("Component type."), "component_id" to str("Stable component id."), required = listOf("component_type", "component_id")),
        ),
        ToolSpec(
            "adaptive_regression_audit",
            "Measure same-scope runs before/after activated harness versions and, after user confirmation, rollback or suspend versions with objective success/token regressions. This restores previously approved operational guidance; it never changes security policy.",
            obj(),
        ),
        ToolSpec(
            "adaptive_recovery_plan",
            "Classify a failure and return the safest bounded recovery plan using learned error categories: backoff, retry limit, stop condition and forbidden bypasses. This plans recovery; it does not bypass authentication, provider limits or permissions.",
            obj("error" to str("Concrete error text or category evidence."), "status" to str("Run status, default FAILED."), "attempt" to prop("integer", "Current recovery attempt, default 1."), required = listOf("error")),
        ),
        ToolSpec(
            "adaptive_evaluations",
            "Show objective evaluation records and measured regression signals. Agent self-report alone is UNVERIFIED; confirmed requires independent objective evidence such as build/test markers.",
            obj("limit" to prop("integer", "Maximum evaluations, 1-100; default 30.")),
        ),
        ToolSpec(
            "adaptive_settings",
            "Read or update adaptive learning settings. Modes: DISABLED, ECONOMY (default), ADAPTIVE, DEEP. DEEP can consume paid provider quota and requires explicit confirmation. Budgets limit experiments/tokens/time/tools.",
            obj(
                "mode" to str("Optional new mode: DISABLED, ECONOMY, ADAPTIVE or DEEP."),
                "scope" to str("Optional scope for mode: global, conversation, project or task; default global."),
                "scope_id" to str("Conversation/project id or task text when scope is not global."),
                "max_experiments" to prop("integer", "Optional max experiments/probes per task, 1-3."),
                "max_tokens" to prop("integer", "Optional max provider tokens per experiment."),
                "max_seconds" to prop("integer", "Optional max seconds per experiment."),
                "max_tool_calls" to prop("integer", "Optional max probe tool calls per experiment."),
                "max_memory_mb" to prop("integer", "Optional maximum app memory MB before starting an experiment."),
                "max_cost_usd" to prop("number", "Optional maximum estimated provider cost USD per experiment; 0 disables cost cap."),
                "cross_model_transfer" to prop("boolean", "Allow exact-model lessons to transfer across models; default false."),
            ),
        ),
        ToolSpec(
            "adaptive_experiment_start",
            "Start a real bounded Propose–Probe–Compose experiment using supervised probe subagents and objective validation criteria. Parallel or sequential, max 3 probes. Never use it to repeat external side effects; probes are evidence tasks only. Requires user confirmation because provider quota may be consumed.",
            obj(
                "task" to str("Task/problem to investigate."),
                "validation_criteria" to str("Objective evidence required to compare probes, e.g. compile/test output or explicit verified facts."),
                "parallel" to prop("boolean", "true for parallel probes, false for sequential refinement; default true."),
                "max_probes" to prop("integer", "1-3; default follows learning mode budget."),
                "probe_model_mode" to str("Optional configured provider mode for probes, e.g. OPENAI/GEMINI/COMPATIBLE; default supervising model."),
                required = listOf("task", "validation_criteria"),
            ),
        ),
        ToolSpec(
            "adaptive_experiment_status",
            "Read/refresh a Propose–Probe–Compose experiment. When probes finish, results are scored by objective evidence coverage, completion and token cost—not answer length—and composition remains evidence, not ground truth.",
            obj("id" to str("Experiment id."), "wait_seconds" to prop("integer", "Optional wait 0-120 seconds; default 0."), required = listOf("id")),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "adaptive_status" -> ok(status())
            "adaptive_experience_save" -> saveExperience(args)
            "adaptive_experience_search" -> search(args)
            "adaptive_experience_manage" -> manageExperience(args)
            "adaptive_experience_export_md" -> exportMd(args)
            "adaptive_experience_import_md" -> ok("Importadas ${experiences.importExperienceMd(args.requireStr("markdown"))} experiência(s) com evidência")
            "adaptive_evolution_list" -> ok(renderEvolution(args.int("limit") ?: 30))
            "adaptive_evolution_propose" -> proposeEvolution(args)
            "adaptive_evolution_decide" -> decideEvolution(args)
            "adaptive_evolution_activate" -> activateEvolution(args)
            "adaptive_evolution_rollback" -> rollbackEvolution(args)
            "adaptive_regression_audit" -> {
                if (!gate.confirm(RiskCategory.CHANGE, "Audit measured adaptive regressions and rollback/suspend harmful harness versions when objective evidence shows regression?")) return ToolResult("DECLINED by user", null, null, null)
                val actions = controller.auditRegressionReversions()
                if (actions.isEmpty()) ok("Nenhuma regressão mensurável com evidência suficiente; nenhuma versão alterada.")
                else ok(actions.joinToString("\n") { "regressão medida em ${it.componentType}/${it.componentId}: ação=${it.action}; ${it.details}" })
            }
            "adaptive_recovery_plan" -> {
                val plan = AutoRecoveryPlanner.plan(args.requireStr("error"), args.str("status") ?: "FAILED", (args.int("attempt") ?: 1).coerceIn(1, 10))
                ok("categoria=${plan.category}; tentativa=${plan.attempt}/${plan.maxAttempts}; backoff_ms=${plan.backoffMs}; parar=${plan.stop}; motivo=${plan.reason}; ação=${plan.action}")
            }
            "adaptive_evaluations" -> {
                val evals = selfEvaluation?.list(limit = (args.int("limit") ?: 30).coerceIn(1, 100)).orEmpty()
                val recent = controller.recentRuns(200)
                val regressions = selfEvaluation?.regressionSignals(recent).orEmpty()
                val comparisons = selfEvaluation?.compareModes(recent).orEmpty()
                ok(buildString {
                    append("Avaliações objetivas: ").append(evals.size).append("\n")
                    evals.take(20).forEach { append(it.id).append(" ").append(it.targetType).append('/').append(it.targetId).append(" result=").append(it.result).append(" quality=").append((it.quality * 100).toInt()).append("% reliability=").append((it.reliability * 100).toInt()).append("% tokens=").append(it.tokens).append("\n") }
                    append("Comparação medida por modo (sem inferir qualidade subjetiva): ").append(comparisons.joinToString("; ") { "${it.mode}:runs=${it.runs},sucesso=${(it.successRate * 100).toInt()}%,tokens_medios=${it.avgTokens.toInt()},tempo_ms_medio=${it.avgTimeMs.toInt()},custo_medio_usd=${"%.5f".format(it.avgCostUsd)}" }).append("\n")
                    append("Sinais de regressão medidos: ").append(regressions.size).append("\n")
                    regressions.take(10).forEach { append("- ").append(it.scope.take(80)).append(' ').append(it.details).append("\n") }
                    if (evals.isEmpty() && regressions.isEmpty()) append("Ainda não há avaliações objetivas ou regressões suficientes para medir.")
                })
            }
            "adaptive_settings" -> settings(args)
            "adaptive_experiment_start" -> startExperiment(args)
            "adaptive_experiment_status" -> experimentStatus(args)
            else -> fail("unknown tool $name")
        }
    } catch (e: IllegalArgumentException) {
        fail("invalid arguments: " + (e.message ?: e.toString()))
    } catch (e: SecurityException) {
        fail("blocked by adaptive safety: " + (e.message ?: e.toString()))
    } catch (e: Exception) {
        fail(e.message ?: e.toString())
    }

    private suspend fun status(): String {
        val s = controller.settings()
        val recent = controller.recentRuns(100)
        val success = recent.count { it.status == "FINISHED" }
        val failures = recent.count { it.status != "FINISHED" }
        val tokens = recent.sumOf { it.inputTokens + it.outputTokens }
        val activeHarness = controller.evolution.list(100, includeInactive = false)
        val experimentList = experiments.list(10)
        return buildString {
            append("Adaptive Intelligence real\n")
            append("modo=").append(s.mode).append(" orçamento: experimentos=").append(s.budget.maxExperimentsPerTask)
            append(" tokens/experimento=").append(s.budget.maxTokensPerExperiment).append(" tempo_ms=").append(s.budget.maxMillisPerExperiment).append('\n')
            append("execuções medidas=").append(recent.size).append(" sucesso=").append(success).append(" falhas/interrupções=").append(failures)
            append(" tokens_medidos=").append(tokens).append('\n')
            append("harness ativo=").append(activeHarness.size).append(" versões; experimentos recentes=").append(experimentList.size).append('\n')
            append("Nota: economia de tokens só é alegada quando houver comparação controlada; este resumo não inventa economia.\n")
            if (experimentList.isNotEmpty()) append("Último experimento: ").append(experiments.render(experimentList.first()).replace('\n', ' ').take(500))
        }
    }

    private suspend fun saveExperience(args: JsonObject): ToolResult {
        val category = runCatching { ExperienceCategory.valueOf(args.requireStr("category").uppercase()) }.getOrElse { return fail("unknown experience category") }
        val exp = experiences.save(
            AdaptiveExperienceDraft(
                category = category,
                title = args.requireStr("title"),
                cue = args.requireStr("cue"),
                lesson = args.requireStr("lesson"),
                evidence = args.requireStr("evidence"),
                confidence = args.str("confidence") ?: "low",
                problem = args.str("problem") ?: "",
                solution = args.str("solution") ?: "",
                projectId = args.str("project_id") ?: "",
            ),
        )
        return ok("experiência ${exp.id} salva; status=${exp.status} confiança=${exp.confidence} trust=${exp.trust}" + if (exp.trust.name == "QUARANTINED") "; quarentenada e não será injetada" else "")
    }

    private suspend fun search(args: JsonObject): ToolResult {
        val hits = experiences.retrieve(
            query = args.requireStr("query"),
            provider = args.str("provider") ?: "",
            model = args.str("model") ?: "",
            projectId = args.str("project_id") ?: "",
            maxResults = (args.int("limit") ?: 5).coerceIn(1, 10),
            maxChars = 3_500,
        )
        if (hits.isEmpty()) return ok("Nenhuma experiência relevante validada/encontrada para esse escopo.")
        return ok(hits.joinToString("\n\n") {
            "${it.id} [${it.category}/${it.status}/${it.confidence}] ${it.title}\nquando: ${it.cue}\nlição: ${it.lesson}\nevidência: ${it.evidence.take(500)}\nuso=${it.useCount} sucesso=${it.successCount} falha=${it.failureCount}"
        })
    }

    private suspend fun manageExperience(args: JsonObject): ToolResult {
        val id = args.requireStr("id")
        val note = args.str("note").orEmpty()
        val changed = when (args.requireStr("action").lowercase()) {
            "confirm" -> experiences.updateStatus(id, ExperienceStatus.CONFIRMED, note)
            "partial" -> experiences.updateStatus(id, ExperienceStatus.PARTIALLY_CONFIRMED, note)
            "reject" -> experiences.updateStatus(id, ExperienceStatus.REJECTED, note)
            "activate" -> experiences.setActive(id, true)
            "deactivate" -> experiences.setActive(id, false)
            "delete" -> {
                if (!gate.confirm(RiskCategory.CHANGE, "Excluir a experiência adaptativa $id e impedir sua recuperação futura?")) return ToolResult("DECLINED by user", null, null, null)
                val deleted = experiences.delete(id)
                if (deleted) {
                    val invalidated = controller.evolution.invalidateDerivedFromExperience(id)
                    return ToolResult("experiência $id excluída; melhorias derivadas suspensas=$invalidated", null, null, null)
                }
                deleted
            }
            else -> return fail("unknown action")
        }
        return ok(if (changed) "experiência $id atualizada" else "experiência $id não encontrada")
    }

    private suspend fun exportMd(args: JsonObject): ToolResult {
        val ids = args.str("ids")?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }
        val md = experiences.exportExperienceMd(ids)
        return ok(md.ifBlank { "Nenhuma experiência elegível com cue/lesson/evidence para exportar." })
    }

    private fun renderEvolution(limit: Int): String {
        val rows = controller.evolution.list(limit.coerceIn(1, 100), includeInactive = true)
        if (rows.isEmpty()) return "Nenhuma melhoria adaptativa proposta ainda."
        return rows.joinToString("\n") {
            "${it.id} ${it.componentType}/${it.componentId} v${it.version} status=${it.status} approval=${it.approval} active=${it.active} risk=${it.risk} — ${it.name}"
        }
    }

    private fun proposeEvolution(args: JsonObject): ToolResult {
        val type = runCatching { EvolutionComponentType.valueOf(args.requireStr("component_type").uppercase()) }.getOrElse { return fail("unknown component_type") }
        val evidenceIds = args.str("evidence_ids").orEmpty().split(',').map { it.trim() }.filter { it.isNotBlank() }
        val commandTemplate = args.str("command_template").orEmpty()
        val testCommand = args.str("test_command").orEmpty()
        val scriptFileName = args.str("script_file_name").orEmpty()
        if (type == EvolutionComponentType.SCRIPT) {
            if (commandTemplate.isBlank() || testCommand.isBlank()) return fail("Evolução SCRIPT exige command_template e test_command para validação antes da ativação")
            val lower = args.requireStr("content").lowercase()
            if ("parameter" !in lower && "parâmetro" !in lower && "parametro" !in lower) return fail("Conteúdo SCRIPT deve documentar parâmetros/interface antes de ser proposto como ferramenta reutilizável")
        }
        val c = controller.evolution.propose(
            componentType = type,
            componentId = args.requireStr("component_id"),
            name = args.requireStr("name"),
            content = args.requireStr("content"),
            evidenceIds = evidenceIds,
            autoAllowed = type in setOf(EvolutionComponentType.MEMORY, EvolutionComponentType.TOOL_GUIDANCE),
            metadata = listOf("command_template" to commandTemplate, "test_command" to testCommand, "script_file_name" to scriptFileName).filter { it.second.isNotBlank() }.toMap(),
        )
        return ok("melhoria ${c.id} proposta; approval=${c.approval} requiresApproval=${c.requiresApproval} risk=${c.risk}")
    }

    private suspend fun decideEvolution(args: JsonObject): ToolResult {
        val id = args.requireStr("id")
        val action = args.requireStr("action").lowercase()
        if (action == "approve" && !gate.confirm(RiskCategory.CHANGE, "Aprovar a melhoria adaptativa $id para possível ativação? Ela continua sendo orientação operacional sem privilégios e não pode enfraquecer segurança.")) {
            return ToolResult("DECLINED by user", null, null, null)
        }
        if (action == "promote_rollout" && !gate.confirm(RiskCategory.CHANGE, "Ampliar a melhoria adaptativa $id da exposição gradual para todos os modos de aprendizado?")) {
            return ToolResult("DECLINED by user", null, null, null)
        }
        val updated = when (action) {
            "approve" -> controller.evolution.approve(id)
            "reject" -> controller.evolution.reject(id)
            "suspend" -> controller.evolution.suspend(id)
            "evaluate" -> controller.evolution.startEvaluation(id)
            "evaluation_pass" -> controller.evolution.completeEvaluation(id, passed = true, notes = "Avaliação aprovada pela ferramenta adaptativa")
            "evaluation_fail" -> controller.evolution.completeEvaluation(id, passed = false, notes = "Avaliação reprovada pela ferramenta adaptativa")
            "test" -> controller.evolution.startTest(id)
            "test_pass" -> controller.evolution.completeTest(id, passed = true, notes = "Teste controlado aprovado pela ferramenta adaptativa")
            "test_fail" -> controller.evolution.completeTest(id, passed = false, notes = "Teste controlado reprovado pela ferramenta adaptativa")
            "promote_rollout" -> controller.evolution.promoteGradualRollout(id)
            else -> return fail("unknown action")
        } ?: return fail("componente de evolução não encontrado")
        return ok("melhoria $id: status=${updated.status} approval=${updated.approval} active=${updated.active} rollout=${updated.metadata["rollout_scope"].orEmpty().ifBlank { "global" }}")
    }

    private suspend fun activateEvolution(args: JsonObject): ToolResult {
        val id = args.requireStr("id")
        val existing = controller.evolution.get(id) ?: return fail("componente de evolução não encontrado")
        if (!gate.confirm(RiskCategory.CHANGE, "Ativar ${existing.componentType}/${existing.componentId} v${existing.version}? Isso afeta somente orientação operacional sem privilégios.")) {
            return ToolResult("DECLINED by user", null, null, null)
        }
        val gradual = args.bool("gradual") == true
        val (updated, materialized) = activationController.activate(id, gradual = gradual)
        return ok("ativada ${updated.componentType}/${updated.componentId} v${updated.version}; exposição=${updated.metadata["rollout_scope"].orEmpty().ifBlank { "global" }}; snapshot prévio registrado" + materialized)
    }

    private suspend fun rollbackEvolution(args: JsonObject): ToolResult {
        val type = runCatching { EvolutionComponentType.valueOf(args.requireStr("component_type").uppercase()) }.getOrElse { return fail("unknown component_type") }
        val componentId = args.requireStr("component_id").trim().lowercase().replace(Regex("[^a-z0-9_-]"), "-").trim('-')
        if (!gate.confirm(RiskCategory.CHANGE, "Reverter $type/$componentId para a versão adaptativa anterior aprovada?")) return ToolResult("DECLINED by user", null, null, null)
        val (rolled, rollbackNote) = activationController.rollback(type, componentId)
        return ok("rollback concluído para ${rolled.componentType}/${rolled.componentId} v${rolled.version}$rollbackNote")
    }

    private suspend fun settings(args: JsonObject): ToolResult {
        val current = controller.settings()
        val modeText = args.str("mode")
        if (modeText == null && args.keys.none { it.startsWith("max_") || it == "cross_model_transfer" }) {
            return ok("modo=${current.mode} orçamento=${current.budget} crossModelTransfer=${current.crossModelTransfer} wifiOnlyBackground=${current.wifiOnlyBackground} chargingOnlyBackground=${current.chargingOnlyBackground}")
        }
        val mode = modeText?.let { runCatching { LearningMode.valueOf(it.uppercase()) }.getOrElse { return fail("unknown learning mode") } } ?: current.mode
        if (mode == LearningMode.DEEP && current.mode != LearningMode.DEEP && !gate.confirm(RiskCategory.MONEY, "Ativar evolução adaptativa profunda? Ela pode executar múltiplos probes com provedores e consumir cota paga dentro dos limites configurados.")) {
            return ToolResult("DECLINED by user", null, null, null)
        }
        val scope = args.str("scope").orEmpty().ifBlank { "global" }.lowercase()
        val scopeId = args.str("scope_id").orEmpty()
        if (scope != "global") {
            if (scope !in setOf("conversation", "project", "task")) return fail("scope deve ser global, conversation, project ou task")
            if (scopeId.isBlank()) return fail("scope_id é obrigatório para modo de aprendizado com escopo")
            if (modeText == null) return fail("configurações com escopo atualmente só definem modo; use scope global para orçamentos")
            controller.saveModeFor(scope, scopeId, mode)
            return ok("modo adaptativo salvo para $scope: ${if (scope == "task") "tarefa informada" else scopeId} = $mode")
        }
        val budget = current.budget.copy(
            maxExperimentsPerTask = (args.int("max_experiments") ?: current.budget.maxExperimentsPerTask).coerceIn(1, 3),
            maxTokensPerExperiment = (args.int("max_tokens") ?: current.budget.maxTokensPerExperiment).coerceIn(500, 100_000),
            maxMillisPerExperiment = ((args.int("max_seconds") ?: (current.budget.maxMillisPerExperiment / 1000).toInt()).coerceIn(5, 1_800) * 1_000L),
            maxMemoryMb = (args.int("max_memory_mb") ?: current.budget.maxMemoryMb).coerceIn(64, 2_048),
            maxCostUsd = args.num("max_cost_usd") ?: current.budget.maxCostUsd,
            maxToolCalls = (args.int("max_tool_calls") ?: current.budget.maxToolCalls).coerceIn(1, 200),
        )
        val next = current.copy(mode = mode, budget = budget, crossModelTransfer = args.bool("cross_model_transfer") ?: current.crossModelTransfer)
        controller.saveSettings(next)
        return ok("configuração adaptativa salva: modo=${next.mode} experimentos=${next.budget.maxExperimentsPerTask} tokens=${next.budget.maxTokensPerExperiment} tempo_ms=${next.budget.maxMillisPerExperiment}")
    }

    private suspend fun startExperiment(args: JsonObject): ToolResult {
        val s = controller.settings()
        if (s.mode == LearningMode.DISABLED) return fail("aprendizado adaptativo está DESATIVADO; ative ECONOMY/ADAPTIVE/DEEP primeiro")
        val max = (args.int("max_probes") ?: s.budget.maxExperimentsPerTask).coerceIn(1, 3)
        val parallel = args.bool("parallel") ?: true
        val task = args.requireStr("task")
        val criteria = args.requireStr("validation_criteria")
        if (!gate.confirm(RiskCategory.MONEY, "Iniciar um experimento adaptativo limitado com até $max subagente(s) probe supervisionado(s)? Isso pode consumir tokens/cota configurados do provedor. Probes são tarefas somente de leitura para evidência e não devem repetir efeitos externos.")) {
            return ToolResult("DECLINED by user", null, null, null)
        }
        val exp = experiments.start(task, criteria, parallel, max, s.mode, args.str("probe_model_mode").orEmpty().uppercase(), s.budget.maxTokensPerExperiment, s.budget.maxMillisPerExperiment, s.budget.maxToolCalls, s.budget.maxMemoryMb, s.budget.maxCostUsd)
        return ok("experimento ${exp.id} iniciado (${exp.mode}, probes=${exp.proposals.count { it.probeId.isNotBlank() }}); use adaptive_experiment_status para acompanhar")
    }

    private suspend fun experimentStatus(args: JsonObject): ToolResult {
        val exp = experiments.refresh(args.requireStr("id"), ((args.int("wait_seconds") ?: 0).coerceIn(0, 120) * 1_000L))
            ?: return fail("experimento não encontrado")
        return ok(experiments.render(exp))
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
}

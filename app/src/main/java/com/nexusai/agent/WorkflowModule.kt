package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.security.AuditLogStore
import com.nexusai.workflow.WorkflowDefinition
import com.nexusai.workflow.WorkflowExecutor
import com.nexusai.workflow.WorkflowStep
import com.nexusai.workflow.WorkflowStore
import com.nexusai.workflow.WorkflowTypes
import com.nexusai.workflow.WorkflowValidation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Agent-facing Workflow Builder: validated durable automations, explicit approval for side effects, exact run evidence. */
internal class WorkflowModule(
    private val store: WorkflowStore,
    private val executor: WorkflowExecutor,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "workflow_templates" -> ok(templates())
            "workflow_validate" -> ok(validate(args.requireStr("definition_json")))
            "workflow_create" -> create(args.requireStr("definition_json"))
            "workflow_list" -> ok(listWorkflows())
            "workflow_run" -> runNow(args.requireStr("workflow_id"))
            "workflow_history" -> ok(history(args.str("workflow_id").orEmpty()))
            "workflow_enable" -> setEnabled(args, true)
            "workflow_disable" -> setEnabled(args, false)
            "workflow_delete" -> delete(args.requireStr("workflow_id"))
            "workflow_event" -> event(args.requireStr("event"), args.str("detail").orEmpty())
            else -> fail("unknown tool $name")
        }
    } catch (e: IllegalArgumentException) {
        fail("invalid arguments: ${e.message}")
    } catch (e: Exception) {
        fail(e.message ?: e.toString())
    }

    private suspend fun validate(raw: String): String {
        val parsed = parse(raw)
        val normalized = WorkflowValidation.normalize(parsed, System.currentTimeMillis())
        return "VALID workflow ${normalized.id}: ${normalized.name}; trigger=${normalized.trigger}; steps=" + normalized.steps.joinToString(", ") { it.type }
    }

    private suspend fun create(raw: String): ToolResult {
        val parsed = parse(raw)
        val normalized = WorkflowValidation.normalize(parsed, System.currentTimeMillis())
        val warning = buildString {
            append("Save workflow '${normalized.name}' (${normalized.id})? Trigger: ").append(normalized.trigger)
            if (normalized.trigger == WorkflowTypes.TRIGGER_INTERVAL) append(" every ").append(normalized.intervalMinutes).append(" min")
            if (normalized.trigger == WorkflowTypes.TRIGGER_EVENT) append(" on ").append(normalized.eventName)
            append(". Exact steps and parameters:\n")
            normalized.steps.forEach { step ->
                append("- ").append(step.id).append(" [").append(step.type).append("] ")
                    .append(step.title.ifBlank { "(untitled)" }).append(": ")
                    .append(step.params.entries.joinToString("; ") { (key, value) -> "$key=" + value.take(160) }.ifBlank { "no parameters" })
                    .append('\n')
            }
            append("Workflows run later without a new approval because you are reviewing this exact definition now. Destructive shell commands remain blocked.")
        }
        if (warning.length > 3_900) {
            return fail("workflow review is too long to display exactly (${warning.length} chars); split it into smaller workflows or shorten prompts/parameters instead of approving hidden steps")
        }
        if (!gate.confirm(RiskCategory.SECURITY, warning)) return declined()
        val saved = store.upsert(normalized)
        audit?.record("WORKFLOW", "upsert", "${saved.id} trigger=${saved.trigger} steps=${saved.steps.size}")
        return ok("Saved workflow ${saved.id} (${saved.name}), enabled=${saved.enabled}. It will run manually or when its validated trigger is due; Android/WorkManager may delay scheduled execution.")
    }

    private suspend fun listWorkflows(): String {
        val all = store.load()
        if (all.isEmpty()) return "No workflows saved. Use workflow_templates for valid examples or workflow_create with a JSON definition."
        return all.joinToString("\n\n") { wf ->
            "[${wf.id}] ${wf.name} enabled=${wf.enabled} trigger=${wf.trigger}" +
                (if (wf.trigger == WorkflowTypes.TRIGGER_INTERVAL) " every=${wf.intervalMinutes}min next=${wf.nextRunAtMs}" else "") +
                (if (wf.trigger == WorkflowTypes.TRIGGER_EVENT) " event=${wf.eventName}" else "") +
                " runs=${wf.runCount} last=${wf.lastRunStatus.ifBlank { "never" }}\n" +
                wf.steps.joinToString("\n") { "  - ${it.id}: ${it.type} ${it.title}" }
        }
    }

    private suspend fun runNow(id: String): ToolResult {
        val wf = store.get(id) ?: return fail("workflow not found: $id")
        if (!gate.confirm(RiskCategory.SECURITY, "Run workflow '${wf.name}' now? Exact approved steps: " + wf.steps.joinToString("; ") { step -> step.type + "(" + step.params.entries.joinToString(",") { (k, v) -> "$k=" + v.take(90) } + ")" })) return declined()
        val run = executor.runWorkflow(id, WorkflowTypes.TRIGGER_MANUAL) ?: return fail("workflow already running or unavailable")
        audit?.record("WORKFLOW", "manual_run", "$id status=${run.status}")
        return ok(renderRun(run))
    }

    private suspend fun history(filter: String): String {
        val runs = store.history(30).filter { filter.isBlank() || it.workflowId == filter }
        if (runs.isEmpty()) return "No workflow runs recorded."
        return runs.joinToString("\n\n", transform = ::renderRun)
    }

    private suspend fun setEnabled(args: JsonObject, enabled: Boolean): ToolResult {
        val id = args.requireStr("workflow_id")
        if (!gate.confirm(RiskCategory.SECURITY, "${if (enabled) "Enable" else "Disable"} workflow $id? Enabled workflows may run later without a new confirmation because their exact definition was approved when saved.")) return declined()
        val changed = store.setEnabled(id, enabled)
        audit?.record("WORKFLOW", if (enabled) "enable" else "disable", id, allowed = changed)
        return if (changed) ok("Workflow $id ${if (enabled) "enabled" else "disabled"}.") else fail("workflow not found")
    }

    private suspend fun delete(id: String): ToolResult {
        if (!gate.confirm(RiskCategory.DELETE, "Delete workflow $id? Run history remains for audit, but the automation will never run again.")) return declined()
        val changed = store.delete(id)
        audit?.record("WORKFLOW", "delete", id, allowed = changed)
        return if (changed) ok("Deleted workflow $id.") else fail("workflow not found")
    }

    private suspend fun event(event: String, detail: String): ToolResult {
        val normalized = event.trim().lowercase()
        require(normalized.matches(Regex("^[a-z0-9][a-z0-9_.-]{2,100}$"))) { "invalid event name" }
        if (!gate.confirm(RiskCategory.SECURITY, "Record automation event '$normalized'? Every enabled workflow listening to it will become due and execute its approved steps. Detail: ${detail.take(240)}")) return declined()
        val count = store.markEvent(normalized)
        audit?.record("WORKFLOW", "event", "$normalized matched=$count detail=${detail.take(120)}")
        return ok("Recorded workflow event $normalized; $count matching workflow(s) became due. Detail: ${detail.take(300)}")
    }

    private fun parse(raw: String): WorkflowDefinition {
        require(raw.length <= 32_000) { "definition_json too large" }
        return try {
            json.decodeFromString<WorkflowDefinition>(raw)
        } catch (e: Exception) {
            throw IllegalArgumentException("invalid workflow JSON: ${e.message}")
        }
    }

    private fun renderRun(run: com.nexusai.workflow.WorkflowRun): String = buildString {
        append("run ${run.id} workflow=${run.workflowId} status=${run.status} trigger=${run.trigger}\n")
        run.stepResults.forEach {
            append("- ${it.stepId} ${it.type}: ").append(if (it.ok) "OK" else "FAILED").append(" — ").append(it.output.take(350).replace('\n', ' ')).append('\n')
        }
        if (run.error.isNotBlank()) append("error: ").append(run.error)
    }.trimEnd()

    private fun templates(): String {
        val contentPipeline = WorkflowDefinition(
            id = "wf_content_pipeline",
            name = "Preparar conteúdo semanal",
            description = "Pesquisa tendências, cria roteiro/ativos e prepara uma revisão. Publicação externa continua exigindo conector configurado e aprovação própria.",
            enabled = false,
            trigger = WorkflowTypes.TRIGGER_INTERVAL,
            intervalMinutes = 24 * 60,
            steps = listOf(
                WorkflowStep("trends", WorkflowTypes.SOCIAL_YOUTUBE_TRENDS, "Pesquisar tendências", mapOf("query" to "tecnologia inteligência artificial", "max_results" to "5"), continueOnError = true),
                WorkflowStep("script", WorkflowTypes.AGENT_TASK, "Criar roteiro e assets", mapOf("prompt" to "Com base nas tendências e no contexto salvo, crie três ideias de vídeos curtos, escreva roteiros, gere assets no Studio quando configurado e salve um resumo verificável. Não publique externamente.", "max_duration_minutes" to "30")),
                WorkflowStep("memory", WorkflowTypes.MEMORY_NOTE, "Salvar decisão editorial", mapOf("title" to "Pipeline editorial {{workflow}}", "content" to "Nova preparação de conteúdo executada; revisar resultados antes de publicar.", "tags" to "social,content")),
                WorkflowStep("notify", WorkflowTypes.NOTIFY, "Avisar conclusão", mapOf("message" to "Workflow {{workflow}} executou a preparação; revise antes de publicar.")),
            ),
        )
        val githubRecovery = WorkflowDefinition(
            id = "wf_github_recovery",
            name = "Investigar falha do GitHub Actions",
            enabled = false,
            trigger = WorkflowTypes.TRIGGER_EVENT,
            eventName = "github.workflow.failed",
            steps = listOf(
                WorkflowStep("inspect", WorkflowTypes.AGENT_TASK, "Investigar falha", mapOf("prompt" to "Inspecione a falha mais recente do GitHub Actions no repositório configurado, identifique causa provável com evidências, proponha correção e salve checkpoint. Não faça push sem aprovação explícita.")),
                WorkflowStep("notify", WorkflowTypes.NOTIFY, "Avisar investigação", mapOf("message" to "Investigação de falha do GitHub Actions foi enfileirada.")),
            ),
        )
        fun render(def: WorkflowDefinition) = Json { prettyPrint = true; encodeDefaults = true }.encodeToString(WorkflowDefinition.serializer(), def)
        return "Templates are disabled examples; edit ids/prompts/apis, validate, then create explicitly.\n\nCONTENT_PIPELINE:\n${render(contentPipeline)}\n\nGITHUB_RECOVERY:\n${render(githubRecovery)}"
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        private fun s(desc: String) = prop("string", desc)
        val SPECS = listOf(
            ToolSpec("workflow_templates", "Show valid editable Workflow Builder JSON templates for social content production and GitHub failure recovery. They are examples, not enabled automations.", obj()),
            ToolSpec("workflow_validate", "Validate a Workflow Builder JSON definition without saving or running it.", obj("definition_json" to s("Complete workflow JSON."), required = listOf("definition_json"))),
            ToolSpec("workflow_create", "Create or replace a durable workflow after exact user review/confirmation. Supports MANUAL, INTERVAL and EVENT triggers with deterministic steps plus durable agent tasks.", obj("definition_json" to s("Complete workflow JSON."), required = listOf("definition_json"))),
            ToolSpec("workflow_list", "List saved workflows, triggers, step types, last status and run counts.", obj()),
            ToolSpec("workflow_run", "Run a saved workflow now after user confirmation.", obj("workflow_id" to s("Workflow id."), required = listOf("workflow_id"))),
            ToolSpec("workflow_history", "Show recent workflow run evidence, optionally filtered by workflow_id.", obj("workflow_id" to s("Optional workflow id."))),
            ToolSpec("workflow_enable", "Enable a workflow after confirmation.", obj("workflow_id" to s("Workflow id."), required = listOf("workflow_id"))),
            ToolSpec("workflow_disable", "Disable a workflow after confirmation.", obj("workflow_id" to s("Workflow id."), required = listOf("workflow_id"))),
            ToolSpec("workflow_delete", "Delete a workflow after confirmation.", obj("workflow_id" to s("Workflow id."), required = listOf("workflow_id"))),
            ToolSpec("workflow_event", "Record a lowercase automation event and make matching EVENT workflows due, e.g. github.workflow.failed or custom.project.event.", obj("event" to s("Lowercase event name."), "detail" to s("Optional detail."), required = listOf("event"))),
        )
    }
}

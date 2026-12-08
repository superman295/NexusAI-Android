package com.nexusai.ui.advanced

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexusai.app.AppGraph
import com.nexusai.i18n.tr
import com.nexusai.workflow.WorkflowDefinition
import com.nexusai.workflow.WorkflowStep
import com.nexusai.workflow.WorkflowTypes
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.text.DateFormat
import java.util.Date

private fun wfTr(en: String, pt: String): String = tr(en, en, pt)

/** Functional Workflow Builder center: create, run, schedule, inspect and control durable automations. */
@Composable
fun WorkflowCenterScreen() {
    val scope = rememberCoroutineScope()
    val workflows by AppGraph.workflowStore.workflows.collectAsState()
    val runs by AppGraph.workflowStore.runs.collectAsState()
    var name by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var advancedJson by remember { mutableStateOf("") }
    val workflowJson = remember { Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true } }

    LaunchedEffect(Unit) { AppGraph.workflowStore.load(); AppGraph.workflowStore.history() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(wfTr("Create an automation", "Criar uma automação"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        wfTr(
                            "This simple builder creates a durable workflow whose main step is a supervised NEXUS background task. For complex multi-step graphs, ask the agent in chat to build or edit the JSON with workflow_create.",
                            "Este construtor simples cria um workflow durável cuja etapa principal é uma tarefa supervisionada do NEXUS em segundo plano. Para grafos complexos com várias etapas, peça ao agente no chat para montar ou editar o JSON com workflow_create.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(name, { name = it }, label = { Text(wfTr("Workflow name", "Nome do workflow")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(
                        minutes,
                        { minutes = it.filter(Char::isDigit).take(5) },
                        label = { Text(wfTr("Interval in minutes (blank = manual)", "Intervalo em minutos (vazio = manual)")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        prompt,
                        { prompt = it },
                        label = { Text(wfTr("What should NEXUS do?", "O que o NEXUS deve fazer?")) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                    )
                    Button(
                        enabled = name.isNotBlank() && prompt.isNotBlank(),
                        onClick = {
                            scope.launch {
                                status = runCatching {
                                    val interval = minutes.toIntOrNull() ?: 0
                                    require(interval == 0 || interval >= 15) { wfTr("Android scheduling requires at least 15 minutes.", "O agendamento Android exige pelo menos 15 minutos.") }
                                    val def = WorkflowDefinition(
                                        id = "wf_" + System.currentTimeMillis().toString(36),
                                        name = name.trim(),
                                        enabled = true,
                                        trigger = if (interval > 0) WorkflowTypes.TRIGGER_INTERVAL else WorkflowTypes.TRIGGER_MANUAL,
                                        intervalMinutes = interval,
                                        steps = listOf(
                                            WorkflowStep(
                                                id = "agent",
                                                type = WorkflowTypes.AGENT_TASK,
                                                title = wfTr("Execute objective", "Executar objetivo"),
                                                params = mapOf("prompt" to prompt.trim()),
                                            ),
                                            WorkflowStep(
                                                id = "notify",
                                                type = WorkflowTypes.NOTIFY,
                                                title = wfTr("Notify queueing", "Avisar enfileiramento"),
                                                params = mapOf("message" to "Workflow ${name.trim()} enfileirou uma tarefa do NEXUS."),
                                                continueOnError = true,
                                            ),
                                        ),
                                    )
                                    val saved = AppGraph.workflowStore.upsert(def)
                                    AppGraph.audit.record("WORKFLOW", "create_ui", saved.id)
                                    name = ""; minutes = ""; prompt = ""
                                    wfTr("Workflow saved: ", "Workflow salvo: ") + saved.name
                                }.getOrElse { e ->
                                    if (e is IllegalStateException) wfTr("Workflow limit reached. Delete one before creating another.", "Limite de workflows atingido. Exclua um antes de criar outro.")
                                    else "ERROR: ${e.message}"
                                }
                            }
                        },
                    ) { Text(wfTr("Save workflow", "Salvar workflow")) }
                    HorizontalDivider()
                    Text(wfTr("Advanced graph JSON", "JSON avançado do grafo"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(wfTr("For n8n-like multi-step automations, paste or edit a complete workflow JSON. Validation rejects unsafe shapes and missing required parameters before saving.", "Para automações de várias etapas no estilo n8n, cole ou edite o JSON completo do workflow. A validação rejeita formato inseguro e parâmetros obrigatórios ausentes antes de salvar."), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(advancedJson, { advancedJson = it }, label = { Text("WorkflowDefinition JSON") }, modifier = Modifier.fillMaxWidth(), minLines = 4)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = advancedJson.isNotBlank(), onClick = {
                            scope.launch {
                                status = runCatching {
                                    val parsed = workflowJson.decodeFromString<WorkflowDefinition>(advancedJson)
                                    val saved = AppGraph.workflowStore.upsert(parsed)
                                    advancedJson = ""
                                    AppGraph.audit.record("WORKFLOW", "import_json_ui", saved.id)
                                    wfTr("Advanced workflow saved: ", "Workflow avançado salvo: ") + saved.name
                                }.getOrElse { "ERROR: ${it.message}" }
                            }
                        }) { Text(wfTr("Import/save graph", "Importar/salvar grafo"), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(enabled = workflows.isNotEmpty(), onClick = {
                            workflows.firstOrNull()?.let { advancedJson = workflowJson.encodeToString(it) }
                        }) { Text(wfTr("Load first as example", "Carregar primeiro como exemplo"), style = MaterialTheme.typography.labelSmall) }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(wfTr("Content production template", "Modelo de produção de conteúdo"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(wfTr("Creates a disabled daily draft workflow: trends → supervised script/assets → memory → notification. Review and enable it only after configuring the official connectors.", "Cria um workflow diário desativado: tendências → roteiro/assets supervisionados → memória → notificação. Revise e ative só depois de configurar os conectores oficiais."), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        scope.launch {
                            val def = WorkflowDefinition(
                                id = "wf_content_pipeline_" + System.currentTimeMillis().toString(36),
                                name = wfTr("Weekly content preparation", "Preparação de conteúdo semanal"),
                                enabled = false,
                                trigger = WorkflowTypes.TRIGGER_INTERVAL,
                                intervalMinutes = 24 * 60,
                                steps = listOf(
                                    WorkflowStep("trends", WorkflowTypes.SOCIAL_YOUTUBE_TRENDS, "Pesquisar tendências", mapOf("query" to "inteligência artificial tecnologia", "max_results" to "5"), continueOnError = true),
                                    WorkflowStep("agent", WorkflowTypes.AGENT_TASK, "Preparar roteiros e assets", mapOf("prompt" to "Pesquise o contexto disponível, crie três ideias de vídeos curtos, escreva roteiros, gere assets no Studio quando configurado e salve evidências. Não publique externamente.")),
                                    WorkflowStep("memory", WorkflowTypes.MEMORY_NOTE, "Salvar memória editorial", mapOf("title" to "Pipeline editorial", "content" to "Nova preparação executada; revisar antes de publicar.", "tags" to "social,workflow")),
                                    WorkflowStep("notify", WorkflowTypes.NOTIFY, "Notificar", mapOf("message" to "Preparação de conteúdo executada; revise antes de publicar."), continueOnError = true),
                                ),
                            )
                            status = runCatching {
                                AppGraph.workflowStore.upsert(def)
                                wfTr("Template created disabled: ", "Modelo criado desativado: ") + def.id
                            }.getOrElse { e ->
                                if (e is IllegalStateException) wfTr("Workflow limit reached. Delete one before creating another.", "Limite de workflows atingido. Exclua um antes de criar outro.")
                                else "ERROR: ${e.message}"
                            }
                        }
                    }) { Text(wfTr("Create disabled template", "Criar modelo desativado")) }
                }
            }
        }

        items(workflows, key = { it.id }) { wf ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(wf.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                wf.id + " · " + wf.trigger + if (wf.trigger == WorkflowTypes.TRIGGER_INTERVAL) " · ${wf.intervalMinutes} min" else if (wf.trigger == WorkflowTypes.TRIGGER_EVENT) " · ${wf.eventName}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        Switch(checked = wf.enabled, onCheckedChange = { checked -> scope.launch { AppGraph.workflowStore.setEnabled(wf.id, checked) } })
                    }
                    Text(wfTr("Visual graph:", "Grafo visual:"), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    wf.steps.forEachIndexed { index, step ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("${index + 1}. ${step.title.ifBlank { step.type }}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                Text(step.type + if (step.continueOnError) " · continueOnError" else "", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                                if (step.params.isNotEmpty()) Text(step.params.entries.joinToString("; ") { (k, v) -> "$k=${v.take(80)}" }, style = MaterialTheme.typography.labelSmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(enabled = index > 0, onClick = {
                                        scope.launch {
                                            AppGraph.workflowStore.update(wf.id) { current ->
                                                val mutable = current.steps.toMutableList()
                                                val item = mutable.removeAt(index)
                                                mutable.add(index - 1, item)
                                                current.copy(steps = mutable)
                                            }
                                        }
                                    }) { Text("↑", style = MaterialTheme.typography.labelSmall) }
                                    TextButton(enabled = index < wf.steps.lastIndex, onClick = {
                                        scope.launch {
                                            AppGraph.workflowStore.update(wf.id) { current ->
                                                val mutable = current.steps.toMutableList()
                                                val item = mutable.removeAt(index)
                                                mutable.add(index + 1, item)
                                                current.copy(steps = mutable)
                                            }
                                        }
                                    }) { Text("↓", style = MaterialTheme.typography.labelSmall) }
                                    TextButton(enabled = wf.steps.size > 1, onClick = {
                                        scope.launch {
                                            AppGraph.workflowStore.update(wf.id) { current -> current.copy(steps = current.steps.filterIndexed { i, _ -> i != index }) }
                                        }
                                    }) { Text(wfTr("Remove", "Remover"), style = MaterialTheme.typography.labelSmall) }
                                }
                            }
                        }
                        if (index < wf.steps.lastIndex) Text("↓", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 12.dp))
                    }
                    Text(
                        wfTr("Runs: ", "Execuções: ") + wf.runCount + " · " + wfTr("last: ", "última: ") + wf.lastRunStatus.ifBlank { wfTr("never", "nunca") } +
                            if (wf.nextRunAtMs > 0) " · " + wfTr("next: ", "próxima: ") + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(wf.nextRunAtMs)) else "",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                status = runCatching {
                                    val run = AppGraph.workflowExecutor.runWorkflow(wf.id, WorkflowTypes.TRIGGER_MANUAL)
                                    if (run == null) wfTr("Workflow already running.", "Workflow já está executando.") else "run ${run.id}: ${run.status}"
                                }.getOrElse { "ERROR: ${it.message}" }
                            }
                        }) { Text(wfTr("Run now", "Executar agora"), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(onClick = { advancedJson = workflowJson.encodeToString(wf) }) { Text(wfTr("Export/edit", "Exportar/editar"), style = MaterialTheme.typography.labelSmall) }
                        TextButton(onClick = { scope.launch { AppGraph.workflowStore.delete(wf.id) } }) { Text(wfTr("Delete", "Excluir"), style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        }

        item {
            Text(wfTr("Recent execution evidence", "Evidências recentes de execução"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        items(runs.take(12), key = { it.id }) { run ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${run.workflowId} · ${run.status} · ${run.trigger}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(run.startedAtMs)), style = MaterialTheme.typography.labelSmall)
                    run.stepResults.take(5).forEach { step ->
                        Text((if (step.ok) "OK" else "ERRO") + " · " + step.type + " · " + step.output.take(180), style = MaterialTheme.typography.labelSmall)
                    }
                    if (run.error.isNotBlank()) Text(run.error.take(300), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

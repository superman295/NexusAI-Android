package com.nexusai.ui.advanced

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexusai.adaptive.AdaptiveEvaluation
import com.nexusai.adaptive.ApprovalState
import com.nexusai.adaptive.AdaptiveExperiment
import com.nexusai.adaptive.AdaptiveExperience
import com.nexusai.adaptive.AdaptiveRunRecord
import com.nexusai.adaptive.AdaptiveSettings
import com.nexusai.adaptive.EvolutionActivationController
import com.nexusai.adaptive.ModeEfficiencyComparison
import com.nexusai.adaptive.EvolutionComponent
import com.nexusai.adaptive.EvolutionComponentType
import com.nexusai.adaptive.EvolutionStatus
import com.nexusai.adaptive.EvaluationResult
import com.nexusai.adaptive.ExperienceCategory
import com.nexusai.adaptive.ExperimentationEngine
import com.nexusai.adaptive.ExperienceStatus
import com.nexusai.adaptive.LearningMode
import com.nexusai.adaptive.AdaptiveLearningWorker
import com.nexusai.app.AppGraph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class EvolutionUiState(
    val settings: AdaptiveSettings,
    val experiences: List<AdaptiveExperience>,
    val evolution: List<EvolutionComponent>,
    val experiments: List<AdaptiveExperiment>,
    val evaluations: List<AdaptiveEvaluation>,
    val comparisons: List<ModeEfficiencyComparison>,
    val runs: List<AdaptiveRunRecord>,
    val snapshots: List<Triple<String, String, Long>>,
    val diffs: Map<String, String>,
)

private fun modeLabel(mode: LearningMode): String = when (mode) {
    LearningMode.DISABLED -> "Desativado"
    LearningMode.ECONOMY -> "Econômico"
    LearningMode.ADAPTIVE -> "Adaptativo"
    LearningMode.DEEP -> "Evolução profunda"
}

private fun statusLabel(status: ExperienceStatus): String = when (status) {
    ExperienceStatus.CONFIRMED -> "confirmada"
    ExperienceStatus.PARTIALLY_CONFIRMED -> "parcialmente confirmada"
    ExperienceStatus.UNVERIFIED -> "não verificada"
    ExperienceStatus.FAILURE -> "falha"
    ExperienceStatus.HYPOTHESIS -> "hipótese"
    ExperienceStatus.REJECTED -> "rejeitada"
}


private fun yesNo(value: Boolean): String = if (value) "sim" else "não"

private fun categoryLabel(category: ExperienceCategory): String = when (category) {
    ExperienceCategory.CONVERSATION -> "conversa"
    ExperienceCategory.PREFERENCE -> "preferência"
    ExperienceCategory.PROJECT -> "projeto"
    ExperienceCategory.FACTUAL -> "factual"
    ExperienceCategory.PROCEDURAL -> "procedimental"
    ExperienceCategory.ERROR -> "erro"
    ExperienceCategory.TOOL -> "ferramenta"
    ExperienceCategory.STRATEGY -> "estratégia"
    ExperienceCategory.EVALUATION -> "avaliação"
    ExperienceCategory.CRAFT -> "engenharia reversa"
}

private fun componentTypeLabel(type: EvolutionComponentType): String = when (type) {
    EvolutionComponentType.SYSTEM_PROMPT -> "instruções operacionais"
    EvolutionComponentType.GUARDRAIL -> "proteção operacional"
    EvolutionComponentType.MEMORY -> "memória"
    EvolutionComponentType.TOOL_GUIDANCE -> "orientação de ferramentas"
    EvolutionComponentType.SUBAGENT -> "subagente"
    EvolutionComponentType.SKILL -> "skill"
    EvolutionComponentType.SCRIPT -> "script"
    EvolutionComponentType.PLUGIN -> "plugin"
}

private fun approvalLabel(approval: ApprovalState): String = when (approval) {
    ApprovalState.PENDING -> "pendente"
    ApprovalState.APPROVED -> "aprovada"
    ApprovalState.REJECTED -> "rejeitada"
    ApprovalState.NOT_REQUIRED -> "não exigida"
}

private fun evaluationResultLabel(result: EvaluationResult): String = when (result) {
    EvaluationResult.CONFIRMED -> "confirmado"
    EvaluationResult.PARTIALLY_CONFIRMED -> "parcialmente confirmado"
    EvaluationResult.UNVERIFIED -> "não verificado"
    EvaluationResult.FAILURE -> "falha"
    EvaluationResult.HYPOTHESIS -> "hipótese"
}


private fun confidenceLabel(value: String): String = when (value.lowercase()) {
    "low" -> "baixa"
    "medium" -> "média"
    "high" -> "alta"
    else -> value
}

private fun riskLabel(value: String): String = when (value.lowercase()) {
    "low" -> "baixo"
    "medium" -> "médio"
    "high" -> "alto"
    else -> value
}

private fun technicalStateLabel(value: String): String = when (value.uppercase()) {
    "LOW" -> "baixa"
    "MEDIUM" -> "média"
    "HIGH" -> "alto"
    "GLOBAL" -> "global"
    "PROJECT" -> "projeto"
    "CONVERSATION" -> "conversa"
    "TASK" -> "tarefa"
    "DOMAIN" -> "domínio"
    "MODEL" -> "modelo"
    "PARALLEL" -> "paralelo"
    "SEQUENTIAL" -> "sequencial"
    "PROPOSED" -> "proposto"
    "RUNNING" -> "em execução"
    "COMPOSED" -> "composto"
    "COMPLETED" -> "concluído"
    "FINISHED" -> "concluído"
    "FAILED" -> "falhou"
    "CANCELLED" -> "cancelado"
    "TIMEOUT" -> "tempo esgotado"
    "BUDGET_EXCEEDED" -> "orçamento excedido"
    "INTERRUPTED" -> "interrompido"
    "DISABLED" -> "desativado"
    "ECONOMY" -> "econômico"
    "ADAPTIVE" -> "adaptativo"
    "DEEP" -> "evolução profunda"
    "RUN" -> "execução"
    "EXPERIENCE" -> "experiência"
    "EXPERIMENT" -> "experimento"
    "EVOLUTION" -> "evolução"
    else -> value
}

private fun evolutionStatusLabel(status: EvolutionStatus): String = when (status) {
    EvolutionStatus.PROPOSED -> "proposta"
    EvolutionStatus.IN_EVALUATION -> "em avaliação"
    EvolutionStatus.IN_TEST -> "em teste"
    EvolutionStatus.APPROVED -> "aprovada"
    EvolutionStatus.ACTIVE -> "ativa"
    EvolutionStatus.REJECTED -> "rejeitada"
    EvolutionStatus.SUSPENDED -> "suspensa"
    EvolutionStatus.REVERTED -> "revertida"
}

@Composable
fun EvolutionCenterScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var deepConfirm by remember { mutableStateOf(false) }
    var regressionConfirm by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var deleteConfirm by remember { mutableStateOf<AdaptiveExperience?>(null) }
    var editTarget by remember { mutableStateOf<AdaptiveExperience?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editCue by remember { mutableStateOf("") }
    var editLesson by remember { mutableStateOf("") }
    var editEvidence by remember { mutableStateOf("") }
    val state by produceState<EvolutionUiState?>(initialValue = null, refresh) {
        value = withContext(Dispatchers.IO) {
            val evolutionRows = AppGraph.adaptiveEvolution.list(120, includeInactive = true)
            EvolutionUiState(
                settings = AppGraph.adaptiveIntelligence.settings(),
                experiences = AppGraph.adaptiveExperiences.list(120, includeInactive = true),
                evolution = evolutionRows,
                experiments = ExperimentationEngine(
                    AppGraph.adaptiveDb,
                    startProbe = { _, _, _, _, _, _ -> error("Experimentos são iniciados pelo chat com confirmação explícita") },
                    probeSnapshot = { null },
                ).list(40),
                evaluations = AppGraph.adaptiveEvaluation.list(limit = 40),
                comparisons = AppGraph.adaptiveEvaluation.compareModes(AppGraph.adaptiveIntelligence.recentRuns(200)),
                runs = AppGraph.adaptiveIntelligence.recentRuns(80),
                snapshots = AppGraph.adaptiveEvolution.listSnapshots(8),
                diffs = evolutionRows.mapNotNull { row -> AppGraph.adaptiveEvolution.diffWithParent(row.id)?.let { row.id to it } }.toMap(),
            )
        }
    }
    fun reload() { refresh++ }
    fun io(block: suspend () -> Unit) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { block() } }
                .onSuccess { reload() }
                .onFailure { notice = "Erro: " + (it.message ?: it.toString()) }
        }
    }

    val s = state
    if (s == null) {
        Text("Carregando Evolution Center…", modifier = Modifier.padding(16.dp))
        return
    }
    val success = s.runs.count { it.status == "FINISHED" }
    val failed = s.runs.size - success
    val measuredTokens = s.runs.sumOf { it.inputTokens + it.outputTokens }

    editTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("Editar experiência") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Título") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editCue, onValueChange = { editCue = it }, label = { Text("Quando aplicar") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editLesson, onValueChange = { editLesson = it }, label = { Text("Lição operacional") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = editEvidence, onValueChange = { editEvidence = it }, label = { Text("Evidência") }, modifier = Modifier.fillMaxWidth())
                    Text("Edição manual volta para não verificada; conteúdo malicioso fica fora da recuperação automática.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    editTarget = null
                    io {
                        if (AppGraph.adaptiveExperiences.updateContent(target.id, editTitle, editCue, editLesson, editEvidence)) notice = "Experiência editada e marcada como não verificada."
                        else notice = "Edição rejeitada: cue e lição são obrigatórios."
                    }
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("Cancelar") } },
        )
    }

    deleteConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirm = null },
            title = { Text("Excluir experiência?") },
            text = { Text("Isso remove ${target.id} e suspende melhorias derivadas dessa evidência. A ação não apaga o histórico de execuções medido.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteConfirm = null
                    io {
                        if (AppGraph.adaptiveExperiences.delete(target.id)) {
                            val n = AppGraph.adaptiveEvolution.invalidateDerivedFromExperience(target.id)
                            notice = "Experiência excluída; melhorias derivadas suspensas: $n"
                        }
                    }
                }) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { deleteConfirm = null }) { Text("Cancelar") } },
        )
    }

    if (regressionConfirm) {
        AlertDialog(
            onDismissRequest = { regressionConfirm = false },
            title = { Text("Auditar regressões medidas?") },
            text = { Text("O NEXUS compara execuções reais antes e depois de cada versão ativa. Se houver queda objetiva de sucesso ou grande aumento de tokens sem melhora, ele reverte para a versão anterior aprovada ou suspende a primeira versão problemática.") },
            confirmButton = {
                TextButton(onClick = {
                    regressionConfirm = false
                    io {
                        val actions = AppGraph.adaptiveIntelligence.auditRegressionReversions()
                        notice = if (actions.isEmpty()) "Nenhuma regressão mensurável encontrada." else actions.joinToString("\n") { "Regressão revertida em ${it.componentType}/${it.componentId}: ${it.action}" }
                    }
                }) { Text("Auditar e reverter") }
            },
            dismissButton = { TextButton(onClick = { regressionConfirm = false }) { Text("Cancelar") } },
        )
    }

    if (deepConfirm) {
        AlertDialog(
            onDismissRequest = { deepConfirm = false },
            title = { Text("Ativar evolução profunda?") },
            text = { Text("Esse modo pode executar múltiplos experimentos com modelos configurados e consumir cota paga, sempre dentro dos limites definidos. Experimentos nunca repetem efeitos externos.") },
            confirmButton = {
                TextButton(onClick = {
                    deepConfirm = false
                    io { AppGraph.adaptiveIntelligence.saveSettings(AppGraph.adaptiveIntelligence.settings().copy(mode = LearningMode.DEEP)); AdaptiveLearningWorker.schedule(context) }
                }) { Text("Ativar") }
            },
            dismissButton = { TextButton(onClick = { deepConfirm = false }) { Text("Cancelar") } },
        )
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Evolution Center", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Aprendizado operacional real: memória estruturada, recuperação seletiva, experimentos controlados, versionamento e rollback. Nada aqui altera as regras fundamentais de segurança.")
                    Text("Modo atual: " + modeLabel(s.settings.mode), fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LearningMode.entries.forEach { mode ->
                            FilterChip(
                                selected = s.settings.mode == mode,
                                onClick = {
                                    if (mode == LearningMode.DEEP && s.settings.mode != LearningMode.DEEP) deepConfirm = true
                                    else io { AppGraph.adaptiveIntelligence.saveSettings(AppGraph.adaptiveIntelligence.settings().copy(mode = mode)); AdaptiveLearningWorker.schedule(context) }
                                },
                                label = { Text(modeLabel(mode)) },
                            )
                        }
                    }
                    val costCapLabel = if (s.settings.budget.maxCostUsd <= 0.0) "sem teto de custo configurado" else "custo estimado ≤$" + s.settings.budget.maxCostUsd
                    Text("Limites: até ${s.settings.budget.maxExperimentsPerTask} experimento(s), ${s.settings.budget.maxTokensPerExperiment} tokens, ${s.settings.budget.maxMillisPerExperiment / 1000}s e ${s.settings.budget.maxToolCalls} chamadas de ferramenta por experimento; memória pré-verificada ${s.settings.budget.maxMemoryMb}MB; $costCapLabel; até ${s.settings.budget.maxParallelAgents} agentes simultâneos.")
                    Text("Orçamento por experimento: tokens, probes, tempo, ferramentas, memória e custo estimado")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2_000, 8_000, 20_000).forEach { tokens ->
                            FilterChip(selected = s.settings.budget.maxTokensPerExperiment == tokens, onClick = {
                                io { val cur = AppGraph.adaptiveIntelligence.settings(); AppGraph.adaptiveIntelligence.saveSettings(cur.copy(budget = cur.budget.copy(maxTokensPerExperiment = tokens))); AdaptiveLearningWorker.schedule(context) }
                            }, label = { Text("$tokens tok") })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 3).forEach { probes ->
                            FilterChip(selected = s.settings.budget.maxExperimentsPerTask == probes, onClick = {
                                io { val cur = AppGraph.adaptiveIntelligence.settings(); AppGraph.adaptiveIntelligence.saveSettings(cur.copy(budget = cur.budget.copy(maxExperimentsPerTask = probes))); AdaptiveLearningWorker.schedule(context) }
                            }, label = { Text("$probes probe(s)") })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(60_000L, 120_000L, 300_000L).forEach { ms ->
                            FilterChip(selected = s.settings.budget.maxMillisPerExperiment == ms, onClick = {
                                io { val cur = AppGraph.adaptiveIntelligence.settings(); AppGraph.adaptiveIntelligence.saveSettings(cur.copy(budget = cur.budget.copy(maxMillisPerExperiment = ms))); AdaptiveLearningWorker.schedule(context) }
                            }, label = { Text("${ms / 1000}s") })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(12, 24, 48).forEach { calls ->
                            FilterChip(selected = s.settings.budget.maxToolCalls == calls, onClick = {
                                io { val cur = AppGraph.adaptiveIntelligence.settings(); AppGraph.adaptiveIntelligence.saveSettings(cur.copy(budget = cur.budget.copy(maxToolCalls = calls))); AdaptiveLearningWorker.schedule(context) }
                            }, label = { Text("$calls ferramentas") })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(256, 512, 1024).forEach { mb ->
                            FilterChip(selected = s.settings.budget.maxMemoryMb == mb, onClick = {
                                io { val cur = AppGraph.adaptiveIntelligence.settings(); AppGraph.adaptiveIntelligence.saveSettings(cur.copy(budget = cur.budget.copy(maxMemoryMb = mb))); AdaptiveLearningWorker.schedule(context) }
                            }, label = { Text("${mb}MB") })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0.0, 0.05, 0.20).forEach { cost ->
                            FilterChip(selected = s.settings.budget.maxCostUsd == cost, onClick = {
                                io { val cur = AppGraph.adaptiveIntelligence.settings(); AppGraph.adaptiveIntelligence.saveSettings(cur.copy(budget = cur.budget.copy(maxCostUsd = cost))); AdaptiveLearningWorker.schedule(context) }
                            }, label = { Text(if (cost == 0.0) "sem teto custo" else "≤$${cost}") })
                        }
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Segundo plano só com Wi‑Fi", modifier = Modifier.weight(1f))
                        Switch(checked = s.settings.wifiOnlyBackground, onCheckedChange = { checked ->
                            io { AppGraph.adaptiveIntelligence.saveSettings(AppGraph.adaptiveIntelligence.settings().copy(wifiOnlyBackground = checked)); AdaptiveLearningWorker.schedule(context) }
                        })
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Segundo plano só carregando", modifier = Modifier.weight(1f))
                        Switch(checked = s.settings.chargingOnlyBackground, onCheckedChange = { checked ->
                            io { AppGraph.adaptiveIntelligence.saveSettings(AppGraph.adaptiveIntelligence.settings().copy(chargingOnlyBackground = checked)); AdaptiveLearningWorker.schedule(context) }
                        })
                    }
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Permitir transferência entre modelos", modifier = Modifier.weight(1f))
                        Switch(checked = s.settings.crossModelTransfer, onCheckedChange = { checked ->
                            io { AppGraph.adaptiveIntelligence.saveSettings(AppGraph.adaptiveIntelligence.settings().copy(crossModelTransfer = checked)) }
                        })
                    }
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Medições reais", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Execuções registradas: ${s.runs.size}; concluídas: $success; falhas/interrupções: $failed; tokens medidos: $measuredTokens.")
                    Text("Experiências armazenadas: ${s.experiences.size}; versões de harness registradas: ${s.evolution.size}; experimentos recentes: ${s.experiments.size}.")
                    if (s.comparisons.isNotEmpty()) {
                        Text("Comparação medida por modo: " + s.comparisons.joinToString("; ") { "${technicalStateLabel(it.mode)}: ${it.runs} execuções, ${(it.successRate * 100).toInt()}% sucesso, ${it.avgTokens.toInt()} tokens médios, ${it.avgTimeMs.toInt()} ms" })
                    }
                    Text("Não há indicador fictício de inteligência. Economia de tokens só será exibida quando uma comparação controlada medir essa economia.")
                }
            }
        }
        if (notice.isNotBlank()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                    Text(notice, modifier = Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
        item {
            Card {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Importar/exportar experiências", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Compatível com o formato EXPERIENCE.md quando as entradas têm cue, lesson e evidence. Credenciais são removidas; conteúdo malicioso fica em quarentena.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                val md = withContext(Dispatchers.IO) { AppGraph.adaptiveExperiences.exportExperienceMd() }
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, md)
                                }
                                context.startActivity(Intent.createChooser(send, "Exportar EXPERIENCE.md"))
                            }
                        }) { Text("Exportar") }
                        OutlinedButton(onClick = {
                            io {
                                val count = AppGraph.adaptiveExperiences.importExperienceMd(importText)
                                importText = ""
                                notice = "Importadas $count experiência(s) com evidência"
                            }
                        }, enabled = importText.isNotBlank()) { Text("Importar") }
                    }
                    OutlinedTextField(
                        value = importText,
                        onValueChange = { importText = it },
                        modifier = Modifier.fillMaxWidth().height(110.dp),
                        label = { Text("Cole EXPERIENCE.md compatível") },
                    )
                }
            }
        }
        item { Text("Experiências operacionais", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        if (s.experiences.isEmpty()) {
            item { Text("Nenhuma experiência adaptativa registrada ainda. Elas aparecem quando uma execução real gera erro/solução ou quando você pedir explicitamente para aprender.") }
        } else {
            items(s.experiences.take(40), key = { it.id }) { exp ->
                Card {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(exp.title, fontWeight = FontWeight.Bold)
                        Text("${categoryLabel(exp.category)} • ${statusLabel(exp.status)} • confiança ${confidenceLabel(exp.confidence)} • escopo ${technicalStateLabel(exp.scope)} • ativa=${yesNo(exp.active)}")
                        Text("Quando usar: " + exp.cue)
                        Text("Lição: " + exp.lesson)
                        Text("Evidência: " + exp.evidence.take(500))
                        Text("Origem: ${exp.provider}/${exp.model}; uso=${exp.useCount}, sucesso=${exp.successCount}, falha=${exp.failureCount}")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { io { AppGraph.adaptiveExperiences.updateStatus(exp.id, ExperienceStatus.CONFIRMED, "Validada manualmente no Evolution Center") } }) { Text("Validar") }
                            OutlinedButton(onClick = { io { AppGraph.adaptiveExperiences.setActive(exp.id, !exp.active) } }) { Text(if (exp.active) "Desativar" else "Ativar") }
                            OutlinedButton(onClick = { io { AppGraph.adaptiveExperiences.updateStatus(exp.id, ExperienceStatus.REJECTED, "Rejeitada manualmente no Evolution Center") } }) { Text("Rejeitar") }
                            OutlinedButton(onClick = {
                                editTitle = exp.title
                                editCue = exp.cue
                                editLesson = exp.lesson
                                editEvidence = exp.evidence
                                editTarget = exp
                            }) { Text("Editar") }
                            OutlinedButton(onClick = { deleteConfirm = exp }) { Text("Excluir") }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)); Text("Versões do harness adaptativo", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        if (s.evolution.isEmpty()) {
            item { Text("Nenhuma melhoria de prompt/guardrail/ferramenta/skill foi proposta ainda. Alterações executáveis exigem aprovação explícita.") }
        } else {
            items(s.evolution.take(40), key = { it.id }) { itemEvolution ->
                Card {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        val rolloutLabel = when (itemEvolution.metadata["rollout_scope"].orEmpty()) {
                            "adaptive_deep" -> "modos adaptativo/profundo"
                            "deep" -> "modo evolução profunda"
                            else -> "todos os modos"
                        }
                        Text("${itemEvolution.name} v${itemEvolution.version}", fontWeight = FontWeight.Bold)
                        Text("${componentTypeLabel(itemEvolution.componentType)}/${itemEvolution.componentId} • ${evolutionStatusLabel(itemEvolution.status)} • aprovação=${approvalLabel(itemEvolution.approval)} • risco=${riskLabel(itemEvolution.risk)} • ativa=${yesNo(itemEvolution.active)} • exposição=$rolloutLabel")
                        s.diffs[itemEvolution.id]?.let { Text("Comparação real com a versão anterior: $it", style = MaterialTheme.typography.bodySmall) }
                        Text(itemEvolution.content.take(700))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!itemEvolution.active && itemEvolution.approval.name != "REJECTED") {
                                OutlinedButton(onClick = { io {
                                    if (itemEvolution.approval.name != "APPROVED") AppGraph.adaptiveEvolution.approve(itemEvolution.id)
                                    EvolutionActivationController(AppGraph.adaptiveEvolution, AppGraph.agentSkills, AppGraph.selfEvolution).activate(itemEvolution.id)
                                } }) { Text("Aprovar e ativar") }
                                OutlinedButton(onClick = { io {
                                    if (itemEvolution.approval.name != "APPROVED") AppGraph.adaptiveEvolution.approve(itemEvolution.id)
                                    EvolutionActivationController(AppGraph.adaptiveEvolution, AppGraph.agentSkills, AppGraph.selfEvolution).activate(itemEvolution.id, gradual = true)
                                } }) { Text("Ativação gradual") }
                            }
                            if (!itemEvolution.active && itemEvolution.status in setOf(EvolutionStatus.PROPOSED, EvolutionStatus.APPROVED, EvolutionStatus.SUSPENDED)) {
                                OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.startEvaluation(itemEvolution.id) } }) { Text("Avaliar") }
                                OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.startTest(itemEvolution.id) } }) { Text("Testar") }
                            }
                            if (itemEvolution.status == EvolutionStatus.IN_EVALUATION) {
                                OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.completeEvaluation(itemEvolution.id, passed = true, notes = "Avaliação manual aprovada no Evolution Center") } }) { Text("Registrar avaliação aprovada") }
                                OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.completeEvaluation(itemEvolution.id, passed = false, notes = "Avaliação manual reprovada no Evolution Center") } }) { Text("Registrar avaliação reprovada") }
                            }
                            if (itemEvolution.status == EvolutionStatus.IN_TEST) {
                                OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.completeTest(itemEvolution.id, passed = true, notes = "Teste controlado aprovado no Evolution Center") } }) { Text("Registrar teste aprovado") }
                                OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.completeTest(itemEvolution.id, passed = false, notes = "Teste controlado reprovado no Evolution Center") } }) { Text("Registrar teste reprovado") }
                            }
                            if (itemEvolution.active && itemEvolution.metadata["rollout_scope"] == "adaptive_deep") {
                                OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.promoteGradualRollout(itemEvolution.id) } }) { Text("Ampliar exposição") }
                            }
                            OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.reject(itemEvolution.id) } }) { Text("Rejeitar") }
                            OutlinedButton(onClick = { io { AppGraph.adaptiveEvolution.suspend(itemEvolution.id) } }) { Text("Suspender") }
                        }
                        if (itemEvolution.active && itemEvolution.version > 1) {
                            OutlinedButton(onClick = { io { EvolutionActivationController(AppGraph.adaptiveEvolution, AppGraph.agentSkills, AppGraph.selfEvolution).rollback(itemEvolution.componentType, itemEvolution.componentId) } }) { Text("Reverter regressão") }
                        }
                    }
                }
            }
        }
        if (s.snapshots.isNotEmpty()) {
            item {
                Card {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Histórico de snapshots", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        s.snapshots.take(5).forEach { snap ->
                            Text("• ${snap.second} — ${java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.forLanguageTag("pt-BR")).format(java.util.Date(snap.third))}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(4.dp))
            Text("Avaliações objetivas", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { regressionConfirm = true }, modifier = Modifier.fillMaxWidth()) { Text("Auditar regressões medidas") }
        }
        if (s.evaluations.isNotEmpty()) {
            items(s.evaluations.take(12), key = { "eval_" + it.id }) { ev ->
                Card {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${evaluationResultLabel(ev.result)} — ${technicalStateLabel(ev.targetType)}/${ev.targetId.take(28)}", fontWeight = FontWeight.Bold)
                        Text("qualidade=${(ev.quality * 100).toInt()}% confiabilidade=${(ev.reliability * 100).toInt()}% segurança=${(ev.safety * 100).toInt()}% tokens=${ev.tokens}")
                        if (ev.details.isNotBlank()) Text(ev.details.take(700), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(4.dp)); Text("Experimentos Propose–Probe–Compose", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item {
            Text("Experimentos reais são iniciados pelo chat com a ferramenta adaptive_experiment_start para que o consumo de cota passe por confirmação explícita. Esta área mostra resultados persistidos e comparações objetivas; resposta mais longa não vence.")
        }
        if (s.experiments.isEmpty()) {
            item { Text("Nenhum experimento registrado ainda.") }
        } else {
            items(s.experiments.take(20), key = { it.id }) { exp ->
                Card {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("Experimento ${exp.id} • ${technicalStateLabel(exp.status)} • ${technicalStateLabel(exp.mode)}", fontWeight = FontWeight.Bold)
                        Text("Tarefa: " + exp.task.take(300))
                        Text("Critério: " + exp.metadata["validation_criteria"].orEmpty().take(300))
                        exp.proposals.forEach { proposal ->
                            val result = exp.results.firstOrNull { it.probeId == proposal.probeId }
                            Text("• ${proposal.name}: ${technicalStateLabel(proposal.status)}" + (result?.let { " — pontuação ${(it.score * 100).toInt()}%, tokens ${it.inputTokens + it.outputTokens}" } ?: ""))
                        }
                        if (exp.composed.isNotBlank()) Text("Composição: " + exp.composed)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(18.dp)) }
    }
}

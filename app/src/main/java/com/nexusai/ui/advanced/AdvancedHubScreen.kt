package com.nexusai.ui.advanced

import android.os.Environment
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nexusai.app.AppGraph
import com.nexusai.app.OperationMode
import com.nexusai.i18n.tr
import com.nexusai.background.AutonomousTaskService
import com.nexusai.background.TaskExecutionMode
import com.nexusai.github.GitHubClient
import com.nexusai.github.GitHubRepoInfo
import com.nexusai.memory.MemoryScope
import com.nexusai.service.NexusAIAccessibilityService
import com.nexusai.remote.RemoteServerProfile
import com.nexusai.remote.RemoteServerStore
import com.nexusai.remote.RemoteSshSupport
import com.nexusai.termux.TermuxCommandRequest
import com.nexusai.termux.TermuxStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

private enum class HubTab(val en: String, val pt: String) {
    STATUS("Status", "Status"),
    SETUP("Setup", "Configuração"),
    PROJECTS("Projects", "Projetos"),
    IDE("IDE", "IDE"),
    TERMUX("Termux", "Termux"),
    REMOTE("Remote SSH", "SSH remoto"),
    BACKGROUND("Background", "Segundo plano"),
    AGENTS("Agents", "Agentes"),
    GITHUB("GitHub", "GitHub"),
    PLUGINS("Plugins", "Plugins"),
    API("API", "API"),
    MEMORY("Memory", "Memória"),
    SECURITY("Security", "Segurança"),
    ;

    fun label(): String = hubTr(en, pt)
}


private enum class HubSection(val en: String, val pt: String, val tabs: List<HubTab>) {
    PROJECTS("Projects", "Projetos", listOf(HubTab.PROJECTS, HubTab.IDE, HubTab.GITHUB)),
    AGENTS("Agents", "Agentes", listOf(HubTab.AGENTS)),
    AUTOMATIONS("Automations", "Automações", listOf(HubTab.TERMUX, HubTab.REMOTE, HubTab.BACKGROUND)),
    CONNECTIONS("Connections", "Conexões", listOf(HubTab.SETUP, HubTab.PLUGINS, HubTab.API)),
    MEMORY("Memory", "Memória", listOf(HubTab.MEMORY)),
    SETTINGS("Settings", "Configurações", listOf(HubTab.STATUS, HubTab.SECURITY)),
    ;

    fun label(): String = hubTr(en, pt)
}

private fun hubTr(en: String, pt: String): String = tr(en, en, pt)

private fun scopeLabel(scope: MemoryScope): String = when (scope) {
    MemoryScope.GLOBAL -> hubTr("GLOBAL", "GLOBAL")
    MemoryScope.PROJECT -> hubTr("PROJECT", "PROJETO")
    MemoryScope.AGENT -> hubTr("AGENT", "AGENTE")
    MemoryScope.DECISION -> hubTr("DECISION", "DECISÃO")
    MemoryScope.SOLVED_ISSUE -> hubTr("SOLVED_ISSUE", "PROBLEMA_RESOLVIDO")
    MemoryScope.EPISODIC -> hubTr("EPISODIC", "EPISÓDICA")
    MemoryScope.PROCEDURAL -> hubTr("PROCEDURAL", "PROCEDURAL")
}


private data class HubFeature(
    val section: HubSection,
    val tab: HubTab,
    val en: String,
    val pt: String,
    val keywords: String,
)

private val HUB_FEATURES = listOf(
    HubFeature(HubSection.SETTINGS, HubTab.STATUS, "Status diagnostics execution mode API usage", "Status diagnóstico modo de execução consumo de API", "connected permissions errors test repair model cost"),
    HubFeature(HubSection.SETTINGS, HubTab.SETUP, "Automatic setup assistant", "Assistente automático de configuração", "termux accessibility github mcp api permissions"),
    HubFeature(HubSection.PROJECTS, HubTab.PROJECTS, "Projects checkpoints coding plans", "Projetos checkpoints planos de código", "analyze build test verify minecraft"),
    HubFeature(HubSection.PROJECTS, HubTab.IDE, "Static project security audit", "Auditoria estática de segurança do projeto", "hardcoded secrets shell eval weak crypto http exported permissions scan"),
    HubFeature(HubSection.PROJECTS, HubTab.IDE, "Offline semantic code index retrieval", "Índice semântico offline de código recuperação", "source chunks embeddings search tokens project dependencies"),
    HubFeature(HubSection.PROJECTS, HubTab.IDE, "Code editor files syntax validation", "Editor de código arquivos validação de sintaxe", "write read edit backup json xml project multi tabs syntax highlighting find"),
    HubFeature(HubSection.PROJECTS, HubTab.GITHUB, "GitHub repositories pull requests actions artifacts", "GitHub repositórios pull requests actions artefatos", "cloud build workflow issue commit branch"),
    HubFeature(HubSection.AUTOMATIONS, HubTab.TERMUX, "Termux terminal processes commands", "Termux terminal processos comandos", "shell python compile install cancel stdout stderr"),
    HubFeature(HubSection.AUTOMATIONS, HubTab.REMOTE, "SSH remote computers worker scp monitoring", "SSH computadores remotos worker scp monitoramento", "server vps upload download cpu ram disk persistent"),
    HubFeature(HubSection.AUTOMATIONS, HubTab.BACKGROUND, "Persistent autonomous background tasks", "Tarefas autônomas persistentes em segundo plano", "queue checkpoints pause resume cancel battery network"),
    HubFeature(HubSection.AUTOMATIONS, HubTab.AGENTS, "Multiagent profiles delegation cost limits", "Perfis multiagente delegação limites de custo", "supervisor programmer researcher reviewer tester android visual"),
    HubFeature(HubSection.CONNECTIONS, HubTab.PLUGINS, "Advanced Extensions plugin catalog", "Catálogo de extensões Advanced Extensions", "install manifest minecraft android remote web data local ai security database document browser"),
    HubFeature(HubSection.AUTOMATIONS, HubTab.TERMUX, "Isolated browser automation WebView", "Automação isolada de navegador WebView", "browser web page click fill extract links no chrome cookies"),
    HubFeature(HubSection.CONNECTIONS, HubTab.API, "Local API webhooks web panel tasks agents security", "API local webhooks painel web tarefas agentes segurança", "token pause cancel progress external automation"),
    HubFeature(HubSection.MEMORY, HubTab.MEMORY, "Semantic scoped memory search edit export", "Memória semântica por escopo pesquisa edição exportação", "episodic procedural embeddings project agent decisions"),
    HubFeature(HubSection.SETTINGS, HubTab.SECURITY, "Security audit keystore permissions", "Segurança auditoria keystore permissões", "logs secrets prompt injection confirmations"),
)

/**
 * Central Jetpack Compose hub for NEXUS AI 1.0.
 * Every control is backed by live AppGraph stores and services (zero mock/decorative buttons).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedHubScreen(
    onBack: () -> Unit,
    onOpenConnectors: () -> Unit,
    onRunPromptInChat: (String) -> Unit,
) {
    var selectedSectionIndex by remember { mutableIntStateOf(0) }
    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var featureQuery by remember { mutableStateOf("") }
    val sections = HubSection.entries
    val section = sections[selectedSectionIndex.coerceIn(0, sections.lastIndex)]
    val tabs = section.tabs
    val tabIndex = selectedTabIndex.coerceIn(0, tabs.lastIndex)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(hubTr("NEXUS AI Hub", "Central NEXUS AI")) },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text(hubTr("Back", "Voltar")) }
                },
                actions = {
                    TextButton(onClick = onOpenConnectors) { Text("MCP") }
                },
            )
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad),
        ) {
            ScrollableTabRow(selectedTabIndex = selectedSectionIndex, edgePadding = 12.dp) {
                sections.forEachIndexed { idx, item ->
                    Tab(
                        selected = selectedSectionIndex == idx,
                        onClick = {
                            selectedSectionIndex = idx
                            selectedTabIndex = 0
                        },
                        text = { Text(item.label(), fontWeight = FontWeight.SemiBold) },
                    )
                }
            }
            ScrollableTabRow(selectedTabIndex = tabIndex, edgePadding = 12.dp) {
                tabs.forEachIndexed { idx, tab ->
                    Tab(
                        selected = tabIndex == idx,
                        onClick = { selectedTabIndex = idx },
                        text = { Text(tab.label()) },
                    )
                }
            }
            OutlinedTextField(
                value = featureQuery,
                onValueChange = { featureQuery = it },
                label = { Text(hubTr("Search features", "Pesquisar funcionalidades")) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                singleLine = true,
            )
            if (featureQuery.isNotBlank()) {
                val q = featureQuery.trim()
                val matches = HUB_FEATURES.filter { f ->
                    f.en.contains(q, true) || f.pt.contains(q, true) || f.keywords.contains(q, true)
                }.take(5)
                Column(modifier = Modifier.padding(horizontal = 12.dp)) {
                    matches.forEach { f ->
                        TextButton(onClick = {
                            selectedSectionIndex = sections.indexOf(f.section)
                            selectedTabIndex = f.section.tabs.indexOf(f.tab).coerceAtLeast(0)
                            featureQuery = ""
                        }) {
                            Text(hubTr(f.en, f.pt) + " — " + f.section.label() + "/" + f.tab.label(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (matches.isEmpty()) Text(hubTr("No feature found.", "Nenhuma funcionalidade encontrada."), style = MaterialTheme.typography.bodySmall)
                }
            }
            when (tabs[tabIndex]) {
                HubTab.STATUS -> StatusTab()
                HubTab.SETUP -> SetupTab(onOpenConnectors)
                HubTab.PROJECTS -> ProjectsTab(onRunPromptInChat)
                HubTab.IDE -> IdeTab()
                HubTab.TERMUX -> TermuxTab()
                HubTab.REMOTE -> RemoteSshTab()
                HubTab.BACKGROUND -> BackgroundTab()
                HubTab.AGENTS -> AgentsTab()
                HubTab.GITHUB -> GitHubTab()
                HubTab.PLUGINS -> PluginsTab()
                HubTab.API -> LocalApiTab()
                HubTab.MEMORY -> MemoryTab()
                HubTab.SECURITY -> SecurityTab()
            }
        }
    }
}


@Composable
private fun StatusTab() {
    val scope = rememberCoroutineScope()
    val accessibility by NexusAIAccessibilityService.connected.collectAsState()
    val servers by AppGraph.connectors.store.servers.collectAsState()
    val google by AppGraph.connectors.store.google.collectAsState()
    val tasks by AppGraph.backgroundTasks.tasks.collectAsState()
    val agents by AppGraph.multiAgent.settings.collectAsState()
    val memories by AppGraph.scopedMemory.entries.collectAsState()
    val auditEvents by AppGraph.audit.events.collectAsState()
    var termux by remember { mutableStateOf<TermuxStatus?>(null) }
    var modelReady by remember { mutableStateOf<Boolean?>(null) }
    var githubReady by remember { mutableStateOf<Boolean?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var usageSummary by remember { mutableStateOf("") }
    var currentProvider by remember { mutableStateOf("") }
    var currentModel by remember { mutableStateOf("") }
    var toolLimitInput by remember { mutableStateOf("128") }
    var effectiveToolLimit by remember { mutableStateOf(128) }
    val operationMode by AppGraph.settings.operationMode.collectAsState(initial = OperationMode.BALANCED)
    val autonomyLevel by AppGraph.settings.autonomyLevel.collectAsState(initial = 2)
    val modelFallback by AppGraph.settings.modelFallback.collectAsState(initial = false)
    val economyMode by AppGraph.settings.economyMode.collectAsState(initial = false)
    val appLanguage by AppGraph.settings.appLanguage.collectAsState(initial = "auto")
    val shareConnection by AppGraph.settings.shareConnectionWithAgents.collectAsState(initial = true)
    val tokenPanel by com.nexusai.model.TokenBudgetManager.panel.collectAsState()
    var itpmInput by remember { mutableStateOf("") }
    var tpmInput by remember { mutableStateOf("") }
    var rpmInput by remember { mutableStateOf("") }
    var rpdInput by remember { mutableStateOf("") }

    suspend fun refresh() {
        AppGraph.connectors.store.load()
        AppGraph.backgroundTasks.load()
        AppGraph.multiAgent.load()
        AppGraph.scopedMemory.load()
        AppGraph.audit.load()
        termux = runCatching { AppGraph.termuxBridge.status() }.getOrNull()
        modelReady = runCatching { AppGraph.runner.resolveBackend() != null }.getOrDefault(false)
        githubReady = runCatching { !AppGraph.settings.readSecret(GitHubClient.SECRET_NAME).isNullOrBlank() }.getOrDefault(false)
        currentProvider = runCatching { AppGraph.settings.authMode.first().name }.getOrDefault("?")
        currentModel = runCatching {
            val mode = AppGraph.settings.authMode.first()
            AppGraph.settings.modelFor(mode).first()
        }.getOrDefault("")
        effectiveToolLimit = runCatching {
            val mode = AppGraph.settings.authMode.first()
            val model = AppGraph.settings.modelFor(mode).first()
            AppGraph.settings.effectiveToolLimit(mode, model)
        }.getOrDefault(128)
        runCatching {
            val mode = AppGraph.settings.authMode.first()
            val model = AppGraph.settings.modelFor(mode).first()
            val limits = AppGraph.settings.effectiveRateLimits(mode, model)
            itpmInput = limits.inputTokensPerMinute.takeIf { it > 0 }?.toString() ?: ""
            tpmInput = limits.totalTokensPerMinute.takeIf { it > 0 }?.toString() ?: ""
            rpmInput = limits.requestsPerMinute.takeIf { it > 0 }?.toString() ?: ""
            rpdInput = limits.requestsPerDay.takeIf { it > 0 }?.toString() ?: ""
        }
        usageSummary = runCatching {
            AppGraph.usage.daily(7).joinToString("\n") { day ->
                "${day.date}: ${day.total} requests, in=${day.inputTokens}, out=${day.outputTokens}"
            }
        }.getOrDefault("")
    }

    LaunchedEffect(Unit) { refresh() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Operational Status & Diagnostics", "Status operacional e diagnóstico"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Execution mode", "Modo de execução"), style = MaterialTheme.typography.labelLarge)
                    val modeLabels = mapOf(
                        OperationMode.FAST to ("Fast" to "Rápido"),
                        OperationMode.BALANCED to ("Balanced" to "Equilibrado"),
                        OperationMode.ADVANCED to ("Advanced" to "Avançado"),
                        OperationMode.MULTIAGENT to ("Multiagent" to "Multiagente"),
                        OperationMode.DEVELOPMENT to ("Development" to "Desenvolvimento"),
                        OperationMode.AUTONOMOUS to ("Autonomous" to "Autônomo"),
                        OperationMode.CUSTOM to ("Custom" to "Personalizado"),
                    )
                    listOf(
                        listOf(OperationMode.FAST, OperationMode.BALANCED, OperationMode.ADVANCED, OperationMode.MULTIAGENT),
                        listOf(OperationMode.DEVELOPMENT, OperationMode.AUTONOMOUS, OperationMode.CUSTOM),
                    ).forEach { rowModes ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            rowModes.forEach { mode ->
                                val label = modeLabels.getValue(mode)
                                FilterChip(
                                    selected = operationMode == mode,
                                    onClick = { scope.launch { AppGraph.settings.setOperationMode(mode) } },
                                    label = { Text(hubTr(label.first, label.second), style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                    Text(hubTr("The selected mode changes model effort, web search, step budget and operational instructions.", "O modo selecionado altera esforço do modelo, pesquisa web, limite de etapas e instruções operacionais."), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Autonomy level", "Nível de autonomia"), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(1 to ("Supervised" to "Supervisionado"), 2 to ("Balanced" to "Equilibrado"), 3 to ("Prolonged" to "Prolongado")).forEach { (level, label) ->
                            FilterChip(
                                selected = autonomyLevel == level,
                                onClick = { scope.launch { AppGraph.settings.setAutonomyLevel(level) } },
                                label = { Text(hubTr(label.first, label.second), style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    Text(hubTr("Autonomy changes the step budget and checkpoint/recovery instructions; confirmations, risk gates and safety restrictions stay active.", "A autonomia altera o limite de etapas e instruções de checkpoint/recuperação; confirmações, proteções de risco e restrições de segurança continuam ativas."), style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text(hubTr("Tool schema budget", "Limite de ferramentas enviadas"), style = MaterialTheme.typography.labelLarge)
                    Text(hubTr("Provider/model", "Provedor/modelo") + ": $currentProvider / $currentModel", style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Effective cap: $effectiveToolLimit. The full registry remains available through runtime discovery instead of being sent at once.", "Limite efetivo: $effectiveToolLimit. O registro completo continua disponível por descoberta em execução, sem ser enviado de uma vez."), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(hubTr("Share connection with agents", "Compartilhar conexão com os agentes"), modifier = Modifier.weight(1f))
                        Switch(
                            checked = shareConnection,
                            onCheckedChange = { enabled -> scope.launch { AppGraph.settings.setShareConnectionWithAgents(enabled) } },
                        )
                    }
                    Text(hubTr("When enabled, an agent without its own provider reuses the app's authenticated connection; model overrides can still differ. Disable it to require explicit per-agent providers.", "Quando ativado, um agente sem provedor próprio reutiliza a conexão autenticada do aplicativo; os modelos ainda podem ser diferentes. Desative para exigir provedores explícitos por agente."), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = toolLimitInput,
                            onValueChange = { toolLimitInput = it.filter(Char::isDigit).take(3) },
                            label = { Text(hubTr("Provider/model cap", "Limite provedor/modelo")) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                        )
                        Button(onClick = {
                            scope.launch {
                                val mode = AppGraph.settings.authMode.first()
                                val model = AppGraph.settings.modelFor(mode).first()
                                AppGraph.settings.setToolLimit(mode, model, toolLimitInput.toIntOrNull())
                                refresh()
                            }
                        }) { Text(hubTr("Save", "Salvar")) }
                    }
                    val toolDiag by com.nexusai.agent.ToolExecutor.diagnostics.collectAsState()
                    Text(hubTr("Registered/selected/sent-cap: ${toolDiag.registered}/${toolDiag.selected}/${toolDiag.cap}", "Registradas/selecionadas/limite enviado: ${toolDiag.registered}/${toolDiag.selected}/${toolDiag.cap}"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    HorizontalDivider()
                    Text(hubTr("Interface language", "Idioma da interface"), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("auto" to hubTr("Automatic", "Automático"), "pt" to "Português", "en" to "English").forEach { (value, label) ->
                            FilterChip(
                                selected = appLanguage == value,
                                onClick = { scope.launch { AppGraph.settings.setAppLanguage(value) } },
                                label = { Text(label) },
                            )
                        }
                    }
                    Text(hubTr("Portuguese uses the built-in offline translation catalog; dynamic proper names and values remain unchanged.", "O português usa o catálogo offline integrado; nomes próprios e valores dinâmicos permanecem inalterados."), style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text(hubTr("Token budget and request composition", "Orçamento de tokens e composição da requisição"), style = MaterialTheme.typography.labelLarge)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(hubTr("Economy mode", "Modo econômico"), style = MaterialTheme.typography.bodyMedium)
                            Text(hubTr("Uses stricter local budgeting and compaction for free or tightly limited APIs.", "Usa orçamento local e compactação mais rígidos para APIs gratuitas ou muito limitadas."), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = economyMode, onCheckedChange = { scope.launch { AppGraph.settings.setEconomyMode(it) } })
                    }
                    Text(hubTr("Leave a field empty for provider default/unlimited. Groq-compatible qwen endpoints default to 7000 ITPM/TPM, 30 RPM and 14400 RPD.", "Deixe um campo vazio para padrão do provedor/ilimitado. Endpoints Groq compatíveis qwen usam por padrão 7000 ITPM/TPM, 30 RPM e 14400 RPD."), style = MaterialTheme.typography.bodySmall)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = itpmInput, onValueChange = { itpmInput = it.filter(Char::isDigit).take(6) }, label = { Text("ITPM") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(value = tpmInput, onValueChange = { tpmInput = it.filter(Char::isDigit).take(6) }, label = { Text("TPM") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(value = rpmInput, onValueChange = { rpmInput = it.filter(Char::isDigit).take(5) }, label = { Text("RPM") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(value = rpdInput, onValueChange = { rpdInput = it.filter(Char::isDigit).take(6) }, label = { Text("RPD") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    }
                    Button(onClick = {
                        scope.launch {
                            val mode = AppGraph.settings.authMode.first()
                            val model = AppGraph.settings.modelFor(mode).first()
                            AppGraph.settings.setRateLimit(mode, model, "itpm", itpmInput.toIntOrNull())
                            AppGraph.settings.setRateLimit(mode, model, "tpm", tpmInput.toIntOrNull())
                            AppGraph.settings.setRateLimit(mode, model, "rpm", rpmInput.toIntOrNull())
                            AppGraph.settings.setRateLimit(mode, model, "rpd", rpdInput.toIntOrNull())
                            refresh()
                        }
                    }) { Text(hubTr("Save token limits", "Salvar limites de tokens")) }
                    Text(hubTr("Estimated request: total ${tokenPanel.fitted.inputTotal} (before ${tokenPanel.breakdown.inputTotal}) · instructions ${tokenPanel.fitted.instructions}, conversation ${tokenPanel.fitted.conversation}, memory ${tokenPanel.fitted.memory}, tools ${tokenPanel.fitted.tools}, images ${tokenPanel.fitted.images}, reasoning ${tokenPanel.fitted.reasoning}", "Requisição estimada: total ${tokenPanel.fitted.inputTotal} (antes ${tokenPanel.breakdown.inputTotal}) · instruções ${tokenPanel.fitted.instructions}, conversa ${tokenPanel.fitted.conversation}, memória ${tokenPanel.fitted.memory}, ferramentas ${tokenPanel.fitted.tools}, imagens ${tokenPanel.fitted.images}, raciocínio ${tokenPanel.fitted.reasoning}"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    Text(hubTr("Shared minute/day use: in=${tokenPanel.minuteInput}, total=${tokenPanel.minuteTotal}, rpm=${tokenPanel.minuteRequests}, rpd=${tokenPanel.dayRequests}. Compactions: ${tokenPanel.actions.joinToString().ifBlank { "none" }}", "Uso compartilhado minuto/dia: entrada=${tokenPanel.minuteInput}, total=${tokenPanel.minuteTotal}, rpm=${tokenPanel.minuteRequests}, rpd=${tokenPanel.dayRequests}. Compactações: ${tokenPanel.actions.joinToString().ifBlank { "nenhuma" }}"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(hubTr("Provider fallback", "Fallback entre provedores"), style = MaterialTheme.typography.bodyMedium)
                            Text(hubTr("Try other configured providers only when failure happens before output. Off by default because prompts may be sent to another configured provider.", "Tenta outros provedores configurados somente quando a falha ocorre antes da saída. Desligado por padrão porque prompts podem ser enviados a outro provedor configurado."), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = modelFallback, onCheckedChange = { scope.launch { AppGraph.settings.setModelFallback(it) } })
                    }
                    Button(
                        enabled = !refreshing,
                        onClick = {
                            refreshing = true
                            scope.launch {
                                refresh()
                                refreshing = false
                            }
                        },
                    ) { Text(hubTr(if (refreshing) "Refreshing..." else "Run diagnostics", if (refreshing) "Atualizando..." else "Executar diagnóstico")) }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DiagnosticLine(hubTr("AI provider", "Provedor de IA"), modelReady?.let { if (it) hubTr("configured", "configurado") else hubTr("not configured", "não configurado") } ?: "...")
                    DiagnosticLine(hubTr("Accessibility service", "Serviço de acessibilidade"), if (accessibility) hubTr("connected", "conectado") else hubTr("disabled", "desativado"))
                    DiagnosticLine(hubTr("Termux", "Termux"), termux?.let {
                        hubTr(
                            "installed=${it.termuxInstalled}, RUN_COMMAND=${it.runCommandPermissionGranted}, bridge=${it.httpBridgeReachable}",
                            "instalado=${it.termuxInstalled}, RUN_COMMAND=${it.runCommandPermissionGranted}, ponte=${it.httpBridgeReachable}",
                        )
                    } ?: hubTr("unavailable", "indisponível"))
                    DiagnosticLine(hubTr("GitHub token", "Token do GitHub"), githubReady?.let { if (it) hubTr("saved encrypted", "salvo criptografado") else hubTr("missing", "ausente") } ?: "...")
                    DiagnosticLine(hubTr("MCP servers", "Servidores MCP"), hubTr("${servers.size} configured (${servers.count { it.enabled }} enabled)", "${servers.size} configurados (${servers.count { it.enabled }} ativos)"))
                    DiagnosticLine(hubTr("Google connector", "Conector Google"), if (google?.connected == true) hubTr("connected", "conectado") else hubTr("not connected", "não conectado"))
                    DiagnosticLine(hubTr("Background tasks", "Tarefas em segundo plano"), hubTr("${tasks.size} total, ${tasks.count { it.status.name == "RUNNING" || it.status.name == "QUEUED" }} active", "${tasks.size} no total, ${tasks.count { it.status.name == "RUNNING" || it.status.name == "QUEUED" }} ativas"))
                    DiagnosticLine(hubTr("Agents", "Agentes"), hubTr("${agents.profiles.count { it.enabled }} enabled, ${agents.profiles.count { it.state.name == "RUNNING" }} running", "${agents.profiles.count { it.enabled }} ativos, ${agents.profiles.count { it.state.name == "RUNNING" }} executando"))
                    DiagnosticLine(hubTr("Scoped memories", "Memórias por escopo"), memories.size.toString())
                    DiagnosticLine(hubTr("Audit events", "Eventos de auditoria"), auditEvents.size.toString())
                    DiagnosticLine(hubTr("API consumption (7 days)", "Consumo de APIs (7 dias)"), if (usageSummary.isBlank()) hubTr("no recorded usage", "sem uso registrado") else hubTr("recorded below", "registrado abaixo"))
                }
            }
        }
        if (usageSummary.isNotBlank()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(hubTr("API consumption history", "Histórico de consumo de APIs"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(usageSummary, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hubTr("Recommended next actions", "Próximas ações recomendadas"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (!accessibility) Text(hubTr("• Enable the Accessibility Service before using visual Android control.", "• Ative o Serviço de Acessibilidade antes de usar controle visual do Android."), style = MaterialTheme.typography.bodySmall)
                    if (modelReady == false) Text(hubTr("• Configure an AI provider in the app settings before running agents.", "• Configure um provedor de IA nas configurações do aplicativo antes de executar agentes."), style = MaterialTheme.typography.bodySmall)
                    if (termux?.termuxInstalled == false) Text(hubTr("• Install/open Termux and enable allow-external-apps for terminal tools.", "• Instale/abra o Termux e ative allow-external-apps para ferramentas de terminal."), style = MaterialTheme.typography.bodySmall)
                    if (githubReady == false) Text(hubTr("• Save a GitHub token in the GitHub tab if cloud builds and repository tools are needed.", "• Salve um token do GitHub na aba GitHub se precisar de compilações na nuvem e ferramentas de repositório."), style = MaterialTheme.typography.bodySmall)
                    if (servers.isEmpty()) Text(hubTr("• Add an MCP server in Connectors if you want external tools.", "• Adicione um servidor MCP em Connectors se quiser ferramentas externas."), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun ProjectsTab(onRunPromptInChat: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val projects by AppGraph.projects.projects.collectAsState()
    var name by remember { mutableStateOf("") }
    var dir by remember { mutableStateOf(File(Environment.getExternalStorageDirectory(), "NexusAIProjects").absolutePath) }
    var repo by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { AppGraph.projects.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("New / Import Project", "Novo / Importar projeto"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(hubTr("Project name", "Nome do projeto")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = dir, onValueChange = { dir = it }, label = { Text(hubTr("Local directory", "Diretório local")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text(hubTr("GitHub repo (optional owner/name)", "Repositório GitHub (opcional dono/nome)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                val rec = AppGraph.projects.createOrImport(name.ifBlank { "NewProject" }, dir, "", repo)
                                AppGraph.audit.record("TOOL", "project_create", "${rec.name} (${rec.type}) at ${rec.localDir}")
                                status = hubTr("Saved project '${rec.name}' (${rec.type})", "Projeto '${rec.name}' salvo (${rec.type})")
                                name = ""
                            }
                        }) { Text(hubTr("Create / Import", "Criar / Importar")) }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val addonName = name.ifBlank { "MyBedrockAddon" }
                                val target = File(dir, addonName).absolutePath
                                val msg = AppGraph.codingEngine.scaffoldBedrockAddon(target, addonName, "Bedrock Add-on")
                                AppGraph.projects.createOrImport(addonName, target, "Minecraft Bedrock Add-on", repo)
                                status = msg
                            }
                        }) { Text(hubTr("Scaffold Bedrock", "Criar base Bedrock")) }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(projects, key = { it.id }) { p ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${p.name} (${p.type})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(p.localDir, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    if (p.githubRepo.isNotBlank()) Text(hubTr("GitHub: ${p.githubRepo}", "GitHub: ${p.githubRepo}"), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Languages: ${p.languages.joinToString().ifEmpty { "-" }} | Checkpoints: ${p.checkpoints.size}", "Linguagens: ${p.languages.joinToString().ifEmpty { "-" }} | Checkpoints: ${p.checkpoints.size}"), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            onRunPromptInChat(hubTr("Analyze project '${p.name}' at ${p.localDir} and summarize structure, dependencies, and next steps.", "Analise o projeto '${p.name}' em ${p.localDir} e resuma estrutura, dependências e próximos passos."))
                        }) { Text(hubTr("Open in Agent", "Abrir no agente")) }
                        TextButton(onClick = { scope.launch { AppGraph.projects.delete(p.id) } }) { Text(hubTr("Remove", "Remover")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TermuxTab() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<TermuxStatus?>(null) }
    var tokenInput by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("uname -a && python3 --version") }
    var output by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { status = AppGraph.termuxBridge.status() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hubTr("Termux Direct Bridge", "Ponte direta do Termux"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val st = status
                    Text(hubTr("Termux installed: ${st?.termuxInstalled ?: "..."} | RUN_COMMAND perm: ${st?.runCommandPermissionGranted ?: "..."}", "Termux instalado: ${st?.termuxInstalled ?: "..."} | permissão RUN_COMMAND: ${st?.runCommandPermissionGranted ?: "..."}"))
                    Text(hubTr("HTTP Bridge (${st?.httpBridgeUrl ?: "http://127.0.0.1:18765"}): ${if (st?.httpBridgeReachable == true) "CONNECTED" else "OFFLINE"}", "Ponte HTTP (${st?.httpBridgeUrl ?: "http://127.0.0.1:18765"}): ${if (st?.httpBridgeReachable == true) "CONECTADA" else "OFFLINE"}"))
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text(hubTr("Termux Bridge Bearer Token", "Token Bearer da ponte Termux")) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                if (tokenInput.isNotBlank()) {
                                    AppGraph.settings.writeSecret("termux_bridge_token", tokenInput.trim())
                                    AppGraph.audit.record("TERMUX", "save_token", "Updated encrypted Termux bridge token")
                                    tokenInput = ""
                                }
                                status = AppGraph.termuxBridge.status()
                            }
                        }) { Text(hubTr("Save & Test", "Salvar e testar")) }
                        OutlinedButton(onClick = {
                            scope.launch { status = AppGraph.termuxBridge.status() }
                        }) { Text(hubTr("Refresh Status", "Atualizar status")) }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Direct Terminal Runner", "Terminal direto"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = command,
                        onValueChange = { command = it },
                        label = { Text(hubTr("Shell command", "Comando shell")) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = !running && command.isNotBlank(),
                        onClick = {
                            scope.launch {
                                running = true
                                output = hubTr("Running...", "Executando...")
                                val res = runCatching {
                                    AppGraph.termuxBridge.execute(TermuxCommandRequest(command = command))
                                }.getOrElse { e ->
                                    output = hubTr("Error: ${e.message}", "Erro: ${e.message}")
                                    running = false
                                    return@launch
                                }
                                AppGraph.audit.record("TERMUX", "exec", "exit=${res.exitCode} cmd=$command")
                                output = res.formatForAgent()
                                running = false
                            }
                        },
                    ) { Text(if (running) hubTr("Running...", "Executando...") else hubTr("Execute in Termux", "Executar no Termux")) }
                    if (output.isNotBlank()) {
                        Text(output, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun BackgroundTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tasks by AppGraph.backgroundTasks.tasks.collectAsState()
    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var headless by remember { mutableStateOf(true) }
    var priorityText by remember { mutableStateOf("0") }
    var recurrenceText by remember { mutableStateOf("0") }
    var delayText by remember { mutableStateOf("0") }

    LaunchedEffect(Unit) { AppGraph.backgroundTasks.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Persistent Background Task Queue", "Fila persistente de tarefas em segundo plano"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(hubTr("Task title", "Título da tarefa")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = prompt, onValueChange = { prompt = it }, label = { Text(hubTr("Autonomous task prompt", "Instrução da tarefa autônoma")) }, modifier = Modifier.fillMaxWidth())
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = headless, onClick = { headless = true }, label = { Text(hubTr("HEADLESS (Screen-off OK)", "HEADLESS (funciona com tela apagada)")) })
                        FilterChip(selected = !headless, onClick = { headless = false }, label = { Text("UI_DEPENDENT") })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = priorityText, onValueChange = { priorityText = it }, label = { Text(hubTr("Priority", "Prioridade")) }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = recurrenceText, onValueChange = { recurrenceText = it }, label = { Text(hubTr("Repeat min", "Repetir min")) }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = delayText, onValueChange = { delayText = it }, label = { Text(hubTr("Delay min", "Atraso min")) }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = prompt.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    AppGraph.backgroundTasks.enqueue(
                                        title = title.ifBlank { prompt.take(36) },
                                        prompt = prompt,
                                        executionMode = if (headless) TaskExecutionMode.HEADLESS else TaskExecutionMode.UI_DEPENDENT,
                                        priority = priorityText.toIntOrNull() ?: 0,
                                        recurrenceMinutes = recurrenceText.toIntOrNull() ?: 0,
                                        delayMinutes = delayText.toIntOrNull() ?: 0,
                                    )
                                    AutonomousTaskService.start(context)
                                    title = ""
                                    prompt = ""
                                }
                            },
                        ) { Text(hubTr("Enqueue & Start", "Enfileirar e iniciar")) }
                        OutlinedButton(onClick = { AutonomousTaskService.start(context) }) { Text(hubTr("Resume Service", "Retomar serviço")) }
                    }
                }
            }
        }
        items(tasks, key = { it.id }) { t ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${t.title} [${t.status}]", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("${t.executionMode} | ${t.progressPercent}% | priority=${t.priority} | recurrence=${if (t.recurrenceMinutes > 0) "${t.recurrenceMinutes}m" else "off"} | Checkpoints: ${t.checkpoints.size}", style = MaterialTheme.typography.bodySmall)
                    if (!t.lastError.isNullOrBlank()) Text(hubTr("Note: ${t.lastError}", "Observação: ${t.lastError}"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scope.launch { AppGraph.backgroundTasks.pause(t.id) } }) { Text(hubTr("Pause", "Pausar")) }
                        OutlinedButton(onClick = {
                            scope.launch {
                                AppGraph.backgroundTasks.resume(t.id)
                                AutonomousTaskService.start(context)
                            }
                        }) { Text(hubTr("Resume", "Continuar")) }
                        TextButton(onClick = { scope.launch { AppGraph.backgroundTasks.cancel(t.id) } }) { Text(hubTr("Cancel", "Cancelar")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentsTab() {
    val scope = rememberCoroutineScope()
    val cfg by AppGraph.multiAgent.settings.collectAsState()
    val shareConnection by AppGraph.settings.shareConnectionWithAgents.collectAsState(initial = true)
    val activities by AppGraph.multiAgent.activity.collectAsState()
    val agentMessages by AppGraph.multiAgent.messages.collectAsState()

    LaunchedEffect(Unit) { AppGraph.multiAgent.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Multi-Agent Orchestration", "Orquestração multiagente"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(hubTr("Single-Agent Mode (lower cost)", "Modo de agente único (menor custo)"), modifier = Modifier.weight(1f))
                        Switch(
                            checked = cfg.singleAgentMode,
                            onCheckedChange = { enabled -> scope.launch { AppGraph.multiAgent.setSingleAgentMode(enabled) } },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(hubTr("Substitute failed agents once, preserving progress", "Substituir agentes com falha uma vez, preservando progresso"), modifier = Modifier.weight(1f))
                        Switch(
                            checked = cfg.autoSubstituteFailedAgents,
                            onCheckedChange = { enabled -> scope.launch { AppGraph.multiAgent.setAutoSubstituteFailedAgents(enabled) } },
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(hubTr("Max concurrent agents (A54 tuned): ${cfg.maxConcurrentAgents}", "Máximo de agentes simultâneos (ajustado ao A54): ${cfg.maxConcurrentAgents}"))
                    Text(hubTr("Complex chat tasks can use agent_orchestrate for automatic specialist selection, collective memory, independent review and bounded autocorrection. agent_team_benchmark compares one agent versus a team with real cost after confirmation.", "Tarefas complexas no chat podem usar agent_orchestrate para seleção automática de especialistas, memória coletiva, revisão independente e autocorreção limitada. agent_team_benchmark compara um agente com uma equipe usando custo real após confirmação."), style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { scope.launch { AppGraph.multiAgent.setMaxConcurrentAgents(cfg.maxConcurrentAgents - 1) } }) { Text("-") }
                        OutlinedButton(onClick = { scope.launch { AppGraph.multiAgent.setMaxConcurrentAgents(cfg.maxConcurrentAgents + 1) } }) { Text("+") }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hubTr("Real-time agent activity", "Atividade dos agentes em tempo real"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (activities.isEmpty()) {
                        Text(hubTr("No delegated agent activity yet. Run agent_delegate or agent_orchestrate in chat.", "Ainda não há atividade delegada. Execute agent_delegate ou agent_orchestrate no chat."), style = MaterialTheme.typography.bodySmall)
                    } else {
                        activities.take(12).forEach { event ->
                            val status = when (event.success) { true -> "OK"; false -> "ERRO"; else -> "…" }
                            Text("$status ${event.agentId} · ${event.kind} · ${event.title}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            val bits = listOfNotNull(
                                if (event.toolName.isNotBlank()) "tool=${event.toolName}" else null,
                                if (event.inputTokens > 0 || event.outputTokens > 0) "tokens=${event.inputTokens}/${event.outputTokens}" else null,
                            ).joinToString(" · ")
                            if (bits.isNotBlank()) Text(bits, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                            if (event.detail.isNotBlank()) Text(event.detail.take(260), style = MaterialTheme.typography.labelSmall)
                            HorizontalDivider()
                        }
                    }
                    Text(hubTr("Direct messages: ${agentMessages.size} recorded. Use agent_messages / agent_activity tools for complete history.", "Mensagens diretas: ${agentMessages.size} registradas. Use as ferramentas agent_messages / agent_activity para o histórico completo."), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        items(cfg.profiles, key = { it.id }) { p ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("${p.name} (${p.state})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Switch(
                            checked = p.enabled,
                            onCheckedChange = { on -> scope.launch { AppGraph.multiAgent.updateProfile(p.id) { it.copy(enabled = on) } } },
                        )
                    }
                    Text(p.instructions, style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Provider: ${p.providerOverride.ifBlank { "inherit" }} | Model: ${p.modelOverride.ifBlank { "inherit" }} | Token limit: ${p.maxTokensPerRun}", "Provedor: ${p.providerOverride.ifBlank { "herdado" }} | Modelo: ${p.modelOverride.ifBlank { "herdado" }} | Limite de tokens: ${p.maxTokensPerRun}"), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Cost budget: ${if (p.maxCostUsd > 0) "$" + p.maxCostUsd else "off"} | Rates in/out per 1M: ${p.inputCostPerMillionUsd}/${p.outputCostPerMillionUsd}", "Orçamento de custo: ${if (p.maxCostUsd > 0) "$" + p.maxCostUsd else "desligado"} | Taxas entrada/saída por 1M: ${p.inputCostPerMillionUsd}/${p.outputCostPerMillionUsd}"), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Allowed tools: ${p.allowedTools.joinToString()}", "Ferramentas permitidas: ${p.allowedTools.joinToString()}"), style = MaterialTheme.typography.labelSmall)

                    var editing by remember(p.id) { mutableStateOf(false) }
                    var provider by remember(p.id) { mutableStateOf(p.providerOverride) }
                    var model by remember(p.id) { mutableStateOf(p.modelOverride) }
                    var tokenLimit by remember(p.id) { mutableStateOf(p.maxTokensPerRun.toString()) }
                    var maxCalls by remember(p.id) { mutableStateOf(p.maxToolCallsPerTurn.toString()) }
                    var costLimit by remember(p.id) { mutableStateOf(p.maxCostUsd.toString()) }
                    var inputRate by remember(p.id) { mutableStateOf(p.inputCostPerMillionUsd.toString()) }
                    var outputRate by remember(p.id) { mutableStateOf(p.outputCostPerMillionUsd.toString()) }
                    var instructions by remember(p.id) { mutableStateOf(p.instructions) }
                    if (editing) {
                        OutlinedTextField(
                            value = provider,
                            onValueChange = { provider = it },
                            label = { Text(hubTr("Provider override (blank = inherit)", "Provedor específico (vazio = herdar)")) },
                            supportingText = { Text(hubTr("CHATGPT, API_KEY, CLAUDE, GROK, GEMINI or COMPATIBLE", "CHATGPT, API_KEY, CLAUDE, GROK, GEMINI ou COMPATIBLE")) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = model,
                            onValueChange = { model = it },
                            label = { Text(hubTr("Model override (blank = provider default)", "Modelo específico (vazio = padrão do provedor)")) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = tokenLimit,
                            onValueChange = { tokenLimit = it.filter(Char::isDigit) },
                            label = { Text(hubTr("Max tokens per delegated run", "Máximo de tokens por execução delegada")) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = maxCalls,
                            onValueChange = { maxCalls = it },
                            label = { Text(hubTr("Tool calls per turn (1-12)", "Chamadas de ferramentas por turno (1-12)")) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = costLimit,
                            onValueChange = { costLimit = it },
                            label = { Text(hubTr("Cost budget USD per run (0 = off)", "Orçamento USD por execução (0 = desligado)")) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = inputRate,
                            onValueChange = { inputRate = it },
                            label = { Text(hubTr("Input USD per 1M tokens (0 = unpriced)", "USD de entrada por 1M tokens (0 = sem preço)")) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = outputRate,
                            onValueChange = { outputRate = it },
                            label = { Text(hubTr("Output USD per 1M tokens (0 = unpriced)", "USD de saída por 1M tokens (0 = sem preço)")) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = instructions,
                            onValueChange = { instructions = it },
                            label = { Text(hubTr("Agent instructions", "Instruções do agente")) },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val validProvider = provider.isBlank() || provider.trim().uppercase() in setOf("CHATGPT", "API_KEY", "CLAUDE", "GROK", "GEMINI", "COMPATIBLE")
                                val tokens = tokenLimit.toIntOrNull()?.coerceIn(1_000, 200_000)
                                val cost = costLimit.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 100.0)
                                val inRate = inputRate.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 1_000.0)
                                val outRate = outputRate.replace(',', '.').toDoubleOrNull()?.coerceIn(0.0, 1_000.0)
                                val callsLimit = maxCalls.toIntOrNull()?.takeIf { it in 1..12 }
                                if (validProvider && tokens != null && callsLimit != null && cost != null && inRate != null && outRate != null) {
                                    scope.launch {
                                        AppGraph.multiAgent.updateProfile(p.id) {
                                            it.copy(
                                                providerOverride = provider.trim().uppercase(),
                                                modelOverride = model.trim(),
                                                maxTokensPerRun = tokens,
                                                maxToolCallsPerTurn = callsLimit,
                                                maxCostUsd = cost,
                                                inputCostPerMillionUsd = inRate,
                                                outputCostPerMillionUsd = outRate,
                                                instructions = instructions.trim(),
                                            )
                                        }
                                    }
                                    editing = false
                                }
                            }) { Text(hubTr("Save agent", "Salvar agente")) }
                            TextButton(onClick = { editing = false }) { Text(hubTr("Cancel", "Cancelar")) }
                        }
                    } else {
                        OutlinedButton(onClick = {
                            provider = p.providerOverride
                            model = p.modelOverride
                            tokenLimit = p.maxTokensPerRun.toString()
                            maxCalls = p.maxToolCallsPerTurn.toString()
                            instructions = p.instructions
                            editing = true
                        }) { Text(hubTr("Configure", "Configurar")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun GitHubTab() {
    val scope = rememberCoroutineScope()
    var pat by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<GitHubRepoInfo>>(emptyList()) }
    var status by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("GitHub API & Cloud Builds", "API do GitHub e compilações na nuvem"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = pat,
                        onValueChange = { pat = it },
                        label = { Text(hubTr("GitHub Personal Access Token (stored in Keystore)", "Token de acesso pessoal do GitHub (salvo no Keystore)")) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                if (pat.isNotBlank()) {
                                    AppGraph.settings.writeSecret(GitHubClient.SECRET_NAME, pat.trim())
                                    AppGraph.audit.record("GITHUB", "save_pat", "Saved encrypted GitHub PAT")
                                    pat = ""
                                }
                                runCatching { AppGraph.github.listRepos(15) }.fold(
                                    onSuccess = {
                                        repos = it
                                        status = hubTr("Loaded ${it.size} repositories.", "${it.size} repositórios carregados.")
                                    },
                                    onFailure = { status = hubTr("Error: ${it.message}", "Erro: ${it.message}") },
                                )
                            }
                        }) { Text(hubTr("Save & Load Repos", "Salvar e carregar repositórios")) }
                        OutlinedButton(onClick = {
                            scope.launch {
                                runCatching { AppGraph.github.listRepos(15) }.fold(
                                    onSuccess = {
                                        repos = it
                                        status = hubTr("Loaded ${it.size} repositories.", "${it.size} repositórios carregados.")
                                    },
                                    onFailure = { status = hubTr("Error: ${it.message}", "Erro: ${it.message}") },
                                )
                            }
                        }) { Text(hubTr("Refresh", "Atualizar")) }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(repos, key = { it.fullName }) { r ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(r.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(hubTr("${if (r.isPrivate) "Private" else "Public"} | branch: ${r.defaultBranch}", "${if (r.isPrivate) "Privado" else "Público"} | branch: ${r.defaultBranch}"), style = MaterialTheme.typography.bodySmall)
                    if (r.description.isNotBlank()) Text(r.description, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun MemoryTab() {
    val scope = rememberCoroutineScope()
    val entries by AppGraph.scopedMemory.entries.collectAsState()
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var selectedScope by remember { mutableStateOf(MemoryScope.GLOBAL) }
    var query by remember { mutableStateOf("") }
    var editingMemoryId by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { AppGraph.scopedMemory.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Scoped Memory (Global / Project / Agent / Decisions)", "Memória por escopo (Global / Projeto / Agente / Decisões)"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(MemoryScope.GLOBAL, MemoryScope.PROJECT, MemoryScope.DECISION, MemoryScope.SOLVED_ISSUE).forEach { sc ->
                            FilterChip(selected = selectedScope == sc, onClick = { selectedScope = sc }, label = { Text(scopeLabel(sc)) })
                        }
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(hubTr("Title", "Título")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = content, onValueChange = { content = it }, label = { Text(hubTr("Content", "Conteúdo")) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text(hubTr("Search saved memory", "Pesquisar memória salva")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Button(
                        enabled = title.isNotBlank() && content.isNotBlank(),
                        onClick = {
                            scope.launch {
                                if (editingMemoryId.isBlank()) {
                                    AppGraph.scopedMemory.save(selectedScope, title, content)
                                } else {
                                    AppGraph.scopedMemory.update(editingMemoryId, title, content)
                                }
                                title = ""
                                content = ""
                                editingMemoryId = ""
                            }
                        },
                    ) { Text(if (editingMemoryId.isBlank()) hubTr("Save Scoped Memory", "Salvar memória por escopo") else hubTr("Update memory", "Atualizar memória")) }
                }
            }
        }
        val visibleEntries = entries.filter { e ->
            query.isBlank() || e.title.contains(query, true) || e.content.contains(query, true) || e.tags.any { it.contains(query, true) }
        }
        items(visibleEntries, key = { it.id }) { e ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("[${e.scope}] ${e.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(e.content, style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            editingMemoryId = e.id
                            selectedScope = e.scope
                            title = e.title
                            content = e.content
                        }) { Text(hubTr("Edit", "Editar")) }
                        TextButton(onClick = { scope.launch { AppGraph.scopedMemory.delete(e.id) } }) { Text(hubTr("Delete", "Excluir")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityTab() {
    val scope = rememberCoroutineScope()
    val events by AppGraph.audit.events.collectAsState()

    LaunchedEffect(Unit) { AppGraph.audit.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hubTr("Security, Keystore & Audit Trail", "Segurança, Keystore e trilha de auditoria"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("• Credentials stored encrypted via Android Keystore (SecretBox).", "• Credenciais salvas criptografadas pelo Android Keystore (SecretBox)."), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("• SecretRedactor active on all audit events and logs.", "• SecretRedactor ativo em eventos de auditoria e logs."), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("• PromptInjectionGuard active on untrusted tool/file outputs.", "• PromptInjectionGuard ativo em saídas não confiáveis de ferramentas/arquivos."), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("• Termux local HTTP bridge restricted strictly to 127.0.0.1.", "• Ponte HTTP local do Termux restrita estritamente a 127.0.0.1."), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { scope.launch { AppGraph.audit.clear() } }) { Text(hubTr("Clear Audit Log", "Limpar registro de auditoria")) }
                }
            }
        }
        items(events) { ev ->
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text("[${ev.category}] ${ev.action} (${if (ev.allowed) "OK" else hubTr("BLOCKED", "BLOQUEADO")})", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text(ev.detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                HorizontalDivider(modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun RemoteSshTab() {
    val scope = rememberCoroutineScope()
    val servers by AppGraph.remoteServers.servers.collectAsState()
    var editingId by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var username by remember { mutableStateOf("") }
    var keyPath by remember { mutableStateOf("") }
    var workDir by remember { mutableStateOf("") }
    var fingerprint by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { AppGraph.remoteServers.load() }

    fun runSshCommand(command: String, timeoutSec: Int = 30) {
        busy = true
        scope.launch {
            status = AppGraph.termuxBridge.execute(
                TermuxCommandRequest(command = command, timeoutMs = timeoutSec * 1000L),
            ).formatForAgent(8_000)
            busy = false
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Remote computers over SSH", "Computadores remotos via SSH"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Uses OpenSSH inside Termux with BatchMode and strict host-key checking. Passwords are not supported or stored; use a private key in Termux or ssh-agent.", "Usa OpenSSH no Termux com BatchMode e verificação estrita de host. Senhas não são suportadas nem armazenadas; use chave privada no Termux ou ssh-agent."), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(hubTr("Server name", "Nome do servidor")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host/IP") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = port, onValueChange = { port = it.filter(Char::isDigit) }, label = { Text("Port") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text(hubTr("Username", "Usuário")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = keyPath, onValueChange = { keyPath = it }, label = { Text(hubTr("Private key path in Termux (optional)", "Caminho da chave privada no Termux (opcional)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = workDir, onValueChange = { workDir = it }, label = { Text(hubTr("Default remote directory (optional)", "Diretório remoto padrão (opcional)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = fingerprint, onValueChange = { fingerprint = it }, label = { Text(hubTr("Verified SHA256 host fingerprint", "Fingerprint SHA256 do host verificado")) }, supportingText = { Text(hubTr("Copy one SHA256:… line after scanning and verifying it out-of-band", "Copie uma linha SHA256:… após escanear e verificar fora da banda")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !busy && name.isNotBlank() && host.isNotBlank() && username.isNotBlank(),
                            onClick = {
                                scope.launch {
                                    val candidate = RemoteServerProfile(
                                        id = editingId.ifBlank { java.util.UUID.randomUUID().toString().take(8) },
                                        name = name.trim(), host = host.trim(), port = port.toIntOrNull() ?: 22,
                                        username = username.trim(), keyPath = keyPath.trim(), defaultWorkingDir = workDir.trim(),
                                    )
                                    runCatching {
                                        RemoteServerStore.validate(candidate)
                                        AppGraph.remoteServers.save(candidate)
                                        AppGraph.audit.record("SSH", "save_server_ui", "${candidate.id} ${candidate.username}@${candidate.host}:${candidate.port}")
                                    }.onSuccess {
                                        status = hubTr("SSH server saved. Scan, verify and trust the host key, then test.", "Servidor SSH salvo. Escaneie, verifique e confie na chave do host, depois teste.")
                                        editingId = ""
                                    }.onFailure { status = "ERROR: ${it.message}" }
                                }
                            },
                        ) { Text(hubTr("Save server", "Salvar servidor")) }
                        TextButton(onClick = {
                            editingId = ""; name = ""; host = ""; port = "22"; username = ""; keyPath = ""; workDir = ""; fingerprint = ""
                        }) { Text(hubTr("Clear", "Limpar")) }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
        items(servers, key = { it.id }) { server ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(server.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("${server.username}@${server.host}:${server.port}", style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Key: ${server.keyPath.ifBlank { "default/agent" }} | Dir: ${server.defaultWorkingDir.ifBlank { "-" }}", "Chave: ${server.keyPath.ifBlank { "padrão/agente" }} | Diretório: ${server.defaultWorkingDir.ifBlank { "-" }}"), style = MaterialTheme.typography.bodySmall)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = {
                            editingId = server.id; name = server.name; host = server.host; port = server.port.toString(); username = server.username; keyPath = server.keyPath; workDir = server.defaultWorkingDir
                        }) { Text(hubTr("Edit", "Editar")) }
                        OutlinedButton(enabled = !busy, onClick = { runSshCommand(RemoteSshSupport.scanHostCommand(server.host, server.port), 20) }) { Text(hubTr("Scan key", "Escanear chave")) }
                        OutlinedButton(enabled = !busy && fingerprint.startsWith("SHA256:"), onClick = { runSshCommand(RemoteSshSupport.trustHostCommand(server.host, server.port, fingerprint.trim()), 20) }) { Text(hubTr("Trust key", "Confiar chave")) }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = { runSshCommand(RemoteSshSupport.sshCommand(server, "echo ssh_ok && hostname && whoami"), 25) }) { Text(hubTr("Test SSH", "Testar SSH")) }
                        OutlinedButton(enabled = !busy, onClick = {
                            scope.launch {
                                AppGraph.remoteServers.delete(server.id)
                                AppGraph.audit.record("SSH", "delete_server_ui", server.id)
                            }
                        }) { Text(hubTr("Delete", "Excluir")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginsTab() {
    val scope = rememberCoroutineScope()
    val plugins by AppGraph.pluginStore.plugins.collectAsState()
    var manifest by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { AppGraph.pluginStore.load() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Installable plugins", "Plugins instaláveis"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Initial format: declarative JSON tools that run through Termux. Review every command; install only trusted plugins. Dynamic tools appear in the next agent run.", "Formato inicial: ferramentas JSON declarativas executadas pelo Termux. Revise cada comando; instale apenas plugins confiáveis. Ferramentas dinâmicas aparecem na próxima execução do agente."), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = manifest,
                        onValueChange = { manifest = it },
                        label = { Text(hubTr("Plugin manifest JSON", "JSON do manifesto do plugin")) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 5,
                    )
                    Button(
                        enabled = manifest.isNotBlank(),
                        onClick = {
                            scope.launch {
                                runCatching { AppGraph.pluginStore.install(manifest) }
                                    .onSuccess {
                                        AppGraph.audit.record("PLUGIN", "install_ui", "${it.manifest.id} tools=${it.manifest.tools.size}")
                                        status = hubTr("Installed ${it.manifest.name}. Tools: ", "Instalado ${it.manifest.name}. Ferramentas: ") + it.manifest.tools.joinToString(", ") { t -> "plugin_${it.manifest.id.replace('-', '_')}_${t.name}" }
                                        manifest = ""
                                    }
                                    .onFailure { status = "ERROR: ${it.message}" }
                            }
                        },
                    ) { Text(hubTr("Install plugin", "Instalar plugin")) }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Advanced Extensions catalog", "Catálogo Advanced Extensions"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Trusted starter manifests. Their commands stay visible and are still confirmed by Termux risk rules when executed.", "Manifestos iniciais confiáveis. Seus comandos permanecem visíveis e ainda passam pelas confirmações de risco do Termux ao executar."), style = MaterialTheme.typography.bodySmall)
                    com.nexusai.plugins.PluginCatalog.entries.forEach { entry ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.id, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                Text(entry.summary, style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    runCatching { AppGraph.pluginStore.install(entry.manifestJson) }
                                        .onSuccess { status = hubTr("Catalog extension installed: ", "Extensão do catálogo instalada: ") + it.manifest.name }
                                        .onFailure { status = "ERROR: ${it.message}" }
                                }
                            }) { Text(hubTr("Install", "Instalar"), style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
            }
        }
        items(plugins, key = { it.manifest.id }) { plugin ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${plugin.manifest.name} v${plugin.manifest.version}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(plugin.manifest.description, style = MaterialTheme.typography.bodySmall)
                    plugin.manifest.tools.forEach { tool ->
                        Text("• plugin_${plugin.manifest.id.replace('-', '_')}_${tool.name}: ${tool.command}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scope.launch { AppGraph.pluginStore.setEnabled(plugin.manifest.id, !plugin.enabled) } }) {
                            Text(if (plugin.enabled) hubTr("Disable", "Desativar") else hubTr("Enable", "Ativar"))
                        }
                        OutlinedButton(onClick = { scope.launch { AppGraph.pluginStore.delete(plugin.manifest.id) } }) { Text(hubTr("Delete", "Excluir")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalApiTab() {
    val scope = rememberCoroutineScope()
    val running by com.nexusai.webapi.LocalApiServerManager.running.collectAsState()
    var token by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { token = com.nexusai.webapi.LocalApiServerManager.token() }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Local API, webhooks & web panel", "API local, webhooks e painel web"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Loopback-only authenticated HTTP API. The token is generated locally, stored encrypted, and never exposed to the model. Endpoints: /api/status, /api/tasks and POST /api/webhooks/agent.", "API HTTP autenticada apenas em loopback. O token é gerado localmente, salvo criptografado e nunca exposto ao modelo. Endpoints: /api/status, /api/tasks e POST /api/webhooks/agent."), style = MaterialTheme.typography.bodySmall)
                    Text(if (running) hubTr("Status: running", "Status: executando") else hubTr("Status: stopped", "Status: parado"), fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                status = runCatching { "URL: " + com.nexusai.webapi.LocalApiServerManager.start() }.getOrElse { "ERROR: ${it.message}" }
                            }
                        }) { Text(hubTr("Start API", "Iniciar API")) }
                        OutlinedButton(onClick = { scope.launch { com.nexusai.webapi.LocalApiServerManager.stop() } }) { Text(hubTr("Stop", "Parar")) }
                        OutlinedButton(onClick = {
                            scope.launch {
                                token = com.nexusai.webapi.LocalApiServerManager.rotateToken()
                                status = hubTr("Token rotated. Update webhook clients.", "Token rotacionado. Atualize os clientes de webhook.")
                            }
                        }) { Text(hubTr("Rotate token", "Rotacionar token")) }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Owner-only credentials", "Credenciais somente do proprietário"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Bearer token (do not share):", "Token bearer (não compartilhe):"), style = MaterialTheme.typography.bodySmall)
                    Text(token, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    Text(hubTr("Panel URL when running:", "URL do painel quando executando:"), style = MaterialTheme.typography.bodySmall)
                    Text("http://127.0.0.1:8765/?token=$token", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    Text(hubTr("Webhook example: curl -H 'Authorization: Bearer <token>' -H 'Content-Type: application/json' -d '{\"title\":\"test\",\"prompt\":\"Summarize project status\"}' http://127.0.0.1:8765/api/webhooks/agent", "Exemplo de webhook: curl -H 'Authorization: Bearer <token>' -H 'Content-Type: application/json' -d '{\"title\":\"teste\",\"prompt\":\"Resuma o status do projeto\"}' http://127.0.0.1:8765/api/webhooks/agent"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun SetupTab(onOpenConnectors: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val accessibility by NexusAIAccessibilityService.connected.collectAsState()
    val apiRunning by com.nexusai.webapi.LocalApiServerManager.running.collectAsState()
    val servers by AppGraph.connectors.store.servers.collectAsState()
    var steps by remember { mutableStateOf<List<com.nexusai.setup.SetupAssistant.Step>>(emptyList()) }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf("") }

    suspend fun refresh() {
        AppGraph.connectors.store.load()
        val termux = runCatching { AppGraph.termuxBridge.status() }.getOrNull()
        val ai = runCatching { AppGraph.runner.resolveBackend() != null }.getOrDefault(false)
        val github = runCatching { !AppGraph.settings.readSecret(com.nexusai.github.GitHubClient.SECRET_NAME).isNullOrBlank() }.getOrDefault(false)
        steps = com.nexusai.setup.SetupAssistant.evaluate(
            com.nexusai.setup.SetupAssistant.Input(
                aiConfigured = ai,
                termuxInstalled = termux?.termuxInstalled == true,
                termuxPermission = termux?.runCommandPermissionGranted == true,
                termuxBridge = termux?.httpBridgeReachable == true,
                accessibilityConnected = accessibility,
                githubConfigured = github,
                mcpEnabled = servers.count { it.enabled },
                apiRunning = apiRunning,
            ),
        )
    }

    LaunchedEffect(accessibility, apiRunning, servers.size) { refresh() }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Automatic setup assistant", "Assistente automático de configuração"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Runs real checks, applies safe automatic fixes, and clearly separates actions Android requires you to approve manually.", "Executa verificações reais, aplica correções automáticas seguras e separa claramente ações que o Android exige aprovação manual."), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !running, onClick = {
                            running = true
                            scope.launch {
                                val before = steps.count { it.status != com.nexusai.setup.SetupAssistant.Status.OK }
                                if (!apiRunning) runCatching { com.nexusai.webapi.LocalApiServerManager.start() }
                                refresh()
                                val after = steps.count { it.status != com.nexusai.setup.SetupAssistant.Status.OK }
                                report = hubTr("Automatic pass finished: $before item(s) needed attention before, $after now. Manual permission items are listed below.", "Verificação automática concluída: $before item(ns) precisavam de atenção antes, $after agora. Itens de permissão manual estão listados abaixo.")
                                running = false
                            }
                        }) { Text(hubTr(if (running) "Running..." else "Run automatic setup", if (running) "Executando..." else "Executar configuração automática")) }
                        OutlinedButton(onClick = { scope.launch { refresh() } }) { Text(hubTr("Recheck", "Verificar novamente")) }
                    }
                    if (report.isNotBlank()) Text(report, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(steps, key = { it.id }) { step ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hubTr(step.titleEn, step.titlePt), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(when (step.status) {
                        com.nexusai.setup.SetupAssistant.Status.OK -> hubTr("OK", "OK")
                        com.nexusai.setup.SetupAssistant.Status.ACTION_REQUIRED -> hubTr("Action required", "Ação necessária")
                        com.nexusai.setup.SetupAssistant.Status.MANUAL_REQUIRED -> hubTr("Manual setup required", "Configuração manual necessária")
                        com.nexusai.setup.SetupAssistant.Status.UNKNOWN -> "?"
                    }, color = if (step.status == com.nexusai.setup.SetupAssistant.Status.OK) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                    Text(hubTr(step.detailEn, step.detailPt), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (step.id == "accessibility" && step.status != com.nexusai.setup.SetupAssistant.Status.OK) {
                            OutlinedButton(onClick = { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text(hubTr("Open accessibility", "Abrir acessibilidade")) }
                        }
                        if (step.id == "termux" && step.status != com.nexusai.setup.SetupAssistant.Status.OK) {
                            OutlinedButton(onClick = {
                                val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }) { Text(hubTr("Open app permissions", "Abrir permissões do app")) }
                        }
                        if (step.id == "mcp") OutlinedButton(onClick = onOpenConnectors) { Text("MCP") }
                        if (step.id == "api" && !apiRunning) OutlinedButton(onClick = { scope.launch { com.nexusai.webapi.LocalApiServerManager.start(); refresh() } }) { Text(hubTr("Start API", "Iniciar API")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun IdeTab() {
    val scope = rememberCoroutineScope()
    var dir by remember { mutableStateOf(AppGraph.advancedFiles.resolve(".")) }
    var entries by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
    var currentFile by remember { mutableStateOf<java.io.File?>(null) }
    var editorPath by remember { mutableStateOf("") }
    var editorText by remember { mutableStateOf("") }
    var openTabPaths by remember { mutableStateOf(listOf<String>()) }
    val tabContents = remember { mutableStateMapOf<String, String>() }
    var output by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }

    fun reload() {
        entries = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))?.take(200).orEmpty()
    }
    LaunchedEffect(dir) { reload() }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hubTr("Integrated development environment", "Ambiente de desenvolvimento integrado"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Authorized-storage file browser and editor with backups and JSON/XML syntax validation. Use the Projects/Termux tabs for full builds and terminal execution.", "Navegador/editor de arquivos no armazenamento autorizado com backups e validação JSON/XML. Use as abas Projetos/Termux para compilações completas e terminal."), style = MaterialTheme.typography.bodySmall)
                    Text(dir.absolutePath, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = dir.parentFile != null, onClick = { dir.parentFile?.let { dir = it } }) { Text(".." ) }
                        OutlinedButton(onClick = { reload() }) { Text(hubTr("Refresh", "Atualizar")) }
                    }
                }
            }
        }
        items(entries.take(80), key = { it.absolutePath }) { file ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = {
                    if (file.isDirectory) dir = file else scope.launch {
                        runCatching {
                            if (editorPath.isNotBlank()) tabContents[editorPath] = editorText
                            editorPath = file.absolutePath
                            if (editorPath !in openTabPaths) openTabPaths = (openTabPaths + editorPath).takeLast(8)
                            editorText = tabContents[editorPath] ?: file.readText(Charsets.UTF_8).also { tabContents[editorPath] = it }
                            currentFile = file
                            dirty = false
                            output = hubTr("Opened ${file.name}", "Aberto ${file.name}")
                        }.onFailure { output = "ERROR: ${it.message}" }
                    }
                }) { Text((if (file.isDirectory) "📁 " else "📄 ") + file.name) }
                if (file.isFile) Text("${file.length()} B", style = MaterialTheme.typography.labelSmall)
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Editor", "Editor"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(value = editorPath, onValueChange = { editorPath = it }, label = { Text(hubTr("File path", "Caminho do arquivo")) }, modifier = Modifier.fillMaxWidth())
                    if (openTabPaths.isNotEmpty()) {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            openTabPaths.takeLast(6).forEach { path ->
                                val name = path.substringAfterLast('/')
                                FilterChip(
                                    selected = path == editorPath,
                                    onClick = {
                                        if (editorPath.isNotBlank()) tabContents[editorPath] = editorText
                                        editorPath = path
                                        editorText = tabContents[path] ?: runCatching { File(path).readText(Charsets.UTF_8) }.getOrDefault("")
                                        dirty = false
                                    },
                                    label = { Text(name.take(18), style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = editorText,
                        onValueChange = { editorText = it; dirty = true; if (editorPath.isNotBlank()) tabContents[editorPath] = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 10,
                        label = { Text(hubTr("Source code", "Código-fonte")) },
                        visualTransformation = remember(editorPath) {
                            val ext = editorPath.substringAfterLast('.', "")
                            if (ext.isBlank()) androidx.compose.ui.text.input.VisualTransformation.None else CodeSyntaxVisualTransformation(ext)
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = findQuery, onValueChange = { findQuery = it }, label = { Text(hubTr("Find in file", "Localizar no arquivo")) }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedButton(enabled = findQuery.isNotBlank() && editorText.isNotBlank(), onClick = {
                            val needle = findQuery.lowercase()
                            val matches = editorText.lineSequence().mapIndexedNotNull { index, line ->
                                if (line.lowercase().contains(needle)) index + 1 else null
                            }.take(30).toList()
                            output = if (matches.isEmpty()) hubTr("No matches.", "Nenhuma ocorrência.") else hubTr("Matches at lines: ${matches.joinToString()}", "Ocorrências nas linhas: ${matches.joinToString()}")
                        }) { Text(hubTr("Find", "Localizar")) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = editorPath.isNotBlank(), onClick = {
                            scope.launch {
                                output = runCatching { AppGraph.advancedFiles.writeFile(editorPath, editorText, createBackup = true) }.getOrElse { "ERROR: ${it.message}" }
                                tabContents[editorPath] = editorText
                                if (editorPath !in openTabPaths) openTabPaths = (openTabPaths + editorPath).takeLast(8)
                                dirty = false
                            }
                        }) { Text(hubTr(if (dirty) "Save*" else "Save", if (dirty) "Salvar*" else "Salvar")) }
                        OutlinedButton(enabled = editorPath.isNotBlank(), onClick = {
                            scope.launch { output = runCatching { AppGraph.advancedFiles.validateSyntax(editorPath) }.getOrElse { "ERROR: ${it.message}" } }
                        }) { Text(hubTr("Validate syntax", "Validar sintaxe")) }
                        OutlinedButton(enabled = editorPath.isNotBlank(), onClick = {
                            scope.launch {
                                output = runCatching {
                                    val file = AppGraph.advancedFiles.resolve(editorPath)
                                    editorText = file.readText(Charsets.UTF_8)
                                    tabContents[editorPath] = editorText
                                    dirty = false
                                    hubTr("Reloaded ${file.name} without editor headers.", "Recarregado ${file.name} sem cabeçalhos do editor.")
                                }.getOrElse { "ERROR: ${it.message}" }
                            }
                        }) { Text(hubTr("Reload", "Recarregar")) }
                        TextButton(enabled = editorPath.isNotBlank() && editorPath in openTabPaths, onClick = {
                            val closing = editorPath
                            openTabPaths = openTabPaths - closing
                            tabContents.remove(closing)
                            editorPath = openTabPaths.lastOrNull().orEmpty()
                            editorText = editorPath.takeIf { it.isNotBlank() }?.let { tab -> tabContents[tab] ?: runCatching { File(tab).readText(Charsets.UTF_8) }.getOrDefault("") } ?: ""
                            dirty = false
                        }) { Text(hubTr("Close tab", "Fechar aba")) }
                    }
                    if (output.isNotBlank()) Text(output.take(4000), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

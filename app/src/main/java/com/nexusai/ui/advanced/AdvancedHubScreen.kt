package com.nexusai.ui.advanced

import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.nexusai.app.AppGraph
import com.nexusai.app.OperationMode
import com.nexusai.app.ProjectDirectActions
import com.nexusai.projects.ProjectAlreadyExistsException
import com.nexusai.projects.ProjectImportPlanner
import com.nexusai.app.AgentOperationLevel
import com.nexusai.i18n.Lang
import com.nexusai.i18n.tr
import com.nexusai.background.AutonomousTaskService
import com.nexusai.background.TaskExecutionMode
import com.nexusai.github.GitHubApiException
import com.nexusai.github.GitHubClient
import com.nexusai.github.GitHubDeviceAuth
import com.nexusai.github.GitHubRepoInfo
import com.nexusai.cloud.DevinCloudApiException
import com.nexusai.cloud.DevinCloudClient
import com.nexusai.cloud.DevinCloudSession
import com.nexusai.doctor.AndroidDoctorFixer
import com.nexusai.doctor.DoctorReport
import com.nexusai.memory.MemoryScope
import com.nexusai.service.NexusAIAccessibilityService
import com.nexusai.remote.RemoteServerProfile
import com.nexusai.remote.RemoteServerStore
import com.nexusai.remote.RemoteSshSupport
import com.nexusai.runtime.RuntimeExecutionRequest
import com.nexusai.runtime.RuntimeManualSafety
import com.nexusai.runtime.RuntimeManualTransfer
import com.nexusai.runtime.RuntimeUserPresentation
import com.nexusai.security.SecretRedactor
import com.nexusai.termux.TermuxCommandRequest
import com.nexusai.termux.TermuxStatus
import com.nexusai.ui.settings.PermissionKey
import com.nexusai.ui.settings.Permissions
import com.nexusai.ui.theme.PuIcons
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.CancellationException
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

private enum class HubTab(val en: String, val pt: String) {
    STATUS("Model and diagnostics", "Modelo e diagnóstico"),
    DOCTOR("NEXUS Doctor", "NEXUS Doctor"),
    SETUP("Setup & status", "Configuração e status"),
    CONNECTORS("Google & MCP", "Google e MCP"),
    VOICE("Voice", "Voz"),
    AGENTS("Agents", "Agentes"),
    WORKSPACE("Workspace", "Painel de trabalho"),
    PROJECTS("Projects", "Projetos"),
    STUDIO("Creative Studio", "Estúdio criativo"),
    REVERSE("Reverse Engineering Studio", "Estúdio de engenharia reversa"),
    EVOLUTION("Evolution Center", "Centro de evolução"),
    IDE("Files and IDE", "Arquivos e IDE"),
    TERMUX("Local terminal", "Terminal local"),
    REMOTE("Remote terminal", "Terminal remoto"),
    BACKGROUND("Background jobs", "Tarefas em segundo plano"),
    ROUTINES("Scheduled routines", "Rotinas agendadas"),
    WORKFLOWS("Workflow Builder", "Automações em etapas"),
    PERSISTENT("Persistent objectives", "Objetivos persistentes"),
    GITHUB("GitHub", "GitHub"),
    CLOUD("Cloud agents", "Agentes na nuvem"),
    PLUGINS("Tools and skills", "Ferramentas e habilidades"),
    SOCIAL("Social APIs", "APIs sociais"),
    API("Local API", "API local"),
    MEMORY("Memory", "Memória"),
    SECURITY("Security", "Segurança"),
    ;

    fun label(): String = hubTr(en, pt)
}


private enum class HubSection(val en: String, val pt: String, val tabs: List<HubTab>) {
    START("Start and diagnose", "Começar e diagnosticar", listOf(HubTab.STATUS, HubTab.DOCTOR, HubTab.SETUP)),
    CONNECTIONS("Connections", "Conexões", listOf(HubTab.CONNECTORS, HubTab.GITHUB, HubTab.CLOUD, HubTab.SOCIAL, HubTab.API)),
    AGENTS("Agents and voice", "Agentes e voz", listOf(HubTab.AGENTS, HubTab.VOICE)),
    PROJECTS("Projects and files", "Projetos e arquivos", listOf(HubTab.WORKSPACE, HubTab.PROJECTS, HubTab.IDE)),
    TERMINAL("Terminal and execution", "Terminal e execução", listOf(HubTab.TERMUX, HubTab.REMOTE)),
    AUTOMATION("Tasks and automation", "Tarefas e automação", listOf(HubTab.ROUTINES, HubTab.WORKFLOWS, HubTab.BACKGROUND, HubTab.PERSISTENT)),
    TOOLS("Tools and creation", "Ferramentas e criação", listOf(HubTab.PLUGINS, HubTab.STUDIO, HubTab.REVERSE)),
    MEMORY("Memory and security", "Memória e segurança", listOf(HubTab.EVOLUTION, HubTab.MEMORY, HubTab.SECURITY)),
    ;

    fun label(): String = hubTr(en, pt)
}

private fun tabPurpose(tab: HubTab): String = when (tab) {
    HubTab.STATUS -> hubTr("Choose how the AI works. Check the model, reasoning effort, permissions and recent activity.", "Ajuste como a IA trabalha. Veja o modelo, o esforço de raciocínio, as permissões e a atividade recente.")
    HubTab.DOCTOR -> hubTr("Run a unified health check across internet, models, GitHub, Termux, MCP, Android permissions, storage and background execution.", "Execute uma verificação unificada de internet, modelos, GitHub, Termux, MCP, permissões Android, armazenamento e segundo plano.")
    HubTab.WORKSPACE -> hubTr("See project progress, recovery points, automations and running tasks together, then continue a project in chat with context.", "Veja o andamento dos projetos, pontos de recuperação, automações e tarefas em execução; depois continue um projeto no chat com o contexto salvo.")
    HubTab.SECURITY -> hubTr("Review blocked/allowed actions, encrypted credential protections and audit history.", "Revise ações permitidas/bloqueadas, proteção de credenciais e histórico de auditoria.")
    HubTab.SETUP -> hubTr("Check what the model, Termux, GitHub, MCP and local API still need.", "Confira o que falta configurar no modelo, Termux, GitHub, MCP e API local.")
    HubTab.CONNECTORS -> hubTr("Connect Gmail, Drive or an MCP server to use its tools in chat.", "Conecte Gmail, Drive ou um servidor MCP para usar as ferramentas dele no chat.")
    HubTab.VOICE -> hubTr("Talk to NEXUS or preview the JARVIS, NOVA and ATLAS voices.", "Converse com o NEXUS ou ouça as vozes JARVIS, NOVA e ATLAS.")
    HubTab.AGENTS -> hubTr("Coordinate planner, executor and auditor agents, watch their real status and cancel supervised work.", "Coordene agentes planejador, executor e auditor, acompanhe o status real e cancele trabalhos supervisionados.")
    HubTab.PLUGINS -> hubTr("Install, enable, test and remove extensions without rebuilding the app.", "Instale, ative, teste e remova extensões sem recompilar o app.")
    HubTab.API -> hubTr("Control local API and webhook access for authorized external automation.", "Controle a API local e webhooks para automações externas autorizadas.")
    HubTab.SOCIAL -> hubTr("Configure official social API credentials, inspect supported capabilities and test reads without pretending unsupported networks exist.", "Configure credenciais oficiais de redes sociais, veja capacidades suportadas e teste leituras sem fingir suporte a redes indisponíveis.")
    HubTab.TERMUX -> hubTr("Run terminal commands, inspect logs and manage long processes.", "Execute comandos de terminal, veja logs e gerencie processos longos.")
    HubTab.REMOTE -> hubTr("Configure SSH servers that can continue compatible terminal work remotely.", "Configure servidores SSH que podem continuar trabalhos de terminal compatíveis remotamente.")
    HubTab.ROUTINES -> hubTr("Run recurring tasks at a scheduled time or when an event occurs.", "Programe ações recorrentes por horário ou evento e acompanhe as próximas execuções.")
    HubTab.WORKFLOWS -> hubTr("Build multi-step durable automations with schedules, events, evidence and manual control.", "Monte automações duráveis de várias etapas com agendas, eventos, evidências e controle manual.")
    HubTab.BACKGROUND -> hubTr("Queue, pause, resume and cancel durable background tasks.", "Enfileire, pause, retome e cancele tarefas duráveis em segundo plano.")
    HubTab.PERSISTENT -> hubTr("Create supervised long-term objectives awakened by schedules and events.", "Crie objetivos supervisionados de longo prazo despertados por agendas e eventos.")
    HubTab.STUDIO -> hubTr("Edit timelines, mix sound and export a verified MP4.", "Edite cenas, misture trilhas e exporte um MP4 verificado.")
    HubTab.REVERSE -> hubTr("Analyze authorized APKs, native libraries and artifacts with Craft Anything evidence, controlled cases and Clean room or Deep mode.", "Analise APKs, bibliotecas nativas e artefatos autorizados com evidências Craft Anything, casos controlados e modo Clean room ou Deep.")
    HubTab.EVOLUTION -> hubTr("Inspect real learned experiences, adaptive harness versions, experiments and rollback controls.", "Inspecione experiências aprendidas reais, versões do harness adaptativo, experimentos e controles de reversão.")
    HubTab.PROJECTS -> hubTr("Open projects, plans, recovery points and validation flows.", "Abra projetos, planos, pontos de recuperação e validação.")
    HubTab.IDE -> hubTr("Edit code, inspect symbols, validate syntax and audit project security.", "Edite código, inspecione símbolos, valide sintaxe e audite segurança do projeto.")
    HubTab.GITHUB -> hubTr("Connect repositories, branches, commits, pull requests and Actions.", "Conecte repositórios, branches, commits, pull requests e Actions.")
    HubTab.CLOUD -> hubTr("Configure official Devin Cloud agents, validate credentials and monitor real external sessions without inventing a cloud computer.", "Configure agentes oficiais do Devin Cloud, valide credenciais e monitore sessões externas reais sem inventar um computador na nuvem.")
    HubTab.MEMORY -> hubTr("Control exactly what the AI remembers, by scope, with edit/delete/export.", "Controle exatamente o que a IA lembra, por escopo, com edição/exclusão/exportação.")
}

private fun hubTr(en: String, pt: String): String = tr(en, en, pt)

private fun scopeLabel(scope: MemoryScope): String = when (scope) {
    MemoryScope.GLOBAL -> hubTr("GLOBAL", "GLOBAL")
    MemoryScope.SEMANTIC -> hubTr("SEMANTIC", "SEMÂNTICA")
    MemoryScope.PROJECT -> hubTr("PROJECT", "PROJETO")
    MemoryScope.AGENT -> hubTr("AGENT", "AGENTE")
    MemoryScope.DECISION -> hubTr("DECISION", "DECISÃO")
    MemoryScope.SOLVED_ISSUE -> hubTr("SOLVED_ISSUE", "PROBLEMA_RESOLVIDO")
    MemoryScope.EPISODIC -> hubTr("EPISODIC", "EPISÓDICA")
    MemoryScope.PROCEDURAL -> hubTr("PROCEDURAL", "PROCEDURAL")
}


private fun HubTab.searchTerms(): String = when (this) {
    HubTab.STATUS -> "modelo provedor api key raciocínio esforço tokens consumo acessibilidade modo nível autonomia subagentes"
    HubTab.DOCTOR -> "doctor diagnóstico saúde erro 401 internet github termux mcp permissões armazenamento bateria segundo plano recuperação"
    HubTab.WORKSPACE -> "workspace painel operacional acompanhamento projeto checkpoint ponto recuperação workflow automação jobs tarefas contexto retomar resumo"
    HubTab.SETUP -> "assistente setup conta configuração permissões diagnóstico instalação"
    HubTab.CONNECTORS -> "google gmail e-mail email drive notion mcp ferramenta externa conta oauth conector"
    HubTab.VOICE -> "jarvis nova atlas tts microfone voz speech reconhecimento ativação live"
    HubTab.AGENTS -> "agentes subagentes equipe planner executor auditor delegar coordenar revisão tokens cancelar multiagente"
    HubTab.STUDIO -> "estúdio vídeo filme edição áudio timeline narração fotografia legenda reels mp4"
    HubTab.REVERSE -> "engenharia reversa apk dex binário elf so biblioteca nativa craft evidência decompilar comparar versões jogo arquivo"
    HubTab.EVOLUTION -> "evolução aprendizado experiências harness estratégias adaptativo rollback experimentos memória operacional"
    HubTab.PROJECTS -> "minecraft bedrock addon build projeto checkpoint plano"
    HubTab.IDE -> "editor json xml código índice semântico arquivo sintaxe"
    HubTab.TERMUX -> "terminal shell comando android python processo docker container runtime runtimes execução manual"
    HubTab.REMOTE -> "ssh scp nuvem remoto vps worker chave fingerprint docker container servidor runtime runtimes"
    HubTab.ROUTINES -> "rotinas lembrete repetição calendário diário horário agenda automação"
    HubTab.WORKFLOWS -> "workflow fluxo n8n automação visual etapas agenda evento social produção"
    HubTab.BACKGROUND -> "fila background pausa jobs cancelar retomar"
    HubTab.PERSISTENT -> "automação rotina agendamento notificação monitoramento eventos"
    HubTab.GITHUB -> "git repo pull request actions branch commit workflow build apk"
    HubTab.CLOUD -> "devin cloud nuvem agente externo sessão acu organização api cognição"
    HubTab.PLUGINS -> "plugin skills habilidade extensões extensão catálogo manifest"
    HubTab.API -> "webhook endpoint painel local http token"
    HubTab.SOCIAL -> "instagram youtube tiktok facebook telegram whatsapp gmail kwai social publicar reels métricas api oficial"
    HubTab.MEMORY -> "memória lembrança histórico projeto escopo exportar"
    HubTab.SECURITY -> "segurança auditoria keystore bloqueio permissões log"
}

private val combiningMarks = Regex("""\p{M}+""")
private fun String.searchText() =
    Normalizer.normalize(lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(combiningMarks, "")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedHubScreen(
    onBack: () -> Unit,
    onOpenConnectors: () -> Unit,
    onRunPromptInChat: (String) -> Unit,
    onOpenVoice: () -> Unit,
    onOpenRoutines: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf<HubTab?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val selected = tab
    fun openTab(target: HubTab) {
        when (target) {
            HubTab.CONNECTORS -> onOpenConnectors()
            HubTab.VOICE -> onOpenVoice()
            HubTab.ROUTINES -> onOpenRoutines()
            else -> tab = target
        }
    }

    BackHandler(enabled = selected != null) { tab = null }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(selected?.label() ?: hubTr("NEXUS Hub", "Central NEXUS")) },
                navigationIcon = {
                    IconButton(onClick = { if (selected == null) onBack() else tab = null }) {
                        Icon(PuIcons.Back, contentDescription = hubTr("Back", "Voltar"))
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                if (selected == null) {
                    HubDirectory(query, { query = it }, ::openTab, onOpenSettings)
                } else {
                    val section = HubSection.entries.first { selected in it.tabs }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tabPurpose(selected), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (section.tabs.size > 1) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                section.tabs.forEach { sibling ->
                                    FilterChip(
                                        selected = sibling == selected,
                                        onClick = { openTab(sibling) },
                                        label = { Text(sibling.label()) },
                                    )
                                }
                            }
                        }
                    }
                    when (selected) {
                        HubTab.STATUS -> StatusTab()
                        HubTab.DOCTOR -> DoctorTab()
                        HubTab.SETUP -> SetupTab(::openTab, onOpenSettings)
                        HubTab.AGENTS -> AgentsTab(onRunPromptInChat)
                        HubTab.WORKSPACE -> WorkspaceTab(onRunPromptInChat)
                        HubTab.PROJECTS -> ProjectsTab()
                        HubTab.STUDIO -> com.nexusai.ui.studio.StudioScreen(onRunPromptInChat)
                        HubTab.REVERSE -> ReverseEngineeringStudioScreen()
                        HubTab.EVOLUTION -> EvolutionCenterScreen()
                        HubTab.IDE -> IdeTab()
                        HubTab.TERMUX -> TermuxTab()
                        HubTab.REMOTE -> RemoteSshTab()
                        HubTab.BACKGROUND -> BackgroundTab()
                        HubTab.WORKFLOWS -> WorkflowCenterScreen()
                        HubTab.PERSISTENT -> PersistentAgentTab()
                        HubTab.GITHUB -> GitHubTab(onRunPromptInChat)
                        HubTab.CLOUD -> CloudAgentsTab(onRunPromptInChat)
                        HubTab.PLUGINS -> PluginsTab()
                        HubTab.SOCIAL -> SocialApiTab()
                        HubTab.API -> LocalApiTab()
                        HubTab.MEMORY -> MemoryTab()
                        HubTab.SECURITY -> SecurityTab()
                        HubTab.VOICE, HubTab.CONNECTORS, HubTab.ROUTINES -> Unit
                    }
                }
            }
        }
    }
}

@Composable
private fun HubDirectory(query: String, onQuery: (String) -> Unit, onOpen: (HubTab) -> Unit, onOpenSettings: () -> Unit) {
    var showAllAreas by rememberSaveable { mutableStateOf(false) }
    val words = query.searchText().split(Regex("""\s+""")).filter { it.isNotEmpty() }
    val sections = HubSection.entries.mapNotNull { group ->
        val matches = group.tabs.filter { tab ->
            val searchable = "${group.label()} ${tab.label()} ${tabPurpose(tab)} ${tab.searchTerms()}".searchText()
            words.all { it in searchable }
        }
        if (matches.isEmpty()) null else group to matches
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(hubTr("Start here", "Comece por aqui"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(hubTr("Choose the outcome you want. Each area says exactly what it controls; use search only when you already know the tool name.", "Escolha o resultado desejado. Cada área explica exatamente o que controla; use a busca quando já souber o nome da ferramenta."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = query,
                    onValueChange = onQuery,
                    label = { Text(hubTr("Find a tool or integration", "Buscar ferramenta ou integração")) },
                    leadingIcon = { Icon(PuIcons.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotBlank()) {
                        { TextButton(onClick = { onQuery("") }) { Text(hubTr("Clear", "Limpar")) } }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                if (query.isBlank()) {
                    QuickActionCard(
                        hubTr("Check whether everything is working", "Verificar se tudo está funcionando"),
                    hubTr("Tests internet, AI provider, GitHub, Termux, MCP, permissions and storage.", "Testa internet, provedor de IA, GitHub, Termux, MCP, permissões e armazenamento."),
                ) { onOpen(HubTab.DOCTOR) }
                QuickActionCard(
                    hubTr("Connect accounts and AI providers", "Conectar contas e provedores de IA"),
                    hubTr("Guides missing setup without exposing tokens or inventing unsupported login methods.", "Guia a configuração que falta sem expor tokens nem inventar métodos de login não suportados."),
                ) { onOpen(HubTab.SETUP) }
                LanguageQuickCard()
                QuickActionCard(
                    hubTr("Work on a code project", "Trabalhar em um projeto de código"),
                    hubTr("Open projects, inspect diffs, run tests and continue coding with evidence.", "Abra projetos, inspecione diffs, execute testes e continue código com evidências."),
                ) { onOpen(HubTab.PROJECTS) }
                QuickActionCard(
                    hubTr("Coordinate a team of agents", "Coordenar uma equipe de agentes"),
                    hubTr("Delegate planner, executor and auditor roles while the main NEXUS agent stays responsible.", "Delegue papéis de planejador, executor e auditor enquanto o agente principal do NEXUS continua responsável."),
                ) { onOpen(HubTab.AGENTS) }
                QuickActionCard(
                    hubTr("Open full settings", "Abrir configurações completas"),
                    hubTr("Adjust language, model, privacy, confirmations, memory retention, notifications and Android permissions.", "Ajuste idioma, modelo, privacidade, confirmações, retenção de memória, notificações e permissões Android."),
                    onOpenSettings,
                )
                QuickActionCard(
                    hubTr("Create an automation", "Criar uma automação"),
                    hubTr("Create automations with steps, schedules, events and recovery points.", "Crie automações em etapas com horários, eventos e pontos de recuperação."),
                ) { onOpen(HubTab.WORKFLOWS) }
                }
            }
        }
        val searching = query.isNotBlank()
        if (!searching && !showAllAreas) {
            item {
                QuickActionCard(
                    hubTr("Show every tool and advanced area", "Ver todas as ferramentas e áreas avançadas"),
                    hubTr("Open the complete technical directory only when you need a specific integration, execution environment, API or advanced control.", "Abra o diretório técnico completo somente quando precisar de uma integração, ambiente de execução, API ou controle avançado específico."),
                ) { showAllAreas = true }
            }
        }
        if ((searching || showAllAreas) && sections.isEmpty()) {
            item {
                Text(hubTr("No tools match this search.", "Nenhuma ferramenta encontrada."), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (!searching && showAllAreas) {
            item {
                TextButton(onClick = { showAllAreas = false }, modifier = Modifier.fillMaxWidth()) {
                    Text(hubTr("Hide advanced areas", "Ocultar áreas avançadas"))
                }
            }
        }
        if (searching || showAllAreas) sections.forEach { (group, matches) ->
            item(key = group.name) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(group.label(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                        matches.forEachIndexed { index, tab ->
                            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                            HubDirectoryRow(tab, onOpen)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageQuickCard() {
    val scope = rememberCoroutineScope()
    val appLanguage by AppGraph.settings.appLanguage.collectAsState(initial = "auto")
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(hubTr("Interface language", "Idioma da interface"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(hubTr("Choose the language here; Portuguese is applied immediately across the interface. External commands, providers and technical errors keep their original format.", "Escolha o idioma aqui; o português é aplicado imediatamente à interface. Comandos, provedores e erros técnicos externos continuam no formato original."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("auto" to hubTr("Automatic", "Automático"), "pt" to "Português", "en" to "English").forEach { (value, label) ->
                    FilterChip(selected = appLanguage == value, onClick = { scope.launch { AppGraph.settings.setAppLanguage(value) } }, label = { Text(label) })
                }
            }
        }
    }
}

@Composable
private fun QuickActionCard(title: String, description: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HubDirectoryRow(tab: HubTab, onOpen: (HubTab) -> Unit) {
    Surface(onClick = { onOpen(tab) }, color = Color.Transparent) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(tab.label(), style = MaterialTheme.typography.titleSmall)
                Text(tabPurpose(tab), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(PuIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun operationModeDescription(mode: OperationMode): String = when (mode) {
    OperationMode.AUTO -> hubTr("Chooses an operating mode for each request.", "Escolhe o modo de operação para cada pedido.")
    OperationMode.NORMAL -> hubTr("General-purpose chat and tasks with balanced settings.", "Use para conversar e resolver tarefas comuns com ajustes equilibrados.")
    OperationMode.FAST -> hubTr("Prioritizes shorter, simpler requests.", "Prioriza pedidos curtos e diretos.")
    OperationMode.ADVANCED_REASONING -> hubTr("Gives complex analysis more reasoning and steps when supported.", "Dá mais espaço para raciocínio e etapas em análises complexas, conforme o suporte do provedor.")
    OperationMode.PROGRAMMER -> hubTr("Uses coding, editing and validation workflows.", "Prioriza escrever, editar e validar código.")
    OperationMode.PROGRAMMER_EXPERT -> hubTr("Adds deeper planning and verification for complex code changes.", "Dedica mais etapas a planejamento e verificação em mudanças complexas de código.")
    OperationMode.RESEARCH -> hubTr("Prioritizes searching and checking sources when web search is available.", "Prioriza pesquisar e conferir fontes quando a busca na web está disponível.")
    OperationMode.AUTOMATION -> hubTr("Plans and executes authorized task steps.", "Planeja e executa as etapas autorizadas de uma tarefa.")
    OperationMode.CUSTOM -> hubTr("Uses the configured settings and personalization.", "Segue os ajustes e a personalização que você definiu.")
}

@Composable
private fun StatusTab() {
    val scope = rememberCoroutineScope()
    val servers by AppGraph.connectors.store.servers.collectAsState()
    val google by AppGraph.connectors.store.google.collectAsState()
    val tasks by AppGraph.backgroundTasks.tasks.collectAsState()
    val memories by AppGraph.scopedMemory.entries.collectAsState()
    val auditEvents by AppGraph.audit.events.collectAsState()
    var termux by remember { mutableStateOf<TermuxStatus?>(null) }
    var modelReady by remember { mutableStateOf<Boolean?>(null) }
    var githubReady by remember { mutableStateOf<Boolean?>(null) }
    var cloudReady by remember { mutableStateOf<Boolean?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var usageSummary by remember { mutableStateOf("") }
    var currentProvider by remember { mutableStateOf("") }
    var currentModel by remember { mutableStateOf("") }
    var toolLimitInput by remember { mutableStateOf("") }
    var effectiveToolLimit by remember { mutableStateOf(128) }
    val operationMode by AppGraph.settings.operationMode.collectAsState(initial = OperationMode.AUTO)
    val agentOperationLevel by AppGraph.settings.agentOperationLevel.collectAsState(initial = AgentOperationLevel.AGENT)
    val autonomyLevel by AppGraph.settings.autonomyLevel.collectAsState(initial = 2)
    val modelFallback by AppGraph.settings.modelFallback.collectAsState(initial = false)
    val economyMode by AppGraph.settings.economyMode.collectAsState(initial = false)
    val appLanguage by AppGraph.settings.appLanguage.collectAsState(initial = "auto")
    val featureManual by AppGraph.settings.featureManualMode.collectAsState(initial = false)
    val disabledFeatureGroups by AppGraph.settings.disabledFeatureGroups.collectAsState(initial = emptySet())
    val accessibilityConnected by NexusAIAccessibilityService.connected.collectAsState()
    val accessibilityVisualControl by AppGraph.settings.accessibilityVisualControlEnabled.collectAsState(initial = false)
    val tokenPanel by com.nexusai.model.TokenBudgetManager.panel.collectAsState()
    val reasoningDiag by com.nexusai.app.ReasoningDiagnosticsCenter.latest.collectAsState()
    val agenticPlan by AppGraph.agenticCenter.plan.collectAsState()
    val subagents by AppGraph.subagents.records.collectAsState()
    val context = LocalContext.current
    var itpmInput by remember { mutableStateOf("") }
    var tpmInput by remember { mutableStateOf("") }
    var rpmInput by remember { mutableStateOf("") }
    var rpdInput by remember { mutableStateOf("") }
    var inputCostInput by remember { mutableStateOf("") }
    var outputCostInput by remember { mutableStateOf("") }

    suspend fun refresh() {
        AppGraph.connectors.store.load()
        AppGraph.backgroundTasks.load()
        AppGraph.scopedMemory.load()
        AppGraph.audit.load()
        termux = runCatching { AppGraph.termuxBridge.status() }.getOrNull()
        modelReady = runCatching { AppGraph.runner.resolveBackend() != null }.getOrDefault(false)
        githubReady = runCatching { !AppGraph.settings.readSecret(GitHubClient.SECRET_NAME).isNullOrBlank() }.getOrDefault(false)
        cloudReady = runCatching {
            !AppGraph.settings.readSecret(DevinCloudClient.SECRET_API_TOKEN).isNullOrBlank() &&
                !AppGraph.settings.readSecret(DevinCloudClient.SECRET_ORG_ID).isNullOrBlank()
        }.getOrDefault(false)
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
        toolLimitInput = effectiveToolLimit.toString()
        runCatching {
            val mode = AppGraph.settings.authMode.first()
            val model = AppGraph.settings.modelFor(mode).first()
            val limits = AppGraph.settings.effectiveRateLimits(mode, model)
            itpmInput = limits.inputTokensPerMinute.takeIf { it > 0 }?.toString() ?: ""
            tpmInput = limits.totalTokensPerMinute.takeIf { it > 0 }?.toString() ?: ""
            rpmInput = limits.requestsPerMinute.takeIf { it > 0 }?.toString() ?: ""
            rpdInput = limits.requestsPerDay.takeIf { it > 0 }?.toString() ?: ""
            inputCostInput = AppGraph.settings.inputCostPerMillionUsd.first().takeIf { it > 0.0 }?.toString() ?: ""
            outputCostInput = AppGraph.settings.outputCostPerMillionUsd.first().takeIf { it > 0.0 }?.toString() ?: ""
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
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DiagnosticLine(hubTr("AI provider", "Provedor de IA"), modelReady?.let { if (it) hubTr("configured", "configurado") else hubTr("not configured", "não configurado") } ?: "...")
                    DiagnosticLine(hubTr("Termux", "Termux"), termux?.let {
                        hubTr(
                            "installed=${it.termuxInstalled}, RUN_COMMAND=${it.runCommandPermissionGranted}, bridge=${it.httpBridgeReachable}",
                            "instalado=${it.termuxInstalled}, RUN_COMMAND=${it.runCommandPermissionGranted}, ponte=${it.httpBridgeReachable}",
                        )
                    } ?: hubTr("unavailable", "indisponível"))
                    DiagnosticLine(hubTr("Accessibility service", "Serviço de acessibilidade"), if (accessibilityConnected) hubTr("connected", "conectado") else hubTr("not connected/optional", "não conectado/opcional"))
                    DiagnosticLine(hubTr("GitHub token", "Token do GitHub"), githubReady?.let { if (it) hubTr("saved encrypted", "salvo criptografado") else hubTr("missing", "ausente") } ?: "...")
                    DiagnosticLine(hubTr("Devin Cloud", "Devin Cloud"), cloudReady?.let { if (it) hubTr("configured encrypted", "configurado criptografado") else hubTr("not configured", "não configurado") } ?: "...")
                    DiagnosticLine(hubTr("MCP servers", "Servidores MCP"), hubTr("${servers.size} configured (${servers.count { it.enabled }} enabled)", "${servers.size} configurados (${servers.count { it.enabled }} ativos)"))
                    DiagnosticLine(hubTr("Google connector", "Conector Google"), if (google?.connected == true) hubTr("connected", "conectado") else hubTr("not connected", "não conectado"))
                    DiagnosticLine(hubTr("Background tasks", "Tarefas em segundo plano"), hubTr("${tasks.size} total, ${tasks.count { it.status.name == "RUNNING" || it.status.name == "QUEUED" }} active", "${tasks.size} no total, ${tasks.count { it.status.name == "RUNNING" || it.status.name == "QUEUED" }} ativas"))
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
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Operational Status & Diagnostics", "Status operacional e diagnóstico"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Execution mode", "Modo de execução"), style = MaterialTheme.typography.labelLarge)
                    val modeLabels = mapOf(
                        OperationMode.AUTO to ("Auto" to "Automático"),
                        OperationMode.NORMAL to ("Normal" to "Normal"),
                        OperationMode.FAST to ("Fast" to "Rápido"),
                        OperationMode.ADVANCED_REASONING to ("Advanced reasoning" to "Raciocínio avançado"),
                        OperationMode.PROGRAMMER to ("Programmer" to "Programador"),
                        OperationMode.PROGRAMMER_EXPERT to ("Programmer Expert" to "Programador Expert"),
                        OperationMode.RESEARCH to ("Research" to "Pesquisa"),
                        OperationMode.AUTOMATION to ("Automation" to "Automação"),
                        OperationMode.CUSTOM to ("Custom" to "Personalizado"),
                    )
                    listOf(
                        listOf(OperationMode.AUTO, OperationMode.NORMAL, OperationMode.FAST, OperationMode.ADVANCED_REASONING),
                        listOf(OperationMode.PROGRAMMER, OperationMode.PROGRAMMER_EXPERT, OperationMode.RESEARCH, OperationMode.AUTOMATION, OperationMode.CUSTOM),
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
                    Text(operationModeDescription(operationMode), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Autonomy operation level", "Nível de operação do agente"), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(
                            AgentOperationLevel.CHAT to ("Chat normal" to "Chat normal"),
                            AgentOperationLevel.AGENT to ("Agent" to "Agente"),
                            AgentOperationLevel.AGENT_EXPERT to ("Agent Expert" to "Agente Expert"),
                            AgentOperationLevel.PERSISTENT to ("Persistent" to "Persistente"),
                        ).forEach { (level, label) ->
                            FilterChip(
                                selected = agentOperationLevel == level,
                                onClick = { scope.launch { AppGraph.settings.setAgentOperationLevel(level) } },
                                label = { Text(hubTr(label.first, label.second), style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    Text(hubTr("These levels are orthogonal to the specialist mode: they change step budget, reasoning floor and instructions. Persistent work itself runs only through durable objectives/background activations.", "Esses níveis são independentes do modo especialista: alteram etapas, piso de raciocínio e instruções. Trabalho persistente executa somente por objetivos duráveis/ativações em segundo plano."), style = MaterialTheme.typography.bodySmall)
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
                    Text(hubTr("Autonomy changes the step budget and recovery-point instructions; confirmations, risk gates and safety restrictions stay active.", "A autonomia altera o limite de etapas e as instruções de pontos de recuperação; confirmações, proteções de risco e restrições de segurança continuam ativas."), style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text(hubTr("Tool schema budget", "Limite de ferramentas enviadas"), style = MaterialTheme.typography.labelLarge)
                    Text(hubTr("Provider/model", "Provedor/modelo") + ": $currentProvider / $currentModel", style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Effective cap: $effectiveToolLimit. The full registry remains available through runtime discovery instead of being sent at once.", "Limite efetivo: $effectiveToolLimit. O registro completo continua disponível por descoberta em execução, sem ser enviado de uma vez."), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = toolLimitInput,
                            onValueChange = { toolLimitInput = it.filter(Char::isDigit).take(3) },
                            label = { Text(hubTr("Tool limit per request", "Limite de ferramentas por requisição")) },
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
                        OutlinedTextField(value = inputCostInput, onValueChange = { inputCostInput = it.filter { c -> c.isDigit() || c == '.' }.take(10) }, label = { Text(hubTr("Input USD / 1M tokens (optional)", "USD entrada / 1M tokens (opcional)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                        OutlinedTextField(value = outputCostInput, onValueChange = { outputCostInput = it.filter { c -> c.isDigit() || c == '.' }.take(10) }, label = { Text(hubTr("Output USD / 1M tokens (optional)", "USD saída / 1M tokens (opcional)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    }
                    Button(onClick = {
                        scope.launch {
                            val mode = AppGraph.settings.authMode.first()
                            val model = AppGraph.settings.modelFor(mode).first()
                            AppGraph.settings.setRateLimit(mode, model, "itpm", itpmInput.toIntOrNull())
                            AppGraph.settings.setRateLimit(mode, model, "tpm", tpmInput.toIntOrNull())
                            AppGraph.settings.setRateLimit(mode, model, "rpm", rpmInput.toIntOrNull())
                            AppGraph.settings.setRateLimit(mode, model, "rpd", rpdInput.toIntOrNull())
                            AppGraph.settings.setTokenCosts(inputCostInput.toDoubleOrNull(), outputCostInput.toDoubleOrNull())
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
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Agentic plan · execute · review", "Plano agêntico · executar · revisar"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val plan = agenticPlan
                    if (plan == null) {
                        Text(hubTr("No structured plan is active. When a task is complex, the agent creates a durable objective, criteria, steps, evidence and review here.", "Nenhum plano estruturado ativo. Em tarefas complexas, o agente cria objetivo, critérios, etapas, evidências e revisão duráveis aqui."), style = MaterialTheme.typography.bodySmall)
                    } else {
                        DiagnosticLine(hubTr("Phase", "Fase"), plan.phase.name.lowercase())
                        DiagnosticLine(hubTr("Progress", "Progresso"), "${plan.doneCount}/${plan.steps.size}")
                        Text(plan.objective, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        if (plan.successCriteria.isNotEmpty()) {
                            Text(hubTr("Success criteria", "Critérios de sucesso"), style = MaterialTheme.typography.labelLarge)
                            plan.successCriteria.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        }
                        Text(hubTr("Steps and evidence", "Etapas e evidências"), style = MaterialTheme.typography.labelLarge)
                        plan.steps.take(8).forEach { step ->
                            Text("• ${step.status.name.lowercase()} — ${step.text}", style = MaterialTheme.typography.bodySmall)
                            if (step.evidence.isNotBlank()) Text("  ${hubTr("evidence", "evidência")}: ${step.evidence}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (plan.reviewNotes.isNotEmpty()) {
                            Text(hubTr("Latest review", "Revisão mais recente"), style = MaterialTheme.typography.labelLarge)
                            Text(plan.reviewNotes.last(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Supervised headless subagents", "Subagentes headless supervisionados"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Up to 2 run in parallel using the same authenticated provider/model connection and quota. They analyze tasks but cannot control the device, access secrets or perform side effects; the main agent remains responsible.", "Até 2 executam em paralelo usando a mesma conexão/cota do provedor configurado. Eles analisam tarefas, mas não controlam o aparelho, não acessam segredos e não fazem ações externas; o agente principal continua responsável."), style = MaterialTheme.typography.bodySmall)
                    if (subagents.isEmpty()) {
                        Text(hubTr("No subagent has run in this app process.", "Nenhum subagente executou neste processo do aplicativo."), style = MaterialTheme.typography.bodySmall)
                    } else {
                        subagents.sortedByDescending { it.createdAtMs }.take(5).forEach { sub ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    DiagnosticLine(sub.id + " · " + sub.role, sub.status.name.lowercase() + " · " + sub.inputTokens + "/" + sub.outputTokens + " tokens")
                                }
                                if (sub.status == com.nexusai.app.SubagentStatus.QUEUED || sub.status == com.nexusai.app.SubagentStatus.RUNNING) {
                                    TextButton(onClick = { AppGraph.subagents.cancel(sub.id) }) { Text(hubTr("Cancel", "Cancelar")) }
                                }
                            }
                            Text(sub.task.take(180), style = MaterialTheme.typography.bodySmall)
                            if (sub.actions.isNotEmpty()) Text(hubTr("Actions", "Ações") + ": " + sub.actions.takeLast(4).joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (sub.result.isNotBlank()) Text(sub.result.take(500), style = MaterialTheme.typography.bodySmall)
                            if (sub.error.isNotBlank()) Text(sub.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Reasoning request diagnostics", "Diagnóstico real de raciocínio"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val d = reasoningDiag
                    if (d == null) {
                        Text(hubTr("No model request has run in this app process yet. Start a chat or task, then return here.", "Nenhuma requisição de modelo aconteceu neste processo ainda. Inicie um chat ou tarefa e volte aqui."), style = MaterialTheme.typography.bodySmall)
                    } else {
                        DiagnosticLine(hubTr("Requested/returned model", "Modelo solicitado/retornado"), d.requestedModel + " / " + (d.returnedModel ?: hubTr("not reported", "não informado")))
                        DiagnosticLine(hubTr("Requested/sent effort", "Raciocínio solicitado/enviado"), d.requestedEffort + " / " + (d.sentEffort ?: hubTr("omitted — unsupported", "omitido — sem suporte")))
                        DiagnosticLine(hubTr("Provider support", "Suporte do provedor"), d.providerSupport + " · " + d.supportedLevels)
                        DiagnosticLine(hubTr("Tokens in/out/cached", "Tokens entrada/saída/cache"), "${d.inputTokens}/${d.outputTokens}/${d.cachedTokens}")
                        DiagnosticLine(hubTr("Latency/status", "Latência/status"), "${d.latencyMs} ms · ${d.status}")
                        if (!d.error.isNullOrBlank()) DiagnosticLine(hubTr("Error", "Erro"), d.error!!)
                        Text(d.notes, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Optional accessibility control", "Controle visual opcional por acessibilidade"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    val systemEnabled = Permissions.status(context, PermissionKey.ACCESSIBILITY).granted
                    val manualDeviceBlocked = featureManual && "device" in disabledFeatureGroups
                    val aiVisualEnabled = accessibilityVisualControl && !manualDeviceBlocked
                    DiagnosticLine(hubTr("Android service", "Serviço Android"), if (systemEnabled) hubTr("enabled/authorized", "ativado/autorizado") else hubTr("off", "desativado"))
                    DiagnosticLine(hubTr("Live connection", "Conexão ativa"), if (accessibilityConnected) hubTr("connected", "conectado") else hubTr("not connected", "não conectado"))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(hubTr("Allow NEXUS AI visual control", "Permitir controle visual pela IA"), style = MaterialTheme.typography.bodyMedium)
                            Text(hubTr("When off, screen reading, taps, typing, scrolling and visual verification are blocked for the agent. Android still requires you to enable the service manually.", "Quando desligado, leitura de tela, toques, digitação, rolagem e verificação visual ficam bloqueados para o agente. O Android ainda exige ativação manual do serviço."), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = aiVisualEnabled, onCheckedChange = { enabled ->
                            scope.launch {
                                AppGraph.settings.setAccessibilityVisualControlEnabled(enabled)
                                AppGraph.audit.record("ACCESSIBILITY", "visual_control_toggle", "enabled=$enabled", allowed = true)
                            }
                        })
                    }
                    if (manualDeviceBlocked) {
                        Text(hubTr("The Phone control group is also disabled in AI Functions; enable it there after turning this on.", "O grupo Controle do celular também está desativado em Funções da IA; ative-o lá depois de ligar esta opção."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedButton(onClick = { Permissions.open(context, PermissionKey.ACCESSIBILITY) }) {
                        Text(hubTr("Open Android accessibility settings", "Abrir configurações de acessibilidade"))
                    }
                    Text(hubTr("Security: NEXUS cannot grant this permission to itself. Sensitive actions still require confirmation, and secure screens may block reading/capture.", "Segurança: o NEXUS não concede essa permissão a si mesmo. Ações sensíveis continuam exigindo confirmação, e telas seguras podem bloquear leitura/captura."), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hubTr("Recommended next actions", "Próximas ações recomendadas"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (modelReady == false) Text(hubTr("• Configure an AI provider in the app settings before running tasks.", "• Configure um provedor de IA nas configurações do aplicativo antes de executar tarefas."), style = MaterialTheme.typography.bodySmall)
                    if (termux?.termuxInstalled == false) Text(hubTr("• Install/open Termux and enable allow-external-apps for terminal tools.", "• Instale/abra o Termux e ative allow-external-apps para ferramentas de terminal."), style = MaterialTheme.typography.bodySmall)
                    if (githubReady == false) Text(hubTr("• Save a GitHub token in the GitHub tab if cloud builds and repository tools are needed.", "• Salve um token do GitHub na aba GitHub se precisar de compilações na nuvem e ferramentas de repositório."), style = MaterialTheme.typography.bodySmall)
                    if (cloudReady == false) Text(hubTr("• Configure Devin Cloud in Cloud agents only if you want external coding-agent sessions; it is optional and may consume paid ACUs.", "• Configure o Devin Cloud em Agentes na nuvem somente se quiser sessões externas de agente de código; é opcional e pode consumir ACUs pagos."), style = MaterialTheme.typography.bodySmall)
                    if (servers.isEmpty()) Text(hubTr("• Add an MCP server in Connectors if you want external tools.", "• Adicione um servidor MCP em Connectors se quiser ferramentas externas."), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.weight(0.42f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
        Text(value, modifier = Modifier.weight(0.58f), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, textAlign = TextAlign.End)
    }
}

@Composable
private fun WorkspaceTab(onRunPromptInChat: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val projects by AppGraph.projects.projects.collectAsState()
    val background by AppGraph.backgroundTasks.tasks.collectAsState()
    val workflows by AppGraph.workflowStore.workflows.collectAsState()
    val runs by AppGraph.workflowStore.runs.collectAsState()
    val subagents by AppGraph.subagents.records.collectAsState()

    LaunchedEffect(Unit) {
        AppGraph.projects.load()
        AppGraph.backgroundTasks.load()
        AppGraph.workflowStore.load()
    }

    val activeJobs = background.filter {
        it.status in setOf(
            com.nexusai.background.BackgroundTaskStatus.QUEUED,
            com.nexusai.background.BackgroundTaskStatus.RUNNING,
            com.nexusai.background.BackgroundTaskStatus.WAITING_NETWORK,
            com.nexusai.background.BackgroundTaskStatus.WAITING_SCREEN_UNLOCK,
        )
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(hubTr("Project progress", "Acompanhamento dos projetos"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("See what is in progress, continue a project in chat or save a recovery point to resume later.", "Veja o que está em andamento, continue um projeto no chat ou salve um ponto de recuperação para retomar depois."), style = MaterialTheme.typography.bodySmall)
                    Text(
                        hubTr("Projects", "Projetos") + ": ${projects.size} · " +
                            hubTr("tasks in progress", "tarefas em andamento") + ": ${activeJobs.size} · " +
                            hubTr("active automations", "automações ativas") + ": ${workflows.count { it.enabled }} de ${workflows.size} · " +
                            hubTr("agents working", "agentes trabalhando") + ": ${subagents.count { it.status == com.nexusai.app.SubagentStatus.RUNNING || it.status == com.nexusai.app.SubagentStatus.QUEUED }}",
                        style = MaterialTheme.typography.labelSmall,
                    )
                    runs.firstOrNull()?.let { run ->
                        Text(hubTr("Latest automation: ", "Automação mais recente: ") + "${run.workflowId} · ${HubStatusLabels.generic(run.status)} · ${run.stepResults.size} " + hubTr("steps", "etapas"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (projects.isEmpty()) {
            item { Text(hubTr("No projects are being tracked yet. Create one in Projects or ask the agent in chat.", "Nenhum projeto em acompanhamento ainda. Crie um em Projetos ou peça ao agente no chat."), style = MaterialTheme.typography.bodyMedium) }
        }
        items(projects.take(12), key = { it.id }) { project ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(project.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("${HubStatusLabels.projectType(project.type)} · ${project.localDir}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    val openTasks = project.tasks.filter { it.status != "completed" }
                    Text(hubTr("Open tasks", "Tarefas abertas") + ": ${openTasks.size} · " + hubTr("recovery points", "pontos de recuperação") + ": ${project.checkpoints.size} · " + hubTr("changes", "alterações") + ": ${project.modifications.size}", style = MaterialTheme.typography.bodySmall)
                    project.checkpoints.lastOrNull()?.let { cp ->
                        Text(hubTr("Latest recovery point: ", "Ponto de recuperação mais recente: ") + cp.label + " — " + cp.summary.take(180), style = MaterialTheme.typography.bodySmall)
                    }
                    val related = background.filter { it.projectId == project.id && it.status != com.nexusai.background.BackgroundTaskStatus.COMPLETED }
                    if (related.isNotEmpty()) {
                        Text(hubTr("Background tasks", "Tarefas em segundo plano") + ": " + related.joinToString(", ") { "${it.id}:${HubStatusLabels.background(it.status)}" }, style = MaterialTheme.typography.labelSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            onRunPromptInChat(hubTr("Use workspace_resume_context for project_id ${project.id}, review the evidence, then continue the highest-priority unfinished task. Do not claim completion without validation.", "Use workspace_resume_context para project_id ${project.id}, revise as evidências e continue a tarefa pendente de maior prioridade. Não declare conclusão sem validação."))
                        }) { Text(hubTr("Resume in chat", "Retomar no chat"), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(onClick = {
                            scope.launch {
                                AppGraph.projects.addCheckpoint(project.id, hubTr("Manual project review", "Revisão manual do projeto"), hubTr("User opened project progress and requested a recovery point to continue later.", "Você abriu o acompanhamento do projeto e solicitou um ponto de recuperação para continuar depois."))
                            }
                        }) { Text(hubTr("Save recovery point", "Salvar ponto de recuperação"), style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentsTab(onRunPromptInChat: (String) -> Unit) {
    val subagents by AppGraph.subagents.records.collectAsState()
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("What this area does", "O que esta área faz"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Use a team only for complex work. The default structured pipeline makes the planner organize first, the executor wait for that plan and implement only exact approved files when write scope is granted, and the auditor independently review the resulting evidence. The consolidation tool aggregates team reports without pretending automatic consensus; an optional team token budget can cancel remaining members when provider-reported usage reaches the limit, best-effort around in-flight calls. Planner/auditor stay read-only; executor writes are confirmed, backed up, locked and audited, while shell/secrets/device control remain unavailable. The main NEXUS agent verifies results and asks before sensitive actions. You can disable all multi-agent collaboration in the chat feature panel.", "Use uma equipe apenas para trabalho complexo. O pipeline estruturado padrão faz o planejador organizar primeiro, o executor aguardar esse plano e implementar somente arquivos exatos aprovados quando recebe escopo de escrita, e o auditor revisar as evidências resultantes independentemente. A ferramenta de consolidação agrega relatórios por equipe sem fingir consenso automático; um orçamento opcional de tokens da equipe pode cancelar membros restantes quando o uso reportado pelo provedor atinge o limite, com cancelamento de melhor esforço em chamadas em andamento. Planejador/auditor continuam somente leitura; escritas do executor são confirmadas, copiadas em backup, protegidas por locks e auditadas, enquanto shell/segredos/controle do dispositivo permanecem indisponíveis. O agente principal do NEXUS verifica resultados e pede confirmação antes de ações sensíveis. Você pode desativar toda a colaboração multiagente no painel de recursos do chat."), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            onRunPromptInChat(hubTr("Use subagent_delegate_team for this objective, wait for planner/executor/auditor evidence with subagent_team_result/subagent_result, consolidate conflicts explicitly, and verify through the main agent. If implementation requires file edits, identify exact files first and pass only those files in executor_write_paths. Objective: continue the highest-priority unfinished project task safely.", "Use subagent_delegate_team para este objetivo, aguarde evidências de planner/executor/auditor com subagent_team_result/subagent_result, consolide conflitos explicitamente e verifique pelo agente principal. Se a implementação exigir edição de arquivos, identifique primeiro os arquivos exatos e passe somente eles em executor_write_paths. Objetivo: continuar com segurança a tarefa pendente de maior prioridade do projeto."))
                        }) { Text(hubTr("Delegate team", "Delegar equipe")) }
                        OutlinedButton(onClick = {
                            onRunPromptInChat(hubTr("Use subagent_list, inspect active agents, cancel duplicates or stale work when appropriate, and report the real state in Portuguese.", "Use subagent_list, inspecione agentes ativos, cancele duplicatas ou trabalho obsoleto quando apropriado e relate o estado real em português."))
                        }) { Text(hubTr("Review agents", "Revisar agentes")) }
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Real agent status", "Status real dos agentes"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (subagents.isEmpty()) {
                        Text(hubTr("No supervised subagent has run in this app process.", "Nenhum subagente supervisionado executou neste processo do aplicativo."), style = MaterialTheme.typography.bodySmall)
                    } else {
                        subagents.sortedByDescending { it.createdAtMs }.forEach { sub ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${sub.role} · ${sub.status.name.lowercase()}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text("${sub.id} · ${sub.modelLabel} · tokens ${sub.inputTokens}/${sub.outputTokens}" + if (sub.teamId.isNotBlank()) " · ${sub.teamId}" else "", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                                    if (sub.dependsOn.isNotEmpty()) Text(hubTr("Waits for: ", "Aguarda: ") + sub.dependsOn.joinToString(","), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (sub.status == com.nexusai.app.SubagentStatus.QUEUED || sub.status == com.nexusai.app.SubagentStatus.RUNNING) {
                                    TextButton(onClick = { AppGraph.subagents.cancel(sub.id) }) { Text(hubTr("Cancel", "Cancelar")) }
                                }
                            }
                            Text(sub.task.take(220), style = MaterialTheme.typography.bodySmall)
                            if (sub.result.isNotBlank()) Text(sub.result.take(500), style = MaterialTheme.typography.bodySmall)
                            if (sub.error.isNotBlank()) Text(sub.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

private data class PendingProjectVerification(
    val projectId: String,
    val projectName: String,
    val projectDir: String,
    val kind: String,
    val command: String,
)

@Composable
private fun ProjectsTab() {
    val scope = rememberCoroutineScope()
    val projects by AppGraph.projects.projects.collectAsState()
    val defaultProjectsDir = remember { File(Environment.getExternalStorageDirectory(), "NexusAIProjects").absolutePath }
    var name by remember { mutableStateOf("") }
    var dir by remember { mutableStateOf(defaultProjectsDir) }
    var repo by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    val projectOutputs = remember { mutableStateMapOf<String, String>() }
    var runningProjectAction by remember { mutableStateOf<String?>(null) }
    var pendingProjectVerification by remember { mutableStateOf<PendingProjectVerification?>(null) }
    var pendingProjectDeletion by remember { mutableStateOf<com.nexusai.projects.ProjectRecord?>(null) }
    var projectSaveRunning by remember { mutableStateOf(false) }

    fun sameWorkspacePath(left: String, right: String): Boolean = runCatching {
        File(left).canonicalPath == File(right).canonicalPath
    }.getOrElse {
        left.trim().trimEnd(File.separatorChar) == right.trim().trimEnd(File.separatorChar)
    }

    fun runProjectAction(projectId: String, action: String, block: suspend () -> String) {
        if (runningProjectAction != null) return
        runningProjectAction = "$projectId:$action"
        projectOutputs[projectId] = hubTr("Running...", "Executando...")
        scope.launch {
            val result = runCatching { block() }.getOrElse { e ->
                hubTr("Error: ${e.message}", "Erro: ${e.message}")
            }
            projectOutputs[projectId] = result
            AppGraph.audit.record("TOOL", "project_direct_$action", "project=$projectId")
            runningProjectAction = null
        }
    }

    fun requestVerification(project: com.nexusai.projects.ProjectRecord, kind: String) {
        val command = if (kind == "build") project.buildConfig.buildCommand else project.buildConfig.testCommand
        if (command.isBlank()) {
            projectOutputs[project.id] = hubTr(
                "No $kind command is configured for this project.",
                "Nenhum comando de ${if (kind == "build") "compilação" else "teste"} está configurado para este projeto.",
            )
            return
        }
        pendingProjectVerification = PendingProjectVerification(project.id, project.name, project.localDir, kind, command)
    }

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
                    Text(
                        hubTr(
                            "If the default directory is unchanged, NEXUS uses a child folder named after the project. To import an existing project, enter its exact directory.",
                            "Se o diretório padrão não for alterado, o NEXUS usa uma subpasta com o nome do projeto. Para importar um projeto existente, informe o diretório exato dele.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(value = repo, onValueChange = { repo = it }, label = { Text(hubTr("GitHub repo (optional owner/name)", "Repositório GitHub (opcional dono/nome)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !projectSaveRunning,
                            onClick = {
                                if (projectSaveRunning) return@Button
                                projectSaveRunning = true
                                scope.launch {
                                    try {
                                        val projectName = name.trim()
                                        val targetDir = ProjectImportPlanner.targetDirectory(dir, projectName, defaultProjectsDir)
                                        status = when {
                                            projectName.isBlank() -> hubTr("Enter a project name.", "Informe um nome para o projeto.")
                                            targetDir.isBlank() -> hubTr("Enter a local project directory.", "Informe um diretório local para o projeto.")
                                            ProjectImportPlanner.hasControlCharacters(targetDir) -> hubTr("The project directory contains unsupported control characters.", "O diretório do projeto contém caracteres de controle não suportados.")
                                            else -> {
                                                val existing = projects.firstOrNull { sameWorkspacePath(it.localDir, targetDir) }
                                                if (existing != null) {
                                                    hubTr(
                                                        "This directory is already imported as '${existing.name}'.",
                                                        "Este diretório já está importado como '${existing.name}'.",
                                                    )
                                                } else {
                                                    runCatching {
                                                        AppGraph.projects.createOrImport(projectName, targetDir, "", repo)
                                                    }.fold(
                                                        onSuccess = { rec ->
                                                            AppGraph.audit.record("TOOL", "project_create", "${rec.name} (${rec.type}) at ${rec.localDir}")
                                                            name = ""
                                                            dir = defaultProjectsDir
                                                            repo = ""
                                                            hubTr("Saved project '${rec.name}' (${rec.type})", "Projeto '${rec.name}' salvo (${rec.type})")
                                                        },
                                                        onFailure = { e ->
                                                            if (e is ProjectAlreadyExistsException) {
                                                                hubTr(
                                                                    "This directory is already imported as '${e.existing.name}'.",
                                                                    "Este diretório já está importado como '${e.existing.name}'.",
                                                                )
                                                            } else {
                                                                hubTr(
                                                                    "Could not save project: ${e.message ?: e.javaClass.simpleName}",
                                                                    "Não foi possível salvar o projeto: ${e.message ?: e.javaClass.simpleName}",
                                                                )
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    } finally {
                                        projectSaveRunning = false
                                    }
                                }
                            },
                        ) { Text(if (projectSaveRunning) hubTr("Saving…", "Salvando…") else hubTr("Create / Import", "Criar / Importar")) }
                        OutlinedButton(
                            enabled = !projectSaveRunning,
                            onClick = {
                                if (projectSaveRunning) return@OutlinedButton
                                projectSaveRunning = true
                                scope.launch {
                                    try {
                                        status = if (name.trim().isBlank()) {
                                            hubTr("Enter a project name.", "Informe um nome para o projeto.")
                                        } else runCatching {
                                            val addonName = name.trim()
                                            val target = File(dir, addonName).absolutePath
                                            val msg = AppGraph.codingEngine.scaffoldBedrockAddon(target, addonName, "Bedrock Add-on")
                                            AppGraph.projects.createOrImport(addonName, target, "Minecraft Bedrock Add-on", repo)
                                            msg
                                        }.getOrElse { e ->
                                            if (e is ProjectAlreadyExistsException) {
                                                hubTr(
                                                    "This directory is already imported as '${e.existing.name}'.",
                                                    "Este diretório já está importado como '${e.existing.name}'.",
                                                )
                                            } else {
                                                hubTr(
                                                    "Could not create the Bedrock project: ${e.message ?: e.javaClass.simpleName}",
                                                    "Não foi possível criar o projeto Bedrock: ${e.message ?: e.javaClass.simpleName}",
                                                )
                                            }
                                        }
                                    } finally {
                                        projectSaveRunning = false
                                    }
                                }
                            },
                        ) { Text(hubTr("Scaffold Bedrock", "Criar base Bedrock")) }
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
                    Text(hubTr("Languages: ${p.languages.joinToString().ifEmpty { "-" }} | Recovery points: ${p.checkpoints.size}", "Linguagens: ${p.languages.joinToString().ifEmpty { "-" }} | Pontos de recuperação: ${p.checkpoints.size}"), style = MaterialTheme.typography.bodySmall)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        androidx.compose.foundation.layout.FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedButton(
                                enabled = runningProjectAction == null,
                                onClick = {
                                    runProjectAction(p.id, "open") { ProjectDirectActions.open(p.id) }
                                },
                            ) { Text(hubTr("Analyze now", "Analisar agora")) }
                            OutlinedButton(
                                enabled = runningProjectAction == null,
                                onClick = {
                                    runProjectAction(p.id, "status_diff") { ProjectDirectActions.statusAndDiff(p.id) }
                                },
                            ) { Text(hubTr("Status + diff", "Status + diff")) }
                            OutlinedButton(
                                enabled = runningProjectAction == null,
                                onClick = { requestVerification(p, "test") },
                            ) { Text(hubTr("Test", "Testar")) }
                            OutlinedButton(
                                enabled = runningProjectAction == null,
                                onClick = { requestVerification(p, "build") },
                            ) { Text(hubTr("Build", "Compilar")) }
                            TextButton(onClick = { pendingProjectDeletion = p }) { Text(hubTr("Remove", "Remover")) }
                        }
                        projectOutputs[p.id]?.takeIf { it.isNotBlank() }?.let { output ->
                            Text(output.take(5000), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }

    pendingProjectVerification?.let { pending ->
        val kindLabel = if (pending.kind == "build") {
            hubTr("build", "compilação")
        } else {
            hubTr("test", "teste")
        }
        AlertDialog(
            onDismissRequest = { pendingProjectVerification = null },
            title = { Text(hubTr("Confirm project $kindLabel", "Confirmar $kindLabel do projeto")) },
            text = {
                Text(
                    hubTr(
                        "This runs the real command in the project directory through Termux. Review it before continuing.",
                        "Isto executa o comando real no diretório do projeto pelo Termux. Revise antes de continuar.",
                    ) +
                        "\n\n" + hubTr("Project", "Projeto") + ": " + pending.projectName +
                        "\n" + hubTr("Directory", "Diretório") + ": " + pending.projectDir +
                        "\n" + hubTr("Command", "Comando") + ": " + pending.command,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val confirmed = pending
                    pendingProjectVerification = null
                    runProjectAction(confirmed.projectId, "verify_${confirmed.kind}") {
                        ProjectDirectActions.preconfirmedVerify(confirmed.projectId, confirmed.kind, confirmed.command)
                    }
                }) { Text(hubTr("Run verified command", "Executar comando revisado")) }
            },
            dismissButton = {
                TextButton(onClick = { pendingProjectVerification = null }) { Text(hubTr("Cancel", "Cancelar")) }
            },
        )
    }
    pendingProjectDeletion?.let { pending ->
        AlertDialog(
            onDismissRequest = { pendingProjectDeletion = null },
            title = { Text(hubTr("Remove project from NEXUS?", "Remover projeto do NEXUS?")) },
            text = {
                Text(
                    hubTr(
                        "This removes the project registration, recovery points and NEXUS history. Files in the directory are not deleted.",
                        "Isto remove o registro do projeto, pontos de recuperação e histórico mantidos pelo NEXUS. Os arquivos do diretório não são apagados.",
                    ) + "\n\n" + hubTr("Project", "Projeto") + ": " + pending.name +
                        "\n" + hubTr("Directory", "Diretório") + ": " + pending.localDir,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val confirmed = pending
                    pendingProjectDeletion = null
                    scope.launch {
                        AppGraph.projects.delete(confirmed.id)
                        projectOutputs.remove(confirmed.id)
                        AppGraph.audit.record("TOOL", "project_remove", "${confirmed.name} at ${confirmed.localDir}")
                        status = hubTr("Project removed from NEXUS; files were kept.", "Projeto removido do NEXUS; os arquivos foram mantidos.")
                    }
                }) { Text(hubTr("Remove project", "Remover projeto")) }
            },
            dismissButton = {
                TextButton(onClick = { pendingProjectDeletion = null }) { Text(hubTr("Cancel", "Cancelar")) }
            },
        )
    }
}

@Composable
private fun TermuxTab() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<TermuxStatus?>(null) }
    var tokenInput by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("uname -a && python3 --version") }
    var output by remember { mutableStateOf("") }
    var runtimeReport by remember { mutableStateOf("") }
    var runtimeId by remember { mutableStateOf("") }
    var runtimeCommand by remember { mutableStateOf("echo runtime_ok && hostname && whoami") }
    var runtimeOutput by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var runtimeRunning by remember { mutableStateOf(false) }
    var runtimeConfirmationVisible by remember { mutableStateOf(false) }
    var transferLocalPath by remember { mutableStateOf("") }
    var transferRemotePath by remember { mutableStateOf("") }
    var transferUpload by remember { mutableStateOf(true) }
    var transferOutput by remember { mutableStateOf("") }
    var transferRunning by remember { mutableStateOf(false) }
    var transferConfirmationVisible by remember { mutableStateOf(false) }

    fun transferProblemText(problem: RuntimeManualTransfer.Problem): String = when (problem) {
        RuntimeManualTransfer.Problem.RUNTIME_REQUIRED -> hubTr("Choose an explicit runtime id such as ssh:<server-id> or docker:<server-id>; automatic selection is not used for file transfer.", "Escolha um id explícito de runtime como ssh:<server-id> ou docker:<server-id>; seleção automática não é usada para transferência de arquivos.")
        RuntimeManualTransfer.Problem.LOCAL_REQUIRED -> hubTr("Enter the local file path visible to Termux on this phone.", "Informe o caminho local do arquivo visível ao Termux neste telefone.")
        RuntimeManualTransfer.Problem.REMOTE_REQUIRED -> hubTr("Enter the remote server path or container://nexus-name/absolute/path target.", "Informe o caminho remoto do servidor ou o destino container://nexus-nome/caminho/absoluto.")
        RuntimeManualTransfer.Problem.CONTROL_CHARACTERS -> hubTr("Paths cannot contain control characters or line breaks.", "Os caminhos não podem conter caracteres de controle ou quebras de linha.")
        RuntimeManualTransfer.Problem.DOCKER_URI_REQUIRED -> hubTr("Docker transfer requires a target like container://nexus-name/absolute/path.", "A transferência Docker exige um destino como container://nexus-nome/caminho/absoluto.")
        RuntimeManualTransfer.Problem.INVALID_DOCKER_URI -> hubTr("The container target is invalid. Use a managed nexus-* container and an absolute path inside it.", "O destino do container é inválido. Use um container gerenciado nexus-* e um caminho absoluto dentro dele.")
        RuntimeManualTransfer.Problem.SSH_CONTAINER_URI_UNSUPPORTED -> hubTr("container:// targets belong to docker:<server-id>, not plain ssh:<server-id>.", "Destinos container:// pertencem a docker:<server-id>, não a ssh:<server-id> simples.")
    }

    fun executeManualTransfer() {
        if (transferRunning) return
        val requestedUpload = transferUpload
        val requestedLocalPath = transferLocalPath.trim()
        val requestedRemotePath = transferRemotePath.trim()
        scope.launch {
            transferRunning = true
            transferOutput = hubTr("Running...", "Executando...")
            val result = runCatching {
                val selected = AppGraph.runtimeCenter.select(
                    RuntimeExecutionRequest(command = "transfer", runtimeId = runtimeId.trim(), timeoutMs = 120_000),
                ) ?: error(hubTr("The selected runtime is not registered.", "O runtime selecionado não está registrado."))
                if (!selected.second.available || !selected.second.canTransferFiles) {
                    error(hubTr("This runtime is not currently available for real file transfer.", "Este runtime não está disponível agora para transferência real de arquivos."))
                }
                selected.first.transfer(
                    localPath = requestedLocalPath,
                    remotePath = requestedRemotePath,
                    upload = requestedUpload,
                    timeoutMs = 120_000,
                )
            }.getOrElse { e ->
                transferOutput = hubTr("Error: ${e.message}", "Erro: ${e.message}")
                transferRunning = false
                return@launch
            }
            AppGraph.audit.record(
                "RUNTIME",
                "manual_transfer",
                "runtime=${result.runtimeId} exit=${result.exitCode} upload=$requestedUpload local=${SecretRedactor.redact(requestedLocalPath).take(120)} remote=${SecretRedactor.redact(requestedRemotePath).take(120)}",
            )
            transferOutput = result.render()
            transferRunning = false
        }
    }

    fun executeManualRuntime() {
        if (runtimeRunning) return
        scope.launch {
            runtimeRunning = true
            runtimeOutput = hubTr("Running...", "Executando...")
            val result = runCatching {
                val request = RuntimeExecutionRequest(
                    command = runtimeCommand,
                    runtimeId = runtimeId.trim(),
                    timeoutMs = 60_000,
                )
                val selected = AppGraph.runtimeCenter.select(request)
                    ?: error(hubTr("No shell-capable runtime is available for this request.", "Nenhum runtime com shell está disponível para este pedido."))
                selected.first.execute(request)
            }.getOrElse { e ->
                runtimeOutput = hubTr("Error: ${e.message}", "Erro: ${e.message}")
                runtimeRunning = false
                return@launch
            }
            AppGraph.audit.record("RUNTIME", "manual_exec", "runtime=${result.runtimeId} exit=${result.exitCode} cmd=${SecretRedactor.redact(runtimeCommand).take(180)}")
            runtimeOutput = result.render()
            runtimeRunning = false
        }
    }

    LaunchedEffect(Lang.portuguese) {
        status = AppGraph.termuxBridge.status()
        runtimeReport = RuntimeUserPresentation.render(AppGraph.runtimeCenter.list(), Lang.portuguese)
    }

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
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(hubTr("Universal runtimes", "Runtimes universais"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { scope.launch { runtimeReport = RuntimeUserPresentation.render(AppGraph.runtimeCenter.list(), Lang.portuguese) } }) { Text(hubTr("Refresh", "Atualizar")) }
                    }
                    Text(hubTr("The agent chooses between these real environments for shell, builds, controlled Docker containers and file transfer. Android itself is not treated as a fake shell.", "O agente escolhe entre estes ambientes reais para shell, builds, containers Docker controlados e transferência de arquivos. O Android não é tratado como um shell fictício."), style = MaterialTheme.typography.bodySmall)
                    if (runtimeReport.isNotBlank()) Text(runtimeReport, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Manual runtime runner", "Execução manual de runtime"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Run one command through a real registered runtime. Leave the id blank for automatic selection; use ssh:<server-id> for SSH or docker:<server-id> only for controlled Docker operations such as status, run, start, logs, stop or remove. Normal commands execute immediately; destructive commands and package changes ask for explicit confirmation first.", "Execute um comando em um runtime real registrado. Deixe o id vazio para seleção automática; use ssh:<server-id> para SSH ou docker:<server-id> somente para operações Docker controladas como status, run, start, logs, stop ou remove. Comandos normais executam imediatamente; comandos destrutivos e alterações de pacotes pedem confirmação explícita antes."), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = runtimeId,
                        onValueChange = { runtimeId = it },
                        label = { Text(hubTr("Runtime id (blank = automatic)", "Id do runtime (vazio = automático)")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = runtimeCommand,
                        onValueChange = { runtimeCommand = it },
                        label = { Text(hubTr("Runtime command or operation", "Comando ou operação do runtime")) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { runtimeCommand = "echo runtime_ok && hostname && whoami" }) { Text(hubTr("SSH test command", "Comando de teste SSH")) }
                        OutlinedButton(onClick = { runtimeCommand = "status" }) { Text(hubTr("Docker status operation", "Operação de status Docker")) }
                    }
                    Button(
                        enabled = !runtimeRunning && runtimeCommand.isNotBlank(),
                        onClick = {
                            if (RuntimeManualSafety.assess(runtimeCommand, runtimeId.trim()).requiresConfirmation) {
                                runtimeConfirmationVisible = true
                            } else {
                                executeManualRuntime()
                            }
                        },
                    ) { Text(if (runtimeRunning) hubTr("Running...", "Executando...") else hubTr("Execute in runtime", "Executar no runtime")) }
                    if (runtimeOutput.isNotBlank()) {
                        Text(runtimeOutput, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Manual file transfer", "Transferência manual de arquivos"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Transfer one real file through the explicit runtime id above. Use ssh:<server-id> with a server path, or docker:<server-id> with container://nexus-name/absolute/path. Local paths must be visible to Termux on this phone. Every transfer asks for confirmation because it can overwrite data.", "Transfira um arquivo real usando o id explícito de runtime acima. Use ssh:<server-id> com um caminho do servidor, ou docker:<server-id> com container://nexus-nome/caminho/absoluto. Caminhos locais precisam estar visíveis ao Termux neste telefone. Toda transferência pede confirmação porque pode sobrescrever dados."), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (transferUpload) {
                            Button(onClick = { transferUpload = true }) { Text(hubTr("Upload to remote", "Enviar para remoto")) }
                            OutlinedButton(onClick = { transferUpload = false }) { Text(hubTr("Download to phone", "Baixar no telefone")) }
                        } else {
                            OutlinedButton(onClick = { transferUpload = true }) { Text(hubTr("Upload to remote", "Enviar para remoto")) }
                            Button(onClick = { transferUpload = false }) { Text(hubTr("Download to phone", "Baixar no telefone")) }
                        }
                    }
                    OutlinedTextField(
                        value = transferLocalPath,
                        onValueChange = { transferLocalPath = it },
                        label = { Text(hubTr("Local file visible to Termux", "Arquivo local visível ao Termux")) },
                        placeholder = { Text("/data/data/com.termux/files/home/arquivo.txt") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = transferRemotePath,
                        onValueChange = { transferRemotePath = it },
                        label = { Text(hubTr("Remote path or container URI", "Caminho remoto ou URI do container")) },
                        placeholder = { Text("container://nexus-nome/tmp/arquivo.txt") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Button(
                        enabled = !transferRunning && transferLocalPath.isNotBlank() && transferRemotePath.isNotBlank(),
                        onClick = {
                            val problem = RuntimeManualTransfer.validate(runtimeId, transferLocalPath, transferRemotePath)
                            if (problem == null) {
                                transferConfirmationVisible = true
                            } else {
                                transferOutput = transferProblemText(problem)
                            }
                        },
                    ) { Text(if (transferRunning) hubTr("Transferring...", "Transferindo...") else hubTr("Transfer file", "Transferir arquivo")) }
                    if (transferOutput.isNotBlank()) {
                        Text(transferOutput, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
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

    if (runtimeConfirmationVisible) {
        val assessment = RuntimeManualSafety.assess(runtimeCommand, runtimeId.trim())
        AlertDialog(
            onDismissRequest = { runtimeConfirmationVisible = false },
            title = { Text(hubTr("Confirm sensitive runtime command", "Confirmar comando sensível no runtime")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (assessment.destructive) {
                            hubTr("This command can delete data, stop processes/containers or change the system irreversibly. Review it carefully before executing.", "Este comando pode apagar dados, interromper processos/containers ou alterar o sistema de forma irreversível. Revise com cuidado antes de executar.")
                        } else {
                            hubTr("This command installs, removes or updates packages and can change the environment. Review it carefully before executing.", "Este comando instala, remove ou atualiza pacotes e pode alterar o ambiente. Revise com cuidado antes de executar.")
                        },
                    )
                    Text(hubTr("Runtime: ", "Runtime: ") + runtimeId.ifBlank { hubTr("automatic selection", "seleção automática") }, style = MaterialTheme.typography.bodySmall)
                    Text(runtimeCommand, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    enabled = !runtimeRunning,
                    onClick = {
                        runtimeConfirmationVisible = false
                        executeManualRuntime()
                    },
                ) { Text(hubTr("Execute anyway", "Executar mesmo assim")) }
            },
            dismissButton = {
                TextButton(onClick = {
                    runtimeConfirmationVisible = false
                    runtimeOutput = hubTr("Execution cancelled before running.", "Execução cancelada antes de iniciar.")
                }) { Text(hubTr("Cancel", "Cancelar")) }
            },
        )
    }

    if (transferConfirmationVisible) {
        AlertDialog(
            onDismissRequest = { transferConfirmationVisible = false },
            title = { Text(hubTr("Confirm file transfer", "Confirmar transferência de arquivo")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (transferUpload) {
                            hubTr("This upload can overwrite the destination file on the server/container. Review both paths before continuing.", "Este envio pode sobrescrever o arquivo de destino no servidor/container. Revise os dois caminhos antes de continuar.")
                        } else {
                            hubTr("This download can overwrite the local file visible to Termux on this phone. Review both paths before continuing.", "Este download pode sobrescrever o arquivo local visível ao Termux neste telefone. Revise os dois caminhos antes de continuar.")
                        },
                    )
                    Text(hubTr("Runtime: ", "Runtime: ") + runtimeId.trim(), style = MaterialTheme.typography.bodySmall)
                    Text((if (transferUpload) hubTr("Upload: ", "Enviar: ") else hubTr("Download: ", "Baixar: ")) + transferLocalPath + " ↔ " + transferRemotePath, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    enabled = !transferRunning,
                    onClick = {
                        transferConfirmationVisible = false
                        executeManualTransfer()
                    },
                ) { Text(hubTr("Transfer anyway", "Transferir mesmo assim")) }
            },
            dismissButton = {
                TextButton(onClick = {
                    transferConfirmationVisible = false
                    transferOutput = hubTr("Transfer cancelled before running.", "Transferência cancelada antes de iniciar.")
                }) { Text(hubTr("Cancel", "Cancelar")) }
            },
        )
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
                        FilterChip(selected = !headless, onClick = { headless = false }, label = { Text(hubTr("UI_DEPENDENT", "Depende da tela")) })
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
private fun GitHubTab(onRunPromptInChat: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var pat by remember { mutableStateOf("") }
    var repos by remember { mutableStateOf<List<GitHubRepoInfo>>(emptyList()) }
    var status by remember { mutableStateOf("") }
    var tokenSaved by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var oauthClientId by rememberSaveable { mutableStateOf("") }
    var oauthBusy by remember { mutableStateOf(false) }
    var deviceUserCode by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        oauthClientId = runCatching { AppGraph.settings.readSecret(GitHubDeviceAuth.SECRET_CLIENT_ID).orEmpty() }.getOrDefault("")
        tokenSaved = try {
            !AppGraph.settings.readSecret(GitHubClient.SECRET_NAME).isNullOrBlank()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            status = hubTr("Couldn't read the saved token.", "Não foi possível ler o token salvo.")
            false
        }
    }

    fun checkGitHub(candidate: String? = null) {
        if (busy) return
        busy = true
        status = hubTr("Checking GitHub…", "Testando o acesso ao GitHub…")
        scope.launch {
            try {
                val client = if (candidate == null) AppGraph.github else GitHubClient(AppGraph.http, tokenProvider = { candidate })
                val accessible = client.listRepos(100)
                if (candidate != null) {
                    AppGraph.settings.writeSecret(GitHubClient.SECRET_NAME, candidate)
                    tokenSaved = true
                    pat = ""
                }
                repos = accessible
                status = if (accessible.isEmpty()) {
                    hubTr("Token accepted. No repositories were returned. Check which repositories it can access.", "Token aceito. Nenhum repositório foi retornado. Confira a quais repositórios ele tem acesso.")
                } else {
                    hubTr("${accessible.size} repositories loaded.", "${accessible.size} repositórios carregados.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GitHubApiException) {
                status = when (e.status) {
                    401 -> hubTr("GitHub rejected the token. Check its value and expiration.", "O GitHub recusou o token. Confira o valor e a validade.")
                    403 -> hubTr("GitHub denied the request. Check repository access and API limits.", "O GitHub negou a solicitação. Confira o acesso ao repositório e os limites da API.")
                    else -> hubTr("GitHub returned HTTP ${e.status}.", "O GitHub retornou HTTP ${e.status}.")
                }
            } catch (_: Exception) {
                status = hubTr("Couldn't complete the GitHub check. Check your connection and try again.", "Não foi possível concluir o teste. Confira sua conexão e tente novamente.")
            } finally {
                busy = false
            }
        }
    }

    fun connectWithDeviceFlow() {
        if (oauthBusy) return
        val clientId = oauthClientId.trim()
        if (clientId.isBlank()) {
            status = hubTr("Paste the client id of your GitHub OAuth App first.", "Cole primeiro o client id do seu GitHub OAuth App.")
            return
        }
        oauthBusy = true
        deviceUserCode = ""
        status = hubTr("Starting official GitHub sign-in…", "Iniciando login oficial do GitHub…")
        scope.launch {
            try {
                val auth = GitHubDeviceAuth(AppGraph.http)
                val session = auth.start(clientId)
                AppGraph.settings.writeSecret(GitHubDeviceAuth.SECRET_CLIENT_ID, clientId)
                deviceUserCode = session.userCode
                status = hubTr("Confirm code ${session.userCode} in the browser. Waiting for GitHub authorization…", "Confirme o código ${session.userCode} no navegador. Aguardando autorização do GitHub…")
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(session.verificationUri))) }
                val result = auth.awaitAuthorization(clientId, session)
                AppGraph.settings.writeSecret(GitHubClient.SECRET_NAME, result.accessToken)
                tokenSaved = true
                deviceUserCode = ""
                val accessible = AppGraph.github.listRepos(100)
                repos = accessible
                status = hubTr("GitHub connected without copying a token. ${accessible.size} repositories loaded.", "GitHub conectado sem copiar token. ${accessible.size} repositórios carregados.")
            } catch (e: CancellationException) {
                status = hubTr("GitHub sign-in was cancelled.", "Login do GitHub cancelado.")
                throw e
            } catch (e: Exception) {
                deviceUserCode = ""
                status = (e.message ?: e.javaClass.simpleName).replace(Regex("(?i)(access_token|token)=\\S+"), "$1=[redacted]").take(280)
            } finally {
                oauthBusy = false
            }
        }
    }

    val shownRepos = repos.filter { repo -> repo.fullName.contains(filter.trim(), ignoreCase = true) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (tokenSaved) hubTr("Token saved", "Token salvo") else hubTr("No token saved", "Nenhum token salvo"),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(hubTr("The test checks repository listing. Commits and workflows need additional permissions on the repository.", "O teste verifica a listagem de repositórios. Commits e GitHub Actions exigem permissões adicionais no repositório."), style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text(hubTr("Official browser sign-in", "Login oficial pelo navegador"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        hubTr(
                            "One-time setup: create a GitHub OAuth App in Developer settings, enable Device Flow, then paste only its public client id here. After that you authorize in the browser and NEXUS stores the resulting token encrypted; you never copy the token manually.",
                            "Configuração única: crie um GitHub OAuth App nas configurações de desenvolvedor, ative Device Flow e cole aqui apenas o client id público. Depois você autoriza no navegador e o NEXUS guarda o token criptografado; não é preciso copiar o token manualmente.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/settings/developers"))) }
                    }, modifier = Modifier.fillMaxWidth()) { Text(hubTr("Open GitHub Developer settings", "Abrir configurações de desenvolvedor do GitHub")) }
                    OutlinedTextField(
                        value = oauthClientId,
                        onValueChange = { oauthClientId = it },
                        label = { Text(hubTr("GitHub OAuth App client id", "Client id do GitHub OAuth App")) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !oauthBusy,
                        singleLine = true,
                    )
                    if (deviceUserCode.isNotBlank()) {
                        Text(hubTr("Browser confirmation code: $deviceUserCode", "Código de confirmação no navegador: $deviceUserCode"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        enabled = oauthClientId.isNotBlank() && !oauthBusy,
                        onClick = { connectWithDeviceFlow() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (oauthBusy) hubTr("Waiting for GitHub…", "Aguardando GitHub…") else hubTr("Connect GitHub in browser", "Conectar GitHub pelo navegador")) }
                    HorizontalDivider()
                    Text(hubTr("Manual token fallback", "Alternativa com token manual"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = pat,
                        onValueChange = { pat = it },
                        label = { Text(hubTr("Personal access token", "Token de acesso pessoal")) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        singleLine = true,
                    )
                    Button(
                        enabled = pat.isNotBlank() && !busy,
                        onClick = { checkGitHub(pat.trim()) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(hubTr("Test and save token", "Testar e salvar token")) }
                    if (tokenSaved) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = { checkGitHub() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(hubTr("Test the saved token", "Testar o token salvo")) }
                        OutlinedButton(
                            enabled = !busy && !oauthBusy,
                            onClick = {
                                scope.launch {
                                    AppGraph.settings.writeSecret(GitHubClient.SECRET_NAME, null)
                                    tokenSaved = false
                                    repos = emptyList()
                                    status = hubTr("GitHub disconnected locally. To revoke the authorization on GitHub, open GitHub Settings → Applications.", "GitHub desconectado localmente. Para revogar a autorização no GitHub, abra Configurações → Applications.")
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(hubTr("Disconnect GitHub", "Desconectar GitHub")) }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (repos.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    label = { Text(hubTr("Filter loaded repositories", "Filtrar repositórios carregados")) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }
            if (shownRepos.isEmpty()) {
                item { Text(hubTr("No loaded repository matches.", "Nenhum repositório carregado corresponde ao filtro.")) }
            }
        }
        items(shownRepos, key = { it.fullName }) { r ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(r.fullName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(hubTr("${if (r.isPrivate) "Private" else "Public"} · Default branch: ${r.defaultBranch}", "${if (r.isPrivate) "Privado" else "Público"} · Branch padrão: ${r.defaultBranch}"), style = MaterialTheme.typography.bodySmall)
                    if (r.description.isNotBlank()) Text(r.description, style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = {
                            onRunPromptInChat(
                                hubTr(
                                    "I want to work on the GitHub repository `${r.fullName}` (default branch `${r.defaultBranch}`). Use only official GitHub tools. First inspect the repository structure and relevant files, summarize what you find, then ask which change I want. Do not create branches, commits or pull requests before I describe the objective and approve the plan.",
                                    "Quero trabalhar no repositório GitHub `${r.fullName}` (branch padrão `${r.defaultBranch}`). Use apenas ferramentas oficiais do GitHub. Primeiro inspecione a estrutura e os arquivos relevantes, resuma o que encontrar e pergunte qual alteração eu quero. Não crie branches, commits nem pull requests antes de eu descrever o objetivo e aprovar o plano.",
                                ),
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(hubTr("Start agent on this repository", "Iniciar agente neste repositório")) }
                }
            }
        }
    }
}


@Composable
private fun CloudAgentsTab(onRunPromptInChat: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var orgInput by rememberSaveable { mutableStateOf("") }
    var tokenInput by remember { mutableStateOf("") }
    var configured by remember { mutableStateOf(false) }
    var tokenSaved by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var sessions by remember { mutableStateOf<List<DevinCloudSession>>(emptyList()) }
    var disconnectArmed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        orgInput = runCatching { AppGraph.settings.readSecret(DevinCloudClient.SECRET_ORG_ID).orEmpty() }.getOrDefault("")
        tokenSaved = runCatching { !AppGraph.settings.readSecret(DevinCloudClient.SECRET_API_TOKEN).isNullOrBlank() }.getOrDefault(false)
        configured = orgInput.isNotBlank() && tokenSaved
    }

    fun probeText(probe: com.nexusai.cloud.DevinCloudProbe): String {
        val base = hubTr(
            "Credential accepted by the official API as ${probe.self.name} (${probe.self.principalType}).",
            "Credencial aceita pela API oficial como ${probe.self.name} (${probe.self.principalType}).",
        )
        val orgLine = if (probe.orgReadOk) {
            hubTr("Organization session listing is readable; ViewOrgSessions is available.", "A listagem de sessões da organização está legível; ViewOrgSessions está disponível.")
        } else {
            hubTr(
                "Credential validated, but organization session listing was not confirmed. Create/get may still work for sessions owned by this credential; list needs ViewOrgSessions. Detail: ${probe.orgReadError.take(160)}",
                "Credencial validada, mas a listagem de sessões da organização não foi confirmada. Criar/consultar ainda pode funcionar para sessões dessa credencial; listar exige ViewOrgSessions. Detalhe: ${probe.orgReadError.take(160)}",
            )
        }
        val mismatch = listOf(probe.self.orgId, probe.self.devinSessionsOrgId)
            .filter { it.isNotBlank() }
            .firstOrNull { it != orgInput.trim() }
            ?.let { "\n" + hubTr("Warning: the credential reports organization $it, different from the configured one.", "Aviso: a credencial reporta a organização $it, diferente da configurada.") }
            .orEmpty()
        return base + "\n" + orgLine + mismatch
    }

    fun errorText(e: Exception): String = when (e) {
        is DevinCloudApiException -> when (e.status) {
            401 -> hubTr("Devin Cloud rejected the credential. Check the API key and expiration.", "O Devin Cloud recusou a credencial. Confira a chave de API e a validade.")
            403 -> hubTr("Devin Cloud denied access. Check organization membership and permissions UseDevinSessions/ViewOrgSessions/ManageOrgSessions.", "O Devin Cloud negou acesso. Confira participação na organização e permissões UseDevinSessions/ViewOrgSessions/ManageOrgSessions.")
            404 -> hubTr("Devin Cloud organization or session was not found. Check the org id.", "Organização ou sessão do Devin Cloud não encontrada. Confira o org id.")
            429 -> hubTr("Devin Cloud rate limit reached. Wait and try again.", "Limite de requisições do Devin Cloud atingido. Aguarde e tente novamente.")
            else -> hubTr("Devin Cloud returned HTTP ${e.status}: ${e.message?.take(180)}", "O Devin Cloud retornou HTTP ${e.status}: ${e.message?.take(180)}")
        }
        else -> hubTr("Could not complete the Devin Cloud request. Check internet access and try again.", "Não foi possível concluir a solicitação do Devin Cloud. Confira a internet e tente novamente.")
    }

    fun refreshSessions() {
        if (busy || !configured) return
        busy = true
        scope.launch {
            try {
                sessions = AppGraph.devinCloud.listSessions(10)
                status = if (sessions.isEmpty()) hubTr("No Devin Cloud sessions returned.", "Nenhuma sessão do Devin Cloud foi retornada.") else hubTr("${sessions.size} Devin Cloud sessions loaded.", "${sessions.size} sessões do Devin Cloud carregadas.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = errorText(e)
            } finally {
                busy = false
            }
        }
    }

    fun testAndSave() {
        if (busy) return
        val org = orgInput.trim()
        val token = tokenInput.trim()
        try {
            DevinCloudClient.requireOrgId(org)
        } catch (e: IllegalArgumentException) {
            status = hubTr("Organization id must look like org-...", "O id da organização deve ter o formato org-...")
            return
        }
        if (token.isBlank()) {
            status = hubTr("Paste the Devin API key first.", "Cole primeiro a chave de API do Devin.")
            return
        }
        busy = true
        status = hubTr("Validating credential with the official Devin API…", "Validando credencial na API oficial do Devin…")
        scope.launch {
            try {
                val candidate = DevinCloudClient(
                    http = AppGraph.http,
                    tokenProvider = { token },
                    orgProvider = { org },
                )
                val probe = candidate.probe()
                AppGraph.settings.writeSecret(DevinCloudClient.SECRET_ORG_ID, org)
                AppGraph.settings.writeSecret(DevinCloudClient.SECRET_API_TOKEN, token)
                tokenInput = ""
                tokenSaved = true
                configured = true
                disconnectArmed = false
                status = probeText(probe) + "\n" + hubTr("Saved encrypted on this phone.", "Salvo criptografado neste celular.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = errorText(e)
            } finally {
                busy = false
            }
        }
    }

    fun testSaved() {
        if (busy || !configured) return
        busy = true
        status = hubTr("Testing the saved credential…", "Testando a credencial salva…")
        scope.launch {
            try {
                status = probeText(AppGraph.devinCloud.probe())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status = errorText(e)
            } finally {
                busy = false
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (configured) hubTr("Devin Cloud configured", "Devin Cloud configurado") else hubTr("Devin Cloud not configured", "Devin Cloud não configurado"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        hubTr(
                            "This uses the official Devin API v3 to create and supervise real external coding-agent sessions. It is not an arbitrary shell or fake cloud computer. Prompts and follow-ups leave this phone and sessions may consume paid ACUs.",
                            "Isto usa a API oficial Devin v3 para criar e supervisionar sessões reais de agentes de código externos. Não é shell arbitrário nem computador de nuvem fictício. Prompts e instruções saem do celular e sessões podem consumir ACUs pagos.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        hubTr(
                            "Recommended permissions: UseDevinSessions to create, ViewOrgSessions to list, ManageOrgSessions to send follow-ups or terminate. The token is stored encrypted and is never shown again.",
                            "Permissões recomendadas: UseDevinSessions para criar, ViewOrgSessions para listar, ManageOrgSessions para enviar instruções ou encerrar. O token fica criptografado e nunca é exibido novamente.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://docs.devin.ai/api-reference/getting-started/teams-quickstart"))) }
                    }, modifier = Modifier.fillMaxWidth()) { Text(hubTr("Open official API setup guide", "Abrir guia oficial de configuração da API")) }
                    OutlinedTextField(
                        value = orgInput,
                        onValueChange = { orgInput = it.trim() },
                        label = { Text(hubTr("Organization id (org-...)", "Id da organização (org-...)")) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text(hubTr("Devin API key", "Chave de API do Devin")) },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        singleLine = true,
                    )
                    Button(
                        enabled = orgInput.isNotBlank() && tokenInput.isNotBlank() && !busy,
                        onClick = { testAndSave() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (busy) hubTr("Testing…", "Testando…") else hubTr("Test and save credential", "Testar e salvar credencial")) }
                    if (configured) {
                        OutlinedButton(enabled = !busy, onClick = { testSaved() }, modifier = Modifier.fillMaxWidth()) {
                            Text(hubTr("Test saved credential", "Testar credencial salva"))
                        }
                        OutlinedButton(enabled = !busy, onClick = { refreshSessions() }, modifier = Modifier.fillMaxWidth()) {
                            Text(hubTr("List real sessions", "Listar sessões reais"))
                        }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                if (!disconnectArmed) {
                                    disconnectArmed = true
                                    status = hubTr("Press again to delete the locally saved org id and API token. This does not revoke the key server-side.", "Pressione novamente para apagar o org id e a chave salvos localmente. Isso não revoga a chave no servidor.")
                                } else {
                                    scope.launch {
                                        AppGraph.settings.writeSecret(DevinCloudClient.SECRET_ORG_ID, null)
                                        AppGraph.settings.writeSecret(DevinCloudClient.SECRET_API_TOKEN, null)
                                        configured = false
                                        tokenSaved = false
                                        sessions = emptyList()
                                        orgInput = ""
                                        disconnectArmed = false
                                        status = hubTr("Devin Cloud disconnected locally. Revoke the key in Devin settings if it may be compromised.", "Devin Cloud desconectado localmente. Revogue a chave nas configurações do Devin se ela puder ter sido comprometida.")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (disconnectArmed) hubTr("Confirm local disconnection", "Confirmar desconexão local") else hubTr("Disconnect Devin Cloud", "Desconectar Devin Cloud")) }
                    }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Delegate safely", "Delegar com segurança"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(hubTr("Use chat when you want NEXUS to create or supervise a cloud session. NEXUS asks before sending work externally, never puts secrets in the prompt automatically and verifies status/messages instead of claiming completion.", "Use o chat quando quiser que o NEXUS crie ou supervisione uma sessão na nuvem. O NEXUS pergunta antes de enviar trabalho externamente, não coloca segredos no prompt automaticamente e verifica status/mensagens em vez de declarar conclusão."), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(
                        enabled = configured,
                        onClick = {
                            onRunPromptInChat(hubTr(
                                "I want to delegate a coding task to a real Devin Cloud session. First use devin_cloud_status/devin_cloud_test and devin_cloud_repos. Then ask me for the exact objective, exact repository, cost limit and whether I approve external execution. Never include secrets in the prompt and do not claim completion until devin_cloud_get/devin_cloud_messages provide evidence.",
                                "Quero delegar uma tarefa de código a uma sessão real do Devin Cloud. Primeiro use devin_cloud_status/devin_cloud_test e devin_cloud_repos. Depois pergunte o objetivo exato, repositório exato, limite de custo e se aprovo a execução externa. Nunca inclua segredos no prompt e não declare conclusão até devin_cloud_get/devin_cloud_messages trazerem evidências.",
                            ))
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(hubTr("Start guided cloud delegation", "Iniciar delegação guiada na nuvem")) }
                }
            }
        }
        items(sessions, key = { it.sessionId }) { session ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(session.title.ifBlank { session.sessionId }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(hubTr("Status: ${session.status}/${session.statusDetail.ifBlank { "-" }} · ACU: ${session.acusConsumed}", "Status: ${session.status}/${session.statusDetail.ifBlank { "-" }} · ACU: ${session.acusConsumed}"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    if (session.pullRequests.isNotEmpty()) {
                        session.pullRequests.take(3).forEach { (url, state) -> Text("PR [$state]: $url", style = MaterialTheme.typography.bodySmall) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(session.url))) } }) {
                            Text(hubTr("Open", "Abrir"))
                        }
                        OutlinedButton(onClick = {
                            onRunPromptInChat(hubTr(
                                "Inspect Devin Cloud session ${session.sessionId}. Use devin_cloud_get and devin_cloud_messages, summarize real status/evidence, and ask before sending any follow-up or terminating it.",
                                "Inspecione a sessão Devin Cloud ${session.sessionId}. Use devin_cloud_get e devin_cloud_messages, resuma status/evidências reais e pergunte antes de enviar instrução ou encerrá-la.",
                            ))
                        }) { Text(hubTr("Inspect in chat", "Inspecionar no chat")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersistentAgentTab() {
    val scope = rememberCoroutineScope()
    val objectives by AppGraph.persistentObjectives.objectives.collectAsState()
    val tasks by AppGraph.backgroundTasks.tasks.collectAsState()
    val memories by AppGraph.scopedMemory.entries.collectAsState()
    val tokenPanel by com.nexusai.model.TokenBudgetManager.panel.collectAsState()
    val reasoningDiag by com.nexusai.app.ReasoningDiagnosticsCenter.latest.collectAsState()
    var title by remember { mutableStateOf("") }
    var objective by remember { mutableStateOf("") }
    var responsibilities by remember { mutableStateOf("") }
    var interval by remember { mutableStateOf("60") }
    var triggers by remember { mutableStateOf("") }
    var environment by remember { mutableStateOf(com.nexusai.persistent.PersistentExecutionEnvironment.LOCAL) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        AppGraph.persistentObjectives.load()
        AppGraph.backgroundTasks.load()
    }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Persistent Agent Engine", "Motor de Agente Persistente"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Durable objectives activate only on schedules, events or recovery. No idle model polling; execution uses the real background queue, checkpoints, scoped memory and audit.", "Objetivos duráveis ativam apenas por agenda, eventos ou recuperação. Sem polling ocioso do modelo; execução usa fila real em segundo plano, checkpoints, memória por escopo e auditoria."), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Shared token use: input/min=${tokenPanel.minuteInput}, total/min=${tokenPanel.minuteTotal}, rpm=${tokenPanel.minuteRequests}, rpd=${tokenPanel.dayRequests}", "Uso compartilhado: entrada/min=${tokenPanel.minuteInput}, total/min=${tokenPanel.minuteTotal}, rpm=${tokenPanel.minuteRequests}, rpd=${tokenPanel.dayRequests}"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
        item { NotificationMonitorCard() }
        item {
            val relevant = memories.filter { it.tags.contains("persistent-agent") || it.scope == com.nexusai.memory.MemoryScope.EPISODIC || it.scope == com.nexusai.memory.MemoryScope.PROCEDURAL }.take(5)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(hubTr("Relevant persistent memories", "Memórias persistentes relevantes"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (relevant.isEmpty()) Text(hubTr("No persistent episodic/procedural memory yet.", "Ainda não há memória episódica/procedural persistente."), style = MaterialTheme.typography.bodySmall)
                    relevant.forEach { m -> Text("• [${m.scope}] ${m.title}: ${m.content.take(160)}", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("New / replace objective", "Novo / substituir objetivo"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(hubTr("Title", "Título")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = objective, onValueChange = { objective = it }, label = { Text(hubTr("Permanent objective", "Objetivo permanente")) }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    OutlinedTextField(value = responsibilities, onValueChange = { responsibilities = it }, label = { Text(hubTr("Authorized responsibilities and limits", "Responsabilidades autorizadas e limites")) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                    OutlinedTextField(value = interval, onValueChange = { interval = it.filter(Char::isDigit).take(5) }, label = { Text(hubTr("Interval minutes (0 = event/manual)", "Intervalo em minutos (0 = evento/manual)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = triggers, onValueChange = { triggers = it }, label = { Text(hubTr("Event triggers, comma-separated", "Gatilhos de evento, separados por vírgula")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        com.nexusai.persistent.PersistentExecutionEnvironment.entries.forEach { env ->
                            FilterChip(selected = environment == env, onClick = { environment = env }, label = { Text(env.name) })
                        }
                    }
                    Button(enabled = objective.isNotBlank(), onClick = {
                        scope.launch {
                            val saved = AppGraph.persistentObjectives.upsert(
                                com.nexusai.persistent.PersistentObjective(
                                    id = "",
                                    title = title.ifBlank { objective.take(56) },
                                    objective = objective,
                                    responsibilities = responsibilities,
                                    status = com.nexusai.persistent.PersistentObjectiveStatus.QUEUED,
                                    environment = environment,
                                    intervalMinutes = interval.toIntOrNull() ?: 0,
                                    eventTriggers = triggers.split(',', ';').map { it.trim().lowercase() }.filter { it.isNotEmpty() },
                                    nextRunAtMs = 0L,
                                ),
                            )
                            AppGraph.audit.record("PERSISTENT", "objective_save_ui", saved.id)
                            AppGraph.persistentAgent.tick()
                            com.nexusai.background.AutonomousTaskService.start(AppGraph.appContext)
                            status = hubTr("Saved and queued ${saved.id}", "Salvo e enfileirado ${saved.id}")
                            title = ""; objective = ""; responsibilities = ""
                        }
                    }) { Text(hubTr("Start persistent objective", "Iniciar objetivo persistente")) }
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(objectives, key = { it.id }) { obj ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(obj.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("${obj.status} · ${obj.environment} · " + hubTr("priority", "prioridade") + "=${obj.priority} · " + hubTr("interval", "intervalo") + "=${obj.intervalMinutes}m", style = MaterialTheme.typography.labelMedium)
                    Text(obj.objective, style = MaterialTheme.typography.bodySmall)
                    val linked = tasks.firstOrNull { it.id == obj.activeTaskId }
                    if (linked != null) Text(hubTr("Active task ${linked.id}: ${linked.status}, ${linked.progressPercent}%, checkpoints=${linked.checkpoints.size}", "Tarefa ativa ${linked.id}: ${linked.status}, ${linked.progressPercent}%, checkpoints=${linked.checkpoints.size}"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    if (obj.nextRunAtMs > 0) Text(hubTr("Next activation timestamp: ${obj.nextRunAtMs}", "Próxima ativação: ${obj.nextRunAtMs}"), style = MaterialTheme.typography.bodySmall)
                    Text(hubTr("Tokens: ${obj.tokensUsed} · estimated cost: ${if (obj.estimatedCostUsd > 0.0) "$" + String.format("%.6f", obj.estimatedCostUsd) else "not configured"}", "Tokens: ${obj.tokensUsed} · custo estimado: ${if (obj.estimatedCostUsd > 0.0) "US$" + String.format("%.6f", obj.estimatedCostUsd) else "não configurado"}"), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    if (obj.toolsUsed.isNotEmpty()) Text(hubTr("Tools used: ", "Ferramentas utilizadas: ") + obj.toolsUsed.takeLast(12).joinToString(", "), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    if (obj.filesModified.isNotEmpty()) Text(hubTr("Files touched: ", "Arquivos modificados/lidos: ") + obj.filesModified.takeLast(8).joinToString(", "), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    if (obj.lastResult.isNotBlank()) Text(hubTr("Result: ", "Resultado: ") + obj.lastResult.take(500), style = MaterialTheme.typography.bodySmall)
                    if (obj.lastError.isNotBlank()) Text(hubTr("Block/error: ", "Bloqueio/erro: ") + obj.lastError.take(500), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    if (obj.history.isNotEmpty()) {
                        Text(hubTr("Decision/result history", "Histórico de decisões e resultados"), style = MaterialTheme.typography.labelLarge)
                        obj.history.takeLast(4).reversed().forEach { ev ->
                            Text("• ${ev.kind}: ${ev.summary}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scope.launch { AppGraph.persistentObjectives.pause(obj.id); obj.activeTaskId.takeIf { it.isNotBlank() }?.let { AppGraph.backgroundTasks.pause(it) } } }) { Text(hubTr("Pause", "Pausar")) }
                        OutlinedButton(onClick = { scope.launch { AppGraph.persistentObjectives.resume(obj.id); AppGraph.persistentAgent.tick(); AutonomousTaskService.start(AppGraph.appContext) } }) { Text(hubTr("Resume", "Retomar")) }
                        OutlinedButton(onClick = { scope.launch { AppGraph.persistentObjectives.cancel(obj.id); obj.activeTaskId.takeIf { it.isNotBlank() }?.let { AppGraph.backgroundTasks.cancel(it) } } }) { Text(hubTr("Cancel", "Cancelar")) }
                    }
                }
            }
        }
        if (objectives.isEmpty()) {
            item { Text(hubTr("No persistent objectives yet.", "Ainda não há objetivos persistentes."), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun NotificationMonitorCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { com.nexusai.phone.NotificationMonitorStore.get(context) }
    val config by store.config.collectAsState()
    val history by store.history.collectAsState()
    var enabled by remember { mutableStateOf(true) }
    var packages by remember { mutableStateOf("") }
    var senders by remember { mutableStateOf("") }
    var include by remember { mutableStateOf("") }
    var exclude by remember { mutableStateOf("") }
    var quietStart by remember { mutableStateOf("") }
    var quietEnd by remember { mutableStateOf("") }
    var maxPerHour by remember { mutableStateOf("8") }
    var blockSensitive by remember { mutableStateOf(true) }
    var loaded by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf("") }
    var permissionTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        store.load()
        val c = store.config.first()
        enabled = c.enabled
        packages = c.packages.joinToString(", ")
        senders = c.senderKeywords.joinToString(", ")
        include = c.includeKeywords.joinToString(", ")
        exclude = c.excludeKeywords.joinToString(", ")
        quietStart = c.quietStartMinute.takeIf { it >= 0 }?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty()
        quietEnd = c.quietEndMinute.takeIf { it >= 0 }?.let { "%02d:%02d".format(it / 60, it % 60) }.orEmpty()
        maxPerHour = c.maxEventsPerHour.toString()
        blockSensitive = c.blockSensitiveContent
        loaded = true
    }

    fun parseTerms(text: String) = text.split(',', ';', '\n').map { it.trim() }.filter { it.isNotBlank() }
    fun parseMinute(text: String): Int {
        val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(text.trim()) ?: return -1
        val h = m.groupValues[1].toIntOrNull() ?: return -1
        val min = m.groupValues[2].toIntOrNull() ?: return -1
        return if (h in 0..23 && min in 0..59) h * 60 + min else -1
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(hubTr("Notification and proactive event monitoring", "Monitoramento de notificações e eventos proativos"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            @Suppress("UNUSED_EXPRESSION") permissionTick
            val access = com.nexusai.phone.NexusAINotificationListener.enabled(context)
            val connected = com.nexusai.phone.NexusAINotificationListener.isConnected()
            Text(hubTr("Android access: ${if (access) "granted" else "missing"} · listener service: ${if (connected) "connected" else "not connected"}", "Acesso Android: ${if (access) "concedido" else "ausente"} · serviço listener: ${if (connected) "conectado" else "não conectado"}"), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    permissionTick++
                }) { Text(hubTr("Open Android notification access", "Abrir acesso às notificações")) }
                OutlinedButton(onClick = { permissionTick++ }) { Text(hubTr("Refresh state", "Atualizar estado")) }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = enabled, onCheckedChange = { enabled = it })
                Text(hubTr("Monitor selected notifications and wake persistent objectives", "Monitorar notificações selecionadas e despertar objetivos persistentes"), style = MaterialTheme.typography.bodySmall)
            }
            Text(hubTr("Apps: empty means all non-sensitive apps. Use exact package names or tap a common app.", "Apps: vazio significa todos os apps não sensíveis. Use pacotes exatos ou toque em um app comum."), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(packages, { packages = it }, label = { Text(hubTr("Packages, comma-separated", "Pacotes separados por vírgula")) }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = loaded)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("com.google.android.gm" to "Gmail", "com.whatsapp" to "WhatsApp", "com.github.android" to "GitHub", "com.google.android.apps.messaging" to "Mensagens").forEach { (pkg, label) ->
                    FilterChip(selected = packages.split(',', ';').map { it.trim() }.contains(pkg), onClick = {
                        val cur = packages.split(',', ';').map { it.trim() }.filter { it.isNotBlank() }.toMutableSet()
                        if (!cur.add(pkg)) cur.remove(pkg)
                        packages = cur.joinToString(", ")
                    }, label = { Text(label) })
                }
            }
            OutlinedTextField(senders, { senders = it }, label = { Text(hubTr("Sender/title keywords (optional)", "Palavras do remetente/título (opcional)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = loaded)
            OutlinedTextField(include, { include = it }, label = { Text(hubTr("Required content keywords (optional)", "Palavras obrigatórias do conteúdo (opcional)")) }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = loaded)
            OutlinedTextField(exclude, { exclude = it }, label = { Text(hubTr("Excluded/sensitive keywords", "Palavras excluídas/sensíveis")) }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = loaded)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(quietStart, { quietStart = it }, label = { Text(hubTr("Quiet start HH:mm", "Início silêncio HH:mm")) }, modifier = Modifier.weight(1f), singleLine = true, enabled = loaded)
                OutlinedTextField(quietEnd, { quietEnd = it }, label = { Text(hubTr("Quiet end HH:mm", "Fim silêncio HH:mm")) }, modifier = Modifier.weight(1f), singleLine = true, enabled = loaded)
                OutlinedTextField(maxPerHour, { maxPerHour = it.filter(Char::isDigit).take(2) }, label = { Text(hubTr("Max/hour", "Máx/hora")) }, modifier = Modifier.weight(1f), singleLine = true, enabled = loaded)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(checked = blockSensitive, onCheckedChange = { blockSensitive = it })
                Text(hubTr("Exclude likely sensitive content (codes, banking, passwords, health)", "Excluir conteúdo provavelmente sensível (códigos, bancos, senhas, saúde)"), style = MaterialTheme.typography.bodySmall)
            }
            Button(enabled = loaded, onClick = {
                scope.launch {
                    store.saveConfig(
                        com.nexusai.phone.NotificationMonitorConfig(
                            enabled = enabled,
                            packages = parseTerms(packages),
                            senderKeywords = parseTerms(senders),
                            includeKeywords = parseTerms(include),
                            excludeKeywords = parseTerms(exclude),
                            quietStartMinute = parseMinute(quietStart),
                            quietEndMinute = parseMinute(quietEnd),
                            blockSensitiveContent = blockSensitive,
                            maxEventsPerHour = maxPerHour.toIntOrNull() ?: 8,
                        ),
                    )
                    saved = hubTr("Monitoring configuration saved", "Configuração de monitoramento salva")
                }
            }) { Text(hubTr("Save monitoring rules", "Salvar regras de monitoramento")) }
            if (saved.isNotBlank()) Text(saved, style = MaterialTheme.typography.bodySmall)
            Text(hubTr("Event triggers available: notification, notification.<package>, gmail.message. Example Gmail trigger: gmail.message or notification.com.google.android.gm", "Gatilhos disponíveis: notification, notification.<pacote>, gmail.message. Exemplo Gmail: gmail.message ou notification.com.google.android.gm"), style = MaterialTheme.typography.bodySmall)
            if (history.isNotEmpty()) {
                Text(hubTr("Recent event decisions", "Decisões recentes de eventos"), style = MaterialTheme.typography.labelLarge)
                history.takeLast(4).reversed().forEach { ev ->
                    Text("• ${ev.decision}: ${ev.appLabel} — ${ev.reason}" + if (ev.events.isNotEmpty()) " → " + ev.events.joinToString() else "", style = MaterialTheme.typography.bodySmall)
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
                Text(
                    java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale.US).format(java.util.Date(ev.timestampMs)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text(hubTr("Host/IP", "Host/IP")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = port, onValueChange = { port = it.filter(Char::isDigit) }, label = { Text(hubTr("Port", "Porta")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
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
    val context = LocalContext.current
    val plugins by AppGraph.pluginStore.plugins.collectAsState()
    val skills by AppGraph.agentSkills.skills.collectAsState()
    var manifest by remember { mutableStateOf("") }
    var skillSource by remember { mutableStateOf("") }
    var customSkill by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var extensionHealth by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { AppGraph.pluginStore.load(); AppGraph.agentSkills.load() }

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
                    Text(hubTr("Unified extension health", "Saúde unificada das extensões"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Checks plugin/skill conflicts, dynamic tool inventory, dependency availability and skills that should run remotely. Uses one read-only Termux probe when available.", "Verifica conflitos de plugins/skills, inventário de ferramentas dinâmicas, dependências disponíveis e skills recomendadas para execução remota. Usa uma sonda Termux somente leitura quando disponível."), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        scope.launch {
                            extensionHealth = runCatching {
                                val installedSkills = AppGraph.agentSkills.load()
                                val probe = com.nexusai.plugins.ExtensionHealth.probe(AppGraph.termuxBridge, installedSkills)
                                com.nexusai.plugins.ExtensionHealth.analyze(AppGraph.pluginStore.load(), installedSkills, probe).render()
                            }.getOrElse { "ERROR: ${it.message}" }
                        }
                    }) { Text(hubTr("Analyze extensions", "Analisar extensões")) }
                    if (extensionHealth.isNotBlank()) Text(extensionHealth, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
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
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Agent Skills (SKILL.md)", "Agent Skills (SKILL.md)"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Progressive skills: only ids/summaries are listed; full instructions are loaded on demand by the model. Scripts stay inside copied packages, cannot grant permissions to themselves, and execution asks confirmation.", "Skills progressivas: apenas ids/resumos são listados; instruções completas são carregadas sob demanda pelo modelo. Scripts ficam em pacotes copiados, não concedem permissões a si mesmos e execução pede confirmação."), style = MaterialTheme.typography.bodySmall)
                    com.nexusai.skills.BuiltInSkillCatalog.entries.forEach { entry ->
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.id, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                Text(entry.summary + " · deps=" + entry.dependencies.joinToString("/") + if (entry.remoteRecommended) hubTr(" · remote recommended", " · remoto recomendado") else "", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    runCatching {
                                        val tmp = File(context.cacheDir, "skill-install-" + entry.id)
                                        tmp.deleteRecursively(); tmp.mkdirs()
                                        com.nexusai.skills.BuiltInSkillCatalog.writePackage(entry.id, tmp)
                                        AppGraph.agentSkills.installPackage(tmp, "builtin:" + entry.id).also { tmp.deleteRecursively() }
                                    }.onSuccess { status = hubTr("Skill installed/updated: ", "Skill instalada/atualizada: ") + it.manifest.name }
                                        .onFailure { status = "ERROR: ${it.message}" }
                                }
                            }) { Text(hubTr("Install/Update", "Instalar/Atualizar"), style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    OutlinedTextField(value = skillSource, onValueChange = { skillSource = it }, label = { Text(hubTr("Local SKILL.md/package path or HTTPS zip/SKILL.md URL", "Caminho local SKILL.md/pacote ou URL HTTPS zip/SKILL.md")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = skillSource.isNotBlank(), onClick = {
                            scope.launch {
                                status = runCatching {
                                    val src = skillSource.trim()
                                    if (src.startsWith("https://")) {
                                        val target = com.nexusai.skills.AgentSkillSources.resolve(src)
                                        val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            okhttp3.Request.Builder().url(target.url).build().let { req -> AppGraph.http.newCall(req).execute().use { r -> if (!r.isSuccessful) error("HTTP ${r.code}") else r.body!!.bytes() } }
                                        }
                                        if (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
                                            val tmp = File(context.cacheDir, "skill-url-" + System.currentTimeMillis())
                                            val dir = com.nexusai.skills.AgentSkillParser.extractZip(bytes, tmp, target.preferredSkillDir)
                                            AppGraph.agentSkills.installPackage(dir, src).also { tmp.deleteRecursively() }
                                        } else AppGraph.agentSkills.installMarkdown(bytes.toString(Charsets.UTF_8), src)
                                    } else {
                                        val f = AppGraph.advancedFiles.resolve(src)
                                        val dir = if (f.isDirectory) f else f.parentFile
                                        AppGraph.agentSkills.installPackage(dir, "local:$src")
                                    }.let { hubTr("Skill installed: ", "Skill instalada: ") + it.manifest.name }
                                }.getOrElse { "ERROR: ${it.message}" }
                            }
                        }) { Text(hubTr("Import source", "Importar fonte")) }
                    }
                    OutlinedTextField(value = customSkill, onValueChange = { customSkill = it }, label = { Text(hubTr("Create custom SKILL.md", "Criar SKILL.md personalizado")) }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    OutlinedButton(enabled = customSkill.length > 20, onClick = {
                        scope.launch {
                            status = runCatching { AppGraph.agentSkills.installMarkdown(customSkill, "app-created") }.fold(
                                onSuccess = {
                                    customSkill = ""
                                    hubTr("Custom skill created: ", "Skill personalizada criada: ") + it.manifest.id
                                },
                                onFailure = { "ERROR: ${it.message}" },
                            )
                        }
                    }) { Text(hubTr("Create skill", "Criar skill")) }
                }
            }
        }
        items(skills, key = { it.manifest.id }) { skill ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("${skill.manifest.name} v${skill.manifest.version}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text(skill.manifest.description, style = MaterialTheme.typography.bodySmall)
                    Text("id=${skill.manifest.id} enabled=${skill.enabled} deps=${skill.manifest.dependencies.joinToString("/").ifBlank { "-" }} files=${skill.files.size}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                    Text(hubTr("Files: ", "Arquivos: ") + skill.files.take(8).joinToString(", "), style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                val dir = AppGraph.agentSkills.skillDir(skill.manifest.id)
                                val res = runCatching { AppGraph.termuxBridge.execute(com.nexusai.termux.TermuxCommandRequest("cd '${dir.absolutePath}' && ${skill.manifest.testCommand}", timeoutMs = 120_000)) }
                                status = res.fold(
                                    onSuccess = { hubTr("Skill test exit=", "Teste da skill exit=") + it.exitCode + "\n" + it.formatForAgent().take(900) },
                                    onFailure = { "ERROR: ${it.message}" },
                                )
                            }
                        }) { Text(hubTr("Test", "Testar"), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(onClick = { scope.launch { AppGraph.agentSkills.setEnabled(skill.manifest.id, !skill.enabled) } }) { Text(if (skill.enabled) hubTr("Disable", "Desativar") else hubTr("Enable", "Ativar"), style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(onClick = { scope.launch { AppGraph.agentSkills.delete(skill.manifest.id) } }) { Text(hubTr("Delete", "Excluir"), style = MaterialTheme.typography.labelSmall) }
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
private fun SocialApiTab() {
    val scope = rememberCoroutineScope()
    val fields = remember {
        mutableStateMapOf(
            "youtube_api_key" to "",
            "instagram_graph_token" to "",
            "facebook_page_access_token" to "",
            "telegram_bot_token" to "",
            "whatsapp_cloud_api_token" to "",
        )
    }
    val configured = remember { mutableStateMapOf<String, Boolean>() }
    var matrix by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var trendsQuery by remember { mutableStateOf("android ai") }
    var trendsResult by remember { mutableStateOf("") }

    suspend fun refreshConfigured() {
        fields.keys.forEach { key -> configured[key] = !AppGraph.settings.readSecret(key).isNullOrBlank() }
    }
    LaunchedEffect(Unit) {
        refreshConfigured()
        matrix = runCatching { AppGraph.socialConnectors.capabilityMatrix() }.getOrElse { "ERROR: ${it.message}" }
    }

    fun label(key: String): String = when (key) {
        "youtube_api_key" -> "YouTube Data API key"
        "instagram_graph_token" -> "Instagram Graph token"
        "facebook_page_access_token" -> "Facebook Page token"
        "telegram_bot_token" -> "Telegram Bot token"
        else -> "WhatsApp Cloud API token"
    }

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("NEXUS Social official APIs", "APIs sociais oficiais do NEXUS"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Only official provider APIs are used. Publishing/messaging requires explicit approval or a permanent autonomy grant. Kwai is intentionally listed as unsupported because there is no suitable public unattended posting API.", "Somente APIs oficiais dos provedores são usadas. Publicação/mensagem exige aprovação explícita ou concessão permanente de autonomia. Kwai é listado como não suportado porque não há API pública adequada para publicação autônoma."), style = MaterialTheme.typography.bodySmall)
                    if (matrix.isNotBlank()) Text(matrix, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                }
            }
        }
        fields.keys.toList().forEach { key ->
            item(key) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(label(key), fontWeight = FontWeight.SemiBold)
                        Text(if (configured[key] == true) hubTr("Configured (value hidden)", "Configurado (valor oculto)") else hubTr("Not configured", "Não configurado"), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = fields[key].orEmpty(),
                            onValueChange = { fields[key] = it },
                            label = { Text(hubTr("Paste new credential", "Cole a nova credencial")) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = fields[key].orEmpty().isNotBlank(), onClick = {
                                scope.launch {
                                    AppGraph.settings.writeSecret(key, fields[key].orEmpty().trim())
                                    fields[key] = ""
                                    refreshConfigured()
                                    matrix = runCatching { AppGraph.socialConnectors.capabilityMatrix() }.getOrElse { matrix }
                                    status = hubTr("Credential stored encrypted locally.", "Credencial salva criptografada localmente.")
                                }
                            }) { Text(hubTr("Save", "Salvar")) }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    AppGraph.settings.writeSecret(key, null)
                                    refreshConfigured()
                                    matrix = runCatching { AppGraph.socialConnectors.capabilityMatrix() }.getOrElse { matrix }
                                    status = hubTr("Credential removed.", "Credencial removida.")
                                }
                            }) { Text(hubTr("Remove", "Remover")) }
                        }
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("YouTube read test", "Teste de leitura do YouTube"), fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(value = trendsQuery, onValueChange = { trendsQuery = it }, label = { Text(hubTr("Search query", "Consulta de pesquisa")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(enabled = trendsQuery.isNotBlank(), onClick = {
                        scope.launch {
                            trendsResult = runCatching { AppGraph.socialConnectors.youtubeSearchTrends(trendsQuery.trim(), 3) }.getOrElse { "ERROR: ${it.message}" }
                        }
                    }) { Text(hubTr("Test official API", "Testar API oficial")) }
                    if (trendsResult.isNotBlank()) Text(trendsResult.take(1800), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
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
private fun SetupTab(onOpen: (HubTab) -> Unit, onOpenSettings: () -> Unit) {
    val scope = rememberCoroutineScope()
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
                githubConfigured = github,
                mcpEnabled = servers.count { it.enabled },
                apiRunning = apiRunning,
            ),
        )
    }

    LaunchedEffect(apiRunning, servers.count { it.enabled }) { refresh() }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Integration checklist", "Checklist das integrações"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(hubTr("Check what's configured, then open the service you want to use.", "Veja o que está configurado e abra o serviço que você quer usar."), style = MaterialTheme.typography.bodySmall)
                    Button(enabled = !running, onClick = {
                        running = true
                        scope.launch {
                            try {
                                refresh()
                                report = hubTr("Status updated.", "Status atualizado.")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                report = hubTr("Couldn't refresh the integrations.", "Não foi possível atualizar o status das integrações.")
                            } finally {
                                running = false
                            }
                        }
                    }) { Text(if (running) hubTr("Checking…", "Verificando…") else hubTr("Refresh status", "Atualizar status")) }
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
                    when (step.id) {
                        "ai" -> OutlinedButton(onClick = onOpenSettings) { Text(hubTr("Open model settings", "Abrir configurações do modelo")) }
                        "termux" -> OutlinedButton(onClick = { onOpen(HubTab.TERMUX) }) { Text(hubTr("Open Termux", "Abrir Termux")) }
                        "github" -> OutlinedButton(onClick = { onOpen(HubTab.GITHUB) }) { Text(hubTr("Open GitHub", "Abrir GitHub")) }
                        "mcp" -> OutlinedButton(onClick = { onOpen(HubTab.CONNECTORS) }) { Text(hubTr("Open Google & MCP", "Abrir Google e MCP")) }
                        "api" -> OutlinedButton(onClick = { onOpen(HubTab.API) }) { Text(hubTr("Open local API", "Abrir API local")) }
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

@Composable
private fun DoctorTab() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var report by remember { mutableStateOf<DoctorReport?>(null) }
    var reportText by remember { mutableStateOf("") }
    var fixStatus by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var deep by rememberSaveable { mutableStateOf(false) }

    fun scan(runDeep: Boolean) {
        if (busy) return
        busy = true
        deep = runDeep
        reportText = hubTr("Running NEXUS Doctor…", "Executando NEXUS Doctor…")
        scope.launch {
            reportText = try {
                val result = AppGraph.doctor.run(deep = runDeep)
                report = result
                result.render()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                report = null
                hubTr("Doctor failed before completing all checks: ", "O Doctor falhou antes de concluir todas as verificações: ") + (e.message ?: e.javaClass.simpleName).take(240)
            }
            busy = false
        }
    }

    LaunchedEffect(Unit) { scan(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hubTr("Unified diagnostics", "Diagnóstico unificado"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(hubTr("Deep validation performs live API checks and can take longer or count against provider rate limits. Credentials are never shown.", "A validação profunda faz testes reais de API, pode demorar e pode contar nos limites dos provedores. Credenciais nunca são exibidas."), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy, onClick = { scan(false) }, modifier = Modifier.weight(1f)) {
                            Text(hubTr("Quick scan", "Verificação rápida"))
                        }
                        OutlinedButton(enabled = !busy, onClick = { scan(true) }, modifier = Modifier.weight(1f)) {
                            Text(hubTr("Deep validation", "Validação profunda"))
                        }
                    }
                    if (busy) Text(hubTr("Checking…", "Verificando…"), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        val currentReport = report
        val fixes = currentReport?.let { AndroidDoctorFixer(context).available(it) }.orEmpty()
        if (fixes.isNotEmpty()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(hubTr("Guided fixes", "Correções guiadas"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(hubTr("These buttons only open the official Android/Termux screen or page. They never grant permissions, install apps or change security settings silently.", "Estes botões apenas abrem a tela ou página oficial do Android/Termux. Eles nunca concedem permissões, instalam apps ou alteram segurança silenciosamente."), style = MaterialTheme.typography.bodySmall)
                        fixes.forEach { plan ->
                            OutlinedButton(onClick = {
                                fixStatus = try {
                                    AndroidDoctorFixer(context).apply(plan)
                                } catch (e: Exception) {
                                    hubTr("Could not open guided fix: ", "Não foi possível abrir a correção guiada: ") + (e.message ?: e.javaClass.simpleName).take(180)
                                }
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(plan.title)
                            }
                            Text(plan.summary, style = MaterialTheme.typography.bodySmall)
                        }
                        if (fixStatus.isNotBlank()) Text(fixStatus, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (reportText.isNotBlank()) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        reportText,
                        modifier = Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

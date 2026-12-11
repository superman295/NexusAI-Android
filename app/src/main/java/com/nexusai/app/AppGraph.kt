package com.nexusai.app

import android.content.Context
import android.os.Environment
import com.nexusai.BuildConfig
import com.nexusai.background.BackgroundTaskStore
import com.nexusai.persistent.PersistentAgentEngine
import com.nexusai.persistent.PersistentAgentStore
import com.nexusai.browser.BrowserAutomation
import com.nexusai.codeindex.CodeIndexStore
import com.nexusai.devengine.DocumentationIndexStore
import com.nexusai.chat.ChatRepository
import com.nexusai.files.AdvancedFileTools
import com.nexusai.github.GitHubClient
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.projects.CodingSessionEngine
import com.nexusai.projects.ProjectWorkspaceStore
import com.nexusai.projects.SemanticFileLockStore
import com.nexusai.plugins.PluginStore
import com.nexusai.remote.RemoteServerStore
import com.nexusai.webhooks.OutboundWebhookStore
import com.nexusai.webhooks.OutboundWebhookDispatcher
import com.nexusai.security.AuditLogStore
import com.nexusai.termux.TermuxCommandBridge
import java.io.File
import com.nexusai.chat.Retention
import com.nexusai.service.SettleSpeed
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import com.nexusai.chat.SqliteChatRepository
import com.nexusai.chat.SqliteConversationSearch
import com.nexusai.connectors.ConnectorStore
import com.nexusai.connectors.Connectors
import com.nexusai.files.AttachmentStore
import com.nexusai.memory.SqliteMemoryStore
import com.nexusai.usage.UsageStore
import com.nexusai.ui.chat.ConversationDrafts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Process-wide singletons, initialised once from NexusAIApp.onCreate. */
object AppGraph {
    lateinit var appContext: Context
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var http: OkHttpClient
        private set
    lateinit var chats: ChatRepository
        private set
    lateinit var runner: AgentRunner
        private set
    lateinit var usage: UsageStore
        private set

    /** MCP servers and the Google connector; settings sealed in SettingsStore's encrypted secrets. */
    lateinit var connectors: Connectors
        private set

    /** User memories and app tips, in chat.db. */
    lateinit var memories: SqliteMemoryStore
        private set

    /** Persistent autonomous background task queue and history. */
    lateinit var backgroundTasks: BackgroundTaskStore
        private set

    /** NEXUS Workflow Builder definitions, execution history and deterministic executor. */
    lateinit var workflowStore: com.nexusai.workflow.WorkflowStore
        private set
    lateinit var workflowExecutor: com.nexusai.workflow.WorkflowExecutor
        private set

    /** Installable SKILL.md Agent Skills. */
    lateinit var agentSkills: com.nexusai.skills.AgentSkillStore
        private set

    /** Durable objectives and event-driven persistent single-agent engine. */
    lateinit var persistentObjectives: PersistentAgentStore
        private set
    lateinit var persistentAgent: PersistentAgentEngine
        private set

    /** Direct Termux execution bridge (loopback HTTP + RUN_COMMAND fallback). */
    lateinit var termuxBridge: TermuxCommandBridge
        private set

    /** Advanced multi-file, search, diff, patch, zip, and project analysis tools. */
    lateinit var advancedFiles: AdvancedFileTools
        private set

    /** Managed software projects workspace store. */
    lateinit var projects: ProjectWorkspaceStore
        private set

    /** Autonomous coding plan, loop guard, and Bedrock .mcaddon engine. */
    lateinit var codingEngine: CodingSessionEngine
        private set

    /** Durable semantic write leases coordinating overlapping file edits across concurrent agent runs. */
    lateinit var semanticFileLocks: SemanticFileLockStore
        private set

    /** Official GitHub REST API v3 & Actions client. */
    lateinit var github: GitHubClient
        private set

    /** Scoped memory store (Global / Project / Agent / Decisions / Solved Issues). */
    lateinit var scopedMemory: ScopedMemoryStore
        private set

    /** SSH remote-computer profiles (metadata only; no passwords/private keys). */
    lateinit var remoteServers: RemoteServerStore
        private set

    /** Installed declarative plugins and their dynamic tools. */
    lateinit var pluginStore: PluginStore
        private set

    /** External HTTPS/API/webhook-inbox monitors whose changes become persistent events. */
    lateinit var externalEventMonitors: com.nexusai.persistent.ExternalEventMonitorStore
    lateinit var fileEventMonitors: com.nexusai.persistent.FileEventMonitorStore
        private set

    /** Signed outbound webhook subscriptions and best-effort dispatcher. */
    lateinit var webhookStore: OutboundWebhookStore
        private set
    lateinit var webhookDispatcher: OutboundWebhookDispatcher
        private set

    /** Isolated off-screen WebView browser automation context. */
    lateinit var browserAutomation: BrowserAutomation
        private set

    /** Persistent offline selective source-code index. */
    lateinit var codeIndex: CodeIndexStore
        private set

    /** Persistent selective technical-documentation index. */
    lateinit var documentationIndex: DocumentationIndexStore
        private set

    /** NEXUS 5.0 Autonomy Controller (4 levels, permanent grants, kill-switch, operational learning). */
    lateinit var autonomy: com.nexusai.autonomy.AutonomyController
        private set

    /** NEXUS 5.0 Self-Awareness Engine (internal inspection, diagnostics, non-UI config). */
    lateinit var selfAwareness: com.nexusai.selfawareness.NexusSelfAwarenessEngine
        private set

    /** Unified NEXUS Doctor diagnostics and recovery guidance. */
    lateinit var doctor: com.nexusai.doctor.NexusDoctor
        private set

    /** Official Devin Cloud API v3 client; credentials stay encrypted in SettingsStore. */
    lateinit var devinCloud: com.nexusai.cloud.DevinCloudClient
        private set

    /** Runtime abstraction over real execution environments; no fake computers. */
    lateinit var runtimeCenter: com.nexusai.runtime.UniversalRuntimeCenter
        private set

    /** NEXUS 5.0 Self-Evolution Engine (dynamic extensions + rollback + guarded native GitHub updates). */
    lateinit var selfEvolution: com.nexusai.evolution.SelfEvolutionEngine
        private set

    /** Adaptive Intelligence: structured operational experiences, evolution versions and run evidence in chat.db. */
    lateinit var adaptiveDb: com.nexusai.adaptive.AndroidAdaptiveDb
        private set
    lateinit var adaptiveExperiences: com.nexusai.adaptive.ExperienceMemoryEngine
        private set
    lateinit var adaptiveEvolution: com.nexusai.adaptive.AdaptiveEvolutionEngine
        private set
    lateinit var adaptiveIntelligence: com.nexusai.adaptive.AdaptiveLearningController
        private set
    lateinit var adaptiveEvaluation: com.nexusai.adaptive.SelfEvaluationEngine
        private set
    lateinit var adaptiveCommands: com.nexusai.adaptive.AdaptiveCommandInterpreter
        private set

    /** NEXUS 5.0 Smart Environment Setup (ARM64 compatibility + authorized install + remote fallback). */
    lateinit var smartSetup: com.nexusai.setup.SmartEnvironmentSetup
        private set

    /** NEXUS 5.0 Official Social & Commercial API Connectors. */
    lateinit var socialConnectors: com.nexusai.studio.SocialCommercialConnectors
        private set

    /** NEXUS 5.0 Integrated Creative Studio (SVG, SRT, WAV, FFmpeg MP4 video). */
    lateinit var creativeStudio: com.nexusai.studio.CreativeStudioEngine
        private set

    lateinit var studioProjects: com.nexusai.studio.StudioWorkspace
        private set
    lateinit var studioRenderer: com.nexusai.studio.StudioRenderer
        private set
    lateinit var studioGenerators: com.nexusai.studio.StudioGenerators
        private set
    lateinit var studioProductions: com.nexusai.studio.StudioProductionCenter
        private set

    /** Durable structured Plan-Execute-Review state shared by every connected model. */
    lateinit var agenticCenter: AgenticCenter
        private set

    /** Bounded supervised headless subagents reusing each run's authenticated model connection. */
    lateinit var subagents: SubagentCenter
        private set

    /** Secret-redacted security & action audit log. */
    lateinit var audit: AuditLogStore
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * The chosen theme, read off the main thread at process start; null until the first read finishes.
     * The activity holds its first frame until it is known, and the overlay draws with it from the start.
     */
    lateinit var themeMode: StateFlow<ThemeMode?>
        private set

    /** The chosen text size, read like [themeMode]: null until known, so the first frame never jumps size. */
    lateinit var fontSize: StateFlow<FontSize?>
        private set

    /** True while MainActivity is started; the runner only posts its result notification when false. */
    val uiVisible = MutableStateFlow(false)

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        settings = SettingsStore(app)
        backgroundTasks = BackgroundTaskStore(java.io.File(app.filesDir, "advanced/background_tasks.json"))
        // Runs at every start and does nothing once they are gone; a failure just tries again next start.
        scope.launch { runCatching { settings.dropRetiredSecrets() } }
        scope.launch { runCatching { settings.dropRetiredPrefs() } }
        scope.launch { settings.appLanguage.collectLatest { com.nexusai.i18n.Lang.setPreference(it) } }
        // A failed read falls back to the system theme, and so does a read that takes too long: the activity holds
        // its first frame until this is known, so it must never stay null.
        val theme = MutableStateFlow<ThemeMode?>(null)
        themeMode = theme
        scope.launch {
            settings.themeMode
                .catch { e ->
                    android.util.Log.w("AppGraph", "reading the theme failed", e)
                    emit(ThemeMode.SYSTEM)
                }
                .collect { theme.value = it }
        }
        val size = MutableStateFlow<FontSize?>(null)
        fontSize = size
        scope.launch {
            settings.fontSize.catch { emit(FontSize.DEFAULT) }.collect { size.value = it }
        }
        scope.launch {
            delay(THEME_WAIT_MS)
            theme.compareAndSet(null, ThemeMode.SYSTEM)
            size.compareAndSet(null, FontSize.DEFAULT)
        }
        voiceLanguage = settings.voiceLanguage.catch { emit(SettingsStore.DEFAULT_VOICE_LANGUAGE) }
            .stateIn(scope, SharingStarted.Eagerly, null)
        // Settings "조작 속도": every settle of the agent reads it.
        scope.launch {
            settings.controlSpeed.catch { emit(ControlSpeed.NORMAL) }.collect { SettleSpeed.scale = it.waitScale }
        }
        http = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(12, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .build()
        val sqliteChats = SqliteChatRepository(app)
        chats = sqliteChats
        // Attachment images no message refers to (lost drafts, failed starts) are removed once a day old.
        scope.launch {
            try {
                AttachmentStore(app).sweep(sqliteChats.attachmentFiles())
            } catch (e: Exception) {
                android.util.Log.w("AppGraph", "attachment sweep failed", e)
            }
        }
        // Notification history past its 7 days goes even when no notification arrives (access revoked).
        scope.launch {
            try {
                com.nexusai.phone.NotificationStore.get(app).prune()
            } catch (e: Exception) {
                android.util.Log.w("AppGraph", "notification prune failed", e)
            }
        }
        usage = UsageStore(app)
        memories = SqliteMemoryStore(app)
        adaptiveDb = com.nexusai.adaptive.AndroidAdaptiveDb(com.nexusai.chat.ChatDb.get(app))
        adaptiveExperiences = com.nexusai.adaptive.ExperienceMemoryEngine(adaptiveDb)
        adaptiveEvolution = com.nexusai.adaptive.AdaptiveEvolutionEngine(adaptiveDb)
        adaptiveIntelligence = com.nexusai.adaptive.AdaptiveLearningController(adaptiveDb, adaptiveExperiences, adaptiveEvolution)
        adaptiveEvaluation = com.nexusai.adaptive.SelfEvaluationEngine(adaptiveDb)
        adaptiveCommands = com.nexusai.adaptive.AdaptiveCommandInterpreter(adaptiveIntelligence, adaptiveExperiences, adaptiveEvolution)
        scope.launch {
            runCatching {
                if (adaptiveIntelligence.settings().mode != com.nexusai.adaptive.LearningMode.DISABLED) adaptiveExperiences.consolidate()
                com.nexusai.adaptive.AdaptiveLearningWorker.schedule(app)
            }.onFailure { android.util.Log.w("AppGraph", "adaptive consolidation failed", it) }
        }
        connectors = Connectors(
            http,
            ConnectorStore(read = { settings.readSecret(it) }, write = { k, v -> settings.writeSecret(k, v) }),
            log = { android.util.Log.w("Connectors", it) },
        )
        val advDir = File(app.filesDir, "advanced").apply { mkdirs() }
        val storageRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull() ?: app.filesDir
        advancedFiles = AdvancedFileTools(primaryRoot = storageRoot, extraRoots = listOf(app.filesDir))
        termuxBridge = TermuxCommandBridge(
            context = app,
            http = http,
            tokenProvider = { settings.readSecret("termux_bridge_token") },
        )
        projects = ProjectWorkspaceStore(File(advDir, "projects.json"), advancedFiles)
        codingEngine = CodingSessionEngine(projects, advancedFiles, stateFile = File(advDir, "coding_sessions.json"))
        semanticFileLocks = SemanticFileLockStore(File(advDir, "semantic_file_locks.json"))
        github = GitHubClient(
            http = http,
            tokenProvider = { settings.readSecret(GitHubClient.SECRET_NAME) },
        )
        devinCloud = com.nexusai.cloud.DevinCloudClient(
            http = http,
            tokenProvider = { settings.readSecret(com.nexusai.cloud.DevinCloudClient.SECRET_API_TOKEN) },
            orgProvider = { settings.readSecret(com.nexusai.cloud.DevinCloudClient.SECRET_ORG_ID) },
        )
        scopedMemory = ScopedMemoryStore(File(advDir, "scoped_memory.json"))
        remoteServers = RemoteServerStore(File(advDir, "remote_servers.json"))
        pluginStore = PluginStore(File(advDir, "plugins.json"))
        scope.launch { runCatching { pluginStore.load() } }
        agentSkills = com.nexusai.skills.AgentSkillStore(File(advDir, "agent_skills"))
        scope.launch { runCatching { agentSkills.load() } }
        webhookStore = OutboundWebhookStore(File(advDir, "outbound_webhooks.json"))
        webhookDispatcher = OutboundWebhookDispatcher(webhookStore, scope, File(advDir, "outbound_webhook_queue.json")).also { it.resume() }
        audit = AuditLogStore(File(advDir, "audit_log.json"))
        agenticCenter = AgenticCenter(File(advDir, "agentic_plan.json"))
        subagents = SubagentCenter(
            scope,
            onFinished = { record ->
                runCatching {
                    if (::adaptiveExperiences.isInitialized && adaptiveIntelligence.settings().mode != com.nexusai.adaptive.LearningMode.DISABLED) {
                        if (record.status == SubagentStatus.FAILED) {
                            adaptiveExperiences.save(
                                com.nexusai.adaptive.AdaptiveExperienceDraft(
                                    category = com.nexusai.adaptive.ExperienceCategory.ERROR,
                                    title = "Recuperação de falha do subagente ${record.role}",
                                    cue = "um subagente supervisionado ${record.role} falha em ${com.nexusai.adaptive.AdaptiveLearningController.classifyDomain(record.task)}",
                                    lesson = com.nexusai.adaptive.AdaptiveLearningController.recoveryLesson(com.nexusai.adaptive.AdaptiveLearningController.categorizeError(record.error, "FAILED")),
                                    evidence = "Subagente ${record.id} papel=${record.role} modelo=${record.modelLabel} falhou: ${record.error.take(500)}",
                                    confidence = "low",
                                    status = com.nexusai.adaptive.ExperienceStatus.UNVERIFIED,
                                    taskOrigin = record.task.take(500),
                                    provider = record.modelLabel.substringBefore('/'),
                                    model = record.modelLabel.substringAfter('/', ""),
                                    tools = record.actions,
                                    problem = "subagent_failure",
                                    solution = com.nexusai.adaptive.AdaptiveLearningController.recoveryLesson(com.nexusai.adaptive.AdaptiveLearningController.categorizeError(record.error, "FAILED")),
                                    result = "FAILED",
                                    tags = listOf("auto", "subagent", record.role),
                                ),
                            )
                        } else if (record.status == SubagentStatus.DONE && record.teamId.isNotBlank()) {
                            adaptiveExperiences.save(
                                com.nexusai.adaptive.AdaptiveExperienceDraft(
                                    category = com.nexusai.adaptive.ExperienceCategory.STRATEGY,
                                    title = "Evidência de coordenação multiagente ${record.role}",
                                    cue = "uma tarefa complexa se beneficia de colaboração limitada entre planejador/executor/auditor ou probes",
                                    lesson = "Use subagentes especializados somente quando decomposição ou revisão independente for justificada; consolide evidências estruturadas em vez de duplicar todo o contexto.",
                                    evidence = "Subagente ${record.id} papel=${record.role} equipe=${record.teamId} terminou com ${record.inputTokens + record.outputTokens} token(s) reportados pelo provedor; ações=${record.actions.joinToString(",").take(300)}",
                                    confidence = "low",
                                    status = com.nexusai.adaptive.ExperienceStatus.UNVERIFIED,
                                    taskOrigin = record.task.take(500),
                                    provider = record.modelLabel.substringBefore('/'),
                                    model = record.modelLabel.substringAfter('/', ""),
                                    tools = record.actions,
                                    result = "FINISHED",
                                    tags = listOf("auto", "subagent", "coordination", record.role),
                                ),
                            )
                        }
                    }
                }
                if (record.status == SubagentStatus.DONE && record.result.isNotBlank()) {
                    scopedMemory.save(
                        com.nexusai.memory.MemoryScope.AGENT,
                        title = "Subagent report: ${record.role}",
                        content = "Task: ${record.task.take(500)}\n\n${record.result.take(1800)}",
                        scopeId = record.id,
                        tags = listOfNotNull("subagent", record.role, "report", record.teamId.takeIf { it.isNotBlank() }),
                    )
                }
            },
        )
        scope.launch { runCatching { agenticCenter.load() } }
        workflowStore = com.nexusai.workflow.WorkflowStore(File(advDir, "workflows.json"))
        persistentObjectives = PersistentAgentStore(File(advDir, "persistent_agent_objectives.json"))
        persistentAgent = PersistentAgentEngine(
            persistentObjectives,
            backgroundTasks,
            scopedMemory,
            audit,
            eventListeners = listOf { event, _ -> workflowStore.markEvent(event); Unit },
        )
        externalEventMonitors = com.nexusai.persistent.ExternalEventMonitorStore(File(advDir, "external_event_monitors.json"), settings)
        fileEventMonitors = com.nexusai.persistent.FileEventMonitorStore(File(advDir, "file_event_monitors.json"), settings)
        browserAutomation = BrowserAutomation(app)
        codeIndex = CodeIndexStore(File(advDir, "code_indexes"))
        documentationIndex = DocumentationIndexStore(File(advDir, "documentation_indexes"))
        autonomy = com.nexusai.autonomy.AutonomyController(File(advDir, "autonomy_policy.json"))
        selfAwareness = com.nexusai.selfawareness.NexusSelfAwarenessEngine(
            appVersion = BuildConfig.VERSION_NAME,
            applicationId = app.packageName,
            pluginStore = pluginStore,
            skillStore = agentSkills,
            persistentStore = persistentObjectives,
            backgroundStore = backgroundTasks,
            remoteStore = remoteServers,
            auditStore = audit,
            autonomy = autonomy,
            termuxBridge = termuxBridge,
            hasGitHubToken = { !settings.readSecret(GitHubClient.SECRET_NAME).isNullOrBlank() },
        )
        doctor = com.nexusai.doctor.NexusDoctor(
            context = app,
            settings = settings,
            github = github,
            termux = termuxBridge,
            connectors = connectors,
            selfAwareness = selfAwareness,
            http = http,
        )
        runtimeCenter = com.nexusai.runtime.UniversalRuntimeCenter(
            runtimeProvider = {
                val sshBackends = remoteServers.load().map { profile ->
                    com.nexusai.runtime.SshRuntime(profile, termuxBridge) to profile
                }
                listOf(
                    com.nexusai.runtime.AndroidLocalRuntime(),
                    com.nexusai.runtime.TermuxRuntime(termuxBridge),
                ) + sshBackends.map { it.first } +
                    sshBackends.map { (ssh, profile) ->
                        com.nexusai.runtime.DockerRuntime(
                            serverId = profile.id,
                            serverLabel = "${profile.name} (${profile.username}@${profile.host})",
                            sshTransfer = { localPath, remotePath, upload, timeoutMs ->
                                ssh.transfer(localPath, remotePath, upload, timeoutMs)
                            },
                        ) { command, timeoutMs ->
                            ssh.execute(com.nexusai.runtime.RuntimeExecutionRequest(command, timeoutMs = timeoutMs))
                        }
                    } +
                    listOf(
                        com.nexusai.runtime.GitHubActionsRuntime(github, hasToken = { !settings.readSecret(GitHubClient.SECRET_NAME).isNullOrBlank() }),
                        com.nexusai.runtime.DevinCloudRuntime(
                            devinCloud,
                            configured = {
                                !settings.readSecret(com.nexusai.cloud.DevinCloudClient.SECRET_API_TOKEN).isNullOrBlank() &&
                                    !settings.readSecret(com.nexusai.cloud.DevinCloudClient.SECRET_ORG_ID).isNullOrBlank()
                            },
                        ),
                    )
            },
        )
        val termuxSharedRoot = (app.getExternalFilesDir("nexus_workspace") ?: advDir).apply { mkdirs() }
        val termuxCmdRunner: suspend (String, File) -> Pair<Int, String> = { cmd, wd ->
            val res = termuxBridge.execute(
                com.nexusai.termux.TermuxCommandRequest(command = cmd, workingDir = wd.absolutePath),
            )
            res.exitCode to (res.stdout + if (res.stderr.isNotBlank()) "\n${res.stderr}" else "")
        }
        selfEvolution = com.nexusai.evolution.SelfEvolutionEngine(
            storeFile = File(advDir, "self_evolution.json"),
            scriptsDir = File(termuxSharedRoot, "evolution_extensions").apply { mkdirs() },
            pluginStore = pluginStore,
            auditStore = audit,
            autonomy = autonomy,
            commandRunner = termuxCmdRunner,
            github = github,
        )
        smartSetup = com.nexusai.setup.SmartEnvironmentSetup(
            autonomy = autonomy,
            remoteStore = remoteServers,
            commandRunner = { cmd -> termuxCmdRunner(cmd, termuxSharedRoot) },
        )
        socialConnectors = com.nexusai.studio.SocialCommercialConnectors(
            http = http,
            secretReader = { key ->
                settings.readSecret(key)?.takeIf { it.isNotBlank() }
                    ?: if (key == "google_oauth_access_token") runCatching { connectors.google.accessToken() }.getOrNull() else null
            },
            autonomy = autonomy,
            audit = audit,
        )
        creativeStudio = com.nexusai.studio.CreativeStudioEngine(
            workspaceDir = File(termuxSharedRoot, "creative_studio").apply { mkdirs() },
            commandRunner = termuxCmdRunner,
        )
        studioProjects = com.nexusai.studio.StudioWorkspace(
            File(advDir, "studio_timeline"),
            File(storageRoot, Environment.DIRECTORY_DOWNLOADS + "/NEXUS-Studio"),
        )
        studioGenerators = com.nexusai.studio.StudioGenerators(app, studioProjects)
        val studioCommandExecutor: suspend (List<String>, File) -> com.nexusai.studio.StudioCommandResult = { args, dir ->
            check(!autonomy.isKillSwitchActive()) { "O bloqueio de emergência do NEXUS está ativo." }
            check(Environment.isExternalStorageManager()) { "Autorize o acesso a arquivos para usar Downloads/NEXUS-Studio." }
            val command = args.joinToString(" ") { argument -> "'" + argument.replace("'", "'\"'\"'") + "'" }
            val result = termuxBridge.executeTracked(com.nexusai.termux.TermuxCommandRequest(
                command = command, workingDir = dir.absolutePath,
                timeoutMs = com.nexusai.termux.TermuxCommandRequest.MAX_TIMEOUT_MS,
            ))
            com.nexusai.studio.StudioCommandResult(result.exitCode, result.stdout, result.stderr)
        }
        studioRenderer = com.nexusai.studio.StudioRenderer(studioProjects, studioCommandExecutor)
        studioProductions = com.nexusai.studio.StudioProductionCenter(
            studioProjects,
            File(advDir, "studio_timeline"),
            http,
            studioCommandExecutor,
            geminiKey = { settings.readSecret(ModelProviders.KEY_GEMINI) },
        )
        workflowExecutor = com.nexusai.workflow.WorkflowExecutor(
            store = workflowStore,
            backgroundTasks = backgroundTasks,
            termux = termuxBridge,
            remoteServers = remoteServers,
            social = socialConnectors,
            studio = creativeStudio,
            memory = scopedMemory,
            audit = audit,
            context = app,
            isHalted = { autonomy.isKillSwitchActive() },
        )
        com.nexusai.voice.VoiceAssistantCenter.init(app)
        runner = AgentRunner(app, settings, http, chats, uiVisible, usage, memories, memories, SqliteConversationSearch(app), connectors)
        // A run the previous process died in left its question unanswered: say so in that conversation.
        val startedAt = System.currentTimeMillis()
        scope.launch {
            try {
                ConversationStart.markInterrupted(
                    sqliteChats, startedAt,
                    com.nexusai.i18n.tr(
                        "This request was interrupted (the app stopped) and may not have finished.",
                        "앱이 멈춰서 이 요청이 중간에 끊겼어요. 끝나지 않았을 수 있어요.",
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("AppGraph", "marking interrupted runs failed", e)
            }
        }
        // Routines: alarms, geofences and deferred runs; needs the runner.
        com.nexusai.routine.RoutineSystem.get(app)
        // Home-screen widgets follow the runner, routines, tiles and memories from here.
        com.nexusai.widget.WidgetSync.start(app)
        // "알아서 챙기기": the 15-minute check starts here (and again after a reboot, which starts the process).
        com.nexusai.proactive.ProactiveSystem.get(app)
        // Settings "대화 기록 보관": prune now and then once a day while the process lives, and again on a change.
        scope.launch {
            settings.retentionDays.catch { emit(0) }.distinctUntilChanged().collectLatest { days ->
                while (true) {
                    pruneConversations(app, days)
                    delay(DAY_MS)
                }
            }
        }
        // Settings "오늘 요약 받기": (re)set the daily alarm at every start and on every change.
        scope.launch {
            settings.summaryMinute.catch { emit(-1) }.distinctUntilChanged().collect { minute ->
                try {
                    DailySummary.schedule(app, minute)
                } catch (e: Exception) {
                    android.util.Log.w("AppGraph", "scheduling the daily summary failed", e)
                }
            }
        }
    }

    /** Settings "음성으로 말하기", read at once by the voice input buttons; null until the settings first load. */
    lateinit var voiceLanguage: StateFlow<VoiceLanguage?>
        private set

    private const val THEME_WAIT_MS = 1_500L
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    /** The conversation the chat screen shows (null: none); retention never deletes it from under the user. */
    @Volatile var shownConversation: Long? = null

    private fun keptConversations(): Set<Long> =
        setOfNotNull(runner.activeConversation.value.takeIf { runner.running.value }, shownConversation)

    suspend fun adaptiveProbeSnapshot(probeId: String): com.nexusai.adaptive.ProbeSnapshot? =
        if (!::subagents.isInitialized) null else subagents.get(probeId)?.let { rec ->
            val inputRate = runCatching { settings.inputCostPerMillionUsd.first() }.getOrDefault(0.0)
            val outputRate = runCatching { settings.outputCostPerMillionUsd.first() }.getOrDefault(0.0)
            com.nexusai.adaptive.ProbeSnapshot(
                status = rec.status.name,
                report = rec.result,
                inputTokens = rec.inputTokens,
                outputTokens = rec.outputTokens,
                error = rec.error,
                toolCalls = rec.actions.size,
                costUsd = (rec.inputTokens / 1_000_000.0) * inputRate + (rec.outputTokens / 1_000_000.0) * outputRate,
            )
        }

    suspend fun cancelAdaptiveProbe(probeId: String, reason: String = "adaptive experiment budget reached") {
        if (::subagents.isInitialized) subagents.cancel(probeId, reason)
    }

    /**
     * Settings "모든 데이터 지우기": stops any run and waits for it to end (so it cannot write memories, routines or
     * usage after the wipe), then wipes. Runs in this process scope, so leaving the screen never cuts it short.
     */
    suspend fun wipeAll(context: Context): List<String> {
        val app = context.applicationContext
        return scope.async {
            runner.stopAndWait()
            withContext(Dispatchers.Main.immediate) { ConversationDrafts.clear() }
            FullWipe.run(app)
        }.await()
    }

    /** How many conversations a retention of [days] would delete now (Settings confirms a shorter period). */
    suspend fun expiredConversations(days: Int): Int =
        Retention.expired(chats, days, System.currentTimeMillis(), keptConversations()).size

    /** Deletes conversations past the retention, never the one a run is using. */
    private suspend fun pruneConversations(app: Context, days: Int) {
        try {
            val pruned = Retention.prune(chats, days, System.currentTimeMillis(), keptConversations())
            if (pruned.isNotEmpty()) {
                withContext(Dispatchers.Main.immediate) { ConversationDrafts.forget(pruned) }
                com.nexusai.proactive.ProactiveSystem.get(app).conversationsGone(pruned)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("AppGraph", "pruning conversations failed", e)
        }
    }
}

/** The dictation language right now: the loaded choice, else the saved one read, else the device language. */
suspend fun AppGraph.voiceLanguageNow(): VoiceLanguage =
    com.nexusai.voice.voiceLanguageNow(voiceLanguage.value, read = { settings.voiceLanguage.first() })

package com.nexusai.app

import com.nexusai.i18n.tr
import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.nexusai.agent.AgentEvent
import com.nexusai.agent.AgentLoop
import com.nexusai.agent.SteeringQueue
import com.nexusai.agent.ToolExecutor
import com.nexusai.BuildConfig
import com.nexusai.agent.AgentPrompt
import com.nexusai.agent.RoutineAccess
import com.nexusai.routine.RoutineRun
import com.nexusai.routine.RoutineSystem
import com.nexusai.chat.ConversationSearch
import com.nexusai.connectors.Connectors
import com.nexusai.chat.ForgottenMemory
import com.nexusai.chat.MemoryRef
import com.nexusai.memory.AppTipStore
import com.nexusai.memory.AppTips
import com.nexusai.memory.MemoryRanker
import com.nexusai.memory.MemoryStore
import com.nexusai.cards.CardSpec
import com.nexusai.cards.ResultsCard
import com.nexusai.cards.SourceLink
import com.nexusai.chat.ReplyExtras
import com.nexusai.usage.RequestKind
import com.nexusai.usage.UsageStore
import java.util.concurrent.atomic.AtomicInteger
import com.nexusai.chat.Attachment
import com.nexusai.chat.ChatRepository
import com.nexusai.chat.HistoryBuilder
import com.nexusai.chat.ImageBudget
import com.nexusai.chat.MessageRole
import com.nexusai.chat.StepLog
import com.nexusai.files.AndroidExifReader
import com.nexusai.files.AttachmentStore
import com.nexusai.files.FileTools
import com.nexusai.model.WebSearch
import com.nexusai.model.ModelAuth
import com.nexusai.model.ModelException
import com.nexusai.phone.AndroidMessaging
import com.nexusai.phone.AndroidPhone
import com.nexusai.phone.RunTrigger
import com.nexusai.model.ModelOptions
import com.nexusai.model.OpenAiResponsesClient
import com.nexusai.service.NexusAIAccessibilityService
import com.nexusai.ui.MainActivity
import com.nexusai.voice.VoiceAssistantCenter
import com.nexusai.voice.VoiceAssistantConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.cancelAndJoin
import com.nexusai.notify.NeedsOk
import com.nexusai.notify.Notifier
import com.nexusai.notify.UpdateThrottle
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Where a message came from. ASSIST (side-button sheet) looks at the screen first and shows the overlay from the start.
 * CARD is a result-card button: its text was not written by the user, so it never counts as user authorization to send.
 * ROUTINE is a routine that fired by itself: like CARD, it sends only after the confirm card unless the user turned
 * on "확인 없이 보내기" for that routine ([RoutineRun.trustSend]); it never pulls the user back into the app.
 */
enum class Source {
    APP, ASSIST, CARD, ROUTINE;

    /** Who started a run with [text], for writes confirmed on a card (ConfirmGate). */
    fun trigger(text: String, suggested: Boolean = false): RunTrigger = if (suggested) RunTrigger.Other else when (this) {
        APP -> RunTrigger.Typed
        CARD -> RunTrigger.CardButton(text)
        ASSIST, ROUTINE -> RunTrigger.Other
    }

    /** The attachments a message from this source may carry: none for a card button or a routine. */
    fun allowed(attachments: List<Attachment>): List<Attachment> = if (this == CARD || this == ROUTINE) emptyList() else attachments

    /**
     * Whether the user message itself carries text the user did not write: a routine quoting a notification or
     * an event, a side-button suggestion written from the screen, or attachments. The conversation is
     * flagged together with that message, so a run that ends early still leaves it tainted.
     */
    fun messageIsThirdParty(routine: RoutineRun?, suggested: Boolean, attachments: List<Attachment>): Boolean =
        routine?.thirdParty == true || suggested || allowed(attachments).isNotEmpty()

    /** Whether runs from this source get the conversation's history; a routine run starts from its prompt alone. */
    fun usesHistory(): Boolean = this != ROUTINE

    /** The history taint a run from this source carries, given the conversation's third-party flag. */
    fun historyTainted(conversationFlag: Boolean): Boolean = usesHistory() && conversationFlag

    /** Whether the model's user_authorized may skip the SEND confirmation in a run from this source. */
    fun trustsUserAuthorized(routine: RoutineRun?): Boolean = when (this) {
        CARD -> false
        ROUTINE -> routine?.trustSend == true
        APP, ASSIST -> true
    }
}

/**
 * Runs one message of a conversation at a time and stores the user message plus one assistant reply.
 * The overlay (and touch blocking) only comes up once the agent is about to touch the device, or from the
 * start for [Source.ASSIST]; once up, it is always cleaned up.
 */
class AgentRunner(
    private val context: Context,
    private val settings: SettingsStore,
    private val http: OkHttpClient,
    private val chats: ChatRepository,
    private val uiVisible: StateFlow<Boolean>,
    private val usage: UsageStore,
    private val memories: MemoryStore,
    private val tips: AppTipStore,
    private val conversationSearch: ConversationSearch,
    /** Connected MCP servers and Google; their tools are added to each run. */
    private val connectors: Connectors? = null,
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> Log.e(TAG, "uncaught runner error", e) },
    )
    private val mainHandler = Handler(Looper.getMainLooper())
    private val runSlot = RunSlot()
    val running: StateFlow<Boolean> = runSlot.running

    private val _activeConversation = MutableStateFlow<Long?>(null)

    /** The conversation of the current run, or of the last run once it ended. */
    val activeConversation: StateFlow<Long?> = _activeConversation.asStateFlow()

    private val _streamingText = MutableStateFlow("")

    // The current turn's text as received; [streamingText] shows it without citation marks.
    private var rawStream = ""

    /** The current model turn's reply text while it streams; empty between turns and once the reply is saved. */
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _liveSteps = MutableStateFlow<List<StepLog>>(emptyList())

    /** The current run's step lines so far; cleared together with [streamingText] once the reply is saved. */
    val liveSteps: StateFlow<List<StepLog>> = _liveSteps.asStateFlow()

    private val _liveSearches = MutableStateFlow(0)

    /** Web searches the current run has made so far ("웹 n곳 확인"); reset with [streamingText]. */
    val liveSearches: StateFlow<Int> = _liveSearches.asStateFlow()

    private val _currentTask = MutableStateFlow("")

    /** The message of the current run, or of the last run once it ended (the home-screen task widget's title). */
    val currentTask: StateFlow<String> = _currentTask.asStateFlow()


    /** Settings "방해하지 않는 시간", kept current; result notifications inside it arrive silently. */
    @Volatile private var quietHours = QuietHours()

    private fun quietNow(): Boolean = quietHours.contains(java.time.LocalTime.now().let { it.hour * 60 + it.minute })

    /** Cards for the chat screen; requests go here until the overlay comes up. */
    val chatGate = ChatUserGate { _activeConversation.value }
    private val attachmentStore = AttachmentStore(context)

    /** Where the current (or last) run came from; a routine's questions are announced even with the app open. */
    @Volatile private var runSource: Source? = null

    /** The screen-on lock of a run that uses the device. */
    private val awake = ScreenAwake(context)

    init {
        scope.launch {
            try {
                settings.quietHours.collect { quietHours = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "reading quiet hours failed", e)
            }
        }
        // A card left from a previous process can no longer be answered.
        guarded("needs-ok cleanup") { Notifier.cancelNeedsOk(context) }
        scope.launch { announceCards() }
        // The screen stays on from a run's first use of the device (engage) to the run's end; chat-only runs
        // never hold it.
        scope.launch { running.collect { if (!it) awake.release() } }
    }

    /**
     * A card waiting in the chat while the app is not in front (or any card of a routine run, which nobody may be
     * watching) becomes a "needs your OK" notification; it goes away once the card is answered or given up.
     */
    private suspend fun announceCards() {
        var shown: Long? = null
        combine(chatGate.card, uiVisible) { card, visible -> card to visible }.collect { (card, visible) ->
            try {
                if (card == null) {
                    if (shown != null) Notifier.cancelNeedsOk(context)
                    shown = null
                } else if (card.id != shown && (!visible || runSource == Source.ROUTINE)) {
                    val id = _activeConversation.value
                    val title = id?.let { c -> chats.conversations().first().firstOrNull { it.id == c }?.title }
                    if (Notifier.needsOk(context, card, id, title, quietNow())) shown = card.id
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "needs-ok notification failed: ${e.javaClass.simpleName}")
            }
        }
    }

    /**
     * A "needs your OK" notification's button: answers the waiting card through the same [ChatUserGate.answer] as
     * the card's own buttons, only when it is still the card the notification showed and the button may answer it
     * ([NeedsOk.answer]). False when nothing was answered.
     */
    fun answerFromNotification(key: String, button: NeedsOk.Button): Boolean {
        val card = chatGate.card.value ?: return false
        val answer = NeedsOk.answer(card, key, button) ?: return false
        chatGate.answer(card.id, answer)
        return true
    }

    @Volatile private var job: Job? = null
    @Volatile private var finishing = false
    @Volatile private var lastRunOutcome: RunOutcome? = null
    @Volatile private var lastRunReply: String? = null
    @Volatile private var lastRunToolsUsed: List<String>? = null
    @Volatile private var lastRunFilesModified: List<String>? = null
    @Volatile private var lastRunInputTokens: Int = 0
    @Volatile private var lastRunOutputTokens: Int = 0
    @Volatile private var steering: SteeringQueue? = null
    @Volatile private var session: OverlaySession? = null
    @Volatile private var steps: MutableList<StepLog>? = null

    /**
     * Executes a queued autonomous background task and suspends until the run completes.
     * Used by [com.nexusai.background.AutonomousTaskService].
     */
    data class BackgroundRunResult(
        val reply: String,
        val toolsUsed: List<String>,
        val filesModified: List<String>,
        val tokensUsed: Int,
        val estimatedCostUsd: Double,
    )

    suspend fun runBackgroundTask(
        taskId: String,
        prompt: String,
        onProgress: (Int, String) -> Unit = { _, _ -> },
    ): BackgroundRunResult {
        while (running.value) {
            delay(1_500L)
        }
        onProgress(20, "Launching autonomous run ($taskId)")
        val started = send(
            conversationId = null,
            text = prompt,
            source = Source.ROUTINE,
            quiet = true,
        )
        if (!started) {
            throw IllegalStateException("Agent runner is busy; will retry.")
        }
        onProgress(40, "Agent executing background task...")
        running.first { !it }
        onProgress(95, "Autonomous run finished")
        val outcome = lastRunOutcome
        if (outcome != RunOutcome.FINISHED) {
            throw IllegalStateException("Autonomous run did not finish successfully: ${outcome?.name ?: "unknown"}")
        }
        val inputCost = settings.inputCostPerMillionUsd.first()
        val outputCost = settings.outputCostPerMillionUsd.first()
        val inTok = lastRunInputTokens
        val outTok = lastRunOutputTokens
        val cost = if (inputCost <= 0.0 && outputCost <= 0.0) 0.0 else (inTok / 1_000_000.0) * inputCost + (outTok / 1_000_000.0) * outputCost
        return BackgroundRunResult(
            reply = lastRunReply.orEmpty().take(4000),
            toolsUsed = lastRunToolsUsed.orEmpty(),
            filesModified = lastRunFilesModified.orEmpty(),
            tokensUsed = inTok + outTok,
            estimatedCostUsd = cost,
        )
    }

    /**
     * Sends [text] to [conversationId], or to a new conversation titled with its first 30 characters when null.
     * Returns true only when a run was actually launched. [attachments] go with the user message (never for
     * [Source.CARD]). [suggested]: [text] is a side-button suggestion the model wrote from the screen, so it is
     * never taken as the user's authorization to send (like a card button).
     */
    fun send(
        conversationId: Long?,
        text: String,
        source: Source,
        attachments: List<Attachment> = emptyList(),
        routine: RoutineRun? = null,
        suggested: Boolean = false,
        /** No "already running" toast: a routine firing in the background defers its run by itself. */
        quiet: Boolean = source == Source.ROUTINE,
        voice: VoiceAssistantConfig? = null,
        onConversation: ((Long) -> Unit)? = null,
    ): Boolean {
        if (source == Source.ASSIST && NexusAIAccessibilityService.instance?.overlay == null) {
            if (!quiet) toast(if (running.value) tr("Already running", "이미 실행 중이에요") else NO_SERVICE)
            return false
        }
        val killActive = runCatching { AppGraph.autonomy.isKillSwitchActive() }.getOrDefault(false)
        if (killActive) {
            if (!quiet) toast("BLOCKED: NEXUS emergency kill-switch is active.")
            return false
        }
        val budgetBlock = runCatching { AppGraph.autonomy.checkDailyBudget() }.getOrNull()
        if (budgetBlock != null) {
            if (!quiet) toast(budgetBlock)
            return false
        }
        val files = source.allowed(attachments)
        var overlay: OverlaySession? = null
        // Atomic: the slot is taken and the job published together, and an older run's completion frees the slot
        // only for its own job, so it can never free (or reset) this run while it is starting.
        val launched = runSlot.claim {
            finishing = false
            runSource = source
            _currentTask.value = text.trim()
            val o = OverlaySession(onStop = { stop() }, onSteer = { steer(it) })
            overlay = o
            session = o
            // Lazy: the job is published before it can run, so stop() can never miss it.
            scope.launch(start = CoroutineStart.LAZY) { run(conversationId, text, source, o, files, routine, suggested, onConversation, voice) }
                .also { job = it }
        }
        if (launched == null) {
            if (!quiet) toast(tr("Already running", "이미 실행 중이에요"))
            return false
        }
        // A new run silences a reply still being read aloud (not a refused one, e.g. a routine firing while busy).
        ReadAloud.stop()
        val started = overlay!!
        // The run's end, or a job cancelled before its body ever ran: reset state, release the overlay, free the slot.
        launched.invokeOnCompletion { cause ->
            if (voice != null && cause != null) VoiceAssistantCenter.finishTurn(completed = false)
            runSlot.release(launched) {
                started.releaseNow()
                rawStream = ""
                _streamingText.value = ""
                _liveSteps.value = emptyList()
                _liveSearches.value = 0
            }
        }
        launched.start()
        return true
    }

    fun stop() {
        job?.cancel()
    }

    /** Stops the run and waits until it has ended: its reply, memories and tips are written (or dropped) by then. */
    suspend fun stopAndWait() {
        job?.cancelAndJoin()
    }

    fun steer(text: String): Boolean {
        if (finishing || job?.isActive != true) return false
        val queue = steering ?: return false
        if (!queue.post(text)) return false
        steps?.let { publishStep(it, tr("Me: $text", "나: $text", "Eu: $text")) }
        session?.addLine(tr("Me: $text", "나: $text", "Eu: $text"))
        return true
    }

    private suspend fun run(
        conversationId: Long?,
        text: String,
        source: Source,
        overlay: OverlaySession,
        attachments: List<Attachment> = emptyList(),
        routine: RoutineRun? = null,
        suggested: Boolean = false,
        onConversation: ((Long) -> Unit)? = null,
        voice: VoiceAssistantConfig? = null,
    ) {
        // The run's state lives in [RunState] and its body in [runBody]: the end below stays in a small method.
        // A Stop used to abort the process here (ART: 'divide by zero' with a pending JobCancellationException)
        // while this cleanup sat at the end of the very large body, so nothing was saved, the chat never came
        // back and the running-task notification stayed.
        val st = RunState()
        try {
            runBody(st, conversationId, text, source, overlay, attachments, routine, suggested, onConversation, voice)
        } finally {
            st.watcher?.cancel()
            val runJob = currentCoroutineContext().job
            withContext(NonCancellable) {
                // The run slot is freed by the job's completion (RunSlot, see send()), never here.
                endRun(
                    EndOfRun(
                        overlay, st.progress, st.conversation, st.reply, st.sources, st.searchCount(),
                        st.usedMemories, st.remembered.toList(), st.forgotten.toList(), st.runSteps.toList(), st.runCards.toList(),
                        st.runExecutor?.thirdPartySeen == true, st.cancelled, source, st.learned, st.tipsOn, st.modelCalls.get(),
                        st.deviceUsed, st.stayInApp, st.outcome, st.runTitle, routine, st.serviceLost.get(), st.failureCode,
                        st.runExecutor?.usedToolNames?.toList().orEmpty(), st.runExecutor?.touchedFiles?.toList().orEmpty(),
                        st.inputTokens, st.outputTokens,
                        text, st.adaptiveProvider, st.adaptiveModel, st.adaptiveStartedAtMs, st.adaptiveRunId, st.adaptiveExperienceIds, st.skipAdaptiveCapture,
                    ),
                    runJob, voice,
                )
            }
        }
    }

    private suspend fun runBody(
        st: RunState,
        conversationId: Long?,
        text: String,
        source: Source,
        overlay: OverlaySession,
        attachments: List<Attachment>,
        routine: RoutineRun?,
        suggested: Boolean,
        onConversation: ((Long) -> Unit)?,
        voice: VoiceAssistantConfig?,
    ) {
        st.runJob = currentCoroutineContext()[Job]
        // Read once: getters in this very large method trip a D8 register bug (VerifyError on device).
        val msg = RunMessages()

        // Shows the overlay; from then on, losing the accessibility service cancels the run as a failure.
        suspend fun engage(): Boolean {
            if (overlay.active) return true
            val id = st.conversation ?: return false
            if (!overlay.engage(id, tr("Start: $text", "시작: $text", "Início: $text"))) return false
            // A routine never turns the screen on by itself (it may fire at 3 a.m.); it only keeps a lit one on.
            awake.hold(wakeUp = source != Source.ROUTINE)
            st.watcher = scope.launch {
                NexusAIAccessibilityService.connected.first { !it }
                st.serviceLost.set(true)
                st.runJob?.cancel()
            }
            return true
        }

        try {
            val firstId = conversationId ?: chats.createConversation(Attachment.title(text, attachments, TITLE_CHARS))
            st.conversation = firstId
            _activeConversation.value = firstId
            onConversation?.invoke(firstId)
            val simpleConversation = attachments.isEmpty() && com.nexusai.agent.ToolSelection.simpleConversation(text)
            val economyMode = settings.economyMode.first()
            // One image budget per request: this message's photos first, then the newest earlier ones
            // (re-read from app storage). Economy mode sends less image/history context, while TokenBudget can
            // still recover omitted older material from persisted conversations when needed.
            val budget = ImageBudget(if (economyMode) ImageBudget.ECONOMY_MAX_CHARS else ImageBudget.MAX_CHARS)
            val message = withContext(Dispatchers.IO) {
                HistoryBuilder.userItem(text, attachments, withContent = true, loadImage = budget.load(attachmentStore::loadImage))
            }
            // A routine run starts only from its saved prompt; earlier runs stay in the chat for display.
            val history = if (!source.usesHistory()) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    HistoryBuilder.build(
                        chats.messages(firstId).first(),
                        maxChars = if (simpleConversation) 2_000 else if (economyMode) 12_000 else 24_000,
                        loadImage = budget.load(attachmentStore::loadImage),
                    )
                }
            }
            // A conversation deleted meanwhile (retention, another screen): the run moves to a new one.
            val id = storeUserMessage(firstId, text, attachments, source.messageIsThirdParty(routine, suggested, attachments))
            st.conversation = id
            if (id != firstId) onConversation?.invoke(id)
            if (source == Source.ASSIST && !engage()) {
                st.reply = msg.noService
                toast(msg.noService)
                return
            }

            val adaptiveCommand = runCatching { AppGraph.adaptiveCommands.execute(text, id) }
                .onFailure { Log.w(TAG, "adaptive command interpretation failed", it) }
                .getOrNull()
            if (adaptiveCommand?.handled == true) {
                st.reply = adaptiveCommand.response
                st.outcome = RunOutcome.FINISHED
                st.skipAdaptiveCapture = true
                return
            }

            val backend = resolveBackend()
            if (backend == null) {
                finishing = true
                st.reply = msg.notSignedIn
                overlay.update(AgentEvent.Failed(msg.notSignedIn))
                return
            }
            // Memory for this message: the prompt's "기억" block, and the chips of the ones that match it.
            val memoryOn = settings.memoryEnabled.first() && !simpleConversation
            val policy = RunMemoryPolicy.of(memoryOn, settings.autoRemember.first(), source)
            st.tipsOn = policy.appTips
            val chosen = if (policy.inject) {
                try {
                    // A secret saved before the memory filter existed never reaches the model.
                    MemoryRanker.top(
                        text,
                        memories.candidates(text).filter { com.nexusai.memory.MemorySecrets.refusal(it.text) == null },
                        n = if (economyMode) 6 else 12,
                        budgetChars = if (economyMode) 800 else 2_000,
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "reading memories failed", e)
                    emptyList()
                }
            } else {
                emptyList()
            }
            st.usedMemories = chosen.filter { it.score > 0 }.map { MemoryRef(it.memory.id, it.memory.text) }
            val personalization = settings.personalization.first()
            val requestedOperationMode = settings.operationMode.first()
            val modeResolution = IntelligenceModes.resolve(requestedOperationMode, text)
            val operationMode = modeResolution.effective
            val modePolicy = IntelligenceModes.policy(operationMode)
            val operationLevel = settings.agentOperationLevel.first()
            val operationPolicy = AgentOperationLevels.policy(operationLevel)
            val configuredWebSearch = modePolicy.webSearch ?: settings.webSearch.first()
            val selectedModel = if (source == Source.ROUTINE) settings.routineModel.first() else settings.model.first()
            val compatibleEndpoint = if (backend.mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
            val capabilityProfile = ModelCapabilityAdapter.profile(backend.mode, selectedModel, compatibleEndpoint)
            val configuredEffort = settings.reasoningEffortFor(backend.mode, selectedModel).first()
            val reasoningSelection = ReasoningIntelligence.resolve(
                configuredEffort,
                text,
                modePolicy.effort,
                operationLevel,
                capabilityProfile.reasoningCapability ?: ReasoningIntelligence.capability(backend.mode, selectedModel, compatibleEndpoint),
            )
            val effectiveWebSearch = ModelCapabilityAdapter.adaptWebSearch(configuredWebSearch, capabilityProfile) && !simpleConversation
            val effectiveFast = modePolicy.fast ?: settings.fastMode.first()
            val baseMaxSteps = (modePolicy.maxSteps + operationPolicy.maxStepsDelta).coerceIn(25, 380)
            val autonomyLevel = settings.autonomyLevel.first().coerceIn(1, 3)
            val maxSteps = when (autonomyLevel) {
                1 -> (baseMaxSteps * 0.65).toInt().coerceAtLeast(25)
                3 -> (baseMaxSteps * 1.35).toInt().coerceAtMost(350)
                else -> baseMaxSteps
            }
            // The instructions stay the same from message to message (prompt cache); the matching memories
            // go in a developer message just before this one.
            // Built from settings only (not from where the message came from): a card run's instructions and
            // tools match a typed run's, and remember is refused there instead. Toggling memory, web search
            // or a connector failing still changes them, and costs that message its cache hit.
            val baseInstructions = if (simpleConversation) {
                AgentPrompt.buildConversational(personalization)
            } else {
                AgentPrompt.build(personalization, policy.inject, policy.offerRemember, effectiveWebSearch)
            }
            val modeInstructions = modePolicy.instructions + "\n" + operationPolicy.instructions + if (modeResolution.inferred) {
                "\nThe user selected automatic mode selection; NEXUS locally selected ${operationMode.name} for this request. Do not mention or rely on multiagent systems."
            } else ""
            val economyInstructions = if (economyMode) {
                "\n\n# Economy mode\nMinimize unnecessary output tokens: answer directly, avoid repetition, prefer compact plans and summaries, load additional context/tools only when needed, and never sacrifice correctness, safety or required verification."
            } else ""
            val selfAwarenessBlock = runCatching { AppGraph.selfAwareness.buildPromptSummary() }.getOrNull().orEmpty()
            val reasoningCapability = reasoningSelection.capability
            val reasoningBlock = "# Reasoning control\n" +
                "Your selected reasoning level is " + reasoningSelection.requested.name.lowercase() +
                "; the real provider parameter sent for this request is " + (reasoningSelection.providerValue ?: "omitted because this provider/model is not configurable") +
                ". Provider support: " + (if (reasoningCapability.configurable) reasoningCapability.supported.joinToString(",") { it.name.lowercase() } else "not configurable") +
                ". Use reasoning_status for exact diagnostics and reasoning_set_effort only when a different supported level is needed; never claim a level that was not sent."
            val regularInstructions = if (simpleConversation) {
                baseInstructions + "\n\n" + reasoningBlock + economyInstructions
            } else {
                baseInstructions + "\n\n# Operational mode\n" + modeInstructions + "\n\n" + reasoningBlock +
                    (if (selfAwarenessBlock.isNotBlank()) "\n\n# Self-Awareness & Evolution\n$selfAwarenessBlock" else "") +
                    economyInstructions
            }
            val instructions = regularInstructions + voice?.voiceInstructions().orEmpty()
            st.adaptiveProvider = backend.mode.name
            st.adaptiveModel = selectedModel
            st.adaptiveStartedAtMs = System.currentTimeMillis()
            val adaptiveRetrieval = if (!simpleConversation) {
                runCatching {
                    AppGraph.adaptiveIntelligence.retrievalBlock(
                        taskText = text,
                        provider = backend.mode.name,
                        model = selectedModel,
                        conversationId = id,
                    )
                }.getOrElse { "" to emptyList() }
            } else {
                "" to emptyList()
            }
            st.adaptiveExperienceIds = adaptiveRetrieval.second
            if (!simpleConversation) {
                runCatching {
                    st.adaptiveRunId = AppGraph.adaptiveIntelligence.beginRun(
                        conversationId = id,
                        taskText = text,
                        provider = backend.mode.name,
                        model = selectedModel,
                        mode = AppGraph.adaptiveIntelligence.modeFor(text, id).name,
                    )
                }.onFailure { Log.w(TAG, "adaptive begin-run persistence failed", it) }
            }
            val memoryNote = listOfNotNull(
                AgentPrompt.memoryNote(chosen, policy.inject),
                adaptiveRetrieval.first.takeIf { it.isNotBlank() },
            ).joinToString("\n\n").ifBlank { null }
            val title = chats.conversations().first().firstOrNull { it.id == id }?.title
            st.runTitle = title
            st.progress = watchProgress(id, title ?: text)
            val queue = SteeringQueue()
            // Tools of connected services; a connector that fails is skipped, never the whole run.
            val connectorTools = try {
                connectors?.forRun(text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "connectors unavailable: ${e.javaClass.simpleName}")
                null
            }
            val options = ModelOptions(
                // Routines use the light model when "루틴은 가벼운 모델로" is on.
                selectedModel,
                effectiveFast,
                reasoningSelection.providerValue.orEmpty(),
                webSearch = effectiveWebSearch,
                promptCacheKey = "nexusai-conversation-$id",
                verbosity = if (economyMode || simpleConversation) "low" else personalization.length.verbosity,
                streaming = capabilityProfile.supportsStreaming,
            )
            ReasoningDiagnosticsCenter.begin(reasoningSelection, selectedModel)
            st.reasoningSentEffort = reasoningSelection.providerValue
            fun reservedOutputFor(effort: String?): Int = when (effort.orEmpty().lowercase()) {
                "max" -> 8_192
                "xhigh" -> 6_144
                "high" -> 3_072
                "medium" -> 1_536
                "low", "minimal" -> 768
                else -> 512
            }
            suspend fun budgeted(mode: com.nexusai.app.AuthMode, modelName: String, client: com.nexusai.model.ModelClient, effort: String? = options.effort): com.nexusai.model.ModelClient {
                val key = mode.name + "/" + modelName
                val capabilities = ModelCapabilityAdapter.profile(mode, modelName, if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else "")
                return com.nexusai.model.TokenBudgetManager.wrap(key, settings.effectiveRateLimits(mode, modelName), client, capabilities.contextTokens, reservedOutputFor(effort))
            }
            suspend fun buildConfiguredModel(): com.nexusai.model.DynamicModelClient.Resolved {
                val currentBackend = settings.chosenBackend(planAuth)
                    ?: throw com.nexusai.model.ModelException(null, "No configured model provider is currently available", retryable = false)
                val currentModel = if (source == Source.ROUTINE) {
                    settings.routineModel.first().ifBlank { settings.modelFor(currentBackend.mode).first() }
                } else {
                    settings.modelFor(currentBackend.mode).first()
                }.ifBlank { options.model }
                val currentEndpoint = if (currentBackend.mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
                val currentCapability = ReasoningIntelligence.capability(currentBackend.mode, currentModel, currentEndpoint)
                val currentConfigured = runCatching { settings.reasoningEffortFor(currentBackend.mode, currentModel).first() }.getOrNull()
                val currentReasoning = currentConfigured?.let { ReasoningIntelligence.resolve(it, text, modePolicy.effort, operationLevel, currentCapability) } ?: reasoningSelection
                val currentOptions = options.copy(
                    model = currentModel,
                    fast = effectiveFast && ModelProviders.supportsFast(currentBackend.mode),
                    effort = currentReasoning.providerValue.orEmpty(),
                    webSearch = effectiveWebSearch && ModelProviders.supportsWebSearch(currentBackend.mode),
                )
                val primary = budgeted(currentBackend.mode, currentModel, currentBackend.client(currentOptions, http), currentReasoning.providerValue)
                val label = currentBackend.mode.name + "/" + currentModel
                val client = if (!settings.modelFallback.first()) {
                    primary
                } else {
                    val fallbackPairs = com.nexusai.app.AuthMode.entries.filter { it != currentBackend.mode }.mapNotNull { mode ->
                        runCatching {
                            val fallbackModel = settings.modelFor(mode).first()
                            val fallbackEndpoint = if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
                            val fallbackCapability = ReasoningIntelligence.capability(mode, fallbackModel, fallbackEndpoint)
                            val fallbackConfigured = settings.reasoningEffortFor(mode, fallbackModel).first()
                            val fallbackReasoning = ReasoningIntelligence.resolve(fallbackConfigured, text, modePolicy.effort, operationLevel, fallbackCapability)
                            settings.backendFor(mode, planAuth)?.client(
                                currentOptions.copy(
                                    model = fallbackModel,
                                    fast = effectiveFast && ModelProviders.supportsFast(mode),
                                    effort = fallbackReasoning.providerValue.orEmpty(),
                                    webSearch = effectiveWebSearch && ModelProviders.supportsWebSearch(mode),
                                    promptCacheKey = null,
                                ),
                                http,
                            )?.let { budgeted(mode, fallbackModel, it, fallbackReasoning.providerValue) }
                                ?.let { (mode.name + "/" + fallbackModel) to it }
                        }.getOrNull()
                    }
                    com.nexusai.model.FallbackModelClient(
                        primary,
                        fallbackPairs.map { it.second },
                        listOf(label) + fallbackPairs.map { it.first },
                    ) { fromProvider, toProvider, reason ->
                        runCatching { AppGraph.agenticCenter.recordModelTransition(fromProvider, toProvider, reason.take(180)) }
                    }
                }
                fun fingerprint(value: String): String {
                    if (value.isBlank()) return "none"
                    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
                    return digest.joinToString("") { "%02x".format(it) }.take(16)
                }
                val activeKeyFingerprint = fingerprint(settings.providerKey(currentBackend.mode).first())
                val fallbackParts = mutableListOf<String>()
                for (mode in com.nexusai.app.AuthMode.entries) {
                    val endpointPart = if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
                    val modelPart = runCatching { settings.modelFor(mode).first() }.getOrDefault("")
                    fallbackParts += mode.name + ":" + modelPart + ":" + endpointPart + ":" + fingerprint(settings.providerKey(mode).first())
                }
                val fallbackConfig = fallbackParts.joinToString("|")
                val cacheKey = listOf(
                    currentBackend.mode.name,
                    currentModel,
                    currentEndpoint,
                    currentReasoning.providerValue.orEmpty(),
                    effectiveFast.toString(),
                    effectiveWebSearch.toString(),
                    settings.modelFallback.first().toString(),
                    activeKeyFingerprint,
                    fallbackConfig,
                ).joinToString("/")
                return com.nexusai.model.DynamicModelClient.Resolved(client, label, cacheKey)
            }
            val model = com.nexusai.model.DynamicModelClient(
                ::buildConfiguredModel,
                onSwitch = { fromProvider, toProvider ->
                    runCatching { AppGraph.agenticCenter.recordModelTransition(fromProvider, toProvider, "user/provider configuration changed during task") }
                },
                continuityState = { _, _ ->
                    runCatching { AppGraph.agenticCenter.handoff("conversation:$id") }.getOrElse { "" }
                },
            )
            suspend fun subagentModelFor(modeName: String): Pair<com.nexusai.model.ModelClient, String>? {
                val mode = com.nexusai.app.AuthMode.entries.firstOrNull { it.name.equals(modeName, ignoreCase = true) } ?: return null
                val backendForMode = settings.backendFor(mode, planAuth) ?: return null
                val modelName = runCatching { settings.modelFor(mode).first() }.getOrNull() ?: return null
                val endpoint = if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
                val capability = ReasoningIntelligence.capability(mode, modelName, endpoint)
                val configured = runCatching { settings.reasoningEffortFor(mode, modelName).first() }.getOrNull()
                val resolved = configured?.let { ReasoningIntelligence.resolve(it, text, modePolicy.effort, operationLevel, capability) }
                val client = backendForMode.client(
                    options.copy(
                        model = modelName,
                        fast = effectiveFast && ModelProviders.supportsFast(mode),
                        effort = resolved?.providerValue.orEmpty(),
                        webSearch = effectiveWebSearch && ModelProviders.supportsWebSearch(mode),
                        promptCacheKey = null,
                    ),
                    http,
                ) ?: return null
                return budgeted(mode, modelName, client, resolved?.providerValue) to "$mode/$modelName"
            }

            // Single-model harness: no helper/delegate model; every decision and execution stays in the selected model.
            val helperModel: com.nexusai.model.ModelClient? = null
            // photos_look's sub-call: same sign-in and usage, but no hosted web search (an image must not start one).
            val vision = budgeted(backend.mode, options.model, backend.client(options.copy(webSearch = false, promptCacheKey = null), http))
            // An earlier run here read text the user did not write; the history may carry it.
            val historyTainted = source.historyTainted(
                source.usesHistory() && try {
                    chats.thirdPartySeen(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "reading the third-party flag failed", e)
                    true
                },
            )
            val providerToolLimit = settings.effectiveToolLimit(backend.mode, options.model)
            val adaptedToolLimit = ModelCapabilityAdapter.adaptToolLimit(providerToolLimit, capabilityProfile)
            val configuredToolLimit = if (economyMode) minOf(adaptedToolLimit, 64) else adaptedToolLimit
            val accessibilityVisualOff = if (settings.accessibilityVisualControlEnabled.first()) emptySet() else setOf("device")
            val disabledFeatures = (if (settings.featureManualMode.first()) settings.disabledFeatureGroups.first() else emptySet()) +
                modePolicy.disabledFeatureGroups + accessibilityVisualOff
            val loop = AgentLoop(
                model,
                ToolExecutor(
                    LiveDeviceController,
                    RoutingUserGate(overlay.gate, chatGate) { overlay.active }.let { gate ->
                        // Nobody may be watching a routine: say a question is waiting, and give up after a while.
                        if (source != Source.ROUTINE) {
                            gate
                        } else {
                            // The waiting card is announced by announceCards (with Approve / Deny where allowed).
                            TimedUserGate(gate, TimedUserGate.ROUTINE_TIMEOUT_MS)
                        }
                    },
                    if (Environment.isExternalStorageManager()) {
                        FileTools(Environment.getExternalStorageDirectory(), AndroidExifReader())
                    } else {
                        null
                    },
                    trustUserAuthorized = source.trustsUserAuthorized(routine) && !suggested,
                    memory = policy.access(memories, conversationSearch, id, title),
                    // A side-button suggestion's text was written from the screen: it never counts as typed.
                    phone = AndroidPhone.access(context, http, vision, source.trigger(text, suggested)) {
                        chats.messages(id).first().flatMap { it.cards }
                    },
                    messaging = AndroidMessaging.access(context),
                    connectors = connectorTools,
                    routines = routineAccess(),
                    historyTainted = historyTainted,
                    // The switch never widens a routine run: nobody wrote this request just now.
                    confirmSend = settings.confirmSend.first() || source == Source.ROUTINE,
                    screenshots = settings.screenContent.first() == ScreenContent.ALL,
                    fixedSend = routine?.fixedSend,
                    appContext = context,
                    inlineRisk = settings.riskJudge.first(),
                    registry = { deps ->
                        val subagentSourceModules = listOf(
                            com.nexusai.agent.FileModule(deps.files, deps.confirming),
                            com.nexusai.agent.AdvancedFileModule(AppGraph.advancedFiles),
                            com.nexusai.agent.ScopedMemoryModule(AppGraph.scopedMemory, deps.gate),
                            com.nexusai.agent.SelfAwarenessModule(AppGraph.selfAwareness, deps.confirming),
                            com.nexusai.agent.DoctorModule(AppGraph.doctor, deps.confirming, com.nexusai.doctor.AndroidDoctorFixer(deps.context)),
                            com.nexusai.agent.CodeIndexModule(AppGraph.advancedFiles, AppGraph.codeIndex, deps.confirming, AppGraph.audit),
                        )
                        val subagentReadOnlyTools = setOf(
                            "list_dir", "search_files", "file_info",
                            "read_file", "read_files", "grep_content", "find_symbols", "diff_files", "analyze_project",
                            "scoped_memory_search",
                            "nexus_self_inspect", "nexus_self_diagnose",
                            "code_index_search", "code_index_stats",
                        )
                        val subagentSpecs = subagentSourceModules.flatMap { it.specs }
                            .filter { it.name in subagentReadOnlyTools }
                            .filterNot { com.nexusai.agent.FeatureToggles.isDisabled(it.name, disabledFeatures) }
                            .distinctBy { it.name }
                        val subagentToolContext = object : com.nexusai.agent.ToolContext {
                            override val screen = null
                            override suspend fun settled(head: String, afterTool: String?, launched: String?) =
                                com.nexusai.agent.ToolResult("ERROR: screen control is not available to supervised headless subagents", null, null, null)
                        }
                        val subagentTooling = com.nexusai.app.SubagentTooling(subagentSpecs) { name, args ->
                            val module = subagentSourceModules.firstOrNull { it.handles(name) }
                            if (module == null || com.nexusai.agent.FeatureToggles.isDisabled(name, disabledFeatures)) "ERROR: tool not available" else module.run(name, args, subagentToolContext).output
                        }
                        com.nexusai.agent.ToolRegistry.modules(deps) + listOf(
                            com.nexusai.agent.TermuxModule(AppGraph.termuxBridge, deps.confirming),
                            com.nexusai.agent.OfficialCliModule(AppGraph.termuxBridge, deps.confirming, AppGraph.audit),
                            com.nexusai.agent.AdvancedFileModule(AppGraph.advancedFiles),
                            com.nexusai.agent.FileLockModule(AppGraph.semanticFileLocks, deps.confirming),
                            com.nexusai.agent.CodingModule(AppGraph.projects, AppGraph.codingEngine, AppGraph.termuxBridge),
                            com.nexusai.agent.NexusCodeModule(
                                AppGraph.projects,
                                AppGraph.advancedFiles,
                                AppGraph.codeIndex,
                                AppGraph.codingEngine,
                                deps.confirming,
                                { cmd, wd, timeout ->
                                    AppGraph.termuxBridge.execute(com.nexusai.termux.TermuxCommandRequest(cmd, workingDir = wd.absolutePath, timeoutMs = timeout))
                                },
                                AppGraph.semanticFileLocks,
                                { group -> group in disabledFeatures },
                            ),
                            com.nexusai.agent.GitHubModule(AppGraph.github, java.io.File(context.filesDir, "advanced/artifacts"), deps.confirming),
                            com.nexusai.agent.DevinCloudModule(
                                AppGraph.devinCloud,
                                readSecret = { key -> AppGraph.settings.readSecret(key) },
                                writeSecret = { key, value -> AppGraph.settings.writeSecret(key, value) },
                                gate = deps.confirming,
                                audit = AppGraph.audit,
                            ),
                            com.nexusai.agent.RemoteSshModule(AppGraph.remoteServers, AppGraph.termuxBridge, deps.confirming, AppGraph.audit),
                            com.nexusai.agent.DocumentModule(AppGraph.advancedFiles, deps.confirming, AppGraph.audit),
                            com.nexusai.agent.AndroidDiagnosticsModule(AppGraph.termuxBridge, deps.confirming, AppGraph.audit),
                                            com.nexusai.agent.AndroidOcrModule(AppGraph.advancedFiles, AppGraph.audit),
                            com.nexusai.agent.PluginModule(AppGraph.pluginStore, AppGraph.advancedFiles, AppGraph.termuxBridge, deps.confirming, AppGraph.audit),
                            com.nexusai.agent.ExtensionModule(AppGraph.pluginStore, AppGraph.agentSkills, AppGraph.termuxBridge, AppGraph.audit),
                            com.nexusai.agent.LocalApiModule(deps.confirming, AppGraph.audit),
                            com.nexusai.agent.LocalAiModule(AppGraph.settings, AppGraph.termuxBridge, deps.confirming, AppGraph.audit),
                            com.nexusai.agent.WebhookModule(AppGraph.webhookStore, deps.confirming, AppGraph.audit),
                                            com.nexusai.agent.BrowserAutomationModule(AppGraph.browserAutomation, deps.confirming, AppGraph.audit),
                                            com.nexusai.agent.CodeIndexModule(AppGraph.advancedFiles, AppGraph.codeIndex, deps.confirming, AppGraph.audit),
                                            com.nexusai.agent.DeveloperEngineModule(AppGraph.advancedFiles, AppGraph.termuxBridge, AppGraph.documentationIndex, deps.confirming, AppGraph.audit),
                                            com.nexusai.agent.SecurityScanModule(AppGraph.advancedFiles, AppGraph.audit),
                                            com.nexusai.agent.ModelBenchmarkModule(
                                                deps.confirming,
                                                AppGraph.audit,
                                                candidatesProvider = {
                                                    com.nexusai.app.AuthMode.entries.mapNotNull { mode ->
                                                        runCatching {
                                                            settings.backendFor(mode, planAuth)?.client(
                                                                com.nexusai.model.ModelOptions(
                                                                    model = settings.modelFor(mode).first(),
                                                                    fast = false,
                                                                    effort = "low",
                                                                    webSearch = false,
                                                                    promptCacheKey = null,
                                                                ),
                                                                http,
                                                            )?.let { client ->
                                                                mode.name + "/" + settings.modelFor(mode).first() to budgeted(mode, settings.modelFor(mode).first(), client, "low")
                                                            }
                                                        }.getOrNull()
                                                    }
                                                },
                                                reasoningCandidatesFactory = { level ->
                                                    val requested = runCatching { com.nexusai.app.ReasoningEffort.valueOf(level.uppercase()) }.getOrNull()
                                                    if (requested == null) emptyList() else com.nexusai.app.AuthMode.entries.mapNotNull { mode ->
                                                        runCatching {
                                                            val modelName = settings.modelFor(mode).first()
                                                            val endpoint = if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
                                                            val capability = ReasoningIntelligence.capability(mode, modelName, endpoint)
                                                            val actual = ReasoningIntelligence.nearest(requested, capability.supported) ?: return@runCatching null
                                                            settings.backendFor(mode, planAuth)?.client(
                                                                com.nexusai.model.ModelOptions(
                                                                    model = modelName,
                                                                    fast = false,
                                                                    effort = actual.name.lowercase(),
                                                                    webSearch = false,
                                                                    promptCacheKey = null,
                                                                ),
                                                                http,
                                                            )?.let { client ->
                                                                mode.name + "/" + modelName + "/" + actual.name.lowercase() to budgeted(mode, modelName, client, actual.name.lowercase())
                                                            }
                                                        }.getOrNull()
                                                    }
                                                },
                                            ),
                            com.nexusai.agent.BackgroundTaskModule(AppGraph.backgroundTasks) {
                                com.nexusai.background.AutonomousTaskService.start(context)
                            },
                            com.nexusai.agent.PersistentAgentModule(AppGraph.persistentObjectives, AppGraph.persistentAgent, {
                                com.nexusai.background.AutonomousTaskService.start(context)
                            }, deps.confirming),
                            com.nexusai.agent.ExternalEventMonitorModule(AppGraph.externalEventMonitors, deps.confirming),
            com.nexusai.agent.FileEventMonitorModule(AppGraph.fileEventMonitors, deps.confirming),
                            com.nexusai.agent.AgentSkillModule(AppGraph.agentSkills, AppGraph.advancedFiles, AppGraph.termuxBridge, deps.confirming, AppGraph.audit),
                            com.nexusai.agent.ScopedMemoryModule(AppGraph.scopedMemory, deps.gate),
                            com.nexusai.agent.SelfAwarenessModule(AppGraph.selfAwareness, deps.confirming),
                            com.nexusai.agent.AgenticCognitionModule(AppGraph.agenticCenter, "conversation:$id"),
                            com.nexusai.agent.SubagentModule(
                                AppGraph.subagents,
                                model,
                                deps.confirming,
                                subagentTooling,
                                modelFactory = { modeName -> subagentModelFor(modeName) },
                                writeExecutor = SubagentWriteExecutor(AppGraph.advancedFiles, AppGraph.semanticFileLocks, AppGraph.audit),
                                isFeatureGroupDisabled = { group -> group in disabledFeatures },
                                writeGate = deps.gate,
                            ),
                            com.nexusai.agent.ReasoningControlModule(settings, deps.confirming, AppGraph.audit),
                            com.nexusai.agent.ModelGatewayModule(settings, http, deps.confirming, AppGraph.audit),
                            com.nexusai.agent.DoctorModule(AppGraph.doctor, deps.confirming, com.nexusai.doctor.AndroidDoctorFixer(deps.context)),
                            com.nexusai.agent.RuntimeModule(AppGraph.runtimeCenter, deps.confirming) { group -> group in disabledFeatures },
                            com.nexusai.agent.ReverseEngineeringModule(
                                com.nexusai.reverse.CraftCliBridge(AppGraph.termuxBridge),
                                com.nexusai.reverse.CraftMcpBridge(AppGraph.termuxBridge),
                                deps.confirming,
                                AppGraph.scopedMemory,
                                AppGraph.audit,
                            ) {
                                CraftBackendProvisioning.fromActiveSettings(settings)
                            },
                            com.nexusai.agent.AdaptiveIntelligenceModule(
                                AppGraph.adaptiveIntelligence,
                                AppGraph.adaptiveExperiences,
                                com.nexusai.adaptive.ExperimentationEngine(
                                    AppGraph.adaptiveDb,
                                    startProbe = { role, probeTask, probeModelMode, teamId, teamTokenBudget, teamExpectedSize ->
                                        val selected = if (probeModelMode.isBlank()) null else subagentModelFor(probeModelMode)
                                        if (probeModelMode.isNotBlank() && selected == null) {
                                            throw IllegalArgumentException("probe model mode is not configured: $probeModelMode")
                                        }
                                        AppGraph.subagents.start(
                                            selected?.first ?: model,
                                            role,
                                            probeTask,
                                            subagentTooling,
                                            selected?.second ?: "adaptive-probe",
                                            teamId = teamId,
                                            teamTokenBudget = teamTokenBudget,
                                            teamExpectedSize = teamExpectedSize,
                                        ).id
                                    },
                                    cancelProbe = { probeId -> AppGraph.subagents.cancel(probeId, "adaptive experiment time budget reached") },
                                    probeSnapshot = { probeId -> AppGraph.adaptiveProbeSnapshot(probeId) },
                                ),
                                deps.confirming,
                                AppGraph.agentSkills,
                                AppGraph.adaptiveEvaluation,
                                AppGraph.selfEvolution,
                            ),
                            com.nexusai.agent.SelfEvolutionModule(AppGraph.selfEvolution, deps.confirming),
                            com.nexusai.agent.AutonomyControlModule(AppGraph.autonomy, deps.confirming),
                            com.nexusai.agent.SmartSetupAndStudioModule(AppGraph.smartSetup, AppGraph.socialConnectors, AppGraph.creativeStudio, deps.gate),
                            com.nexusai.agent.StudioTimelineModule(AppGraph.studioProjects, AppGraph.studioRenderer, AppGraph.studioGenerators, AppGraph.studioProductions, deps.confirming),
                            com.nexusai.agent.WorkflowModule(AppGraph.workflowStore, AppGraph.workflowExecutor, deps.gate, AppGraph.audit),
                            com.nexusai.agent.WorkspaceModule(AppGraph.projects, AppGraph.backgroundTasks, AppGraph.workflowStore, AppGraph.subagents, AppGraph.scopedMemory),
                        )
                    },
                    maxOfferedTools = configuredToolLimit,
                    disabledFeatureGroups = disabledFeatures,
                    runOwner = "conversation:" + id,
                    semanticFileLocks = AppGraph.semanticFileLocks,
                ).also {
                    // A suggestion's prompt came from screen text, so the run is third-party from its first step;
                    // so is a run with MCP tools, whose descriptions the server wrote (and may change any time).
                    if (routine?.thirdParty == true || suggested || hasMcpTools(connectorTools)) it.markThirdParty()
                    st.runExecutor = it
                },
                queue,
                maxSteps = maxSteps,
                instructions = instructions,
                onTimings = { Log.i(TAG, "timing ${it.format()}") },
                helperModel = helperModel,
                toolQueryHints = modePolicy.toolQueryHints,
                appTips = if (policy.appTips) {
                    { pkg -> AppTips.note(pkg, tips.top(pkg, text, TIPS_PER_APP)) }
                } else {
                    null
                },
                onRunFinished = { blocked -> AppGraph.agenticCenter.finish(blocked) },
            )
            steps = st.runSteps
            steering = queue
            loop.run(history, message.text, observeFirst = source == Source.ASSIST, images = message.images, attached = attachments.isNotEmpty(), note = memoryNote).collect { event ->
                when (event) {
                    AgentEvent.Thinking -> {
                        st.modelCalls.incrementAndGet()
                        st.earlierSearches += st.turnSearches.size
                        st.turnSearches.clear()
                        rawStream = ""
                        _streamingText.value = ""
                    }
                    AgentEvent.TextReset -> {
                        st.turnSearches.clear()
                        _liveSearches.value = st.searchCount()
                        rawStream = ""
                        _streamingText.value = ""
                    }
                    is AgentEvent.TextDelta -> {
                        rawStream += event.text
                        _streamingText.value = WebSearch.stripMarks(rawStream)
                    }
                    // Handled before the loop touches the device, so touches are blocked in time.
                    AgentEvent.DeviceUse -> {
                        st.deviceUsed = true
                        if (!engage()) throw NoServiceException()
                    }
                    is AgentEvent.Acting -> publishStep(st.runSteps, event.description)
                    // This text was also streamed as deltas; it is kept once, as a step.
                    is AgentEvent.Log -> publishStep(st.runSteps, event.text)
                    is AgentEvent.Card -> st.runCards += event.card
                    is AgentEvent.Remembered -> st.remembered += event.memory
                    is AgentEvent.Forgot -> st.forgotten += event.memory
                    is AgentEvent.DeviceTaskDone -> st.learned = event
                    is AgentEvent.Searching -> {
                        st.turnSearches += event.id ?: "#${st.turnSearches.size}"
                        _liveSearches.value = st.searchCount()
                    }
                    is AgentEvent.Sources -> synchronized(st.sources) {
                        for (s in event.sources) st.sources.putIfAbsent(s.url, SourceLink(s.title, s.url))
                    }
                    is AgentEvent.Usage -> {
                        st.inputTokens += event.inputTokens
                        st.outputTokens += event.outputTokens
                        st.reasoningLatencyMs += event.millis
                        st.reasoningCachedTokens += event.cachedTokens
                        ReasoningDiagnosticsCenter.update { d ->
                            d.copy(
                                inputTokens = st.inputTokens,
                                outputTokens = st.outputTokens,
                                cachedTokens = st.reasoningCachedTokens,
                                latencyMs = st.reasoningLatencyMs,
                                status = "running",
                                returnedModel = event.responseModel ?: d.returnedModel,
                                sentEffort = when (event.sentEffort) { "" -> null; null -> d.sentEffort; else -> event.sentEffort },
                            )
                        }
                        Log.i(TAG, "step=${event.step} in=${event.inputTokens} cached=${event.cachedTokens} out=${event.outputTokens} ms=${event.millis}")
                    }
                    is AgentEvent.Finished -> {
                        finishing = true
                        st.reply = WebSearch.stripMarks(event.summary)
                        st.outcome = RunOutcome.FINISHED
                        st.stayInApp = event.stayInApp
                        ReasoningDiagnosticsCenter.update { it.copy(status = "finished") }
                    }
                    is AgentEvent.Failed -> {
                        finishing = true
                        st.reply = event.message
                        st.failureCode = event.code
                        ReasoningDiagnosticsCenter.update { it.copy(status = "failed", error = event.code ?: event.message.take(160)) }
                    }
                    AgentEvent.Cancelled -> Unit
                }
                overlay.update(event)
                flagThirdPartyEarly(st.runExecutor, st.conversation, st.flaggedThirdParty)
            }
        } catch (e: NoServiceException) {
            finishing = true
            st.reply = msg.noService
        } catch (e: CancellationException) {
            st.cancelled = true
            finishing = true
            val lost = st.serviceLost.get()
            st.reply = if (lost) msg.serviceLost else msg.cancelled
            st.outcome = if (lost) RunOutcome.SERVICE_LOST else RunOutcome.CANCELLED
            overlay.update(if (lost) AgentEvent.Failed(msg.serviceLost) else AgentEvent.Cancelled)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "agent run failed", e)
            finishing = true
            st.reply = msg.error
            overlay.update(AgentEvent.Failed(msg.error))
        }
    }

    private fun hasMcpTools(tools: com.nexusai.agent.ConnectorTools?): Boolean =
        tools?.specs?.any { com.nexusai.mcp.McpRegistry.isMcpTool(it.name) } == true

    /**
     * The conversation's third-party flag, written as soon as the run has read text the user did not write (not
     * only at the end): a process death mid-run must still leave the next run history-tainted.
     */
    private fun flagThirdPartyEarly(executor: ToolExecutor?, conversationId: Long?, done: AtomicBoolean) {
        if (conversationId == null || executor?.thirdPartySeen != true || !done.compareAndSet(false, true)) return
        scope.launch {
            try {
                chats.markThirdPartySeen(conversationId)
            } catch (e: Exception) {
                Log.e(TAG, "saving the third-party flag failed", e)
            }
        }
    }

    /** Adds a step line and publishes the list; the run thread and steer() both go through the list's lock. */
    private fun publishStep(list: MutableList<StepLog>, line: String) {
        synchronized(list) {
            list += StepLog(line)
            _liveSteps.value = list.toList()
        }
    }

    /** Stores the run's user message; a conversation gone meanwhile is replaced by a new one, which the run follows. */
    private suspend fun storeUserMessage(conversationId: Long, text: String, attachments: List<Attachment>, thirdParty: Boolean): Long {
        val stored = ConversationStart.storeUserMessage(
            chats, conversationId, Attachment.title(text, attachments, TITLE_CHARS), text, attachments, thirdParty,
        )
        if (stored.movedToNew) {
            Log.w(TAG, "conversation gone; the run continues in a new one")
            _activeConversation.value = stored.conversationId
        }
        return stored.conversationId
    }

    /** One run's state, filled in by [runBody] and read by run()'s end; fields, not locals of the very large body. */
    private class RunState {
        @Volatile var cancelled = false
        @Volatile var conversation: Long? = null
        // The assistant reply stored when the run ends; null stores nothing.
        @Volatile var reply: String? = null
        val runSteps: MutableList<StepLog> = Collections.synchronizedList(ArrayList())
        // Cards shown during this run; they are stored with its reply, in order.
        val runCards: MutableList<CardSpec> = Collections.synchronizedList(ArrayList())
        val serviceLost = AtomicBoolean(false)
        // Web use of this run: searches made and cited sources (first title per URL).
        // Searches are counted by item id; the current turn's are dropped when its model call is retried.
        @Volatile var earlierSearches = 0
        val turnSearches = HashSet<String>()
        fun searchCount() = earlierSearches + turnSearches.size
        val sources = LinkedHashMap<String, SourceLink>()
        val modelCalls = AtomicInteger(0)
        @Volatile var deviceUsed = false
        // How the run ended and finish's stay_in_app; they decide whether the chat comes back (ReturnPolicy).
        @Volatile var outcome = RunOutcome.FAILED
        @Volatile var failureCode: String? = null
        @Volatile var stayInApp = false
        @Volatile var runJob: Job? = null
        @Volatile var watcher: Job? = null
        // The running-task notification, and the conversation's title for it and the result's.
        @Volatile var progress: Job? = null
        @Volatile var runTitle: String? = null
        // Memories the prompt matched (chips above the reply), memories saved, and a device task to keep as a tip.
        @Volatile var usedMemories: List<MemoryRef> = emptyList()
        val remembered: MutableList<MemoryRef> = Collections.synchronizedList(ArrayList())
        val forgotten: MutableList<ForgottenMemory> = Collections.synchronizedList(ArrayList())
        @Volatile var learned: AgentEvent.DeviceTaskDone? = null
        // This run's executor: whether it read third-party text decides the conversation's flag.
        @Volatile var runExecutor: ToolExecutor? = null
        val flaggedThirdParty = AtomicBoolean(false)
        @Volatile var tipsOn = false
        @Volatile var inputTokens = 0
        @Volatile var outputTokens = 0
        @Volatile var reasoningCachedTokens = 0
        @Volatile var reasoningLatencyMs = 0L
        @Volatile var reasoningSentEffort: String? = null
        @Volatile var adaptiveExperienceIds: List<String> = emptyList()
        @Volatile var adaptiveProvider: String = ""
        @Volatile var adaptiveModel: String = ""
        @Volatile var adaptiveStartedAtMs: Long = 0L
        @Volatile var adaptiveRunId: String = ""
        @Volatile var skipAdaptiveCapture: Boolean = false
    }

    /** What a run leaves for [endRun]; kept out of run() itself, whose size already trips the verifier on device. */
    private class EndOfRun(
        val overlay: OverlaySession,
        val progress: Job?,
        val conversation: Long?,
        val reply: String?,
        val sources: LinkedHashMap<String, SourceLink>,
        val searches: Int,
        val usedMemories: List<MemoryRef>,
        val remembered: List<MemoryRef>,
        val forgotten: List<ForgottenMemory>,
        val runSteps: List<StepLog>,
        val runCards: List<CardSpec>,
        val thirdPartySeen: Boolean,
        val cancelled: Boolean,
        val source: Source,
        val learned: AgentEvent.DeviceTaskDone?,
        val tipsOn: Boolean,
        val modelCalls: Int,
        val deviceUsed: Boolean,
        val stayInApp: Boolean,
        val outcome: RunOutcome,
        val runTitle: String?,
        val routine: RoutineRun?,
        val serviceLost: Boolean,
        val failureCode: String?,
        val toolsUsed: List<String> = emptyList(),
        val filesModified: List<String> = emptyList(),
        val inputTokens: Int = 0,
        val outputTokens: Int = 0,
        val taskText: String = "",
        val adaptiveProvider: String = "",
        val adaptiveModel: String = "",
        val adaptiveStartedAtMs: Long = 0L,
        val adaptiveRunId: String = "",
        val adaptiveExperienceIds: List<String> = emptyList(),
        val skipAdaptiveCapture: Boolean = false,
    )

    /** The end of a run: touches back, the reply stored, usage and tips recorded, and the user told. */
    private suspend fun endRun(e: EndOfRun, runJob: Job, voice: VoiceAssistantConfig?) {
        lastRunOutcome = e.outcome
        lastRunReply = e.reply
        lastRunToolsUsed = e.toolsUsed
        lastRunFilesModified = e.filesModified
        lastRunInputTokens = e.inputTokens
        lastRunOutputTokens = e.outputTokens
        steering = null
        steps = null
        // Touches come back first, before any storage work.
        e.overlay.releaseTouches()
        endProgress(e.progress)
        val id = e.conversation
        val answer = e.reply
        // Not on the "Stopped" reply of a Stop that came just after the failure.
        val usageLimit = !e.cancelled && e.failureCode == ModelException.PLAN_USAGE_LIMIT
        if (e.outcome == RunOutcome.FINISHED) liftPlanPause()
        var adaptiveLearnedNote = ""
        if (e.taskText.isNotBlank() && !e.skipAdaptiveCapture) {
            runCatching {
                val inCostRate = runCatching { settings.inputCostPerMillionUsd.first() }.getOrDefault(0.0)
                val outCostRate = runCatching { settings.outputCostPerMillionUsd.first() }.getOrDefault(0.0)
                val estCost = if (inCostRate > 0.0 || outCostRate > 0.0) {
                    (e.inputTokens / 1_000_000.0) * inCostRate + (e.outputTokens / 1_000_000.0) * outCostRate
                } else {
                    0.0
                }
                val experienceBefore = runCatching { AppGraph.adaptiveExperiences.list(500, includeInactive = true).map { it.id }.toSet() }.getOrDefault(emptySet())
                val evolutionBefore = runCatching { AppGraph.adaptiveEvolution.list(500, includeInactive = true).map { it.id }.toSet() }.getOrDefault(emptySet())
                val adaptiveRun = AppGraph.adaptiveIntelligence.recordRun(
                    conversationId = id,
                    taskText = e.taskText,
                    provider = e.adaptiveProvider,
                    model = e.adaptiveModel,
                    mode = AppGraph.adaptiveIntelligence.modeFor(e.taskText, id).name,
                    status = e.outcome.name,
                    startedAtMs = if (e.adaptiveStartedAtMs > 0) e.adaptiveStartedAtMs else System.currentTimeMillis(),
                    finishedAtMs = System.currentTimeMillis(),
                    steps = e.runSteps.size,
                    inputTokens = e.inputTokens,
                    outputTokens = e.outputTokens,
                    costUsd = estCost,
                    tools = e.toolsUsed,
                    files = e.filesModified,
                    errorText = listOfNotNull(e.failureCode, if (e.outcome != RunOutcome.FINISHED) e.reply else null).joinToString("\n"),
                    summary = e.reply.orEmpty(),
                    runId = e.adaptiveRunId,
                    usedExperienceIds = e.adaptiveExperienceIds,
                )
                val evidenceText = e.reply.orEmpty()
                val objectiveEvidence = linkedMapOf<String, Boolean>().apply {
                    if (Regex("(?i)build successful|compilação bem-sucedida|compile passed|compilation passed").containsMatchIn(evidenceText)) put("compile_marker", true)
                    if (Regex("(?i)tests? passed|testes? passaram|\b0 failed\b|exit_code=0|ready: all .*checks pass").containsMatchIn(evidenceText)) put("test_or_check_marker", true)
                    if (Regex("(?i)build failed|test failed|falhou|error:").containsMatchIn(evidenceText)) put("failure_marker_absent", false)
                }
                runCatching { AppGraph.adaptiveEvaluation.evaluateRun(adaptiveRun, objectiveEvidence) }
                val newExperiences = runCatching {
                    AppGraph.adaptiveExperiences.list(500, includeInactive = true).filter { it.id !in experienceBefore }.map { it.title }
                }.getOrDefault(emptyList())
                val newEvolutions = runCatching {
                    AppGraph.adaptiveEvolution.list(500, includeInactive = true).filter { it.id !in evolutionBefore }.map { it.name + if (it.requiresApproval) " (pendente de aprovação)" else "" }
                }.getOrDefault(emptyList())
                val learnedParts = mutableListOf<String>()
                if (newExperiences.isNotEmpty()) learnedParts += "memória: " + newExperiences.distinct().take(3).joinToString("; ")
                if (newEvolutions.isNotEmpty()) learnedParts += "melhoria proposta: " + newEvolutions.distinct().take(3).joinToString("; ")
                if (learnedParts.isNotEmpty()) adaptiveLearnedNote = "\n\nNovo aprendizado adaptativo registrado: " + learnedParts.joinToString(" | ") + "."
            }.onFailure { Log.w(TAG, "adaptive run capture failed", it) }
        }
        if (id != null && answer != null) {
            try {
                val cited = synchronized(e.sources) { e.sources.values.toList() }
                val extras = ReplyExtras(
                    e.searches, cited, usedMemories = e.usedMemories, remembered = e.remembered, forgotten = e.forgotten,
                    planUsageLimit = usageLimit,
                )
                var adaptiveTransparency = if (e.adaptiveExperienceIds.isNotEmpty()) {
                    val titles = e.adaptiveExperienceIds.distinct().mapNotNull { expId ->
                        runCatching { AppGraph.adaptiveExperiences.get(expId)?.title }.getOrNull()
                    }.take(4)
                    if (titles.isEmpty()) "" else "\n\nAprendizado adaptativo utilizado: " + titles.joinToString("; ") + "."
                } else ""
                adaptiveTransparency += adaptiveLearnedNote
                // A run that read third-party text flags the conversation in the same write as its reply.
                chats.addMessage(
                    id, MessageRole.ASSISTANT, answer + adaptiveTransparency, e.runSteps, withSources(e.runCards, cited), extras,
                    thirdParty = e.thirdPartySeen,
                )
            } catch (x: Exception) {
                Log.e(TAG, "saving the reply failed", x)
            }
        }
        // Also when no reply was stored (or storing it failed): the next run must start tainted.
        if (id != null && e.thirdPartySeen) {
            try {
                chats.markThirdPartySeen(id)
            } catch (x: Exception) {
                Log.e(TAG, "saving the third-party flag failed", x)
            }
        }
        // Only in runs that keep tips (memory on); the task is finish's summary, never the message.
        e.learned?.let { tip ->
            val task = AppTips.task(tip.summary)
            if (e.tipsOn && answer != null && !e.cancelled && task != null && tip.actions.isNotEmpty()) {
                guarded("app tip") { tips.add(tip.packageName, task, AppTips.steps(tip.actions)) }
            }
        }
        val calls = e.modelCalls
        if (calls > 0) {
            val kind = when {
                e.source == Source.ROUTINE -> RequestKind.ROUTINE
                e.deviceUsed -> RequestKind.DEVICE
                e.searches > 0 -> RequestKind.SEARCH
                else -> RequestKind.CHAT
            }
            guarded("usage log") { usage.record(kind, count = calls) }
            val inCostRate = runCatching { settings.inputCostPerMillionUsd.first() }.getOrDefault(0.0)
            val outCostRate = runCatching { settings.outputCostPerMillionUsd.first() }.getOrDefault(0.0)
            val estSpend = if (inCostRate > 0.0 || outCostRate > 0.0) {
                (lastRunInputTokens / 1_000_000.0) * inCostRate + (lastRunOutputTokens / 1_000_000.0) * outCostRate
            } else {
                val runTokens = lastRunInputTokens + lastRunOutputTokens
                if (runTokens > 0) (runTokens / 1_000_000.0) * 1.0 else calls * 0.001
            }
            runCatching { AppGraph.autonomy.recordSpend(estSpend, category = "chat") }
        }
        rawStream = ""
        _streamingText.value = ""
        _liveSteps.value = emptyList()
        _liveSearches.value = 0
        // A run from the chat that operated another app brings the chat back, showing the reply.
        val usedDevice = e.deviceUsed && !uiVisible.value
        val shouldReturn = ReturnPolicy.shouldReturn(e.source, usedDevice, e.stayInApp, e.outcome)
        // Finish any open dictation before bringing another activity forward or reading the reply aloud.
        val last = e.overlay.release(if (e.cancelled || shouldReturn) 0 else RESULT_LINGER_MS, runJob)
        if (voice != null) {
            val completed = id != null && !answer.isNullOrBlank() && e.outcome == RunOutcome.FINISHED && runJob.isActive
            VoiceAssistantCenter.finishTurn(completed) {
                if (voice.speakReplies) {
                    guarded("voice reply") { VoiceAssistantCenter.speak(context, answer.orEmpty(), voice) }
                }
            }
        } else if (id != null && answer != null && !e.cancelled && e.source != Source.ROUTINE) {
            guarded("read aloud") {
                if (settings.readAloud.first()) ReadAloud.speak(context, answer, settings.voiceLanguage.first().tag)
            }
        }
        var returned = false
        if (id != null && shouldReturn) {
            val launchedAt = SystemClock.elapsedRealtime()
            guarded("return to chat") {
                MainActivity.open(NexusAIAccessibilityService.instance ?: context, id)
                returned = true
            }
            // Fallback for a launch the system blocked: the chat never resumed after it, so notify.
            if (returned) {
                val text = answer ?: ReturnPolicy.fallbackText(null)
                scope.launch {
                    var waited = 0L
                    for (check in ReturnPolicy.FALLBACK_CHECKS_MS) {
                        delay(check - waited)
                        waited = check
                        if (!ReturnPolicy.needsFallback(launchedAt, MainActivity.lastResumedAt)) return@launch
                    }
                    notifyResult(id, e.runTitle, text, usageLimit)
                }
            }
        }
        // The whole reply, not the overlay's last line: the notification shows its first line and expands.
        val summary = answer ?: last
        if (e.source == Source.ROUTINE) {
            // Routine results always come as a notification that opens the routine's conversation.
            if (summary != null) notifyRoutineResult(id, e.routine, summary, usageLimit)
            guarded("routine result") { e.routine?.onDone?.invoke(if (e.cancelled) null else answer) }
        } else if (summary != null && !returned && !uiVisible.value && !(e.cancelled && !e.serviceLost)) {
            // Not after the user's own Stop: they know, and a "Stopped" notification is noise.
            notifyResult(id, e.runTitle, summary, usageLimit)
        }
    }

    /** A run on the plan went through, so the limit isn't in the way: automatic requests may go again ([PlanPause]). */
    private suspend fun liftPlanPause() {
        guarded("plan pause") { if (settings.authMode.first() == AuthMode.CHATGPT) settings.setPlanPausedUntil(0) }
    }

    /** Results cards without their own sources show the reply's citations. */
    private fun withSources(cards: List<CardSpec>, cited: List<SourceLink>): List<CardSpec> {
        if (cited.isEmpty()) return cards
        return cards.map { if (it is ResultsCard && it.sources.isEmpty()) it.copy(sources = cited) else it }
    }

    /**
     * The one ChatGPT sign-in of the process: runs, suggestions, proactive checks and widget briefs all refresh
     * through it, so a rotated refresh token is never spent twice.
     */
    private val planAuth by lazy {
        com.nexusai.auth.PlanAuth(com.nexusai.auth.SettingsPlanStore(settings), com.nexusai.auth.PlanTokenClient(http), usageLimitHit = {
            settings.setPlanPausedUntil(PlanPause.until(System.currentTimeMillis()))
        })
    }

    /** The provider and sign-in the settings choose, or null when it has nothing configured (signed out, no key). */
    internal suspend fun resolveBackend(): ModelBackend? = settings.chosenBackend(planAuth)

    /** Whether automatic requests stay off the server for now, after the plan's usage limit. */
    internal suspend fun planPaused(): Boolean =
        PlanPause.holds(settings.authMode.first() == AuthMode.CHATGPT, settings.planPausedUntil.first(), System.currentTimeMillis())

    /** [resolveBackend] for what nobody asked for just now (side-button suggestions, briefs, proactive checks): also null during [planPaused]. */
    internal suspend fun automaticBackend(): ModelBackend? = if (planPaused()) null else resolveBackend()

    /** Ends collection when the device is needed but the accessibility service is off. */
    /** The run's user-facing failure texts, in the app language at the start of the run. */
    private class RunMessages(
        val serviceLost: String = SERVICE_LOST,
        val noService: String = NO_SERVICE,
        val notSignedIn: String = NOT_SIGNED_IN,
        val cancelled: String = CANCELLED,
        val error: String = ERROR,
    )

    private class NoServiceException : CancellationException("accessibility service not connected")

    private inline fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e(TAG, "cleanup step failed: $what", e)
        }
    }

    private fun toast(message: String) {
        mainHandler.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    private fun routineTitle(routine: RoutineRun?): String? = routine?.let { tr("Routine · ${it.title}", "루틴 · ${it.title}", "Rotina · ${it.title}") }

    /** make_routine: place names from memories or a geocode; Play services decides whether places work at all. */
    private fun routineAccess(): RoutineAccess {
        val system = RoutineSystem.get(context)
        return RoutineAccess(
            places = AndroidPhone.geocoder(http),
            memories = memories,
            permissionFor = { system.missingPermission(it) },
            placesSupported = system.geofences.available(),
        )
    }

    /**
     * The running-task notification while the app is not in front: the latest progress line (the overlay's), the
     * step count and Stop. Throttled ([UpdateThrottle]): never for a quick answer, at most once per
     * [PROGRESS_EVERY_MS], and taken away while the app is in front; the run's end cancels it.
     */
    private fun watchProgress(conversationId: Long, title: String): Job = scope.launch {
        val throttle = UpdateThrottle(SystemClock.elapsedRealtime(), PROGRESS_FIRST_MS, PROGRESS_EVERY_MS)
        val startedAt = System.currentTimeMillis()
        val writing = _streamingText.map { it.isNotEmpty() }.distinctUntilChanged()
        combine(_liveSteps, writing, uiVisible) { steps, typing, visible ->
            if (visible) {
                null
            } else {
                val line = steps.lastOrNull()?.text ?: if (typing) tr("Writing the answer…", "답을 쓰는 중…") else tr("Thinking…", "생각하는 중…")
                ProgressLine(line, steps.size)
            }
        }.collectLatest { line ->
            try {
                if (line == null) {
                    Notifier.cancelProgress(context)
                    throttle.cleared()
                    return@collectLatest
                }
                val wait = throttle.waitFor(line, SystemClock.elapsedRealtime()) ?: return@collectLatest
                delay(wait)
                if (Notifier.progress(context, conversationId, title, line.text, line.steps, startedAt)) {
                    throttle.posted(line, SystemClock.elapsedRealtime())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "progress notification failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private data class ProgressLine(val text: String, val steps: Int)

    // Kept out of run(): that method is at the size where more code trips D8 (see RunMessages).

    /** Stops the running-task notification's updates, then takes it away. */
    private suspend fun endProgress(progress: Job?) {
        progress?.cancelAndJoin()
        guarded("progress notification") { Notifier.cancelProgress(context) }
    }

    private fun notifyResult(conversationId: Long?, title: String?, answer: String, usageLimit: Boolean) {
        guarded("notify") { Notifier.result(context, conversationId, title, answer, quietNow(), planUsageLimit = usageLimit) }
    }

    /** A routine's result has its own id per routine, so it never replaces an ordinary result (or another routine's). */
    private fun notifyRoutineResult(conversationId: Long?, routine: RoutineRun?, answer: String, usageLimit: Boolean) {
        guarded("notify") {
            Notifier.result(
                context, conversationId, routineTitle(routine), answer, quietNow(),
                Notifier.TAG_ROUTINE_RESULT, routine?.routineId?.toInt() ?: conversationId?.toInt() ?: 0,
                planUsageLimit = usageLimit,
            )
        }
    }

    private companion object {
        const val TAG = "NexusAI"
        const val PROGRESS_FIRST_MS = 2_500L
        const val PROGRESS_EVERY_MS = 1_000L
        const val RESULT_LINGER_MS = 2000L
        const val TITLE_CHARS = 30
        const val TIPS_PER_APP = 3
        val SERVICE_LOST: String get() = tr("Accessibility service was turned off", "접근성 서비스가 꺼졌어요")
        val NO_SERVICE: String get() = tr("Please turn on the accessibility service", "접근성 서비스를 켜주세요")
        val NOT_SIGNED_IN: String get() = tr("Sign in or add an API key in Settings", "설정에서 로그인하거나 API 키를 넣어 주세요")
        val CANCELLED: String get() = tr("Stopped", "중단됨")
        val ERROR: String get() = tr("Something went wrong", "오류가 발생했어요")
    }
}

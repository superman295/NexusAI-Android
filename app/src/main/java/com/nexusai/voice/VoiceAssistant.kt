package com.nexusai.voice

import android.content.Context
import android.content.Intent
import android.app.ActivityManager
import android.os.Build
import android.os.StatFs
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.nexusai.app.AppGraph
import com.nexusai.app.ReadAloud
import com.nexusai.app.SpeechVoice
import com.nexusai.app.Source
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale


/** Case/punctuation-insensitive wake phrase comparison used by the foreground wake service. */
internal fun wakePhraseMatches(text: String, phrase: String, locale: Locale = Locale.getDefault()): Boolean {
    fun norm(s: String) = s.lowercase(locale).replace(Regex("""[^\p{L}\p{N} ]"""), "").replace(Regex("""\s+"""), " ").trim()
    val wake = norm(phrase)
    return wake.isNotEmpty() && norm(text).contains(wake)
}

/** Personality and Android voice defaults for each profile. */
enum class VoicePersona(
    val label: String,
    val ptLabel: String,
    val pitch: Float,
    val rate: Float,
    val preview: String,
    val style: String,
) {
    JARVIS(
        "JARVIS", "JARVIS", 0.92f, 0.96f,
        "Claro, senhor. Os sistemas do NEXUS estão online. Em que posso ajudar?",
        "Dirija-se ao usuário como Senhor. Mantenha a compostura, seja formal, extremamente educado e prestativo. Use humor seco e ironia britânica com sutileza, preservando o português brasileiro. Dê a resposta em uma ou duas frases diretas. Se o pedido exigir detalhes, acrescente apenas o necessário.",
    ),
    NOVA(
        "NOVA", "NOVA", 1.02f, 1.02f,
        "Oi, eu sou a Nova. Tudo pronto por aqui. Como posso ajudar você?",
        "Acolhedora, expressiva e direta, com uma cadência leve de conversa.",
    ),
    ATLAS(
        "ATLAS", "ATLAS", 0.86f, 0.94f,
        "Atlas operacional. O NEXUS está pronto para a próxima tarefa.",
        "Firme, objetivo e profissional. Comece pelo resultado e organize os detalhes em seguida.",
    ),
}

enum class VoiceRecognitionPreference(val ptLabel: String) {
    AUTO("Automático"), ON_DEVICE("No aparelho"), INSTALLED_SERVICE("Serviço instalado")
}

enum class VoiceConversationMode(val label: String, val ptLabel: String, val instruction: String) {
    CONVENTIONAL("Voice", "Voz convencional", "Converse de forma direta e use ferramentas quando a tarefa pedir."),
    LIVE("Voice Live", "Voice Live", "Mantenha turnos curtos. Faça perguntas breves quando precisar de contexto."),
    AGENT("Agent Voice", "Agent Voice", "Execute o pedido com as ferramentas autorizadas e fale sobre o progresso em linguagem simples."),
    ASSISTANT("Personal Assistant", "Assistente pessoal", "Considere a memória e os compromissos do usuário dentro das permissões existentes."),
}

data class VoiceAssistantConfig(
    val persona: VoicePersona = VoicePersona.JARVIS,
    val mode: VoiceConversationMode = VoiceConversationMode.CONVENTIONAL,
    val continuous: Boolean = false,
    val speakReplies: Boolean = true,
    val proactiveSpeech: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val wakePhrase: String = "Olá, Nexus",
    val customPitch: Float? = null,
    val customRate: Float? = null,
    val customEnabled: Boolean = false,
    val customName: String = "",
    val customPersonality: String = "",
    val voiceNames: Map<VoicePersona, String> = emptyMap(),
    val recognitionPreference: VoiceRecognitionPreference = VoiceRecognitionPreference.AUTO,
    val jarvisCloudSpeech: Boolean = false,
) {
    fun usesElevenLabs(): Boolean = persona == VoicePersona.JARVIS && jarvisCloudSpeech

    fun effectiveStyle(): String = if (customEnabled && customPersonality.isNotBlank()) customPersonality.take(500) else persona.style
    fun effectiveLabel(): String = if (customEnabled && customName.isNotBlank()) customName.take(24) else persona.label

    fun speechVoice(): SpeechVoice = SpeechVoice(
        pitch = customPitch ?: persona.pitch,
        rate = customRate ?: persona.rate,
        preferMale = persona != VoicePersona.NOVA,
        name = voiceNames[persona],
    )

    fun voiceInstructions(): String = buildString {
        append("\n\n# Conversa por voz\n")
        append("Responda em português do Brasil (pt-BR), com vocabulário natural e pronúncia brasileira. ")
        append("Escreva para ser ouvido: use frases curtas, pontuação natural e a resposta direta antes dos detalhes. ")
        append("Use texto simples, sem títulos Markdown, tabelas, blocos de código ou listas complexas. Preserve o nível de raciocínio e a precisão. ")
        append(mode.instruction)
        append("\nEstilo de conversa: ")
        append(effectiveStyle())
    }
}

enum class VoiceAssistantPhase { IDLE, LISTENING, THINKING, EXECUTING, SPEAKING, ERROR }

data class VoiceAssistantUiState(
    val phase: VoiceAssistantPhase = VoiceAssistantPhase.IDLE,
    val heard: String = "",
    val status: String = "",
    val lastCommand: String = "",
)



/** Resolves the user's recognition privacy/latency preference to a real installed engine; null means automatic fallback. */
internal fun preferredVoiceEngine(context: Context, preference: VoiceRecognitionPreference): VoiceEngine? {
    val detected = VoiceRecognizer.detectEngine(context)
    return when (preference) {
        VoiceRecognitionPreference.AUTO -> null
        VoiceRecognitionPreference.ON_DEVICE -> {
            val available = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
            if (available) VoiceEngine.OnDevice else detected
        }
        VoiceRecognitionPreference.INSTALLED_SERVICE -> if (detected is VoiceEngine.Service) detected else null
    }
}

/** Real device voice-capability summary used by the voice console; no simulated capability is claimed. */
internal fun voiceDeviceSummary(context: Context): String {
    val am = context.getSystemService(ActivityManager::class.java)
    val info = ActivityManager.MemoryInfo()
    am?.getMemoryInfo(info)
    val ramGb = if (info.totalMem > 0) "%.1f GB RAM".format(info.totalMem / 1_000_000_000.0) else "RAM unknown"
    val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown ABI"
    val freeGb = runCatching { "%.1f GB free".format(StatFs(context.filesDir.absolutePath).availableBytes / 1_000_000_000.0) }.getOrDefault("storage unknown")
    val onDevice = runCatching { VoiceRecognizer.detectEngine(context) }.getOrNull()?.javaClass?.simpleName ?: "recognizer unknown"
    return "$ramGb · $abi · $freeGb · recognizer $onDevice"
}

/** Central voice orchestration shared by the cinematic voice screen, proactive announcements and wake-word service. */
object VoiceAssistantCenter {
    private const val PREFS = "voice_assistant"
    private val elevenLabs by lazy { ElevenLabsTts(AppGraph.http) }
    private val _config = MutableStateFlow(VoiceAssistantConfig())
    val config: StateFlow<VoiceAssistantConfig> = _config.asStateFlow()
    private val _uiState = MutableStateFlow(VoiceAssistantUiState())
    private val _completedTurns = MutableStateFlow(0L)
    val completedTurns = _completedTurns.asStateFlow()
    @Volatile private var voiceConversationId: Long? = null
    val uiState: StateFlow<VoiceAssistantUiState> = _uiState.asStateFlow()

    @Volatile private var loaded = false

    @Synchronized
    fun init(context: Context) {
        if (loaded) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val persona = runCatching { VoicePersona.valueOf(p.getString("persona", VoicePersona.JARVIS.name)!!) }.getOrDefault(VoicePersona.JARVIS)
        val mode = runCatching { VoiceConversationMode.valueOf(p.getString("mode", VoiceConversationMode.CONVENTIONAL.name)!!) }.getOrDefault(VoiceConversationMode.CONVENTIONAL)
        _config.value = VoiceAssistantConfig(
            persona = persona,
            mode = mode,
            continuous = p.getBoolean("continuous", false),
            speakReplies = p.getBoolean("speakReplies", true),
            proactiveSpeech = p.getBoolean("proactiveSpeech", false),
            wakeWordEnabled = p.getBoolean("wakeWordEnabled", false),
            wakePhrase = p.getString("wakePhrase", "Olá, Nexus") ?: "Olá, Nexus",
            customPitch = p.getFloat("customPitch", -1f).takeIf { it > 0f },
            customRate = p.getFloat("customRate", -1f).takeIf { it > 0f },
            customEnabled = p.getBoolean("customEnabled", false),
            customName = p.getString("customName", "") ?: "",
            customPersonality = p.getString("customPersonality", "") ?: "",
            voiceNames = VoicePersona.entries.mapNotNull { profile ->
                p.getString("androidVoice.${profile.name}", null)?.let { profile to it }
            }.toMap(),
            jarvisCloudSpeech = p.getBoolean("jarvisCloudSpeech", false),
            recognitionPreference = runCatching { VoiceRecognitionPreference.valueOf(p.getString("recognitionPreference", VoiceRecognitionPreference.AUTO.name)!!) }.getOrDefault(VoiceRecognitionPreference.AUTO),
        )
        loaded = true
    }

    @Synchronized
    fun update(context: Context, transform: (VoiceAssistantConfig) -> VoiceAssistantConfig) {
        init(context)
        val raw = transform(_config.value)
        val next = raw.copy(wakePhrase = raw.wakePhrase.trim().ifBlank { "Olá, Nexus" }.take(40))
        _config.value = next
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit()
            .putString("persona", next.persona.name)
            .putString("mode", next.mode.name)
            .putBoolean("continuous", next.continuous)
            .putBoolean("speakReplies", next.speakReplies)
            .putBoolean("proactiveSpeech", next.proactiveSpeech)
            .putBoolean("wakeWordEnabled", next.wakeWordEnabled)
            .putString("wakePhrase", next.wakePhrase)
            .putFloat("customPitch", next.customPitch ?: -1f)
            .putFloat("customRate", next.customRate ?: -1f)
            .putBoolean("customEnabled", next.customEnabled)
            .putString("customName", next.customName.take(24))
            .putString("customPersonality", next.customPersonality.take(500))
            .putString("recognitionPreference", next.recognitionPreference.name)
            .putBoolean("jarvisCloudSpeech", next.jarvisCloudSpeech)
            .apply {
                VoicePersona.entries.forEach { profile -> putString("androidVoice.${profile.name}", next.voiceNames[profile]) }
            }
            .apply()
    }

    @Synchronized
    fun phase(phase: VoiceAssistantPhase, heard: String = _uiState.value.heard, status: String = _uiState.value.status) {
        _uiState.value = _uiState.value.copy(phase = phase, heard = heard, status = status)
    }


    /** Starts a spoken command in the normal single-agent runner. */
    @Synchronized
    fun submitSpeech(text: String): Boolean {
        val clean = text.trim()
        if (clean.isBlank() || _uiState.value.phase == VoiceAssistantPhase.THINKING) return false
        _uiState.value = VoiceAssistantUiState(VoiceAssistantPhase.THINKING, clean, "", clean)
        val started = AppGraph.runner.send(
            voiceConversationId, clean, Source.APP, voice = _config.value,
            onConversation = { voiceConversationId = it },
        )
        if (!started) phase(VoiceAssistantPhase.ERROR, status = "O NEXUS está ocupado ou indisponível.")
        return started
    }

    @Synchronized
    internal fun finishTurn(completed: Boolean, speakReply: () -> Unit = {}) {
        if (_uiState.value.phase != VoiceAssistantPhase.THINKING) return
        if (completed) {
            speakReply()
            phase(VoiceAssistantPhase.IDLE)
            _completedTurns.update { it + 1 }
        } else {
            phase(VoiceAssistantPhase.ERROR, status = "Não foi possível concluir a conversa por voz.")
        }
    }

    fun speak(context: Context, text: String, config: VoiceAssistantConfig) {
        val profile = config.speechVoice()
        if (config.usesElevenLabs() && _config.value.jarvisCloudSpeech) {
            ReadAloud.speakRemote(context.applicationContext, text, profile) { spoken, output ->
                val credentials = ElevenLabsVoice.decode(AppGraph.settings.readSecret(ElevenLabsVoice.SECRET))
                    ?: throw ElevenLabsError("Configure a chave e o VOICE_ID da ElevenLabs.")
                elevenLabs.synthesize(credentials, spoken, profile.rate, output)
            }
        } else {
            ReadAloud.speak(context, text, profile = profile)
        }
    }

    fun announce(context: Context, text: String) {
        init(context)
        val config = _config.value
        if (config.proactiveSpeech && text.isNotBlank()) speak(context, text.take(700), config)
    }

    fun preview(context: Context, persona: VoicePersona) {
        init(context)
        speak(context, persona.preview, _config.value.copy(persona = persona))
    }

    fun setWakeWord(context: Context, enabled: Boolean) {
        update(context) { it.copy(wakeWordEnabled = enabled) }
        val intent = Intent(context, WakeWordService::class.java).setAction(if (enabled) WakeWordService.ACTION_START else WakeWordService.ACTION_STOP)
        if (enabled) {
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: RuntimeException) {
                update(context) { it.copy(wakeWordEnabled = false) }
            }
        } else context.stopService(intent)
    }
}

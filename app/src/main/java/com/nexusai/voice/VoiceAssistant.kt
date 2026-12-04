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
import com.nexusai.app.Source
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale


/** Case/punctuation-insensitive wake phrase comparison used by the foreground wake service. */
internal fun wakePhraseMatches(text: String, phrase: String, locale: Locale = Locale.getDefault()): Boolean {
    fun norm(s: String) = s.lowercase(locale).replace(Regex("""[^\p{L}\p{N} ]"""), "").replace(Regex("""\s+"""), " ").trim()
    val wake = norm(phrase)
    return wake.isNotEmpty() && norm(text).contains(wake)
}

/** Voice/personality presets. They tune a real installed Android TTS voice; quality depends on the device's TTS engine. */
enum class VoicePersona(
    val label: String,
    val ptLabel: String,
    val pitch: Float,
    val rate: Float,
    val localeTag: String,
    val style: String,
) {
    JARVIS(
        "JARVIS", "JARVIS", 0.86f, 0.94f, "en-GB",
        "an elegant, calm, precise British butler-like personal assistant; subtle wit; never imitate a copyrighted actor's exact voice",
    ),
    NOVA(
        "NOVA", "NOVA", 1.12f, 1.02f, "pt-BR",
        "a natural, warm, expressive and highly intelligent modern assistant",
    ),
    ATLAS(
        "ATLAS", "ATLAS", 0.72f, 0.9f, "pt-BR",
        "a deep, firm, strategic and objective professional assistant for programming and complex projects",
    ),
}

enum class VoiceRecognitionPreference(val ptLabel: String) {
    AUTO("Automático"), ON_DEVICE("No aparelho"), INSTALLED_SERVICE("Serviço instalado")
}

enum class VoiceConversationMode(val label: String, val ptLabel: String) {
    CONVENTIONAL("Voice", "Voz convencional"),
    LIVE("Voice Live", "Voice Live"),
    AGENT("Agent Voice", "Agent Voice"),
    ASSISTANT("Personal Assistant", "Assistente pessoal"),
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
    val recognitionPreference: VoiceRecognitionPreference = VoiceRecognitionPreference.AUTO,
) {
    fun effectiveStyle(): String = if (customEnabled && customPersonality.isNotBlank()) customPersonality.take(500) else persona.style
    fun effectiveLabel(): String = if (customEnabled && customName.isNotBlank()) customName.take(24) else persona.label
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
    private val _config = MutableStateFlow(VoiceAssistantConfig())
    val config: StateFlow<VoiceAssistantConfig> = _config.asStateFlow()
    private val _uiState = MutableStateFlow(VoiceAssistantUiState())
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
            recognitionPreference = runCatching { VoiceRecognitionPreference.valueOf(p.getString("recognitionPreference", VoiceRecognitionPreference.AUTO.name)!!) }.getOrDefault(VoiceRecognitionPreference.AUTO),
        )
        loaded = true
        applyVoice(_config.value)
    }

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
            .apply()
        applyVoice(next)
    }

    private fun applyVoice(config: VoiceAssistantConfig) {
        ReadAloud.configureVoice(
            pitch = config.customPitch ?: config.persona.pitch,
            rate = config.customRate ?: config.persona.rate,
            locale = Locale.forLanguageTag(config.persona.localeTag),
            preferMale = config.persona != VoicePersona.NOVA,
        )
    }

    fun phase(phase: VoiceAssistantPhase, heard: String = _uiState.value.heard, status: String = _uiState.value.status) {
        _uiState.value = _uiState.value.copy(phase = phase, heard = heard, status = status)
    }


    private fun modeInstruction(mode: VoiceConversationMode): String = when (mode) {
        VoiceConversationMode.CONVENTIONAL -> "Answer as a focused voice conversation; avoid unnecessary tool use."
        VoiceConversationMode.LIVE -> "Optimize for a fluid live conversation: short spoken turns, ask concise follow-up questions when needed, and do not produce long monologues unless asked."
        VoiceConversationMode.AGENT -> "You may use the normal authorized NEXUS tools when the spoken request needs work; briefly report progress in speech-friendly language while keeping the main agent responsible."
        VoiceConversationMode.ASSISTANT -> "Act as the user's persistent personal assistant within existing permissions: consider memory, monitoring, objectives and authorized automations, but ask before sensitive or new actions."
    }

    /** Starts the user's spoken command in the normal single-agent runner. Voice never lowers reasoning or switches provider/model. */
    fun submitSpeech(text: String): Boolean {
        val clean = text.trim()
        if (clean.isBlank()) return false
        val c = _config.value
        val prompt = buildString {
            append("[Voice interaction: the user spoke this request. Respond naturally in the user's language, concise enough to be spoken first; put long details after the short spoken summary. Persona style: ")
            append(c.effectiveStyle())
            append(". Mode: ")
            append(c.mode.name)
            append(". ")
            append(modeInstruction(c.mode))
            append(" Do not reduce reasoning quality because voice is active.]\n\n")
            append(clean)
        }
        _uiState.value = VoiceAssistantUiState(VoiceAssistantPhase.THINKING, clean, "sending to NEXUS agent", clean)
        val started = AppGraph.runner.send(voiceConversationId, prompt, Source.APP, onConversation = { voiceConversationId = it })
        if (!started) {
            _uiState.value = VoiceAssistantUiState(VoiceAssistantPhase.ERROR, clean, "agent busy or blocked", clean)
        }
        return started
    }

    fun announce(context: Context, text: String) {
        init(context)
        val c = _config.value
        if (!c.proactiveSpeech || text.isBlank()) return
        ReadAloud.speak(context, text.take(700), c.persona.localeTag)
    }

    fun preview(context: Context, persona: VoicePersona) {
        init(context)
        val c = _config.value.copy(persona = persona)
        applyVoice(c)
        val sample = when (persona) {
            VoicePersona.JARVIS -> "Certainly. NEXUS systems are online and ready to assist."
            VoicePersona.NOVA -> "Olá! Eu sou a NOVA, pronta para ajudar você."
            VoicePersona.ATLAS -> "ATLAS operacional. Projetos, código e produtividade sob controle."
        }
        ReadAloud.speak(context, sample, persona.localeTag)
        applyVoice(c.copy(persona = _config.value.persona))
    }

    fun setWakeWord(context: Context, enabled: Boolean) {
        update(context) { it.copy(wakeWordEnabled = enabled) }
        val intent = Intent(context, WakeWordService::class.java).setAction(if (enabled) WakeWordService.ACTION_START else WakeWordService.ACTION_STOP)
        if (enabled) ContextCompat.startForegroundService(context, intent) else context.stopService(intent)
    }
}

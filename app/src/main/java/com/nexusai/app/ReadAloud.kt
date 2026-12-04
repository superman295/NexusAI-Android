package com.nexusai.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.BreakIterator
import java.util.Locale

internal const val BRAZILIAN_PORTUGUESE_TAG = "pt-BR"
internal val BRAZILIAN_PORTUGUESE: Locale = Locale.forLanguageTag(BRAZILIAN_PORTUGUESE_TAG)

/** Settings belong to a single utterance, including a preview queued while Android starts TTS. */
data class SpeechVoice(
    val pitch: Float,
    val rate: Float,
    val preferMale: Boolean,
    val name: String? = null,
)

/** Reads one reply at a time using Android's text-to-speech engine. */
object ReadAloud {
    private const val TAG = "ReadAloud"

    private data class Request(val text: String, val locale: Locale, val profile: SpeechVoice?)
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Request? = null
    private var reading = 0L
    private var lastChunk: String? = null

    private val _speaking = MutableStateFlow(false)
    val speaking = _speaking.asStateFlow()
    private val _brazilianVoices = MutableStateFlow<List<Voice>?>(null)
    val brazilianVoices = _brazilianVoices.asStateFlow()
    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError = _voiceError.asStateFlow()

    @Synchronized
    fun prepare(context: Context) {
        val engine = tts
        if (engine == null) {
            _brazilianVoices.value = null
            tts = TextToSpeech(context.applicationContext) { status ->
                // A failed constructor can call back before its engine reference has been assigned.
                Handler(Looper.getMainLooper()).post { onInit(status) }
            }
        } else if (ready) {
            refreshVoices(engine)
        }
    }

    /** Without a profile the regular chat reader follows its own language and the system timbre. */
    @Synchronized
    fun speak(context: Context, text: String, language: String? = null, profile: SpeechVoice? = null) {
        val plain = plain(text)
        if (plain.isBlank()) return
        stop()
        val locale = if (profile != null) BRAZILIAN_PORTUGUESE else language?.let(Locale::forLanguageTag) ?: Locale.getDefault()
        val request = Request(plain, locale, profile)
        _speaking.value = true
        val engine = tts
        if (engine != null && ready) {
            say(engine, request)
        } else {
            pending = request
            prepare(context)
        }
    }

    @Synchronized
    fun stop() {
        pending = null
        lastChunk = null
        tts?.takeIf { ready }?.stop()
        _speaking.value = false
        _voiceError.value = null
    }

    @Synchronized
    private fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            Log.w(TAG, "text-to-speech unavailable ($status)")
            engine.shutdown()
            tts = null
            pending = null
            _brazilianVoices.value = emptyList()
            _voiceError.value = "A síntese de voz do Android não está disponível."
            _speaking.value = false
            return
        }
        ready = true
        refreshVoices(engine)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finished(utteranceId)
            override fun onStop(utteranceId: String?, interrupted: Boolean) = finished(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = synthesisFailed(utteranceId)
        })
        val request = pending
        pending = null
        request?.let { say(engine, it) }
    }

    @Synchronized
    private fun finished(utterance: String?) {
        if (lastChunk == null || utterance != lastChunk) return
        lastChunk = null
        _speaking.value = false
    }

    private fun synthesisFailed(utterance: String?) {
        Handler(Looper.getMainLooper()).post {
            synchronized(this) {
                val current = lastChunk ?: return@synchronized
                if (utterance?.substringBeforeLast('-') == current.substringBeforeLast('-')) {
                    stop()
                    _voiceError.value = "Não foi possível reproduzir a voz. Experimente outra voz do Android."
                }
            }
        }
    }

    private fun refreshVoices(engine: TextToSpeech): List<Voice> {
        val voices = engine.voices.orEmpty().filter { voice ->
            voice.locale.language == BRAZILIAN_PORTUGUESE.language &&
                voice.locale.country == BRAZILIAN_PORTUGUESE.country &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty()
        }.sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenByDescending { it.quality }.thenBy { it.name })
        _brazilianVoices.value = voices
        return voices
    }

    private fun selectVoice(engine: TextToSpeech, profile: SpeechVoice): Boolean {
        val voices = refreshVoices(engine)
        val selected = voices.firstOrNull { it.name == profile.name }
        if (selected != null && engine.setVoice(selected) == TextToSpeech.SUCCESS) return true
        val local = voices.filterNot { it.isNetworkConnectionRequired }
            .sortedByDescending { voiceNameMatches(it.name, profile.preferMale) }
        return local.any { it != selected && engine.setVoice(it) == TextToSpeech.SUCCESS }
    }

    private fun say(engine: TextToSpeech, request: Request) {
        val profile = request.profile
        val available = if (profile != null) {
            selectVoice(engine, profile)
        } else {
            engine.setLanguage(request.locale) >= TextToSpeech.LANG_AVAILABLE ||
                engine.setLanguage(Locale.getDefault()) >= TextToSpeech.LANG_AVAILABLE
        }
        if (!available) {
            _speaking.value = false
            if (profile != null) _voiceError.value = "Baixe uma voz Português (Brasil) nas configurações de texto para fala do Android ou selecione uma voz online."
            return
        }
        engine.setPitch(profile?.pitch ?: 1f)
        engine.setSpeechRate(profile?.rate ?: 1f)
        val parts = speechChunks(request.text, TextToSpeech.getMaxSpeechInputLength(), request.locale)
        val id = "nexusai-reply-${++reading}"
        lastChunk = "$id-${parts.lastIndex}"
        for ((i, part) in parts.withIndex()) {
            val utterance = "$id-$i"
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (engine.speak(part, mode, null, utterance) == TextToSpeech.ERROR) {
                synthesisFailed(utterance)
                break
            }
        }
    }

    /** The reply as it should sound: no Markdown marks, links read by their text. */
    fun plain(markdown: String): String =
        markdown
            .replace(Regex("""```[\s\S]*?```"""), " ")
            .replace(Regex("""!?\[([^\]]*)]\((?:[^()]|\([^()]*\))*\)"""), "$1")
            .replace(Regex("""(?m)^\s{0,3}(#{1,6}\s+|>\s?|[-*+]\s+|\d+\.\s+)"""), "")
            .replace(Regex("""[*_`~|]"""), "")
            .replace(Regex("""[ \t]+"""), " ")
            .trim()
}

internal fun voiceNameMatches(name: String, preferMale: Boolean): Boolean {
    val markers = if (preferMale) setOf("male", "masculino", "homem") else setOf("female", "feminino", "mulher")
    return name.lowercase(Locale.ROOT).split(Regex("""[^\p{L}]+""")).any { it in markers }
}

/** At the Android input limit, keep complete sentences or words together whenever possible. */
internal fun speechChunks(text: String, limit: Int, locale: Locale): List<String> {
    if (text.length <= limit) return listOf(text)
    val sentences = BreakIterator.getSentenceInstance(locale).apply { setText(text) }
    return buildList {
        var start = 0
        while (text.length - start > limit) {
            val cap = start + limit
            val sentence = sentences.preceding(cap + 1)
            val word = text.lastIndexOf(' ', cap)
            val end = when {
                sentence > start -> sentence
                word > start -> word
                text[cap].isLowSurrogate() && limit > 1 -> cap - 1
                else -> cap
            }
            add(text.substring(start, end).trim())
            start = end
            while (start < text.length && text[start].isWhitespace()) start++
        }
        if (start < text.length) add(text.substring(start))
    }
}

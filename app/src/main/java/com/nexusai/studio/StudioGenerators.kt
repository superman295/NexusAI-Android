package com.nexusai.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.nexusai.app.BRAZILIAN_PORTUGUESE
import com.nexusai.app.SpeechVoice
import com.nexusai.app.voiceNameMatches
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** Built-in title cards and WAV narration. Local voices are chosen from the same Android catalogue as Voice. */
class StudioGenerators(private val context: Context, private val workspace: StudioWorkspace) {
    suspend fun titleCard(id: String, title: String, subtitle: String): StudioProject {
        require(title.isNotBlank() && title.length <= 90 && subtitle.length <= 125) { "Título de até 90 e subtítulo de até 125 caracteres." }
        val format = workspace.get(id).timeline.format
        return asset(id, "Cartao.png") { output -> withContext(Dispatchers.Default) {
            val width = format.width
            val height = format.height
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                val bg = Paint().apply {
                    shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
                        Color.rgb(10, 18, 34), Color.rgb(38, 70, 87), Shader.TileMode.CLAMP)
                }
                canvas.drawPaint(bg)
                val margin = width * .1f
                val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(77, 226, 224) }
                canvas.drawRect(margin, height * .30f, margin + width * .12f, height * .307f, accent)
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    color = Color.WHITE
                    textSize = minOf(width * .083f, height * .12f)
                }
                val titleBaseline = height * .38f
                val end = drawWrapped(canvas, title, titlePaint, margin, titleBaseline, width - 2 * margin)
                if (subtitle.isNotBlank()) {
                    val secondary = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.rgb(205, 234, 237)
                        textSize = minOf(width * .042f, height * .064f)
                    }
                    drawWrapped(canvas, subtitle, secondary, margin, end + secondary.textSize, width - 2 * margin)
                }
                check(output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }) { "Não foi possível criar a imagem." }
            } finally {
                bitmap.recycle()
            }
        } }
    }

    suspend fun narration(id: String, text: String, voice: SpeechVoice): StudioProject {
        require(text.isNotBlank() && text.length <= TextToSpeech.getMaxSpeechInputLength()) {
            "Informe um trecho de narração dentro do limite do Android."
        }
        return asset(id, "Narracao.wav") { output ->
            withContext(Dispatchers.Main) {
                val initialized = CompletableDeferred<Int>()
                val engine = TextToSpeech(context) { initialized.complete(it) }
                try {
                    check(withTimeoutOrNull(10_000) { initialized.await() } == TextToSpeech.SUCCESS) {
                        "O sintetizador de voz do Android está indisponível."
                    }
                    val candidates = engine.voices.orEmpty().filter {
                        it.locale.language == BRAZILIAN_PORTUGUESE.language &&
                            it.locale.country == BRAZILIAN_PORTUGUESE.country &&
                            !it.isNetworkConnectionRequired &&
                            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                    }
                    val chosen = candidates.firstOrNull { it.name == voice.name } ?: candidates.sortedWith(
                        compareByDescending<android.speech.tts.Voice> { voiceNameMatches(it.name, voice.preferMale) }
                            .thenByDescending { it.quality }.thenBy { it.name },
                    ).firstOrNull()
                    check(chosen != null && engine.setVoice(chosen) == TextToSpeech.SUCCESS) {
                        "Baixe uma voz local em português do Brasil nas configurações de texto para voz do Android."
                    }
                    engine.setPitch(voice.pitch)
                    engine.setSpeechRate(voice.rate)
                    val ready = CompletableDeferred<Boolean>()
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) { ready.complete(true) }
                        @Deprecated("Android callback")
                        override fun onError(utteranceId: String?) { ready.complete(false) }
                        override fun onError(utteranceId: String?, errorCode: Int) { ready.complete(false) }
                    })
                    check(engine.synthesizeToFile(text, null, output, "studio-narration") == TextToSpeech.SUCCESS &&
                        withTimeoutOrNull(120_000) { ready.await() } == true && output.length() > 44) {
                        "O mecanismo Android não conseguiu gerar a narração."
                    }
                } finally {
                    engine.stop()
                    engine.shutdown()
                }
            }
        }
    }

    private suspend fun asset(id: String, name: String, create: suspend (File) -> Unit): StudioProject =
        withContext(Dispatchers.IO) {
            workspace.get(id)
            val temporary = File.createTempFile("studio-", ".tmp", context.cacheDir)
            try {
                create(temporary)
                workspace.importMedia(id, name) { temporary.inputStream() }
            } finally {
                temporary.delete()
            }
        }

    private fun drawWrapped(
        canvas: Canvas, value: String, paint: Paint, x: Float, baseline: Float, width: Float,
    ): Float {
        var rest = value.trim().replace(Regex("""\s+"""), " ")
        var y = baseline
        while (rest.isNotEmpty()) {
            val fit = paint.breakText(rest, true, width, null).coerceAtLeast(1)
            val wordEnd = if (fit < rest.length) rest.lastIndexOf(' ', fit) else -1
            val end = if (wordEnd > 0) wordEnd else fit
            canvas.drawText(rest, 0, end, x, y, paint)
            rest = rest.substring(end).trimStart()
            y += paint.fontSpacing
        }
        return y
    }
}

package com.nexusai.voice

import com.nexusai.mcp.callCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.sink
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class ElevenLabsVoice private constructor(val voiceId: String, val apiKey: String) {
    fun encode(): String = buildJsonObject {
        put("VOICE_ID", voiceId)
        put("ELEVENLABS_API_KEY", apiKey)
    }.toString()

    companion object {
        const val SECRET = "jarvis_elevenlabs"
        const val MAX_ENV_BYTES = 4_096L
        private val voiceIdPattern = Regex("[a-zA-Z0-9_-]{1,128}")
        private val apiKeyPattern = Regex("[!-~]{8,512}")

        fun create(voiceId: String, apiKey: String): ElevenLabsVoice {
            val id = voiceId.trim()
            val key = apiKey.trim()
            require(voiceIdPattern.matches(id)) { "Informe um VOICE_ID válido da ElevenLabs." }
            require(apiKeyPattern.matches(key)) { "Informe uma chave da ElevenLabs válida." }
            return ElevenLabsVoice(id, key)
        }

        fun fromEnv(text: String): ElevenLabsVoice {
            val values = mutableMapOf<String, String>()
            for (line in text.lineSequence()) {
                val entry = line.trim().removePrefix("\uFEFF").removePrefix("export ")
                val name = entry.substringBefore('=').trim()
                if (name != "VOICE_ID" && name != "ELEVENLABS_API_KEY") continue
                val value = entry.substringAfter('=', "").substringBefore(" #").trim()
                    .removeSurrounding("\"").removeSurrounding("'")
                require(values.put(name, value) == null) { "Remova variáveis duplicadas do arquivo .env." }
            }
            return create(values["VOICE_ID"].orEmpty(), values["ELEVENLABS_API_KEY"].orEmpty())
        }

        fun decode(encoded: String?): ElevenLabsVoice? = runCatching {
            val fields = encoded?.let(Json::parseToJsonElement) as? JsonObject ?: return null
            create((fields["VOICE_ID"] as? JsonPrimitive)?.content.orEmpty(),
                (fields["ELEVENLABS_API_KEY"] as? JsonPrimitive)?.content.orEmpty())
        }.getOrNull()
    }
}

internal class ElevenLabsTts(
    client: OkHttpClient,
    private val baseUrl: HttpUrl = "https://api.elevenlabs.io/".toHttpUrl(),
) {
    private val http = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    suspend fun synthesize(voice: ElevenLabsVoice, text: String, rate: Float, output: File) {
        require(text.isNotBlank() && text.length <= MAX_TEXT) { "Resposta longa demais para a voz ElevenLabs." }
        val url = baseUrl.newBuilder().addPathSegments("v1/text-to-speech").addPathSegment(voice.voiceId)
            .addQueryParameter("output_format", "mp3_44100_128").build()
        val body = buildJsonObject {
            put("text", text)
            put("model_id", "eleven_flash_v2_5")
            put("language_code", "pt")
            put("voice_settings", buildJsonObject {
                put("stability", 0.47)
                put("similarity_boost", 0.82)
                put("speed", rate.coerceIn(0.7f, 1.2f))
                put("use_speaker_boost", true)
            })
        }
        val request = Request.Builder().url(url)
            .header("xi-api-key", voice.apiKey)
            .header("Accept", "audio/mpeg")
            .post(body.toString().toRequestBody("application/json".toMediaType())).build()
        try {
            http.callCancellable(request) { response, _ ->
                if (!response.isSuccessful) throw ElevenLabsError(when (response.code) {
                    401, 403 -> "A ElevenLabs recusou a chave ou o acesso à voz."
                    404 -> "A ElevenLabs não encontrou o VOICE_ID configurado."
                    429 -> "A ElevenLabs atingiu o limite de chamadas ou créditos."
                    402 -> "Confira os créditos da sua conta ElevenLabs."
                    else -> "A ElevenLabs falhou (HTTP ${response.code})."
                })
                val audio = response.body
                if (audio.contentType()?.type != "audio") throw ElevenLabsError("A ElevenLabs retornou um formato de áudio inválido.")
                val input = audio.source()
                if (!input.request(1) || input.request(MAX_AUDIO_BYTES + 1)) {
                    throw ElevenLabsError("A ElevenLabs retornou áudio vazio ou acima do limite.")
                }
                output.sink().use { it.write(input.buffer, input.buffer.size) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ElevenLabsError) {
            throw e
        } catch (_: IOException) {
            throw ElevenLabsError("Não foi possível conectar à ElevenLabs.")
        }
    }

    companion object {
        private const val MAX_TEXT = 4_000
        private const val MAX_AUDIO_BYTES = 8L * 1024 * 1024
    }
}

internal class ElevenLabsError(message: String) : IOException(message)

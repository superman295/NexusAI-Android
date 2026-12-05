package com.nexusai.voice

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

class ElevenLabsTtsTest {
    @get:Rule val files = TemporaryFolder()
    private val credentials = ElevenLabsVoice.create("jarvis-test-voice", "test-key-not-secret")

    @Test fun importsOnlyTheTwoRequiredValuesAndRejectsDuplicateEntries() {
        val config = ElevenLabsVoice.fromEnv("""
            # Comment
            UNUSED=ignored
            export VOICE_ID = 'jarvis-test-voice'
            ELEVENLABS_API_KEY="test-key-not-secret" # comment
        """.trimIndent())
        assertEquals(credentials.voiceId, config.voiceId)
        assertEquals(credentials.apiKey, ElevenLabsVoice.decode(config.encode())?.apiKey)
        assertFalse(config.toString().contains(config.apiKey))
        assertNull(ElevenLabsVoice.decode("not valid JSON"))
        assertThrows(IllegalArgumentException::class.java) {
            ElevenLabsVoice.fromEnv("VOICE_ID=one\nVOICE_ID=two\nELEVENLABS_API_KEY=test-key-not-secret")
        }
    }

    @Test fun sendsTheConfiguredVoiceAndPortugueseSettingsAndWritesAudio() = runBlocking {
        MockWebServer().use { server ->
            val bytes = byteArrayOf(0x49, 0x44, 0x33, 0, 1)
            server.enqueue(MockResponse().setHeader("Content-Type", "audio/mpeg").setBody(Buffer().write(bytes)))
            val output = files.newFile()
            ElevenLabsTts(OkHttpClient(), server.url("/")).synthesize(credentials, "Tudo pronto, Senhor.", .96f, output)
            val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
            assertEquals("POST", request.method)
            assertEquals("/v1/text-to-speech/jarvis-test-voice?output_format=mp3_44100_128", request.path)
            assertEquals(credentials.apiKey, request.getHeader("xi-api-key"))
            val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
            assertEquals("pt", body.getValue("language_code").jsonPrimitive.content)
            assertEquals("eleven_flash_v2_5", body.getValue("model_id").jsonPrimitive.content)
            assertEquals("Tudo pronto, Senhor.", body.getValue("text").jsonPrimitive.content)
            assertArrayEquals(bytes, output.readBytes())
        }
    }

    @Test fun rejectsRedirectsAndKeepsTheServerErrorOutOfUserMessages() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(307).setHeader("Location", server.url("/elsewhere")))
            server.enqueue(MockResponse().setResponseCode(401).setBody("server reflected ${credentials.apiKey}"))
            val synth = ElevenLabsTts(OkHttpClient(), server.url("/"))
            val output = files.newFile()
            val redirect = runCatching { synth.synthesize(credentials, "Senhor.", 1f, output) }.exceptionOrNull()
            assertTrue(redirect?.message.orEmpty().contains("307"))
            val unauthorized = runCatching { synth.synthesize(credentials, "Senhor.", 1f, output) }.exceptionOrNull()
            assertTrue(unauthorized is ElevenLabsError)
            assertFalse(unauthorized?.message.orEmpty().contains(credentials.apiKey))
            assertEquals(2, server.requestCount)
            assertEquals(0L, output.length())
        }
    }

    @Test fun cancelsAnOutstandingNetworkRequest() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeadersDelay(3, TimeUnit.SECONDS))
            val output = files.newFile()
            val result = withTimeoutOrNull(200) {
                ElevenLabsTts(OkHttpClient(), server.url("/")).synthesize(credentials, "Senhor.", 1f, output)
            }
            assertNull(result)
            assertEquals(0L, output.length())
        }
    }
}

package com.nexusai.studio

import com.nexusai.autonomy.AutonomyController
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SocialCommercialConnectorsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun connectors(server: MockWebServer, secrets: Map<String, String>): SocialCommercialConnectors =
        SocialCommercialConnectors(
            http = OkHttpClient(),
            secretReader = { secrets[it] },
            autonomy = AutonomyController(File(tmp.root, "autonomy-${server.port}.json")),
            audit = AuditLogStore(File(tmp.root, "audit-${server.port}.json")),
            telegramBaseUrl = server.url("/").toString().trimEnd('/'),
            whatsappBaseUrl = server.url("/").toString().trimEnd('/'),
            youtubeUploadBaseUrl = server.url("/upload").toString().trimEnd('/'),
        )

    @Test
    fun telegramSendUsesOfficialBotEndpointAndJson() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))
        server.start()
        try {
            val social = connectors(server, mapOf(SocialCommercialConnectors.SECRET_TELEGRAM_BOT_TOKEN to "token123"))
            val out = social.telegramSendMessage("12345", "hello", userApproved = true)
            assertTrue(out.contains("ok"))
            val req = server.takeRequest()
            assertTrue(req.path!!.contains("/bottoken123/sendMessage"))
            assertTrue(req.body.readUtf8().contains("\"chat_id\":\"12345\""))
        } finally { server.shutdown() }
    }

    @Test
    fun whatsappSendUsesCloudApiBearerAndHonestFailure() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"bad token"}"""))
        server.start()
        try {
            val social = connectors(server, mapOf(SocialCommercialConnectors.SECRET_WHATSAPP_TOKEN to "wa_token"))
            val out = social.whatsappSendText("phone1", "551199", "hello", userApproved = true)
            assertTrue(out.startsWith("ERROR: whatsapp HTTP 401"))
            val req = server.takeRequest()
            assertTrue(req.path!!.contains("/phone1/messages"))
            assertTrue(req.getHeader("Authorization")!!.contains("Bearer wa_token"))
        } finally { server.shutdown() }
    }

    @Test
    fun capabilityMatrixStatesKwaiUnsupportedWithoutPretending() = runBlocking {
        val server = MockWebServer(); server.start()
        try {
            val out = connectors(server, emptyMap()).capabilityMatrix()
            assertTrue(out.contains("Kwai: unsupported"))
            assertTrue(out.contains("not_configured"))
        } finally { server.shutdown() }
    }
}

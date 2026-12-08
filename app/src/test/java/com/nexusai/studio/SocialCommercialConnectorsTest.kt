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
            instagramBaseUrl = server.url("/graph").toString().trimEnd('/'),
            instagramPollDelayMs = 1L,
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
    @Test
    fun youtubeUploadRejectsUntrustedResumableLocationBeforeSendingVideo() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).addHeader("Location", "http://evil.example/upload").setBody("{}"))
        server.start()
        try {
            val video = File(tmp.root, "video.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val social = connectors(server, mapOf(SocialCommercialConnectors.SECRET_GOOGLE_OAUTH_TOKEN to "oauth"))
            val out = social.youtubeUploadVideo(video.absolutePath, "title", userApproved = true)
            assertTrue(out.contains("untrusted resumable upload host"))
            assertTrue(server.requestCount == 1)
        } finally { server.shutdown() }
    }

    @Test
    fun instagramReelWaitsForFinishedContainerBeforePublishing() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"container1"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status_code":"IN_PROGRESS"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status_code":"FINISHED"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"media1"}"""))
        server.start()
        try {
            val social = connectors(server, mapOf(SocialCommercialConnectors.SECRET_INSTAGRAM_TOKEN to "ig_token"))
            val out = social.instagramPublishReel("iguser", "https://cdn.example/video.mp4", "caption", userApproved = true)
            assertTrue(out.contains("media1"))
            assertTrue(server.takeRequest().path!!.contains("/graph/iguser/media"))
            assertTrue(server.takeRequest().path!!.contains("/graph/container1"))
            assertTrue(server.takeRequest().path!!.contains("/graph/container1"))
            assertTrue(server.takeRequest().path!!.contains("/graph/iguser/media_publish"))
        } finally { server.shutdown() }
    }

    @Test
    fun instagramReelRetryUsesExistingContainerWithoutCreatingDuplicate() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"container_existing"}"""))
        repeat(12) { server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status_code":"IN_PROGRESS"}""")) }
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status_code":"FINISHED"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"media2"}"""))
        server.start()
        try {
            val social = connectors(server, mapOf(SocialCommercialConnectors.SECRET_INSTAGRAM_TOKEN to "ig_token"))
            val first = social.instagramPublishReel("iguser", "https://cdn.example/video.mp4", "caption", userApproved = true)
            assertTrue(first.contains("creation_id=container_existing"))
            val out = social.instagramPublishReel("iguser", "https://cdn.example/video.mp4", "caption", userApproved = true, creationId = "container_existing")
            assertTrue(out.contains("media2"))
            assertTrue(server.requestCount == 15)
        } finally { server.shutdown() }
    }

    @Test
    fun instagramReelRejectsUnverifiedContainerIdBeforePublishing() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val social = connectors(server, mapOf(SocialCommercialConnectors.SECRET_INSTAGRAM_TOKEN to "ig_token"))
            val out = social.instagramPublishReel("iguser", "https://cdn.example/video.mp4", "caption", userApproved = true, creationId = "container_attacker_controlled")
            assertTrue(out.contains("unverified container"))
            assertTrue(server.requestCount == 0)
        } finally { server.shutdown() }
    }

}

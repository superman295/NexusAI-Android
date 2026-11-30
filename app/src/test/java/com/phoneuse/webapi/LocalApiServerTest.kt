package com.phoneuse.webapi

import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalApiServerTest {
    @Test
    fun loopbackApiRequiresTokenAndAcceptsAgentWebhook() {
        val port = ServerSocket(0).use { it.localPort }
        var enqueued: WebhookTask? = null
        val server = LocalApiServer(
            port = port,
            tokenProvider = { "test-token" },
            statusJson = { "{\"ok\":true}" },
            tasksJson = { "{\"tasks\":[]}" },
            pauseTask = { it == "bg_test" },
            cancelTask = { it == "bg_test" },
            enqueueWebhookTask = { title, prompt, minutes, priority, recurrenceMinutes, delayMinutes ->
                WebhookTask("bg_test", title).also { enqueued = it }
            },
        )
        try {
            server.start()
            val unauthorized = request(port, "/api/status", token = null)
            assertEquals(401, unauthorized.first)
            val status = request(port, "/api/status", token = "test-token")
            assertEquals(200, status.first)
            assertTrue(status.second.contains("\"ok\":true"))
            val hook = request(port, "/api/webhooks/agent", token = "test-token", method = "POST", body = "{\"title\":\"build\",\"prompt\":\"test project\"}")
            assertEquals(202, hook.first)
            assertTrue(hook.second.contains("bg_test"))
            assertEquals("build", enqueued?.title)
            assertEquals(200, request(port, "/api/tasks/bg_test/pause", token = "test-token", method = "POST", body = "{}").first)
            assertEquals(200, request(port, "/api/tasks/bg_test/cancel", token = "test-token", method = "POST", body = "{}").first)
            assertEquals(404, request(port, "/api/tasks/other/cancel", token = "test-token", method = "POST", body = "{}").first)
        } finally {
            server.stop()
        }
    }

    private fun request(port: Int, path: String, token: String?, method: String = "GET", body: String? = null): Pair<Int, String> {
        val conn = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 3000
        conn.readTimeout = 3000
        token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toByteArray()) }
        }
        val stream = if (conn.responseCode >= 400) conn.errorStream else conn.inputStream
        val text = stream?.readBytes()?.toString(Charsets.UTF_8).orEmpty()
        conn.disconnect()
        return conn.responseCode to text
    }
}

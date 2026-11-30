package com.phoneuse.mcp

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpLegacySseTest {
    @Test fun legacySseEndpointDiscoveryAndCustomHeaders() = runBlocking {
        val server = MockWebServer()
        var sawCustomHeader = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("X-Custom-Agent") == "OpenPhoneUse-Advanced") {
                    sawCustomHeader = true
                }
                return when {
                    request.method == "GET" && request.path == "/sse" -> MockResponse()
                        .setResponseCode(200)
                        .addHeader("Content-Type", "text/event-stream")
                        .setBody("event: endpoint\ndata: /messages\n\n")
                    request.method == "POST" && request.path == "/messages" -> {
                        val body = request.body.readUtf8()
                        when {
                            body.contains("\"initialize\"") -> MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "application/json")
                                .setBody("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-06-18","capabilities":{}}}""")
                            body.contains("\"notifications/initialized\"") -> MockResponse().setResponseCode(202)
                            body.contains("\"tools/list\"") -> MockResponse()
                                .setResponseCode(200)
                                .addHeader("Content-Type", "application/json")
                                .setBody("""{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"ping","description":"Ping","inputSchema":{"type":"object"}}]}}""")
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val client = McpClient(
                http = OkHttpClient(),
                url = server.url("/sse").toString(),
                token = { "tok123" },
                transport = "legacy_sse",
                customHeaders = mapOf("X-Custom-Agent" to "OpenPhoneUse-Advanced"),
            )
            val tools = client.listTools()
            assertEquals(1, tools.size)
            assertEquals("ping", tools[0].name)
            assertTrue(sawCustomHeader)
        } finally {
            server.shutdown()
        }
    }
}

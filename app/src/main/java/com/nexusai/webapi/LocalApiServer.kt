package com.nexusai.webapi

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Result of accepting an authenticated incoming automation webhook. */
data class WebhookTask(val id: String, val title: String)

/**
 * Authenticated loopback HTTP API and web panel implemented directly over Java sockets.
 * Android does not ship the JDK's com.sun.net.httpserver package, so a small dependency-free
 * HTTP/1.0 implementation is used instead. It deliberately supports only the small local API surface.
 */
class LocalApiServer(
    private val port: Int = 8765,
    private val tokenProvider: suspend () -> String,
    private val statusJson: suspend () -> String,
    private val tasksJson: suspend () -> String,
    private val agentsJson: suspend () -> String = { "{\"agents\":[]}" },
    private val securityJson: suspend () -> String = { "{\"events\":[]}" },
    private val pauseTask: suspend (String) -> Boolean = { false },
    private val cancelTask: suspend (String) -> Boolean = { false },
    private val enqueueWebhookTask: suspend (title: String, prompt: String, maxDurationMinutes: Int, priority: Int, recurrenceMinutes: Int, delayMinutes: Int) -> WebhookTask,
) {
    private var socket: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile private var clientExecutor = newClientExecutor()
    private val json = Json { ignoreUnknownKeys = true }

    private companion object {
        const val CLIENT_THREADS = 8
        const val CLIENT_QUEUE = 64
    }

    val isRunning: Boolean get() = socket?.isClosed == false
    val loopbackUrl: String get() = "http://127.0.0.1:$port"

    fun start(): String {
        if (isRunning) return loopbackUrl
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 16)
        socket = ss
        if (clientExecutor.isShutdown) clientExecutor = newClientExecutor()
        acceptThread = Thread({ acceptLoop(ss) }, "opua-local-api-accept").apply {
            isDaemon = true
            start()
        }
        return loopbackUrl
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
        clientExecutor.shutdownNow()
    }

    private fun acceptLoop(serverSocket: ServerSocket) {
        while (!serverSocket.isClosed) {
            val client = runCatching { serverSocket.accept() }.getOrNull() ?: break
            runCatching {
                clientExecutor.execute {
                    runCatching { handleClient(client) }
                    runCatching { client.close() }
                }
            }.onFailure { runCatching { client.close() } }
        }
    }

    private fun newClientExecutor(): ThreadPoolExecutor = ThreadPoolExecutor(
        CLIENT_THREADS,
        CLIENT_THREADS,
        30L,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(CLIENT_QUEUE),
    ) { runnable ->
        Thread(runnable, "opua-local-api-client").apply { isDaemon = true }
    }

    private fun handleClient(client: Socket) {
        client.soTimeout = 10_000
        val input = BufferedInputStream(client.getInputStream())
        val response = try {
            runBlocking {
                val expectedToken = tokenProvider()
                val request = readRequest(input, expectedToken) ?: return@runBlocking Response(400, jsonObject("error" to JsonPrimitive("bad request")))
                runCatching { route(request) }.getOrElse {
                    Response(500, jsonObject("error" to JsonPrimitive(it.message ?: "internal error")))
                }
            }
        } catch (_: UnauthorizedRequest) {
            Response(401, jsonObject("error" to JsonPrimitive("unauthorized; use Authorization: Bearer <token> or the tokenized panel URL")))
        }
        writeResponse(client, response)
    }

    private class UnauthorizedRequest : RuntimeException()

    private fun readRequest(input: BufferedInputStream, expectedToken: String): Request? {
        val headerBytes = ByteArrayOutputStream()
        var state = 0
        while (headerBytes.size() < 32_768) {
            val b = input.read()
            if (b < 0) return null
            headerBytes.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> 4
                else -> 0
            }
            if (state == 4) break
        }
        if (state != 4) return null
        val headerText = String(headerBytes.toByteArray(), StandardCharsets.ISO_8859_1)
        val lines = headerText.split("\r\n")
        val first = lines.firstOrNull()?.split(' ') ?: return null
        if (first.size < 2) return null
        val method = first[0].uppercase()
        val target = first[1]
        val queryIndex = target.indexOf('?')
        val path = if (queryIndex >= 0) target.substring(0, queryIndex) else target
        val query = if (queryIndex >= 0) target.substring(queryIndex + 1) else ""
        val headers = lines.drop(1).mapNotNull { line ->
            val idx = line.indexOf(':')
            if (idx > 0) line.substring(0, idx).trim().lowercase() to line.substring(idx + 1).trim() else null
        }.toMap()
        // Authenticate as soon as headers are parsed. In particular, do not spend a worker reading a large or
        // slowly-delivered body for a connection that cannot use this local API at all.
        if (!authorized(Request(method, path, query, headers, ByteArray(0)), expectedToken)) throw UnauthorizedRequest()
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength > 64_000) return Request(method, path, query, headers, ByteArray(0), tooLarge = true)
        val body = ByteArray(contentLength)
        var offset = 0
        while (offset < contentLength) {
            val read = input.read(body, offset, contentLength - offset)
            if (read < 0) return null
            offset += read
        }
        return Request(method, path, query, headers, body)
    }

    private suspend fun route(request: Request): Response {
        val token = tokenProvider()
        if (!authorized(request, token)) {
            return Response(401, jsonObject("error" to JsonPrimitive("unauthorized; use Authorization: Bearer <token> or the tokenized panel URL")))
        }
        if (request.tooLarge) return Response(413, jsonObject("error" to JsonPrimitive("body too large")))
        val path = request.path.trimEnd('/').ifEmpty { "/" }
        return when {
            request.method == "GET" && path == "/" && request.query.split('&').any { it.startsWith("token=") } -> Response(303, "", "text/plain; charset=utf-8", mapOf(
                "Location" to "/",
                "Set-Cookie" to "nexus_api_token=$token; HttpOnly; SameSite=Strict; Path=/",
            ))
            request.method == "GET" && path == "/" -> Response(200, panelHtml(), "text/html; charset=utf-8")
            request.method == "GET" && path == "/api/status" -> Response(200, statusJson())
            request.method == "GET" && path == "/api/tasks" -> Response(200, tasksJson())
            request.method == "GET" && path == "/api/agents" -> Response(200, agentsJson())
            request.method == "GET" && path == "/api/security" -> Response(200, securityJson())
            request.method == "GET" && path == "/openapi.json" -> Response(200, openApiJson())
            request.method == "POST" && path == "/api/webhooks/agent" -> webhookAgent(request)
            request.method == "POST" && path.startsWith("/api/tasks/") && path.endsWith("/pause") -> taskAction(path, "pause", pauseTask)
            request.method == "POST" && path.startsWith("/api/tasks/") && path.endsWith("/cancel") -> taskAction(path, "cancel", cancelTask)
            else -> Response(404, jsonObject("error" to JsonPrimitive("not found")))
        }
    }

    private suspend fun webhookAgent(request: Request): Response {
        val body = request.body.toString(StandardCharsets.UTF_8)
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
        val prompt = obj?.str("prompt")?.trim().orEmpty()
        if (obj == null || prompt.isBlank()) {
            return Response(400, jsonObject("error" to JsonPrimitive("JSON body requires non-empty prompt")))
        }
        val title = obj.str("title")?.trim()?.take(96)?.ifEmpty { null } ?: prompt.take(48)
        val minutes = obj["max_duration_minutes"]?.jsonPrimitive?.intOrNull ?: 30
        val queued = enqueueWebhookTask(
            title,
            prompt,
            minutes,
            obj["priority"]?.jsonPrimitive?.intOrNull ?: 0,
            obj["recurrence_minutes"]?.jsonPrimitive?.intOrNull ?: 0,
            obj["delay_minutes"]?.jsonPrimitive?.intOrNull ?: 0,
        )
        return Response(202, jsonObject(
            "accepted" to JsonPrimitive(true),
            "task_id" to JsonPrimitive(queued.id),
            "title" to JsonPrimitive(queued.title),
        ))
    }

    private suspend fun taskAction(path: String, action: String, handler: suspend (String) -> Boolean): Response {
        val id = path.removePrefix("/api/tasks/").removeSuffix("/$action").trim('/')
        if (!id.matches(Regex("^[A-Za-z0-9_-]{3,80}$"))) return Response(400, jsonObject("error" to JsonPrimitive("invalid task id")))
        val changed = handler(id)
        return if (changed) {
            Response(200, jsonObject("changed" to JsonPrimitive(true), "task_id" to JsonPrimitive(id), "action" to JsonPrimitive(action)))
        } else {
            Response(404, jsonObject("error" to JsonPrimitive("task not found or not mutable")))
        }
    }

    private fun authorized(request: Request, token: String): Boolean {
        val bearer = request.headers["authorization"]?.removePrefix("Bearer ")?.trim()
        if (!bearer.isNullOrEmpty() && constantTimeEquals(bearer, token)) return true
        val cookies = request.headers["cookie"].orEmpty().split(';').map { it.trim() }
        val cookieToken = cookies.firstOrNull { it.startsWith("nexus_api_token=") }?.substringAfter('=')
        if (!cookieToken.isNullOrEmpty() && constantTimeEquals(cookieToken, token)) return true
        val queryToken = request.query.split('&').firstOrNull { it.startsWith("token=") }?.substringAfter('=')
        val rootPanel = request.path == "/" || request.path.isBlank()
        return rootPanel && !queryToken.isNullOrEmpty() && constantTimeEquals(queryToken, token)
    }

    private fun constantTimeEquals(left: String, right: String): Boolean {
        val a = left.toByteArray(StandardCharsets.UTF_8)
        val b = right.toByteArray(StandardCharsets.UTF_8)
        var diff = a.size xor b.size
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) diff = diff or ((a.getOrElse(i) { 0 }).toInt() xor (b.getOrElse(i) { 0 }).toInt())
        return diff == 0
    }

    private fun panelHtml(): String {
        return """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>NEXUS AI API</title><style>body{font-family:sans-serif;margin:20px;background:#111;color:#eee}pre{background:#222;padding:12px;border-radius:8px;overflow:auto}a{color:#8ab4ff}</style></head><body><h1>NEXUS AI Local API</h1><p>Loopback-only authenticated panel. Token never leave this device unless you copy it yourself.</p><p><a href="/api/status">/api/status</a> · <a href="/api/tasks">/api/tasks</a> · <a href="/api/agents">/api/agents</a> · <a href="/api/security">/api/security</a> · <a href="/openapi.json">/openapi.json</a></p><h2>Status</h2><pre id="s">loading…</pre><h2>Tasks</h2><pre id="t">loading…</pre><h2>Agents</h2><pre id="a">loading…</pre><h2>Security audit</h2><pre id="e">loading…</pre><script>async function j(p,id){try{const r=await fetch(p);document.querySelector(id).textContent=JSON.stringify(await r.json(),null,2)}catch(e){document.querySelector(id).textContent=String(e)}}j('/api/status','#s');j('/api/tasks','#t');j('/api/agents','#a');j('/api/security','#e');</script></body></html>"""
    }

    private fun openApiJson(): String = """
{
  "openapi":"3.0.3",
  "info":{"title":"NEXUS AI Local API","version":"2.0.0-alpha4"},
  "servers":[{"url":"$loopbackUrl"}],
  "paths":{
    "/api/status":{"get":{"summary":"Operational status","responses":{"200":{"description":"JSON status"}}}},
    "/api/tasks":{"get":{"summary":"Background task queue","responses":{"200":{"description":"JSON tasks"}}}},
    "/api/agents":{"get":{"summary":"Multi-agent profiles and state","responses":{"200":{"description":"JSON agents"}}}},
    "/api/security":{"get":{"summary":"Recent secret-redacted security audit events","responses":{"200":{"description":"JSON audit events"}}}},
    "/api/webhooks/agent":{"post":{"summary":"Enqueue an autonomous agent task","responses":{"202":{"description":"Accepted"},"400":{"description":"Invalid JSON"},"401":{"description":"Unauthorized"}}}},
    "/api/tasks/{id}/pause":{"post":{"summary":"Pause a mutable background task","responses":{"200":{"description":"Paused"},"404":{"description":"Not found/not mutable"}}}},
    "/api/tasks/{id}/cancel":{"post":{"summary":"Cancel a mutable background task","responses":{"200":{"description":"Cancelled"},"404":{"description":"Not found/not mutable"}}}}
  },
  "components":{"securitySchemes":{"bearerAuth":{"type":"http","scheme":"bearer"}}},
  "security":[{"bearerAuth":[]}]
}
""".trimIndent()

    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun jsonObject(vararg entries: Pair<String, JsonPrimitive>): String =
        entries.joinToString(",", "{", "}") { "\"${it.first}\":${it.second}" }

    private fun writeResponse(client: Socket, response: Response) {
        val body = response.body.toByteArray(StandardCharsets.UTF_8)
        val head = buildString {
            append("HTTP/1.0 ").append(response.status).append(' ').append(reason(response.status)).append("\r\n")
            append("Content-Type: ").append(response.contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Cache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n")
            response.headers.forEach { (name, value) -> append(name).append(": ").append(value).append("\r\n") }
            append("Connection: close\r\n\r\n")
        }
        client.getOutputStream().apply {
            write(head.toByteArray(StandardCharsets.ISO_8859_1))
            write(body)
            flush()
        }
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"; 202 -> "Accepted"; 303 -> "See Other"; 400 -> "Bad Request"; 401 -> "Unauthorized"; 404 -> "Not Found"; 413 -> "Payload Too Large"; else -> "Internal Server Error"
    }

    private data class Request(
        val method: String,
        val path: String,
        val query: String,
        val headers: Map<String, String>,
        val body: ByteArray,
        val tooLarge: Boolean = false,
    )

    private data class Response(
        val status: Int,
        val body: String,
        val contentType: String = "application/json; charset=utf-8",
        val headers: Map<String, String> = emptyMap(),
    )
}

package com.nexusai.termux

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.nexusai.mcp.callCancellable
import com.nexusai.mcp.readCapped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Direct communication bridge between NEXUS AI and Termux (no root required).
 *
 * Supports two authorized transports:
 * 1. Authenticated localhost HTTP bridge (`127.0.0.1:18765`, Bearer token in SecretBox) — full stdout/stderr/exitCode,
 *    background processes, live log tailing, cancellation, and multiple concurrent tasks.
 * 2. Official Termux `com.termux.RUN_COMMAND` Intent API with `PendingIntent` result callback — works even when the
 *    local HTTP bridge daemon is not running yet.
 */
class TermuxCommandBridge(
    private val context: Context?,
    private val http: OkHttpClient,
    private val tokenProvider: suspend () -> String? = { null },
    private val configProvider: suspend () -> TermuxBridgeConfig = { TermuxBridgeConfig() },
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun hasAndroidContext(): Boolean = context != null

    private val _history = MutableStateFlow<List<TermuxCommandResult>>(emptyList())
    val history: StateFlow<List<TermuxCommandResult>> = _history.asStateFlow()

    private val _processes = MutableStateFlow<List<TermuxProcessInfo>>(emptyList())
    val processes: StateFlow<List<TermuxProcessInfo>> = _processes.asStateFlow()

    suspend fun status(): TermuxStatus = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        val installed = isTermuxInstalled()
        val permGranted = hasRunCommandPermission()
        val reachable = pingHttpBridge(cfg.bridgeUrl)
        val active = if (reachable) listProcesses().count { it.running } else 0
        TermuxStatus(
            termuxInstalled = installed,
            runCommandPermissionGranted = permGranted,
            httpBridgeReachable = reachable,
            httpBridgeUrl = cfg.bridgeUrl,
            activeProcesses = active,
        )
    }

    suspend fun execute(request: TermuxCommandRequest): TermuxCommandResult = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        if (!cfg.enabled) {
            return@withContext TermuxCommandResult(
                id = UUID.randomUUID().toString().take(8),
                command = request.command,
                workingDir = request.workingDir,
                exitCode = -1,
                stdout = "",
                stderr = "Termux integration is disabled in settings.",
                transport = "disabled",
            )
        }
        val clampedTimeout = request.timeoutMs.coerceIn(1_000L, TermuxCommandRequest.MAX_TIMEOUT_MS)
        val effectiveRequest = request.copy(
            workingDir = request.workingDir.ifBlank { cfg.defaultWorkingDir },
            timeoutMs = clampedTimeout,
        )

        val result = when (cfg.mode) {
            TermuxTransportMode.HTTP_BRIDGE -> executeViaHttpCancellable(cfg.bridgeUrl, effectiveRequest)
            TermuxTransportMode.RUN_COMMAND_INTENT -> executeViaRunCommand(effectiveRequest)
            TermuxTransportMode.AUTO -> {
                if (pingHttpBridge(cfg.bridgeUrl)) {
                    executeViaHttpCancellable(cfg.bridgeUrl, effectiveRequest)
                } else {
                    executeViaRunCommand(effectiveRequest)
                }
            }
        }
        recordHistory(result)
        result
    }

    /** Sends one newline-JSON-RPC message through the authenticated Craft MCP proxy hosted by termux-mcp. */
    suspend fun craftMcp(caseId: String, deep: Boolean, message: JsonObject, timeoutMs: Long = 120_000L): TermuxMcpBridgeResult = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        if (!cfg.enabled) return@withContext TermuxMcpBridgeResult(false, error = "Termux integration is disabled in settings.")
        if (!isLoopbackUrl(cfg.bridgeUrl)) return@withContext TermuxMcpBridgeResult(false, error = "Refused non-loopback Termux bridge URL (${cfg.bridgeUrl}).")
        val encodedCase = URLEncoder.encode(caseId, StandardCharsets.UTF_8.name())
        val url = cfg.bridgeUrl.trimEnd('/') + "/craft-mcp?case_id=" + encodedCase + "&deep=" + (if (deep) "1" else "0") + "&timeout_ms=" + timeoutMs.coerceIn(1_000L, 600_000L)
        val req = buildAuthedRequest(url).post(message.toString().toRequestBody(JSON_MEDIA)).build()
        val client = http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(timeoutMs + 5_000L, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs + 10_000L, TimeUnit.MILLISECONDS)
            .build()
        try {
            val (code, body) = client.callCancellable(req) { response, _ -> response.code to response.readCapped(512L * 1024) }
            if (code in 200..299) TermuxMcpBridgeResult(true, code, body)
            else TermuxMcpBridgeResult(false, code, body, "Craft MCP proxy HTTP $code: $body")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TermuxMcpBridgeResult(false, error = "Failed to reach Craft MCP proxy: ${e.message}")
        }
    }

    /**
     * Streams a local binary into the authenticated loopback Termux workspace. The server writes atomically and
     * returns its SHA-256; the transfer is refused if that hash differs from the local file. This avoids copying
     * reverse-engineering targets through shared storage.
     */
    suspend fun writeBinaryFile(localFile: File, remotePath: String, timeoutMs: Long = TermuxCommandRequest.MAX_TIMEOUT_MS): TermuxBinaryWriteResult = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        if (!cfg.enabled) return@withContext TermuxBinaryWriteResult(false, error = "Termux integration is disabled in settings.")
        if (!localFile.isFile) return@withContext TermuxBinaryWriteResult(false, error = "Local file does not exist: ${localFile.path}")
        if (remotePath.isBlank()) return@withContext TermuxBinaryWriteResult(false, error = "remotePath is required")
        if (!isLoopbackUrl(cfg.bridgeUrl)) {
            return@withContext TermuxBinaryWriteResult(false, error = "Refused non-loopback Termux bridge URL (${cfg.bridgeUrl}).")
        }
        val localSha = sha256Hex(localFile)
        val encodedPath = URLEncoder.encode(remotePath, StandardCharsets.UTF_8.name())
        val req = buildAuthedRequest(cfg.bridgeUrl.trimEnd('/') + "/files/write-binary?path=" + encodedPath)
            .post(localFile.asRequestBody("application/octet-stream".toMediaType()))
            .build()
        val timeout = timeoutMs.coerceIn(10_000L, TermuxCommandRequest.MAX_TIMEOUT_MS + 120_000L)
        val client = http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(timeout, TimeUnit.MILLISECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(timeout + 15_000L, TimeUnit.MILLISECONDS)
            .build()
        try {
            val (code, body) = client.callCancellable(req) { response, _ -> response.code to response.readCapped(128L * 1024) }
            if (code !in 200..299) {
                return@withContext TermuxBinaryWriteResult(false, error = "Termux binary transfer failed (HTTP $code): $body")
            }
            val obj = json.parseToJsonElement(body) as? JsonObject
                ?: return@withContext TermuxBinaryWriteResult(false, error = "Termux binary transfer returned invalid JSON.")
            val remoteSha = obj.str("sha256").orEmpty()
            if (!remoteSha.equals(localSha, ignoreCase = true)) {
                return@withContext TermuxBinaryWriteResult(false, error = "Termux binary transfer hash mismatch; refusing to use the copied file.")
            }
            TermuxBinaryWriteResult(
                success = true,
                path = obj.str("path").orEmpty(),
                bytes = (obj["bytes"] as? JsonPrimitive)?.longOrNull ?: localFile.length(),
                sha256 = remoteSha,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TermuxBinaryWriteResult(false, error = "Failed to transfer binary to Termux bridge: ${e.message}")
        }
    }

    /** Streams a controlled workspace binary back into app-private storage and verifies the server-provided SHA-256. */
    suspend fun readBinaryFile(remotePath: String, localFile: File, timeoutMs: Long = TermuxCommandRequest.MAX_TIMEOUT_MS): TermuxBinaryReadResult = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        if (!cfg.enabled) return@withContext TermuxBinaryReadResult(false, error = "Termux integration is disabled in settings.")
        if (remotePath.isBlank()) return@withContext TermuxBinaryReadResult(false, error = "remotePath is required")
        if (!isLoopbackUrl(cfg.bridgeUrl)) {
            return@withContext TermuxBinaryReadResult(false, error = "Refused non-loopback Termux bridge URL (${cfg.bridgeUrl}).")
        }
        val encodedPath = URLEncoder.encode(remotePath, StandardCharsets.UTF_8.name())
        val req = buildAuthedRequest(cfg.bridgeUrl.trimEnd('/') + "/files/read-binary?path=" + encodedPath).get().build()
        val timeout = timeoutMs.coerceIn(10_000L, TermuxCommandRequest.MAX_TIMEOUT_MS + 120_000L)
        val client = http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(timeout, TimeUnit.MILLISECONDS)
            .callTimeout(timeout + 15_000L, TimeUnit.MILLISECONDS)
            .build()
        try {
            client.callCancellable(req) { response, active ->
                if (!response.isSuccessful) {
                    return@callCancellable TermuxBinaryReadResult(false, error = "Termux binary read failed (HTTP ${response.code}): " + response.readCapped(64L * 1024))
                }
                val expectedSha = response.header("X-SHA256").orEmpty()
                val workspacePath = response.header("X-Workspace-Path").orEmpty()
                if (expectedSha.isBlank() || workspacePath.isBlank()) {
                    return@callCancellable TermuxBinaryReadResult(false, error = "Termux binary read did not provide integrity metadata; refusing file.")
                }
                localFile.parentFile?.mkdirs()
                val tmp = File(localFile.parentFile, localFile.name + ".download")
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                try {
                    val input = response.body?.byteStream()
                        ?: return@callCancellable TermuxBinaryReadResult(false, error = "Termux binary read returned no body.")
                    input.buffered(256 * 1024).use { source ->
                        tmp.outputStream().buffered(256 * 1024).use { out ->
                            val buf = ByteArray(256 * 1024)
                            while (active()) {
                                val n = source.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                total += n
                            }
                        }
                    }
                    if (!active()) throw IOException("download cancelled")
                    val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                        return@callCancellable TermuxBinaryReadResult(false, error = "Termux binary read hash mismatch; refusing downloaded file.")
                    }
                    if (localFile.exists() && !localFile.delete()) {
                        return@callCancellable TermuxBinaryReadResult(false, error = "Could not replace existing local export file.")
                    }
                    if (!tmp.renameTo(localFile)) {
                        return@callCancellable TermuxBinaryReadResult(false, error = "Could not finalize downloaded artifact file.")
                    }
                    TermuxBinaryReadResult(true, path = workspacePath, localPath = localFile.absolutePath, bytes = total, sha256 = actualSha)
                } finally {
                    tmp.delete()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TermuxBinaryReadResult(false, error = "Failed to download artifact through Termux bridge: ${e.message}")
        }
    }

    /** Cancellable foreground command. RUN_COMMAND does not expose a process handle for cancellation. */
    internal suspend fun executeTracked(request: TermuxCommandRequest): TermuxCommandResult = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        check(cfg.enabled && cfg.mode != TermuxTransportMode.RUN_COMMAND_INTENT && pingHttpBridge(cfg.bridgeUrl)) {
            "Inicie a ponte autenticada termux-mcp para exportar com cancelamento."
        }
        val id = UUID.randomUUID().toString()
        executeViaHttpCancellable(
            cfg.bridgeUrl,
            request.copy(background = false, timeoutMs = request.timeoutMs.coerceIn(1_000, TermuxCommandRequest.MAX_TIMEOUT_MS)),
            id,
        ).also { recordHistory(it) }
    }

    /** HTTP processes are server-managed: cancelling only the HTTP call would leave them running, so also cancel by id. */
    private suspend fun executeViaHttpCancellable(bridgeUrl: String, request: TermuxCommandRequest, trackedId: String? = null): TermuxCommandResult {
        val id = trackedId ?: UUID.randomUUID().toString()
        return try {
            executeViaHttp(bridgeUrl, request, id)
        } catch (e: CancellationException) {
            withContext(NonCancellable) { cancelProcess(id) }
            throw e
        }
    }

    suspend fun listProcesses(): List<TermuxProcessInfo> = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        val url = cfg.bridgeUrl.trimEnd('/') + "/processes"
        val req = buildAuthedRequest(url).get().build()
        try {
            val client = http.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext _processes.value
                val body = resp.body.string()
                val root = json.parseToJsonElement(body) as? JsonObject ?: return@withContext emptyList()
                val arr = root["processes"] as? JsonArray ?: return@withContext emptyList()
                val list = arr.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    TermuxProcessInfo(
                        id = o.str("id") ?: return@mapNotNull null,
                        command = o.str("command").orEmpty(),
                        workingDir = o.str("working_dir").orEmpty(),
                        pid = (o["pid"] as? JsonPrimitive)?.intOrNull,
                        running = (o["running"] as? JsonPrimitive)?.booleanOrNull == true,
                        startedAtMs = (o["started_at_ms"] as? JsonPrimitive)?.longOrNull ?: 0L,
                        exitCode = (o["exit_code"] as? JsonPrimitive)?.intOrNull,
                        recovered = (o["recovered"] as? JsonPrimitive)?.booleanOrNull == true,
                        completionUnknown = (o["completion_unknown"] as? JsonPrimitive)?.booleanOrNull == true,
                        cancelled = (o["cancelled"] as? JsonPrimitive)?.booleanOrNull == true,
                        timedOut = (o["timed_out"] as? JsonPrimitive)?.booleanOrNull == true,
                        journalLimited = (o["journal_limited"] as? JsonPrimitive)?.booleanOrNull == true,
                        queued = (o["queued"] as? JsonPrimitive)?.booleanOrNull == true,
                    )
                }
                _processes.value = list
                list
            }
        } catch (_: Exception) {
            _processes.value
        }
    }

    suspend fun processLog(processId: String, tailLines: Int = 200): TermuxProcessLog? = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        val url = "${cfg.bridgeUrl.trimEnd('/')}/processes/$processId/logs?tail=${tailLines.coerceIn(1, 2000)}"
        val req = buildAuthedRequest(url).get().build()
        try {
            val client = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val obj = runCatching { json.parseToJsonElement(resp.body.string()) as? JsonObject }.getOrNull()
                    ?: return@withContext null
                TermuxProcessLog(
                    id = obj.str("id") ?: processId,
                    running = (obj["running"] as? JsonPrimitive)?.booleanOrNull == true,
                    exitCode = (obj["exit_code"] as? JsonPrimitive)?.intOrNull,
                    stdout = obj.str("stdout").orEmpty(),
                    stderr = obj.str("stderr").orEmpty(),
                    recovered = (obj["recovered"] as? JsonPrimitive)?.booleanOrNull == true,
                    completionUnknown = (obj["completion_unknown"] as? JsonPrimitive)?.booleanOrNull == true,
                    cancelled = (obj["cancelled"] as? JsonPrimitive)?.booleanOrNull == true,
                    timedOut = (obj["timed_out"] as? JsonPrimitive)?.booleanOrNull == true,
                    journalLimited = (obj["journal_limited"] as? JsonPrimitive)?.booleanOrNull == true,
                    queued = (obj["queued"] as? JsonPrimitive)?.booleanOrNull == true,
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getProcessLogs(processId: String, tailLines: Int = 200): String {
        val log = processLog(processId, tailLines) ?: return "ERROR: process log unavailable"
        return buildString {
            append("process: ").append(log.id)
            append(" | status: ").append(if (log.running) "running" else "exited (${log.exitCode})")
            if (log.stdout.isNotBlank()) append("\n--- stdout ---\n").append(log.stdout)
            if (log.stderr.isNotBlank()) append("\n--- stderr ---\n").append(log.stderr)
        }
    }

    suspend fun cancelProcess(processId: String): String = withContext(Dispatchers.IO) {
        val cfg = configProvider()
        val url = "${cfg.bridgeUrl.trimEnd('/')}/processes/$processId/cancel"
        val req = buildAuthedRequest(url).post("{}".toRequestBody(JSON_MEDIA)).build()
        try {
            val client = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body.string()
                if (resp.isSuccessful) "Cancelled process $processId: $body"
                else "ERROR (HTTP ${resp.code}): $body"
            }
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
    }

    suspend fun pingHttpBridge(bridgeUrl: String? = null): Boolean = withContext(Dispatchers.IO) {
        val url = (bridgeUrl ?: configProvider().bridgeUrl).trimEnd('/') + "/health"
        if (!isLoopbackUrl(url)) return@withContext false
        try {
            val req = buildAuthedRequest(url).get().build()
            val client = http.newBuilder()
                .connectTimeout(1500, TimeUnit.MILLISECONDS)
                .callTimeout(2500, TimeUnit.MILLISECONDS)
                .build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun executeViaHttp(bridgeUrl: String, request: TermuxCommandRequest, trackedId: String? = null): TermuxCommandResult {
        val started = System.currentTimeMillis()
        val id = trackedId ?: UUID.randomUUID().toString().take(8)
        if (!isLoopbackUrl(bridgeUrl)) {
            return TermuxCommandResult(
                id = id,
                command = request.command,
                workingDir = request.workingDir,
                exitCode = -1,
                stdout = "",
                stderr = "Refused non-loopback Termux bridge URL ($bridgeUrl). Bridge must bind to 127.0.0.1 or localhost.",
                transport = "http_bridge",
            )
        }
        val payload = buildJsonObject {
            put("id", id)
            put("command", request.command)
            put("working_dir", request.workingDir)
            put("timeout_ms", request.timeoutMs)
            put("background", request.background)
            if (request.env.isNotEmpty()) {
                putJsonObject("env") {
                    request.env.forEach { (k, v) -> put(k, v) }
                }
            }
        }
        val req = buildAuthedRequest(bridgeUrl.trimEnd('/') + "/exec")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()
        val client = http.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(request.timeoutMs + 5_000L, TimeUnit.MILLISECONDS)
            .callTimeout(request.timeoutMs + 10_000L, TimeUnit.MILLISECONDS)
            .build()
        return try {
            val (code, body) = if (trackedId == null) {
                client.newCall(req).execute().use { it.code to it.body.string() }
            } else {
                client.callCancellable(req) { response, _ -> response.code to response.readCapped(512L * 1024) }
            }
            val elapsed = System.currentTimeMillis() - started
            if (code !in 200..299) {
                return TermuxCommandResult(
                    id = id,
                    command = request.command,
                    workingDir = request.workingDir,
                    exitCode = code,
                    stdout = "",
                    stderr = "Termux HTTP bridge error (HTTP $code): $body",
                    durationMs = elapsed,
                    transport = "http_bridge",
                )
            }
            val obj = json.parseToJsonElement(body) as JsonObject
            TermuxCommandResult(
                id = obj.str("id") ?: id,
                command = request.command,
                workingDir = obj.str("working_dir") ?: request.workingDir,
                exitCode = (obj["exit_code"] as? JsonPrimitive)?.intOrNull ?: 0,
                stdout = obj.str("stdout").orEmpty(),
                stderr = obj.str("stderr").orEmpty(),
                timedOut = (obj["timed_out"] as? JsonPrimitive)?.booleanOrNull == true,
                cancelled = (obj["cancelled"] as? JsonPrimitive)?.booleanOrNull == true,
                durationMs = (obj["duration_ms"] as? JsonPrimitive)?.longOrNull ?: elapsed,
                transport = "http_bridge",
                backgroundPid = (obj["pid"] as? JsonPrimitive)?.intOrNull,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            TermuxCommandResult(
                id = id,
                command = request.command,
                workingDir = request.workingDir,
                exitCode = -1,
                stdout = "",
                stderr = "Failed to connect to Termux HTTP bridge at $bridgeUrl: ${e.message}",
                durationMs = System.currentTimeMillis() - started,
                transport = "http_bridge",
            )
        }
    }

    private suspend fun executeViaRunCommand(request: TermuxCommandRequest, recoverMissingExit: Boolean = true): TermuxCommandResult {
        val id = UUID.randomUUID().toString().take(8)
        val ctx = context ?: return TermuxCommandResult(
            id = id,
            command = request.command,
            workingDir = request.workingDir,
            exitCode = -1,
            stdout = "",
            stderr = "Android context unavailable for RUN_COMMAND intent.",
            transport = "run_command_intent",
        )
        if (!isTermuxInstalled()) {
            return TermuxCommandResult(
                id = id,
                command = request.command,
                workingDir = request.workingDir,
                exitCode = -1,
                stdout = "",
                stderr = "Termux (com.termux) is not installed on this device.",
                transport = "run_command_intent",
            )
        }
        if (!hasRunCommandPermission()) {
            return TermuxCommandResult(
                id = id,
                command = request.command,
                workingDir = request.workingDir,
                exitCode = -1,
                stdout = "",
                stderr = "Permission com.termux.permission.RUN_COMMAND is not granted, and Termux HTTP bridge is not running. Grant RUN_COMMAND or start `termux-mcp` in Termux.",
                transport = "run_command_intent",
            )
        }

        val deferred = TermuxResultReceiver.register(id, request.command, request.workingDir)
        val started = System.currentTimeMillis()
        try {
            val resultIntent = Intent(ctx, TermuxResultReceiver::class.java).apply {
                action = TermuxResultReceiver.ACTION_RESULT
                putExtra(TermuxResultReceiver.EXTRA_REQUEST_ID, id)
            }
            val flags = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(ctx, id.hashCode(), resultIntent, flags)

            val shellCommand = if (request.env.isEmpty()) {
                request.command
            } else {
                val exports = request.env.entries.joinToString(" ") { (k, v) ->
                    val safeVal = v.replace("'", "'\\''")
                    "$k='$safeVal'"
                }
                "$exports ${request.command}"
            }

            val intent = Intent(ACTION_RUN_COMMAND).apply {
                setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE)
                putExtra(EXTRA_COMMAND_PATH, TERMUX_BASH)
                putExtra(
                    EXTRA_ARGUMENTS,
                    arrayOf(
                        "-lc",
                        if (recoverMissingExit) TermuxRunCommandInstrumentation.instrument(shellCommand, id) else shellCommand,
                    ),
                )
                putExtra(EXTRA_WORKDIR, request.workingDir)
                putExtra(EXTRA_BACKGROUND, true)
                putExtra(EXTRA_SESSION_ACTION, "0")
                putExtra(EXTRA_PENDING_INTENT, pendingIntent)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(intent)
            } else {
                ctx.startService(intent)
            }

            val received = withTimeoutOrNull(request.timeoutMs) { deferred.await() }
            if (received != null && recoverMissingExit && received.exitCode < 0) {
                val probeCommand = "rc_file=\"\${TMPDIR:-/tmp}/nexus-rc-$id\"; " +
                    "if [ -f \"\$rc_file\" ]; then cat \"\$rc_file\"; rm -f \"\$rc_file\"; fi"
                val probe = executeViaRunCommand(
                    TermuxCommandRequest(command = probeCommand, workingDir = request.workingDir, timeoutMs = 5_000),
                    recoverMissingExit = false,
                )
                val recoveredExit = probe.stdout.trim().toIntOrNull()
                if (recoveredExit != null) {
                    return received.copy(exitCode = recoveredExit, durationMs = System.currentTimeMillis() - started)
                }
            }
            return received ?: TermuxCommandResult(
                id = id,
                command = request.command,
                workingDir = request.workingDir,
                exitCode = 124,
                stdout = "",
                stderr = "Termux RUN_COMMAND timed out after ${request.timeoutMs}ms. Ensure `allow-external-apps=true` is set in ~/.termux/termux.properties.",
                timedOut = true,
                durationMs = System.currentTimeMillis() - started,
                transport = "run_command_intent",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return TermuxCommandResult(
                id = id,
                command = request.command,
                workingDir = request.workingDir,
                exitCode = -1,
                stdout = "",
                stderr = "Termux RUN_COMMAND failed: ${e.message}",
                durationMs = System.currentTimeMillis() - started,
                transport = "run_command_intent",
            )
        } finally {
            TermuxResultReceiver.unregister(id)
        }
    }

    fun isTermuxInstalled(): Boolean {
        val ctx = context ?: return false
        return try {
            ctx.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun hasRunCommandPermission(): Boolean {
        val ctx = context ?: return false
        return ctx.checkSelfPermission(PERMISSION_RUN_COMMAND) == PackageManager.PERMISSION_GRANTED
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(256 * 1024).use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n > 0) digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun buildAuthedRequest(url: String): Request.Builder {
        val builder = Request.Builder().url(url)
        tokenProvider()?.takeIf { it.isNotBlank() }?.let {
            builder.header("Authorization", "Bearer $it")
        }
        return builder
    }

    private fun recordHistory(result: TermuxCommandResult) {
        _history.value = (_history.value + result).takeLast(MAX_HISTORY)
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        const val TERMUX_BASH = "/data/data/com.termux/files/usr/bin/bash"
        const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        const val PERMISSION_RUN_COMMAND = "com.termux.permission.RUN_COMMAND"
        const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
        const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"

        private const val MAX_HISTORY = 100
        private val JSON_MEDIA = "application/json".toMediaType()

        fun isLoopbackUrl(url: String): Boolean {
            val lower = url.trim().lowercase()
            return lower.startsWith("http://127.0.0.1:") ||
                lower.startsWith("http://localhost:") ||
                lower == "http://127.0.0.1" ||
                lower == "http://localhost"
        }
    }
}

package com.phoneuse.webapi

import com.phoneuse.app.AppGraph
import com.phoneuse.background.AutonomousTaskService
import com.phoneuse.background.TaskExecutionMode
import java.security.SecureRandom
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Process-wide manager for the authenticated loopback API/web panel. */
object LocalApiServerManager {
    const val TOKEN_SECRET = "LOCAL_API_BEARER_TOKEN"
    private val random = SecureRandom()
    private val mutex = Mutex()
    private var server: LocalApiServer? = null
    private var cachedToken: String? = null
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    suspend fun token(): String = mutex.withLock {
        cachedToken?.let { return@withLock it }
        val existing = AppGraph.settings.readSecret(TOKEN_SECRET)
        if (!existing.isNullOrBlank()) {
            cachedToken = existing
            existing
        } else {
            val bytes = ByteArray(24).also(random::nextBytes)
            val generated = bytes.joinToString("") { "%02x".format(it) }
            AppGraph.settings.writeSecret(TOKEN_SECRET, generated)
            cachedToken = generated
            generated
        }
    }

    suspend fun rotateToken(): String = mutex.withLock {
        val bytes = ByteArray(24).also(random::nextBytes)
        val generated = bytes.joinToString("") { "%02x".format(it) }
        AppGraph.settings.writeSecret(TOKEN_SECRET, generated)
        cachedToken = generated
        generated
    }

    suspend fun start(port: Int = 8765): String = mutex.withLock {
        server?.let {
            _running.value = true
            return@withLock it.loopbackUrl
        }
        val srv = LocalApiServer(
            port = port,
            tokenProvider = { token() },
            statusJson = { statusJson() },
            tasksJson = { tasksJson() },
            agentsJson = { agentsJson() },
            securityJson = { securityJson() },
            pauseTask = { id ->
                val rec = AppGraph.backgroundTasks.pause(id)
                if (rec != null) AppGraph.audit.record("API", "task_pause", id)
                rec != null
            },
            cancelTask = { id ->
                val rec = AppGraph.backgroundTasks.cancel(id)
                if (rec != null) AppGraph.audit.record("API", "task_cancel", id)
                rec != null
            },
            enqueueWebhookTask = { title, prompt, minutes, priority, recurrenceMinutes, delayMinutes ->
                val record = AppGraph.backgroundTasks.enqueue(
                    title = title,
                    prompt = prompt,
                    executionMode = TaskExecutionMode.HEADLESS,
                    maxDurationMinutes = minutes,
                    priority = priority,
                    recurrenceMinutes = recurrenceMinutes,
                    delayMinutes = delayMinutes,
                )
                // The service context is unavailable in this process-wide singleton; use AppGraph's application context.
                AutonomousTaskService.start(AppGraph.appContext)
                AppGraph.audit.record("API", "webhook_agent", record.id)
                AppGraph.webhookDispatcher.emit("task.enqueued", "{\"id\":\"${record.id}\",\"title\":\"${escape(record.title)}\"}")
                WebhookTask(record.id, record.title)
            },
        )
        val url = srv.start()
        server = srv
        _running.value = true
        AppGraph.audit.record("API", "server_start", url)
        url
    }

    suspend fun stop() = mutex.withLock {
        server?.stop()
        server = null
        _running.value = false
        AppGraph.audit.record("API", "server_stop", "")
    }

    suspend fun statusJson(): String {
        val tasks = AppGraph.backgroundTasks.load()
        val agents = AppGraph.multiAgent.load()
        val memories = AppGraph.scopedMemory.load()
        val connectors = AppGraph.connectors.store.load()
        return buildJson(manualEscape("running", _running.value.toString()),
            manualEscape("api_url", server?.loopbackUrl ?: ""),
            manualEscape("tasks_total", tasks.size.toString()),
            manualEscape("tasks_active", tasks.count { it.status.name == "RUNNING" || it.status.name == "QUEUED" }.toString()),
            manualEscape("agents_enabled", agents.profiles.count { it.enabled }.toString()),
            manualEscape("scoped_memories", memories.size.toString()),
            manualEscape("mcp_servers", AppGraph.connectors.store.servers.value.size.toString()))
    }

    suspend fun tasksJson(): String {
        val tasks = AppGraph.backgroundTasks.load().take(50)
        val body = tasks.joinToString(",") { t ->
            buildJson(
                manualEscape("id", t.id),
                manualEscape("title", t.title),
                manualEscape("status", t.status.name),
                manualEscape("mode", t.executionMode.name),
                manualEscape("progress", t.progressPercent.toString()),
                manualEscape("error", t.lastError ?: ""),
            )
        }
        return "{\"tasks\":[$body]}"
    }

    suspend fun agentsJson(): String {
        val cfg = AppGraph.multiAgent.load()
        val body = cfg.profiles.joinToString(",") { p ->
            buildJson(
                manualEscape("id", p.id),
                manualEscape("role", p.role.name),
                manualEscape("enabled", p.enabled.toString()),
                manualEscape("state", p.state.name),
                manualEscape("model", p.modelOverride.ifBlank { "inherit" }),
                manualEscape("last_action", p.lastActionSummary),
                manualEscape("max_tokens", p.maxTokensPerRun.toString()),
                manualEscape("max_tool_calls", p.maxToolCallsPerTurn.toString()),
                manualEscape("cost_budget_usd", if (p.maxCostUsd > 0) p.maxCostUsd.toString() else "0"),
            )
        }
        return "{\"single_agent_mode\":${cfg.singleAgentMode},\"max_concurrent_agents\":${cfg.maxConcurrentAgents},\"agents\":[$body]}"
    }

    suspend fun securityJson(): String {
        val events = AppGraph.audit.load().take(80)
        val body = events.joinToString(",") { e ->
            buildJson(
                manualEscape("timestamp_ms", e.timestampMs.toString()),
                manualEscape("category", e.category),
                manualEscape("action", e.action),
                manualEscape("detail", e.detail),
                manualEscape("allowed", e.allowed.toString()),
            )
        }
        return "{\"events\":[$body]}"
    }

    private fun manualEscape(key: String, value: String): Pair<String, String> = key to value

    private fun buildJson(vararg entries: Pair<String, String>): String =
        entries.joinToString(",", "{", "}") { (k, v) ->
            val encoded = if (v.matches(Regex("-?\\d+(\\.\\d+)?")) || v == "true" || v == "false") v else "\"${escape(v)}\""
            "\"$k\":$encoded"
        }

    private fun escape(value: String): String = buildString(value.length + 8) {
        for (ch in value) when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 32) append("\\u%04x".format(ch.code)) else append(ch)
        }
    }
}

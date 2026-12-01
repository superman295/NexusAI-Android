package com.nexusai.multiagent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates multi-agent configuration, parallel task delegation, file-level conflict prevention,
 * and exclusive visual UI control via AccessibilityService mutex.
 */
class MultiAgentCoordinator(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val stateMutex = Mutex()
    private val visualUiMutex = Mutex()
    private val fileLocks = ConcurrentHashMap<String, Mutex>()

    private val _settings = MutableStateFlow(MultiAgentSettings())
    val settings: StateFlow<MultiAgentSettings> = _settings.asStateFlow()

    private val _messages = MutableStateFlow<List<AgentMessage>>(emptyList())
    val messages: StateFlow<List<AgentMessage>> = _messages.asStateFlow()

    /** In-memory real-time operational feed for the Agents panel. Persistent knowledge belongs in scoped memory. */
    private val _activity = MutableStateFlow<List<AgentActivityEvent>>(emptyList())
    val activity: StateFlow<List<AgentActivityEvent>> = _activity.asStateFlow()

    private var loaded = false

    suspend fun load(): MultiAgentSettings = stateMutex.withLock {
        ensureLoadedLocked()
        _settings.value
    }

    suspend fun setSingleAgentMode(enabled: Boolean) = stateMutex.withLock {
        ensureLoadedLocked()
        _settings.value = _settings.value.copy(singleAgentMode = enabled)
        saveLocked()
    }

    suspend fun setMaxConcurrentAgents(max: Int) = stateMutex.withLock {
        ensureLoadedLocked()
        _settings.value = _settings.value.copy(maxConcurrentAgents = max.coerceIn(1, 3))
        saveLocked()
    }

    suspend fun setAutoSubstituteFailedAgents(enabled: Boolean) = stateMutex.withLock {
        ensureLoadedLocked()
        _settings.value = _settings.value.copy(autoSubstituteFailedAgents = enabled)
        saveLocked()
    }

    suspend fun addProfile(profile: AgentProfile): AgentProfile = stateMutex.withLock {
        ensureLoadedLocked()
        require(profile.id.matches(Regex("^[a-z][a-z0-9_-]{2,40}$"))) { "agent id must be lowercase letters/digits/_/- (3-41 chars)" }
        require(_settings.value.profiles.none { it.id == profile.id }) { "agent id already exists: ${profile.id}" }
        require(_settings.value.profiles.size < 16) { "at most 16 agent profiles are supported on this device" }
        require(profile.instructions.isNotBlank()) { "agent instructions are required" }
        val clean = profile.copy(
            name = profile.name.trim().ifBlank { profile.id },
            instructions = profile.instructions.trim().take(1200),
            allowedTools = profile.allowedTools.distinct().take(40),
            maxTokensPerRun = profile.maxTokensPerRun.coerceIn(2_000, 200_000),
            maxToolCallsPerTurn = profile.maxToolCallsPerTurn.coerceIn(1, 12),
        )
        _settings.value = _settings.value.copy(profiles = _settings.value.profiles + clean)
        saveLocked()
        clean
    }

    suspend fun deleteProfile(agentId: String): Boolean = stateMutex.withLock {
        ensureLoadedLocked()
        require(agentId !in MultiAgentSettings.defaultProfiles().map { it.id }) { "built-in agents can be disabled but not deleted" }
        val before = _settings.value.profiles.size
        _settings.value = _settings.value.copy(profiles = _settings.value.profiles.filterNot { it.id == agentId })
        val changed = _settings.value.profiles.size != before
        if (changed) saveLocked()
        changed
    }

    suspend fun updateProfile(agentId: String, transform: (AgentProfile) -> AgentProfile): AgentProfile? = stateMutex.withLock {
        ensureLoadedLocked()
        var out: AgentProfile? = null
        val updated = _settings.value.profiles.map { p ->
            if (p.id == agentId) transform(p).also { out = it } else p
        }
        _settings.value = _settings.value.copy(profiles = updated)
        if (out != null) saveLocked()
        out
    }

    /** Records a real-time operational event shown in the Agents panel. Events are bounded and device-local. */
    fun recordActivity(
        agentId: String,
        kind: String,
        title: String,
        detail: String = "",
        toolName: String = "",
        inputTokens: Int = 0,
        outputTokens: Int = 0,
        success: Boolean? = null,
    ) {
        val event = AgentActivityEvent(
            id = UUID.randomUUID().toString().take(10),
            agentId = agentId,
            kind = kind,
            title = title.take(140),
            detail = detail.take(1_200),
            toolName = toolName,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            success = success,
            timestampMs = now(),
        )
        _activity.value = (listOf(event) + _activity.value).take(240)
    }

    /** Direct bounded agent-to-agent message channel; also appears in the real-time operational feed. */
    fun sendAgentMessage(fromAgentId: String, toAgentId: String, title: String, content: String) {
        recordMessage(fromAgentId, toAgentId, title, content)
        recordActivity(fromAgentId, "message", title, "to=$toAgentId\n$content")
    }

    /** Checks if an agent profile is authorized to invoke a given tool name. */
    fun isToolAllowed(profile: AgentProfile, toolName: String): Boolean {
        if (profile.allowedTools.isEmpty()) return true
        return profile.allowedTools.any { rule ->
            toolName == rule || toolName.startsWith(rule)
        }
    }

    /** Executes [block] while holding an exclusive per-file lock to prevent multi-agent edit conflicts. */
    suspend fun <T> withFileLock(path: String, block: suspend () -> T): T {
        val lock = fileLocks.computeIfAbsent(canonicalLockPath(path)) { Mutex() }
        return lock.withLock { block() }
    }

    /** Executes [block] while holding the exclusive Android UI AccessibilityService lock. */
    suspend fun <T> withVisualControlLock(agentId: String, block: suspend () -> T): T {
        updateProfile(agentId) { it.copy(state = AgentRunState.WAITING_LOCK) }
        return visualUiMutex.withLock {
            updateProfile(agentId) { it.copy(state = AgentRunState.RUNNING) }
            try {
                block()
            } finally {
                updateProfile(agentId) { it.copy(state = AgentRunState.IDLE) }
            }
        }
    }

    /**
     * Runs one or more delegated agent tasks with bounded concurrency (`maxConcurrentAgents`),
     * falling back to sequential single-agent mode if `singleAgentMode == true`.
     */
    suspend fun dispatchTasks(
        tasks: List<DelegatedTask>,
        executor: suspend (AgentProfile, DelegatedTask) -> String,
    ): List<DelegatedResult> = coroutineScope {
        val cfg = load()
        val limit = if (cfg.singleAgentMode) 1 else cfg.maxConcurrentAgents.coerceIn(1, 3)
        val sem = Semaphore(limit)

        tasks.map { task ->
            async {
                sem.withPermit {
                    val targetId = if (cfg.singleAgentMode) "supervisor" else task.agentId
                    val profile = cfg.profiles.firstOrNull { it.id == targetId && it.enabled }
                        ?: cfg.profiles.first()

                    recordMessage(task.fromAgentId, profile.id, task.title, task.prompt)
                    recordActivity(profile.id, "started", task.title, task.prompt.take(500))
                    updateProfile(profile.id) { it.copy(state = AgentRunState.RUNNING, lastActionSummary = task.title) }

                    try {
                        val output = withTaskFileLocks(task.targetFiles) {
                            if (profile.role.requiresUiControl) {
                                withVisualControlLock(profile.id) { executor(profile, task) }
                            } else {
                                executor(profile, task)
                            }
                        }
                        updateProfile(profile.id) { it.copy(state = AgentRunState.COMPLETED, lastActionSummary = "Done: ${task.title}") }
                        recordMessage(profile.id, task.fromAgentId, "Result: ${task.title}", output.take(1000))
                        recordActivity(profile.id, "completed", task.title, output.take(500), success = true)
                        DelegatedResult(profile.id, task.title, output, success = true)
                    } catch (e: CancellationException) {
                        updateProfile(profile.id) { it.copy(state = AgentRunState.IDLE, lastActionSummary = "Cancelled: ${task.title}") }
                        throw e
                    } catch (e: Exception) {
                        val err = e.message ?: "Agent execution failed"
                        recordActivity(profile.id, "failed", task.title, err, success = false)
                        updateProfile(profile.id) { it.copy(state = AgentRunState.FAILED, lastActionSummary = "Failed: $err") }

                        val fallback = if (!cfg.singleAgentMode && cfg.autoSubstituteFailedAgents) {
                            cfg.profiles.firstOrNull { it.enabled && it.id != profile.id && it.role == profile.role }
                                ?: cfg.profiles.firstOrNull { it.enabled && it.id != profile.id && it.role == AgentRole.PROGRAMMER }
                                ?: cfg.profiles.firstOrNull { it.enabled && it.id != profile.id && it.role == AgentRole.SUPERVISOR }
                        } else null

                        if (fallback == null) {
                            DelegatedResult(profile.id, task.title, err, success = false)
                        } else {
                            recordActivity(profile.id, "substitution", task.title, "substitute=${fallback.id}; reason=$err")
                            recordMessage(profile.id, fallback.id, "Substitution: ${task.title}", "Previous agent failed; continue preserving useful progress. Failure:\n$err")
                            updateProfile(fallback.id) { it.copy(state = AgentRunState.RUNNING, lastActionSummary = "Substituting: ${task.title}") }
                            val continuationPrompt = task.prompt + "\n\n# Substitution context\nThe previous agent '${profile.id}' failed. Preserve any useful completed work/checkpoints and continue from the evidence instead of restarting blindly. Failure report:\n" + err
                            try {
                                val output = withTaskFileLocks(task.targetFiles) {
                                    executor(fallback, task.copy(prompt = continuationPrompt, title = task.title + " (substitution)"))
                                }
                                updateProfile(fallback.id) { it.copy(state = AgentRunState.COMPLETED, lastActionSummary = "Done after substitution: ${task.title}") }
                                recordMessage(fallback.id, task.fromAgentId, "Substitution result: ${task.title}", output.take(1000))
                                recordActivity(fallback.id, "completed", task.title, "substituted for ${profile.id}\n" + output.take(450), success = true)
                                DelegatedResult(fallback.id, task.title, "Substituted for failed ${profile.id}.\n$output", success = true)
                            } catch (fallbackError: CancellationException) {
                                updateProfile(fallback.id) { it.copy(state = AgentRunState.IDLE, lastActionSummary = "Cancelled: ${task.title}") }
                                throw fallbackError
                            } catch (fallbackError: Exception) {
                                val combined = "primary ${profile.id} failed: $err\nsubstitute ${fallback.id} failed: ${fallbackError.message ?: "Agent execution failed"}"
                                updateProfile(fallback.id) { it.copy(state = AgentRunState.FAILED, lastActionSummary = "Failed after substitution: $err") }
                                recordActivity(fallback.id, "failed", task.title, combined, success = false)
                                DelegatedResult(fallback.id, task.title, combined, success = false)
                            }
                        }
                    }
                }
            }
        }.awaitAll()
    }


    private suspend fun <T> withTaskFileLocks(paths: List<String>, block: suspend () -> T): T {
        val unique = paths.map { canonicalLockPath(it) }.distinct().sorted()
        suspend fun lockAt(index: Int): T =
            if (index >= unique.size) block() else withFileLock(unique[index]) { lockAt(index + 1) }
        return lockAt(0)
    }

    private fun canonicalLockPath(path: String): String {
        val raw = File(path.trim())
        // Relative project paths use the same shared-storage root as AdvancedFileTools, so locks overlap with absolute paths.
        val resolved = if (raw.isAbsolute) raw else File("/storage/emulated/0", raw.path)
        return runCatching { resolved.canonicalPath }.getOrDefault(resolved.absolutePath)
    }

    private fun recordMessage(from: String, to: String, title: String, content: String) {
        val msg = AgentMessage(
            id = UUID.randomUUID().toString().take(8),
            fromAgentId = from,
            toAgentId = to,
            taskTitle = title,
            content = content.take(2000),
            timestampMs = now(),
        )
        _messages.value = (_messages.value + msg).takeLast(100)
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching {
                    val loadedSettings = json.decodeFromString<MultiAgentSettings>(storeFile.readText())
                    _settings.value = loadedSettings.copy(
                        profiles = loadedSettings.profiles.map { profile ->
                            var migrated = profile
                            if (migrated.id == "executor" && "termux_" in migrated.allowedTools && "ssh_" !in migrated.allowedTools) {
                                migrated = migrated.copy(allowedTools = migrated.allowedTools + "ssh_")
                            }
                            if (migrated.id == "android_specialist") {
                                migrated = migrated.copy(enabled = false, allowedTools = emptyList())
                            }
                            migrated
                        },
                    )
                }
            }
            loaded = true
        }
    }

    private fun saveLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(json.encodeToString(_settings.value))
        tmp.renameTo(storeFile)
    }

    data class DelegatedTask(
        val agentId: String,
        val title: String,
        val prompt: String,
        val fromAgentId: String = "supervisor",
        val targetFiles: List<String> = emptyList(),
        val providerOverride: String = "",
        val modelOverride: String = "",
        val complexity: Int = 0,
    )

    data class DelegatedResult(
        val agentId: String,
        val title: String,
        val output: String,
        val success: Boolean,
    )
}

package com.phoneuse.multiagent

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
        _settings.value = _settings.value.copy(maxConcurrentAgents = max.coerceIn(1, 4))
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
        val limit = if (cfg.singleAgentMode) 1 else cfg.maxConcurrentAgents.coerceIn(1, 4)
        val sem = Semaphore(limit)

        tasks.map { task ->
            async {
                sem.withPermit {
                    val targetId = if (cfg.singleAgentMode) "supervisor" else task.agentId
                    val profile = cfg.profiles.firstOrNull { it.id == targetId && it.enabled }
                        ?: cfg.profiles.first()

                    recordMessage(task.fromAgentId, profile.id, task.title, task.prompt)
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
                        DelegatedResult(profile.id, task.title, output, success = true)
                    } catch (e: CancellationException) {
                        updateProfile(profile.id) { it.copy(state = AgentRunState.IDLE, lastActionSummary = "Cancelled: ${task.title}") }
                        throw e
                    } catch (e: Exception) {
                        val err = e.message ?: "Agent execution failed"
                        updateProfile(profile.id) { it.copy(state = AgentRunState.FAILED, lastActionSummary = "Failed: $err") }
                        DelegatedResult(profile.id, task.title, err, success = false)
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
                                val visual = MultiAgentSettings.defaultProfiles().first { it.id == "android_specialist" }.allowedTools
                                migrated = migrated.copy(
                                    allowedTools = (migrated.allowedTools + visual).distinct(),
                                )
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

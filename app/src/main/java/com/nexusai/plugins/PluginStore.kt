package com.nexusai.plugins

import com.nexusai.remote.RemoteServerStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class PluginToolDecl(
    val name: String,
    val description: String,
    /** Termux shell command template. The only supported placeholder is {{input}}, shell-escaped at execution time. */
    val command: String,
    val timeoutSec: Int = 60,
)

@Serializable
data class PluginManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String = "",
    val author: String = "",
    val tools: List<PluginToolDecl>,
)

@Serializable
data class InstalledPlugin(
    val manifest: PluginManifest,
    val enabled: Boolean = true,
    val installedAtMs: Long = 0L,
)

/** Store and validation for the initial declarative plugin system. */
class PluginStore(
    private val storeFile: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }
    private val mutex = Mutex()
    private val _plugins = MutableStateFlow<List<InstalledPlugin>>(emptyList())
    val plugins: StateFlow<List<InstalledPlugin>> = _plugins.asStateFlow()
    private var loaded = false

    suspend fun load(): List<InstalledPlugin> = mutex.withLock {
        ensureLoadedLocked()
        _plugins.value
    }

    suspend fun install(manifestJson: String): InstalledPlugin = mutex.withLock {
        ensureLoadedLocked()
        val manifest = PluginEngine.parseManifest(manifestJson)
        val previous = _plugins.value.firstOrNull { it.manifest.id == manifest.id }
        val plugin = InstalledPlugin(manifest, enabled = previous?.enabled ?: true, installedAtMs = previous?.installedAtMs ?: now())
        _plugins.value = (_plugins.value.filterNot { it.manifest.id == manifest.id } + plugin).sortedBy { it.manifest.name.lowercase() }
        saveLocked()
        plugin
    }

    suspend fun setEnabled(id: String, enabled: Boolean): Boolean = mutex.withLock {
        ensureLoadedLocked()
        var found = false
        _plugins.value = _plugins.value.map {
            if (it.manifest.id == id) {
                found = true
                it.copy(enabled = enabled)
            } else it
        }
        if (found) saveLocked()
        found
    }

    suspend fun delete(id: String): Boolean = mutex.withLock {
        ensureLoadedLocked()
        val before = _plugins.value.size
        _plugins.value = _plugins.value.filterNot { it.manifest.id == id }
        val changed = before != _plugins.value.size
        if (changed) saveLocked()
        changed
    }

    private fun ensureLoadedLocked() {
        if (!loaded) {
            if (storeFile.isFile) {
                runCatching { _plugins.value = json.decodeFromString<List<InstalledPlugin>>(storeFile.readText()) }
            }
            loaded = true
        }
    }

    private fun saveLocked() {
        storeFile.parentFile?.mkdirs()
        val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
        tmp.writeText(json.encodeToString(_plugins.value))
        tmp.renameTo(storeFile)
    }
}

object PluginEngine {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val ID = Regex("""^[a-z0-9][a-z0-9\-]{1,48}$""")
    private val TOOL = Regex("""^[a-z][a-z0-9_]{1,48}$""")
    private val PLACEHOLDER = Regex("""\{\{[A-Za-z0-9_]+\}\}""")

    fun parseManifest(text: String): PluginManifest {
        require(text.length <= 64_000) { "plugin manifest is too large" }
        val manifest = try {
            json.decodeFromString<PluginManifest>(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("invalid plugin JSON: ${e.message}")
        }
        validate(manifest)
        return manifest
    }

    fun validate(manifest: PluginManifest) {
        require(ID.matches(manifest.id)) { "plugin id must be lowercase letters/numbers/hyphen" }
        require(manifest.name.isNotBlank() && manifest.name.length <= 80) { "plugin name is required" }
        require(manifest.version.isNotBlank() && manifest.version.length <= 30) { "plugin version is required" }
        require(manifest.tools.isNotEmpty() && manifest.tools.size <= 12) { "plugin must declare 1-12 tools" }
        val names = mutableSetOf<String>()
        manifest.tools.forEach { tool ->
            require(TOOL.matches(tool.name)) { "invalid tool name ${tool.name}" }
            require(names.add(tool.name)) { "duplicate tool name ${tool.name}" }
            require(tool.description.isNotBlank() && tool.description.length <= 500) { "tool ${tool.name} needs a concise description" }
            require(tool.command.isNotBlank() && tool.command.length <= 8_000) { "tool ${tool.name} command is empty or too large" }
            require(!tool.command.contains('\u0000')) { "tool ${tool.name} contains NUL" }
            require(tool.timeoutSec in 1..600) { "tool ${tool.name} timeout must be 1-600 seconds" }
            PLACEHOLDER.findAll(tool.command).forEach { match ->
                require(match.value == "{{input}}") { "unsupported placeholder ${match.value}; only {{input}} is supported" }
            }
        }
    }

    fun exposedName(pluginId: String, toolName: String): String = "plugin_${pluginId.replace('-', '_')}_$toolName"

    fun renderCommand(template: String, input: String): String {
        val escapedInput = RemoteServerStore.shellQuote(input)
        return if (template.contains("{{input}}")) {
            template.replace("{{input}}", escapedInput)
        } else {
            require(input.isBlank()) { "this plugin tool does not accept input because its command has no {{input}} placeholder" }
            template
        }
    }
}

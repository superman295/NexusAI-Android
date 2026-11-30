package com.phoneuse.agent

import com.phoneuse.files.AdvancedFileTools
import com.phoneuse.model.ToolSpec
import com.phoneuse.plugins.InstalledPlugin
import com.phoneuse.plugins.PluginEngine
import com.phoneuse.plugins.PluginStore
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import com.phoneuse.termux.CommandRiskLevel
import com.phoneuse.termux.TermuxCommandBridge
import com.phoneuse.termux.TermuxCommandRequest
import com.phoneuse.termux.TermuxRiskClassifier
import kotlinx.serialization.json.JsonObject

/** Initial installable plugin system: signed trust is not claimed; every install/run is explicit and audited. */
internal class PluginModule(
    private val store: PluginStore,
    private val files: AdvancedFileTools,
    private val termux: TermuxCommandBridge,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec>
        get() = SPECS + store.plugins.value.filter { it.enabled }.flatMap { plugin ->
            plugin.manifest.tools.map { tool ->
                ToolSpec(
                    PluginEngine.exposedName(plugin.manifest.id, tool.name),
                    "Plugin ${plugin.manifest.name}: ${tool.description}",
                    schema(
                        props = mapOf(
                            "input" to prop("string", "Input substituted into {{input}} after safe shell quoting; must be blank if the template has no placeholder."),
                            "working_dir" to prop("string", "Optional Termux working directory."),
                            "timeout_sec" to prop("integer", "Optional timeout override."),
                        ),
                    ),
                )
            }
        }

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when {
                name == "plugin_list" -> ok(listPlugins())
                name == "plugin_install" -> install(args.requireStr("manifest_json"))
                name == "plugin_install_file" -> install(files.resolve(args.requireStr("path")).readText(Charsets.UTF_8))
                name == "plugin_enable" -> setEnabled(args, true)
                name == "plugin_disable" -> setEnabled(args, false)
                name == "plugin_delete" -> delete(args)
                name.startsWith("plugin_") -> runPluginTool(name, args)
                else -> fail("unknown tool $name")
            }
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        } catch (e: Exception) {
            fail(e.message ?: "plugin error")
        }
    }

    private suspend fun listPlugins(): String {
        val plugins = store.load()
        if (plugins.isEmpty()) return "No plugins installed. Install a validated JSON manifest with plugin_install or plugin_install_file."
        return plugins.joinToString("\n") { p ->
            "[${p.manifest.id}] ${p.manifest.name} v${p.manifest.version} enabled=${p.enabled} tools=" +
                p.manifest.tools.joinToString(",") { PluginEngine.exposedName(p.manifest.id, it.name) }
        }
    }

    private suspend fun install(manifestJson: String): ToolResult {
        val manifest = PluginEngine.parseManifest(manifestJson)
        val warning = buildString {
            append("Install plugin ${manifest.name} v${manifest.version} (${manifest.id})? It can execute these Termux command templates when its tools run:\n")
            manifest.tools.forEach { append("- ${it.name}: ${it.command.take(300)}\n") }
            append("Install only plugins you trust. Commands are shown and risky execution still asks confirmation.")
        }
        if (!gate.confirm(RiskCategory.CHANGE, warning)) return declined()
        val installed = store.install(manifestJson)
        audit?.record("PLUGIN", "install", "${manifest.id} tools=${manifest.tools.size}")
        return ok("Installed and enabled plugin ${manifest.name}. Its tools are available from the next agent run: " + manifest.tools.joinToString(", ") { PluginEngine.exposedName(manifest.id, it.name) })
    }

    private suspend fun setEnabled(args: JsonObject, enabled: Boolean): ToolResult {
        val id = args.requireStr("plugin_id")
        if (!gate.confirm(RiskCategory.CHANGE, "${if (enabled) "Enable" else "Disable"} plugin $id?")) return declined()
        val changed = store.setEnabled(id, enabled)
        audit?.record("PLUGIN", if (enabled) "enable" else "disable", id, allowed = changed)
        return if (changed) ok("Plugin $id ${if (enabled) "enabled" else "disabled"}.") else fail("plugin not found: $id")
    }

    private suspend fun delete(args: JsonObject): ToolResult {
        val id = args.requireStr("plugin_id")
        if (!gate.confirm(RiskCategory.DELETE, "Delete plugin $id and remove its dynamic tools?")) return declined()
        val changed = store.delete(id)
        audit?.record("PLUGIN", "delete", id, allowed = changed)
        return if (changed) ok("Deleted plugin $id.") else fail("plugin not found: $id")
    }

    private suspend fun runPluginTool(name: String, args: JsonObject): ToolResult {
        val found = findTool(name) ?: return fail("plugin tool not found or disabled: $name")
        val (plugin, tool) = found
        val input = args.str("input").orEmpty()
        val command = PluginEngine.renderCommand(tool.command, input)
        val risk = TermuxRiskClassifier.classify(command)
        if (!confirmForRisk(risk, "Run plugin ${plugin.manifest.name}/${tool.name} with command: $command")) return declined()
        val timeout = (args.int("timeout_sec") ?: tool.timeoutSec).coerceIn(1, 600)
        val result = termux.execute(
            TermuxCommandRequest(
                command = command,
                workingDir = args.str("working_dir").orEmpty(),
                timeoutMs = timeout * 1000L,
            ),
        )
        audit?.record("PLUGIN", "run_$name", "exit=${result.exitCode}")
        return ok(result.formatForAgent())
    }

    private suspend fun findTool(name: String): Pair<InstalledPlugin, com.phoneuse.plugins.PluginToolDecl>? {
        store.load()
        return store.plugins.value.filter { it.enabled }.firstNotNullOfOrNull { plugin ->
            plugin.manifest.tools.firstOrNull { PluginEngine.exposedName(plugin.manifest.id, it.name) == name }?.let { plugin to it }
        }
    }

    private suspend fun confirmForRisk(risk: CommandRiskLevel, description: String): Boolean = when (risk) {
        CommandRiskLevel.SAFE -> true
        CommandRiskLevel.MODIFY -> gate.confirm(RiskCategory.CHANGE, description)
        CommandRiskLevel.INSTALL -> gate.confirm(RiskCategory.CHANGE, "Plugin requests package installation/change. $description")
        CommandRiskLevel.DESTRUCTIVE -> gate.confirm(RiskCategory.DELETE, "Plugin requests potentially destructive operation. $description")
    }

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("plugin_list", "List installed declarative plugins, enabled state, and dynamic tool names.", schema()),
            ToolSpec("plugin_install", "Install a plugin JSON manifest after validation and explicit user confirmation. Manifest commands run through Termux and are audited.", schema(required = listOf("manifest_json"), props = mapOf("manifest_json" to prop("string", "Complete plugin JSON manifest.")))),
            ToolSpec("plugin_install_file", "Install a plugin JSON manifest from a file inside authorized storage.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Manifest JSON file path.")))),
            ToolSpec("plugin_enable", "Enable an installed plugin after confirmation.", schema(required = listOf("plugin_id"), props = mapOf("plugin_id" to prop("string", "Plugin id.")))),
            ToolSpec("plugin_disable", "Disable a plugin after confirmation so its tools are no longer offered or runnable.", schema(required = listOf("plugin_id"), props = mapOf("plugin_id" to prop("string", "Plugin id.")))),
            ToolSpec("plugin_delete", "Delete an installed plugin after confirmation.", schema(required = listOf("plugin_id"), props = mapOf("plugin_id" to prop("string", "Plugin id.")))),
        )
    }
}

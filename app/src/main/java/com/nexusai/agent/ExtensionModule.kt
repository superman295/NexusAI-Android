package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.plugins.ExtensionHealth
import com.nexusai.plugins.PluginStore
import com.nexusai.remote.RemoteServerStore
import com.nexusai.security.AuditLogStore
import com.nexusai.skills.AgentSkillStore
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandRequest
import kotlinx.serialization.json.JsonObject

/** Unified operational health for plugins and SKILL.md extensions: collisions, dependencies, dynamic tool counts. */
internal class ExtensionModule(
    private val plugins: PluginStore,
    private val skills: AgentSkillStore,
    private val termux: TermuxCommandBridge,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "extension_health" -> ok(health())
            "extension_inventory" -> ok(inventory())
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: e.toString())
    }

    private suspend fun health(): String {
        val pluginList = plugins.load()
        val skillList = skills.load()
        val probe = probeDependencies(skillList)
        val report = ExtensionHealth.analyze(pluginList, skillList, probe)
        audit?.record("EXTENSION", "health", "plugins=${report.enabledPluginCount}/${report.pluginCount} skills=${report.enabledSkillCount}/${report.skillCount} collisions=${report.toolNameCollisions.size}")
        return report.render()
    }

    private suspend fun inventory(): String {
        val pluginList = plugins.load()
        val skillList = skills.load()
        return buildString {
            append("NEXUS Extensions inventory\n")
            append("Plugins (${pluginList.size}):\n")
            if (pluginList.isEmpty()) append("- none installed\n") else pluginList.forEach { p ->
                append("- ${p.manifest.id} v${p.manifest.version} enabled=${p.enabled}; tools=").append(p.manifest.tools.joinToString(",") { it.name }).append('\n')
            }
            append("Agent Skills (${skillList.size}):\n")
            if (skillList.isEmpty()) append("- none installed") else skillList.forEach { s ->
                append("- ${s.manifest.id} v${s.manifest.version} enabled=${s.enabled}; deps=").append(s.manifest.dependencies.joinToString("/").ifBlank { "none" })
                    .append("; files=").append(s.files.size).append("; remoteRecommended=").append(s.manifest.remoteRecommended).append('\n')
            }
            append("\nSelection model: full instructions/tools are loaded dynamically by relevance/search_tools; they are not all sent to every model request.")
        }.trimEnd()
    }

    /** Runs one fixed read-only shell probe. Dependency names are normalized aliases and shell-quoted; no user input is interpolated raw. */
    private suspend fun probeDependencies(skillList: List<com.nexusai.skills.InstalledAgentSkill>): Set<String>? =
        ExtensionHealth.probe(termux, skillList)

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        val SPECS = listOf(
            ToolSpec("extension_inventory", "Inventory installed declarative plugins and Agent Skills with versions, dependencies, dynamic tools and progressive-loading notes.", obj()),
            ToolSpec("extension_health", "Analyze extension conflicts, duplicate dynamic tool names, disabled namespaces, remote recommendations and dependency availability through a read-only Termux probe.", obj()),
        )
    }
}

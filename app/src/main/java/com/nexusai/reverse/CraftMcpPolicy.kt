package com.nexusai.reverse

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Conservative first-integration policy for Craft MCP tools reachable from the agent. */
object CraftMcpPolicy {
    val SAFE_TOOLSETS = setOf("android", "native", "formats", "java", "managed", "database")

    private val ALLOWED_PREFIXES = listOf(
        "android_", "native_", "formats_", "java_", "managed_", "database_", "game_",
        "core_evidence", "core_target", "core_archives",
    )
    private val FILESYSTEM_KEYS = setOf("path", "input", "output", "target", "project")
    private val BLOCKED_PREFIXES = listOf(
        "adb_", "frida_", "runtime_", "browser_", "web_", "setup_", "build_", "rebuild_", "javascript_",
    )

    fun isAllowedTool(tool: String): Boolean {
        if (BLOCKED_PREFIXES.any { tool.startsWith(it) }) return false
        return ALLOWED_PREFIXES.any { tool.startsWith(it) }
    }

    /** Filesystem-like MCP arguments stay inside the controlled case workspace; archive-internal `file` paths are exempt. */
    fun validatePaths(caseId: String, args: JsonObject): String? {
        val root = CraftCliCommands.casePath(caseId) + "/"
        for ((key, value) in args) {
            if (key == "file") continue
            if (key !in FILESYSTEM_KEYS) continue
            val path = (value as? JsonPrimitive)?.contentOrNull ?: continue
            if (!path.startsWith(root)) {
                return "MCP filesystem argument '$key' must stay inside the controlled case workspace $root. Stage inputs with craft_analyze/craft_compare first; archive-internal file names are not filesystem paths."
            }
        }
        return null
    }
}

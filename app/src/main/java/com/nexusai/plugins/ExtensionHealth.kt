package com.nexusai.plugins

import com.nexusai.skills.InstalledAgentSkill

data class ExtensionHealthReport(
    val pluginCount: Int,
    val enabledPluginCount: Int,
    val skillCount: Int,
    val enabledSkillCount: Int,
    val dynamicToolCount: Int,
    val toolNameCollisions: List<String>,
    val namespaceWarnings: List<String>,
    val missingDependencies: Map<String, List<String>>,
    val unknownDependencies: Map<String, List<String>>,
    val dependencyProbeAvailable: Boolean,
    val remoteRecommended: List<String>,
) {
    fun render(): String = buildString {
        val pt = java.util.Locale.getDefault().language.startsWith("pt")
        fun tr(en: String, ptText: String) = if (pt) ptText else en
        append(tr("Extension health", "Saúde das extensões")).append(": plugins=$enabledPluginCount/$pluginCount ").append(tr("enabled", "ativos")).append(", skills=$enabledSkillCount/$skillCount ").append(tr("enabled", "ativas")).append(", dynamicTools=$dynamicToolCount\n")
        append(tr("Dependency probe", "Sonda de dependências")).append(": ").append(if (dependencyProbeAvailable) tr("available", "disponível") else tr("unavailable; install/start the Termux bridge for exact checks", "indisponível; instale/inicie a ponte Termux para verificação exata")).append('\n')
        if (toolNameCollisions.isNotEmpty()) append(tr("Tool name collisions", "Colisões de nomes de ferramentas")).append(":\n").append(toolNameCollisions.joinToString("\n") { "- $it" }).append('\n')
        if (namespaceWarnings.isNotEmpty()) append(tr("Namespace warnings", "Avisos de namespace")).append(":\n").append(namespaceWarnings.joinToString("\n") { "- $it" }).append('\n')
        if (missingDependencies.isNotEmpty()) append(tr("Missing dependencies", "Dependências ausentes")).append(":\n").append(missingDependencies.entries.joinToString("\n") { (id, deps) -> "- $id: ${deps.joinToString(", ")}" }).append('\n')
        if (unknownDependencies.isNotEmpty()) append(tr("Unchecked/unknown dependencies", "Dependências desconhecidas/não verificadas")).append(":\n").append(unknownDependencies.entries.joinToString("\n") { (id, deps) -> "- $id: ${deps.joinToString(", ")}" }).append('\n')
        if (remoteRecommended.isNotEmpty()) append(tr("Remote execution recommended for", "Execução remota recomendada para")).append(": ").append(remoteRecommended.joinToString(", ")).append('\n')
        if (toolNameCollisions.isEmpty() && missingDependencies.isEmpty() && namespaceWarnings.isEmpty()) append(tr("No collisions or confirmed missing dependencies detected.", "Nenhuma colisão ou dependência ausente confirmada detectada."))
    }.trimEnd()
}

/** Pure analysis for the unified Extensions center; dependency probing is injected so it is unit-testable offline. */
object ExtensionHealth {
    private val aliases = mapOf(
        "python" to listOf("python3", "python"),
        "python3" to listOf("python3", "python"),
        "node" to listOf("node", "nodejs"),
        "nodejs" to listOf("node", "nodejs"),
        "npm" to listOf("npm"),
        "typescript" to listOf("tsc", "npm", "node"),
        "javascript" to listOf("node", "nodejs"),
        "cpp" to listOf("clang++", "g++"),
        "c++" to listOf("clang++", "g++"),
        "clang" to listOf("clang"),
        "cmake" to listOf("cmake"),
        "ffmpeg" to listOf("ffmpeg"),
        "ffprobe" to listOf("ffprobe"),
        "git" to listOf("git"),
        "blender" to listOf("blender"),
        "playwright" to listOf("playwright", "npx"),
        "remotion" to listOf("remotion", "npx"),
        "opencv" to listOf("python3", "python"),
        "whisper" to listOf("whisper", "whisper-cli", "python3"),
        "piper" to listOf("piper"),
        "elevenlabs" to listOf("python3", "curl"),
    )

    fun analyze(
        plugins: List<InstalledPlugin>,
        skills: List<InstalledAgentSkill>,
        availableCommands: Set<String>?,
    ): ExtensionHealthReport {
        val enabledPlugins = plugins.filter { it.enabled }
        val enabledSkills = skills.filter { it.enabled }
        val toolOwners = HashMap<String, MutableList<String>>()
        enabledPlugins.forEach { plugin ->
            plugin.manifest.tools.forEach { tool ->
                toolOwners.getOrPut(PluginEngine.exposedName(plugin.manifest.id, tool.name)) { mutableListOf() }.add(plugin.manifest.id)
            }
        }
        val collisions = toolOwners.filterValues { it.size > 1 }.map { (tool, owners) -> "$tool -> ${owners.joinToString(", ")}" }.sorted()
        val pt = java.util.Locale.getDefault().language.startsWith("pt")
        fun tr(en: String, ptText: String) = if (pt) ptText else en
        val warnings = mutableListOf<String>()
        val pluginIds = enabledPlugins.map { it.manifest.id }.toSet()
        val skillIds = enabledSkills.map { it.manifest.id }.toSet()
        (pluginIds intersect skillIds).forEach { warnings += tr("plugin and skill share id '$it'; keep names distinct to avoid operator confusion", "plugin e skill compartilham o id '$it'; use nomes distintos para evitar confusão operacional") }
        plugins.filter { !it.enabled }.forEach { warnings += tr("plugin '${it.manifest.id}' is disabled; its dynamic tools are intentionally unavailable", "plugin '${it.manifest.id}' está desativado; suas ferramentas dinâmicas ficam intencionalmente indisponíveis") }
        skills.filter { !it.enabled }.forEach { warnings += tr("skill '${it.manifest.id}' is disabled; instructions/scripts will not be offered", "skill '${it.manifest.id}' está desativada; instruções/scripts não serão oferecidos") }

        val missing = linkedMapOf<String, List<String>>()
        val unknown = linkedMapOf<String, List<String>>()
        enabledSkills.forEach { skill ->
            val deps = skill.manifest.dependencies.map { it.trim().lowercase() }.filter { it.isNotBlank() }.distinct()
            if (deps.isEmpty()) return@forEach
            if (availableCommands == null) {
                unknown[skill.manifest.id] = deps
            } else {
                val miss = deps.filterNot { depAvailable(it, availableCommands) }
                if (miss.isNotEmpty()) missing[skill.manifest.id] = miss
            }
        }
        return ExtensionHealthReport(
            pluginCount = plugins.size,
            enabledPluginCount = enabledPlugins.size,
            skillCount = skills.size,
            enabledSkillCount = enabledSkills.size,
            dynamicToolCount = toolOwners.size,
            toolNameCollisions = collisions,
            namespaceWarnings = warnings.sorted(),
            missingDependencies = missing,
            unknownDependencies = unknown,
            dependencyProbeAvailable = availableCommands != null,
            remoteRecommended = enabledSkills.filter { it.manifest.remoteRecommended }.map { it.manifest.id }.sorted(),
        )
    }

    fun depAvailable(dep: String, commands: Set<String>): Boolean {
        val normalized = dep.trim().lowercase()
        val candidates = aliases[normalized] ?: listOf(normalized)
        return candidates.any { it in commands }
    }

    fun allDependencyCommands(skills: List<InstalledAgentSkill>): Set<String> =
        skills.filter { it.enabled }.flatMap { it.manifest.dependencies }.flatMap { dep ->
            val normalized = dep.trim().lowercase()
            aliases[normalized] ?: listOf(normalized)
        }.toSet()

    /** Read-only Termux dependency probe; null means the bridge is unavailable, not that dependencies are absent. */
    suspend fun probe(termux: com.nexusai.termux.TermuxCommandBridge, skills: List<InstalledAgentSkill>): Set<String>? {
        val commands = allDependencyCommands(skills)
        if (commands.isEmpty()) return emptySet()
        if (commands.size > 40) return null
        val quoted = commands.sorted().joinToString(" ") { com.nexusai.remote.RemoteServerStore.shellQuote(it) }
        val shell = "for c in $quoted; do if command -v \"${'$'}c\" >/dev/null 2>&1; then echo \"${'$'}c\"; fi; done"
        val result = runCatching {
            termux.execute(com.nexusai.termux.TermuxCommandRequest(command = shell, timeoutMs = 30_000))
        }.getOrElse { return null }
        if (!result.isSuccess) return null
        return result.stdout.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toSet()
    }
}

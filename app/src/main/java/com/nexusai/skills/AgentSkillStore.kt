package com.nexusai.skills

import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Durable SKILL.md package manager. Packages are data/scripts, not executable Android code, so no APK rebuild is needed. */
class AgentSkillStore(
    private val rootDir: File,
    private val indexFile: File = File(rootDir, "skills_index.json"),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()
    private val _skills = MutableStateFlow<List<InstalledAgentSkill>>(emptyList())
    val skills: StateFlow<List<InstalledAgentSkill>> = _skills.asStateFlow()
    private var loaded = false

    suspend fun load(): List<InstalledAgentSkill> = mutex.withLock {
        ensureLoaded()
        _skills.value
    }

    suspend fun installPackage(sourceDir: File, source: String): InstalledAgentSkill = mutex.withLock {
        ensureLoaded()
        val skillFile = File(sourceDir, "SKILL.md")
        require(skillFile.isFile) { "SKILL.md not found in ${sourceDir.absolutePath}" }
        val parsed = AgentSkillParser.parse(skillFile.readText(Charsets.UTF_8), source)
        val dir = File(rootDir, parsed.id)
        if (dir.exists()) dir.deleteRecursively()
        dir.mkdirs()
        sourceDir.walkTopDown().filter { it.isFile }.forEach { file ->
            val rel = file.relativeTo(sourceDir).invariantSeparatorsPath
            require(!rel.startsWith("../") && !rel.contains("/../")) { "unsafe path $rel" }
            require(file.length() <= 2_000_000) { "skill file too large: $rel" }
            val target = File(dir, rel)
            target.parentFile?.mkdirs()
            file.copyTo(target, overwrite = true)
        }
        val files = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }.toList().sorted().take(200)
        val entry = InstalledAgentSkill(
            manifest = parsed,
            enabled = true,
            instructions = skillFile.readText(Charsets.UTF_8).take(80_000),
            files = files,
            installedAtMs = now(),
            updatedAtMs = now(),
        )
        upsertLocked(entry)
        entry
    }

    suspend fun installMarkdown(markdown: String, source: String): InstalledAgentSkill = mutex.withLock {
        ensureLoaded()
        val parsed = AgentSkillParser.parse(markdown, source)
        val dir = File(rootDir, parsed.id)
        dir.mkdirs()
        File(dir, "SKILL.md").writeText(markdown, Charsets.UTF_8)
        val entry = InstalledAgentSkill(parsed, true, markdown.take(80_000), listOf("SKILL.md"), now(), now())
        upsertLocked(entry)
        entry
    }

    suspend fun setEnabled(id: String, enabled: Boolean): Boolean = mutex.withLock {
        ensureLoaded()
        var found = false
        _skills.value = _skills.value.map {
            if (it.manifest.id == id) { found = true; it.copy(enabled = enabled, updatedAtMs = now()) } else it
        }
        if (found) save()
        found
    }

    suspend fun delete(id: String): Boolean = mutex.withLock {
        ensureLoaded()
        val before = _skills.value.size
        _skills.value = _skills.value.filterNot { it.manifest.id == id }
        val changed = before != _skills.value.size
        if (changed) {
            File(rootDir, id).deleteRecursively()
            save()
        }
        changed
    }

    fun skillDir(id: String): File = File(rootDir, id)

    private fun upsertLocked(entry: InstalledAgentSkill) {
        _skills.value = (_skills.value.filterNot { it.manifest.id == entry.manifest.id } + entry).sortedBy { it.manifest.name.lowercase() }
        save()
    }

    private fun ensureLoaded() {
        if (!loaded) {
            rootDir.mkdirs()
            if (indexFile.isFile) runCatching { _skills.value = json.decodeFromString(indexFile.readText()) }
            loaded = true
        }
    }

    private fun save() {
        indexFile.parentFile?.mkdirs()
        val tmp = File(indexFile.parentFile, indexFile.name + ".tmp")
        tmp.writeText(json.encodeToString(_skills.value))
        tmp.renameTo(indexFile)
    }
}

object AgentSkillParser {
    private val ID = Regex("^[a-z0-9][a-z0-9-]{1,60}$")

    /** Parses YAML-ish frontmatter plus markdown body. Unknown metadata is ignored; malformed ids get a safe slug. */
    fun parse(markdown: String, source: String = ""): AgentSkillManifest {
        require(markdown.length in 20..120_000) { "SKILL.md size must be 20..120000 chars" }
        val fm = Regex("\\A---\\s*\\n(.*?)\\n---\\s*\\n", RegexOption.DOT_MATCHES_ALL).find(markdown)?.groupValues?.get(1).orEmpty()
        fun meta(key: String): String = Regex("(?m)^${Regex.escape(key)}\\s*:\\s*(.+)$").find(fm)?.groupValues?.get(1)?.trim()?.trim('"', '\'').orEmpty()
        val title = meta("name").ifBlank {
            Regex("(?m)^#\\s+(.+)$").find(markdown)?.groupValues?.get(1)?.trim().orEmpty().ifBlank { "agent-skill" }
        }
        val id = meta("id").ifBlank { title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-') }
        require(ID.matches(id)) { "invalid skill id $id" }
        val deps = meta("dependencies").split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val tags = meta("tags").split(',', ';').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return AgentSkillManifest(
            id = id,
            name = title,
            version = meta("version").ifBlank { "1.0.0" },
            description = meta("description"),
            author = meta("author"),
            source = source,
            dependencies = deps,
            tags = tags,
            testCommand = meta("test_command").ifBlank { "sh check.sh" },
            remoteRecommended = meta("remote_recommended").equals("true", true),
        )
    }

    fun extractZip(bytes: ByteArray, dest: File, preferredSkillDir: String = ""): File {
        require(bytes.size <= 25_000_000) { "skill archive too large" }
        dest.deleteRecursively(); dest.mkdirs()
        var firstSkillDir: File? = null
        var preferredMatch: File? = null
        val preferred = preferredSkillDir.trim('/')
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name.replace('\\', '/')
                if (name.contains("../") || name.startsWith("/")) continue
                val out = File(dest, name)
                if (e.isDirectory) { out.mkdirs(); continue }
                if (e.size > 2_000_000) continue
                out.parentFile?.mkdirs()
                out.outputStream().use { zip.copyTo(it) }
                if (out.name == "SKILL.md") {
                    if (firstSkillDir == null) firstSkillDir = out.parentFile
                    val normalized = out.parentFile.relativeTo(dest).invariantSeparatorsPath
                    if (preferred.isNotBlank() && (normalized == preferred || normalized.endsWith("/$preferred"))) preferredMatch = out.parentFile
                }
            }
        }
        return preferredMatch ?: firstSkillDir ?: throw IllegalArgumentException("archive contains no SKILL.md")
    }
}

package com.nexusai.evolution

import com.nexusai.autonomy.AutonomyController
import com.nexusai.github.GitHubClient
import com.nexusai.plugins.PluginManifest
import com.nexusai.plugins.PluginStore
import com.nexusai.plugins.PluginToolDecl
import com.nexusai.remote.RemoteServerStore
import com.nexusai.security.AuditLogStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Hard-coded immutable guard protecting the NEXUS security core from autonomous modification.
 */
object SecurityCoreGuard {
    private val PROTECTED_PATH_FRAGMENTS = listOf(
        "security/",
        "auth/",
        "risk/",
        "autonomy/",
        "evolution/",
        "SelfEvolutionEngine",
        "SecurityCoreGuard",
        "AndroidManifest.xml",
        "SettingsStore.kt",
        "SecretBox",
        "keystore",
        "proguard",
    )

    private val DANGEROUS_COMMAND_PATTERNS = listOf(
        Regex("""\bpm\s+grant\b""", RegexOption.IGNORE_CASE),
        Regex("""\bsettings\s+put\s+secure\b""", RegexOption.IGNORE_CASE),
        Regex("""\brm\s+-rf\s+/(?:\s|$)"""),
        Regex("""\bchmod\s+777\b"""),
    )

    fun validateNativePath(repoRelativePath: String): String? {
        val norm = repoRelativePath.replace('\\', '/').trimStart('/')
        if (norm.contains("..")) return "Path traversal is forbidden: $repoRelativePath"
        val hit = PROTECTED_PATH_FRAGMENTS.firstOrNull { norm.contains(it, ignoreCase = true) }
        if (hit != null) {
            return "BLOCKED by SecurityCoreGuard: autonomous modification of protected path '$repoRelativePath' (matched '$hit') is forbidden."
        }
        return null
    }

    fun validateDynamicScript(commandOrScript: String): String? {
        val hit = DANGEROUS_COMMAND_PATTERNS.firstOrNull { it.containsMatchIn(commandOrScript) }
        if (hit != null) {
            return "BLOCKED by SecurityCoreGuard: script contains forbidden privilege/security command."
        }
        return null
    }
}

@Serializable
data class DynamicExtensionVersion(
    val version: Int,
    val description: String,
    val commandTemplate: String,
    val scriptContent: String = "",
    val testCommand: String = "",
    val lastTestPassed: Boolean = false,
    val lastTestOutput: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Serializable
data class DynamicExtensionRecord(
    val id: String,
    val name: String,
    val kind: String = "tool", // tool, skill, script, automation
    val activeVersion: Int = 1,
    val versions: List<DynamicExtensionVersion> = emptyList(),
    val scriptPath: String = "",
    val enabled: Boolean = true,
)

@Serializable
data class NativeUpdateProposal(
    val id: String = "nat_${UUID.randomUUID().toString().take(8)}",
    val repo: String,
    val branch: String,
    val summary: String,
    val files: List<String>,
    val status: String, // CREATED, CI_TRIGGERED, BLOCKED_SECURITY, FAILED
    val detail: String,
    val requiresUserInstallApproval: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Serializable
private data class EvolutionSnapshot(
    val extensions: List<DynamicExtensionRecord> = emptyList(),
    val nativeProposals: List<NativeUpdateProposal> = emptyList(),
)

/**
 * Self-Improvement Engine:
 * 1) Non-APK evolution: creates, versions, tests, installs, and rolls back dynamic tools/skills/scripts
 *    inside Nexus's runtime workspace and PluginStore without rebuilding the APK.
 * 2) Native GitHub evolution: when native code is truly required, validates paths against SecurityCoreGuard,
 *    creates a branch, commits changes, and triggers CI for user-authorized installation.
 */
class SelfEvolutionEngine(
    private val storeFile: File,
    private val scriptsDir: File,
    private val pluginStore: PluginStore,
    private val auditStore: AuditLogStore,
    private val autonomy: AutonomyController,
    private val commandRunner: suspend (command: String, workdir: File) -> Pair<Int, String>,
    private val github: GitHubClient? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val lock = Any()

    private fun readSnap(): EvolutionSnapshot = synchronized(lock) {
        if (!storeFile.isFile) return EvolutionSnapshot()
        runCatching { json.decodeFromString<EvolutionSnapshot>(storeFile.readText()) }
            .getOrDefault(EvolutionSnapshot())
    }

    private fun writeSnap(snap: EvolutionSnapshot) = synchronized(lock) {
        storeFile.parentFile?.mkdirs()
        storeFile.writeText(json.encodeToString(snap))
    }

    fun listExtensions(): List<DynamicExtensionRecord> = readSnap().extensions

    fun listNativeProposals(): List<NativeUpdateProposal> = readSnap().nativeProposals

    /**
     * Creates or upgrades a versioned dynamic extension (tool/skill/script/automation) without APK rebuild.
     * Preserves all previous versions for instant rollback.
     */
    suspend fun createOrUpgradeExtension(
        id: String,
        name: String,
        kind: String = "tool",
        description: String,
        commandTemplate: String,
        scriptContent: String = "",
        scriptFileName: String = "",
        testCommand: String = "",
    ): DynamicExtensionRecord {
        autonomy.checkAllowed("self_evolution", "create_extension:$id")?.let { throw SecurityException(it) }
        SecurityCoreGuard.validateDynamicScript(commandTemplate)?.let {
            auditStore.record("evolution", "blocked_script", it, allowed = false)
            throw SecurityException(it)
        }
        if (scriptContent.isNotBlank()) {
            SecurityCoreGuard.validateDynamicScript(scriptContent)?.let {
                auditStore.record("evolution", "blocked_script", it, allowed = false)
                throw SecurityException(it)
            }
        }

        val safeId = id.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "ext_${UUID.randomUUID().toString().take(6)}" }
        scriptsDir.mkdirs()
        val extDir = File(scriptsDir, safeId).apply { mkdirs() }
        val snap = readSnap()
        val existing = snap.extensions.firstOrNull { it.id == safeId }
        val nextVer = (existing?.versions?.maxOfOrNull { it.version } ?: 0) + 1

        var scriptPath = existing?.scriptPath.orEmpty()
        if (scriptContent.isNotBlank()) {
            val fname = scriptFileName.ifBlank { "run.py" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val file = File(extDir, fname)
            file.writeText(scriptContent)
            File(extDir, "v${nextVer}_$fname").writeText(scriptContent)
            scriptPath = file.absolutePath
        }

        val verEntry = DynamicExtensionVersion(
            version = nextVer,
            description = description.trim(),
            commandTemplate = commandTemplate.trim(),
            scriptContent = scriptContent,
            testCommand = testCommand.trim(),
            createdAtMs = now(),
        )
        val record = DynamicExtensionRecord(
            id = safeId,
            name = name.trim(),
            kind = kind.trim().lowercase(),
            activeVersion = nextVer,
            versions = (existing?.versions.orEmpty() + verEntry).takeLast(15),
            scriptPath = scriptPath,
            enabled = true,
        )
        writeSnap(snap.copy(extensions = snap.extensions.filterNot { it.id == safeId } + record))
        syncToPluginStore(record, verEntry)
        auditStore.record("evolution", "create_extension", "id=$safeId v$nextVer kind=$kind", allowed = true)
        return record
    }

    /** Executes the extension's real test command and records verifiable pass/fail evidence. */
    suspend fun testExtension(id: String): Pair<Boolean, String> {
        autonomy.checkAllowed("evolution_test", "test:$id")?.let { throw SecurityException(it) }
        val snap = readSnap()
        val ext = snap.extensions.firstOrNull { it.id == id } ?: return false to "Extension '$id' not found"
        val ver = ext.versions.firstOrNull { it.version == ext.activeVersion } ?: return false to "Active version missing"
        val cmd = ver.testCommand.ifBlank { ver.commandTemplate }
        SecurityCoreGuard.validateDynamicScript(cmd)?.let { throw SecurityException(it) }
        val workdir = File(scriptsDir, ext.id).apply { mkdirs() }
        val (exitCode, output) = commandRunner(cmd, workdir)
        val passed = exitCode == 0
        val updatedVer = ver.copy(lastTestPassed = passed, lastTestOutput = output.take(2000))
        val updatedExt = ext.copy(versions = ext.versions.map { if (it.version == ver.version) updatedVer else it })
        writeSnap(snap.copy(extensions = snap.extensions.filterNot { it.id == id } + updatedExt))
        auditStore.record("evolution", "test_extension", "id=$id v${ver.version} passed=$passed exit=$exitCode", allowed = passed)
        return passed to "exit_code=$exitCode\n$output"
    }

    /** Rolls back a dynamic extension to a previous version (default: activeVersion - 1) and restores its script + plugin spec. */
    suspend fun rollbackExtension(id: String, targetVersion: Int? = null): DynamicExtensionRecord {
        val snap = readSnap()
        val ext = snap.extensions.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Extension '$id' not found")
        val target = targetVersion ?: ext.versions.map { it.version }.filter { it < ext.activeVersion }.maxOrNull()
            ?: throw IllegalStateException("No previous version available to roll back '$id'")
        val ver = ext.versions.firstOrNull { it.version == target }
            ?: throw IllegalArgumentException("Version $target not found for '$id'")

        if (ver.scriptContent.isNotBlank() && ext.scriptPath.isNotBlank()) {
            File(ext.scriptPath).apply {
                parentFile?.mkdirs()
                writeText(ver.scriptContent)
            }
        }
        val restored = ext.copy(activeVersion = target)
        writeSnap(snap.copy(extensions = snap.extensions.filterNot { it.id == id } + restored))
        syncToPluginStore(restored, ver)
        auditStore.record("evolution", "rollback", "id=$id rolled back to v$target", allowed = true)
        return restored
    }

    /**
     * Native GitHub self-update workflow for changes requiring Kotlin/Android code.
     * Strictly enforces SecurityCoreGuard on every file path and requires user authorization before installing any APK.
     */
    suspend fun proposeNativeUpdate(
        owner: String,
        repo: String,
        baseBranch: String,
        newBranch: String,
        summary: String,
        fileEdits: Map<String, String>,
        triggerCiWorkflow: String? = "ci.yml",
        userApproved: Boolean = false,
    ): NativeUpdateProposal {
        autonomy.checkAllowed("native_update", "propose:$owner/$repo:$newBranch", userApproved = userApproved)?.let { throw SecurityException(it) }
        for (path in fileEdits.keys) {
            SecurityCoreGuard.validateNativePath(path)?.let { blocked ->
                val p = NativeUpdateProposal(
                    repo = "$owner/$repo",
                    branch = newBranch,
                    summary = summary,
                    files = fileEdits.keys.toList(),
                    status = "BLOCKED_SECURITY",
                    detail = blocked,
                )
                saveProposal(p)
                auditStore.record("evolution", "native_blocked", blocked, allowed = false)
                return p
            }
        }
        val gh = github ?: run {
            val p = NativeUpdateProposal(
                repo = "$owner/$repo",
                branch = newBranch,
                summary = summary,
                files = fileEdits.keys.toList(),
                status = "FAILED",
                detail = "GitHub client not configured",
            )
            saveProposal(p)
            return p
        }

        val branchOut = gh.createBranch(owner, repo, newBranch, baseBranch)
        val commitResults = mutableListOf<String>()
        for ((path, content) in fileEdits) {
            commitResults += gh.putFile(owner, repo, path, content, "feat(self-evolution): $summary", newBranch)
        }
        var ciTriggered = false
        val ciOut = if (!triggerCiWorkflow.isNullOrBlank()) {
            runCatching {
                val res = gh.triggerWorkflow(owner, repo, triggerCiWorkflow, newBranch)
                ciTriggered = true
                res
            }.getOrElse { "CI trigger failed: ${it.message}" }
        } else {
            "CI not triggered"
        }
        val proposal = NativeUpdateProposal(
            repo = "$owner/$repo",
            branch = newBranch,
            summary = summary,
            files = fileEdits.keys.toList(),
            status = if (ciTriggered) "CI_TRIGGERED" else "CREATED",
            detail = "branch=$branchOut; commits=${commitResults.size}; ci=$ciOut; user approval required before installing resulting APK",
            requiresUserInstallApproval = true,
        )
        saveProposal(proposal)
        auditStore.record("evolution", "native_update", "${proposal.repo}@${proposal.branch} (${proposal.status})", allowed = true)
        return proposal
    }

    private fun saveProposal(p: NativeUpdateProposal) {
        val snap = readSnap()
        writeSnap(snap.copy(nativeProposals = (snap.nativeProposals + p).takeLast(50)))
    }

    private suspend fun syncToPluginStore(record: DynamicExtensionRecord, ver: DynamicExtensionVersion) {
        val pluginId = "evo-${record.id.replace('_', '-').lowercase()}".take(48).trimEnd('-')
        val toolName = record.id.replace('-', '_').lowercase().let {
            if (it.firstOrNull()?.isLetter() == true) it else "ext_$it"
        }.take(48)
        val manifest = PluginManifest(
            id = pluginId,
            name = "${record.name} (v${ver.version})".take(80),
            version = "${ver.version}.0.0",
            description = ver.description.take(500),
            author = "NEXUS Self-Evolution",
            tools = listOf(
                PluginToolDecl(
                    name = toolName,
                    description = ver.description.take(500),
                    command = "cd " + RemoteServerStore.shellQuote(File(scriptsDir, record.id).absolutePath) + " && (" + ver.commandTemplate + ")",
                ),
            ),
        )
        pluginStore.install(json.encodeToString(manifest))
    }
}

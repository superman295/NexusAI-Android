package com.nexusai.agent

import com.nexusai.codeindex.CodeIndexStore
import com.nexusai.files.AdvancedFileTools
import com.nexusai.model.ToolSpec
import com.nexusai.projects.CodingSessionEngine
import com.nexusai.projects.ProjectRecord
import com.nexusai.projects.ProjectWorkspaceStore
import com.nexusai.projects.SemanticFileLockStore
import com.nexusai.remote.RemoteServerStore
import com.nexusai.risk.RiskCategory
import com.nexusai.security.SecretRedactor
import com.nexusai.termux.CommandRiskLevel
import com.nexusai.termux.TermuxCommandResult
import com.nexusai.termux.TermuxRiskClassifier
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * Integrated NEXUS Code surface: one coherent project flow for indexing, patches, diffs,
 * project-scoped terminal commands and verified build/test evidence. It orchestrates the real
 * file/index/Termux/project systems instead of simulating a separate IDE.
 */
internal class NexusCodeModule(
    private val store: ProjectWorkspaceStore,
    private val files: AdvancedFileTools,
    private val index: CodeIndexStore,
    private val engine: CodingSessionEngine,
    private val gate: UserGate,
    private val commandRunner: suspend (command: String, workingDir: File, timeoutMs: Long) -> TermuxCommandResult,
    private val semanticFileLocks: SemanticFileLockStore? = null,
    private val isFeatureGroupDisabled: (String) -> Boolean = { false },
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "nexus_code_open",
            "Open/analyze a managed project as a coding workspace: detect languages/build systems, refresh the selective offline code index and show the exact build/test commands. Read-only for source files.",
            schema(required = listOf("project_id"), props = mapOf(
                "project_id" to prop("string", "Managed project id."),
                "refresh_index" to prop("boolean", "Refresh the offline code index (default true)."),
            )),
        ),
        ToolSpec(
            "nexus_code_status",
            "Show the integrated coding state: project facts, plan/checkpoints/modifications, git status and diff stat when the directory is a repository.",
            schema(required = listOf("project_id"), props = mapOf("project_id" to prop("string", "Managed project id."))),
        ),
        ToolSpec(
            "nexus_code_diff",
            "Show real git status/diff for the managed project, optionally limited to one path. Read-only; reports when it is not a git repository.",
            schema(required = listOf("project_id"), props = mapOf(
                "project_id" to prop("string", "Managed project id."),
                "path" to prop("string", "Optional repository-relative path."),
                "max_chars" to prop("integer", "Maximum diff characters, default 16000."),
            )),
        ),
        ToolSpec(
            "nexus_code_patch",
            "Apply a unified diff patch inside the managed project with backup, record the modification, then require independent verification before completion.",
            schema(required = listOf("project_id", "path", "patch"), props = mapOf(
                "project_id" to prop("string", "Managed project id."),
                "path" to prop("string", "Project-relative or authorized file path."),
                "patch" to prop("string", "Unified diff text."),
                "backup" to prop("boolean", "Backup before patching (default true)."),
            )),
        ),
        ToolSpec(
            "nexus_code_verify",
            "Run the project's real build/test command through the configured coding terminal, record exit code/output in the loop guard, and never infer success without process evidence.",
            schema(required = listOf("project_id", "kind"), props = mapOf(
                "project_id" to prop("string", "Managed project id."),
                "kind" to prop("string", "build, test or custom."),
                "command" to prop("string", "Required for kind=custom; otherwise the project build/test command is used."),
                "timeout_ms" to prop("integer", "Timeout in milliseconds, default 600000."),
            )),
        ),
        ToolSpec(
            "nexus_code_shell",
            "Run one exact shell command in the managed project directory after confirmation. Use for project terminal operations that are not covered by file/runtime tools.",
            schema(required = listOf("project_id", "command"), props = mapOf(
                "project_id" to prop("string", "Managed project id."),
                "command" to prop("string", "Exact shell command."),
                "timeout_ms" to prop("integer", "Timeout in milliseconds, default 600000."),
            )),
        ),
        ToolSpec(
            "nexus_code_finish",
            "Check whether the coding plan, build/test gates and verification evidence allow completion; includes a concise diff summary. Never use this as a substitute for running verification.",
            schema(required = listOf("project_id"), props = mapOf("project_id" to prop("string", "Managed project id."))),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "nexus_code_open" -> openProject(args.requireStr("project_id"), args.bool("refresh_index") != false)
            "nexus_code_status" -> status(args.requireStr("project_id"))
            "nexus_code_diff" -> diff(args)
            "nexus_code_patch" -> patch(args, context.ownerToken)
            "nexus_code_verify" -> verify(args, shell = false, ownerToken = context.ownerToken)
            "nexus_code_shell" -> verify(args, shell = true, ownerToken = context.ownerToken)
            "nexus_code_finish" -> finish(args.requireStr("project_id"))
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: "NEXUS Code operation failed")
    }

    private suspend fun project(projectId: String): ProjectRecord =
        store.get(projectId) ?: throw IllegalArgumentException("managed project not found: $projectId")

    private suspend fun openProject(projectId: String, refreshIndex: Boolean): ToolResult {
        val p = project(projectId)
        val root = File(p.localDir)
        if (!root.isDirectory) return fail("project directory is missing: ${p.localDir}")
        val analysis = files.analyzeProject(p.localDir)
        val indexText = if (refreshIndex) index.build(root) else index.stats(root)
        store.appendLog(p.id, "NEXUS Code workspace opened; files=${analysis.totalFiles}, index refreshed=$refreshIndex")
        return ok(buildString {
            append("NEXUS Code workspace: ${p.name} (${p.id})\n")
            append("root: ${p.localDir}\n")
            append("type: ${p.type}; languages: ").append(analysis.languages.entries.joinToString(", ") { "${it.key}=${it.value}" }.ifBlank { "unknown" }).append('\n')
            append("build systems: ").append(analysis.buildSystems.joinToString(", ").ifBlank { "none detected" }).append('\n')
            append("build command: ").append(p.buildConfig.buildCommand.ifBlank { "not configured" }).append('\n')
            append("test command: ").append(p.buildConfig.testCommand.ifBlank { "not configured" }).append('\n')
            if (analysis.entryPoints.isNotEmpty()) append("entry points:\n").append(analysis.entryPoints.take(10).joinToString("\n") { "- $it" }).append('\n')
            append(indexText).append('\n')
            append("next: inspect relevant chunks with code_index_search, edit with backup-aware file tools, check nexus_code_diff, then run nexus_code_verify.")
        })
    }

    private suspend fun status(projectId: String): ToolResult {
        val p = project(projectId)
        val git = runReadOnlyGit(p, "", 8_000)
        val plan = engine.getState(projectId)
        return ok(buildString {
            append("project ${p.name} (${p.id}) type=${p.type} root=${p.localDir}\n")
            append("tasks=${p.tasks.size} checkpoints=${p.checkpoints.size} modifications=${p.modifications.size}\n")
            if (plan != null) {
                append("active coding plan: ").append(plan.goal).append('\n')
                plan.steps.forEach { append("- ").append(it.id).append(' ').append(it.status).append(": ").append(it.title).append('\n') }
                append("verification: buildPassed=").append(plan.lastBuildPassed).append(" testPassed=").append(plan.lastTestPassed)
                    .append(" consecutiveFailures=").append(plan.consecutiveFailures).append('\n')
            } else append("no active coding plan\n")
            if (p.recentLogs.isNotEmpty()) append("recent logs:\n").append(p.recentLogs.takeLast(5).joinToString("\n") { "- $it" }).append('\n')
            append(git.stdout.ifBlank { git.stderr }.take(8000))
        })
    }

    private suspend fun diff(args: JsonObject): ToolResult {
        val p = project(args.requireStr("project_id"))
        val path = args.str("path").orEmpty()
        val max = (args.int("max_chars") ?: 16_000).coerceIn(1_000, 80_000)
        val res = runReadOnlyGit(p, path, max)
        return if (res.exitCode == 0 || res.stdout.contains("not a git repository")) ok(res.stdout + if (res.stderr.isNotBlank()) "\nstderr:\n${res.stderr}" else "")
        else fail(res.stderr.ifBlank { res.stdout })
    }

    private suspend fun patch(args: JsonObject, ownerToken: String): ToolResult {
        val p = project(args.requireStr("project_id"))
        val inputPath = args.requireStr("path")
        val patchText = args.requireStr("patch")
        val rootCanon = File(p.localDir).canonicalFile
        val resolvedFile = (if (File(inputPath).isAbsolute) File(inputPath) else File(rootCanon, inputPath)).canonicalFile
        if (!resolvedFile.path.startsWith(rootCanon.path + File.separator) && resolvedFile != rootCanon) {
            return fail("patch path must stay inside the managed project")
        }
        val resolvedPath = resolvedFile.path
        val preview = if (patchText.length <= 1800) patchText else patchText.take(1800) + "\n… patch truncated in confirmation only"
        if (!gate.confirm(RiskCategory.CHANGE, "Apply patch in project ${p.name}?\nfile: $resolvedPath\npatch preview:\n$preview")) return declined()
        val lockStore = semanticFileLocks
        var automaticLockId: String? = null
        if (lockStore != null) {
            val conflict = lockStore.conflicts(ownerToken, listOf(resolvedPath)).firstOrNull()
            if (conflict != null) return fail("semantic file lock conflict: ${conflict.id} owner=${conflict.ownerToken} path=${conflict.path}")
            if (lockStore.coveringLock(ownerToken, resolvedPath) == null) {
                val acquired = lockStore.acquire(ownerToken, resolvedPath, "automatic NEXUS Code patch guard", 5 * 60_000L)
                val lock = acquired.first ?: return fail("semantic file lock conflict: ${acquired.second}")
                automaticLockId = lock.id
            }
        }
        val result = try {
            files.applyPatch(resolvedPath, patchText, args.bool("backup") ?: true)
        } finally {
            automaticLockId?.let { runCatching { lockStore?.release(ownerToken, it) } }
        }
        store.recordModification(p.id, inputPath, "patch", SecretRedactor.redact(result))
        store.appendLog(p.id, "patch applied to $inputPath")
        engine.invalidateVerification(p.id, "source patch applied")
        return ok(result + "\nPatch recorded; prior build/test evidence was invalidated. Run nexus_code_verify before declaring completion.")
    }

    private suspend fun verify(args: JsonObject, shell: Boolean, ownerToken: String): ToolResult {
        val p = project(args.requireStr("project_id"))
        val root = File(p.localDir)
        if (!root.isDirectory) return fail("project directory is missing: ${p.localDir}")
        val kind = if (shell) "shell" else args.requireStr("kind").lowercase()
        val command = if (shell) {
            args.requireStr("command")
        } else when (kind) {
            "build" -> p.buildConfig.buildCommand
            "test" -> p.buildConfig.testCommand
            "custom" -> args.requireStr("command")
            else -> return fail("kind must be build, test or custom")
        }.trim()
        if (command.isBlank()) return fail("no ${if (shell) "shell" else kind} command configured for project ${p.id}")
        if (isFeatureGroupDisabled("termux")) return fail("Termux execution is disabled in the chat feature panel; enable Termux and SSH before running project commands.")
        val timeout = (args.int("timeout_ms") ?: 600_000).toLong().coerceIn(1_000, 600_000)
        val label = if (shell) "Run project shell command" else "Run $kind verification"
        val category = if (TermuxRiskClassifier.classify(command) == CommandRiskLevel.DESTRUCTIVE) RiskCategory.DELETE else RiskCategory.CHANGE
        if (!gate.confirm(category, "$label in ${p.name}?\nworking directory: ${p.localDir}\ncommand: $command")) return declined()
        val res = commandRunner(projectShellCommand(command, root), root, timeout)
        val output = SecretRedactor.redact((res.stdout + if (res.stderr.isNotBlank()) "\nstderr:\n${res.stderr}" else "").take(12_000))
        store.appendLog(p.id, "${if (shell) "shell" else kind} exit=${res.exitCode}: ${SecretRedactor.redact(command)}")
        if (!shell && kind in setOf("build", "test")) {
            val fb = engine.recordVerification(p.id, kind, res.exitCode, output)
            return ToolResult(
                (if (res.exitCode == 0) "verified" else "verification failed") + " exit=${res.exitCode}\n" + fb.message + "\n" + output,
                null, null, null,
            )
        }
        return ToolResult("exit=${res.exitCode}\n" + output, null, null, null)
    }

    private suspend fun finish(projectId: String): ToolResult {
        val p = project(projectId)
        val (passed, message) = engine.checkCompletionGate(projectId)
        val git = runReadOnlyGit(p, "", 4_000)
        val diffSummary = git.stdout.lineSequence().filter { it.length > 3 && it.substring(0, 2).isNotBlank() && !it.startsWith("##") }.take(20).joinToString("\n")
        val gitState = when {
            diffSummary.isNotBlank() -> "\nchanged files:\n$diffSummary"
            git.transport == "feature-disabled" -> "\nGit status/diff unavailable: Termux execution is disabled in the chat feature panel. The working tree was not inspected."
            git.exitCode != 0 && git.stderr.isNotBlank() -> "\nGit status/diff unavailable: " + SecretRedactor.redact(git.stderr.take(400))
            else -> "\nno git working-tree changes detected (or not a git repository)"
        }
        val text = message + gitState
        store.appendLog(p.id, "completion gate checked: passed=$passed")
        return if (passed) ok(text) else fail(text)
    }

    private suspend fun runReadOnlyGit(p: ProjectRecord, path: String, maxChars: Int): TermuxCommandResult {
        val root = File(p.localDir)
        if (!root.isDirectory) return TermuxCommandResult("git", "git", p.localDir, -1, "", "project directory is missing", transport = "local-check")
        if (isFeatureGroupDisabled("termux")) {
            return TermuxCommandResult("git", "git", p.localDir, -1, "", "Termux execution is disabled in the chat feature panel; enable Termux and SSH before reading project diffs through the coding terminal.", transport = "feature-disabled")
        }
        val pathSpec = if (path.isBlank()) "" else " -- " + RemoteServerStore.shellQuote(path)
        val command = "if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then " +
            "printf '%s\n' '## git status'; git status --short; " +
            "tmp=${'$'}(mktemp) || exit 1; " +
            "if git rev-parse --verify HEAD >/dev/null 2>&1; then " +
            "printf '%s\n' '## combined diff stat (HEAD to index+worktree)'; git diff --stat HEAD$pathSpec; " +
            "printf '%s\n' '## combined diff (HEAD to index+worktree)'; git diff HEAD$pathSpec > \"${'$'}tmp\"; " +
            "else " +
            "printf '%s\n' '## staged diff stat (no HEAD commit)'; git diff --cached --stat$pathSpec; " +
            "printf '%s\n' '## staged diff (no HEAD commit)'; git diff --cached$pathSpec > \"${'$'}tmp\"; " +
            "fi; " +
            "bytes=${'$'}(wc -c < \"${'$'}tmp\"); head -c $maxChars \"${'$'}tmp\"; " +
            "if [ \"${'$'}bytes\" -gt $maxChars ]; then printf '\n[diff truncated: showing %s of %s bytes]\n' $maxChars \"${'$'}bytes\"; fi; " +
            "rm -f \"${'$'}tmp\"; " +
            "else printf '%s\n' 'not a git repository'; fi"
        return commandRunner(projectShellCommand(command, root), root, 30_000)
    }

    private fun projectShellCommand(command: String, root: File): String =
        "cd ${RemoteServerStore.shellQuote(root.absolutePath)} && sh -c ${RemoteServerStore.shellQuote(command)}"

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)
}

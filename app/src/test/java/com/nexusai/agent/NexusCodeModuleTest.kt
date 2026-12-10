package com.nexusai.agent

import com.nexusai.codeindex.CodeIndexStore
import com.nexusai.files.AdvancedFileTools
import com.nexusai.projects.CodingSessionEngine
import com.nexusai.projects.ProjectWorkspaceStore
import com.nexusai.projects.SemanticFileLockStore
import com.nexusai.risk.RiskCategory
import com.nexusai.termux.TermuxCommandResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NexusCodeModuleTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = object : ToolContext {
        override val screen = null
        override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
    }

    private data class Harness(
        val module: NexusCodeModule,
        val engine: CodingSessionEngine,
        val projectId: String,
        val commands: MutableList<String>,
        val gate: FakeUserGate,
        val locks: SemanticFileLockStore,
        val projectDir: File,
    )

    private fun harness(): Harness {
        val root = folder.newFolder("workspace")
        val projectDir = File(root, "demo").apply { mkdirs() }
        File(projectDir, "pyproject.toml").writeText("[project]\nname='demo'\n")
        File(projectDir, "hello.py").writeText("print('old')\n")
        val files = AdvancedFileTools(root)
        val store = ProjectWorkspaceStore(File(root, "projects.json"), files)
        val engine = CodingSessionEngine(store, files, stateFile = File(root, "coding.json"))
        val commands = mutableListOf<String>()
        val gate = FakeUserGate()
        val locks = SemanticFileLockStore(File(root, "locks.json"))
        val module = NexusCodeModule(store, files, CodeIndexStore(File(root, "code_index")), engine, gate, { cmd, wd, timeout ->
            commands += "$wd::$cmd"
            val out = when {
                cmd.contains("git rev-parse") -> "not a git repository\n"
                else -> "tests passed\n"
            }
            TermuxCommandResult("fake", cmd, wd.absolutePath, 0, out, "", transport = "fake")
        }, locks)
        val project = kotlinx.coroutines.runBlocking { store.createOrImport("demo", projectDir.absolutePath) }
        return Harness(module, engine, project.id, commands, gate, locks, projectDir)
    }

    @Test
    fun integratedPatchVerificationAndFinishUseRealEvidence() = runTest {
        val h = harness()
        h.engine.startPlan(h.projectId, "update output", listOf("patch file"))
        val opened = h.module.run("nexus_code_open", buildJsonObject { put("project_id", h.projectId) }, context)
        assertTrue(opened.output.contains("NEXUS Code workspace"))
        assertTrue(opened.output.contains("test command"))

        val patch = """
            @@ -1,1 +1,1 @@
            -print('old')
            +print('new')
        """.trimIndent()
        val patched = h.module.run("nexus_code_patch", buildJsonObject {
            put("project_id", h.projectId)
            put("path", "hello.py")
            put("patch", patch)
        }, context)
        assertTrue(patched.output.contains("patched"))
        assertTrue(h.gate.confirms.any { it.second.contains("Apply patch") })

        val verified = h.module.run("nexus_code_verify", buildJsonObject {
            put("project_id", h.projectId)
            put("kind", "test")
        }, context)
        assertTrue(verified.output.contains("verified exit=0"))
        assertTrue(h.commands.any { it.contains("pytest") })
        h.engine.updateStep(h.projectId, "step_1", "completed", "patched and tested")
        val finish = h.module.run("nexus_code_finish", buildJsonObject { put("project_id", h.projectId) }, context)
        assertFalse(finish.output.startsWith("ERROR"))
        assertTrue(finish.output.contains("verification gate satisfied"))
    }

    @Test
    fun verificationRefusesCommandThatChangedAfterConfirmation() = runTest {
        val h = harness()
        val result = h.module.run("nexus_code_verify", buildJsonObject {
            put("project_id", h.projectId)
            put("kind", "test")
            put("expected_command", "pytest -q --different")
        }, context)
        assertTrue(result.output.startsWith("ERROR"))
        assertTrue(result.output.contains("changed after confirmation"))
        assertTrue(h.commands.none { it.contains("pytest") })
    }

    @Test
    fun patchInvalidatesEarlierVerificationAndDestructiveShellUsesDeleteConfirmation() = runTest {
        val h = harness()
        h.engine.startPlan(h.projectId, "update output", listOf("patch file"))
        val firstVerify = h.module.run("nexus_code_verify", buildJsonObject {
            put("project_id", h.projectId)
            put("kind", "test")
        }, context)
        assertTrue(firstVerify.output.contains("verified exit=0"))

        val patch = "@@ -1,1 +1,1 @@\n-print('old')\n+print('new')"
        val patched = h.module.run("nexus_code_patch", buildJsonObject {
            put("project_id", h.projectId)
            put("path", "hello.py")
            put("patch", patch)
        }, context)
        assertFalse(patched.output.startsWith("ERROR"))
        h.engine.updateStep(h.projectId, "step_1", "completed", "patched")
        val prematureFinish = h.module.run("nexus_code_finish", buildJsonObject { put("project_id", h.projectId) }, context)
        assertTrue(prematureFinish.output.startsWith("ERROR"))
        assertTrue(prematureFinish.output.contains("verification"))

        val destructive = h.module.run("nexus_code_shell", buildJsonObject {
            put("project_id", h.projectId)
            put("command", "rm -rf build-output")
        }, context)
        assertTrue(destructive.output.contains("exit=0"))
        assertTrue(h.gate.confirms.any { it.first == RiskCategory.DELETE })
        assertTrue(h.commands.last().contains("cd '"))
        assertTrue(h.commands.last().contains("sh -c"))
    }

    @Test
    fun projectShellDoesNotRequireVerificationKindAndPathEscapeIsRejected() = runTest {
        val h = harness()
        val shell = h.module.run("nexus_code_shell", buildJsonObject {
            put("project_id", h.projectId)
            put("command", "python3 hello.py")
        }, context)
        assertTrue(shell.output.contains("exit=0"))

        val escaped = h.module.run("nexus_code_patch", buildJsonObject {
            put("project_id", h.projectId)
            put("path", "../outside.py")
            put("patch", "@@ -1,1 +1,1 @@\n-a\n+b")
        }, context)
        assertTrue(escaped.output.startsWith("ERROR"))
        assertTrue(escaped.output.contains("inside the managed project"))
    }


    @Test
    fun projectGitCommandsUseScopedSafeDirectory() = runTest {
        val h = harness()
        h.module.run("nexus_code_diff", buildJsonObject {
            put("project_id", h.projectId)
            put("max_chars", 2_000)
        }, context)
        assertTrue(h.commands.joinToString("\n"), h.commands.any {
            it.contains("git -c safe.directory=") && it.contains(h.projectDir.absolutePath)
        })
    }

    @Test
    fun gitDiffUsesFullBudgetAndIncludesStagedPlusUnstaged() = runTest {
        val root = folder.newFolder("realgit")
        val projectDir = File(root, "demo").apply { mkdirs() }
        fun sh(command: String) {
            val process = ProcessBuilder("/bin/sh", "-c", command).directory(projectDir).start()
            val err = process.errorStream.bufferedReader().readText()
            if (process.waitFor() != 0) error("failed $command: $err")
        }
        File(projectDir, "a.txt").writeText("base\n")
        sh("git init -q && git config user.email test@example.com && git config user.name test && git add a.txt && git commit -qm initial")
        File(projectDir, "a.txt").writeText("base\nworktree\n")
        File(projectDir, "b.txt").writeText("staged\n")
        sh("git add b.txt")

        val files = AdvancedFileTools(root)
        val store = ProjectWorkspaceStore(File(root, "projects.json"), files)
        val engine = CodingSessionEngine(store, files, stateFile = File(root, "coding.json"))
        val module = NexusCodeModule(store, files, CodeIndexStore(File(root, "code_index")), engine, FakeUserGate(), { cmd, wd, _ ->
            val process = ProcessBuilder("/bin/sh", "-c", cmd).directory(wd).start()
            val stdout = process.inputStream.bufferedReader().readText()
            val stderr = process.errorStream.bufferedReader().readText()
            TermuxCommandResult("real", cmd, wd.absolutePath, process.waitFor(), stdout, stderr, transport = "real")
        }, SemanticFileLockStore(File(root, "locks.json")))
        val project = kotlinx.coroutines.runBlocking { store.createOrImport("demo", projectDir.absolutePath) }
        val result = module.run("nexus_code_diff", buildJsonObject {
            put("project_id", project.id)
            put("max_chars", 2_000)
        }, context)
        assertFalse(result.output, result.output.startsWith("ERROR"))
        assertTrue(result.output, result.output.contains("combined diff"))
        assertTrue(result.output, result.output.contains("worktree"))
        assertTrue(result.output, result.output.contains("staged"))
    }


    @Test
    fun gitOperationsBranchCommitAndRestoreInRealRepository() = runTest {
        val root = folder.newFolder("gitops")
        val projectDir = File(root, "demo").apply { mkdirs() }
        fun sh(command: String): String {
            val process = ProcessBuilder("/bin/sh", "-c", command).directory(projectDir).start()
            val out = process.inputStream.bufferedReader().readText()
            val err = process.errorStream.bufferedReader().readText()
            if (process.waitFor() != 0) error("failed $command: $err")
            return out
        }
        File(projectDir, "a.txt").writeText("base\n")
        sh("git init -q && printf '[user]\n\temail = test@example.com\n\tname = test\n' >> .git/config && git add a.txt && git commit -qm initial")

        val files = AdvancedFileTools(root)
        val store = ProjectWorkspaceStore(File(root, "projects.json"), files)
        val engine = CodingSessionEngine(store, files, stateFile = File(root, "coding.json"))
        val gate = FakeUserGate()
        val module = NexusCodeModule(store, files, CodeIndexStore(File(root, "code_index")), engine, gate, { cmd, wd, _ ->
            val process = ProcessBuilder("/bin/sh", "-c", cmd).directory(wd).start()
            val stdout = process.inputStream.bufferedReader().readText()
            val stderr = process.errorStream.bufferedReader().readText()
            TermuxCommandResult("real", cmd, wd.absolutePath, process.waitFor(), stdout, stderr, transport = "real")
        }, SemanticFileLockStore(File(root, "locks.json")))
        val project = kotlinx.coroutines.runBlocking { store.createOrImport("demo", projectDir.absolutePath) }

        val branch = module.run("nexus_code_git", buildJsonObject {
            put("project_id", project.id)
            put("operation", "branch")
            put("branch", "nexus/test")
        }, context)
        assertFalse(branch.output, branch.output.startsWith("ERROR"))
        assertTrue(sh("git branch --show-current").trim() == "nexus/test")

        File(projectDir, "a.txt").writeText("base\nchanged\n")
        File(projectDir, "b.txt").writeText("new\n")
        val commit = module.run("nexus_code_git", buildJsonObject {
            put("project_id", project.id)
            put("operation", "commit")
            put("message", "test commit")
            put("paths", "a.txt,b.txt")
        }, context)
        assertFalse(commit.output, commit.output.startsWith("ERROR"))
        assertTrue(commit.output, commit.output.contains("commit="))
        assertTrue(sh("git status --short").isBlank())

        File(projectDir, "a.txt").writeText("dirty\n")
        sh("git add a.txt")
        File(projectDir, "a.txt").writeText("dirty worktree\n")
        val restore = module.run("nexus_code_git", buildJsonObject {
            put("project_id", project.id)
            put("operation", "restore")
            put("paths", "a.txt")
        }, context)
        assertFalse(restore.output, restore.output.startsWith("ERROR"))
        assertTrue(File(projectDir, "a.txt").readText().contains("changed"))
        assertTrue(gate.confirms.any { it.first == RiskCategory.DELETE })

        val broadRestore = module.run("nexus_code_git", buildJsonObject {
            put("project_id", project.id)
            put("operation", "restore")
            put("paths", "*")
        }, context)
        assertTrue(broadRestore.output.startsWith("ERROR"))
    }


    @Test
    fun declaredShellLockRejectsForeignConflictAndPreservesExplicitOwnLock() = runTest {
        val h = harness()
        val target = File(h.projectDir, "hello.py").absolutePath
        val (foreign, _) = h.locks.acquire("owner-b", target, "other conversation", 60_000)
        assertTrue(foreign != null)
        val blocked = h.module.run("nexus_code_shell", buildJsonObject {
            put("project_id", h.projectId)
            put("command", "printf x > hello.py")
            put("lock_paths", "hello.py")
        }, context)
        assertTrue(blocked.output.startsWith("ERROR"))
        assertTrue(blocked.output.contains("semantic file lock conflict"))
        assertTrue(h.locks.release("owner-b", foreign!!.id).first)

        val (own, _) = h.locks.acquire("run:unknown", target, "explicit coordination", 60_000)
        assertTrue(own != null)
        val allowed = h.module.run("nexus_code_shell", buildJsonObject {
            put("project_id", h.projectId)
            put("command", "printf x > hello.py")
            put("lock_paths", "hello.py")
        }, context)
        assertFalse(allowed.output, allowed.output.startsWith("ERROR"))
        assertTrue(h.locks.list().any { it.id == own!!.id })
    }

    @Test
    fun patchHonorsAnotherOwnersSemanticFileLock() = runTest {
        val h = harness()
        val target = File(h.projectDir, "hello.py").absolutePath
        val (foreign, _) = h.locks.acquire("owner-b", target, "other conversation", 60_000)
        assertTrue(foreign != null)
        val patched = h.module.run("nexus_code_patch", buildJsonObject {
            put("project_id", h.projectId)
            put("path", "hello.py")
            put("patch", "@@ -1,1 +1,1 @@\n-print('old')\n+print('new')")
        }, context)
        assertTrue(patched.output.startsWith("ERROR"))
        assertTrue(patched.output.contains("semantic file lock conflict"))
    }
}

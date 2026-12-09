package com.nexusai.agent

import com.nexusai.codeindex.CodeIndexStore
import com.nexusai.files.AdvancedFileTools
import com.nexusai.projects.CodingSessionEngine
import com.nexusai.projects.ProjectWorkspaceStore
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
        val module = NexusCodeModule(store, files, CodeIndexStore(File(root, "code_index")), engine, gate) { cmd, wd, timeout ->
            commands += "$wd::$cmd"
            val out = when {
                cmd.contains("git rev-parse") -> "not a git repository\n"
                else -> "tests passed\n"
            }
            TermuxCommandResult("fake", cmd, wd.absolutePath, 0, out, "", transport = "fake")
        }
        val project = kotlinx.coroutines.runBlocking { store.createOrImport("demo", projectDir.absolutePath) }
        return Harness(module, engine, project.id, commands, gate)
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
}

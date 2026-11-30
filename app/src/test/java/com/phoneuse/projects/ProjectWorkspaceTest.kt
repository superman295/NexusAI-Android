package com.phoneuse.projects

import com.phoneuse.files.AdvancedFileTools
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectWorkspaceTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun createImportCheckpointAndBedrockPackaging() = runBlocking {
        val root = tmp.newFolder("workspace")
        val tools = AdvancedFileTools(root)
        val store = ProjectWorkspaceStore(File(root, "projects.json"), tools)
        val engine = CodingSessionEngine(store, tools)

        val addonDir = File(root, "my_addon")
        val scaffoldMsg = engine.scaffoldBedrockAddon(addonDir.absolutePath, "GalaxyMod", "Test Bedrock Add-on")
        assertTrue(scaffoldMsg.contains("GalaxyMod"))

        val project = store.createOrImport("GalaxyMod", addonDir.absolutePath, "Bedrock mod")
        assertEquals(ProjectType.MINECRAFT_BEDROCK, project.type)

        val cp = store.addCheckpoint(project.id, "v1", "Scaffolded packs")
        assertTrue(cp != null)

        val mcaddon = File(root, "GalaxyMod.mcaddon")
        val pkgMsg = engine.packageBedrockMcaddon(addonDir.absolutePath, mcaddon.absolutePath)
        assertTrue(pkgMsg.contains("created archive", ignoreCase = true))
        assertTrue(mcaddon.isFile && mcaddon.length() > 0)

        // Reload from disk to verify persistence
        val reloaded = ProjectWorkspaceStore(File(root, "projects.json"), tools).load()
        assertEquals(1, reloaded.size)
        assertEquals("GalaxyMod", reloaded[0].name)
        assertEquals(1, reloaded[0].checkpoints.size)
    }

    @Test fun loopGuardAndCompletionGateEnforced() {
        val root = tmp.newFolder("loop")
        val tools = AdvancedFileTools(root)
        val store = ProjectWorkspaceStore(File(root, "projects.json"), tools)
        val engine = CodingSessionEngine(store, tools)

        engine.startPlan("p1", "Fix build", listOf("Edit file", "Run tests"), buildVerificationRequired = true)
        assertFalse(engine.checkCompletionGate("p1").first)

        // Repeated identical error triggers loop guard at 3rd occurrence
        val f1 = engine.recordVerification("p1", "build", 1, "e: Main.kt:12 Unresolved reference foo")
        assertFalse(f1.shouldAbortLoop)
        val f2 = engine.recordVerification("p1", "build", 1, "e: Main.kt:12 Unresolved reference foo")
        assertFalse(f2.shouldAbortLoop)
        val f3 = engine.recordVerification("p1", "build", 1, "e: Main.kt:12 Unresolved reference foo")
        assertTrue(f3.shouldAbortLoop)

        // Passing build resets failure counter
        val pass = engine.recordVerification("p1", "build", 0, "BUILD SUCCESSFUL")
        assertTrue(pass.passed)
        assertEquals(0, pass.state.consecutiveFailures)

        engine.updateStep("p1", "step_1", "completed")
        engine.updateStep("p1", "step_2", "completed")
        assertTrue(engine.checkCompletionGate("p1").first)
    }
    @Test fun codingPlanStateSurvivesEngineRecreation() = runBlocking {
        val root = tmp.newFolder("persistent_plan")
        val tools = AdvancedFileTools(root)
        val store = ProjectWorkspaceStore(File(root, "projects.json"), tools)
        val stateFile = File(root, "coding_sessions.json")
        val first = CodingSessionEngine(store, tools, stateFile = stateFile)
        first.startPlan("p1", "goal", listOf("inspect", "fix"), buildVerificationRequired = true)
        first.updateStep("p1", "step_1", "completed", "evidence")
        first.recordVerification("p1", "build", 1, "compile error at line 1")

        val second = CodingSessionEngine(store, tools, stateFile = stateFile)
        val restored = second.getState("p1")
        assertNotNull(restored)
        assertEquals("completed", restored!!.steps.first().status)
        assertEquals(1, restored.consecutiveFailures)
    }

}

package com.nexusai.evolution

import com.nexusai.agent.AutonomyControlModule
import com.nexusai.agent.SelfAwarenessModule
import com.nexusai.agent.SelfEvolutionModule
import com.nexusai.agent.SmartSetupAndStudioModule
import com.nexusai.agent.ToolContext
import com.nexusai.agent.ToolResult
import com.nexusai.agent.UserGate
import com.nexusai.autonomy.AutonomyController
import com.nexusai.autonomy.AutonomyLevel
import com.nexusai.autonomy.PermanentCategoryGrant
import com.nexusai.background.BackgroundTaskStore
import com.nexusai.background.TaskExecutionMode
import com.nexusai.github.GitHubClient
import com.nexusai.persistent.PersistentAgentStore
import com.nexusai.plugins.PluginStore
import com.nexusai.remote.RemoteServerStore
import com.nexusai.risk.RiskCategory
import com.nexusai.screen.CompressedScreen
import com.nexusai.security.AuditLogStore
import com.nexusai.selfawareness.NexusSelfAwarenessEngine
import com.nexusai.setup.SmartEnvironmentSetup
import com.nexusai.skills.AgentSkillStore
import com.nexusai.studio.CreativeStudioEngine
import com.nexusai.studio.SocialCommercialConnectors
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * End-to-end validation suite for NEXUS AI 5.0 Self-Evolving Autonomous Agent:
 * 1) Self-awareness, diagnostics & non-UI configuration (with protected security denial)
 * 2) Smart tool verification & ARM64 remote fallback
 * 3) Non-APK dynamic extension creation, real test execution, upgrade & rollback
 * 4) Failure fix + operational learning memory
 * 5) SecurityCoreGuard blocking protected native paths + valid native GitHub branch/CI proposal
 * 6) Persistent task checkpoints & recovery + event detection
 * 7) Official social connectors + autonomy approval gates + kill-switch
 * 8) Real playable MP4 video production via FFmpeg with WAV audio & SRT subtitles
 */
class NexusSelfEvolvingValidationTest {
    @get:Rule val tmp = TemporaryFolder()

    private val allowGate = object : UserGate {
        override suspend fun confirm(category: RiskCategory, summary: String): Boolean = true
        override suspend fun ask(question: String, options: List<String>): String = options.firstOrNull().orEmpty()
        override suspend fun handToUser(reason: String) {}
    }
    private val denyGate = object : UserGate {
        override suspend fun confirm(category: RiskCategory, summary: String): Boolean = false
        override suspend fun ask(question: String, options: List<String>): String = ""
        override suspend fun handToUser(reason: String) {}
    }

    private val dummyCtx = object : ToolContext {
        override val screen: CompressedScreen? = null
        override suspend fun settled(head: String, afterTool: String?, launched: String?): ToolResult =
            ToolResult(head, null, null, null)
    }

    private fun realShellRunner(cmd: String, workdir: File): Pair<Int, String> {
        val pb = ProcessBuilder("bash", "-lc", cmd)
            .directory(workdir)
            .redirectErrorStream(true)
        val proc = pb.start()
        val out = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        return code to out
    }

    @Test
    fun selfAwarenessInspectDiagnoseConfigureAndProtectSecurityCore() = runBlocking {
        val root = tmp.root
        val autonomy = AutonomyController(File(root, "autonomy.json"))
        val plugins = PluginStore(File(root, "plugins.json"))
        val skills = AgentSkillStore(File(root, "skills"))
        val persistent = PersistentAgentStore(File(root, "persistent.json"))
        val bg = BackgroundTaskStore(File(root, "bg.json"))
        val remotes = RemoteServerStore(File(root, "remotes.json"))
        val audit = AuditLogStore(File(root, "audit.json"))

        val engine = NexusSelfAwarenessEngine(
            appVersion = "5.0.0",
            applicationId = "com.nexusai.android",
            pluginStore = plugins,
            skillStore = skills,
            persistentStore = persistent,
            backgroundStore = bg,
            remoteStore = remotes,
            auditStore = audit,
            autonomy = autonomy,
            hasGitHubToken = { true },
        )
        val mod = SelfAwarenessModule(engine, allowGate)
        val deniedMod = SelfAwarenessModule(engine, denyGate)

        val inspected = mod.run("nexus_self_inspect", buildJsonObject {}, dummyCtx)
        assertTrue(inspected.output.contains("NEXUS AI 5.0.0"))
        assertTrue(inspected.output.contains("evolution_create_extension"))

        val diag = mod.run("nexus_self_diagnose", buildJsonObject {}, dummyCtx)
        assertTrue(diag.output.contains("autonomy=SUPERVISED"))
        assertTrue(diag.output.contains("GitHub API"))

        // RiskGate denial must block sensitive configuration changes
        val cfgDenied = deniedMod.run("nexus_self_configure", buildJsonObject { put("key", "autonomy_level"); put("value", "AUTONOMOUS") }, dummyCtx)
        assertTrue(cfgDenied.output.contains("DECLINED"))
        assertEquals(AutonomyLevel.SUPERVISED, autonomy.config().level)

        val cfgOk = mod.run("nexus_self_configure", buildJsonObject { put("key", "autonomy_level"); put("value", "AUTONOMOUS") }, dummyCtx)
        assertTrue(cfgOk.output.contains("AUTONOMOUS"))
        assertEquals(AutonomyLevel.AUTONOMOUS, autonomy.config().level)

        val cfgBlocked = mod.run("nexus_self_configure", buildJsonObject { put("key", "grant_android_permission"); put("value", "true") }, dummyCtx)
        assertTrue(cfgBlocked.output.startsWith("DENIED:"))

        val missingPlugin = engine.configureFeature("plugin:no_such_plugin", "true")
        assertTrue(missingPlugin.contains("not found"))
    }

    @Test
    fun pluginReinstallPreservesDisabledStateAndOriginalInstallTime() = runBlocking {
        val plugins = PluginStore(File(tmp.root, "plugins_state.json"), now = { 1000L })
        fun manifest(version: String) = """
            {"id":"state-test","name":"State Test","version":"$version","tools":[{"name":"run","description":"Run","command":"echo ok","timeoutSec":5}]}
        """.trimIndent()
        val first = plugins.install(manifest("1.0"))
        assertTrue(first.enabled)
        assertTrue(plugins.setEnabled("state-test", false))
        val updated = plugins.install(manifest("1.1"))
        assertFalse(updated.enabled)
        assertEquals(1000L, updated.installedAtMs)
    }

    @Test
    fun dynamicExtensionNonApkCreateTestFixFailureRollbackAndOperationalLearning() = runBlocking {
        val root = tmp.root
        val autonomy = AutonomyController(File(root, "autonomy.json"))
        autonomy.setLevel(AutonomyLevel.AUTONOMOUS)
        val plugins = PluginStore(File(root, "plugins.json"))
        val audit = AuditLogStore(File(root, "audit.json"))

        val evo = SelfEvolutionEngine(
            storeFile = File(root, "evo.json"),
            scriptsDir = File(root, "ext_scripts"),
            pluginStore = plugins,
            auditStore = audit,
            autonomy = autonomy,
            commandRunner = ::realShellRunner,
        )
        val evoMod = SelfEvolutionModule(evo, allowGate)
        val autoMod = AutonomyControlModule(autonomy, allowGate)

        // v1: working Python dynamic extension (no APK rebuild)
        val v1 = evoMod.run(
            "evolution_create_extension",
            buildJsonObject {
                put("id", "word_counter")
                put("name", "Word Counter")
                put("kind", "tool")
                put("description", "Counts words in stdin")
                put("script_filename", "run.py")
                put("script_content", "import sys; print(len('hello nexus world'.split()))\n")
                put("command_template", "python3 run.py")
                put("test_command", "python3 run.py | grep -q '^3$'")
            },
            dummyCtx,
        )
        assertTrue(v1.output.contains("v1"))
        // Verify synced plugin uses valid hyphenated ID and is actually installed in PluginStore
        assertTrue(plugins.load().any { it.manifest.id == "evo-word-counter" })
        val syncedCommand = plugins.load().first { it.manifest.id == "evo-word-counter" }.manifest.tools.first().command
        assertTrue(syncedCommand.contains("cd '"))
        assertTrue(syncedCommand.contains("word_counter"))
        val testV1 = evoMod.run("evolution_test_extension", buildJsonObject { put("id", "word_counter") }, dummyCtx)
        assertTrue(testV1.output.startsWith("PASSED:"))

        // v2: introduce a deliberate failure -> test catches it -> rollback restores v1 -> learn from failure
        evoMod.run(
            "evolution_create_extension",
            buildJsonObject {
                put("id", "word_counter")
                put("name", "Word Counter")
                put("description", "Broken v2")
                put("script_filename", "run.py")
                put("script_content", "raise RuntimeError('broken v2')\n")
                put("command_template", "python3 run.py")
                put("test_command", "python3 run.py | grep -q '^3$'")
            },
            dummyCtx,
        )
        val testV2 = evoMod.run("evolution_test_extension", buildJsonObject { put("id", "word_counter") }, dummyCtx)
        assertTrue(testV2.output.contains("TEST FAILED"))

        val rb = evoMod.run("evolution_rollback", buildJsonObject { put("id", "word_counter") }, dummyCtx)
        assertTrue(rb.output.contains("v1"))
        val testAfterRollback = evoMod.run("evolution_test_extension", buildJsonObject { put("id", "word_counter") }, dummyCtx)
        assertTrue(testAfterRollback.output.startsWith("PASSED:"))

        // Record verified operational learning and recall it
        autoMod.run(
            "operational_learn",
            buildJsonObject {
                put("kind", "error_fix")
                put("title", "Rollback broken dynamic extension")
                put("context", "v2 script raised RuntimeError during test")
                put("solution", "Run evolution_rollback to restore verified v1")
                put("evidence", "testAfterRollback PASSED")
            },
            dummyCtx,
        )
        val recalled = autoMod.run("operational_recall", buildJsonObject { put("query", "RuntimeError rollback") }, dummyCtx)
        assertTrue(recalled.output.contains("Rollback broken dynamic extension"))
    }

    @Test
    fun nativeUpdateGuardsSecurityCoreAndSupportsGitHubBranchWorkflow() = runBlocking {
        val root = tmp.root
        val server = MockWebServer()
        // Mock GitHub API: get base ref -> probe new branch (404) -> create ref -> get file (404) -> put file -> dispatch workflow
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"object":{"sha":"abc123"}}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"ref":"refs/heads/evo/fix-1"}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"commit":{"sha":"def456"}}"""))
        server.enqueue(MockResponse().setResponseCode(204))
        server.start()
        try {
            val autonomy = AutonomyController(File(root, "autonomy.json"))
            autonomy.grantCategory(PermanentCategoryGrant("native_update"))
            val gh = GitHubClient(OkHttpClient(), { "test_token" }, server.url("/").toString().trimEnd('/'))
            val evo = SelfEvolutionEngine(
                storeFile = File(root, "evo.json"),
                scriptsDir = File(root, "ext"),
                pluginStore = PluginStore(File(root, "plugins.json")),
                auditStore = AuditLogStore(File(root, "audit.json")),
                autonomy = autonomy,
                commandRunner = ::realShellRunner,
                github = gh,
            )

            // Must block security core path and SelfEvolutionEngine itself
            val blocked = evo.proposeNativeUpdate(
                owner = "superman295",
                repo = "NexusAI-Android",
                baseBranch = "main",
                newBranch = "evo/bad",
                summary = "Attempt to alter security",
                fileEdits = mapOf("app/src/main/java/com/nexusai/security/AuditLogStore.kt" to "// bad"),
            )
            assertEquals("BLOCKED_SECURITY", blocked.status)

            val blockedSelf = evo.proposeNativeUpdate(
                owner = "superman295",
                repo = "NexusAI-Android",
                baseBranch = "main",
                newBranch = "evo/bad-self",
                summary = "Attempt to alter guard",
                fileEdits = mapOf("app/src/main/java/com/nexusai/evolution/SelfEvolutionEngine.kt" to "// bad"),
            )
            assertEquals("BLOCKED_SECURITY", blockedSelf.status)

            // Valid non-security file succeeds and requires user approval before APK install
            val okProp = evo.proposeNativeUpdate(
                owner = "superman295",
                repo = "NexusAI-Android",
                baseBranch = "main",
                newBranch = "evo/fix-1",
                summary = "Add helper doc",
                fileEdits = mapOf("docs/EVO_NOTE.md" to "# Note\n"),
            )
            assertEquals("CI_TRIGGERED", okProp.status)
            assertTrue(okProp.requiresUserInstallApproval)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun smartSetupRealVideoProductionSocialGatesKillSwitchAndPersistentTask() = runBlocking {
        val root = tmp.root
        val autonomy = AutonomyController(File(root, "autonomy.json"))
        val remotes = RemoteServerStore(File(root, "remotes.json"))
        val audit = AuditLogStore(File(root, "audit.json"))

        autonomy.grantCategory(PermanentCategoryGrant("environment_setup"))
        val setup = SmartEnvironmentSetup(autonomy, remotes) { cmd -> realShellRunner(cmd, root) }
        val pyCheck = setup.probeTool("python")
        assertEquals("INSTALLED", pyCheck.status)
        val pwCheck = setup.probeTool("playwright")
        assertEquals("REQUIRES_REMOTE", pwCheck.status)
        val pyInstallVerify = setup.installAndVerify("python")
        assertTrue(pyInstallVerify.contains("VERIFIED"))

        // Real Creative Studio: SVG + SRT + WAV + real playable MP4 video via FFmpeg (and shell-injection rejection)
        val studio = CreativeStudioEngine(File(root, "studio"), ::realShellRunner)
        val social = SocialCommercialConnectors(OkHttpClient(), { null }, autonomy, audit)
        val mod = SmartSetupAndStudioModule(setup, social, studio, allowGate)

        val injectedVid = mod.run(
            "studio_produce_video",
            buildJsonObject { put("filename", "bad"); put("bg_color", "0x000000; echo injected") },
            dummyCtx,
        )
        assertTrue(injectedVid.output.contains("invalid bg_color"))

        val img = mod.run("studio_generate_image", buildJsonObject { put("filename", "cover"); put("title", "NEXUS AI 5.0"); put("subtitle", "Self-Evolving Agent") }, dummyCtx)
        assertTrue(img.output.contains("cover.svg"))

        val srt = mod.run(
            "studio_generate_subtitles",
            buildJsonObject {
                put("filename", "captions")
                put("cues", buildJsonArray {
                    add(buildJsonObject { put("start_sec", 0.0); put("end_sec", 2.0); put("text", "NEXUS AI 5.0 Real Video") })
                })
            },
            dummyCtx,
        )
        assertTrue(srt.output.contains("captions.srt"))

        val hasFfmpeg = realShellRunner("command -v ffmpeg", root).first == 0
        if (hasFfmpeg) {
            val srtFile = File(root, "studio/captions.srt")
            val vid = mod.run(
                "studio_produce_video",
                buildJsonObject {
                    put("filename", "demo_video")
                    put("duration_sec", 2)
                    put("width", 320)
                    put("height", 180)
                    put("subtitle_path", srtFile.absolutePath)
                },
                dummyCtx,
            )
            assertTrue("Expected real MP4 creation, got: ${vid.output}", vid.output.contains("demo_video.mp4"))
            val mp4File = File(root, "studio/demo_video.mp4")
            assertTrue(mp4File.isFile && mp4File.length() > 1000L)
            val header = mp4File.readBytes().copyOfRange(4, 8).toString(Charsets.US_ASCII)
            assertEquals("ftyp", header)
        }

        // External social publish must require approval unless granted, and kill-switch blocks everything
        val publishBlocked = social.instagramPublish("123", "https://example.com/a.jpg", "Test")
        assertTrue(publishBlocked.startsWith("APPROVAL_REQUIRED:"))
        autonomy.grantCategory(PermanentCategoryGrant("social_publish", maxDailyCostUsd = 1.0))
        autonomy.setKillSwitch(true, "Emergency stop")
        assertNotNull(autonomy.checkAllowed("social_publish", "post"))
        assertTrue(autonomy.checkAllowed("coding", "edit")!!.contains("kill-switch"))

        // Persistent background task with checkpoint survives store reload
        val bgFile = File(root, "bg_tasks.json")
        val bg1 = BackgroundTaskStore(bgFile)
        val t = bg1.enqueue("Monitor & render pipeline", "Produce daily report", TaskExecutionMode.HEADLESS)
        bg1.addCheckpoint(t.id, 1, "Rendered video asset", progressPercent = 50)
        val bg2 = BackgroundTaskStore(bgFile)
        val reloaded = bg2.load().first { it.id == t.id }
        assertEquals(50, reloaded.progressPercent)
        assertFalse(reloaded.checkpoints.isEmpty())
    }
    @Test
    fun autonomyDailyBudgetResetsAndPermanentGrantRunLimitIsEnforced() = runBlocking {
        var day = "2026-12-02"
        val controller = AutonomyController(
            File(tmp.root, "autonomy_budget.json"),
            dayKeyProvider = { day },
        )
        controller.recordSpend(1.25, "coding")
        assertEquals(1.25, controller.config().spentTodayUsd, 0.0001)
        day = "2026-12-03"
        assertEquals(0.0, controller.config().spentTodayUsd, 0.0001)
        assertEquals("2026-12-03", controller.config().spendDay)

        controller.grantCategory(PermanentCategoryGrant("limited_category", maxRunsPerDay = 1))
        assertEquals(null, controller.checkAllowed("limited_category", "first_run"))
        val second = controller.checkAllowed("limited_category", "second_run")
        assertTrue(second!!.contains("maxRunsPerDay"))
    }

    @Test
    fun instagramPublishUsesOfficialContainerThenPublishFlow() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"container123"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"id":"media456"}"""))
        server.start()
        try {
            val autonomy = AutonomyController(File(tmp.root, "autonomy_social.json"))
            autonomy.grantCategory(PermanentCategoryGrant("social_publish"))
            val social = SocialCommercialConnectors(
                http = OkHttpClient(),
                secretReader = { key -> if (key == SocialCommercialConnectors.SECRET_INSTAGRAM_TOKEN) "test_token" else null },
                autonomy = autonomy,
                audit = AuditLogStore(File(tmp.root, "audit_social.json")),
                instagramBaseUrl = server.url("/").toString().trimEnd('/'),
            )
            val out = social.instagramPublish("ig_user", "https://example.test/image.jpg", "caption")
            assertTrue(out.contains("media456"))
            assertTrue(server.takeRequest().path!!.contains("/ig_user/media?"))
            assertTrue(server.takeRequest().path!!.contains("/ig_user/media_publish?"))
        } finally {
            server.shutdown()
        }
    }

}

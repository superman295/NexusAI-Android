package com.nexusai.reverse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CraftCliBridgeTest {
    @Test
    fun targetFileNamesPreserveUsefulExtensions() {
        assertEquals("target.apk", CraftCliCommands.targetFileName("/x/App.APK"))
        assertEquals("target.so", CraftCliCommands.targetFileName("/x/libdatastore_shared_counter.so"))
        assertEquals("target.dex", CraftCliCommands.targetFileName("/x/classes.dex"))
        assertEquals("target", CraftCliCommands.targetFileName("/x/bin"))
    }

    @Test
    fun caseIdsAreStableValidAndDistinct() {
        val a = CraftCliCommands.stableCaseId("apk", "/data/target.apk")
        assertEquals(a, CraftCliCommands.stableCaseId("apk", "/data/target.apk"))
        assertNotEquals(a, CraftCliCommands.stableCaseId("apk", "/data/other.apk"))
        assertTrue(Regex("^[a-z0-9][a-z0-9_.-]{0,80}$").matches(a))
    }

    @Test
    fun singleTargetCommandCopiesIntoControlledWorkspaceAndVerifiesHash() {
        val path = "/data/data/com.termux/files/home/user's target.apk"
        val cmd = CraftCliCommands.singleTargetCommand("apk-0123456789abcdef", path, deep = true) { dest ->
            listOf("android-package-show", "--path", dest, "--json")
        }
        assertTrue(cmd.contains("mkdir -p"))
        assertTrue(cmd.contains("sha256sum"))
        assertTrue(cmd.contains("Controlled copy hash mismatch"))
        assertTrue(cmd.contains("nexus-re-cases/apk-0123456789abcdef/input/target.apk"))
        assertTrue(cmd.contains("'--deep'"))
        assertTrue(cmd.contains("'--project'"))
        assertTrue(cmd.contains("'android-package-show'"))
        assertTrue(cmd.contains("user'\\''s target.apk"))
        assertFalse(cmd.contains("--allow-run"))
    }


    @Test
    fun preStagedTargetSkipsDuplicateCopy() {
        val case = "apk-0123456789abcdef"
        val staged = CraftCliCommands.casePath(case) + "/input/target.apk"
        val cmd = CraftCliCommands.singleTargetCommand(case, staged, deep = true) { dest ->
            listOf("android-package-show", "--path", dest, "--json")
        }
        assertTrue(cmd.contains("already streamed and hash-verified"))
        assertFalse(cmd.contains("Controlled copy hash mismatch"))
    }

    @Test
    fun compareCommandCopiesBothInputsBeforeRunningComparison() {
        val cmd = CraftCliCommands.compareCommand(
            "compare-0123456789abcdef",
            "/data/left.apk",
            "/data/right.apk",
            deep = false,
            maxRows = 25,
        )
        assertTrue(cmd.indexOf("copy_verified '/data/left.apk'") < cmd.indexOf("'core-archives-compare'"))
        assertTrue(cmd.contains("left-target.apk"))
        assertTrue(cmd.contains("right-target.apk"))
        assertTrue(cmd.contains("'--clean-room'"))
        assertTrue(cmd.contains("'--max-rows' '25'"))
    }

    @Test
    fun installerUsesPinnedAndroidNdkAssetHashAndExecutesVersionCheck() {
        val asset = CraftAndroidDistribution.assetForAbi("arm64")!!
        val cmd = CraftAndroidDistribution.installCommand(asset)
        assertEquals("aarch64", asset.abi)
        assertTrue(cmd.contains("craft-anything-cli-0.7.0-c4412fce-android-arm64"))
        assertTrue(cmd.contains(asset.sha256))
        assertTrue(cmd.contains("sha256sum -c"))
        assertTrue(cmd.contains("chmod 700"))
        assertTrue(cmd.contains("--version"))
        assertTrue(cmd.contains("\$HOME/craft-anything-cli"))
        assertFalse(cmd.contains("linux-aarch64"))
    }

    @Test
    fun unsupportedInstallerAbiIsExplicit() {
        assertEquals(null, CraftAndroidDistribution.assetForAbi("armv7l"))
    }

    @Test
    fun evidenceParserExtractsTrustAndLimitations() {
        val parsed = CraftJsonParser.evidence(
            """
            {"authority":"original-files","confidence":"observed","coverage":{"status":"complete"},"environment":{"host":"android-x86_64"},"id":"ev_test","operation":"android_package_show","summary":"com.example app","limitations":[{"code":"static_analysis_only","message":"static only"}]}
            """.trimIndent(),
        )!!
        assertEquals("ev_test", parsed.id)
        assertEquals("android_package_show", parsed.operation)
        assertEquals("observed", parsed.confidence)
        assertEquals("original-files", parsed.authority)
        assertEquals("android-x86_64", parsed.host)
        assertEquals(listOf("static only"), parsed.limitations)
        assertEquals("complete", parsed.coverageStatus)
    }

    @Test
    fun capabilitiesParserCountsToolsAndMissingEngines() {
        val parsed = CraftJsonParser.capabilities(
            """
            {"host":"android-x86_64","tools":336,"engines":[{"id":"ghidra","found":false},{"id":"java","found":true},{"id":"adb","found":false}]}
            """.trimIndent(),
        )!!
        assertEquals("android-x86_64", parsed.host)
        assertEquals(336, parsed.tools)
        assertEquals(1, parsed.enginesFound)
        assertEquals(listOf("ghidra", "adb"), parsed.enginesMissing)
    }

    @Test
    fun listCasesCommandStaysInsideControlledWorkspace() {
        val cmd = CraftCliCommands.listCasesCommand()
        assertTrue(cmd.contains("nexus-re-cases"))
        assertTrue(cmd.contains("craft.cany"))
        assertTrue(cmd.contains("${'$'}{project%/craft.cany}"))
        assertTrue(cmd.contains("${'$'}{case_dir##*/}"))
        assertFalse(cmd.contains("rm "))
    }

    @Test
    fun backgroundProcessCaseIdIsRecoveredOnlyFromControlledProjectPath() {
        val cmd = CraftCliCommands.projectCommand("apk-0123456789abcdef", deep = true, listOf("android-package-show", "--json"))
        assertEquals("apk-0123456789abcdef", CraftCliCommands.caseIdFromCommand(cmd))
        assertEquals(null, CraftCliCommands.caseIdFromCommand("craft --project /tmp/craft.cany android-package-show"))
        assertEquals(null, CraftCliCommands.caseIdFromCommand("echo nexus-re-cases/../craft.cany"))
    }

    @Test
    fun artifactInventoryCommandUsesControlledCaseAndSkipsSymlinks() {
        val cmd = CraftCliCommands.listArtifactsCommand("apk-0123456789abcdef")
        assertTrue(cmd.contains("nexus-re-cases/apk-0123456789abcdef"))
        assertTrue(cmd.contains("os.path.islink"))
        assertTrue(cmd.contains("followlinks=False"))
        assertTrue(cmd.contains("hashlib.sha256"))
        assertFalse(cmd.contains("shutil.copy"))
    }

    @Test
    fun artifactListParserKeepsOnlyControlledWorkspaceFiles() {
        val parsed = CraftJsonParser.artifactList(
            """
            {"artifacts":[{"name":"target.apk","relative_path":"input/target.apk","path":"/data/data/com.termux/files/home/nexus-re-cases/case/input/target.apk","kind":"input-copy","size_bytes":42,"sha256":"abc"},{"name":"escape","relative_path":"escape","path":"/tmp/escape","kind":"workspace-file","size_bytes":1,"sha256":"bad"}],"total":2,"skipped":1}
            """.trimIndent(),
        )!!
        assertEquals(2, parsed.total)
        assertEquals(1, parsed.skipped)
        assertEquals(1, parsed.artifacts.size)
        assertEquals("input/target.apk", parsed.artifacts.first().relativePath)
        assertEquals(42L, parsed.artifacts.first().sizeBytes)
    }

    @Test
    fun evidenceListParserReadsPersistedSummaryRecords() {
        val parsed = CraftJsonParser.evidenceList(
            """
            {"result":{"not_loaded":0,"total":1,"unknowns":[{"id":"u1"}],"records":[{"carries_target_content":false,"confidence":"observed","authority":"original-files","coverage":{"status":"complete"},"evidence_id":"ev_test","limitations":[{"code":"x"}],"operation":"android_package_show","subject":{"kind":"apk","name":"target.apk","sha256":"abc123"},"summary":"com.example app"}]}}
            """.trimIndent(),
            "apk-case",
        )!!
        assertEquals("apk-case", parsed.caseId)
        assertEquals(1, parsed.total)
        assertEquals(1, parsed.unknownCount)
        assertEquals(1, parsed.records.size)
        val record = parsed.records.first()
        assertEquals("ev_test", record.id)
        assertEquals("android_package_show", record.operation)
        assertEquals("com.example app", record.summary)
        assertEquals("target.apk", record.subjectName)
        assertEquals("abc123", record.subjectSha256)
        assertEquals("complete", record.coverageStatus)
        assertEquals(1, record.limitationCount)
    }

    @Test
    fun invalidPathsAndCaseIdsAreRejectedBeforeShellConstruction() {
        var failed = false
        try {
            CraftCliCommands.requireValidAbsolutePath("relative.apk", "target")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
        failed = false
        try {
            CraftCliCommands.requireValidCaseId("../escape")
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }
    @Test
    fun rebuildCommandReadsControlledInputsWithoutEmbeddingRequestText() {
        val case = "rebuild-0123456789abcdef"
        val targetCtl = CraftCliCommands.casePath(case) + "/control/rebuild-target.txt"
        val requestCtl = CraftCliCommands.casePath(case) + "/control/rebuild-request.txt"
        val cmd = CraftCliCommands.rebuildCommand(case, targetCtl, requestCtl, deep = true, rounds = 3, backend = "nexus gemini", buildWith = "Python")
        assertTrue(cmd.contains("rebuild"))
        assertTrue(cmd.contains("\$(cat"))
        assertTrue(cmd.contains("control/rebuild-target.txt"))
        assertTrue(cmd.contains("control/rebuild-request.txt"))
        assertTrue(cmd.contains("'--rounds' '3'") || cmd.contains("--rounds 3"))
        assertTrue(cmd.contains("--unattended"))
        assertTrue(cmd.contains("--backend 'nexus gemini'") || cmd.contains("'--backend' 'nexus gemini'"))
        assertFalse(cmd.contains("delete system32"))
        assertFalse(cmd.contains("--allow-run"))
    }

    @Test
    fun rebuildCommandRefusesControlFilesOutsideCaseWorkspace() {
        var failed = false
        try {
            CraftCliCommands.rebuildCommand(
                "rebuild-0123456789abcdef",
                "/tmp/target.txt",
                "/tmp/request.txt",
                deep = false,
                rounds = 1,
            )
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun backendListParserReadsConfiguredAndDetectedMetadataWithoutKeys() {
        val configured = CraftJsonParser.backendList(
            """
            [{"base_url":"http://127.0.0.1:9/v1","enabled":true,"key_stored":true,"kind":"openai_compatible","model":"test-model","name":"TestLocal","ssh_host":null}]
            """.trimIndent(),
            detected = false,
        )
        assertEquals(1, configured.size)
        assertEquals("TestLocal", configured.first().name)
        assertTrue(configured.first().keyStored)
        val detected = CraftJsonParser.backendList(
            """
            [{"needs_key_env":"GEMINI_API_KEY","suggestion":{"base_url":null,"kind":"gemini","model":"gemini-3-flash-preview","name":"Gemini API"}}]
            """.trimIndent(),
            detected = true,
        )
        assertEquals(1, detected.size)
        assertEquals("gemini", detected.first().kind)
        assertFalse(detected.first().keyStored)
    }

    @Test
    fun rebuildManifestParserReadsStatusAndChecks() {
        val parsed = CraftJsonParser.rebuildManifest(
            """
            {"version":10,"name":"x","request":"make it","target":{"kind":"none"},"stack":"Python","status":"ready","note":"done","created_ms":1,"updated_ms":2,"checks":[{"round":1,"check":"build","passed":true,"similarity":null,"note":"built"},{"round":2,"check":"web_visual","passed":false,"skipped":true,"similarity":83.5,"note":"optional"}],"last_reply":"finished"}
            """.trimIndent(),
        )!!
        assertEquals("ready", parsed.status)
        assertEquals("Python", parsed.stack)
        assertEquals(2, parsed.checks.size)
        assertEquals(true, parsed.checks.first().passed)
        assertEquals(83.5, parsed.checks[1].similarity!!, 0.001)
    }


}

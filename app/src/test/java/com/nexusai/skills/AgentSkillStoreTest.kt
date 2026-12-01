package com.nexusai.skills

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AgentSkillStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun parsesFrontmatterAndInstallsPackageAtomically() = runBlocking {
        val src = tmp.newFolder("src-skill")
        File(src, "SKILL.md").writeText("---\nname: Test Skill\nid: test-skill\nversion: 2.0\ndescription: Useful test\ndependencies: node, npm\ntags: javascript, testing\ntest_command: sh check.sh\n---\n\n# Test Skill\nUse only verified APIs.")
        File(src, "check.sh").writeText("echo ok")
        val store = AgentSkillStore(tmp.newFolder("installed"))
        val installed = store.installPackage(src, "unit-test")
        assertEquals("test-skill", installed.manifest.id)
        assertEquals(listOf("node", "npm"), installed.manifest.dependencies)
        assertTrue(installed.files.contains("check.sh"))
        assertTrue(File(store.skillDir("test-skill"), "check.sh").isFile)
        assertEquals(1, store.load().size)
    }

    @Test fun disablePreventsUseButKeepsInstalledPackage() = runBlocking {
        val store = AgentSkillStore(tmp.newFolder("installed2"))
        val s = store.installMarkdown("---\nname: Alpha\n---\n# Alpha\nDo checked work.", "unit")
        assertTrue(store.setEnabled(s.manifest.id, false))
        assertFalse(store.load().first().enabled)
        assertTrue(File(store.skillDir(s.manifest.id), "SKILL.md").isFile)
    }

    @Test fun catalogGeneratesRequiredInitialSkillPackages() {
        val dir = tmp.newFolder("catalog")
        BuiltInSkillCatalog.entries.forEach { entry ->
            val target = File(dir, entry.id)
            BuiltInSkillCatalog.writePackage(entry.id, target)
            assertTrue(entry.id, File(target, "SKILL.md").isFile)
            assertTrue(entry.id, File(target, "check.sh").isFile)
        }
        assertTrue(BuiltInSkillCatalog.entries.any { it.id == "remotion-video" })
        assertTrue(BuiltInSkillCatalog.entries.any { it.id == "ffmpeg-media" })
        assertTrue(BuiltInSkillCatalog.entries.any { it.id == "minecraft-bedrock" })
    }

    @Test fun zipExtractionBlocksTraversalAndFindsSkill() {
        val bytes = java.io.ByteArrayOutputStream().use { out ->
            java.util.zip.ZipOutputStream(out).use { z ->
                z.putNextEntry(java.util.zip.ZipEntry("pkg/SKILL.md"))
                z.write("---\nname: Zip Skill\n---\n# Zip\nInstructions".toByteArray())
                z.closeEntry()
                z.putNextEntry(java.util.zip.ZipEntry("../evil.txt"))
                z.write("bad".toByteArray())
                z.closeEntry()
            }
            out.toByteArray()
        }
        val dest = tmp.newFolder("zipdest")
        val skillDir = AgentSkillParser.extractZip(bytes, dest)
        assertTrue(File(skillDir, "SKILL.md").isFile)
        assertFalse(File(tmp.root, "evil.txt").exists())
    }
}

class OfficialSkillCompatibilityTest {
    @Test fun officialRemotionDocsSkillFormatIsAccepted() {
        val text = requireNotNull(javaClass.classLoader.getResource("remotion-docs-SKILL.md")).readText()
        val parsed = AgentSkillParser.parse(text, "https://github.com/remotion-dev/remotion/tree/main/.agents/skills/docs")
        org.junit.Assert.assertEquals("docs", parsed.id)
        org.junit.Assert.assertTrue(parsed.description.contains("Remotion"))
    }
}

class AgentSkillSourceTest {
    @Test fun githubTreeUrlsResolveToPreferredZipPathOrRawSkill() {
        val tree = AgentSkillSources.resolve("https://github.com/remotion-dev/remotion/tree/main/.agents/skills/docs")
        org.junit.Assert.assertEquals("https://raw.githubusercontent.com/remotion-dev/remotion/main/.agents/skills/docs/SKILL.md", tree.url)
        org.junit.Assert.assertEquals(".agents/skills/docs", tree.preferredSkillDir)
        val raw = AgentSkillSources.resolve("https://github.com/remotion-dev/remotion/tree/main/.agents/skills/docs/SKILL.md")
        org.junit.Assert.assertEquals("https://raw.githubusercontent.com/remotion-dev/remotion/main/.agents/skills/docs/SKILL.md", raw.url)
    }
}

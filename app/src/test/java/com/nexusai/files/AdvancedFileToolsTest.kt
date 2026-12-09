package com.nexusai.files

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AdvancedFileToolsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun readWriteEditMultiEditAndRestoreBackup() {
        val root = temp.newFolder("workspace")
        val tools = AdvancedFileTools(root)

        val w = tools.writeFile("src/App.kt", "package demo\nclass App {\n    fun hello() = \"hi\"\n}\n", createBackup = false)
        assertTrue(w.contains("wrote src/App.kt"))

        val read = tools.readFile("src/App.kt", startLine = 1, maxLines = 10)
        assertTrue(read.contains("1\tpackage demo"))
        assertTrue(read.contains("3\t    fun hello() = \"hi\""))

        val edit = tools.editFile("src/App.kt", "\"hi\"", "\"hello\"")
        assertTrue(edit.contains("replaced 1"))
        assertTrue(File(root, "src/App.kt").readText().contains("\"hello\""))

        val backups = tools.listBackups()
        assertEquals(1, backups.size)
        val restored = tools.restoreBackup(backups.first().id)
        assertTrue(restored.contains("restored 1"))
        assertTrue(File(root, "src/App.kt").readText().contains("\"hi\""))

        tools.writeFile("src/Other.kt", "val x = 1\n", createBackup = false)
        val multi = tools.multiEdit(
            listOf(
                FileEditOp("src/App.kt", "\"hi\"", "\"world\""),
                FileEditOp("src/Other.kt", "val x = 1", "val x = 2"),
            ),
        )
        assertTrue(multi.contains("applied 2 edit(s)"))
        assertTrue(File(root, "src/Other.kt").readText().contains("val x = 2"))
    }

    @Test
    fun rejectedMultiEditDoesNotRewriteNonUtf8Files() {
        val root = temp.newFolder("encoding_workspace")
        val tools = AdvancedFileTools(root)
        val target = File(root, "data.txt")
        val originalBytes = byteArrayOf(0x61, 0xC3.toByte(), 0x28, 0x62)
        target.writeBytes(originalBytes)

        assertThrows(FileToolException::class.java) {
            tools.multiEdit(listOf(FileEditOp("data.txt", "missing", "replacement")))
        }
        assertArrayEquals(originalBytes, target.readBytes())
    }

    @Test
    fun exactEditsRejectMalformedUtf8WithoutCorruptingBytes() {
        val root = temp.newFolder("legacy_encoding_workspace")
        val tools = AdvancedFileTools(root)
        val target = File(root, "legacy.txt")
        val originalBytes = byteArrayOf(0x61, 0xC3.toByte(), 0x28, 0x09, 0x62)
        target.writeBytes(originalBytes)

        val error = assertThrows(FileToolException::class.java) {
            tools.editFile("legacy.txt", "\t", "    ")
        }
        assertTrue(error.message!!.contains("not valid UTF-8"))
        assertArrayEquals(originalBytes, target.readBytes())
        assertTrue(tools.diffFiles("legacy.txt", "legacy.txt").contains("no differences"))
    }

    @Test
    fun multiEditRejectsExcessiveExpansionBeforeAllocatingResult() {
        val root = temp.newFolder("expansion_workspace")
        val tools = AdvancedFileTools(root)
        val target = File(root, "repeat.txt").apply { writeText("a".repeat(100)) }
        val largeReplacement = "x".repeat(300_000)

        val error = assertThrows(FileToolException::class.java) {
            tools.multiEdit(listOf(FileEditOp("repeat.txt", "a", largeReplacement, replaceAll = true)))
        }
        assertTrue(error.message!!.contains("would expand text"))
        assertEquals("a".repeat(100), target.readText())

        assertThrows(FileToolException::class.java) {
            tools.multiEdit(listOf(FileEditOp("repeat.txt", "", "x")))
        }
    }

    @Test
    fun grepSymbolsDiffPatchZipAnalyzeAndValidateSyntax() {
        val root = temp.newFolder("bedrock_proj")
        val tools = AdvancedFileTools(root)

        val manifest = """{"format_version":2,"header":{"name":"Vesper","uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},"modules":[{"type":"script","uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]}]}"""
        tools.writeFile("BP/manifest.json", manifest, createBackup = false)
        tools.writeFile("BP/scripts/main.js", "export function onTick() {\n  return 42;\n}\n", createBackup = false)

        assertTrue(tools.validateSyntax("BP/manifest.json").startsWith("OK"))
        assertTrue(tools.validateSyntax("BP/scripts/main.js").startsWith("OK"))

        val grep = tools.grepContent("onTick", fileGlob = "*.js")
        assertTrue(grep.contains("BP/scripts/main.js:1:"))

        val syms = tools.findSymbols(query = "onTick")
        assertTrue(syms.contains("onTick"))

        val patch = """
            @@ -1,3 +1,3 @@
             export function onTick() {
            -  return 42;
            +  return 99;
             }
        """.trimIndent()
        val patched = tools.applyPatch("BP/scripts/main.js", patch)
        assertTrue(patched.contains("patched BP/scripts/main.js"))
        assertTrue(File(root, "BP/scripts/main.js").readText().contains("return 99;"))

        val zipMsg = tools.zipFiles(listOf("BP"), "dist/vesper.mcaddon")
        assertTrue(zipMsg.contains("dist/vesper.mcaddon"))
        val unzipMsg = tools.unzipFile("dist/vesper.mcaddon", "extracted")
        assertTrue(unzipMsg.contains("extracted 2 file(s)"))

        val analysis = tools.analyzeProject("BP")
        assertTrue(analysis.isMinecraftBedrockAddon)
        assertTrue(analysis.buildSystems.contains("Minecraft Bedrock Add-on"))
        assertEquals(1, analysis.languages["JavaScript"])
    }

    @Test
    fun symlinkEscapeIsNotIndexedOrArchived() {
        val root = temp.newFolder("workspace_symlink")
        val outside = temp.newFolder("outside")
        File(outside, "secret.txt").writeText("outside secret")
        val link = File(root, "linked-outside")
        java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath())
        val tools = AdvancedFileTools(root)

        val grep = tools.grepContent("outside secret")
        assertTrue(grep.startsWith("no matches"))

        val error = runCatching { tools.zipFiles(listOf("."), "out.zip") }.exceptionOrNull()
        assertTrue(error is FileToolException)
    }

    @Test
    fun backupIdsAreUniqueAndOversizedExactEditsAreRejected() {
        val root = temp.newFolder("workspace_backup")
        var clock = 1_000L
        val tools = AdvancedFileTools(root, now = { clock })
        tools.writeFile("a.txt", "one", createBackup = false)
        tools.writeFile("a.txt", "two", createBackup = true)
        tools.writeFile("a.txt", "three", createBackup = true)
        assertEquals(2, tools.listBackups().size)

        val big = File(root, "big.txt")
        big.writeBytes(ByteArray(2 * 1024 * 1024 + 1) { 'a'.code.toByte() })
        val error = runCatching { tools.editFile("big.txt", "a", "b") }.exceptionOrNull()
        assertTrue(error is FileToolException)
        assertTrue(error!!.message!!.contains("too large"))
    }

}

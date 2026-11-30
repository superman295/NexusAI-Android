package com.phoneuse.plugins

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PluginStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val manifest = """
{"id":"git-helper","name":"Git Helper","version":"1.0","description":"test","tools":[{"name":"status","description":"git status","command":"git status --short {{input}}","timeoutSec":30}]}
""".trimIndent()

    @Test fun installsPersistsAndEscapesPluginInput() = runTest {
        val file = File(tmp.root, "plugins.json")
        val store = PluginStore(file)
        val installed = store.install(manifest)
        assertEquals("git-helper", installed.manifest.id)
        assertEquals(1, PluginStore(file).load().size)
        val rendered = PluginEngine.renderCommand(installed.manifest.tools[0].command, "a'b")
        assertTrue(rendered.contains("'a'\\''b'"))
        assertEquals("plugin_git_helper_status", PluginEngine.exposedName("git-helper", "status"))
    }

    @Test fun rejectsUnsupportedPlaceholdersAndDuplicateTools() {
        val bad = manifest.replace("{{input}}", "{{path}}")
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { PluginEngine.parseManifest(bad) }
        val dup = """
{"id":"git-helper","name":"Git Helper","version":"1.0","tools":[{"name":"status","description":"one","command":"echo 1"},{"name":"status","description":"two","command":"echo 2"}]}
""".trimIndent()
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { PluginEngine.parseManifest(dup) }
    }

    @Test fun inputRequiredOnlyWhenTemplateHasPlaceholder() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            PluginEngine.renderCommand("echo fixed", "unexpected")
        }
        assertEquals("echo fixed", PluginEngine.renderCommand("echo fixed", ""))
    }
}

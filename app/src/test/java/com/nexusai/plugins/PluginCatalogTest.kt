package com.nexusai.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginCatalogTest {
    @Test
    fun builtInCatalogHasTenValidTrustedStarterExtensions() {
        assertEquals(10, PluginCatalog.entries.size)
        PluginCatalog.entries.forEach { entry ->
            val manifest = PluginEngine.parseManifest(entry.manifestJson)
            assertEquals(entry.id, manifest.id)
            assertTrue(manifest.author.contains("NEXUS AI"))
            assertTrue(manifest.tools.isNotEmpty())
        }
    }
}

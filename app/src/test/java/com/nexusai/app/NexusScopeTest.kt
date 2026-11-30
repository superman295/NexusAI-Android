package com.nexusai.app

import com.nexusai.multiagent.MultiAgentSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NexusScopeTest {
    @Test
    fun manifestDoesNotExportVisualControlOrListenerServices() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("accessibility service must not be declared", manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertFalse("voice interaction service must not be declared", manifest.contains("BIND_VOICE_INTERACTION"))
        assertFalse("notification listener must not be declared", manifest.contains("BIND_NOTIFICATION_LISTENER_SERVICE"))
    }

    @Test
    fun nexusDefaultTeamsAreHeadlessAndCappedAtThree() {
        val profiles = MultiAgentSettings.defaultProfiles()
        assertTrue(profiles.size <= 6)
        assertTrue(profiles.none { it.role.requiresUiControl })
        assertTrue(profiles.none { it.id == "android_specialist" })
        assertTrue(MultiAgentSettings().maxConcurrentAgents in 1..3)
    }

    @Test
    fun registryDoesNotOfferVisualPhoneControlModules() {
        val registry = File("src/main/java/com/nexusai/agent/ToolRegistry.kt").readText()
        assertFalse(registry.contains("d.screen"))
        assertFalse(registry.contains("VisionIntelligenceModule"))
        assertFalse(registry.contains("ControlsModule"))
        assertFalse(registry.contains("PhoneModule("))
        assertTrue(registry.contains("ReplyModule"))
        assertTrue(registry.contains("ConnectorModule"))
    }
}

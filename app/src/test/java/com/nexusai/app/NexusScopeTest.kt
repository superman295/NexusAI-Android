package com.nexusai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NexusScopeTest {
    @Test
    fun manifestDoesNotExportVisualControlButDeclaresAuthorizedNotificationListener() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("accessibility service must not be declared", manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertFalse("voice interaction service must not be declared", manifest.contains("BIND_VOICE_INTERACTION"))
        assertTrue("notification listener must be declared for Android settings", manifest.contains("BIND_NOTIFICATION_LISTENER_SERVICE"))
        assertTrue("notification listener intent filter is required", manifest.contains("android.service.notification.NotificationListenerService"))
    }

    @Test
    fun singleModelRegistryDoesNotOfferDelegationOrVisualControlModules() {
        val registry = File("src/main/java/com/nexusai/agent/ToolRegistry.kt").readText()
        assertFalse(registry.contains("MultiAgentAndMemoryModule"))
        assertFalse(registry.contains("SpecialistAgentExecutor"))
        assertFalse(registry.contains("d.screen"))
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

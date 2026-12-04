package com.nexusai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NexusScopeTest {
    @Test
    fun manifestDeclaresOptionalAccessibilityAndAuthorizedNotificationListener() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("optional accessibility service must be declared", manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertTrue("accessibility service intent filter is required", manifest.contains("android.accessibilityservice.AccessibilityService"))
        assertTrue("accessibility service must not be exported", manifest.contains("android:name=\".service.NexusAIAccessibilityService\""))
        assertTrue("accessibility service must not be exported", manifest.contains("android:exported=\"false\""))
        assertFalse("voice interaction service must not be declared", manifest.contains("BIND_VOICE_INTERACTION"))
        assertTrue("notification listener must be declared for Android settings", manifest.contains("BIND_NOTIFICATION_LISTENER_SERVICE"))
        assertTrue("notification listener intent filter is required", manifest.contains("android.service.notification.NotificationListenerService"))
    }

    @Test
    fun singleModelRegistryDoesNotOfferDelegationModules() {
        val registry = File("src/main/java/com/nexusai/agent/ToolRegistry.kt").readText()
        assertFalse(registry.contains("MultiAgentAndMemoryModule"))
        assertFalse(registry.contains("SpecialistAgentExecutor"))
    }

    @Test
    fun registryOffersVisualControlOnlyAsUserControllableScreenTools() {
        val registry = File("src/main/java/com/nexusai/agent/ToolRegistry.kt").readText()
        assertTrue("screen tools are offered so optional accessibility can work", registry.contains("d.screen"))
        assertFalse("legacy visual-control modules stay out of the single-model registry", registry.contains("ControlsModule"))
        assertTrue("phone data tools stay in the single-model registry", registry.contains("PhoneModule("))
        assertTrue(registry.contains("ReplyModule"))
        assertTrue(registry.contains("ConnectorModule"))
    }

    @Test
    fun accessibilityVisualControlIsExplicitlyOptInAndSeparatelyConfigurable() {
        val settings = File("src/main/java/com/nexusai/app/SettingsStore.kt").readText()
        val runner = File("src/main/java/com/nexusai/app/AgentRunner.kt").readText()
        val config = File("src/main/res/xml/accessibility_config.xml").readText()
        assertTrue(settings.contains("accessibilityVisualControlEnabled"))
        assertTrue(settings.contains("accessibility_visual_control"))
        assertTrue("visual control defaults off", settings.contains("it[ACCESSIBILITY_VISUAL_CONTROL] ?: false"))
        assertTrue(runner.contains("accessibilityVisualOff"))
        assertTrue(runner.contains("setOf(\"device\")"))
        assertTrue(config.contains("canPerformGestures=\"true\""))
        assertTrue(config.contains("canRetrieveWindowContent=\"true\""))
    }
    @Test
    fun universalAgenticLoopAndMeetingFollowupAreWired() {
        val loop = File("src/main/java/com/nexusai/agent/AgentLoop.kt").readText()
        val runner = File("src/main/java/com/nexusai/app/AgentRunner.kt").readText()
        val center = File("src/main/java/com/nexusai/app/AgenticCenter.kt").readText()
        val proactive = File("src/main/java/com/nexusai/proactive/ProactiveEngine.kt").readText()
        assertTrue(center.contains("successCriteria"))
        assertTrue(center.contains("reviewNotes"))
        assertTrue(loop.contains("REVIEW_REQUIRED"))
        assertTrue(loop.contains("lastReviewAtActionCount"))
        assertTrue(runner.contains("AgenticCognitionModule"))
        assertTrue(runner.contains("onRunFinished"))
        assertTrue(runner.contains("SubagentModule"))
        assertTrue(File("src/main/java/com/nexusai/app/SubagentCenter.kt").readText().contains("maxParallel"))
        assertTrue(proactive.contains("meetingFollowup"))
        assertTrue(proactive.contains("NudgeKind.MEETING"))
    }

    @Test
    fun reasoningControlIsRealPerModelAndInternallyInspectable() {
        val settings = File("src/main/java/com/nexusai/app/SettingsStore.kt").readText()
        val runner = File("src/main/java/com/nexusai/app/AgentRunner.kt").readText()
        val intelligence = File("src/main/java/com/nexusai/app/ReasoningIntelligence.kt").readText()
        val openAi = File("src/main/java/com/nexusai/model/OpenAiResponsesClient.kt").readText()
        val chat = File("src/main/java/com/nexusai/model/ChatCompletionsClient.kt").readText()
        val claude = File("src/main/java/com/nexusai/model/ClaudeClient.kt").readText()
        assertTrue(settings.contains("reasoning_effort_"))
        assertTrue(runner.contains("ReasoningControlModule"))
        assertTrue(runner.contains("ReasoningDiagnosticsCenter.begin"))
        assertTrue(intelligence.contains("ADAPTIVE is a NEXUS selection"))
        assertTrue(openAi.contains("put(\"effort\", effort)"))
        assertTrue(chat.contains("put(\"reasoning_effort\", it)"))
        assertTrue(claude.contains("outputConfig"))
    }


    @Test
    fun voiceAssistantUsesRealAndroidSpeechAndSingleAgentRunner() {
        val voice = File("src/main/java/com/nexusai/voice/VoiceAssistant.kt").readText()
        val runner = File("src/main/java/com/nexusai/app/AgentRunner.kt").readText()
        val screen = File("src/main/java/com/nexusai/ui/voice/VoiceAssistantScreen.kt").readText()
        val wake = File("src/main/java/com/nexusai/voice/WakeWordService.kt").readText()
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(voice.contains("AppGraph.runner.send"))
        assertTrue(voice.contains("voiceConversationId"))
        assertTrue(voice.contains("onConversation"))
        assertTrue(runner.contains("voice?.voiceInstructions()"))
        assertTrue(screen.contains("rememberVoiceInput"))
        assertTrue(wake.contains("SpeechRecognizer"))
        assertTrue(manifest.contains("FOREGROUND_SERVICE_MICROPHONE"))
    }

}

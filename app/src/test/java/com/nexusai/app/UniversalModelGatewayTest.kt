package com.nexusai.app

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalModelGatewayTest {
    @Test
    fun detectsKnownCompatibleProvidersWithoutConfusingThem() {
        assertEquals("openrouter", UniversalModelGateway.detectCompatibleProvider("https://openrouter.ai/api/v1/")?.id)
        assertEquals("groq", UniversalModelGateway.detectCompatibleProvider("https://api.groq.com/openai/v1/")?.id)
        assertEquals("deepseek", UniversalModelGateway.detectCompatibleProvider("https://api.deepseek.com/v1/")?.id)
        assertEquals("qwen", UniversalModelGateway.detectCompatibleProvider("https://dashscope-intl.aliyuncs.com/compatible-mode/v1/")?.id)
        assertEquals("mistral", UniversalModelGateway.detectCompatibleProvider("https://api.mistral.ai/v1/")?.id)
    }

    @Test
    fun compatibleCapabilitiesAreConservativeForUnknownModels() {
        val caps = UniversalModelGateway.capabilities(AuthMode.COMPATIBLE, "unknown-custom-model", "https://openrouter.ai/api/v1/")
        assertEquals("openrouter", caps.providerId)
        assertEquals(CapabilityState.UNKNOWN, caps.tools)
        assertTrue(caps.confidence.contains("validate"))
    }

    @Test
    fun deepseekReasonerIsRecognizedWithoutClaimingMultimodal() {
        val caps = UniversalModelGateway.capabilities(AuthMode.COMPATIBLE, "deepseek-reasoner", "https://api.deepseek.com/v1/")
        assertEquals(CapabilityState.YES, caps.reasoning)
        assertEquals(CapabilityState.NO, caps.multimodal)
    }

    @Test
    fun openRouterDiscoveryParsesRealMetadataShape() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""
            {"data":[{"id":"acme/reasoner","context_length":131072,"pricing":{"prompt":"0.000001","completion":"0.000002"},"supported_parameters":["tools","reasoning"]}]}
        """.trimIndent()))
        server.start()
        try {
            val models = UniversalModelGateway.discoverOpenRouterModels("secret-test-key", OkHttpClient(), server.url("/v1/").toString())
            assertEquals(1, models.size)
            val m = models.single()
            assertEquals("acme/reasoner", m.id)
            assertEquals(131072, m.contextTokens)
            assertEquals(CapabilityState.YES, m.tools)
            assertEquals(CapabilityState.YES, m.reasoning)
            assertEquals(1.0, m.inputCostPerMillionUsd!!, 0.001)
            assertEquals(2.0, m.outputCostPerMillionUsd!!, 0.001)
            assertEquals("Bearer secret-test-key", server.takeRequest().getHeader("Authorization"))
        } finally {
            server.shutdown()
        }
    }
}

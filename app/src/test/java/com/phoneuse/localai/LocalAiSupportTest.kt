package com.phoneuse.localai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAiSupportTest {
    @Test
    fun commandsAreLoopbackAndValidated() {
        assertTrue(LocalAiSupport.statusCommand().contains("127.0.0.1:11434"))
        assertTrue(LocalAiSupport.startLlamaCommand("/tmp/model.gguf").contains("--host 127.0.0.1"))
        assertTrue(LocalAiSupport.pullOllamaModelCommand("qwen2.5:1.5b").contains("ollama pull"))
    }

    @Test
    fun rejectsUnsafeInputs() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            LocalAiSupport.startLlamaCommand("/tmp/model.bin")
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            LocalAiSupport.testEndpointCommand("http://example.com/v1/")
        }
    }

    @Test
    fun parsesProbeOutput() {
        val probe = LocalAiSupport.parseStatus("ollama_bin=/x\nollama_api=yes\nllama_api=no\n")
        assertTrue(probe.ollama)
        assertTrue(probe.ollamaApi)
        assertFalse(probe.llamaApi)
    }
}

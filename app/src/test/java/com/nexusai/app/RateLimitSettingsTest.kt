package com.nexusai.app

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.nexusai.security.SecretBox
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Test

class RateLimitSettingsTest {
    private class MemoryPrefs : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val lock = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock { transform(state.value).also { state.value = it } }
    }

    private val box = object : SecretBox {
        override fun seal(plain: String) = plain
        override fun open(sealed: String): String? = sealed
    }

    @Test fun groqQwenDefaultsToSevenThousandInputTokensPerMinute() = runBlocking {
        val settings = SettingsStore(MemoryPrefs(), box)
        val limits = settings.effectiveRateLimits(AuthMode.COMPATIBLE, "qwen/qwen3.8-27b")
        assertEquals(7_000, limits.inputTokensPerMinute)
        assertEquals(7_000, limits.totalTokensPerMinute)
        assertEquals(30, limits.requestsPerMinute)
        assertEquals(14_400, limits.requestsPerDay)
    }


    @Test fun inactiveProviderModelChoiceIsPreserved() = runBlocking {
        val settings = SettingsStore(MemoryPrefs(), box)
        settings.setModelFor(AuthMode.COMPATIBLE, "openai/gpt-oss-20b")
        assertEquals("openai/gpt-oss-20b", settings.modelFor(AuthMode.COMPATIBLE).first())
    }

    @Test fun explicitPerModelLimitsOverrideDefaults() = runBlocking {
        val settings = SettingsStore(MemoryPrefs(), box)
        settings.setRateLimit(AuthMode.COMPATIBLE, "qwen/qwen3.8-27b", "itpm", 5_500)
        settings.setRateLimit(AuthMode.COMPATIBLE, "qwen/qwen3.8-27b", "rpm", 12)
        val limits = settings.effectiveRateLimits(AuthMode.COMPATIBLE, "qwen/qwen3.8-27b")
        assertEquals(5_500, limits.inputTokensPerMinute)
        assertEquals(12, limits.requestsPerMinute)
        assertEquals(7_000, limits.totalTokensPerMinute)
    }
}

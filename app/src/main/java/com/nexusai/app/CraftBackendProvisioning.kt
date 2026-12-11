package com.nexusai.app

import com.nexusai.reverse.CraftBackendConfig
import kotlinx.coroutines.flow.first

/** Maps the active NEXUS provider to Craft Anything's official backend kinds without exposing key material. */
object CraftBackendProvisioning {
    suspend fun fromActiveSettings(settings: SettingsStore): CraftBackendConfig? {
        val mode = settings.authMode.first()
        val model = runCatching { settings.modelFor(mode).first() }.getOrDefault("")
        val key = settings.providerKey(mode).first()
        return when (mode) {
            AuthMode.API_KEY -> CraftBackendConfig("nexus-openai", "openai", model, "", key)
            AuthMode.CLAUDE -> CraftBackendConfig("nexus-claude", "anthropic", model, "", key)
            AuthMode.GEMINI -> CraftBackendConfig("nexus-gemini", "gemini", model, "", key)
            AuthMode.GROK -> CraftBackendConfig("nexus-grok", "openai_compatible", model, "https://api.x.ai/v1", key)
            AuthMode.COMPATIBLE -> {
                val base = settings.compatibleBaseUrl.first().trimEnd('/')
                if (base.isBlank()) null else CraftBackendConfig("nexus-compatible", "openai_compatible", model, base, key)
            }
            AuthMode.CHATGPT, AuthMode.VERTEX -> null
        }
    }
}

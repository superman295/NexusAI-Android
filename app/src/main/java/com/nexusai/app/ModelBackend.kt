package com.nexusai.app

import com.nexusai.auth.ApiKeyAuth
import com.nexusai.auth.SettingsPlanStore
import com.nexusai.auth.VertexAiAuth
import com.nexusai.model.ChatCompletionsClient
import com.nexusai.model.ClaudeClient
import com.nexusai.model.ModelAuth
import com.nexusai.model.ModelClient
import com.nexusai.model.ModelOptions
import com.nexusai.model.OpenAiResponsesClient
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient

/** Where a run's model calls go, as the settings say (see [AgentRunner.resolveBackend]); [client] builds one. */
sealed interface ModelBackend {
    val mode: AuthMode

    /** A client for [options]. */
    fun client(options: ModelOptions, http: OkHttpClient): ModelClient

    /** The quick model for side calls (helper, suggestions, briefs); null = this provider has none, use the chosen one. */
    val lightModel: String?

    class OpenAi(
        override val mode: AuthMode,
        val auth: ModelAuth,
        override val lightModel: String? = ModelProviders.lightModel(mode),
    ) : ModelBackend {
        override fun client(options: ModelOptions, http: OkHttpClient): ModelClient =
            OpenAiResponsesClient(auth, options, http)
    }

    class Claude(private val apiKey: String, override val lightModel: String? = ModelProviders.lightModel(AuthMode.CLAUDE)) : ModelBackend {
        override val mode get() = AuthMode.CLAUDE

        // Fast mode is OpenAI's priority tier.
        override fun client(options: ModelOptions, http: OkHttpClient): ModelClient =
            ClaudeClient(ClaudeClient.sdkClient(apiKey), options.copy(fast = false))
    }

    class Chat(override val mode: AuthMode, private val endpoint: ChatCompletionsClient.Endpoint, private val apiKey: String) : ModelBackend {
        override val lightModel: String? get() = null

        override fun client(options: ModelOptions, http: OkHttpClient): ModelClient =
            ChatCompletionsClient(endpoint, apiKey, options.copy(fast = false, webSearch = false), http)
    }
}

private val vertexHttp by lazy {
    OkHttpClient.Builder()
        .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(45, java.util.concurrent.TimeUnit.SECONDS)
        .build()
}

/**
 * The provider and sign-in these settings choose, or null when it has nothing configured (signed out, no key).
 * [planAuth] is the caller's one plan sign-in.
 */
internal suspend fun SettingsStore.chosenBackend(planAuth: ModelAuth): ModelBackend? = backendFor(authMode.first(), planAuth)

/** Builds the backend for an explicit provider, letting specialist agents use providers other than the active one. */
internal suspend fun SettingsStore.backendFor(mode: AuthMode, planAuth: ModelAuth): ModelBackend? = when (mode) {
    AuthMode.CHATGPT -> if (SettingsPlanStore(this).load() != null) ModelBackend.OpenAi(mode, planAuth, lightModel.first()) else null
    AuthMode.API_KEY -> apiKey.first().takeIf { it.isNotBlank() }?.let { ModelBackend.OpenAi(mode, ApiKeyAuth(it), lightModel.first()) }
    AuthMode.CLAUDE -> providerKey(mode).first().takeIf { it.isNotBlank() }?.let { ModelBackend.Claude(it, lightModel.first()) }
    AuthMode.GROK, AuthMode.GEMINI -> providerKey(mode).first().takeIf { it.isNotBlank() }?.let { key ->
        ModelBackend.Chat(mode, ModelProviders.endpoint(mode)!!, key)
    }
    AuthMode.VERTEX -> {
        val project = vertexProject.first().trim()
        val location = vertexLocation.first().trim().ifBlank { "us-central1" }
        val serviceAccount = readSecret(SettingsStore.KEY_VERTEX_SERVICE_ACCOUNT).orEmpty()
        if (project.isBlank() || serviceAccount.isBlank()) {
            null
        } else {
            val now = System.currentTimeMillis() / 1000
            val cached = VertexAiAuth.decodeCache(readSecret(SettingsStore.KEY_VERTEX_TOKEN_CACHE))
            val token = if (cached != null && cached.expiresAt - now > 300) {
                cached
            } else {
                VertexAiAuth.accessToken(vertexHttp, serviceAccount).also {
                    writeSecret(SettingsStore.KEY_VERTEX_TOKEN_CACHE, VertexAiAuth.encodeCache(it))
                }
            }
            val endpoint = com.nexusai.model.ChatCompletionsClient.Endpoint(
                VertexAiAuth.openAiBaseUrl(project, location),
                "Check the Vertex AI service account, project, location and Vertex AI API enablement",
            )
            ModelBackend.Chat(mode, endpoint, token.accessToken)
        }
    }
    // A local server may take no key; a server and a model are what it needs.
    AuthMode.COMPATIBLE -> compatibleBaseUrl.first().takeIf { it.isNotBlank() && modelFor(mode).first().isNotBlank() }?.let { base ->
        ModelBackend.Chat(mode, ModelProviders.compatibleEndpoint(base), providerKey(mode).first())
    }
}

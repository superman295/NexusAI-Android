package com.nexusai.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/** Official GitHub OAuth Device Authorization Flow. Requires a user-owned GitHub OAuth App client id with Device Flow enabled; NEXUS never borrows another application's client id. */
class GitHubDeviceAuth(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://github.com",
) {
    private val json = Json { ignoreUnknownKeys = true }

    data class DeviceCodeSession(
        val deviceCode: String,
        val userCode: String,
        val verificationUri: String,
        val expiresInSeconds: Int,
        val intervalSeconds: Int,
    )

    sealed interface PollResult {
        data class Success(val accessToken: String, val scope: String, val tokenType: String) : PollResult
        data object Pending : PollResult
        data class SlowDown(val newIntervalSeconds: Int) : PollResult
        data class Failure(val error: String, val description: String) : PollResult
    }

    suspend fun start(clientId: String, scope: String = DEFAULT_SCOPE): DeviceCodeSession = withContext(Dispatchers.IO) {
        val cleanClient = validateClientId(clientId)
        require(scope.length <= 200 && scope.all { it.isLetterOrDigit() || it in " _:".toCharArray() }) { "invalid scope" }
        val body = FormBody.Builder()
            .add("client_id", cleanClient)
            .add("scope", scope)
            .build()
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/login/device/code")
            .header("Accept", "application/json")
            .header("User-Agent", "NEXUS AI-Android/6.0")
            .post(body)
            .build()
        http.newCall(request).execute().use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) throw GitHubApiException(resp.code, "GitHub device flow start HTTP ${resp.code}: ${text.take(300)}")
            val o = json.parseToJsonElement(text) as? JsonObject ?: throw GitHubApiException(500, "GitHub device flow returned malformed JSON")
            DeviceCodeSession(
                deviceCode = o.str("device_code") ?: throw GitHubApiException(500, "GitHub device flow omitted device_code"),
                userCode = o.str("user_code") ?: throw GitHubApiException(500, "GitHub device flow omitted user_code"),
                verificationUri = o.str("verification_uri") ?: "https://github.com/login/device",
                expiresInSeconds = o.num("expires_in") ?: 900,
                intervalSeconds = (o.num("interval") ?: 5).coerceIn(5, 60),
            )
        }
    }

    suspend fun pollOnce(clientId: String, deviceCode: String): PollResult = withContext(Dispatchers.IO) {
        val cleanClient = validateClientId(clientId)
        require(deviceCode.length in 6..200) { "invalid device code" }
        val body = FormBody.Builder()
            .add("client_id", cleanClient)
            .add("device_code", deviceCode)
            .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
            .build()
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/login/oauth/access_token")
            .header("Accept", "application/json")
            .header("User-Agent", "NEXUS AI-Android/6.0")
            .post(body)
            .build()
        http.newCall(request).execute().use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) return@use PollResult.Failure("http_${resp.code}", "GitHub token polling returned HTTP ${resp.code}")
            val o = json.parseToJsonElement(text) as? JsonObject ?: return@use PollResult.Failure("bad_response", "Malformed GitHub response")
            o.str("access_token")?.let { token ->
                return@use PollResult.Success(token, o.str("scope").orEmpty(), o.str("token_type") ?: "bearer")
            }
            when (val error = o.str("error") ?: "unknown") {
                "authorization_pending" -> PollResult.Pending
                "slow_down" -> PollResult.SlowDown((o.num("interval") ?: 10).coerceIn(5, 120))
                else -> PollResult.Failure(error, o.str("error_description") ?: error)
            }
        }
    }

    /** Polls until authorization succeeds/fails/expires. The caller owns cancellation; no token is logged. */
    suspend fun awaitAuthorization(clientId: String, session: DeviceCodeSession): PollResult.Success {
        var interval = session.intervalSeconds.coerceIn(5, 120)
        val deadline = System.currentTimeMillis() + session.expiresInSeconds.coerceAtMost(900) * 1000L
        while (System.currentTimeMillis() < deadline) {
            when (val result = pollOnce(clientId, session.deviceCode)) {
                is PollResult.Success -> return result
                PollResult.Pending -> delay(interval * 1000L)
                is PollResult.SlowDown -> {
                    interval = result.newIntervalSeconds.coerceIn(5, 120)
                    delay(interval * 1000L)
                }
                is PollResult.Failure -> throw GitHubApiException(400, "GitHub device authorization failed: ${result.error} — ${result.description}")
            }
        }
        throw GitHubApiException(408, "GitHub device authorization expired before confirmation")
    }

    fun validateClientId(clientId: String): String {
        val clean = clientId.trim()
        require(clean.matches(Regex("[A-Za-z0-9_-]{8,80}"))) { "invalid GitHub OAuth client id" }
        return clean
    }

    companion object {
        const val SECRET_CLIENT_ID = "github_oauth_client_id"
        const val DEFAULT_SCOPE = "repo workflow"
    }

    private fun JsonObject.str(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.num(name: String): Int? = this[name]?.jsonPrimitive?.intOrNull ?: this[name]?.jsonPrimitive?.longOrNull?.toInt()
}

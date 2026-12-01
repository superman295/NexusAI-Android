package com.nexusai.auth

import com.nexusai.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** Google Cloud service-account JWT bearer authentication for Vertex AI's official OpenAI-compatible endpoint. */
object VertexAiAuth {
    const val TOKEN_URL = "https://oauth2.googleapis.com/token"
    const val CLOUD_SCOPE = "https://www.googleapis.com/auth/cloud-platform"
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    @Serializable
    data class CachedToken(val accessToken: String, val expiresAt: Long) {
        override fun toString() = "CachedToken(expiresAt=$expiresAt, token=<redacted>)"
    }

    data class ServiceAccount(val clientEmail: String, val privateKey: String, val projectId: String)

    fun parseServiceAccount(raw: String): ServiceAccount {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrElse {
            throw AuthException(tr("The service account JSON could not be read", "서비스 계정 JSON을 읽을 수 없어요", "Não foi possível ler o JSON da conta de serviço"), stage = "service account parse")
        }
        fun str(key: String) = (root[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        val email = str("client_email")
        val key = str("private_key")
        val project = str("project_id")
        if (email.isBlank() || key.isBlank() || project.isBlank()) {
            throw AuthException(tr("The service account JSON needs client_email, private_key and project_id", "서비스 계정 JSON에 client_email, private_key, project_id가 필요해요", "O JSON da conta de serviço precisa de client_email, private_key e project_id"), stage = "service account validation")
        }
        return ServiceAccount(email, key, project)
    }

    /** Official Vertex OpenAI-compatible base URL ending in a slash. */
    fun openAiBaseUrl(projectId: String, location: String): String {
        val safeProject = projectId.trim()
        val safeLocation = location.trim().lowercase()
        require(safeProject.matches(Regex("^[a-z][a-z0-9-]{4,28}[a-z0-9]$"))) { "invalid Google Cloud project id" }
        require(safeLocation.matches(Regex("^[a-z0-9-]{2,40}$"))) { "invalid Vertex AI location" }
        return "https://$safeLocation-aiplatform.googleapis.com/v1beta1/projects/$safeProject/locations/$safeLocation/endpoints/openapi/"
    }

    /** Exchanges a signed service-account JWT for a short-lived Google OAuth access token. */
    suspend fun accessToken(http: OkHttpClient, serviceAccountJson: String, now: () -> Long = { System.currentTimeMillis() / 1000 }, tokenUrl: String = TOKEN_URL): CachedToken = lock.withLock {
        val account = parseServiceAccount(serviceAccountJson)
        val assertion = signJwt(account, now)
        val set = OAuthTokenEndpoint.post(
            http,
            tokenUrl,
            mapOf(
                "grant_type" to "urn:ietf:params:oauth:grant-type:jwt-bearer",
                "assertion" to assertion,
            ),
            now = now,
        )
        CachedToken(set.accessToken, set.expiresAt ?: (now() + 3600))
    }

    fun encodeCache(token: CachedToken): String = json.encodeToString(CachedToken.serializer(), token)
    fun decodeCache(raw: String?): CachedToken? = raw?.let { runCatching { json.decodeFromString(CachedToken.serializer(), it) }.getOrNull() }

    /** RS256 JWT with iss/scope/aud/iat/exp; private key stays inside this operation and is never logged. */
    private fun signJwt(account: ServiceAccount, now: () -> Long): String {
        val b64 = Base64.getUrlEncoder().withoutPadding()
        val header = b64.encodeToString("""{"alg":"RS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val t = now()
        val payloadText = buildString {
            append('{')
            append("\"iss\":").append(jsonString(account.clientEmail)).append(',')
            append("\"scope\":\"").append(CLOUD_SCOPE).append("\",")
            append("\"aud\":\"").append(TOKEN_URL).append("\",")
            append("\"iat\":").append(t).append(',')
            append("\"exp\":").append(t + 3600)
            append('}')
        }
        val payload = b64.encodeToString(payloadText.toByteArray(Charsets.UTF_8))
        val unsigned = "$header.$payload"
        val keyBytes = Base64.getDecoder().decode(
            account.privateKey
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("\\n", "")
                .replace("\n", "")
                .trim(),
        )
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyBytes))
        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(key)
        sig.update(unsigned.toByteArray(Charsets.US_ASCII))
        return unsigned + "." + b64.encodeToString(sig.sign())
    }

    private fun jsonString(s: String): String = buildString {
        append('"')
        s.forEach { ch -> when (ch) { '\\' -> append("\\\\"); '"' -> append("\\\""); else -> append(ch) } }
        append('"')
    }
}

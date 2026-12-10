package com.nexusai.cloud

import com.nexusai.security.SecretRedactor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

class DevinCloudApiException(val status: Int, message: String) : RuntimeException(message)

private fun JsonObject.str(key: String): String = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.num(key: String): Long = this[key]?.jsonPrimitive?.longOrNull ?: 0L

data class DevinCloudSelf(
    val principalType: String,
    val name: String,
    val orgId: String,
    val devinSessionsOrgId: String,
)

data class DevinCloudSession(
    val sessionId: String,
    val url: String,
    val status: String,
    val statusDetail: String = "",
    val title: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val acusConsumed: Double = 0.0,
    val pullRequests: List<Pair<String, String>> = emptyList(),
) {
    fun render(): String = buildString {
        append("session=").append(sessionId)
        append(" status=").append(status)
        if (statusDetail.isNotBlank()) append("/").append(statusDetail)
        if (title.isNotBlank()) append(" title=").append(title.replace('\n', ' ').take(120))
        append(" acu=").append(acusConsumed)
        append("\nurl=").append(url)
        if (pullRequests.isNotEmpty()) {
            append("\npull_requests:\n")
            pullRequests.forEach { (url, state) -> append("- ").append(url).append(" [").append(state.ifBlank { "unknown" }).append("]\n") }
            setLength(length - 1)
        }
    }
}

data class DevinCloudRepository(
    val fullName: String,
    val path: String,
    val name: String,
    val host: String,
    val description: String = "",
    val language: String = "",
) {
    fun render(): String = buildString {
        append(fullName.ifBlank { path })
        if (language.isNotBlank()) append(" language=").append(language)
        if (host.isNotBlank()) append(" host=").append(host)
        if (description.isNotBlank()) append(" — ").append(description.replace('\n', ' ').take(140))
    }
}

data class DevinCloudMessage(
    val eventId: String,
    val source: String,
    val message: String,
    val createdAt: Long,
    val username: String = "",
)

data class DevinCloudMessagesPage(
    val items: List<DevinCloudMessage>,
    val endCursor: String = "",
    val hasNextPage: Boolean = false,
    val total: Int? = null,
)

data class DevinCloudProbe(
    val self: DevinCloudSelf,
    val orgReadOk: Boolean,
    val orgReadError: String = "",
) {
    fun render(): String = buildString {
        append("Credential accepted by /v3/self: principal=").append(self.principalType)
        append(" name=").append(self.name)
        if (self.orgId.isNotBlank()) append(" token_org=").append(self.orgId)
        if (self.devinSessionsOrgId.isNotBlank()) append(" devin_sessions_org=").append(self.devinSessionsOrgId)
        if (orgReadOk) {
            append("\nOrganization session listing is readable with ViewOrgSessions.")
        } else if (orgReadError.isNotBlank()) {
            append("\nOrganization session listing was not verified: ").append(orgReadError)
        }
    }
}

/** Official Devin Cloud API v3 client. It creates/messages/terminates real Devin sessions; it is not a shell runtime. */
class DevinCloudClient(
    private val http: OkHttpClient,
    private val tokenProvider: suspend () -> String?,
    private val orgProvider: suspend () -> String?,
    private val baseUrl: String = DEFAULT_BASE_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private suspend fun token(): String = tokenProvider()?.trim()?.takeIf { it.isNotEmpty() }
        ?: throw DevinCloudApiException(401, "Devin Cloud API token is not configured. Configure it in Hub -> Cloud agents.")

    private suspend fun org(): String {
        val raw = orgProvider()?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw DevinCloudApiException(400, "Devin Cloud organization id is not configured. Configure it in Hub -> Cloud agents.")
        requireOrgId(raw)
        return raw
    }

    private suspend fun request(method: String, path: String, body: JsonObject? = null, orgHeader: Boolean = false): String = withContext(Dispatchers.IO) {
        val reqBody = body?.toString()?.toRequestBody(jsonMedia)
        val orgHeaderValue = if (orgHeader) runCatching { org() }.getOrNull() else null
        val builder = Request.Builder()
            .url(baseUrl.trimEnd('/') + path)
            .header("Authorization", "Bearer ${token()}")
            .header("Accept", "application/json")
            .header("User-Agent", "NEXUS-AI-Android/6.0")
        if (orgHeaderValue != null) builder.header("x-cog-org-id", orgHeaderValue)
        val req = builder
            .method(method, if (method in setOf("POST", "PUT", "PATCH")) (reqBody ?: "{}".toRequestBody(jsonMedia)) else null)
            .build()
        try {
            http.newCall(req).execute().use { resp ->
                val text = resp.body.string()
                if (!resp.isSuccessful) {
                    val detail = runCatching {
                        json.parseToJsonElement(text).jsonObject["detail"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull().orEmpty()
                    val raw = detail.ifBlank { text }
                    throw DevinCloudApiException(resp.code, "Devin Cloud API HTTP ${resp.code}: ${SecretRedactor.redact(raw).take(420)}")
                }
                text
            }
        } catch (e: DevinCloudApiException) {
            throw e
        } catch (e: Exception) {
            throw DevinCloudApiException(-1, SecretRedactor.redact(e.message ?: "Devin Cloud network request failed").take(420))
        }
    }

    suspend fun self(): DevinCloudSelf {
        val text = request("GET", "/v3/self", orgHeader = true)
        val o = json.parseToJsonElement(text).jsonObject
        val type = o.str("principal_type")
        return DevinCloudSelf(
            principalType = type,
            name = when (type) {
                "service_user" -> o.str("service_user_name")
                else -> o.str("user_name").ifBlank { o.str("service_user_name") }
            },
            orgId = o.str("org_id"),
            devinSessionsOrgId = o.str("devin_sessions_org_id"),
        )
    }

    /** Validates the credential itself and separately probes whether org session listing is readable. */
    suspend fun probe(): DevinCloudProbe {
        val self = self()
        val listed = runCatching { listSessions(1) }
        return DevinCloudProbe(
            self = self,
            orgReadOk = listed.isSuccess,
            orgReadError = listed.exceptionOrNull()?.message.orEmpty(),
        )
    }

    suspend fun listSessions(limit: Int = 10): List<DevinCloudSession> {
        val n = limit.coerceIn(1, 200)
        val text = request("GET", "/v3/organizations/${org()}/sessions?first=$n")
        val o = json.parseToJsonElement(text).jsonObject
        val items = o["items"]?.jsonArray ?: return emptyList()
        return items.mapNotNull { runCatching { parseSession(it.jsonObject) }.getOrNull() }
    }

    suspend fun createSession(
        prompt: String,
        title: String = "",
        repos: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        maxAcuLimit: Int? = null,
        devinMode: String = "",
        memoryEnabled: Boolean? = null,
        resumable: Boolean? = null,
    ): DevinCloudSession {
        validatePrompt(prompt)
        val cleanTitle = title.trim()
        require(cleanTitle.length <= 200) { "title must be at most 200 characters" }
        val cleanRepos = validateRepos(repos)
        val cleanTags = validateTags(tags)
        val cleanMode = devinMode.trim()
        require(cleanMode.isEmpty() || cleanMode.matches(MODE)) { "devin_mode must be a lowercase mode name from the Devin API documentation" }
        require(maxAcuLimit == null || maxAcuLimit > 0) { "max_acu_limit must be a positive integer" }
        val payload = buildJsonObject {
            put("prompt", JsonPrimitive(prompt))
            if (cleanTitle.isNotBlank()) put("title", JsonPrimitive(cleanTitle))
            if (cleanRepos.isNotEmpty()) put("repos", buildJsonArray { cleanRepos.forEach { add(JsonPrimitive(it)) } })
            if (cleanTags.isNotEmpty()) put("tags", buildJsonArray { cleanTags.forEach { add(JsonPrimitive(it)) } })
            if (maxAcuLimit != null) put("max_acu_limit", JsonPrimitive(maxAcuLimit))
            if (cleanMode.isNotBlank()) put("devin_mode", JsonPrimitive(cleanMode))
            if (memoryEnabled != null) put("memory_enabled", JsonPrimitive(memoryEnabled))
            if (resumable != null) put("resumable", JsonPrimitive(resumable))
        }
        val text = request("POST", "/v3/organizations/${org()}/sessions", payload)
        return parseSession(json.parseToJsonElement(text).jsonObject)
    }

    suspend fun getSession(sessionId: String): DevinCloudSession {
        val id = normalizeSessionId(sessionId)
        val text = request("GET", "/v3/organizations/${org()}/sessions/$id")
        return parseSession(json.parseToJsonElement(text).jsonObject)
    }


    suspend fun listRepositories(limit: Int = 50, filterName: String = ""): List<DevinCloudRepository> {
        val n = limit.coerceIn(1, 100)
        val filter = filterName.trim().take(120)
        var path = "/v3/organizations/${org()}/repositories?first=$n&load_indexing_status=false"
        if (filter.isNotBlank()) path += "&filter_name=" + URLEncoder.encode(filter, "UTF-8")
        val root = json.parseToJsonElement(request("GET", path)).jsonObject
        return root["items"]?.jsonArray.orEmpty().mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            DevinCloudRepository(
                fullName = obj.str("repo_full_name"),
                path = obj.str("repo_path"),
                name = obj.str("repo_name"),
                host = obj.str("git_connection_host"),
                description = obj.str("repo_description"),
                language = obj.str("repo_language"),
            )
        }.filter { it.fullName.isNotBlank() || it.path.isNotBlank() }
    }

    suspend fun listMessages(sessionId: String, limit: Int = 50, after: String = ""): DevinCloudMessagesPage {
        val id = normalizeSessionId(sessionId)
        val n = limit.coerceIn(1, 200)
        val suffix = buildString {
            append("/v3/organizations/").append(org()).append("/sessions/").append(id).append("/messages?first=").append(n)
            val cursor = after.trim()
            if (cursor.isNotEmpty()) {
                require(cursor.matches(CURSOR)) { "after cursor contains unsupported characters" }
                append("&after=").append(URLEncoder.encode(cursor, "UTF-8"))
                }
        }
        val text = request("GET", suffix)
        val o = json.parseToJsonElement(text).jsonObject
        val items = o["items"]?.jsonArray.orEmpty().mapNotNull { item ->
            runCatching {
                val m = item.jsonObject
                DevinCloudMessage(
                    eventId = m.str("event_id"),
                    source = m.str("source"),
                    message = m.str("message"),
                    createdAt = m.num("created_at"),
                    username = m.str("username"),
                )
            }.getOrNull()
        }
        return DevinCloudMessagesPage(
            items = items,
            endCursor = o.str("end_cursor"),
            hasNextPage = o["has_next_page"]?.jsonPrimitive?.booleanOrNull == true,
            total = o["total"]?.jsonPrimitive?.intOrNull,
        )
    }

    suspend fun sendMessage(sessionId: String, message: String) {
        val id = normalizeSessionId(sessionId)
        validatePrompt(message, label = "message")
        request("POST", "/v3/organizations/${org()}/sessions/$id/messages", buildJsonObject {
            put("message", JsonPrimitive(message))
        })
    }

    suspend fun terminateSession(sessionId: String, archive: Boolean = false) {
        val id = normalizeSessionId(sessionId)
        val query = if (archive) "?archive=true" else ""
        request("DELETE", "/v3/organizations/${org()}/sessions/$id$query")
    }

    private fun parseSession(o: JsonObject): DevinCloudSession {
        val prs = o["pull_requests"]?.jsonArray.orEmpty().mapNotNull { item ->
            runCatching {
                val p = item.jsonObject
                p.str("pr_url") to p.str("pr_state")
            }.getOrNull()
        }
        return DevinCloudSession(
            sessionId = o.str("session_id"),
            url = o.str("url"),
            status = o.str("status"),
            statusDetail = o.str("status_detail"),
            title = o.str("title"),
            createdAt = o.num("created_at"),
            updatedAt = o.num("updated_at"),
            acusConsumed = o["acus_consumed"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            pullRequests = prs,
        )
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.devin.ai"
        const val SECRET_ORG_ID = "devin_cloud_org_id"
        const val SECRET_API_TOKEN = "devin_cloud_api_token"
        const val MAX_PROMPT_CHARS = 30_000

        private val ORG = Regex("""^org-[A-Za-z0-9_-]{3,120}$""")
        private val SESSION = Regex("""^devin-[A-Za-z0-9_-]{3,140}$""")
        private val CURSOR = Regex("""^[A-Za-z0-9_+/.=-]{1,512}$""")
        private val MODE = Regex("""^[a-z0-9][a-z0-9-]{1,40}$""")
        
        fun requireOrgId(value: String) {
            require(ORG.matches(value.trim())) { "organization id must look like org-..." }
        }

        fun normalizeSessionId(input: String): String {
            val clean = input.trim()
            val id = if (clean.startsWith("devin-")) clean else "devin-$clean"
            require(SESSION.matches(id)) { "session id must look like devin-..." }
            return id
        }

        fun validatePrompt(prompt: String, label: String = "prompt") {
            require(prompt.isNotBlank()) { "$label is required" }
            require(prompt.length <= MAX_PROMPT_CHARS) { "$label must be at most $MAX_PROMPT_CHARS characters" }
            require(prompt.none { it == '\u0000' }) { "$label must not contain NUL bytes" }
        }

        fun validateRepos(repos: List<String>): List<String> {
            val clean = repos.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            clean.forEach {
                require(it.length <= 500) { "repository identifiers must be at most 500 characters" }
                require(it.none { c -> c.isISOControl() }) { "repository identifiers must not contain control characters" }
            }
            return clean
        }

        fun validateTags(tags: List<String>): List<String> {
            val clean = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            require(clean.size <= 50) { "at most 50 tags are supported" }
            clean.forEach { tag ->
                require(tag.length <= 256) { "each tag must be at most 256 characters" }
                require(tag.none { it.isISOControl() }) { "tags must not contain control characters" }
            }
            return clean
        }
    }
}

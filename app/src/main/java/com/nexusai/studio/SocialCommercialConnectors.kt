package com.nexusai.studio

import com.nexusai.autonomy.AutonomyController
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder

/**
 * Official REST API connectors for YouTube Data API v3, Instagram Graph API, Gmail API,
 * Google Drive API, and TikTok Open API.
 * Never bypasses provider limits or uses unofficial scraping endpoints.
 * Any external publishing, messaging, or commercial action enforces AutonomyController approval gates.
 */
class SocialCommercialConnectors(
    private val http: OkHttpClient,
    private val secretReader: suspend (String) -> String?,
    private val autonomy: AutonomyController,
    private val audit: AuditLogStore,
    private val youtubeBaseUrl: String = "https://www.googleapis.com/youtube/v3",
    private val instagramBaseUrl: String = "https://graph.facebook.com/v21.0",
    private val gmailBaseUrl: String = "https://gmail.googleapis.com/gmail/v1/users/me",
    private val driveBaseUrl: String = "https://www.googleapis.com/drive/v3",
    private val tiktokBaseUrl: String = "https://open.tiktokapis.com/v2",
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun youtubeSearchTrends(query: String, maxResults: Int = 5): String {
        val apiKey = secretReader(SECRET_YOUTUBE_API_KEY)
            ?: return "NOT_CONFIGURED: save '$SECRET_YOUTUBE_API_KEY' in Settings -> Connections to query YouTube Data API v3."
        val q = URLEncoder.encode(query, "UTF-8")
        val url = "$youtubeBaseUrl/search?part=snippet&type=video&order=viewCount&maxResults=${maxResults.coerceIn(1, 25)}&q=$q&key=$apiKey"
        return auditedGet("youtube", "search_trends", url, bearer = null)
    }

    suspend fun instagramInsights(igUserId: String): String {
        val token = secretReader(SECRET_INSTAGRAM_TOKEN)
            ?: return "NOT_CONFIGURED: save '$SECRET_INSTAGRAM_TOKEN' (Instagram Graph API token) in Connections."
        val url = "$instagramBaseUrl/$igUserId/media?fields=id,caption,like_count,comments_count,timestamp&access_token=$token"
        return auditedGet("instagram", "insights", url, bearer = null)
    }

    suspend fun instagramPublish(igUserId: String, imageUrl: String, caption: String): String {
        autonomy.checkAllowed("social_publish", "instagram_publish:$igUserId")?.let {
            audit.record("social", "instagram_publish_blocked", it, allowed = false)
            return it
        }
        val token = secretReader(SECRET_INSTAGRAM_TOKEN)
            ?: return "NOT_CONFIGURED: save '$SECRET_INSTAGRAM_TOKEN' in Connections."
        val containerUrl = "$instagramBaseUrl/$igUserId/media?image_url=${URLEncoder.encode(imageUrl, "UTF-8")}&caption=${URLEncoder.encode(caption, "UTF-8")}&access_token=$token"
        val containerResponse = auditedPost("instagram", "create_media_container", containerUrl, "{}", bearer = null)
        if (containerResponse.startsWith("ERROR:")) return containerResponse
        val creationId = runCatching {
            Json.parseToJsonElement(containerResponse).jsonObject["id"]?.jsonPrimitive?.content
        }.getOrNull()
        if (creationId.isNullOrBlank()) {
            audit.record("social_instagram", "publish", "missing_creation_id", allowed = false)
            return "ERROR: Instagram media container response did not include a creation id; nothing was published."
        }
        val publishUrl = "$instagramBaseUrl/$igUserId/media_publish?creation_id=${URLEncoder.encode(creationId, "UTF-8")}&access_token=$token"
        return auditedPost("instagram", "publish", publishUrl, "{}", bearer = null)
    }

    suspend fun gmailListMessages(query: String = "", maxResults: Int = 10): String {
        val token = secretReader(SECRET_GOOGLE_OAUTH_TOKEN)
            ?: return "NOT_CONFIGURED: connect Google / save '$SECRET_GOOGLE_OAUTH_TOKEN' for official Gmail API."
        val qParam = if (query.isNotBlank()) "&q=${URLEncoder.encode(query, "UTF-8")}" else ""
        val url = "$gmailBaseUrl/messages?maxResults=${maxResults.coerceIn(1, 25)}$qParam"
        return auditedGet("gmail", "list_messages", url, bearer = token)
    }

    suspend fun driveListFiles(query: String = "", pageSize: Int = 15): String {
        val token = secretReader(SECRET_GOOGLE_OAUTH_TOKEN)
            ?: return "NOT_CONFIGURED: connect Google / save '$SECRET_GOOGLE_OAUTH_TOKEN' for official Google Drive API."
        val qParam = if (query.isNotBlank()) "&q=${URLEncoder.encode(query, "UTF-8")}" else ""
        val url = "$driveBaseUrl/files?pageSize=${pageSize.coerceIn(1, 50)}&fields=files(id,name,mimeType,modifiedTime)$qParam"
        return auditedGet("gdrive", "list_files", url, bearer = token)
    }

    suspend fun tiktokUserMetrics(): String {
        val token = secretReader(SECRET_TIKTOK_TOKEN)
            ?: return "NOT_CONFIGURED: save '$SECRET_TIKTOK_TOKEN' (TikTok Open API OAuth token) in Connections."
        val url = "$tiktokBaseUrl/user/info/?fields=open_id,display_name,follower_count,likes_count,video_count"
        return auditedGet("tiktok", "user_metrics", url, bearer = token)
    }

    private suspend fun auditedGet(service: String, action: String, url: String, bearer: String?): String = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(url).get().apply {
                if (!bearer.isNullOrBlank()) header("Authorization", "Bearer $bearer")
            }.build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body.string().take(6000)
                val ok = resp.isSuccessful
                audit.record("social_$service", action, "http=${resp.code}", allowed = ok)
                if (ok) body else "ERROR: $service HTTP ${resp.code}: ${body.take(400)}"
            }
        } catch (e: Exception) {
            audit.record("social_$service", action, "error=${e.message}", allowed = false)
            "ERROR: $service ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private suspend fun auditedPost(service: String, action: String, url: String, jsonBody: String, bearer: String?): String = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(url).post(jsonBody.toRequestBody(jsonMedia)).apply {
                if (!bearer.isNullOrBlank()) header("Authorization", "Bearer $bearer")
            }.build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body.string().take(6000)
                val ok = resp.isSuccessful
                audit.record("social_$service", action, "http=${resp.code}", allowed = ok)
                if (ok) body else "ERROR: $service HTTP ${resp.code}: ${body.take(400)}"
            }
        } catch (e: Exception) {
            audit.record("social_$service", action, "error=${e.message}", allowed = false)
            "ERROR: $service ${e.message ?: e.javaClass.simpleName}"
        }
    }

    companion object {
        const val SECRET_YOUTUBE_API_KEY = "youtube_api_key"
        const val SECRET_INSTAGRAM_TOKEN = "instagram_graph_token"
        const val SECRET_GOOGLE_OAUTH_TOKEN = "google_oauth_access_token"
        const val SECRET_TIKTOK_TOKEN = "tiktok_open_api_token"
    }
}

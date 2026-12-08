package com.nexusai.studio

import com.nexusai.autonomy.AutonomyController
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Official REST API connectors for YouTube, Instagram/Facebook Graph, Gmail, Google Drive,
 * TikTok Open API, Telegram Bot API and WhatsApp Cloud API.
 * Never bypasses provider limits or uses unofficial scraping endpoints. Publishing/messaging is gated:
 * interactive calls may pass userApproved=true after an in-app confirmation; unattended workflows need a permanent grant.
 */
class SocialCommercialConnectors(
    private val http: OkHttpClient,
    private val secretReader: suspend (String) -> String?,
    private val autonomy: AutonomyController,
    private val audit: AuditLogStore,
    private val youtubeBaseUrl: String = "https://www.googleapis.com/youtube/v3",
    private val youtubeUploadBaseUrl: String = "https://www.googleapis.com/upload/youtube/v3",
    private val instagramBaseUrl: String = "https://graph.facebook.com/v21.0",
    private val facebookBaseUrl: String = "https://graph.facebook.com/v21.0",
    private val whatsappBaseUrl: String = "https://graph.facebook.com/v21.0",
    private val telegramBaseUrl: String = "https://api.telegram.org",
    private val gmailBaseUrl: String = "https://gmail.googleapis.com/gmail/v1/users/me",
    private val driveBaseUrl: String = "https://www.googleapis.com/drive/v3",
    private val tiktokBaseUrl: String = "https://open.tiktokapis.com/v2",
    private val instagramPollDelayMs: Long = 5_000L,
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    /** Process-local proof that a reusable Instagram container was created here for the exact same media inputs. */
    private val instagramCreationIntents = ConcurrentHashMap<String, String>()

    /** Honest integration matrix, including provider-imposed setup requirements and unsupported surfaces. */
    suspend fun capabilityMatrix(): String {
        val secrets = listOf(
            SECRET_YOUTUBE_API_KEY,
            SECRET_GOOGLE_OAUTH_TOKEN,
            SECRET_INSTAGRAM_TOKEN,
            SECRET_FACEBOOK_PAGE_TOKEN,
            SECRET_TIKTOK_TOKEN,
            SECRET_TELEGRAM_BOT_TOKEN,
            SECRET_WHATSAPP_TOKEN,
        ).associateWith { !secretReader(it).isNullOrBlank() }
        fun configured(secret: String) = if (secrets[secret] == true) "configured" else "not_configured"
        val pt = java.util.Locale.getDefault().language.startsWith("pt")
        fun tr(en: String, ptText: String) = if (pt) ptText else en
        fun state(secret: String) = if (secrets[secret] == true) tr("configured", "configurado") else tr("not_configured", "não configurado")
        return buildString {
            append(tr("NEXUS Social official integration matrix", "Matriz oficial de integrações sociais do NEXUS")).append('\n')
            append("- ").append(tr("YouTube read/trends", "Leitura/tendências do YouTube")).append(": ").append(state(SECRET_YOUTUBE_API_KEY)).append(tr("; Data API v3 key.", "; chave da Data API v3.")).append('\n')
            append("- ").append(tr("YouTube upload", "Upload do YouTube")).append(": ").append(state(SECRET_GOOGLE_OAUTH_TOKEN)).append(tr("; OAuth token needs youtube.upload scope.", "; token OAuth precisa do escopo youtube.upload.")).append('\n')
            append("- ").append(tr("Instagram insights/publishing/Reels", "Instagram insights/publicação/Reels")).append(": ").append(state(SECRET_INSTAGRAM_TOKEN)).append(tr("; Business/Creator account + Instagram Graph API.", "; conta Business/Creator + Instagram Graph API.")).append('\n')
            append("- Facebook Pages: ").append(state(SECRET_FACEBOOK_PAGE_TOKEN)).append(tr("; Page access token with pages_manage_posts.", "; token de Página com pages_manage_posts.")).append('\n')
            append("- ").append(tr("TikTok metrics", "Métricas do TikTok")).append(": ").append(state(SECRET_TIKTOK_TOKEN)).append(tr("; TikTok Open API OAuth. Video upload is not enabled in this connector because TikTok approval/scopes vary by app review.", "; OAuth da TikTok Open API. Upload de vídeo não está habilitado porque aprovação/escopos variam conforme revisão do app.")).append('\n')
            append("- ").append(tr("Telegram bots", "Bots do Telegram")).append(": ").append(state(SECRET_TELEGRAM_BOT_TOKEN)).append(tr("; official Bot API sendMessage.", "; sendMessage oficial da Bot API.")).append('\n')
            append("- WhatsApp Cloud API: ").append(state(SECRET_WHATSAPP_TOKEN)).append(tr("; business phone number id + authorized token.", "; id de número comercial + token autorizado.")).append('\n')
            append("- Gmail/Drive: ").append(state(SECRET_GOOGLE_OAUTH_TOKEN)).append(tr("; Google connector scopes decide availability.", "; os escopos do conector Google decidem a disponibilidade.")).append('\n')
            append(tr("- Kwai: unsupported — there is no generally available official public posting API suitable for unattended integration; use assisted/manual export instead of automation.", "- Kwai: não suportado — não há API pública oficial geral adequada para integração autônoma; use exportação manual/assistida em vez de automação."))
        }
    }

    suspend fun youtubeSearchTrends(query: String, maxResults: Int = 5): String {
        val apiKey = secretReader(SECRET_YOUTUBE_API_KEY)
            ?: return "NOT_CONFIGURED: save '$SECRET_YOUTUBE_API_KEY' in Settings -> Connections to query YouTube Data API v3."
        val q = URLEncoder.encode(query, "UTF-8")
        val url = "$youtubeBaseUrl/search?part=snippet&type=video&order=viewCount&maxResults=${maxResults.coerceIn(1, 25)}&q=$q&key=$apiKey"
        return auditedGet("youtube", "search_trends", url, bearer = null)
    }

    /** Official resumable YouTube upload. The OAuth token must have the youtube.upload scope. */
    suspend fun youtubeUploadVideo(videoPath: String, title: String, description: String = "", privacyStatus: String = "private", userApproved: Boolean = false): String {
        blocked("social_publish", "youtube_upload", userApproved)?.let { return it }
        val token = secretReader(SECRET_GOOGLE_OAUTH_TOKEN)
            ?: return "NOT_CONFIGURED: connect Google / save '$SECRET_GOOGLE_OAUTH_TOKEN' with youtube.upload scope."
        val file = File(videoPath)
        if (!file.isFile || file.length() <= 0L) return "ERROR: video file not found or empty: $videoPath"
        val privacy = privacyStatus.lowercase().takeIf { it in setOf("private", "unlisted", "public") } ?: "private"
        return withContext(Dispatchers.IO) {
            try {
                val metadata = """
                    {"snippet":{"title":${jsonString(title.take(100))},"description":${jsonString(description.take(4500))}},"status":{"privacyStatus":"$privacy"}}
                """.trimIndent()
                val init = Request.Builder()
                    .url("$youtubeUploadBaseUrl/videos?uploadType=resumable&part=snippet,status")
                    .header("Authorization", "Bearer $token")
                    .header("X-Upload-Content-Type", "video/mp4")
                    .header("X-Upload-Content-Length", file.length().toString())
                    .post(metadata.toRequestBody(jsonMedia))
                    .build()
                val location = http.newCall(init).execute().use { resp ->
                    val body = resp.body.string().take(600)
                    if (!resp.isSuccessful) return@withContext "ERROR: youtube upload init HTTP ${resp.code}: ${body.take(300)}"
                    resp.header("Location") ?: return@withContext "ERROR: youtube upload init did not return a resumable Location URL"
                }
                val uploadBase = youtubeUploadBaseUrl.toHttpUrlOrNull()
                    ?: return@withContext "ERROR: invalid configured YouTube upload base URL"
                val target = location.toHttpUrlOrNull()
                    ?: return@withContext "ERROR: YouTube returned an invalid resumable upload URL; upload aborted."
                val googleHost = target.host == "googleapis.com" || target.host.endsWith(".googleapis.com")
                val sameConfiguredHost = target.host.equals(uploadBase.host, ignoreCase = true)
                val secureEnough = target.scheme == "https" || uploadBase.scheme != "https"
                if (!secureEnough || (!googleHost && !sameConfiguredHost)) {
                    return@withContext "ERROR: YouTube returned an untrusted resumable upload host; upload aborted before sending the video/token."
                }
                val put = Request.Builder()
                    .url(target)
                    .header("Authorization", "Bearer $token")
                    .put(file.asRequestBody("video/mp4".toMediaType()))
                    .build()
                http.newCall(put).execute().use { resp ->
                    val body = resp.body.string().take(6000)
                    audit.record("social_youtube", "upload_video", "http=${resp.code} bytes=${file.length()}", allowed = resp.isSuccessful)
                    if (resp.isSuccessful) body else "ERROR: youtube upload HTTP ${resp.code}: ${body.take(400)}"
                }
            } catch (e: Exception) {
                audit.record("social_youtube", "upload_video", "error=${e.message}", allowed = false)
                "ERROR: youtube upload ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    suspend fun instagramInsights(igUserId: String): String {
        val token = secretReader(SECRET_INSTAGRAM_TOKEN)
            ?: return "NOT_CONFIGURED: save '$SECRET_INSTAGRAM_TOKEN' (Instagram Graph API token) in Connections."
        val url = "$instagramBaseUrl/$igUserId/media?fields=id,caption,like_count,comments_count,timestamp&access_token=$token"
        return auditedGet("instagram", "insights", url, bearer = null)
    }

    suspend fun instagramPublish(igUserId: String, imageUrl: String, caption: String, userApproved: Boolean = false): String =
        instagramCreateAndPublish(igUserId, mediaParams = mapOf("image_url" to imageUrl, "caption" to caption), action = "instagram_publish", userApproved = userApproved)

    /** Publishes a Reel/video through the official Instagram Graph media container flow; video_url must be public HTTPS. */
    suspend fun instagramPublishReel(igUserId: String, videoUrl: String, caption: String, userApproved: Boolean = false, creationId: String? = null): String =
        instagramCreateAndPublish(igUserId, mediaParams = mapOf("media_type" to "REELS", "video_url" to videoUrl, "caption" to caption), action = "instagram_reel_publish", userApproved = userApproved, existingCreationId = creationId)

    private suspend fun instagramCreateAndPublish(igUserId: String, mediaParams: Map<String, String>, action: String, userApproved: Boolean, existingCreationId: String? = null): String {
        blocked("social_publish", "$action:$igUserId", userApproved)?.let { return it }
        val token = secretReader(SECRET_INSTAGRAM_TOKEN)
            ?: return "NOT_CONFIGURED: save '$SECRET_INSTAGRAM_TOKEN' in Connections."
        var creationId = existingCreationId?.trim().orEmpty()
        val intentFingerprint = instagramMediaFingerprint(igUserId, action, mediaParams)
        if (creationId.isBlank()) {
            val query = mediaParams.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
            val containerUrl = "$instagramBaseUrl/$igUserId/media?$query&access_token=$token"
            val containerResponse = auditedPost("instagram", "create_media_container", containerUrl, "{}", bearer = null)
            if (containerResponse.startsWith("ERROR:")) return containerResponse
            creationId = runCatching {
                Json.parseToJsonElement(containerResponse).jsonObject["id"]?.jsonPrimitive?.content
            }.getOrNull().orEmpty()
            if (creationId.isBlank()) {
                audit.record("social_instagram", "publish", "missing_creation_id", allowed = false)
                return "ERROR: Instagram media container response did not include a creation id; nothing was published."
            }
            instagramCreationIntents[creationId] = intentFingerprint
        } else if (instagramCreationIntents[creationId] != intentFingerprint) {
            audit.record("social_instagram", "publish", "unverified_creation_id", allowed = false)
            return "ERROR: creation_id was not created by this app for the exact same Instagram account and media parameters; create a new container instead of publishing an unverified container."
        }
        if (mediaParams.containsKey("video_url")) {
            val ready = waitForInstagramContainer(igUserId, creationId, token)
            if (ready != null) return ready
        }
        val publishUrl = "$instagramBaseUrl/$igUserId/media_publish?creation_id=${URLEncoder.encode(creationId, "UTF-8")}&access_token=$token"
        return auditedPost("instagram", "publish", publishUrl, "{}", bearer = null)
    }

    private fun instagramMediaFingerprint(igUserId: String, action: String, mediaParams: Map<String, String>): String {
        val canonical = buildString {
            append(igUserId).append('\u0000').append(action).append('\u0000')
            mediaParams.toSortedMap().forEach { (key, value) ->
                append(key.length).append(':').append(key).append('\u0000')
                append(value.length).append(':').append(value).append('\u0000')
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    /** Instagram processes video containers asynchronously; publishing before FINISHED is rejected by the Graph API. */
    private suspend fun waitForInstagramContainer(igUserId: String, creationId: String, token: String): String? {
        repeat(12) { attempt ->
            if (attempt > 0 && instagramPollDelayMs > 0) delay(instagramPollDelayMs)
            val statusUrl = "$instagramBaseUrl/$creationId?fields=status_code,status&access_token=$token"
            val body = auditedGet("instagram", "media_container_status", statusUrl, bearer = null)
            if (body.startsWith("ERROR:")) return body
            val obj = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull()
            val statusCode = obj?.get("status_code")?.jsonPrimitive?.content.orEmpty()
            when (statusCode.uppercase()) {
                "FINISHED" -> return null
                "ERROR", "EXPIRED" -> {
                    val detail = obj?.get("status")?.jsonPrimitive?.content.orEmpty().take(220)
                    audit.record("social_instagram", "media_container_status", "failed=$statusCode", allowed = false)
                    return "ERROR: Instagram video container failed before publishing ($statusCode): $detail"
                }
            }
        }
        audit.record("social_instagram", "media_container_status", "timeout", allowed = false)
        return "ERROR: Instagram is still processing video container_id=$creationId; it was not published. Retry the same publish with creation_id=$creationId after processing finishes instead of creating a new container. The retry is accepted only in the same app process where that container was created."
    }

    /** Official Facebook Pages post. Requires a Page access token with pages_manage_posts. */
    suspend fun facebookPagePost(pageId: String, message: String, link: String = "", userApproved: Boolean = false): String {
        blocked("social_publish", "facebook_page_post:$pageId", userApproved)?.let { return it }
        val token = secretReader(SECRET_FACEBOOK_PAGE_TOKEN)
            ?: return "NOT_CONFIGURED: save '$SECRET_FACEBOOK_PAGE_TOKEN' (Facebook Page access token) in Connections."
        val form = FormBody.Builder()
            .add("message", message)
            .add("access_token", token)
            .apply { if (link.isNotBlank()) add("link", link) }
            .build()
        return auditedPostForm("facebook", "page_post", "$facebookBaseUrl/$pageId/feed", form, bearer = null)
    }

    /** Official Telegram Bot API sendMessage. chat_id can be a user/chat id or @channelusername. */
    suspend fun telegramSendMessage(chatId: String, text: String, userApproved: Boolean = false): String {
        blocked("external_message", "telegram_send:$chatId", userApproved)?.let { return it }
        val token = secretReader(SECRET_TELEGRAM_BOT_TOKEN)
            ?: return "NOT_CONFIGURED: save '$SECRET_TELEGRAM_BOT_TOKEN' in Connections."
        val body = """{"chat_id":${jsonString(chatId)},"text":${jsonString(text.take(4096))},"disable_web_page_preview":false}"""
        return auditedPost("telegram", "send_message", "$telegramBaseUrl/bot$token/sendMessage", body, bearer = null)
    }

    /** Official WhatsApp Cloud API free-form text. Outside the 24h service window providers may require approved templates. */
    suspend fun whatsappSendText(phoneNumberId: String, to: String, text: String, userApproved: Boolean = false): String {
        blocked("external_message", "whatsapp_send:$to", userApproved)?.let { return it }
        val token = secretReader(SECRET_WHATSAPP_TOKEN)
            ?: return "NOT_CONFIGURED: save '$SECRET_WHATSAPP_TOKEN' in Connections."
        val body = """{"messaging_product":"whatsapp","to":${jsonString(to)},"type":"text","text":{"body":${jsonString(text.take(4096))}}}"""
        return auditedPost("whatsapp", "send_text", "$whatsappBaseUrl/$phoneNumberId/messages", body, bearer = token)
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

    private suspend fun blocked(category: String, action: String, userApproved: Boolean): String? {
        val refusal = autonomy.checkAllowed(category, action, userApproved = userApproved) ?: return null
        audit.record("social", "${category}_blocked", "$action: $refusal", allowed = false)
        return refusal
    }

    private fun jsonString(value: String): String = kotlinx.serialization.json.JsonPrimitive(value).toString()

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

    private suspend fun auditedPostForm(service: String, action: String, url: String, form: FormBody, bearer: String?): String = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(url).post(form).apply {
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
        const val SECRET_FACEBOOK_PAGE_TOKEN = "facebook_page_access_token"
        const val SECRET_TELEGRAM_BOT_TOKEN = "telegram_bot_token"
        const val SECRET_WHATSAPP_TOKEN = "whatsapp_cloud_api_token"
    }
}

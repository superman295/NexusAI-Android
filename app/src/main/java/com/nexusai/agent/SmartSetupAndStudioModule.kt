package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.setup.SmartEnvironmentSetup
import com.nexusai.studio.CreativeStudioEngine
import com.nexusai.studio.SocialCommercialConnectors
import com.nexusai.studio.SubtitleCue
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * Exposes Smart Environment Setup (ARM64 check + authorized install + remote fallback),
 * Official Social/Commercial Connectors, and Integrated Creative Studio tools to the NEXUS agent.
 */
internal class SmartSetupAndStudioModule(
    private val setup: SmartEnvironmentSetup,
    private val social: SocialCommercialConnectors,
    private val studio: CreativeStudioEngine,
    private val gate: UserGate,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "smart_setup_check" -> {
                    val tool = args.str("tool")
                    if (tool.isNullOrBlank()) {
                        val lines = setup.catalog.map { r ->
                            "${r.id} (${r.displayName}): arm64_termux=${r.arm64TermuxCompatible}" +
                                if (!r.arm64TermuxCompatible) " -> remote recommended" else ""
                        }
                        ok("Supported setup catalog:\n" + lines.joinToString("\n"))
                    } else {
                        val r = setup.probeTool(tool)
                        ok("[${r.status}] ${r.displayName}: ${r.detail}\nNext: ${r.recommendedAction}")
                    }
                }
                "smart_setup_install" -> {
                    val toolId = args.requireStr("tool")
                    if (!gate.confirm(RiskCategory.SECURITY, "Install and verify '$toolId' via Termux package manager?")) return ToolResult("DECLINED: user declined smart_setup_install for '$toolId'.", null, null, null)
                    val res = setup.installAndVerify(toolId, userApproved = true)
                    if (res.startsWith("ERROR:") || res.startsWith("BLOCKED:") || res.startsWith("APPROVAL_REQUIRED:")) {
                        ToolResult(res, null, null, null)
                    } else {
                        ok(res)
                    }
                }
                "social_youtube_trends" -> ok(social.youtubeSearchTrends(args.requireStr("query"), args.int("max_results") ?: 5))
                "social_instagram_insights" -> ok(social.instagramInsights(args.requireStr("ig_user_id")))
                "social_instagram_publish" -> {
                    val target = args.requireStr("ig_user_id")
                    if (!gate.confirm(RiskCategory.CHANGE, "Publish the supplied media URL and caption publicly on Instagram account $target using the official Graph API?")) return ToolResult("DECLINED by user", null, null, null)
                    ok(social.instagramPublish(target, args.requireStr("image_url"), args.requireStr("caption"), userApproved = true))
                }
                "social_instagram_publish_reel" -> {
                    val target = args.requireStr("ig_user_id")
                    val existingContainer = args.str("creation_id")
                    val videoUrl = args.requireStr("video_url")
                    val caption = args.requireStr("caption")
                    val containerNote = existingContainer?.takeIf { it.isNotBlank() }?.let { " Existing container_id=$it will be reused only if this app created it in this process for these exact inputs." }.orEmpty()
                    if (!gate.confirm(RiskCategory.CHANGE, "Publish a public Instagram Reel on account $target using the official Graph API. video_url=$videoUrl caption=$caption.$containerNote")) return ToolResult("DECLINED by user", null, null, null)
                    ok(social.instagramPublishReel(target, videoUrl, caption, userApproved = true, creationId = existingContainer))
                }
                "social_youtube_upload" -> {
                    val title = args.requireStr("title")
                    if (!gate.confirm(RiskCategory.CHANGE, "Upload '$title' to YouTube with privacy ${args.str("privacy") ?: "private"} using the official YouTube API? The file will leave this device.")) return ToolResult("DECLINED by user", null, null, null)
                    ok(social.youtubeUploadVideo(args.requireStr("video_path"), title, args.str("description") ?: "", args.str("privacy") ?: "private", userApproved = true))
                }
                "social_facebook_page_post" -> {
                    val page = args.requireStr("page_id")
                    if (!gate.confirm(RiskCategory.CHANGE, "Post the supplied message publicly on Facebook Page $page using the official Graph API?")) return ToolResult("DECLINED by user", null, null, null)
                    ok(social.facebookPagePost(page, args.requireStr("message"), args.str("link") ?: "", userApproved = true))
                }
                "social_telegram_send" -> {
                    val chat = args.requireStr("chat_id")
                    if (!gate.confirm(RiskCategory.SEND, "Send this Telegram bot message to $chat?")) return ToolResult("DECLINED by user", null, null, null)
                    ok(social.telegramSendMessage(chat, args.requireStr("text"), userApproved = true))
                }
                "social_whatsapp_send" -> {
                    val to = args.requireStr("to")
                    if (!gate.confirm(RiskCategory.SEND, "Send this WhatsApp Cloud API message to $to? Provider template/24-hour rules still apply.")) return ToolResult("DECLINED by user", null, null, null)
                    ok(social.whatsappSendText(args.requireStr("phone_number_id"), to, args.requireStr("text"), userApproved = true))
                }
                "social_capability_matrix" -> ok(social.capabilityMatrix())
                "social_gmail_list" -> ok(social.gmailListMessages(args.str("query") ?: "", args.int("max_results") ?: 10))
                "social_drive_list" -> ok(social.driveListFiles(args.str("query") ?: "", args.int("page_size") ?: 15))
                "social_tiktok_metrics" -> ok(social.tiktokUserMetrics())
                "studio_generate_image" -> {
                    val asset = studio.generateSvgImage(
                        filename = args.requireStr("filename"),
                        title = args.requireStr("title"),
                        subtitle = args.str("subtitle") ?: "",
                        bgHex = args.str("bg_hex") ?: "#0F172A",
                        accentHex = args.str("accent_hex") ?: "#22D3EE",
                    )
                    ok("Created image ${asset.name} (${asset.bytes} bytes) at ${asset.path}")
                }
                "studio_generate_subtitles" -> {
                    val arr = args["cues"]?.jsonArray ?: throw IllegalArgumentException("cues array required")
                    val cues = arr.map { el ->
                        val o = el.jsonObject
                        SubtitleCue(
                            startSec = o["start_sec"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                            endSec = o["end_sec"]?.jsonPrimitive?.doubleOrNull ?: 2.0,
                            text = o["text"]?.jsonPrimitive?.content.orEmpty(),
                        )
                    }
                    val asset = studio.generateSubtitlesSrt(args.requireStr("filename"), cues)
                    ok("Created subtitles ${asset.name} (${asset.bytes} bytes) at ${asset.path}")
                }
                "studio_produce_video" -> {
                    val srtPath = args.str("subtitle_path")?.takeIf { it.isNotBlank() }?.let(::File)
                    val audioPath = args.str("audio_path")?.takeIf { it.isNotBlank() }?.let(::File)
                    val (asset, msg) = studio.produceVideoMp4(
                        filename = args.requireStr("filename"),
                        durationSec = args.int("duration_sec") ?: 3,
                        width = args.int("width") ?: 640,
                        height = args.int("height") ?: 360,
                        bgColor = args.str("bg_color") ?: "0x0F172A",
                        audioFile = audioPath,
                        subtitleFile = srtPath,
                    )
                    if (asset != null) ok(msg) else fail(msg)
                }
                "studio_extract_thumbnail" -> {
                    val (asset, msg) = studio.extractVideoThumbnail(args.requireStr("input_video"), args.requireStr("output_name"), args.num("time_sec") ?: 1.0)
                    if (asset != null) ok(msg) else fail(msg)
                }
                "studio_cut_clip" -> {
                    val (asset, msg) = studio.cutVideoClip(args.requireStr("input_video"), args.requireStr("output_name"), args.num("start_sec") ?: 0.0, args.num("duration_sec") ?: 10.0)
                    if (asset != null) ok(msg) else fail(msg)
                }
                "studio_vertical_short" -> {
                    val (asset, msg) = studio.createVerticalShort(args.requireStr("input_video"), args.requireStr("output_name"), args.num("start_sec") ?: 0.0, args.num("duration_sec") ?: 30.0, args.int("width") ?: 720, args.int("height") ?: 1280)
                    if (asset != null) ok(msg) else fail(msg)
                }
                "studio_list_assets" -> {
                    val assets = studio.listAssets()
                    if (assets.isEmpty()) ok("No studio assets created yet.")
                    else ok(assets.joinToString("\n") { "[${it.kind}] ${it.name} (${it.bytes} bytes) -> ${it.path}" })
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(e.message ?: "setup/studio error")
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("smart_setup_check", "Check tool installation and Android ARM64 compatibility (python, node, clang, cmake, ffmpeg, git, android-ndk, remotion, playwright); recommends remote execution when incompatible.", obj("tool" to str("Optional tool ID to probe; omit to list catalog."))),
            ToolSpec("smart_setup_install", "Install and smoke-test an authorized ARM64-compatible tool via Termux.", obj("tool" to str("Tool ID (e.g. python, node, ffmpeg, cmake)."), required = listOf("tool"))),
            ToolSpec("social_youtube_trends", "Query official YouTube Data API v3 for trending/top videos.", obj("query" to str("Search topic."), "max_results" to buildJsonObject { put("type", "integer") }, required = listOf("query"))),
            ToolSpec("social_instagram_insights", "Read recent media metrics via official Instagram Graph API.", obj("ig_user_id" to str("Instagram Business/Creator user ID."), required = listOf("ig_user_id"))),
            ToolSpec("social_instagram_publish", "Publish media via official Instagram Graph API (requires explicit user approval or permanent grant).", obj("ig_user_id" to str("IG user ID."), "image_url" to str("Public HTTPS image URL."), "caption" to str("Post caption."), required = listOf("ig_user_id", "image_url", "caption"))),
            ToolSpec("social_instagram_publish_reel", "Publish a video/Reel via official Instagram Graph API using a public HTTPS video_url after explicit user approval. On processing timeout, retry with the returned creation_id to avoid duplicate containers.", obj("ig_user_id" to str("IG user ID."), "video_url" to str("Public HTTPS video URL."), "caption" to str("Reel caption."), "creation_id" to str("Optional media container id returned by a previous timeout in this same app process; accepted only for the exact same inputs."), required = listOf("ig_user_id", "video_url", "caption"))),
            ToolSpec("social_youtube_upload", "Upload a local video file through the official YouTube resumable upload API after explicit user approval. OAuth token needs youtube.upload scope.", obj("video_path" to str("Local video file path."), "title" to str("Video title."), "description" to str("Description."), "privacy" to str("private, unlisted or public."), required = listOf("video_path", "title"))),
            ToolSpec("social_facebook_page_post", "Post a text/link update to a Facebook Page using the official Graph API after approval.", obj("page_id" to str("Facebook Page id."), "message" to str("Post text."), "link" to str("Optional HTTPS link."), required = listOf("page_id", "message"))),
            ToolSpec("social_telegram_send", "Send a message through the official Telegram Bot API after approval.", obj("chat_id" to str("Telegram chat id or @channelusername."), "text" to str("Message text."), required = listOf("chat_id", "text"))),
            ToolSpec("social_whatsapp_send", "Send a text through the official WhatsApp Cloud API after approval. Template/24-hour provider rules still apply.", obj("phone_number_id" to str("WhatsApp Business phone number id."), "to" to str("Recipient phone number."), "text" to str("Message text."), required = listOf("phone_number_id", "to", "text"))),
            ToolSpec("social_capability_matrix", "Show which official social integrations are configured, their provider requirements, and honest unsupported surfaces such as Kwai.", obj()),
            ToolSpec("social_gmail_list", "List recent messages via official Gmail API.", obj("query" to str("Optional Gmail search query."), "max_results" to buildJsonObject { put("type", "integer") })),
            ToolSpec("social_drive_list", "List files via official Google Drive API.", obj("query" to str("Optional Drive query."), "page_size" to buildJsonObject { put("type", "integer") })),
            ToolSpec("social_tiktok_metrics", "Fetch account metrics via official TikTok Open API.", obj()),
            ToolSpec("studio_generate_image", "Generate a real SVG visual graphic/thumbnail in the Creative Studio.", obj("filename" to str("Output filename."), "title" to str("Main title text."), "subtitle" to str("Optional subtitle."), "bg_hex" to str("Background hex."), "accent_hex" to str("Accent hex."), required = listOf("filename", "title"))),
            ToolSpec(
                "studio_generate_subtitles",
                "Generate a real SRT subtitle file from timed cues.",
                obj(
                    "filename" to str("Output .srt filename."),
                    "cues" to buildJsonObject {
                        put("type", "array")
                        put("description", "Array of {start_sec, end_sec, text}.")
                        put(
                            "items",
                            obj(
                                "start_sec" to buildJsonObject { put("type", "number") },
                                "end_sec" to buildJsonObject { put("type", "number") },
                                "text" to str("Subtitle text."),
                                required = listOf("start_sec", "end_sec", "text"),
                            ),
                        )
                    },
                    required = listOf("filename", "cues"),
                ),
            ),
            ToolSpec("studio_produce_video", "Render a real playable MP4 video with audio and optional SRT subtitles using FFmpeg.", obj("filename" to str("Output .mp4 filename."), "duration_sec" to buildJsonObject { put("type", "integer") }, "width" to buildJsonObject { put("type", "integer") }, "height" to buildJsonObject { put("type", "integer") }, "bg_color" to str("FFmpeg hex color (e.g. 0x0F172A)."), "audio_path" to str("Optional WAV/MP3 path."), "subtitle_path" to str("Optional SRT path."), required = listOf("filename"))),
            ToolSpec("studio_extract_thumbnail", "Extract a real JPEG frame from a video with FFmpeg.", obj("input_video" to str("Input video path."), "output_name" to str("Output JPG name."), "time_sec" to buildJsonObject { put("type", "number") }, required = listOf("input_video", "output_name"))),
            ToolSpec("studio_cut_clip", "Cut a real accurate video segment with FFmpeg re-encoding.", obj("input_video" to str("Input video path."), "output_name" to str("Output MP4 name."), "start_sec" to buildJsonObject { put("type", "number") }, "duration_sec" to buildJsonObject { put("type", "number") }, required = listOf("input_video", "output_name"))),
            ToolSpec("studio_vertical_short", "Convert a real horizontal/long-form video segment to a vertical 9:16 short with FFmpeg crop and scale.", obj("input_video" to str("Input video path."), "output_name" to str("Output MP4 name."), "start_sec" to buildJsonObject { put("type", "number") }, "duration_sec" to buildJsonObject { put("type", "number") }, "width" to buildJsonObject { put("type", "integer") }, "height" to buildJsonObject { put("type", "integer") }, required = listOf("input_video", "output_name"))),
            ToolSpec("studio_list_assets", "List generated images, audio, subtitles, and videos in the Creative Studio workspace.", obj()),
        )
    }
}

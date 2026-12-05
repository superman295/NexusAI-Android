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
                "social_instagram_publish" -> ok(social.instagramPublish(args.requireStr("ig_user_id"), args.requireStr("image_url"), args.requireStr("caption")))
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
            ToolSpec("studio_list_assets", "List generated images, audio, subtitles, and videos in the Creative Studio workspace.", obj()),
        )
    }
}

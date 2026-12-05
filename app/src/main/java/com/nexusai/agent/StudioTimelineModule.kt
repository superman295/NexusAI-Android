package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.studio.StudioFormat
import com.nexusai.studio.StudioGenerators
import com.nexusai.studio.StudioRenderer
import com.nexusai.studio.StudioTimeline
import com.nexusai.studio.StudioWorkspace
import com.nexusai.studio.StudioProductionCenter
import com.nexusai.studio.StudioVideoProviderConfig
import com.nexusai.studio.StudioVideoProviderKind
import com.nexusai.risk.RiskCategory
import com.nexusai.studio.studioJson
import com.nexusai.voice.VoiceAssistantCenter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement

internal class StudioTimelineModule(
    private val projects: StudioWorkspace,
    private val renderer: StudioRenderer,
    private val generators: StudioGenerators,
    private val productions: StudioProductionCenter? = null,
    private val gate: UserGate? = null,
) : ToolModule {
    override val specs = SPECS

    override suspend fun run(name: String, args: kotlinx.serialization.json.JsonObject, context: ToolContext): ToolResult {
        val output = try {
            when (name) {
                "studio_projects" -> studioJson.encodeToString(projects.list().take(50).map { it.id + " " + it.title })
                "studio_timeline_new" -> studioJson.encodeToString(projects.create(args.requireStr("title"),
                    args["format"]?.let { studioJson.decodeFromJsonElement<StudioFormat>(it) } ?: StudioFormat()))
                "studio_timeline_get" -> studioJson.encodeToString(projects.get(args.requireStr("id")))
                "studio_timeline_update" -> studioJson.encodeToString(projects.update(
                    args.requireStr("id"), args.requireInt("revision"),
                    studioJson.decodeFromJsonElement<StudioTimeline>(args["timeline"] ?: throw ArgException("timeline is required")),
                ))
                "studio_title_card" -> studioJson.encodeToString(generators.titleCard(args.requireStr("id"),
                    args.requireStr("title"), args.str("subtitle").orEmpty()).media.last())
                "studio_narrate_ptbr" -> studioJson.encodeToString(generators.narration(args.requireStr("id"),
                    args.requireStr("text"), VoiceAssistantCenter.config.value.speechVoice()).media.last())
                "studio_analyze_media" -> studioJson.encodeToString(renderer.analyze(args.requireStr("id"), args.requireStr("assetId")))
                "studio_timeline_render" -> studioJson.encodeToString(renderer.render(args.requireStr("id")))
                "studio_timeline_export" -> projects.export(args.requireStr("id"))?.let { studioJson.encodeToString(it) }
                    ?: JsonNull.toString()
                "studio_video_provider_config" -> {
                    val center = productions ?: throw ArgException("production center unavailable")
                    val kind = args.str("kind")?.let { StudioVideoProviderKind.valueOf(it.uppercase()) }
                    val current = center.providerConfig()
                    studioJson.encodeToString(center.saveProviderConfig(current.copy(
                        kind = kind ?: current.kind,
                        model = args.str("model") ?: current.model,
                        aspectRatio = args.str("aspectRatio") ?: current.aspectRatio,
                        resolution = args.str("resolution") ?: current.resolution,
                    )))
                }
                "studio_research_references" -> studioJson.encodeToString((productions ?: throw ArgException("production center unavailable"))
                    .research(args.requireStr("id"), args.requireStr("query"), args.int("max_results") ?: 6))
                "studio_reference_add" -> studioJson.encodeToString((productions ?: throw ArgException("production center unavailable"))
                    .addReference(args.requireStr("id"), args.requireStr("title"), args.requireStr("url"), args.str("snippet").orEmpty()))
                "studio_storyboard_from_script" -> studioJson.encodeToString((productions ?: throw ArgException("production center unavailable"))
                    .storyboard(args.requireStr("id"), args.requireStr("script"), args.int("defaultDurationMs")?.toLong() ?: 3_000))
                "studio_storyboard_update_scene" -> {
                    val refs = (args["visualReferenceAssetIds"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    studioJson.encodeToString((productions ?: throw ArgException("production center unavailable")).updateScene(
                        args.requireStr("id"), args.requireStr("sceneId"), args.str("title"), args.str("script"), args.str("visualPrompt"),
                        args.int("durationMs")?.toLong(), refs.ifEmpty { null },
                    ))
                }
                "studio_scene_generate_clip" -> {
                    val center = productions ?: throw ArgException("production center unavailable")
                    if (center.providerConfig().kind == StudioVideoProviderKind.GEMINI_OMNI) {
                        val allowed = gate?.confirm(RiskCategory.MONEY, "Generate one paid/quota-consuming Gemini Omni video clip for this Studio scene?") != false
                        if (!allowed) return ToolResult("DECLINED: user declined Gemini video generation.", null, null, null)
                    }
                    studioJson.encodeToString(center.generateClip(args.requireStr("id"), args.requireStr("sceneId")))
                }
                "studio_scene_import_clip" -> studioJson.encodeToString((productions ?: throw ArgException("production center unavailable"))
                    .importClipToTimeline(args.requireStr("id"), args.requireStr("sceneId"), args.str("versionId")))
                "studio_production_get" -> studioJson.encodeToString((productions ?: throw ArgException("production center unavailable"))
                    .production(args.requireStr("id")))
                "studio_production_summary" -> studioJson.encodeToString((productions ?: throw ArgException("production center unavailable"))
                    .summary(args.requireStr("id")))

                else -> "ERROR: unknown timeline tool"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "ERROR: ${e.message ?: "Falha no Creative Studio."}"
        }
        return ToolResult(output, null, null, null)
    }

    companion object {
        private val id = "id" to str("Studio project id from studio_projects or studio_timeline_new.")
        private val title = "title" to str("Title.")
        private val format = obj(
            "aspect" to enumProp("Canvas aspect ratio.", listOf("PORTRAIT", "LANDSCAPE", "SQUARE")),
            "resolution" to prop("integer", "Short edge, 360/480/720/1080."),
            "fps" to prop("integer", "24/25/30/60 fps."), "crf" to prop("integer", "H.264 quality 18 to 32."),
        )
        private val assetId = "assetId" to str("ID of project media.")
        private val durationMs = "durationMs" to prop("integer", "Duration in milliseconds.")
        private val trimStartMs = "trimStartMs" to prop("integer", "First source millisecond to include.")
        private val startMs = "startMs" to prop("integer", "Position in timeline in milliseconds.")
        private val timeline = obj(
            "format" to format,
            "scenes" to arr(obj(assetId, durationMs, trimStartMs, "keepAudio" to prop("boolean", "Keep video sound."),
                "fadeMs" to prop("integer", "Fade at beginning and end, in milliseconds."),
                "color" to enumProp("Color grade.", listOf("ORIGINAL", "WARM", "MONOCHROME")),
                required = listOf("assetId", "durationMs"))),
            "audio" to arr(obj(assetId, startMs, trimStartMs, "gainPercent" to prop("integer", "Audio gain 0 to 200 percent."),
                required = listOf("assetId"))),
            "captions" to arr(obj(startMs, "endMs" to prop("integer", "Caption end position in milliseconds."),
                "text" to str("Caption text."), required = listOf("startMs", "endMs", "text"))),
            required = listOf("scenes"),
        )

        val SPECS = listOf(
            ToolSpec("studio_projects", "List editable audiovisual projects / projetos de vídeo.", obj()),
            ToolSpec("studio_timeline_new", "Create an editable Studio project. Generates no media until explicitly requested.",
                obj(title, "format" to format, required = listOf("title"))),
            ToolSpec("studio_timeline_get", "Read current revision, imported assets, scenes, sound tracks and captions.", obj(id, required = listOf("id"))),
            ToolSpec("studio_timeline_update", "Save the complete timeline for the expected revision. Keep existing tracks and format when editing only a scene.",
                obj(id, "revision" to prop("integer", "Revision read from studio_timeline_get."),
                    "timeline" to timeline, required = listOf("id", "revision", "timeline"))),
            ToolSpec("studio_title_card", "Make a real PNG title card and add it to the project's media library.",
                obj(id, title, "subtitle" to str("Optional subtitle."), required = listOf("id", "title"))),
            ToolSpec("studio_narrate_ptbr", "Generate a WAV narration with a local installed Android pt-BR voice. Add its asset ID to an audio track to use it.",
                obj(id, "text" to str("Narration text in Brazilian Portuguese."), required = listOf("id", "text"))),
            ToolSpec("studio_analyze_media", "Analyze up to 90 seconds of imported audio or video using FFmpeg. Returns scene changes and silent intervals for review and editing.",
                obj(id, assetId, required = listOf("id", "assetId"))),
            ToolSpec("studio_timeline_render", "Render a real MP4 via the Termux bridge, reuse validated scenes, verify output with FFprobe/decode, and return the exported path and QA warnings. Renderização de vídeo.",
                obj(id, required = listOf("id"))),
            ToolSpec("studio_timeline_export", "Read the latest completed and verified export for a project, or null.", obj(id, required = listOf("id"))),
            ToolSpec("studio_video_provider_config", "Configure the real Studio video provider: LOCAL_FFMPEG animatic or GEMINI_OMNI AI video. No credential is stored here; Gemini uses the existing encrypted Gemini API key.",
                obj("kind" to enumProp("Video provider.", listOf("LOCAL_FFMPEG", "GEMINI_OMNI")),
                    "model" to str("Gemini video model, default gemini-omni-1.2-flash."),
                    "aspectRatio" to enumProp("Video aspect.", listOf("9:16", "16:9", "1:1")),
                    "resolution" to enumProp("Gemini output resolution.", listOf("360p", "720p", "1080p", "4k")))),
            ToolSpec("studio_research_references", "Research web references with titles, URLs and snippets, then persist them by project for storyboard/scene use.",
                obj(id, "query" to str("Research query."), "max_results" to prop("integer", "1-8 results."), required = listOf("id", "query"))),
            ToolSpec("studio_reference_add", "Add a vetted reference source URL manually to a Studio production when the exact source is already known.",
                obj(id, "title" to str("Source title."), "url" to str("HTTP(S) source URL."), "snippet" to str("Short relevant excerpt/summary."), required = listOf("id", "title", "url"))),
            ToolSpec("studio_storyboard_from_script", "Convert a script into an editable storyboard with scenes, prompts, durations and source references. One line per scene works best.",
                obj(id, "script" to str("Script, preferably one scene per line."), "defaultDurationMs" to prop("integer", "Default scene duration 1000-15000 ms."), required = listOf("id", "script"))),
            ToolSpec("studio_storyboard_update_scene", "Edit one storyboard scene text, visual prompt, duration or visual reference image asset IDs.",
                obj(id, "sceneId" to str("Storyboard scene id."), "title" to str("Optional title."), "script" to str("Optional scene script."),
                    "visualPrompt" to str("Optional provider prompt."), "durationMs" to prop("integer", "1000-15000 ms."),
                    "visualReferenceAssetIds" to arr(str("Project image asset id."), "At most 6 visual reference image asset IDs."),
                    required = listOf("id", "sceneId"))),
            ToolSpec("studio_scene_generate_clip", "Generate one short clip version for a single storyboard scene with the configured provider. Keeps versions and prior reference frames so one scene can be regenerated without replacing others.",
                obj(id, "sceneId" to str("Storyboard scene id."), required = listOf("id", "sceneId"))),
            ToolSpec("studio_scene_import_clip", "Import a generated scene clip version into the editable timeline, replacing that scene's prior clip when present.",
                obj(id, "sceneId" to str("Storyboard scene id."), "versionId" to str("Optional generated version id; default latest."), required = listOf("id", "sceneId"))),
            ToolSpec("studio_production_get", "Read the persisted production state: script, references with sources, editable storyboard and per-scene clip versions.", obj(id, required = listOf("id"))),
            ToolSpec("studio_production_summary", "Summarize generated scenes, source count, provider readiness, timeline progress and configuration dependencies.", obj(id, required = listOf("id"))),
        )
    }
}

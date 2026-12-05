package com.nexusai.agent

import com.nexusai.model.ToolSpec
import com.nexusai.studio.StudioFormat
import com.nexusai.studio.StudioGenerators
import com.nexusai.studio.StudioRenderer
import com.nexusai.studio.StudioTimeline
import com.nexusai.studio.StudioWorkspace
import com.nexusai.studio.studioJson
import com.nexusai.voice.VoiceAssistantCenter
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.decodeFromJsonElement

internal class StudioTimelineModule(
    private val projects: StudioWorkspace,
    private val renderer: StudioRenderer,
    private val generators: StudioGenerators,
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
        )
    }
}

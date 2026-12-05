package com.nexusai.studio

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StudioRendererTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun timelineVersionsRejectStaleEditsAndInvalidCaptions() = runBlocking {
        val metadata = temp.newFolder("metadata")
        val shared = temp.newFolder("shared")
        val studio = StudioWorkspace(metadata, shared)
        val project = studio.create("Ciência")
        val imported = studio.importMedia(project.id, "figura.png") { byteArrayOf(1).inputStream() }
        val scene = StudioScene(imported.media.single().id, durationMs = 2_000)
        val timeline = imported.timeline.copy(scenes = listOf(scene))
        val edited = studio.update(project.id, imported.revision, timeline)
        assertEquals(edited, StudioWorkspace(metadata, shared).get(project.id))
        assertThrows(IllegalStateException::class.java) { runBlocking {
            studio.update(project.id, imported.revision, timeline)
        } }
        assertThrows(IllegalArgumentException::class.java) { runBlocking {
            studio.update(project.id, edited.revision, timeline.copy(captions = listOf(
                StudioCaption(1_900, 2_100, "Legendas fora do vídeo"),
            )))
        } }
        Unit
    }

    @Test
    fun rendersSixtySecondsWithMixedAudioAndCaptionsAndReusesScenes() = runBlocking {
        val fixtures = temp.newFolder("fixtures")
        assumeTrue(runCatching { command(fixtures, listOf("ffmpeg", "-version")).exit == 0 }.getOrDefault(false))
        assumeTrue(runCatching { command(fixtures, listOf("ffprobe", "-version")).exit == 0 }.getOrDefault(false))
        val image = File(fixtures, "imagem.png")
        val video = File(fixtures, "video.mp4")
        val voice = File(fixtures, "narração.wav")
        assertEquals(0, command(fixtures, listOf("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "color=blue:s=320x240",
            "-frames:v", "1", "-threads", "1", image.path)).exit)
        assertEquals(0, command(fixtures, listOf("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "testsrc2=s=320x240:r=24:d=31",
            "-f", "lavfi", "-i", "sine=frequency=440:duration=31", "-c:v", "libx264", "-threads", "1",
            "-c:a", "aac", video.path)).exit)
        assertEquals(0, command(fixtures, listOf("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "sine=frequency=590:duration=60",
            voice.path)).exit)
        val studio = StudioWorkspace(temp.newFolder("private"), temp.newFolder("renders"))
        val project = studio.create("Oceano", StudioFormat(resolution = 360, fps = 24))
        val imported = listOf(image, video, voice).fold(project) { current, file ->
            studio.importMedia(current.id, file.name) { file.inputStream() }
        }
        val media = imported.media
        val timeline = imported.timeline.copy(
            scenes = listOf(StudioScene(media[0].id, 30_000),
                StudioScene(media[1].id, 30_000, trimStartMs = 200, fadeMs = 100)),
            audio = listOf(StudioAudio(media[2].id, 100, 0, 80)),
            captions = listOf(StudioCaption(250, 1_400, "No oceano profundo")),
        )
        val edited = studio.update(project.id, imported.revision, timeline)
        var encoded = 0
        val renderer = StudioRenderer(studio) { args, dir ->
            if ("libx264" in args) encoded++
            command(dir, args)
        }

        val first = renderer.render(edited.id)
        assertEquals(60_000L, first.durationMs)
        assertEquals(360, first.width)
        assertEquals(640, first.height)
        assertEquals(2, encoded)
        assertTrue(File(first.path).length() > 1_000)
        val newTimeline = timeline.copy(captions = listOf(StudioCaption(550, 1_800, "Revisão pronta.")))
        val revised = studio.update(edited.id, edited.revision, newTimeline)
        val second = renderer.render(revised.id)
        assertEquals(2, encoded)
        assertEquals(revised.revision, studio.export(revised.id)?.revision)
        assertFalse(StudioRenderer(studio) { args, dir -> command(dir, args) }.cancel(revised.id))
        assertTrue(File(second.path).isFile)
        val dir = File(second.path).parentFile
        assertTrue(dir.listFiles().orEmpty().none { it.name.contains(".partial.") })

        val unavailable = StudioRenderer(studio) { _, _ -> StudioCommandResult(127, "", "ffmpeg not found") }
        val failure = runCatching { unavailable.render(revised.id) }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("ffmpeg not found"))
        assertEquals(second, studio.export(revised.id))
        assertEquals(null, unavailable.progress.value)

        val started = CompletableDeferred<Unit>()
        val cancelled = StudioRenderer(studio) { args, cwd ->
            if (args.any { it.endsWith(".concat") }) {
                File(args.last()).writeText("partial result")
                started.complete(Unit)
                awaitCancellation()
            }
            command(cwd, args)
        }
        val running = async { cancelled.render(revised.id) }
        withTimeout(10_000) { started.await() }
        assertTrue(cancelled.cancel(revised.id))
        running.join()
        assertTrue(running.isCancelled)
        assertEquals(second, studio.export(revised.id))
        assertEquals(null, cancelled.progress.value)
        assertTrue(dir.listFiles().orEmpty().none { it.name.contains(".partial.") })
    }

    @Test
    fun detectsARealSceneChangeAndSilenceInImportedVideo() = runBlocking {
        val dir = temp.newFolder("analysis")
        assumeTrue(runCatching { command(dir, listOf("ffmpeg", "-version")).exit == 0 }.getOrDefault(false))
        assumeTrue(runCatching { command(dir, listOf("ffprobe", "-version")).exit == 0 }.getOrDefault(false))
        val video = File(dir, "cortes.mp4")
        val fixture = command(dir, listOf("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "color=black:s=160x120:d=1.5",
            "-f", "lavfi", "-i", "color=white:s=160x120:d=1.5", "-f", "lavfi", "-i", "sine=frequency=440:duration=1.5",
            "-filter_complex", "[0:v][1:v]concat=n=2:v=1:a=0[v];[2:a]adelay=1500[a]",
            "-map", "[v]", "-map", "[a]", "-c:v", "libx264", "-threads", "1", "-c:a", "aac", video.path))
        assertEquals(fixture.stderr, 0, fixture.exit)
        val studio = StudioWorkspace(temp.newFolder("private"), temp.newFolder("media"))
        val project = studio.create("Mudança de luz")
        val imported = studio.importMedia(project.id, video.name) { video.inputStream() }
        val renderer = StudioRenderer(studio) { args, workspace -> command(workspace, args) }

        val analysis = renderer.analyze(project.id, imported.media.single().id)
        assertTrue(analysis.hasAudio)
        assertTrue(analysis.toString(), analysis.cutCandidatesMs.any { it in 1_250..1_750 })
        assertTrue(analysis.toString(), analysis.silentIntervals.any { it.startMs in 0..100 && it.endMs in 1_400..1_600 })
        assertEquals(imported, studio.get(project.id))
    }

    @Test
    fun preservesLengthAndSyncAcrossThirtyShortScenesAt25Fps() = runBlocking {
        val dir = temp.newFolder("frame-alignment")
        assumeTrue(runCatching { command(dir, listOf("ffmpeg", "-version")).exit == 0 }.getOrDefault(false))
        assumeTrue(runCatching { command(dir, listOf("ffprobe", "-version")).exit == 0 }.getOrDefault(false))
        val image = File(dir, "figura.png")
        val fixture = command(dir, listOf("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "color=blue:s=160x160",
            "-frames:v", "1", "-threads", "1", image.path))
        assertEquals(fixture.stderr, 0, fixture.exit)
        val studio = StudioWorkspace(temp.newFolder("private"), temp.newFolder("media"))
        val project = studio.create("Cortes curtos", StudioFormat(resolution = 360, fps = 25))
        val imported = studio.importMedia(project.id, image.name) { image.inputStream() }
        val scenes = List(30) { StudioScene(imported.media.single().id, 250) }
        studio.update(project.id, imported.revision, imported.timeline.copy(scenes = scenes))

        val export = StudioRenderer(studio) { args, workspace -> command(workspace, args) }.render(project.id)
        assertEquals(7_500L, export.durationMs)
        assertTrue(File(export.path).isFile)
    }

    private fun command(dir: File, args: List<String>): StudioCommandResult {
        val error = File.createTempFile("ffmpeg-", ".log", dir)
        try {
            val process = ProcessBuilder(args).directory(dir).redirectError(error).start()
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            return StudioCommandResult(process.waitFor(), stdout, error.readText())
        } finally {
            error.delete()
        }
    }
}

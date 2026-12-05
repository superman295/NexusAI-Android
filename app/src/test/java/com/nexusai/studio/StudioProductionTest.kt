package com.nexusai.studio

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StudioProductionTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun storyboardKeepsSourcesEditableVersionsAndProviderConfig() = runBlocking {
        val workspace = StudioWorkspace(temp.newFolder("metadata"), temp.newFolder("shared"))
        val project = workspace.create("Teste")
        val center = center(workspace)
        val production = center.storyboard(project.id, """
            Cena 1: Gojo percebe a abertura no domínio de Sukuna.
            Cena 2: Gojo bloqueia o golpe decisivo com energia reversa.
            Cena 3: Gojo vence sem copiar o final original.
        """.trimIndent(), 2_000)
        assertEquals(3, production.scenes.size)
        assertTrue(production.scenes[1].visualPrompt.contains("consistent character"))
        val scene = production.scenes[1]
        center.updateScene(project.id, scene.id, visualPrompt = "Prompt editado", durationMs = 2_500)
        assertEquals("Prompt editado", center.production(project.id).scenes[1].visualPrompt)
        center.saveProviderConfig(StudioVideoProviderConfig(StudioVideoProviderKind.GEMINI_OMNI, resolution = "360p"))
        assertEquals("360p", center.providerConfig().resolution)
        assertEquals(StudioClipStatus.CONFIGURATION_REQUIRED,
            center.generateClip(project.id, scene.id).status)
    }

    @Test
    fun generatesRealLocalClipsImportsVersionsAndRendersTimeline() = runBlocking {
        assumeTrue(ffmpegAvailable())
        val workspace = StudioWorkspace(temp.newFolder("metadata"), temp.newFolder("shared"))
        val project = workspace.create("Gojo final alternativo", StudioFormat(resolution = 360, fps = 24))
        val center = center(workspace)
        val production = center.storyboard(project.id, """
            Gojo sente a expansão de domínio e recua meio passo.
            Sukuna avança com o golpe decisivo, mas Gojo o impede.
            Gojo contra-ataca e vence o confronto em um final alternativo.
        """.trimIndent(), 1_000)
        val first = production.scenes[0]
        val second = production.scenes[1]
        val v1 = center.generateClip(project.id, first.id)
        val v2 = center.generateClip(project.id, second.id)
        assertEquals(StudioClipStatus.GENERATED, v1.status)
        assertEquals(StudioClipStatus.GENERATED, v2.status)
        assertNotNull(v1.outputAssetId)
        assertNotNull(v1.referenceFrameAssetId)
        assertTrue(v2.referenceAssetIds.isNotEmpty())
        center.importClipToTimeline(project.id, first.id)
        val updated = center.importClipToTimeline(project.id, second.id)
        assertEquals(2, updated.timeline.scenes.size)
        assertEquals(v1.outputAssetId, updated.timeline.scenes[0].assetId)
        val replacement = center.generateClip(project.id, first.id)
        assertEquals(2, replacement.version)
        val replaced = center.importClipToTimeline(project.id, first.id)
        assertEquals(replacement.outputAssetId, replaced.timeline.scenes[0].assetId)
        val export = StudioRenderer(workspace) { args, dir -> command(dir, args) }.render(replaced.id)
        assertTrue(File(export.path).isFile)
        assertTrue(File(export.path).length() > 1_000)
        assertEquals(2_000L, export.durationMs)
    }



    @Test
    fun gojoVersusSukunaAlternativeEndingProducesRealMp4AndEvidence() = runBlocking {
        assumeTrue(ffmpegAvailable())
        val workspace = StudioWorkspace(temp.newFolder("metadata"), temp.newFolder("shared"))
        val project = workspace.create("Gojo x Sukuna — final alternativo", StudioFormat(resolution = 360, fps = 24))
        val center = center(workspace)
        listOf(
            Triple("Satoru Gojo — Wikipedia", "https://en.wikipedia.org/wiki/Satoru_Gojo", "Referência para identidade, poderes e papel do personagem Gojo."),
            Triple("Ryomen Sukuna — Wikipedia", "https://en.wikipedia.org/wiki/Ryomen_Sukuna", "Referência para identidade, poderes e papel do antagonista Sukuna."),
            Triple("Jujutsu Kaisen — Wikipedia", "https://en.wikipedia.org/wiki/Jujutsu_Kaisen", "Referência para mundo, energia amaldiçoada e contexto da obra."),
        ).forEach { center.addReference(project.id, it.first, it.second, it.third) }
        val script = """
            Sukuna expande seu domínio e o espaço ao redor se enche de cortes invisíveis.
            Gojo lê o ritmo do ataque, recua meio passo e protege o próprio corpo com o Ilimitado.
            O golpe decisivo de Sukuna chega, mas Gojo o impede no último instante com energia reversa.
            Gojo contra-ataca em sequência original, quebra a pressão do domínio e imobiliza Sukuna.
            O domínio desaparece; Gojo permanece de pé, vencido o confronto neste final alternativo.
        """.trimIndent()
        val storyboard = center.storyboard(project.id, script, 2_000)
        val versions = storyboard.scenes.map { scene ->
            val version = center.generateClip(project.id, scene.id)
            assertEquals(scene.title, StudioClipStatus.GENERATED, version.status)
            center.importClipToTimeline(project.id, scene.id)
            scene to version
        }
        val updated = workspace.get(project.id)
        assertEquals(5, updated.timeline.scenes.size)
        val export = StudioRenderer(workspace) { args, dir -> command(dir, args) }.render(project.id)
        assertEquals(10_000L, export.durationMs)
        assertTrue(File(export.path).isFile)
        assertTrue(File(export.path).length() > 5_000)
        val outDir = File(System.getProperty("user.dir"), "build/outputs/studio-test").apply { mkdirs() }
        val mp4 = File(outDir, "gojo-sukuna-final-alternativo.mp4")
        File(export.path).copyTo(mp4, overwrite = true)
        val report = File(outDir, "gojo-sukuna-relatorio.md")
        report.writeText(buildString {
            append("# Teste Gojo x Sukuna — final alternativo\n\n")
            append("MP4: ").append(mp4.absolutePath).append("\n")
            append("Duração validada: ").append(export.durationMs).append(" ms; resolução: ")
                .append(export.width).append('x').append(export.height).append("\n\n")
            append("## Cenas geradas\n")
            versions.forEach { (scene, version) ->
                append("- Cena ").append(scene.index + 1).append(": ").append(scene.title)
                    .append(" — versão ").append(version.version).append(", provedor ").append(version.provider)
                    .append(", asset ").append(version.outputAssetId).append("\n")
            }
            append("\n## Fontes usadas\n")
            center.production(project.id).references.forEach { append("- ").append(it.title).append(" — ").append(it.url).append("\n") }
            append("\n## Dependências de configuração\n")
            append("- Teste executado com LOCAL_FFMPEG: exige FFmpeg/ffprobe e não é vídeo de IA.\n")
            append("- GEMINI_OMNI: exige chave Gemini existente, rede e cota; gera vídeo de IA real via Interactions API.\n")
            append("- Timeline/render final: exige FFmpeg/ffprobe e acesso à pasta compartilhada no Android.\n")
        })
        assertTrue(mp4.isFile)
        assertTrue(report.isFile)
    }

    @Test
    fun sendsRealGeminiOmniInteractionAndImportsReturnedMp4() = runBlocking {
        assumeTrue(ffmpegAvailable())
        val fixtureDir = temp.newFolder("gemini-fixture")
        val source = File(fixtureDir, "retorno.mp4")
        assertEquals(0, command(fixtureDir, listOf("ffmpeg", "-v", "error", "-f", "lavfi", "-i", "testsrc2=s=160x90:r=24:d=1",
            "-f", "lavfi", "-i", "sine=frequency=330:duration=1", "-c:v", "libx264", "-threads", "1", "-pix_fmt", "yuv420p",
            "-c:a", "aac", source.path)).exit)
        val server = MockWebServer()
        try {
            server.start()
            val encoded = Base64.getEncoder().encodeToString(source.readBytes())
            server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(200).setBody("""
                {"steps":[{"type":"model_output","content":[{"type":"video","mime_type":"video/mp4","data":"$encoded"}]}],"status":"completed"}
            """.trimIndent()))
            val workspace = StudioWorkspace(temp.newFolder("metadata"), temp.newFolder("shared"))
            val project = workspace.create("Gemini teste", StudioFormat(resolution = 360, fps = 24))
            val center = StudioProductionCenter(workspace, temp.root, OkHttpClient(), { args, dir -> command(dir, args) }, geminiKey = { "test-key" },
                geminiBaseUrl = server.url("/").toString().removeSuffix("/"))
            center.saveProviderConfig(StudioVideoProviderConfig(StudioVideoProviderKind.GEMINI_OMNI, resolution = "360p"))
            val scene = center.storyboard(project.id, "Cena 1: Gojo bloqueia Sukuna.", 3_000).scenes.single()
            val version = center.generateClip(project.id, scene.id)
            assertEquals(StudioClipStatus.GENERATED, version.status)
            val request = server.takeRequest()
            assertEquals("/v1beta/interactions?key=test-key", request.path)
            val body = request.body.readUtf8()
            assertTrue(body.contains("gemini-omni-1.2-flash"))
            assertTrue(body.contains("\"type\":\"video\""))
            assertTrue(File(version.outputPath!!).isFile)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun parsesDuckDuckGoSourcesWithUrlsAndSnippets() = runBlocking {
        val workspace = StudioWorkspace(temp.newFolder("metadata"), temp.newFolder("shared"))
        val center = center(workspace)
        val parsed = center.parseDuckDuckGo("""
            <div class="result results_links"><a rel="nofollow" class="result__a" href="/l/?uddg=https%3A%2F%2Fexample.com%2Fgojo">Satoru Gojo reference</a>
            <a class="result__snippet">Character background and abilities.</a></div></div>
        """.trimIndent(), "gojo sukuna", 3)
        assertEquals(1, parsed.size)
        assertEquals("https://example.com/gojo", parsed[0].url)
        assertTrue(parsed[0].snippet.contains("abilities"))
    }

    private fun center(workspace: StudioWorkspace): StudioProductionCenter =
        StudioProductionCenter(workspace, temp.root, OkHttpClient(), { args, dir -> command(dir, args) }, geminiKey = { null })

    private fun ffmpegAvailable(): Boolean = runCatching {
        ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0 &&
            ProcessBuilder("ffprobe", "-version").start().waitFor() == 0
    }.getOrDefault(false)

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

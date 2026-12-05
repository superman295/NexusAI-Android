package com.nexusai.ui.studio

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nexusai.app.AppGraph
import com.nexusai.studio.StudioAspect
import com.nexusai.studio.StudioAudio
import com.nexusai.studio.StudioCaption
import com.nexusai.studio.StudioColor
import com.nexusai.studio.StudioExport
import com.nexusai.studio.StudioFormat
import com.nexusai.studio.StudioMediaAnalysis
import com.nexusai.studio.StudioMediaKind
import com.nexusai.studio.StudioProduction
import com.nexusai.studio.StudioProject
import com.nexusai.studio.StudioProductionSummary
import com.nexusai.studio.StudioClipStatus
import com.nexusai.studio.StudioStoryboardScene
import com.nexusai.studio.StudioVideoProviderConfig
import com.nexusai.studio.StudioVideoProviderKind
import com.nexusai.studio.StudioScene
import com.nexusai.studio.StudioTimeline
import com.nexusai.ui.settings.PermissionKey
import com.nexusai.ui.settings.Permissions
import com.nexusai.voice.VoiceAssistantCenter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun StudioScreen(openInChat: (String) -> Unit) {
    val store = AppGraph.studioProjects
    val render = AppGraph.studioRenderer
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val projects by store.projects.collectAsState()
    val progress by render.progress.collectAsState()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val project = projects.firstOrNull { it.id == selected }
    var title by rememberSaveable { mutableStateOf("") }
    var caption by rememberSaveable(selected) { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var exported by remember { mutableStateOf<StudioExport?>(null) }
    var preview by rememberSaveable(selected) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var analysis by remember(selected) { mutableStateOf<StudioMediaAnalysis?>(null) }
    var generator by rememberSaveable(selected) { mutableStateOf<StudioGenerator?>(null) }
    var production by remember(selected) { mutableStateOf<StudioProduction?>(null) }
    var productionSummary by remember(selected) { mutableStateOf<StudioProductionSummary?>(null) }
    var productionRefresh by remember { mutableStateOf(0) }
    var researchQuery by rememberSaveable(selected) { mutableStateOf("") }
    var scriptText by rememberSaveable(selected) { mutableStateOf("") }

    fun runWork(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        note = ""
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                note = "Operação interrompida."
                throw e
            } catch (e: Exception) {
                note = e.message ?: "Falha no estúdio."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            store.list()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            note = "Não foi possível carregar os projetos: ${e.message}"
        }
    }
    LaunchedEffect(selected, progress?.projectId) {
        exported = selected?.let { store.export(it) }
    }
    LaunchedEffect(selected, productionRefresh) {
        production = selected?.let { AppGraph.studioProductions.production(it) }
        productionSummary = selected?.let { runCatching { AppGraph.studioProductions.summary(it) }.getOrNull() }
    }

    fun refreshProduction() {
        productionRefresh++
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val id = selected
        if (id != null && uris.isNotEmpty()) runWork {
            for (uri in uris) withContext(Dispatchers.IO) {
                store.importMedia(id, mediaName(context, uri)) {
                    checkNotNull(context.contentResolver.openInputStream(uri)) { "O Android não conseguiu abrir a mídia selecionada." }
                }
            }
            note = "${uris.size} mídia(s) importada(s)."
        }
    }
    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { uri ->
        val path = exported?.path
        if (uri != null && path != null) runWork {
            withContext(Dispatchers.IO) {
                File(path).inputStream().use { input ->
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use { output -> input.copyTo(output) }
                }
            }
            note = "Cópia do MP4 salva."
        }
    }

    fun hasStorageAccess(): Boolean {
        if (Environment.isExternalStorageManager()) return true
        note = "Autorize o acesso à pasta compartilhada para o NEXUS e o Termux trabalharem com os arquivos."
        Permissions.open(context, PermissionKey.ALL_FILES)
        return false
    }

    fun edit(change: (StudioTimeline) -> StudioTimeline) {
        val current = project ?: return
        runWork { store.update(current.id, current.revision, change(current.timeline)) }
    }

    val disabled = busy || progress != null
    val selectedGenerator = generator
    if (project != null && selectedGenerator != null) {
        GenerateMediaDialog(selectedGenerator, dismiss = { generator = null }) { text, subtitle ->
            if (hasStorageAccess()) {
                generator = null
                runWork {
                    val generators = AppGraph.studioGenerators
                    when (selectedGenerator) {
                        StudioGenerator.TITLE -> generators.titleCard(project.id, text, subtitle)
                        StudioGenerator.NARRATION -> generators.narration(
                            project.id, text, VoiceAssistantCenter.config.value.speechVoice(),
                        )
                    }
                    note = "Mídia criada. Adicione à timeline na biblioteca do projeto."
                }
            }
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            OutlinedTextField(title, { title = it.take(100) }, label = { Text("Nome do novo projeto") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(onClick = { runWork { selected = store.create(title).id; title = "" } },
                enabled = !disabled && title.isNotBlank()) { Text("Criar projeto") }
        }
        if (projects.isNotEmpty()) {
            item {
                Text("Projetos", style = MaterialTheme.typography.titleMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    projects.forEach { item ->
                        FilterChip(selected == item.id, { selected = item.id }, { Text(item.title) }, enabled = !busy)
                    }
                }
            }
        }
        if (note.isNotBlank()) item { Text(note, style = MaterialTheme.typography.bodyMedium) }
        val active = progress
        if (active != null) item {
            Text(active.detail)
            LinearProgressIndicator(progress = { active.completed.toFloat() / active.total }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { render.cancel(active.projectId) }) { Text("Cancelar processamento") }
        }
        if (project != null) {
            item {
                Text(project.title, style = MaterialTheme.typography.titleLarge)
                Text("Revisão ${project.revision} · ${project.timeline.scenes.sumOf { it.durationMs }} ms")
                FormatPicker(project.timeline.format, !disabled) { format -> edit { it.copy(format = format) } }
                OutlinedButton(onClick = { if (hasStorageAccess()) pickMedia.launch(arrayOf("video/*", "image/*", "audio/*")) },
                    enabled = !disabled) { Text("Importar mídia escolhida") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { generator = StudioGenerator.TITLE }, enabled = !disabled) { Text("Criar cartão") }
                    OutlinedButton(onClick = { generator = StudioGenerator.NARRATION }, enabled = !disabled) { Text("Gerar narração") }
                }
                TextButton(onClick = {
                    openInChat("Abra o projeto de vídeo ${project.id} com studio_timeline_get e mostre a timeline atual. Aguarde meu pedido antes de editar.")
                }, enabled = !disabled) { Text("Continuar no chat") }
            }
            item {
                ProductionFlowPanel(
                    project = project,
                    production = production,
                    summary = productionSummary,
                    researchQuery = researchQuery,
                    onResearchQuery = { researchQuery = it },
                    scriptText = scriptText,
                    onScriptText = { scriptText = it },
                    enabled = !disabled,
                    onConfigure = { kind ->
                        val current = AppGraph.studioProductions.providerConfig()
                        AppGraph.studioProductions.saveProviderConfig(current.copy(kind = kind))
                        refreshProduction()
                    },
                    onResearch = {
                        runWork {
                            AppGraph.studioProductions.research(project.id, researchQuery)
                            note = "Fontes pesquisadas e salvas no projeto."
                            refreshProduction()
                        }
                    },
                    onStoryboard = {
                        runWork {
                            AppGraph.studioProductions.storyboard(project.id, scriptText)
                            note = "Storyboard editável criado."
                            refreshProduction()
                        }
                    },
                    onGenerateAll = {
                        runWork {
                            var generated = 0
                            var failed = 0
                            for (scene in AppGraph.studioProductions.production(project.id).scenes) {
                                val version = AppGraph.studioProductions.generateClip(project.id, scene.id)
                                if (version.status == StudioClipStatus.GENERATED) {
                                    AppGraph.studioProductions.importClipToTimeline(project.id, scene.id)
                                    generated++
                                } else failed++
                            }
                            note = "Clipes importados: $generated; falhas/configuração pendente: $failed."
                            refreshProduction()
                        }
                    },
                    onImportAll = {
                        runWork {
                            var imported = 0
                            for (scene in AppGraph.studioProductions.production(project.id).scenes) {
                                runCatching { AppGraph.studioProductions.importClipToTimeline(project.id, scene.id) }.onSuccess { imported++ }
                            }
                            note = "$imported clipe(s) na timeline."
                            refreshProduction()
                        }
                    },
                    onSaveScene = { scene, prompt, duration, visualRefs ->
                        runWork {
                            AppGraph.studioProductions.updateScene(project.id, scene.id,
                                visualPrompt = prompt, durationMs = duration, visualReferenceAssetIds = visualRefs)
                            note = "Cena atualizada."
                            refreshProduction()
                        }
                    },
                    onGenerateScene = { scene ->
                        runWork {
                            val version = AppGraph.studioProductions.generateClip(project.id, scene.id)
                            note = if (version.status == StudioClipStatus.GENERATED) {
                                AppGraph.studioProductions.importClipToTimeline(project.id, scene.id)
                                "Clipe da cena ${scene.index + 1} gerado e importado."
                            } else version.error ?: "Geração pendente de configuração."
                            refreshProduction()
                        }
                    },
                )
            }
            if (project.media.isNotEmpty()) item { Text("Biblioteca de mídia", style = MaterialTheme.typography.titleMedium) }
            items(project.media, key = { it.id }) { asset ->
                Column {
                    Text(asset.name)
                    if (asset.kind != StudioMediaKind.IMAGE) {
                        TextButton(enabled = !disabled, onClick = {
                            if (hasStorageAccess()) runWork { analysis = render.analyze(project.id, asset.id) }
                        }) { Text("Analisar cortes e silêncio") }
                    }
                    analysis?.takeIf { it.assetId == asset.id }?.let { info ->
                        Text("Análise de ${info.inspectedMs / 1_000.0} s", style = MaterialTheme.typography.titleSmall)
                        if (asset.kind == StudioMediaKind.VIDEO) Text(
                            info.cutCandidatesMs.take(12).joinToString { "${it / 1_000.0} s" }
                                .let { if (it.isEmpty()) "Sem mudanças fortes de cena." else "Sugestões de corte: $it" },
                        )
                        Text(when {
                            !info.hasAudio -> "Sem trilha de áudio."
                            info.silentIntervals.isEmpty() -> "Sem silêncio prolongado."
                            else -> info.silentIntervals.take(8).joinToString(prefix = "Silêncio: ") {
                                "${it.startMs / 1_000.0}–${it.endMs / 1_000.0} s"
                            }
                        })
                    }
                    TextButton(enabled = !disabled && (asset.kind != StudioMediaKind.AUDIO || project.timeline.scenes.isNotEmpty()),
                        onClick = {
                            edit {
                                if (asset.kind == StudioMediaKind.AUDIO) it.copy(audio = it.audio + StudioAudio(asset.id))
                                else it.copy(scenes = it.scenes + StudioScene(asset.id))
                            }
                        }) { Text(if (asset.kind == StudioMediaKind.AUDIO) "Adicionar trilha de áudio" else "Adicionar à timeline") }
                }
            }
            item { Text("Timeline", style = MaterialTheme.typography.titleMedium) }
            items(project.timeline.scenes.size) { index ->
                val scene = project.timeline.scenes[index]
                val name = project.media.firstOrNull { it.id == scene.assetId }?.name ?: scene.assetId
                key(project.id, index, scene) {
                    SceneEditor(scene, "${index + 1} · $name", !disabled,
                        onCommit = { updated -> edit { it.copy(scenes = it.scenes.toMutableList().apply { set(index, updated) }) } },
                        onRemove = { edit { it.copy(scenes = it.scenes.toMutableList().apply { removeAt(index) }) } },
                        moveUp = if (index == 0) null else ({
                            edit { it.copy(scenes = it.scenes.toMutableList().apply { add(index - 1, removeAt(index)) }) }
                        }))
                }
            }
            items(project.timeline.audio.size) { index ->
                val audio = project.timeline.audio[index]
                val name = project.media.firstOrNull { it.id == audio.assetId }?.name ?: audio.assetId
                key(project.id, index, audio) {
                    var start by rememberSaveable { mutableStateOf(audio.startMs.toString()) }
                    var gain by rememberSaveable { mutableStateOf(audio.gainPercent.toString()) }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Trilha · $name")
                        NumberField(start, { start = it }, "Início na timeline (ms)")
                        NumberField(gain, { gain = it }, "Volume (%)")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !disabled && start.toLongOrNull() != null && gain.toIntOrNull() != null,
                                onClick = { edit { it.copy(audio = it.audio.toMutableList().apply {
                                    set(index, audio.copy(startMs = start.toLong(), gainPercent = gain.toInt()))
                                }) } },
                            ) { Text("Salvar trilha") }
                            TextButton(enabled = !disabled, onClick = {
                                edit { it.copy(audio = it.audio.toMutableList().apply { removeAt(index) }) }
                            }) { Text("Remover trilha") }
                        }
                    }
                }
            }
            if (project.timeline.scenes.isNotEmpty()) item {
                var captionStart by rememberSaveable(selected) { mutableStateOf("0") }
                var captionEnd by rememberSaveable(selected) { mutableStateOf("2000") }
                Text("Legendas", style = MaterialTheme.typography.titleMedium)
                project.timeline.captions.forEachIndexed { index, line ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${line.startMs}–${line.endMs} ms · ${line.text}", Modifier.weight(1f))
                        TextButton(enabled = !disabled, onClick = {
                            edit { it.copy(captions = it.captions.toMutableList().apply { removeAt(index) }) }
                        }) { Text("Remover") }
                    }
                }
                NumberField(captionStart, { captionStart = it }, "Início (ms)")
                NumberField(captionEnd, { captionEnd = it }, "Fim (ms)")
                OutlinedTextField(caption, { caption = it.take(220) }, label = { Text("Texto da legenda") }, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                    enabled = !disabled && caption.isNotBlank() && captionStart.toLongOrNull() != null && captionEnd.toLongOrNull() != null,
                    onClick = {
                        val cue = StudioCaption(captionStart.toLong(), captionEnd.toLong(), caption)
                        runWork {
                            store.update(project.id, project.revision, project.timeline.copy(
                                captions = (project.timeline.captions + cue).sortedBy { it.startMs },
                            ))
                            caption = ""
                        }
                    },
                ) { Text("Adicionar legenda") }
            }
            item {
                OutlinedButton(enabled = !disabled, onClick = { runWork {
                    val status = AppGraph.termuxBridge.status()
                    note = if (!status.httpBridgeReachable) "Inicie termux-mcp autenticado no Termux."
                        else if (!Environment.isExternalStorageManager()) "Autorize o acesso à pasta compartilhada no Android."
                        else "Ponte Termux conectada. O FFmpeg e o acesso ao projeto serão verificados na exportação."
                } }) { Text("Verificar renderizador local") }
                Button(enabled = !disabled && project.timeline.scenes.isNotEmpty(), onClick = {
                    if (hasStorageAccess()) runWork { exported = render.render(project.id) }
                }) { Text("Renderizar e revisar MP4") }
            }
            val result = exported?.takeIf { it.projectId == project.id }
            if (result != null) item {
                Text("MP4 da revisão ${result.revision} · ${result.width} × ${result.height}", style = MaterialTheme.typography.titleMedium)
                if (result.revision != project.revision) Text("A timeline atual tem mudanças para renderizar.")
                result.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ preview = !preview }) { Text(if (preview) "Fechar prévia" else "Ver prévia") }
                    OutlinedButton({ saveCopy.launch("NEXUS-${result.projectId}.mp4") }) { Text("Salvar cópia") }
                }
                if (preview) key(result.path) {
                    AndroidView(
                        factory = { ctx -> VideoView(ctx).apply {
                            setMediaController(MediaController(ctx).also { it.setAnchorView(this) })
                            setVideoURI(Uri.fromFile(File(result.path)))
                        } },
                        modifier = Modifier.fillMaxWidth().height(260.dp),
                        onRelease = { it.stopPlayback() },
                    )
                }
            }
        }
    }
}


@Composable
private fun ProductionFlowPanel(
    project: StudioProject,
    production: StudioProduction?,
    summary: StudioProductionSummary?,
    researchQuery: String,
    onResearchQuery: (String) -> Unit,
    scriptText: String,
    onScriptText: (String) -> Unit,
    enabled: Boolean,
    onConfigure: (StudioVideoProviderKind) -> Unit,
    onResearch: () -> Unit,
    onStoryboard: () -> Unit,
    onGenerateAll: () -> Unit,
    onImportAll: () -> Unit,
    onSaveScene: (StudioStoryboardScene, String, Long, List<String>) -> Unit,
    onGenerateScene: (StudioStoryboardScene) -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Produção guiada por IA", style = MaterialTheme.typography.titleMedium)
            Text("Fluxo real: fontes → roteiro → storyboard editável → clipes por cena → timeline. O FFmpeg local cria um animatic real; Gemini Omni cria vídeo de IA quando a chave Gemini existente estiver configurada.", style = MaterialTheme.typography.bodySmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StudioVideoProviderKind.entries.forEach { kind ->
                    FilterChip(summary?.provider == kind, { onConfigure(kind) }, { Text(if (kind == StudioVideoProviderKind.LOCAL_FFMPEG) "Local FFmpeg" else "Gemini Omni") }, enabled = enabled)
                }
            }
            summary?.let {
                Text("Fontes ${it.references} · cenas ${it.scenes} · geradas ${it.generatedScenes} · timeline ${it.timelineScenes}")
                Text(it.configurationDependency, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(researchQuery, onResearchQuery, label = { Text("Pesquisa de referências") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedButton(onClick = onResearch, enabled = enabled && researchQuery.isNotBlank()) { Text("Pesquisar e salvar fontes") }
            OutlinedTextField(scriptText, onScriptText, label = { Text("Roteiro — de preferência uma cena por linha") }, modifier = Modifier.fillMaxWidth(), maxLines = 7)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onStoryboard, enabled = enabled && scriptText.isNotBlank()) { Text("Converter em storyboard") }
                OutlinedButton(onClick = onGenerateAll, enabled = enabled && (production?.scenes?.isNotEmpty() == true)) { Text("Gerar e importar clipes") }
                OutlinedButton(onClick = onImportAll, enabled = enabled && (production?.versions?.any { it.status == StudioClipStatus.GENERATED } == true)) { Text("Importar versões geradas") }
            }
            if (production?.references?.isNotEmpty() == true) {
                Text("Fontes salvas", style = MaterialTheme.typography.titleSmall)
                production.references.take(6).forEach { ref ->
                    Text("• ${ref.title} — ${ref.url}", style = MaterialTheme.typography.bodySmall)
                }
            }
            production?.scenes?.forEach { scene ->
                ProductionSceneCard(project, production, scene, enabled, onSaveScene, onGenerateScene)
            }
        }
    }
}

@Composable
private fun ProductionSceneCard(
    project: StudioProject,
    production: StudioProduction,
    scene: StudioStoryboardScene,
    enabled: Boolean,
    onSaveScene: (StudioStoryboardScene, String, Long, List<String>) -> Unit,
    onGenerateScene: (StudioStoryboardScene) -> Unit,
) {
    var prompt by remember(scene.id, scene.visualPrompt) { mutableStateOf(scene.visualPrompt) }
    var duration by rememberSaveable(scene.id, scene.durationMs) { mutableStateOf(scene.durationMs.toString()) }
    var visualRefs by remember(scene.id, scene.visualReferenceAssetIds) { mutableStateOf(scene.visualReferenceAssetIds) }
    val versions = production.versions.filter { it.sceneId == scene.id }.sortedByDescending { it.version }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Cena ${scene.index + 1} · ${scene.title}", style = MaterialTheme.typography.titleSmall)
            Text(scene.script, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(prompt, { prompt = it.take(2_500) }, label = { Text("Prompt visual editável") }, modifier = Modifier.fillMaxWidth(), maxLines = 4)
            NumberField(duration, { duration = it }, "Duração (ms)")
            val imageAssets = project.media.filter { it.kind == StudioMediaKind.IMAGE }.take(12)
            if (imageAssets.isNotEmpty()) {
                Text("Referências visuais para consistência", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    imageAssets.forEach { asset ->
                        FilterChip(asset.id in visualRefs, {
                            visualRefs = if (asset.id in visualRefs) visualRefs - asset.id else (visualRefs + asset.id).take(6)
                        }, { Text(asset.name.take(18)) }, enabled = enabled)
                    }
                }
            }
            if (versions.isNotEmpty()) {
                Text("Versões: " + versions.take(4).joinToString { v ->
                    "v${v.version} " + when (v.status) {
                        StudioClipStatus.GENERATED -> "gerada"
                        StudioClipStatus.CONFIGURATION_REQUIRED -> "configuração pendente"
                        StudioClipStatus.FAILED -> "falhou"
                    }
                }, style = MaterialTheme.typography.bodySmall)
                versions.firstOrNull { it.status != StudioClipStatus.GENERATED }?.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(enabled = enabled && duration.toLongOrNull() != null, onClick = {
                    onSaveScene(scene, prompt, duration.toLong(), visualRefs)
                }) { Text("Salvar cena") }
                OutlinedButton(enabled = enabled, onClick = { onGenerateScene(scene) }) {
                    Text(if (versions.any { it.status == StudioClipStatus.GENERATED }) "Refazer clipe" else "Gerar clipe")
                }
            }
        }
    }
}

private enum class StudioGenerator(val title: String, val label: String, val limit: Int) {
    TITLE("Criar cartão", "Título", 90),
    NARRATION("Gerar narração local", "Texto em português do Brasil", 4_000),
}

@Composable
private fun GenerateMediaDialog(
    generator: StudioGenerator, dismiss: () -> Unit, submit: (String, String) -> Unit,
) {
    var text by rememberSaveable(generator) { mutableStateOf("") }
    var subtitle by rememberSaveable(generator) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(generator.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it.take(generator.limit) },
                    label = { Text(generator.label) }, maxLines = 5, modifier = Modifier.fillMaxWidth())
                if (generator == StudioGenerator.TITLE) {
                    OutlinedTextField(subtitle, { subtitle = it.take(125) }, label = { Text("Subtítulo opcional") },
                        maxLines = 2, modifier = Modifier.fillMaxWidth())
                } else {
                    Text("Usa a voz em português do Brasil instalada no Android.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit(text, subtitle) }, enabled = text.isNotBlank()) { Text("Gerar") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(value, { onChange(it.filter(Char::isDigit).take(8)) },
        label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
}

@Composable
private fun FormatPicker(format: StudioFormat, enabled: Boolean, save: (StudioFormat) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StudioAspect.entries.forEach { aspect ->
            FilterChip(format.aspect == aspect, { save(format.copy(aspect = aspect)) }, { Text(aspect.label) }, enabled = enabled)
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(480, 720, 1080).forEach { resolution ->
            FilterChip(format.resolution == resolution, { save(format.copy(resolution = resolution)) }, { Text("${resolution}p") }, enabled = enabled)
        }
        listOf(24, 30, 60).forEach { fps ->
            FilterChip(format.fps == fps, { save(format.copy(fps = fps)) }, { Text("$fps fps") }, enabled = enabled)
        }
    }
}

@Composable
private fun SceneEditor(
    scene: StudioScene, title: String, enabled: Boolean, onCommit: (StudioScene) -> Unit,
    onRemove: () -> Unit, moveUp: (() -> Unit)?,
) {
    var duration by rememberSaveable { mutableStateOf(scene.durationMs.toString()) }
    var trim by rememberSaveable { mutableStateOf(scene.trimStartMs.toString()) }
    var fade by rememberSaveable { mutableStateOf(scene.fadeMs.toString()) }
    var color by rememberSaveable { mutableStateOf(scene.color) }
    var keepAudio by rememberSaveable { mutableStateOf(scene.keepAudio) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            NumberField(duration, { duration = it }, "Duração (ms)")
            NumberField(trim, { trim = it }, "Corte inicial (ms)")
            NumberField(fade, { fade = it }, "Fade de entrada e saída (ms)")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(keepAudio, { keepAudio = it }, enabled = enabled)
                Text("Manter som da cena")
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(StudioColor.ORIGINAL to "Original", StudioColor.WARM to "Quente", StudioColor.MONOCHROME to "P&B").forEach { (value, label) ->
                    FilterChip(color == value, { color = value }, { Text(label) }, enabled = enabled)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedButton(
                    enabled = enabled && duration.toLongOrNull() != null && trim.toLongOrNull() != null && fade.toIntOrNull() != null,
                    onClick = { onCommit(scene.copy(durationMs = duration.toLong(), trimStartMs = trim.toLong(),
                        fadeMs = fade.toInt(), color = color, keepAudio = keepAudio)) },
                ) { Text("Salvar cena") }
                if (moveUp != null) TextButton(moveUp, enabled = enabled) { Text("Subir") }
                TextButton(onRemove, enabled = enabled) { Text("Remover") }
            }
        }
    }
}

private fun mediaName(context: Context, uri: Uri): String =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    } ?: uri.lastPathSegment.orEmpty()

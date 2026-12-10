package com.nexusai.ui.advanced

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import android.content.Intent
import com.nexusai.app.AppGraph
import com.nexusai.app.CraftBackendProvisioning
import com.nexusai.chat.AttachmentKind
import com.nexusai.files.AttachmentStore
import com.nexusai.i18n.tr
import com.nexusai.reverse.CraftArtifact
import com.nexusai.reverse.CraftArtifactInventory
import com.nexusai.reverse.CraftBackgroundJobSummary
import com.nexusai.reverse.CraftBackgroundStatus
import com.nexusai.reverse.CraftCliBridge
import com.nexusai.reverse.CraftCliCommands
import com.nexusai.reverse.CraftEvidenceListItem
import com.nexusai.reverse.CraftMcpBridge
import com.nexusai.reverse.CraftRunResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

private fun reTr(en: String, pt: String): String = tr(en, en, pt)

/** Reverse Engineering Studio: real Craft Anything CLI bridge, evidence and controlled case workspaces. */
@Composable
fun ReverseEngineeringStudioScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val craft = remember { CraftCliBridge(AppGraph.termuxBridge) }
    val mcp = remember { CraftMcpBridge(AppGraph.termuxBridge) }
    val attachments = remember { AttachmentStore(context) }

    var advanced by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf(reTr("Not checked yet", "Ainda não verificado")) }
    var output by remember { mutableStateOf("") }
    var targetPath by remember { mutableStateOf("") }
    var rightPath by remember { mutableStateOf("") }
    var caseId by remember { mutableStateOf("") }
    var deep by remember { mutableStateOf(false) }
    var cases by remember { mutableStateOf<List<String>>(emptyList()) }
    var caseEvidence by remember { mutableStateOf<List<CraftEvidenceListItem>>(emptyList()) }
    var artifactInventory by remember { mutableStateOf<CraftArtifactInventory?>(null) }
    var casesLoaded by remember { mutableStateOf(false) }
    var backgroundJobs by remember { mutableStateOf<List<CraftBackgroundJobSummary>>(emptyList()) }
    var jobsLoaded by remember { mutableStateOf(false) }
    var rebuildRequest by remember { mutableStateOf("") }
    var rebuildBackend by remember { mutableStateOf("") }
    var rebuildBuildWith by remember { mutableStateOf("") }
    var showBackendCopyDialog by remember { mutableStateOf(false) }

    fun run(label: String, block: suspend () -> CraftRunResult) {
        if (busy != null) return
        scope.launch {
            busy = label
            try {
                val result = block()
                output = (if (result.success) "OK\n" else "ERRO\n") + result.output
                if (result.caseId.isNotBlank()) caseId = result.caseId
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun refreshCases() {
        if (busy != null) return
        scope.launch {
            busy = reTr("Loading investigations", "Carregando investigações")
            try {
                cases = craft.listCases()
                casesLoaded = true
                output = reTr("Persistent investigations found: ${cases.size}", "Investigações persistentes encontradas: ${cases.size}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun openCase(case: String) {
        if (busy != null) return
        scope.launch {
            busy = reTr("Opening investigation", "Abrindo investigação")
            try {
                val evidence = craft.evidenceItems(case)
                val artifacts = runCatching { craft.artifacts(case) }.getOrNull()
                caseId = case
                caseEvidence = evidence.records
                artifactInventory = artifacts
                output = formatCaseEvidence(case, evidence.records, evidence.total, evidence.unknownCount) +
                    if (artifacts == null) "\n" + reTr("Artifact inventory unavailable; evidence remains open.", "Inventário de artefatos indisponível; as evidências continuam abertas.") else ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun refreshJobs(reportOutput: Boolean = false) {
        if (busy != null) return
        scope.launch {
            busy = reTr("Checking background analyses", "Verificando análises em segundo plano")
            try {
                backgroundJobs = craft.listBackgroundJobs()
                jobsLoaded = true
                if (reportOutput) {
                    output = reTr("Managed background analyses found: ${backgroundJobs.size}", "Análises gerenciadas em segundo plano encontradas: ${backgroundJobs.size}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun startBackgroundAnalysis(analysis: String, label: String) {
        if (busy != null || targetPath.isBlank()) return
        scope.launch {
            busy = label
            try {
                val case = stableCase(targetPath, analysis)
                val job = craft.startAnalysisBackground(case, targetPath, analysis, deep, "", 100)
                backgroundJobs = craft.listBackgroundJobs()
                jobsLoaded = true
                output = reTr(
                    "Background analysis started.\nprocess: ${job.processId}\ncase: ${job.caseId}\nRefresh this section; no result is claimed until the process exits and valid evidence is parsed.",
                    "Análise em segundo plano iniciada.\nprocesso: ${job.processId}\ncaso: ${job.caseId}\nAtualize esta seção; nenhum resultado é declarado antes de o processo terminar e a evidência válida ser interpretada.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun openJob(processId: String) {
        if (busy != null) return
        scope.launch {
            busy = reTr("Reading background analysis", "Lendo análise em segundo plano")
            try {
                val status = craft.backgroundStatus(processId)
                backgroundJobs = craft.listBackgroundJobs()
                output = formatBackgroundStatus(status)
                if (status.result?.caseId?.isNotBlank() == true) caseId = status.result.caseId
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun cancelJob(processId: String) {
        if (busy != null) return
        scope.launch {
            busy = reTr("Cancelling background analysis", "Cancelando análise em segundo plano")
            try {
                val result = craft.cancelBackground(processId)
                backgroundJobs = craft.listBackgroundJobs()
                output = result + "\n" + reTr("Evidence already persisted remains available in the case browser.", "Evidências já persistidas continuam disponíveis no navegador de casos.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun inspectRebuildBackends() {
        if (busy != null) return
        scope.launch {
            busy = reTr("Reading rebuild backends", "Lendo backends de reconstrução")
            try {
                val report = craft.backendReport()
                output = buildString {
                    append(reTr("Craft rebuild backends", "Backends de reconstrução Craft")).append('\n')
                    append(reTr("configured", "configurados")).append(": ").append(report.configured.size).append('\n')
                    report.configured.take(8).forEach { backend ->
                        append("- ").append(backend.name).append(" · ").append(backend.kind).append(" · model=").append(backend.model.ifBlank { "default" })
                            .append(" · key_stored=").append(backend.keyStored).append('\n')
                    }
                    append(reTr("detected suggestions", "sugestões detectadas")).append(": ").append(report.detected.size).append('\n')
                    report.detected.take(8).forEach { backend ->
                        append("- ").append(backend.name).append(" · ").append(backend.kind).append(" · model=").append(backend.model.ifBlank { "default" }).append('\n')
                    }
                    append(reTr("API keys are never shown. No rebuild is claimed without a real configured coding backend.", "As chaves de API nunca são exibidas. Nenhuma reconstrução é declarada sem um backend de codificação real configurado."))
                }.trimEnd()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun configureRebuildBackend() {
        if (busy != null) return
        scope.launch {
            busy = reTr("Configuring rebuild backend", "Configurando backend de reconstrução")
            try {
                val config = CraftBackendProvisioning.fromActiveSettings(AppGraph.settings)
                    ?: throw IllegalStateException(reTr("The active provider cannot be copied automatically. Use an API-key provider supported by Craft or configure an official coding agent in Termux.", "O provedor ativo não pode ser copiado automaticamente. Use um provedor com chave de API suportado pelo Craft ou configure um agente de codificação oficial no Termux."))
                val result = craft.configureBackend(config)
                output = (if (result.success) "OK\n" else "ERRO\n") + result.output
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun startRebuild() {
        if (busy != null || targetPath.isBlank() || rebuildRequest.isBlank()) return
        scope.launch {
            busy = reTr("Starting reconstruction pipeline", "Iniciando pipeline de reconstrução")
            try {
                val case = CraftCliCommands.stableCaseId("rebuild", targetPath, rebuildRequest.take(160), rebuildBackend.trim(), rebuildBuildWith.trim())
                val job = craft.startRebuildBackground(
                    caseId = case,
                    target = targetPath.trim(),
                    request = rebuildRequest,
                    deep = deep,
                    rounds = 2,
                    backend = rebuildBackend.trim(),
                    buildWith = rebuildBuildWith.trim(),
                )
                caseId = case
                backgroundJobs = craft.listBackgroundJobs()
                jobsLoaded = true
                output = reTr(
                    "Reconstruction pipeline started.\nprocess: ${job.processId}\ncase: $case\nUpstream stages: Study → Build → Check → Refine → Ready. Open rebuild status; no completion is claimed before the process exits and craft.json records the final state.",
                    "Pipeline de reconstrução iniciado.\nprocesso: ${job.processId}\ncaso: $case\nEtapas upstream: Study → Build → Check → Refine → Ready. Abra o estado da reconstrução; nenhuma conclusão é declarada antes de o processo terminar e craft.json registrar o estado final.",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun readRebuildStatus() {
        if (busy != null || caseId.isBlank()) return
        scope.launch {
            busy = reTr("Reading reconstruction status", "Lendo estado da reconstrução")
            try {
                output = craft.renderRebuildManifest(craft.rebuildManifest(caseId), caseId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    fun exportArtifact(artifact: CraftArtifact) {
        if (busy != null) return
        scope.launch {
            busy = reTr("Exporting artifact", "Exportando artefato")
            try {
                val safeName = artifact.relativePath.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(96)
                val exportDir = File(context.filesDir, "craft-exports/" + caseId.ifBlank { "case" })
                val local = File(exportDir, safeName)
                val result = craft.exportArtifact(artifact, local)
                if (!result.success) {
                    output = "ERRO\n" + result.error
                    return@launch
                }
                val uri = FileProvider.getUriForFile(context, context.packageName + ".attachments", local)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, artifact.name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching { context.startActivity(Intent.createChooser(share, reTr("Share exported artifact", "Compartilhar artefato exportado"))) }
                output = reTr(
                    "Artifact exported and verified.\nlocal: ${result.localPath}\nbytes: ${result.bytes}\nsha256: ${result.sha256}",
                    "Artefato exportado e verificado.\nlocal: ${result.localPath}\nbytes: ${result.bytes}\nsha256: ${result.sha256}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                output = "ERRO\n" + (e.message ?: e.toString())
            } finally {
                busy = null
            }
        }
    }

    val pickTarget = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = reTr("Importing file", "Importando arquivo")
            when (val result = attachments.importDocument(uri)) {
                is AttachmentStore.Result.Added -> {
                    val binary = result.attachments.firstOrNull { it.kind == AttachmentKind.BINARY }
                    if (binary?.path != null) {
                        targetPath = binary.path.orEmpty()
                        output = reTr(
                            "Binary file imported. SHA-256: ${binary.sha256}\nPath: ${binary.path}",
                            "Arquivo binário importado. SHA-256: ${binary.sha256}\nCaminho: ${binary.path}",
                        )
                    } else {
                        output = reTr(
                            "This file was imported as text/PDF, not as a binary reverse-engineering target.",
                            "Este arquivo foi importado como texto/PDF, não como alvo binário de engenharia reversa.",
                        )
                    }
                }
                is AttachmentStore.Result.Refused -> output = "ERRO\n" + result.message
            }
            busy = null
        }
    }

    LaunchedEffect(Unit) {
        busy = reTr("Checking Craft", "Verificando Craft")
        try {
            status = summarizeCraftStatus(craft.status(includeCapabilities = false))
            cases = craft.listCases()
            casesLoaded = true
            backgroundJobs = craft.listBackgroundJobs()
            jobsLoaded = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            output = "ERRO\n" + (e.message ?: e.toString())
        } finally {
            busy = null
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(reTr("Reverse Engineering Studio", "Estúdio de Engenharia Reversa"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(reTr("Simple", "Simples"), style = MaterialTheme.typography.bodySmall)
            Switch(checked = advanced, onCheckedChange = { advanced = it })
            Text(reTr("Advanced", "Avançado"), style = MaterialTheme.typography.bodySmall)
        }
        Text(
            reTr(
                "Analyze your own or authorized APKs, native libraries and archives with Craft Anything. Static analysis is the default; Deep mode reads inside the target.",
                "Analise APKs, bibliotecas nativas e arquivos próprios ou autorizados com Craft Anything. Análise estática é o padrão; o modo Deep lê o interior do alvo.",
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(reTr("Craft Anything engine", "Motor Craft Anything"), fontWeight = FontWeight.SemiBold)
                Text(status, style = MaterialTheme.typography.bodySmall, fontFamily = if (advanced) FontFamily.Monospace else null)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        run(reTr("Checking Craft", "Verificando Craft")) {
                            val result = craft.status(false)
                            status = summarizeCraftStatus(result)
                            result
                        }
                    }, enabled = busy == null) { Text(reTr("Check", "Verificar")) }
                    if (advanced) {
                        OutlinedButton(onClick = {
                            run(reTr("Reading capabilities", "Lendo capacidades")) {
                                val result = craft.status(true)
                                status = summarizeCraftStatus(result)
                                result
                            }
                        }, enabled = busy == null) { Text(reTr("Capabilities", "Capacidades")) }
                    }
                    Button(onClick = { run(reTr("Installing Craft", "Instalando Craft")) { craft.installPinnedBinary() } }, enabled = busy == null) { Text(reTr("Install pinned CLI", "Instalar CLI verificada")) }
                }
                if (!advanced) {
                    Text(
                        reTr("Install downloads a pinned Android/NDK build and verifies SHA-256 before execution.", "A instalação baixa uma build Android/NDK fixada e verifica SHA-256 antes da execução."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(reTr("Persistent investigations", "Investigações persistentes"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { refreshCases() }, enabled = busy == null) { Text(reTr("Refresh", "Atualizar")) }
                }
                Text(
                    when {
                        !casesLoaded -> reTr("Cases are loaded from the controlled Termux workspace.", "Os casos são carregados do workspace controlado do Termux.")
                        cases.isEmpty() -> reTr("No saved investigation yet. Run an analysis once; its evidence can be reopened here without repeating the work.", "Nenhuma investigação salva ainda. Execute uma análise; as evidências poderão ser reabertas aqui sem repetir o trabalho.")
                        else -> reTr("Saved cases: ${cases.size}. Open one to inspect persisted evidence.", "Casos salvos: ${cases.size}. Abra um para inspecionar evidências persistidas.")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                cases.take(if (advanced) 12 else 4).forEach { case ->
                    OutlinedButton(onClick = { openCase(case) }, enabled = busy == null, modifier = Modifier.fillMaxWidth()) {
                        Text(case, maxLines = 1)
                    }
                }
                if (cases.size > if (advanced) 12 else 4) {
                    Text(reTr("Additional cases are available through craft_cases in chat.", "Casos adicionais estão disponíveis por craft_cases no chat."), style = MaterialTheme.typography.bodySmall)
                }
                if (caseEvidence.isNotEmpty()) {
                    Text(reTr("Evidence in $caseId", "Evidências em $caseId"), fontWeight = FontWeight.SemiBold)
                    caseEvidence.take(if (advanced) 10 else 4).forEach { item ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(item.operation, fontWeight = FontWeight.SemiBold)
                                Text(item.summary.ifBlank { item.id }, style = MaterialTheme.typography.bodySmall, maxLines = if (advanced) 6 else 3)
                                Text(
                                    reTr("confidence: ${item.confidence} · authority: ${displayValue(item.authority)} · coverage: ${displayValue(item.coverageStatus)}", "confiança: ${item.confidence} · autoridade: ${displayValue(item.authority)} · cobertura: ${displayValue(item.coverageStatus)}"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(onClick = {
                                    run(reTr("Reading evidence", "Lendo evidência")) { craft.evidence(caseId, item.id, "summary") }
                                }, enabled = busy == null) { Text(reTr("Open evidence", "Abrir evidência")) }
                            }
                        }
                    }
                }
                artifactInventory?.let { inventory ->
                    Text(reTr("Files in this investigation", "Arquivos desta investigação"), fontWeight = FontWeight.SemiBold)
                    Text(
                        reTr("controlled files: ${inventory.total} · unsafe/skipped: ${inventory.skipped}", "arquivos controlados: ${inventory.total} · inseguros/ignorados: ${inventory.skipped}"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    inventory.artifacts.take(if (advanced) 8 else 3).forEach { artifact ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(artifact.relativePath, fontWeight = FontWeight.SemiBold, maxLines = 2)
                                Text(
                                    reTr(
                                        "${artifact.kind} · ${artifact.sizeBytes} bytes · sha256 ${artifact.sha256.take(16).ifBlank { "not hashed" }}",
                                        "${artifact.kind} · ${artifact.sizeBytes} bytes · sha256 ${artifact.sha256.take(16).ifBlank { "não calculado" }}",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                OutlinedButton(onClick = { exportArtifact(artifact) }, enabled = busy == null) { Text(reTr("Export/share", "Exportar/compartilhar")) }
                            }
                        }
                    }
                    if (inventory.total > inventory.artifacts.size) {
                        Text(reTr("Some files were omitted from the visual list; craft_artifacts can page them in chat.", "Alguns arquivos foram omitidos da lista visual; craft_artifacts pode paginar no chat."), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(reTr("Target", "Alvo"), fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = targetPath,
                    onValueChange = { targetPath = it },
                    label = { Text(reTr("APK, .so, archive or binary path", "Caminho do APK, .so, pacote ou binário")) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pickTarget.launch(arrayOf("*/*")) }, enabled = busy == null) { Text(reTr("Choose file", "Escolher arquivo")) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(checked = deep, onCheckedChange = { deep = it }, enabled = busy == null)
                    Text(
                        if (deep) reTr("Deep mode: read inside this authorized target", "Modo Deep: ler dentro deste alvo autorizado")
                        else reTr("Clean room: observable/static outer behavior only", "Clean room: somente comportamento externo/estático observável"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalysisChip(reTr("APK", "APK"), busy != null) {
                        run(reTr("Analyzing APK", "Analisando APK")) { craft.analyze(stableCase(targetPath, "apk"), targetPath, "apk", deep, "", 50, 180_000) }
                    }
                    AnalysisChip(reTr("Triage", "Triagem"), busy != null) {
                        run(reTr("Triaging target", "Triando alvo")) { craft.analyze(stableCase(targetPath, "triage"), targetPath, "triage", deep, "", 50, 120_000) }
                    }
                    AnalysisChip(reTr("Native sections", "Seções nativas"), busy != null) {
                        run(reTr("Reading native sections", "Lendo seções nativas")) { craft.analyze(stableCase(targetPath, "native"), targetPath, "native_sections", deep, "", 100, 120_000) }
                    }
                    if (advanced) {
                        AnalysisChip(reTr("Native functions", "Funções nativas"), busy != null) {
                            run(reTr("Reading native functions", "Lendo funções nativas")) { craft.analyze(stableCase(targetPath, "native"), targetPath, "native_functions", deep, "", 100, 180_000) }
                        }
                        AnalysisChip(reTr("Components", "Componentes"), busy != null) {
                            run(reTr("Listing components", "Listando componentes")) { craft.analyze(stableCase(targetPath, "components"), targetPath, "components", deep, "", 100, 180_000) }
                        }
                        AnalysisChip(reTr("MCP discovery", "Descoberta MCP"), busy != null) {
                            run(reTr("Discovering MCP tools", "Descobrindo ferramentas MCP")) {
                                val case = stableCase(targetPath, "mcp")
                                val sets = mcp.listToolsets(case, deep)
                                val tools = mcp.listTools(case, deep)
                                CraftRunResult(true, "toolsets: " + sets.joinToString("; ") { "${it.id}=${it.tools}${if (it.enabled) " enabled" else ""}" } +
                                    "\nvisible_tools: " + tools.size + "\n" + tools.take(40).joinToString("\n") { "- " + it.name }, caseId = case)
                            }
                        }
                        AnalysisChip(reTr("MCP APK", "APK via MCP"), busy != null) {
                            run(reTr("Analyzing APK through MCP", "Analisando APK via MCP")) {
                                val case = stableCase(targetPath, "mcp-apk")
                                val staged = craft.stageTargetIfNeeded(case, targetPath, CraftCliCommands.targetFileName(targetPath))
                                mcp.enableToolset(case, deep, "android")
                                mcp.callTool(case, deep, "android_package_show", buildJsonObject { put("path", staged) }, 180_000).let {
                                    CraftRunResult(it.success, it.output, evidenceId = it.evidenceId, caseId = case, casePath = CraftCliCommands.casePath(case))
                                }
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(reTr("Background analyses", "Análises em segundo plano"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { refreshJobs(true) }, enabled = busy == null) { Text(reTr("Refresh", "Atualizar")) }
                }
                Text(
                    reTr(
                        "Start a managed Termux process when analysis may take longer. Results are claimed only after the process exits and valid evidence is parsed.",
                        "Inicie um processo Termux gerenciado quando a análise puder demorar. O resultado só é declarado depois que o processo termina e uma evidência válida é interpretada.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AnalysisChip(reTr("APK in background", "APK em segundo plano"), busy != null || targetPath.isBlank()) {
                        startBackgroundAnalysis("apk", reTr("Starting background APK analysis", "Iniciando análise APK em segundo plano"))
                    }
                    AnalysisChip(reTr("Triage in background", "Triagem em segundo plano"), busy != null || targetPath.isBlank()) {
                        startBackgroundAnalysis("triage", reTr("Starting background triage", "Iniciando triagem em segundo plano"))
                    }
                    AnalysisChip(reTr("Native in background", "Nativo em segundo plano"), busy != null || targetPath.isBlank()) {
                        startBackgroundAnalysis("native_sections", reTr("Starting background native analysis", "Iniciando análise nativa em segundo plano"))
                    }
                }
                if (!jobsLoaded) {
                    Text(reTr("Managed processes are checked when the studio opens.", "Os processos gerenciados são verificados ao abrir o estúdio."), style = MaterialTheme.typography.bodySmall)
                } else if (backgroundJobs.isEmpty()) {
                    Text(reTr("No managed Craft background process is currently known.", "Nenhum processo Craft gerenciado é conhecido no momento."), style = MaterialTheme.typography.bodySmall)
                } else {
                    backgroundJobs.take(if (advanced) 8 else 3).forEach { job ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(job.caseId, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                val recoveryStates = buildList {
                                        if (job.recovered) add("recovered after bridge restart")
                                    if (job.completionUnknown) add("completion unknown")
                                    if (job.timedOut) add("timed out")
                                    if (job.journalLimited) add("output limit stopped")
                                }
                                val recoveryStatesPt = buildList {
                                        if (job.recovered) add("recuperado após reinício do bridge")
                                    if (job.completionUnknown) add("conclusão desconhecida")
                                    if (job.timedOut) add("limite de tempo")
                                    if (job.journalLimited) add("limite de saída atingido")
                                }
                                val recoveryMarker = if (recoveryStates.isEmpty()) "" else recoveryStates.joinToString(prefix = " · ", separator = " · ")
                                val recoveryMarkerPt = if (recoveryStatesPt.isEmpty()) "" else recoveryStatesPt.joinToString(prefix = " · ", separator = " · ")
                                Text(
                                    reTr(
                                        "process ${job.processId} · ${if (job.queued) "queued" else if (job.running) "running" else "exited(${job.exitCode})"} · pid ${job.pid?.toString() ?: "unknown"}$recoveryMarker",
                                        "processo ${job.processId} · ${if (job.queued) "em fila" else if (job.running) "executando" else "finalizado(${job.exitCode})"} · pid ${job.pid?.toString() ?: "desconhecido"}$recoveryMarkerPt",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { openJob(job.processId) }, enabled = busy == null) { Text(reTr("Open status", "Abrir estado")) }
                                    if (job.running || job.queued) {
                                        OutlinedButton(onClick = { cancelJob(job.processId) }, enabled = busy == null) { Text(reTr("Cancel", "Cancelar")) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showBackendCopyDialog) {
            AlertDialog(
                onDismissRequest = { showBackendCopyDialog = false },
                title = { Text(reTr("Copy provider key to Craft?", "Copiar chave do provedor para o Craft?")) },
                text = {
                    Text(reTr(
                        "The active NEXUS provider key will be passed only through the authenticated bridge environment and stored by Craft Anything in its owner-only backend store. It is never inserted into shell command text or shown here. Rebuilds may consume provider quota/cost.",
                        "A chave do provedor ativo do NEXUS será passada somente pelo ambiente do bridge autenticado e armazenada pelo Craft Anything em seu armazenamento restrito ao dono. Ela nunca é inserida no texto de comandos shell nem exibida aqui. Reconstruções podem consumir cota/custo do provedor.",
                    ))
                },
                confirmButton = {
                    TextButton(onClick = {
                        showBackendCopyDialog = false
                        configureRebuildBackend()
                    }) { Text(reTr("Copy securely", "Copiar com segurança")) }
                },
                dismissButton = {
                    TextButton(onClick = { showBackendCopyDialog = false }) { Text(reTr("Cancel", "Cancelar")) }
                },
            )
        }

        if (advanced) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(reTr("Reconstruction pipeline", "Pipeline de reconstrução"), fontWeight = FontWeight.SemiBold)
                    Text(
                        reTr(
                            "Uses Craft Anything's real Study → Build → Check → Refine → Ready workflow in a managed background process. It needs a configured coding backend; missing backend or approval is reported honestly, not simulated.",
                            "Usa o fluxo real Study → Build → Check → Refine → Ready do Craft Anything em processo gerenciado. É necessário um backend de codificação configurado; backend ou aprovação ausente é relatado com honestidade, não simulado.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = rebuildRequest,
                        onValueChange = { rebuildRequest = it },
                        label = { Text(reTr("What to rebuild, in bounded terms", "O que reconstruir, em termos objetivos")) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                    )
                    OutlinedTextField(
                        value = rebuildBackend,
                        onValueChange = { rebuildBackend = it },
                        label = { Text(reTr("Backend name (optional)", "Nome do backend (opcional)")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = rebuildBuildWith,
                        onValueChange = { rebuildBuildWith = it },
                        label = { Text(reTr("Stack override (optional)", "Substituição de stack (opcional)")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { inspectRebuildBackends() }, enabled = busy == null) { Text(reTr("Backends", "Backends")) }
                        OutlinedButton(onClick = { showBackendCopyDialog = true }, enabled = busy == null) { Text(reTr("Configure active key", "Configurar chave ativa")) }
                        OutlinedButton(onClick = { readRebuildStatus() }, enabled = busy == null && caseId.isNotBlank()) { Text(reTr("Rebuild status", "Estado da reconstrução")) }
                    }
                    Button(onClick = { startRebuild() }, enabled = busy == null && targetPath.isNotBlank() && rebuildRequest.isNotBlank()) {
                        Text(reTr("Start reconstruction", "Iniciar reconstrução"))
                    }
                    Text(
                        reTr(
                            "The target field above may be a local authorized path or an http(s) URL. Use '-' for a target-free build. The request is staged through controlled files rather than embedded in durable shell commands.",
                            "O campo de alvo acima aceita caminho local autorizado ou URL http(s). Use '-' para construção sem alvo. O pedido é gravado em arquivos controlados em vez de embutido em comandos shell duráveis.",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (advanced) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(reTr("Compare and evidence", "Comparação e evidências"), fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = rightPath,
                        onValueChange = { rightPath = it },
                        label = { Text(reTr("Second file for comparison", "Segundo arquivo para comparação")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedButton(
                        onClick = {
                            run(reTr("Comparing artifacts", "Comparando artefatos")) {
                                craft.compare(CraftCliCommands.stableCaseId("compare", targetPath, rightPath), targetPath, rightPath, deep, 100, 180_000)
                            }
                        },
                        enabled = busy == null && targetPath.isNotBlank() && rightPath.isNotBlank(),
                    ) { Text(reTr("Compare versions", "Comparar versões")) }
                    OutlinedTextField(
                        value = caseId,
                        onValueChange = { caseId = it },
                        label = { Text(reTr("Case id", "ID do caso")) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedButton(
                        onClick = { run(reTr("Reading evidence", "Lendo evidências")) { craft.evidence(caseId, "", "summary") } },
                        enabled = busy == null && caseId.isNotBlank(),
                    ) { Text(reTr("Read case evidence", "Ler evidências do caso")) }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(reTr("Result", "Resultado"), fontWeight = FontWeight.SemiBold)
                if (busy != null) Text(reTr("Running: $busy", "Executando: $busy"), color = MaterialTheme.colorScheme.primary)
                Text(
                    output.ifBlank { reTr("No result yet.", "Ainda sem resultado.") },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = if (advanced) FontFamily.Monospace else null,
                )
            }
        }
    }
}


private fun displayValue(value: String): String = value.ifBlank { reTr("not reported", "não informado") }

private fun formatBackgroundStatus(status: CraftBackgroundStatus): String = buildString {
    append(reTr("Background process ", "Processo em segundo plano ")).append(status.processId).append('\n')
    append(reTr("case", "caso")).append(": ").append(status.caseId.ifBlank { reTr("not identified", "não identificado") }).append('\n')
    append(reTr("status", "estado")).append(": ").append(
        if (status.queued) reTr("queued", "em fila") else if (status.running) reTr("running", "executando") else reTr("finished", "finalizado") + " (${status.exitCode})",
    ).append('\n')
    val result = status.result
    if (result != null) {
        append(if (result.success) reTr("completed result", "resultado concluído") else reTr("failed result", "resultado com falha")).append('\n')
        append(result.output.take(4_000))
    } else if (status.queued) {
        append(reTr("The process is durably queued behind the concurrency limit; no final result is claimed.", "O processo está em fila durável devido ao limite de concorrência; nenhum resultado final é declarado."))
    } else if (status.running) {
        append(reTr("The process is still running; no final result is claimed.", "O processo ainda está executando; nenhum resultado final é declarado."))
        if (status.stdoutTail.isNotBlank()) append("\nstdout:\n").append(status.stdoutTail.takeLast(800))
        if (status.stderrTail.isNotBlank()) append("\nstderr:\n").append(status.stderrTail.takeLast(800))
    }
}.trimEnd()

private fun formatCaseEvidence(case: String, records: List<CraftEvidenceListItem>, total: Int, unknownCount: Int): String = buildString {
    append(reTr("Persisted evidence for case ", "Evidências persistidas do caso ")).append(case).append('\n')
    append(reTr("records", "registros")).append(": ").append(total).append(" | ").append(reTr("unknowns", "pendências")).append(": ").append(unknownCount).append('\n')
    if (records.isEmpty()) {
        append(reTr("No evidence records are stored in this case yet.", "Ainda não há registros de evidência neste caso."))
    } else {
        records.take(20).forEach { item ->
            append("- ").append(item.operation).append(": ").append(item.summary.ifBlank { item.id }).append('\n')
            append("  ").append(reTr("confidence", "confiança")).append('=').append(displayValue(item.confidence))
                .append(' ').append(reTr("authority", "autoridade")).append('=').append(displayValue(item.authority))
            if (item.subjectSha256.isNotBlank()) append(" sha256=").append(item.subjectSha256.take(16)).append('…')
            append('\n')
        }
        if (records.size > 20) append("… ").append(records.size - 20).append(' ').append(reTr("additional records omitted", "registros adicionais omitidos"))
    }
}.trimEnd()

private fun summarizeCraftStatus(result: CraftRunResult): String {
    if (!result.success) return result.output.lineSequence().firstOrNull { it.isNotBlank() }?.take(180) ?: "Craft check failed"
    val lines = result.output.lines()
    val binary = lines.firstOrNull { it.startsWith("binary:") }?.removePrefix("binary:")?.trim().orEmpty()
    val version = lines.firstOrNull { it.startsWith("version:") }?.removePrefix("version:")?.trim().orEmpty()
    val caps = lines.firstOrNull { it.startsWith("capabilities:") }?.removePrefix("capabilities:")?.trim().orEmpty()
    return buildString {
        append(reTr("Ready", "Pronto"))
        if (version.isNotBlank()) append(" · ").append(version)
        if (binary.isNotBlank()) append("\n").append(binary)
        if (caps.isNotBlank()) append("\n").append(caps)
    }
}

@Composable
private fun AnalysisChip(label: String, disabled: Boolean, onClick: () -> Unit) {
    FilterChip(selected = false, enabled = !disabled, onClick = onClick, label = { Text(label) })
}

private fun stableCase(path: String, kind: String): String =
    if (path.isBlank()) kind else CraftCliCommands.stableCaseId(kind, path)

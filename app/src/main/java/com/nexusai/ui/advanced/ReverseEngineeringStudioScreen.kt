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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.nexusai.app.AppGraph
import com.nexusai.chat.AttachmentKind
import com.nexusai.files.AttachmentStore
import com.nexusai.i18n.tr
import com.nexusai.reverse.CraftCliBridge
import com.nexusai.reverse.CraftCliCommands
import com.nexusai.reverse.CraftEvidenceListItem
import com.nexusai.reverse.CraftMcpBridge
import com.nexusai.reverse.CraftRunResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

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
    var casesLoaded by remember { mutableStateOf(false) }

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
                caseId = case
                caseEvidence = evidence.records
                output = formatCaseEvidence(case, evidence.records, evidence.total, evidence.unknownCount)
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

package com.nexusai.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nexusai.app.AppGraph
import com.nexusai.app.BRAZILIAN_PORTUGUESE_TAG
import com.nexusai.app.ReadAloud
import com.nexusai.voice.VoiceAssistantCenter
import com.nexusai.voice.VoiceAssistantPhase
import com.nexusai.voice.VoiceConversationMode
import com.nexusai.voice.VoicePersona
import com.nexusai.voice.VoiceRecognitionPreference
import com.nexusai.voice.preferredVoiceEngine
import com.nexusai.voice.voiceDeviceSummary
import kotlinx.coroutines.delay

/** Functional cinematic voice console: Android speech recognition -> the normal NEXUS agent/tools -> system TTS. */
@Composable
fun VoiceAssistantScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(context) {
        VoiceAssistantCenter.init(context)
        ReadAloud.prepare(context)
    }
    val config by VoiceAssistantCenter.config.collectAsState()
    val centerState by VoiceAssistantCenter.uiState.collectAsState()
    val running by AppGraph.runner.running.collectAsState()
    val speaking by ReadAloud.speaking.collectAsState()
    val streaming by AppGraph.runner.streamingText.collectAsState()
    val steps by AppGraph.runner.liveSteps.collectAsState()
    val completedTurns by VoiceAssistantCenter.completedTurns.collectAsState()
    val brazilianVoices by ReadAloud.brazilianVoices.collectAsState()
    val voiceError by ReadAloud.voiceError.collectAsState()
    val activeModel by AppGraph.settings.model.collectAsState("")
    val activeEffort by AppGraph.settings.reasoningEffort.collectAsState(com.nexusai.app.ReasoningEffort.ADAPTIVE)
    var lastHeard by remember { mutableStateOf("") }
    var handledTurn by remember { mutableStateOf(completedTurns) }

    val recognitionEngine = remember(config.recognitionPreference) { preferredVoiceEngine(context, config.recognitionPreference) }
    val voice = rememberVoiceInput(
        preferredEngine = recognitionEngine,
        languageTag = BRAZILIAN_PORTUGUESE_TAG,
        canStart = { !ReadAloud.speaking.value && !AppGraph.runner.running.value },
        onText = { text ->
            lastHeard = text
            VoiceAssistantCenter.submitSpeech(text)
        },
        onInterrupted = { if (it.isNotBlank()) lastHeard = it },
    )

    var spokeProgress by remember { mutableStateOf(false) }
    LaunchedEffect(steps.size, running, centerState.phase, config.mode, config.speakReplies) {
        if (!running) spokeProgress = false
        if (centerState.phase == VoiceAssistantPhase.THINKING && config.mode == VoiceConversationMode.AGENT &&
            config.speakReplies && running && steps.isNotEmpty() && !spokeProgress && !speaking
        ) {
            spokeProgress = true
            VoiceAssistantCenter.speak(context, "Estou trabalhando nisso.", config)
        }
    }

    LaunchedEffect(completedTurns, running, speaking, config.continuous, voice.state.active) {
        if (!config.continuous) handledTurn = completedTurns
        if (completedTurns != handledTurn && !running && !speaking && !voice.state.active) {
            delay(650)
            handledTurn = completedTurns
            voice.toggle()
        }
    }

    val phase = when {
        voice.state.listening -> VoiceAssistantPhase.LISTENING
        speaking -> VoiceAssistantPhase.SPEAKING
        running && centerState.phase == VoiceAssistantPhase.THINKING -> if (steps.isNotEmpty()) VoiceAssistantPhase.EXECUTING else VoiceAssistantPhase.THINKING
        else -> centerState.phase
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF020711), Color(0xFF071A2B), Color(0xFF020711))),
        ),
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("Voltar", color = Color(0xFF9ADFFF)) }
                Text("NEXUS Voice", Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                TextButton(onClick = {
                    handledTurn = completedTurns
                    voice.cancel()
                    VoiceAssistantCenter.phase(VoiceAssistantPhase.IDLE, status = "interrompido pelo usuário")
                    AppGraph.runner.stop()
                    ReadAloud.stop()
                }) { Text("Parar", color = Color(0xFFFF9B9B)) }
            }

            Text(
                when (phase) {
                    VoiceAssistantPhase.LISTENING -> "Ouvindo…"
                    VoiceAssistantPhase.THINKING -> "Raciocinando…"
                    VoiceAssistantPhase.EXECUTING -> "Executando ferramentas…"
                    VoiceAssistantPhase.SPEAKING -> "Respondendo…"
                    VoiceAssistantPhase.ERROR -> centerState.status.ifBlank { "Erro de voz" }
                    VoiceAssistantPhase.IDLE -> "Pronto"
                },
                color = Color(0xFF9ADFFF), style = MaterialTheme.typography.titleMedium,
            )

            VoiceOrb(voice.state, { voice.toggle() }, size = 128.dp, fillColor = Color(0xFF062C44), haloTint = Color(0xFF1BC7E8), contentColor = Color(0xFF8FEAFF))
            VoiceWave(
                level = if (voice.state.listening) voice.state.level else if (speaking) 0.42f else 0.08f,
                color = Color(0xFF48D9FF),
                modifier = Modifier.fillMaxWidth().height(44.dp),
                bars = 42,
            )
            Text(
                voice.state.partial.ifBlank { lastHeard.ifBlank { centerState.heard.ifBlank { "Toque no núcleo e fale com o NEXUS" } } },
                color = Color.White,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (streaming.isNotBlank()) Text(streaming.take(500), color = Color(0xFFB7D8E8), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            if (steps.isNotEmpty()) Text("Ferramentas: " + steps.takeLast(3).joinToString(" · ") { it.text.take(42) }, color = Color(0xFF84AFC4), style = MaterialTheme.typography.bodySmall)
            Text("Modelo: " + activeModel.ifBlank { "não configurado" } + " · raciocínio " + when (activeEffort) {
                com.nexusai.app.ReasoningEffort.ADAPTIVE -> "adaptativo"
                com.nexusai.app.ReasoningEffort.NONE -> "desligado"
                com.nexusai.app.ReasoningEffort.MINIMAL -> "mínimo"
                com.nexusai.app.ReasoningEffort.LOW -> "baixo"
                com.nexusai.app.ReasoningEffort.MEDIUM -> "médio"
                com.nexusai.app.ReasoningEffort.HIGH -> "alto"
                com.nexusai.app.ReasoningEffort.XHIGH -> "extra alto"
                com.nexusai.app.ReasoningEffort.MAX -> "máximo"
            }, color = Color(0xFF84AFC4), style = MaterialTheme.typography.bodySmall)

            Card(colors = CardDefaults.cardColors(containerColor = Color(0xAA0B2235)), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Modo de conversação", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VoiceConversationMode.entries.forEach { mode ->
                            FilterChip(
                                selected = config.mode == mode,
                                onClick = { VoiceAssistantCenter.update(context) { it.copy(mode = mode, continuous = mode == VoiceConversationMode.LIVE) } },
                                label = { Text(mode.ptLabel) },
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Conversa contínua", color = Color.White)
                            Text("Reinicia a escuta depois da resposta. Toque em Parar para interromper.", color = Color(0xFF9BB9C9), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(config.continuous, { v -> VoiceAssistantCenter.update(context) { it.copy(continuous = v) } })
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = Color(0xAA0B2235)), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Voz e personalidade", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VoicePersona.entries.forEach { persona ->
                            FilterChip(
                                selected = config.persona == persona,
                                onClick = { VoiceAssistantCenter.update(context) { it.copy(persona = persona, customPitch = null, customRate = null) } },
                                label = { Text(persona.ptLabel) },
                            )
                        }
                    }
                    val selected = config.voiceNames[config.persona]
                    var chooseVoice by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = {
                            ReadAloud.prepare(context)
                            chooseVoice = true
                        }) {
                            Text(brazilianVoices?.firstOrNull { it.name == selected }?.name ?: "Voz do Android: automática")
                        }
                        DropdownMenu(expanded = chooseVoice, onDismissRequest = { chooseVoice = false }) {
                            fun select(name: String?) {
                                VoiceAssistantCenter.update(context) {
                                    it.copy(voiceNames = if (name == null) it.voiceNames - it.persona else it.voiceNames + (it.persona to name))
                                }
                                chooseVoice = false
                                VoiceAssistantCenter.preview(context, config.persona)
                            }
                            DropdownMenuItem(text = { Text("Automática no aparelho") }, onClick = { select(null) })
                            brazilianVoices.orEmpty().forEach { voice ->
                                DropdownMenuItem(
                                    text = { Text(voice.name + if (voice.isNetworkConnectionRequired) " (online)" else "") },
                                    onClick = { select(voice.name) },
                                )
                            }
                        }
                    }
                    Text("Português (Brasil). Vozes online usam o serviço de voz do Android.", color = Color(0xFF9BB9C9), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { VoiceAssistantCenter.preview(context, config.persona) }) { Text("Ouvir prévia") }
                        TextButton(onClick = { ReadAloud.stop() }) { Text("Silenciar", color = Color(0xFF9ADFFF)) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Perfil personalizado" + if (config.customEnabled && config.customName.isNotBlank()) ": " + config.customName else "", color = Color.White)
                            Text("Usa uma voz TTS já instalada com personalidade própria; Android não permite importar um novo timbre TTS diretamente para o sistema.", color = Color(0xFF9BB9C9), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(config.customEnabled, { v -> VoiceAssistantCenter.update(context) { it.copy(customEnabled = v) } })
                    }
                    if (config.customEnabled) {
                        var customName by remember(config.customName) { mutableStateOf(config.customName) }
                        var customStyle by remember(config.customPersonality) { mutableStateOf(config.customPersonality) }
                        OutlinedTextField(customName, { customName = it.take(24) }, label = { Text("Nome do perfil") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(customStyle, { customStyle = it.take(500) }, label = { Text("Personalidade/instrução vocal") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = { VoiceAssistantCenter.update(context) { it.copy(customName = customName, customPersonality = customStyle) } }) { Text("Salvar perfil", color = Color(0xFF9ADFFF)) }
                    }
                    Text("Velocidade ${"%.2f".format(config.customRate ?: config.persona.rate)}", color = Color(0xFFBAD7E5), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = config.customRate ?: config.persona.rate,
                        onValueChange = { v -> VoiceAssistantCenter.update(context) { it.copy(customRate = v) } },
                        valueRange = 0.7f..1.3f,
                    )
                    Text("Tonalidade ${"%.2f".format(config.customPitch ?: config.persona.pitch)}", color = Color(0xFFBAD7E5), style = MaterialTheme.typography.bodySmall)
                    Slider(
                        value = config.customPitch ?: config.persona.pitch,
                        onValueChange = { v -> VoiceAssistantCenter.update(context) { it.copy(customPitch = v) } },
                        valueRange = 0.6f..1.3f,
                    )
                    voiceError?.let { Text(it, color = Color(0xFFFF9B9B), style = MaterialTheme.typography.bodySmall) }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = Color(0xAA0B2235)), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("Autonomia e privacidade", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Alertas proativos falados", color = Color.White)
                            Text("Lê eventos importantes respeitando horários silenciosos do sistema de nudges.", color = Color(0xFF9BB9C9), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(config.proactiveSpeech, { v -> VoiceAssistantCenter.update(context) { it.copy(proactiveSpeech = v) } })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Palavra de ativação: ${config.wakePhrase}", color = Color.White)
                            Text("Serviço opcional em primeiro plano; Android pode limitar microfone em segundo plano.", color = Color(0xFF9BB9C9), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(config.wakeWordEnabled, { v -> VoiceAssistantCenter.setWakeWord(context, v) })
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Olá, Nexus", "JARVIS", "Hey, Nexus", "Olá, NOVA", "ATLAS").forEach { phrase ->
                            FilterChip(selected = config.wakePhrase == phrase, onClick = { VoiceAssistantCenter.update(context) { it.copy(wakePhrase = phrase) } }, label = { Text(phrase) })
                        }
                    }
                    var customWake by remember(config.wakePhrase) { mutableStateOf(config.wakePhrase) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customWake,
                            onValueChange = { customWake = it.take(40) },
                            label = { Text("Palavra personalizada") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { VoiceAssistantCenter.update(context) { it.copy(wakePhrase = customWake) } }) { Text("Salvar", color = Color(0xFF9ADFFF)) }
                    }
                    Text("Microfone ativo somente durante escuta/serviço de ativação. Nenhuma gravação é salva permanentemente pelo NEXUS.", color = Color(0xFF8FAFC0), style = MaterialTheme.typography.bodySmall)
                    Text("Reconhecimento de voz", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VoiceRecognitionPreference.entries.forEach { pref ->
                            FilterChip(
                                selected = config.recognitionPreference == pref,
                                onClick = { VoiceAssistantCenter.update(context) { it.copy(recognitionPreference = pref) } },
                                label = { Text(pref.ptLabel) },
                            )
                        }
                    }
                    Text("No aparelho prioriza privacidade/offline quando Android/reconhecedor suportam; serviço instalado pode enviar áudio ao provedor do próprio reconhecedor.", color = Color(0xFF8FAFC0), style = MaterialTheme.typography.bodySmall)
                    Text("Dispositivo: " + voiceDeviceSummary(context), color = Color(0xFF8FAFC0), style = MaterialTheme.typography.bodySmall)
                }
            }

            Button(onClick = { voice.toggle() }, modifier = Modifier.fillMaxWidth()) {
                Text(if (voice.state.listening) "Concluir fala" else "Falar com o NEXUS")
            }
        }
    }
}

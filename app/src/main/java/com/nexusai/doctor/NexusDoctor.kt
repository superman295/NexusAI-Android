package com.nexusai.doctor

import android.Manifest
import android.os.PowerManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.nexusai.app.AuthMode
import com.nexusai.app.ModelProviders
import com.nexusai.app.SettingsStore
import com.nexusai.connectors.Connectors
import com.nexusai.github.GitHubApiException
import com.nexusai.github.GitHubClient
import com.nexusai.i18n.tr
import com.nexusai.selfawareness.NexusSelfAwarenessEngine
import com.nexusai.termux.TermuxCommandBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

enum class DoctorStatus { OK, INFO, WARNING, ACTION_NEEDED, ERROR, UNKNOWN }

data class DoctorCheck(
    val id: String,
    val title: String,
    val status: DoctorStatus,
    val summary: String,
    val recovery: String = "",
    val automaticFixId: String = "",
)

data class DoctorReport(
    val createdAtMs: Long,
    val deep: Boolean,
    val checks: List<DoctorCheck>,
) {
    val worst: DoctorStatus
        get() = when {
            checks.any { it.status == DoctorStatus.ERROR } -> DoctorStatus.ERROR
            checks.any { it.status == DoctorStatus.ACTION_NEEDED } -> DoctorStatus.ACTION_NEEDED
            checks.any { it.status == DoctorStatus.WARNING } -> DoctorStatus.WARNING
            checks.any { it.status == DoctorStatus.UNKNOWN } -> DoctorStatus.UNKNOWN
            else -> DoctorStatus.OK
        }

    fun render(): String {
        fun label(s: DoctorStatus) = when (s) {
            DoctorStatus.OK -> tr("OK", "OK", "OK")
            DoctorStatus.INFO -> tr("INFO", "INFO", "INFO")
            DoctorStatus.WARNING -> tr("WARNING", "경고", "ATENÇÃO")
            DoctorStatus.ACTION_NEEDED -> tr("ACTION NEEDED", "조치 필요", "AÇÃO NECESSÁRIA")
            DoctorStatus.ERROR -> tr("ERROR", "오류", "ERRO")
            DoctorStatus.UNKNOWN -> tr("UNKNOWN", "알 수 없음", "DESCONHECIDO")
        }
        return buildString {
            append(tr("NEXUS Doctor", "NEXUS Doctor", "NEXUS Doctor")).append(" — ").append(label(worst)).append('\n')
            append(tr("Deep validation", "심층 검사", "Validação profunda")).append(": ").append(if (deep) "on" else "off").append('\n')
            checks.forEach { c ->
                append("\n[").append(label(c.status)).append("] ").append(c.title).append('\n')
                append(c.summary).append('\n')
                if (c.recovery.isNotBlank()) append(tr("Recovery", "복구", "Recuperação")).append(": ").append(c.recovery).append('\n')
                if (c.automaticFixId.isNotBlank()) append(tr("Guided fix", "안내 수정", "Correção guiada")).append(": ").append(c.automaticFixId).append('\n')
            }
        }.trimEnd()
    }
}

/** Unified operational diagnostics. Network probes are explicit, bounded and never include credentials in rendered output. */
class NexusDoctor(
    private val context: Context?,
    private val settings: SettingsStore,
    private val github: GitHubClient,
    private val termux: TermuxCommandBridge?,
    private val connectors: Connectors?,
    private val selfAwareness: NexusSelfAwarenessEngine,
    private val http: OkHttpClient,
    private val internetProbeUrl: String = "https://www.google.com/generate_204",
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun run(deep: Boolean = false): DoctorReport = coroutineScope {
        val internet = async { checkInternet() }
        val model = async { checkModel(deep) }
        val gh = async { checkGitHub(deep) }
        val tx = async { checkTermux() }
        val mcp = async { checkMcp(deep) }
        val self = async { checkSelfAwareness() }
        val android = async { checkAndroid() }
        val storage = async { checkStorage() }
        DoctorReport(now(), deep, listOf(internet.await(), model.await(), gh.await(), tx.await(), mcp.await(), self.await()) + android.await() + storage.await())
    }

    private suspend fun checkInternet(): DoctorCheck = withContext(Dispatchers.IO) {
        val client = http.newBuilder().callTimeout(5, TimeUnit.SECONDS).build()
        return@withContext try {
            client.newCall(Request.Builder().url(internetProbeUrl).head().build()).execute().use { resp ->
                if (resp.code in 200..399 || resp.code == 204) {
                    DoctorCheck("internet", tr("Internet connection", "인터넷 연결", "Conexão com a internet"), DoctorStatus.OK, tr("The network probe answered successfully.", "네트워크 확인에 성공했어요.", "A sonda de rede respondeu com sucesso."))
                } else {
                    DoctorCheck("internet", tr("Internet connection", "인터넷 연결", "Conexão com a internet"), DoctorStatus.WARNING, tr("The probe returned HTTP ${resp.code}; some networks block probes even when partial connectivity exists.", "확인 요청이 HTTP ${resp.code}를 반환했어요.", "A sonda retornou HTTP ${resp.code}; algumas redes bloqueiam sondas mesmo com conectividade parcial."), tr("Try another network or validate a provider directly.", "다른 네트워크를 시도하거나 제공자를 직접 확인하세요.", "Tente outra rede ou valide um provedor diretamente."))
                }
            }
        } catch (e: Exception) {
            DoctorCheck("internet", tr("Internet connection", "인터넷 연결", "Conexão com a internet"), DoctorStatus.ERROR, tr("No reliable internet probe response (${e.javaClass.simpleName}).", "인터넷 확인 응답이 없어요 (${e.javaClass.simpleName}).", "Sem resposta confiável da sonda de internet (${e.javaClass.simpleName})."), tr("Check Wi‑Fi/mobile data, DNS, VPN, captive portal or airplane mode.", "Wi‑Fi/모바일 데이터, DNS, VPN 또는 비행기 모드를 확인하세요.", "Verifique Wi‑Fi/dados móveis, DNS, VPN, portal cativo ou modo avião."), DoctorFixPlanner.OPEN_WIRELESS_SETTINGS)
        }
    }

    private suspend fun checkModel(deep: Boolean): DoctorCheck {
        val mode = settings.authMode.first()
        val model = settings.modelFor(mode).first()
        val endpoint = if (mode == AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
        val title = tr("Model provider", "모델 제공자", "Provedor de modelo")
        val baseSummary = "mode=$mode model=${model.ifBlank { tr("(none selected)", "(선택 안 함)", "(nenhum selecionado)") }}" + if (endpoint.isNotBlank()) " endpoint=$endpoint" else ""
        if (model.isBlank() && mode == AuthMode.COMPATIBLE) {
            return DoctorCheck("model", title, DoctorStatus.ACTION_NEEDED, baseSummary, tr("Choose a model after configuring the endpoint/key.", "endpoint/키 설정 후 모델을 고르세요.", "Escolha um modelo depois de configurar endpoint/chave."))
        }
        if (mode == AuthMode.CHATGPT || mode == AuthMode.VERTEX) {
            return DoctorCheck("model", title, DoctorStatus.INFO, baseSummary, tr("Use the provider's existing sign-in/token test for live validation.", "기존 로그인/토큰 테스트로 실제 검증을 하세요.", "Use o teste de login/token existente do provedor para validação ao vivo."))
        }
        val key = settings.providerKey(mode).first().trim()
        if (key.isBlank()) {
            return DoctorCheck("model", title, DoctorStatus.ACTION_NEEDED, baseSummary, tr("Paste the provider API key in the secure Settings field. A consumer subscription does not necessarily include API access.", "제공자 API 키를 보안 설정에 넣으세요.", "Cole a chave da API do provedor no campo seguro das Configurações. Uma assinatura de consumidor não inclui necessariamente acesso à API."))
        }
        if (!deep) return DoctorCheck("model", title, DoctorStatus.INFO, baseSummary + "; saved credential present", tr("Run deep validation to list models and detect authentication/rate-limit failures.", "심층 검사로 모델 목록과 인증/한도 오류를 확인하세요.", "Execute validação profunda para listar modelos e detectar autenticação/limites."))
        return try {
            val models = ModelProviders.listModels(mode, key, http, endpoint)
            DoctorCheck("model", title, DoctorStatus.OK, "$baseSummary; ${models.size} chat-capable model(s) discovered", if (models.isEmpty()) tr("The credential answered, but no chat model was returned; check account access/model availability.", "자격 증명은 응답했지만 채팅 모델이 없어요.", "A credencial respondeu, mas nenhum modelo de chat foi retornado; verifique acesso/cota.") else "")
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            val status = when {
                "401" in msg || "unauthorized" in msg.lowercase() -> DoctorStatus.ACTION_NEEDED
                "429" in msg || "rate" in msg.lowercase() -> DoctorStatus.WARNING
                else -> DoctorStatus.ERROR
            }
            val recovery = when (status) {
                DoctorStatus.ACTION_NEEDED -> tr("HTTP 401 usually means the key is wrong, expired or belongs to another provider. Create a fresh official key and paste it in Settings.", "HTTP 401은 키가 틀렸거나 만료되었을 가능성이 커요.", "HTTP 401 normalmente significa chave incorreta/expirada ou de outro provedor. Crie uma nova chave oficial e cole nas Configurações.")
                DoctorStatus.WARNING -> tr("The provider is rate-limiting or billing-limiting the account; wait, reduce usage or check plan/credits.", "제공자가 속도/결제 한도를 적용하고 있어요.", "O provedor está limitando taxa ou cobrança; aguarde, reduza uso ou verifique plano/créditos.")
                else -> tr("Use model_gateway_validate for details and check network/provider status.", "model_gateway_validate로 세부 정보를 확인하세요.", "Use model_gateway_validate para detalhes e verifique rede/status do provedor.")
            }
            DoctorCheck("model", title, status, baseSummary + "; validation failed: " + sanitize(msg).ifBlank { e.javaClass.simpleName }, recovery)
        }
    }

    private suspend fun checkGitHub(deep: Boolean): DoctorCheck {
        val title = "GitHub"
        val token = runCatching { settings.readSecret(GitHubClient.SECRET_NAME) }.getOrNull()
        if (token.isNullOrBlank()) {
            return DoctorCheck("github", title, DoctorStatus.ACTION_NEEDED, tr("No GitHub token is stored.", "저장된 GitHub 토큰이 없어요.", "Nenhum token do GitHub está salvo."), tr("Use Connect GitHub in browser (Device Flow) or the manual token fallback in Hub → GitHub.", "Hub → GitHub에서 브라우저 연결 또는 수동 토큰을 사용하세요.", "Use Conectar GitHub pelo navegador (Device Flow) ou a alternativa com token manual em Central → GitHub."))
        }
        if (!deep) return DoctorCheck("github", title, DoctorStatus.INFO, tr("A GitHub credential is stored encrypted.", "GitHub 자격 증명이 암호화되어 저장되어 있어요.", "Uma credencial do GitHub está salva criptografada."), tr("Run deep validation to verify scopes/repository access.", "심층 검사로 권한/저장소 접근을 확인하세요.", "Execute validação profunda para verificar escopos/acesso aos repositórios."))
        return try {
            val repos = github.listRepos(1)
            DoctorCheck("github", title, DoctorStatus.OK, tr("GitHub API accepted the credential; repository probe count=${repos.size}.", "GitHub API가 자격 증명을 받아들였어요.", "A API do GitHub aceitou a credencial; sonda de repositórios=${repos.size}."))
        } catch (e: GitHubApiException) {
            val status = if (e.status == 401) DoctorStatus.ACTION_NEEDED else if (e.status == 403) DoctorStatus.WARNING else DoctorStatus.ERROR
            val recovery = when (e.status) {
                401 -> tr("The token is invalid/expired or was revoked. Reconnect GitHub in the browser or replace the manual token.", "토큰이 만료/철회되었어요.", "O token é inválido/expirou ou foi revogado. Reconecte o GitHub pelo navegador ou substitua o token manual.")
                403 -> tr("GitHub accepted authentication but denied access. Check repository scopes, SSO authorization and rate limits.", "저장소 권한/SSO/한도를 확인하세요.", "O GitHub autenticou, mas negou acesso. Verifique escopos de repositório, autorização SSO e limites.")
                else -> tr("Check network/GitHub status and retry.", "네트워크/GitHub 상태를 확인하고 다시 시도하세요.", "Verifique rede/status do GitHub e tente novamente.")
            }
            DoctorCheck("github", title, status, "GitHub HTTP ${e.status}: " + sanitize(e.message.orEmpty()), recovery)
        } catch (e: Exception) {
            DoctorCheck("github", title, DoctorStatus.ERROR, tr("GitHub validation failed before an API response.", "GitHub 검증이 API 응답 전에 실패했어요.", "A validação do GitHub falhou antes da resposta da API."), tr("Check internet connectivity and retry deep validation.", "인터넷 연결을 확인하고 다시 시도하세요.", "Verifique a internet e execute a validação profunda novamente."))
        }
    }

    private suspend fun checkTermux(): DoctorCheck {
        val bridge = termux ?: return DoctorCheck("termux", "Termux", DoctorStatus.UNKNOWN, tr("Termux bridge is unavailable in this runtime.", "Termux 브리지를 사용할 수 없어요.", "A ponte Termux está indisponível neste runtime."))
        val st = runCatching { bridge.status() }.getOrElse {
            return DoctorCheck("termux", "Termux", DoctorStatus.ERROR, tr("The Termux status probe failed.", "Termux 상태 확인이 실패했어요.", "A sonda de status do Termux falhou."), tr("Open the Termux tab and rerun setup diagnostics.", "Termux 탭에서 설정 진단을 다시 실행하세요.", "Abra a aba Termux e execute o diagnóstico de configuração novamente."))
        }
        return when {
            st.httpBridgeReachable -> DoctorCheck("termux", "Termux", DoctorStatus.OK, tr("Authenticated localhost bridge is reachable; active processes=${st.activeProcesses}.", "로컬 브리지가 연결되어 있어요.", "A ponte localhost autenticada está acessível; processos ativos=${st.activeProcesses}."))
            st.termuxInstalled && st.runCommandPermissionGranted -> DoctorCheck("termux", "Termux", DoctorStatus.OK, tr("RUN_COMMAND is available; optional localhost bridge is not running.", "RUN_COMMAND을 사용할 수 있어요.", "RUN_COMMAND está disponível; a ponte localhost opcional não está em execução."))
            st.termuxInstalled -> DoctorCheck("termux", "Termux", DoctorStatus.ACTION_NEEDED, tr("Termux is installed, but RUN_COMMAND permission or allow-external-apps is missing.", "Termux 권한이 부족해요.", "O Termux está instalado, mas falta a permissão RUN_COMMAND ou allow-external-apps."), tr("Open Termux once, allow external apps, then grant the permission requested by Android.", "Termux를 열고 외부 앱을 허용한 뒤 권한을 허용하세요.", "Abra o Termux uma vez, permita apps externos e conceda a permissão solicitada pelo Android."), DoctorFixPlanner.OPEN_TERMUX_APP)
            else -> DoctorCheck("termux", "Termux", DoctorStatus.ACTION_NEEDED, tr("Termux is not installed.", "Termux가 설치되어 있지 않아요.", "O Termux não está instalado."), tr("Install the official F-Droid/GitHub build of Termux, then run guided setup.", "공식 Termux를 설치하고 설정을 실행하세요.", "Instale a build oficial do Termux pelo F-Droid/GitHub e execute a configuração guiada."), DoctorFixPlanner.OPEN_TERMUX_DOWNLOAD)
        }
    }

    private suspend fun checkMcp(deep: Boolean): DoctorCheck {
        val c = connectors ?: return DoctorCheck("mcp", "MCP connectors", DoctorStatus.INFO, tr("No MCP connector runtime is configured in this context.", "이 컨텍스트에는 MCP 런타임이 없어요.", "Nenhum runtime MCP está configurado neste contexto."))
        val servers = runCatching { c.store.load(); c.store.servers.value }.getOrDefault(emptyList())
        val enabled = servers.filter { it.enabled }
        if (enabled.isEmpty()) return DoctorCheck("mcp", "MCP connectors", DoctorStatus.INFO, tr("No enabled MCP servers.", "활성화된 MCP 서버가 없어요.", "Nenhum servidor MCP está ativado."), tr("Add an MCP server in Connections when external tools are needed.", "필요하면 MCP 서버를 추가하세요.", "Adicione um servidor MCP em Conexões quando precisar de ferramentas externas."))
        if (!deep) return DoctorCheck("mcp", "MCP connectors", DoctorStatus.INFO, tr("${enabled.size} MCP server(s) enabled; live discovery not run.", "MCP 서버 ${enabled.size}개가 활성화되어 있어요.", "${enabled.size} servidor(es) MCP ativados; descoberta ao vivo não executada."), tr("Run deep validation to initialize servers and count tools.", "심층 검사로 서버를 초기화하고 도구를 확인하세요.", "Execute validação profunda para inicializar servidores e contar ferramentas."))
        val failures = mutableListOf<String>()
        var tools = 0
        enabled.take(4).forEach { server ->
            runCatching { tools += c.registry.refresh(server).size }
                .onFailure { failures += server.name + ": " + sanitize(it.message ?: it.javaClass.simpleName).take(120) }
        }
        return if (failures.isEmpty()) {
            DoctorCheck("mcp", "MCP connectors", DoctorStatus.OK, tr("${enabled.size} server(s) reachable; $tools tool(s) discovered.", "MCP 서버 연결됨; 도구 ${tools}개 발견.", "${enabled.size} servidor(es) acessíveis; $tools ferramenta(s) descobertas."))
        } else {
            DoctorCheck("mcp", "MCP connectors", DoctorStatus.WARNING, tr("Some MCP servers failed: ", "일부 MCP 서버 실패: ", "Alguns servidores MCP falharam: ") + failures.joinToString("; "), tr("Open Connectors, sign in again for OAuth servers, or remove/repair unreachable endpoints.", "Connectors에서 다시 로그인하거나 endpoint를 수정하세요.", "Abra Conectores, refaça login em servidores OAuth ou remova/corrija endpoints inacessíveis."))
        }
    }

    private suspend fun checkSelfAwareness(): DoctorCheck {
        val report = runCatching { selfAwareness.diagnoseAll() }.getOrElse {
            return DoctorCheck("nexus", "NEXUS internals", DoctorStatus.ERROR, tr("Internal self-diagnosis failed.", "내부 자기 진단 실패.", "O autodiagnóstico interno falhou."))
        }
        val bad = report.services.filter { it.status == "BLOCKED" || it.status == "DEGRADED" }
        return if (bad.isEmpty()) {
            DoctorCheck("nexus", "NEXUS internals", DoctorStatus.OK, tr("Core stores are readable; plugins=${report.activePlugins}, skills=${report.activeSkills}, background tasks=${report.backgroundTasks}.", "핵심 저장소를 읽을 수 있어요.", "Os armazenamentos centrais estão legíveis; plugins=${report.activePlugins}, skills=${report.activeSkills}, tarefas em segundo plano=${report.backgroundTasks}."))
        } else {
            DoctorCheck("nexus", "NEXUS internals", DoctorStatus.WARNING, bad.joinToString("; ") { "${it.name}: ${it.detail}" }.take(500), tr("Review the affected subsystem below or in the Hub.", "아래 또는 Hub에서 하위 시스템을 확인하세요.", "Revise o subsistema afetado abaixo ou na Central."))
        }
    }

    private fun checkAndroid(): List<DoctorCheck> {
        val ctx = context ?: return listOf(DoctorCheck("android", "Android permissions", DoctorStatus.UNKNOWN, tr("Android context is unavailable in unit tests/headless runtime.", "Android context가 없어요.", "O contexto Android está indisponível em testes/unitários ou runtime headless.")))
        val out = mutableListOf<DoctorCheck>()
        fun granted(permission: String) = ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT >= 33) {
            out += DoctorCheck("notifications", tr("Notifications", "알림", "Notificações"), if (granted(Manifest.permission.POST_NOTIFICATIONS)) DoctorStatus.OK else DoctorStatus.ACTION_NEEDED, if (granted(Manifest.permission.POST_NOTIFICATIONS)) tr("Notification permission granted.", "알림 권한 허용됨.", "Permissão de notificações concedida.") else tr("Notification permission is missing; background task results may not be visible.", "알림 권한이 없어요.", "A permissão de notificações está ausente; resultados de tarefas em segundo plano podem não aparecer."), tr("Open app notification settings and allow notifications.", "알림을 허용하세요.", "Abra as configurações de notificação do app e permita notificações."), if (granted(Manifest.permission.POST_NOTIFICATIONS)) "" else DoctorFixPlanner.OPEN_NOTIFICATION_SETTINGS)
        }
        val enabledServices = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val accessibility = enabledServices.contains(ctx.packageName, ignoreCase = true)
        out += DoctorCheck("accessibility", tr("Accessibility control", "접근성 제어", "Controle por acessibilidade"), if (accessibility) DoctorStatus.OK else DoctorStatus.INFO, if (accessibility) tr("Accessibility service is enabled for authorized UI automation.", "접근성 서비스가 켜져 있어요.", "O serviço de acessibilidade está ativado para automação autorizada de interface.") else tr("Accessibility automation is off; API/terminal/browser paths remain available.", "접근성 자동화가 꺼져 있어요.", "A automação por acessibilidade está desligada; caminhos por API/terminal/navegador continuam disponíveis."), tr("Enable it only if visual UI control is needed; Android never guarantees control while the screen is locked.", "시각적 UI 제어가 필요할 때만 켜세요.", "Ative apenas se precisar de controle visual da interface; o Android nunca garante controle com a tela bloqueada."), if (accessibility) "" else DoctorFixPlanner.OPEN_ACCESSIBILITY_SETTINGS)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoring = pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
        out += DoctorCheck("background", tr("Background execution", "백그라운드 실행", "Execução em segundo plano"), if (ignoring) DoctorStatus.OK else DoctorStatus.WARNING, if (ignoring) tr("Battery optimization is disabled for NEXUS.", "배터리 최적화 제외됨.", "A otimização de bateria está desativada para o NEXUS.") else tr("Android/OEM battery policy may delay background work; WorkManager/checkpoints remain the supported recovery mechanism.", "Android 배터리 정책이 백그라운드 작업을 지연시킬 수 있어요.", "A política de bateria do Android/OEM pode atrasar trabalhos; WorkManager/checkpoints continuam sendo o mecanismo oficial de recuperação."), tr("For important automations, allow unrestricted battery use in Android app settings; do not expect uninterrupted 24/7 execution.", "중요한 자동화에는 배터리 제한을 해제하세요.", "Para automações importantes, permita uso irrestrito de bateria nas configurações do Android; não espere execução 24/7 ininterrupta."), if (ignoring) "" else DoctorFixPlanner.OPEN_BATTERY_SETTINGS)
        return out
    }

    private fun checkStorage(): List<DoctorCheck> {
        val ctx = context ?: return emptyList()
        val files = ctx.filesDir
        val freeMb = runCatching { files.usableSpace / (1024 * 1024) }.getOrDefault(0L)
        val writeOk = runCatching {
            val probe = File(files, ".doctor_probe")
            probe.writeText("ok")
            probe.delete()
        }.isSuccess
        val allFiles = Environment.isExternalStorageManager()
        return listOf(
            DoctorCheck("storage", tr("Storage", "저장소", "Armazenamento"), if (writeOk && freeMb > 250) DoctorStatus.OK else DoctorStatus.WARNING, tr("App storage writable=$writeOk; free≈${freeMb} MB; all-files access=$allFiles.", "앱 저장소 쓰기=$writeOk; 여유≈${freeMb}MB.", "Armazenamento do app gravável=$writeOk; livre≈${freeMb} MB; acesso a todos os arquivos=$allFiles."), if (writeOk) tr("Keep media/projects cache under control on the Galaxy A54.", "미디어/프로젝트 캐시를 관리하세요.", "Mantenha cache de mídia/projetos sob controle no Galaxy A54.") else tr("Reinstall or clear app storage only after backing up important data.", "중요한 데이터를 백업한 후 저장소를 정리하세요.", "Reinstale ou limpe armazenamento somente após backup dos dados importantes.")),
        )
    }

    private fun sanitize(text: String): String = text
        .replace(Regex("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+"), "Bearer [redacted]")
        .replace(Regex("(?i)(api[_-]?key|access[_-]?token|token|secret)=\\S+"), "$1=[redacted]")
        .replace(Regex("\\b(?:sk|pk|ya29|ghp|github_pat)_[A-Za-z0-9_-]+\\b"), "[redacted]")
        .take(280)
}

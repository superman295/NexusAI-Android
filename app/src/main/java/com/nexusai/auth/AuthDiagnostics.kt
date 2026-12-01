package com.nexusai.auth

import com.nexusai.i18n.tr
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/** Safe network diagnostics for sign-in failures: stage, endpoint, exception type and reason, never token contents. */
object AuthDiagnostics {
    data class Failure(val kind: String, val reason: String)

    fun classify(e: IOException): Failure {
        val detail = chain(e).joinToString(" → ") { it.javaClass.simpleName + (it.message?.take(100)?.let { m -> ": " + sanitize(m) } ?: "") }
        val kind = when (chain(e).firstOrNull()) {
            is UnknownHostException -> "DNS"
            is SocketTimeoutException -> "timeout"
            is SSLHandshakeException -> "TLS handshake"
            is SSLException -> "TLS"
            is ConnectException -> "connection"
            is NoRouteToHostException -> "route"
            is SocketException -> "socket"
            else -> "I/O"
        }
        val reason = when (kind) {
            "DNS" -> tr("the authentication server name could not be resolved", "인증 서버 이름을 확인할 수 없어요", "o nome do servidor de autenticação não pôde ser resolvido")
            "timeout" -> tr("the server did not answer before the timeout", "서버가 제한 시간 안에 응답하지 않았어요", "o servidor não respondeu antes do tempo limite")
            "TLS handshake", "TLS" -> tr("the secure TLS connection could not be established", "보안 TLS 연결을 만들지 못했어요", "a conexão segura TLS não pôde ser estabelecida")
            "connection" -> tr("the connection was refused or reset before an HTTP answer", "HTTP 응답 전에 연결이 거부되었거나 끊겼어요", "a conexão foi recusada ou reiniciada antes da resposta HTTP")
            "route" -> tr("no network route to the server is currently available", "서버로 가는 네트워크 경로가 없어요", "não há rota de rede disponível para o servidor")
            "socket" -> tr("the socket was reset, closed or blocked by the network/Android background policy", "소켓이 재설정/종료되었거나 네트워크나 Android 백그라운드 정책에 의해 차단되었어요", "o socket foi reiniciado, fechado ou bloqueado pela rede/política de segundo plano do Android")
            else -> tr("the HTTP transport failed before a response", "응답 전에 HTTP 전송이 실패했어요", "o transporte HTTP falhou antes da resposta")
        }
        return Failure(kind, reason + if (detail.isBlank()) "" else " · " + detail)
    }

    fun networkException(stage: String, endpoint: String, e: IOException): AuthException {
        val f = classify(e)
        val host = runCatching { java.net.URI(endpoint).host ?: endpoint }.getOrDefault(endpoint)
        val msg = tr(
            "Network failure during $stage ($host; ${f.kind}; ${f.reason})",
            "$stage 중 네트워크 오류 ($host; ${f.kind}; ${f.reason})",
            "Falha de rede durante $stage ($host; ${f.kind}; ${f.reason})",
        )
        return AuthException(msg, code = "network_error", stage = stage, exceptionType = f.kind, cause = e)
    }

    private fun chain(e: Throwable): List<Throwable> {
        val out = mutableListOf<Throwable>()
        var cur: Throwable? = e
        while (cur != null && cur !in out && out.size < 4) {
            out += cur
            cur = cur.cause
        }
        return out
    }

    /** Keeps diagnostic text useful but strips accidental bearer/basic material if a transport library includes it. */
    private fun sanitize(text: String): String = text
        .replace(Regex("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+"), "Bearer <redacted>")
        .replace(Regex("(?i)(access_token|refresh_token|id_token|code)=([^&\\s]+)"), "$1=<redacted>")
        .take(100)
}

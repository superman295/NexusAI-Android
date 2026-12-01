package com.nexusai.auth

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class AuthDiagnosticsTest {
    @Test fun classifiesDnsTimeoutAndTlsWithoutSecrets() {
        assertEquals("DNS", AuthDiagnostics.classify(UnknownHostException("auth.example")) .kind)
        assertEquals("timeout", AuthDiagnostics.classify(SocketTimeoutException("read timed out")) .kind)
        val ex = javax.net.ssl.SSLHandshakeException("certificate failed Bearer abcdefghijklmnop")
        val f = AuthDiagnostics.classify(ex)
        assertEquals("TLS handshake", f.kind)
        assertFalse(f.reason.contains("abcdefghijklmnop"))
    }

    @Test fun connectivityProbeUsesHttpAndJsonEvidence() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{\"token_endpoint\":\"https://x/token\"}"))
            server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
            val probes = kotlinx.coroutines.runBlocking {
                AuthConnectivity.check(OkHttpClient(), server.url("/discovery").toString(), server.url("/models").toString())
            }
            assertTrue(probes[0].ok)
            assertTrue(probes[1].ok)
            assertTrue(AuthConnectivity.format(probes).contains("HTTP 401"))
        }
    }
}

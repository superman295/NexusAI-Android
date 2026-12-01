package com.nexusai.auth

import com.nexusai.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Unauthenticated connectivity checks for the OAuth issuer and public API host; no token or user credential is sent. */
object AuthConnectivity {
    data class Probe(val name: String, val ok: Boolean, val detail: String)

    suspend fun check(http: OkHttpClient, issuerUrl: String = PlanConfig.DISCOVERY_URL, apiUrl: String = PlanConfig.BASE_URL + "models"): List<Probe> = withContext(Dispatchers.IO) {
        val quick = http.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
        listOf(
            probe(quick, tr("OpenAI authentication discovery", "OpenAI 인증 확인", "Descoberta de autenticação OpenAI"), issuerUrl, expectJsonKey = "token_endpoint"),
            probe(quick, tr("OpenAI API reachability", "OpenAI API 연결", "Alcance da API OpenAI"), apiUrl, expectedStatuses = setOf(200, 401, 403)),
        )
    }

    private fun probe(http: OkHttpClient, name: String, url: String, expectJsonKey: String? = null, expectedStatuses: Set<Int> = setOf(200)): Probe {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        return try {
            http.newCall(request).execute().use { r ->
                val body = r.body?.string().orEmpty()
                val jsonOk = expectJsonKey == null || runCatching {
                    com.nexusai.auth.AuthConnectivityJson.hasKey(body, expectJsonKey)
                }.getOrDefault(false)
                val ok = r.code in expectedStatuses && jsonOk
                Probe(name, ok, "HTTP ${r.code}" + if (jsonOk) "" else ", unexpected body")
            }
        } catch (e: IOException) {
            val f = AuthDiagnostics.classify(e)
            Probe(name, false, "${f.kind}: ${f.reason}")
        } catch (e: IllegalArgumentException) {
            Probe(name, false, "invalid URL: ${e.javaClass.simpleName}")
        }
    }

    fun format(probes: List<Probe>): String = probes.joinToString("\n") { (if (it.ok) "OK · " else "FAIL · ") + it.name + " — " + it.detail }
}

private object AuthConnectivityJson {
    private val json = Json { ignoreUnknownKeys = true }
    fun hasKey(body: String, key: String): Boolean = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        (root[key] as? JsonPrimitive)?.contentOrNull?.isNotBlank() == true
    }.getOrDefault(false)
}

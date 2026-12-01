package com.nexusai.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class VertexAiAuthTest {
    @Test
    fun endpointUsesOfficialRegionalOpenAiCompatibilityPath() {
        assertEquals(
            "https://us-central1-aiplatform.googleapis.com/v1beta1/projects/demo-project/locations/us-central1/endpoints/openapi/",
            VertexAiAuth.openAiBaseUrl("demo-project", "us-central1"),
        )
    }

    @Test
    fun serviceAccountParserRequiresOfficialJsonFields() {
        val parsed = VertexAiAuth.parseServiceAccount("""{"client_email":"svc@demo.iam.gserviceaccount.com","private_key":"-----BEGIN PRIVATE KEY-----\nabc\n-----END PRIVATE KEY-----\n","project_id":"demo-project"}""")
        assertEquals("svc@demo.iam.gserviceaccount.com", parsed.clientEmail)
        assertEquals("demo-project", parsed.projectId)
    }

    @Test(expected = AuthException::class)
    fun invalidServiceAccountJsonIsAnAuthFailure() {
        VertexAiAuth.parseServiceAccount("{}")
    }

    @Test
    fun cachedTokensRoundTripWithoutPrintingThem() {
        val encoded = VertexAiAuth.encodeCache(VertexAiAuth.CachedToken("secret-token", 1234))
        val decoded = VertexAiAuth.decodeCache(encoded)
        assertEquals(1234L, decoded?.expiresAt)
        assertTrue(encoded.contains("secret-token"))
        assertTrue(!decoded.toString().contains("secret-token"))
        assertNull(VertexAiAuth.decodeCache("not-json"))
    }
    @Test
    fun serviceAccountJwtIsSignedAndExchangedAsJwtBearer() {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048)
        val pair = gen.generateKeyPair()
        val privateKey = buildString {
            append("-----BEGIN PRIVATE KEY-----\n")
            append(Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(pair.private.encoded))
            append("\n-----END PRIVATE KEY-----\n")
        }
        val serviceJson = """{"client_email":"svc@demo.iam.gserviceaccount.com","private_key":${kotlinx.serialization.json.JsonPrimitive(privateKey).toString()},"project_id":"demo-project"}"""
        okhttp3.mockwebserver.MockWebServer().use { server ->
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"access_token":"ya29.test","expires_in":3600,"token_type":"Bearer"}"""))
            val cached = kotlinx.coroutines.runBlocking { VertexAiAuth.accessToken(OkHttpClient(), serviceJson, tokenUrl = server.url("/token").toString()) }
            assertEquals("ya29.test", cached.accessToken)
            val form = server.takeRequest().body.readUtf8()
            assertTrue(form.contains("grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer"))
            val assertion = java.net.URLDecoder.decode(form.substringAfter("assertion=").substringBefore("&"), Charsets.UTF_8)
            val parts = assertion.split('.')
            assertEquals(3, parts.size)
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(pair.public)
            verifier.update((parts[0] + "." + parts[1]).toByteArray(Charsets.US_ASCII))
            assertTrue(verifier.verify(Base64.getUrlDecoder().decode(parts[2])))
        }
    }

}

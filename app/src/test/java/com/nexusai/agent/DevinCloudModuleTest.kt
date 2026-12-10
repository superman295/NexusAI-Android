package com.nexusai.agent

import com.nexusai.cloud.DevinCloudClient
import com.nexusai.risk.RiskCategory
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevinCloudModuleTest {
    private val context = object : ToolContext {
        override val screen = null
        override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult("", null, null, null)
    }

    private class Harness(server: MockWebServer) {
        val secrets = mutableMapOf(
            DevinCloudClient.SECRET_ORG_ID to "org-test",
            DevinCloudClient.SECRET_API_TOKEN to "cog_test_token_value",
        )
        val gate = FakeUserGate()
        val module = DevinCloudModule(
            client = DevinCloudClient(
                http = OkHttpClient(),
                tokenProvider = { secrets[DevinCloudClient.SECRET_API_TOKEN] },
                orgProvider = { secrets[DevinCloudClient.SECRET_ORG_ID] },
                baseUrl = server.url("/").toString().trimEnd('/'),
            ),
            readSecret = { secrets[it] },
            writeSecret = { key, value -> if (value == null) secrets.remove(key) else secrets[key] = value },
            gate = gate,
        )
    }


    @Test
    fun reposReturnsExactIdentifiersForSessionCreation() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"items":[{"repo_full_name":"owner/repo","repo_path":"owner/repo","repo_name":"repo","git_connection_host":"github.com","repo_description":"Main","repo_language":"Kotlin","provider_repository_id":"1","git_connection_id":"gc","last_updated_at":1,"indexing_status":null}],"has_next_page":false}"""))
            val h = Harness(server)
            val result = h.module.run("devin_cloud_repos", buildJsonObject {
                put("limit", 5)
                put("filter_name", "repo")
            }, context)
            assertTrue(result.output.contains("owner/repo"))
            assertTrue(result.output.contains("use exact full names"))
            assertEquals("/v3/organizations/org-test/repositories?first=5&load_indexing_status=false&filter_name=repo", server.takeRequest().path)
        }
    }

    @Test
    fun createRequiresSendConfirmationAndReturnsRealSession() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"session_id":"devin-abc","url":"https://app.devin.ai/sessions/devin-abc","status":"new","tags":[],"org_id":"org-test","created_at":1,"updated_at":1,"acus_consumed":0,"pull_requests":[]}"""))
            val h = Harness(server)
            val result = h.module.run("devin_cloud_create", buildJsonObject {
                put("prompt", "Inspect owner/repo and report findings")
                put("repos", "owner/repo")
                put("max_acu_limit", 2)
            }, context)
            assertFalse(result.output.startsWith("ERROR"))
            assertTrue(result.output.contains("devin-abc"))
            assertEquals(RiskCategory.SEND, h.gate.confirms.single().first)
            assertTrue(h.gate.confirms.single().second.contains("leave this device"))
            val body = server.takeRequest().body.readUtf8()
            assertTrue(body.contains("nexus-android"))
        }
    }

    @Test
    fun declinedCreateDoesNotCallCloudApi() = runTest {
        MockWebServer().use { server ->
            val h = Harness(server)
            h.gate.confirmResult = false
            val result = h.module.run("devin_cloud_create", buildJsonObject { put("prompt", "do work") }, context)
            assertEquals("DECLINED by user", result.output)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun terminateRequiresDeleteConfirmation() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}"))
            val h = Harness(server)
            val result = h.module.run("devin_cloud_terminate", buildJsonObject {
                put("session_id", "abc")
                put("archive", true)
            }, context)
            assertTrue(result.output.contains("Termination request accepted"))
            assertEquals(RiskCategory.DELETE, h.gate.confirms.single().first)
            val req = server.takeRequest()
            assertEquals("DELETE", req.method)
            assertEquals("/v3/organizations/org-test/sessions/devin-abc?archive=true", req.path)
        }
    }

    @Test
    fun disconnectClearsBothEncryptedValuesWithoutExposingToken() = runTest {
        MockWebServer().use { server ->
            val h = Harness(server)
            val result = h.module.run("devin_cloud_disconnect", buildJsonObject {}, context)
            assertTrue(result.output.contains("disconnected locally"))
            assertFalse(h.secrets.containsKey(DevinCloudClient.SECRET_ORG_ID))
            assertFalse(h.secrets.containsKey(DevinCloudClient.SECRET_API_TOKEN))
            assertEquals(RiskCategory.SECURITY, h.gate.confirms.single().first)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun statusNeverPrintsTokenValue() = runTest {
        MockWebServer().use { server ->
            val h = Harness(server)
            val result = h.module.run("devin_cloud_status", buildJsonObject {}, context)
            assertTrue(result.output.contains("saved encrypted"))
            assertFalse(result.output.contains("cog_test_token_value"))
        }
    }
}

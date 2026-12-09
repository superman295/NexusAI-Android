package com.nexusai.runtime

import com.nexusai.cloud.DevinCloudClient
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DevinCloudRuntimeTest {
    private fun runtime(server: MockWebServer, configured: Boolean = true): DevinCloudRuntime {
        val client = DevinCloudClient(
            http = OkHttpClient(),
            tokenProvider = { "cog_test_token_value" },
            orgProvider = { "org-test" },
            baseUrl = server.url("/").toString().trimEnd('/'),
        )
        return DevinCloudRuntime(client, configured = { configured })
    }

    @Test
    fun capabilitiesAreHonestAboutNotBeingShellOrFileTransfer() = runTest {
        MockWebServer().use { server ->
            val caps = runtime(server).capabilities()
            assertEquals("devin-cloud", caps.id)
            assertEquals(RuntimeType.CLOUD_AGENT, caps.type)
            assertFalse(caps.canShell)
            assertFalse(caps.canTransferFiles)
            assertTrue(caps.canPersistAfterPhoneSleeps)
            assertTrue(caps.limitations.contains("No arbitrary shell"))
        }
    }

    @Test
    fun processListingUsesRealSessions() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"items":[{"session_id":"devin-abc","url":"https://app.devin.ai/sessions/devin-abc","status":"running","status_detail":"working","title":"Fix repo","created_at":1,"updated_at":2,"acus_consumed":0.5,"org_id":"org-test","tags":[],"pull_requests":[]}]}"""))
            val output = runtime(server).listProcesses()
            assertTrue(output.contains("process=devin-abc"))
            assertTrue(output.contains("running=true"))
            assertEquals("/v3/organizations/org-test/sessions?first=20", server.takeRequest().path)
        }
    }

    @Test
    fun cancellationTerminatesSessionAfterCallerConfirmation() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}"))
            val output = runtime(server).cancelProcess("devin-abc")
            assertTrue(output.contains("termination request accepted"))
            val req = server.takeRequest()
            assertEquals("DELETE", req.method)
            assertEquals("/v3/organizations/org-test/sessions/devin-abc", req.path)
        }
    }

    @Test
    fun processLogsReadMessagesRatherThanPretendingShellLogs() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"items":[{"event_id":"e1","source":"devin","message":"work finished","created_at":1}],"has_next_page":false}"""))
            val output = runtime(server).processLogs("devin-abc", 10)
            assertTrue(output.contains("work finished"))
            assertEquals("/v3/organizations/org-test/sessions/devin-abc/messages?first=10", server.takeRequest().path)
        }
    }
}

package com.nexusai.cloud

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DevinCloudClientTest {
    private fun client(server: MockWebServer, token: String = "cog_test", org: String = "org-test") = DevinCloudClient(
        http = OkHttpClient(),
        tokenProvider = { token },
        orgProvider = { org },
        baseUrl = server.url("/").toString().trimEnd('/'),
    )

    @Test
    fun createSessionUsesOfficialV3PathAndParsesResponse() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("""
                {"session_id":"devin-abc123","url":"https://app.devin.ai/sessions/devin-abc123","status":"running","status_detail":"working","title":"Fix tests","created_at":10,"updated_at":11,"acus_consumed":0.25,"org_id":"org-test","tags":["nexus"],"pull_requests":[{"pr_url":"https://github.com/o/r/pull/1","pr_state":"open"}]}
            """.trimIndent()))
            val session = client(server).createSession(
                prompt = "Inspect the repository",
                title = "Fix tests",
                repos = listOf("owner/repo"),
                tags = listOf("nexus"),
                maxAcuLimit = 2,
                devinMode = "normal",
                memoryEnabled = false,
                resumable = false,
            )
            assertEquals("devin-abc123", session.sessionId)
            assertEquals("running", session.status)
            assertEquals("working", session.statusDetail)
            assertEquals("https://github.com/o/r/pull/1" to "open", session.pullRequests.single())

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/v3/organizations/org-test/sessions", request.path)
            assertEquals("Bearer cog_test", request.getHeader("Authorization"))
            val body = request.body.readUtf8()
            assertTrue(body.contains("\"prompt\":\"Inspect the repository\""))
            assertTrue(body.contains("\"repos\":[\"owner/repo\"]"))
            assertTrue(body.contains("\"devin_mode\":\"normal\""))
            assertTrue(body.contains("\"memory_enabled\":false"))
            assertTrue(body.contains("\"resumable\":false"))
        }
    }


    @Test
    fun listRepositoriesUsesOfficialEndpointAndParsesFullNames() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""
                {"items":[{"repo_full_name":"owner/repo","repo_path":"owner/repo","repo_name":"repo","git_connection_host":"github.com","repo_description":"Main project","repo_language":"Kotlin","provider_repository_id":"1","git_connection_id":"gc","last_updated_at":1,"indexing_status":null}],"has_next_page":false}
            """.trimIndent()))
            val repos = client(server).listRepositories(limit = 20, filterName = "my repo")
            assertEquals("owner/repo", repos.single().fullName)
            assertEquals("Kotlin", repos.single().language)
            assertEquals("/v3/organizations/org-test/repositories?first=20&load_indexing_status=false&filter_name=my+repo", server.takeRequest().path)
        }
    }

    @Test
    fun listMessagesNormalizesSessionAndParsesCursorPage() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""
                {"items":[{"event_id":"e1","source":"devin","message":"Done","created_at":123,"username":"devin"}],"end_cursor":"next_1","has_next_page":true,"total":2}
            """.trimIndent()))
            val page = client(server).listMessages("abc123", limit = 25, after = "cursor+1==")
            assertEquals("e1", page.items.single().eventId)
            assertEquals("devin", page.items.single().source)
            assertTrue(page.hasNextPage)
            assertEquals("next_1", page.endCursor)
            assertEquals("/v3/organizations/org-test/sessions/devin-abc123/messages?first=25&after=cursor%2B1%3D%3D", server.takeRequest().path)
        }
    }

    @Test
    fun sendAndTerminateUseMessageAndDeleteEndpoints() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{}"))
            server.enqueue(MockResponse().setBody("{}"))
            client(server).sendMessage("devin-abc123", "continue")
            client(server).terminateSession("devin-abc123", archive = true)
            val send = server.takeRequest()
            assertEquals("POST", send.method)
            assertEquals("/v3/organizations/org-test/sessions/devin-abc123/messages", send.path)
            assertTrue(send.body.readUtf8().contains("continue"))
            val delete = server.takeRequest()
            assertEquals("DELETE", delete.method)
            assertEquals("/v3/organizations/org-test/sessions/devin-abc123?archive=true", delete.path)
        }
    }

    @Test
    fun probeSeparatesCredentialValidationFromOrgReadPermission() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"principal_type":"service_user","service_user_id":"su1","service_user_name":"svc","org_id":"org-test"}"""))
            server.enqueue(MockResponse().setResponseCode(403).setBody("""{"detail":"missing ViewOrgSessions"}"""))
            val probe = client(server).probe()
            assertEquals("service_user", probe.self.principalType)
            assertEquals("svc", probe.self.name)
            assertFalse(probe.orgReadOk)
            assertTrue(probe.orgReadError.contains("missing ViewOrgSessions"))
            assertEquals("org-test", server.takeRequest().getHeader("x-cog-org-id"))
        }
    }

    @Test
    fun validationRejectsInvalidInputBeforeNetwork() = runTest {
        MockWebServer().use { server ->
            val c = client(server)
            try {
                c.getSession("not a session")
                fail("invalid session id accepted")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("devin-"))
            }
            try {
                c.createSession("x".repeat(DevinCloudClient.MAX_PROMPT_CHARS + 1))
                fail("oversized prompt accepted")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().contains("at most"))
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun httpErrorIsRedactedAndCapped() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"detail":"bad token cog_test_secret_long"}"""))
            try {
                client(server, token = "cog_test_secret_long").self()
                fail("401 accepted")
            } catch (e: DevinCloudApiException) {
                assertEquals(401, e.status)
                assertTrue(e.message.orEmpty().contains("HTTP 401"))
                assertFalse(e.message.orEmpty().contains("cog_test_secret_long"))
            }
        }
    }
}

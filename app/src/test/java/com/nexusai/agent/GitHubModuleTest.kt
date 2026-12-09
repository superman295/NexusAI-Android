package com.nexusai.agent

import com.nexusai.github.GitHubClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GitHubModuleTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun omittedBranchUsesRepositoryDefaultBranch() = runTest {
        val server = MockWebServer()
        var masterResolved = false
        var mainResolved = false
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when {
                    request.path == "/repos/o/r" && request.method == "GET" ->
                        MockResponse().setBody("""{"full_name":"o/r","default_branch":"master","private":false,"html_url":"https://example.test/o/r"}""")
                    request.path == "/repos/o/r/git/ref/heads/master" && request.method == "GET" -> {
                        masterResolved = true
                        MockResponse().setBody("""{"object":{"sha":"base123"}}""")
                    }
                    request.path == "/repos/o/r/git/ref/heads/main" && request.method == "GET" -> {
                        mainResolved = true
                        MockResponse().setResponseCode(404)
                    }
                    request.path == "/repos/o/r/git/ref/heads/feature" && request.method == "GET" -> MockResponse().setResponseCode(404).setBody("not found")
                    request.path == "/repos/o/r/git/refs" && request.method == "POST" -> MockResponse().setBody("""{"ref":"refs/heads/feature"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gate = FakeUserGate()
            val module = GitHubModule(
                GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString()),
                tmp.newFolder("artifacts"),
                gate,
            )
            val result = module.run("github_create_branch", buildJsonObject {
                put("owner", "o")
                put("repo", "r")
                put("branch", "feature")
            }, object : ToolContext {
                override val screen = null
                override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
            })
            assertFalse(result.output, result.output.startsWith("ERROR"))
            assertTrue(masterResolved)
            assertTrue(!mainResolved)
            assertTrue(gate.confirms.any { it.second.contains("from: master") })
        } finally {
            server.shutdown()
        }
    }
}

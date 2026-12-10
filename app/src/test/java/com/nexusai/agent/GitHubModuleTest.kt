package com.nexusai.agent

import com.nexusai.github.GitHubClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import com.nexusai.risk.RiskCategory
import java.time.Instant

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

    @Test
    fun declinedAtomicDeletionUsesDeleteConfirmationAndSendsNoRequest() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setResponseCode(500)
        }
        server.start()
        try {
            val gate = FakeUserGate().apply { confirmResult = false }
            val module = GitHubModule(
                GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString()),
                tmp.newFolder("artifacts-delete"),
                gate,
            )
            val deletePaths = (1..31).map { "docs/old$it.md" }
            val result = module.run("github_commit_files", buildJsonObject {
                put("owner", "o")
                put("repo", "r")
                put("branch", "work")
                put("message", "remove old docs")
                put("delete_paths", buildJsonArray { deletePaths.forEach { add(JsonPrimitive(it)) } })
            }, object : ToolContext {
                override val screen = null
                override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
            })
            assertTrue(result.output.startsWith("DECLINED"))
            assertEquals(0, server.requestCount)
            assertEquals(RiskCategory.DELETE, gate.confirms.single().first)
            assertTrue(gate.confirms.single().second.contains("docs/old31.md"))
        } finally {
            server.shutdown()
        }
    }


    @Test
    fun declinedPullRequestUpdateUsesSendConfirmationAndSendsNoRequest() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setResponseCode(500)
        }
        server.start()
        try {
            val gate = FakeUserGate().apply { confirmResult = false }
            val module = GitHubModule(
                GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString()),
                tmp.newFolder("artifacts-pr"),
                gate,
            )
            val result = module.run("github_pr", buildJsonObject {
                put("owner", "o")
                put("repo", "r")
                put("action", "update")
                put("number", 7)
                put("title", "new title")
            }, object : ToolContext {
                override val screen = null
                override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
            })
            assertTrue(result.output.startsWith("DECLINED"))
            assertEquals(0, server.requestCount)
            assertEquals(RiskCategory.SEND, gate.confirms.single().first)
            assertTrue(gate.confirms.single().second.contains("PR: #7"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun actionsRunWaitsForCompletionAndReturnsJobsAndArtifacts() = runTest {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val created = Instant.now().toString()
                return when {
                    request.path == "/repos/o/r" && request.method == "GET" ->
                        MockResponse().setBody("""{"full_name":"o/r","default_branch":"master","private":false,"html_url":"https://example.test/o/r"}""")
                    request.path == "/repos/o/r/actions/workflows/ci.yml/dispatches" && request.method == "POST" ->
                        MockResponse().setResponseCode(204)
                    request.path == "/repos/o/r/actions/workflows/ci.yml/runs?per_page=10&branch=master" && request.method == "GET" ->
                        MockResponse().setBody("""{"workflow_runs":[{"id":41,"name":"CI","status":"queued","conclusion":null,"head_branch":"master","html_url":"https://example.test/run/41","created_at":"$created","event":"push"},{"id":42,"name":"CI","status":"queued","conclusion":null,"head_branch":"master","html_url":"https://example.test/run/42","created_at":"$created","event":"workflow_dispatch"}]}""")
                    request.path == "/repos/o/r/actions/runs/42" && request.method == "GET" ->
                        MockResponse().setBody("""{"id":42,"name":"CI","status":"completed","conclusion":"success","head_branch":"master","html_url":"https://example.test/run/42","created_at":"$created"}""")
                    request.path == "/repos/o/r/actions/runs/42/jobs" && request.method == "GET" ->
                        MockResponse().setBody("""{"jobs":[{"id":77,"name":"build","status":"completed","conclusion":"success"}]}""")
                    request.path == "/repos/o/r/actions/runs/42/artifacts" && request.method == "GET" ->
                        MockResponse().setBody("""{"artifacts":[{"id":9,"name":"apk","size_in_bytes":123,"expired":false}]}""")
                    else -> MockResponse().setResponseCode(404).setBody("unexpected " + request.method + " " + request.path)
                }
            }
        }
        server.start()
        try {
            val gate = FakeUserGate()
            val module = GitHubModule(
                GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString()),
                tmp.newFolder("artifacts-run"),
                gate,
            )
            val result = module.run("github_actions_run", buildJsonObject {
                put("owner", "o")
                put("repo", "r")
                put("workflow_file", "ci.yml")
                put("wait_seconds", 30)
            }, object : ToolContext {
                override val screen = null
                override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
            })
            assertFalse(result.output, result.output.startsWith("ERROR"))
            assertTrue(result.output, result.output.contains("run=42"))
            assertTrue(result.output, result.output.contains("conclusion=success"))
            assertTrue(result.output, result.output.contains("job=77"))
            assertTrue(result.output, result.output.contains("artifact=9"))
            assertTrue(gate.confirms.single().second.contains("consumes GitHub Actions runner time"))
        } finally {
            server.shutdown()
        }
    }


}

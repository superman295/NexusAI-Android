package com.phoneuse.github

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class GitHubClientTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun githubApiReposFilesWorkflowsAndArtifacts() = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer ghp_test_token") {
                    return MockResponse().setResponseCode(401).setBody("""{"message":"Bad credentials"}""")
                }
                return when {
                    request.path?.startsWith("/user/repos") == true && request.method == "GET" ->
                        MockResponse().setBody("""[{"full_name":"superman295/OpenPhoneUse-Advanced","description":"AI agent","default_branch":"main","private":false,"html_url":"https://github.com/superman295/OpenPhoneUse-Advanced"}]""")
                    request.path?.startsWith("/repos/superman295/app/contents/README.md") == true && request.method == "GET" -> {
                        val b64 = Base64.getEncoder().encodeToString("hello world".toByteArray())
                        MockResponse().setBody("""{"sha":"abc123","content":"$b64"}""")
                    }
                    request.path?.startsWith("/repos/superman295/app/contents/README.md") == true && request.method == "PUT" ->
                        MockResponse().setBody("""{"commit":{"sha":"def4567890"}}""")
                    request.path?.startsWith("/repos/superman295/app/actions/runs?") == true ->
                        MockResponse().setBody("""{"workflow_runs":[{"id":99,"name":"CI","status":"completed","conclusion":"success","head_branch":"main","html_url":"https://github.com/superman295/app/actions/runs/99"}]}""")
                    request.path == "/repos/superman295/app/actions/workflows/ci.yml/dispatches" && request.method == "POST" ->
                        MockResponse().setResponseCode(204)
                    request.path == "/repos/superman295/app/actions/jobs/55/logs" ->
                        MockResponse().setBody("BUILD SUCCESSFUL in 12s")
                    request.path == "/repos/superman295/app/actions/artifacts/77/zip" ->
                        MockResponse().setBody("PK\u0003\u0004fakezip")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val gh = GitHubClient(OkHttpClient(), tokenProvider = { "ghp_test_token" }, baseUrl = server.url("").toString())
            val repos = gh.listRepos()
            assertEquals(1, repos.size)
            assertEquals("superman295/OpenPhoneUse-Advanced", repos[0].fullName)

            val (sha, text) = gh.getFile("superman295", "app", "README.md")
            assertEquals("abc123", sha)
            assertEquals("hello world", text)

            val committed = gh.putFile("superman295", "app", "README.md", "updated", "docs: update", "main", sha)
            assertTrue(committed.contains("def4567890"))

            val runs = gh.listWorkflowRuns("superman295", "app")
            assertEquals(1, runs.size)
            assertEquals("success", runs[0].conclusion)

            val trig = gh.triggerWorkflow("superman295", "app", "ci.yml", "main")
            assertTrue(trig.contains("ci.yml"))

            val logs = gh.getJobLogs("superman295", "app", 55L)
            assertTrue(logs.contains("BUILD SUCCESSFUL"))

            val dest = File(tmp.root, "apk.zip")
            val dl = gh.downloadArtifact("superman295", "app", 77L, dest)
            assertTrue(dl.contains("Downloaded artifact 77"))
            assertTrue(dest.isFile && dest.length() > 0)
        } finally {
            server.shutdown()
        }
    }
}

package com.nexusai.runtime

import com.nexusai.github.GitHubClient
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UniversalRuntimeCenterTest {
    private class FakeRuntime(private val caps: RuntimeCapabilities) : UniversalRuntime {
        override suspend fun capabilities() = caps
        override suspend fun execute(request: RuntimeExecutionRequest) = RuntimeExecutionResult(caps.id, request.command, 0, "ok", "", "fake")
        override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long) = RuntimeExecutionResult(caps.id, "transfer", 0, "ok", "", "fake")
    }

    private fun caps(id: String, type: RuntimeType, available: Boolean = true) = RuntimeCapabilities(
        id, type, id, available, verified = true, canShell = available, canTransferFiles = true, canCancel = true,
        canPersistAfterPhoneSleeps = type == RuntimeType.SSH_REMOTE, resourceClass = "test", limitations = "",
    )

    @Test
    fun heavyWorkPrefersConfiguredRemoteRuntime() = runTest {
        val termux = FakeRuntime(caps("termux", RuntimeType.TERMUX_LOCAL))
        val remote = FakeRuntime(caps("ssh:1", RuntimeType.SSH_REMOTE))
        val center = UniversalRuntimeCenter(listOf(AndroidLocalRuntime(), termux, remote))
        val selected = center.select(RuntimeExecutionRequest("make", heavy = true))
        assertEquals("ssh:1", selected?.second?.id)
    }

    @Test
    fun normalWorkPrefersLocalTermux() = runTest {
        val termux = FakeRuntime(caps("termux", RuntimeType.TERMUX_LOCAL))
        val remote = FakeRuntime(caps("ssh:1", RuntimeType.SSH_REMOTE))
        val center = UniversalRuntimeCenter(listOf(termux, remote))
        assertEquals("termux", center.select(RuntimeExecutionRequest("ls"))?.second?.id)
    }


    @Test
    fun explicitGitHubActionsRuntimeUsesOfficialWorkflowOperations() = runTest {
        val server = MockWebServer()
        var dispatchBody = ""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/repos/o/r" && request.method == "GET" ->
                    MockResponse().setBody("""{"full_name":"o/r","default_branch":"master","private":false,"html_url":"https://example.test/o/r"}""")
                request.path?.startsWith("/repos/o/r/actions/workflows") == true && request.method == "GET" ->
                    MockResponse().setBody("""{"workflows":[{"id":1,"name":"CI","path":".github/workflows/ci.yml","state":"active","html_url":"https://example.test/ci"}]}""")
                request.path == "/repos/o/r/actions/workflows/ci.yml/dispatches" && request.method == "POST" -> {
                    dispatchBody = request.body.readUtf8()
                    MockResponse().setResponseCode(204)
                }
                request.path == "/repos/o/r/actions/runs/44/cancel" && request.method == "POST" -> MockResponse().setResponseCode(202)
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        try {
            val runtime = GitHubActionsRuntime(GitHubClient(OkHttpClient(), tokenProvider = { "token" }, baseUrl = server.url("").toString()), hasToken = { true })
            assertFalse(runtime.capabilities().canShell)
            assertTrue(runtime.capabilities().canCancel)
            val center = UniversalRuntimeCenter(listOf(AndroidLocalRuntime(), runtime))
            val selected = center.select(RuntimeExecutionRequest("workflows o/r", runtimeId = "github-actions"))
            assertEquals("github-actions", selected?.second?.id)
            val listed = runtime.execute(RuntimeExecutionRequest("workflows o/r"))
            assertTrue(listed.success)
            assertTrue(listed.stdout.contains("ci.yml"))
            val triggered = runtime.execute(RuntimeExecutionRequest("trigger o/r ci.yml dev {\"platform\":\"android\"}"))
            assertTrue(triggered.success)
            assertTrue(triggered.stdout.contains("ci.yml"))
            assertTrue(dispatchBody.contains("\"platform\":\"android\""))
            val defaultTriggered = runtime.execute(RuntimeExecutionRequest("trigger o/r ci.yml"))
            assertTrue(defaultTriggered.success)
            assertTrue(dispatchBody.contains("\"ref\":\"master\""))
            val spacedInputs = runtime.execute(RuntimeExecutionRequest("trigger o/r ci.yml { \"message\":\"a  b\" }"))
            assertTrue(spacedInputs.success)
            assertTrue(dispatchBody.contains("\"ref\":\"master\""))
            assertTrue(dispatchBody.contains("\"message\":\"a  b\""))
            val cancelled = runtime.execute(RuntimeExecutionRequest("cancel o/r 44"))
            assertTrue(cancelled.success)
            assertTrue(cancelled.stdout.contains("44"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun githubActionsParserRejectsArbitraryShell() = runTest {
        assertNull(parseGitHubActionsCommand("rm -rf /"))
        val parsed = parseGitHubActionsCommand("trigger owner/repo ci.yml release")!!
        assertEquals("trigger", parsed.operation)
        assertEquals("owner/repo", parsed.repo)
        assertEquals("ci.yml", parsed.argument)
        assertEquals("release", parsed.ref)
        val withInputs = parseGitHubActionsCommand("trigger owner/repo ci.yml release {\"platform\":\"android\"}")!!
        assertEquals("{\"platform\":\"android\"}", withInputs.inputsJson)
        val spaced = parseGitHubActionsCommand("trigger owner/repo ci.yml release { \"message\":\"a  b\" }")!!
        assertEquals("release", spaced.ref)
        assertEquals("{ \"message\":\"a  b\" }", spaced.inputsJson)
        val omittedRef = parseGitHubActionsCommand("trigger owner/repo ci.yml {\"message\":\"a  b\"}")!!
        assertEquals("", omittedRef.ref)
        assertEquals("{\"message\":\"a  b\"}", omittedRef.inputsJson)
        val quoted = parseGitHubActionsCommand("trigger owner/repo ci.yml release '{ \"message\":\"a  b\" }'")!!
        assertEquals("{ \"message\":\"a  b\" }", quoted.inputsJson)
    }

    @Test
    fun unavailableRuntimesAreNotSelected() = runTest {
        val center = UniversalRuntimeCenter(listOf(AndroidLocalRuntime(), FakeRuntime(caps("termux", RuntimeType.TERMUX_LOCAL, available = false))))
        assertNull(center.select(RuntimeExecutionRequest("ls")))
    }
}

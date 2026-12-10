package com.nexusai.runtime

import com.nexusai.github.GitHubClient
import com.nexusai.remote.RemoteServerProfile
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandResult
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
import java.time.Instant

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
    fun dockerRuntimeIsNeverAutoSelectedButExplicitIdWorks() = runTest {
        val docker = FakeRuntime(caps("docker:srv1", RuntimeType.CONTAINER).copy(canShell = false, canTransferFiles = false))
        val termux = FakeRuntime(caps("termux", RuntimeType.TERMUX_LOCAL))
        val center = UniversalRuntimeCenter(listOf(termux, docker))
        assertEquals("termux", center.select(RuntimeExecutionRequest("echo hi"))?.second?.id)
        assertEquals("docker:srv1", center.select(RuntimeExecutionRequest("status", runtimeId = "docker:srv1"))?.second?.id)
    }

    @Test
    fun explicitGitHubActionsRuntimeUsesOfficialWorkflowOperations() = runTest {
        val server = MockWebServer()
        var dispatchBody = ""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.path == "/repos/o/r" && request.method == "GET" ->
                    MockResponse().setBody("""{"full_name":"o/r","default_branch":"master","private":false,"html_url":"https://example.test/o/r"}""")
                (request.path == "/repos/o/r/actions/workflows" || request.path?.startsWith("/repos/o/r/actions/workflows?") == true) && request.method == "GET" ->
                    MockResponse().setBody("""{"workflows":[{"id":1,"name":"CI","path":".github/workflows/ci.yml","state":"active","html_url":"https://example.test/ci"}]}""")
                request.path == "/repos/o/r/actions/workflows/ci.yml/runs?per_page=10&branch=master" && request.method == "GET" ->
                    MockResponse().setBody("""{"workflow_runs":[{"id":42,"name":"CI","status":"queued","conclusion":null,"head_branch":"master","html_url":"https://example.test/run/42","created_at":"${Instant.now()}","event":"workflow_dispatch"}]}""")
                request.path == "/repos/o/r/actions/runs/42" && request.method == "GET" ->
                    MockResponse().setBody("""{"id":42,"name":"CI","status":"completed","conclusion":"success","head_branch":"master","html_url":"https://example.test/run/42","created_at":"${Instant.now()}"}""")
                request.path == "/repos/o/r/actions/runs/42/jobs" && request.method == "GET" ->
                    MockResponse().setBody("""{"jobs":[{"id":77,"name":"build","status":"completed","conclusion":"success"}]}""")
                request.path == "/repos/o/r/actions/runs/42/artifacts" && request.method == "GET" ->
                    MockResponse().setBody("""{"artifacts":[{"id":9,"name":"apk","size_in_bytes":123,"expired":false}]}""")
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
            val runObserved = runtime.execute(RuntimeExecutionRequest("run o/r ci.yml wait=30"))
            assertTrue(runObserved.success)
            assertTrue(runObserved.stdout.contains("run=42"))
            assertTrue(runObserved.stdout.contains("artifact=9"))
            val waited = runtime.execute(RuntimeExecutionRequest("wait o/r 42 30"))
            assertTrue(waited.success)
            assertTrue(waited.stdout.contains("run=42"))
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
        val coordinated = parseGitHubActionsCommand("run owner/repo ci.yml release { \"message\":\"a  b\" } wait=120")!!
        assertEquals("run", coordinated.operation)
        assertEquals("release", coordinated.ref)
        assertEquals("{ \"message\":\"a  b\" }", coordinated.inputsJson)
        assertEquals(120, coordinated.waitSeconds)
        val waitOnly = parseGitHubActionsCommand("run owner/repo ci.yml wait=45")!!
        assertEquals("", waitOnly.ref)
        assertEquals("", waitOnly.inputsJson)
        assertEquals(45, waitOnly.waitSeconds)
    }

    @Test
    fun unavailableRuntimesAreNotSelected() = runTest {
        val center = UniversalRuntimeCenter(listOf(AndroidLocalRuntime(), FakeRuntime(caps("termux", RuntimeType.TERMUX_LOCAL, available = false))))
        assertNull(center.select(RuntimeExecutionRequest("ls")))
    }

    @Test
    fun sshProcessMatchingIncludesConfiguredPort() {
        val target = "user@example.com"
        assertTrue(SshTransportProcessMatcher.matches("ssh -p 2222 -o BatchMode=yes 'user@example.com' 'sleep 100'", target, 2222))
        assertTrue(SshTransportProcessMatcher.matches("scp -P 2222 'local.txt' 'user@example.com:remote.txt'", target, 2222))
        assertTrue(SshTransportProcessMatcher.matches("ssh -o BatchMode=yes -p 2222 'user@example.com' 'sleep 100'", target, 2222))
        assertTrue(SshTransportProcessMatcher.matches("scp -o BatchMode=yes -P 2222 'local.txt' 'user@example.com:remote.txt'", target, 2222))
        assertTrue(SshTransportProcessMatcher.matches("ssh -o BatchMode=yes -p 2222 user@example.com tail -f /tmp/log", target, 2222))
        assertTrue(SshTransportProcessMatcher.matches("ssh -o BatchMode=yes -p 2222 user@example.com tail --follow /tmp/log", target, 2222))
        assertFalse(SshTransportProcessMatcher.matches("ssh -p 22 -o BatchMode=yes 'user@example.com' 'sleep 100'", target, 2222))
        assertFalse(SshTransportProcessMatcher.matches("scp -P 22 'local.txt' 'user@example.com:remote.txt'", target, 2222))
        assertFalse(SshTransportProcessMatcher.matches("ssh -o BatchMode=yes 'user@example.com' 'sleep 100'", target, 2222))
        assertFalse(SshTransportProcessMatcher.matches("ssh -o BatchMode=yes 'user@example.com' 'echo -p 2222'", target, 2222))
        assertFalse(SshTransportProcessMatcher.matches("scp -o 'user@example.com' -P 2222 'local.txt' 'other@example.com:remote.txt'", target, 2222))
    }

    @Test
    fun sshRemoteProcessTableParsesRealPsOutput() {
        val parsed = SshRemoteProcessSupport.parseProcessTable("""
              2     0 S      12:00 [kthreadd]
            421     1 Sl     03:14 python3 worker.py --token=abc123456789
           1024   421 R+     00:02 ffmpeg -i input.mp4 output.mp4
        """.trimIndent())
        assertEquals(3, parsed.size)
        assertEquals(421, parsed[1].pid)
        assertEquals(1, parsed[1].ppid)
        assertEquals("03:14", parsed[1].elapsed)
        assertTrue(parsed[2].command.contains("ffmpeg"))
        assertEquals(2, SshRemoteProcessSupport.parseProcessTable("1 0 S 00:01 init\n2 0 S 00:01 kthreadd", limit = 2).size)
    }

    @Test
    fun sshRemoteCancellationRequiresExplicitSafeRemotePid() {
        assertEquals(421, SshRemoteProcessSupport.remotePid("remote:421"))
        assertEquals(null, SshRemoteProcessSupport.remotePid("421"))
        assertEquals(null, SshRemoteProcessSupport.remotePid("remote:1"))
        assertEquals(null, SshRemoteProcessSupport.remotePid("remote:abc"))
        assertEquals(null, SshRemoteProcessSupport.remotePid("p1"))
        assertTrue(SshRemoteProcessSupport.isRemoteId("remote:421"))
        val command = SshRemoteProcessSupport.terminateCommand(421)
        assertTrue(command.contains("stat -c '%u' /proc/421"))
        assertTrue(command.contains("id -u"))
        assertTrue(command.contains("not owned by the authenticated SSH user"))
        assertTrue(command.contains("kill -TERM 421"))
        assertTrue(command.contains("kill -0 421"))
        assertTrue(command.contains("remote:421"))
    }

    @Test
    fun sshRemoteProcessProbeUsesRemoteUserAndBoundedOutput() {
        assertTrue(SshRemoteProcessSupport.LIST_USER_PROCESSES_COMMAND.contains("ps -u"))
        assertTrue(SshRemoteProcessSupport.LIST_USER_PROCESSES_COMMAND.contains("id -u"))
        assertTrue(SshRemoteProcessSupport.LIST_USER_PROCESSES_COMMAND.contains("head -80"))
        assertTrue(SshRemoteProcessSupport.LIST_USER_PROCESSES_COMMAND.contains("/proc/[0-9]*"))
        assertTrue(SshRemoteProcessSupport.LIST_USER_PROCESSES_COMMAND.contains("stat -c"))
        assertTrue(SshRemoteProcessSupport.LIST_USER_PROCESSES_COMMAND.contains("awk"))
        assertTrue(SshRemoteProcessSupport.LIST_USER_PROCESSES_COMMAND.contains("printf '%s %s %s %s %s"))
    }

    @Test
    fun sshProcFallbackRowsUseNormalProcessTable() {
        val parsed = SshRemoteProcessSupport.parseProcessTable("""
            812 1 S - python3 worker.py --token secretvalue
            914 812 R - /bin/sh worker.sh
        """.trimIndent())
        assertEquals(2, parsed.size)
        assertEquals(812, parsed[0].pid)
        assertEquals(1, parsed[0].ppid)
        assertEquals("S", parsed[0].state)
        assertEquals("-", parsed[0].elapsed)
        assertTrue(parsed[0].command.contains("worker.py"))
    }

    @Test
    fun sshRuntimeListsRemoteProcessesThroughSshProbe() = runTest {
        val bridge = TermuxCommandBridge(null, OkHttpClient())
        var transported = ""
        val runtime = SshRuntime(
            RemoteServerProfile(id = "srv1", name = "server", host = "example.com", port = 2222, username = "user"),
            bridge,
        ) { request ->
            transported = request.command
            TermuxCommandResult(
                id = "t1", command = request.command, workingDir = request.workingDir, exitCode = 0,
                stdout = " 421 1 Sl 03:14 python3 worker.py --token supersecretvalue123\n1024 421 R+ 00:02 ffmpeg -i input.mp4 output.mp4\n",
                stderr = "", transport = "fake",
            )
        }
        val output = runtime.listProcesses()
        assertTrue(transported.contains("ps -u"))
        assertTrue(transported.contains("ssh"))
        assertTrue(output.contains("process=remote:421"))
        assertTrue(output.contains("process=remote:1024"))
        assertTrue(output.contains("bounded ps sample"))
        assertTrue(output.contains("--token [REDACTED]"))
        assertFalse(output.contains("supersecretvalue123"))
    }

    @Test
    fun sshRuntimeCancelsOnlyExplicitRemotePidThroughSsh() = runTest {
        val bridge = TermuxCommandBridge(null, OkHttpClient())
        var transported = ""
        val runtime = SshRuntime(
            RemoteServerProfile(id = "srv1", name = "server", host = "example.com", port = 2222, username = "user"),
            bridge,
        ) { request ->
            transported = request.command
            TermuxCommandResult(
                id = "t2", command = request.command, workingDir = request.workingDir, exitCode = 0,
                stdout = "remote:421 terminated or no longer exists after SIGTERM", stderr = "", transport = "fake",
            )
        }
        val result = runtime.cancelProcess("remote:421")
        assertTrue(result.contains("remote:421 terminated"))
        assertTrue(transported.contains("kill -TERM 421"))
        transported = ""
        val invalid = runtime.cancelProcess("remote:abc")
        assertTrue(invalid.contains("invalid remote process id"))
        assertEquals("", transported)
    }

}

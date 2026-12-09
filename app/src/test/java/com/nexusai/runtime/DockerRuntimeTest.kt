package com.nexusai.runtime

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DockerRuntimeTest {
    private fun runtime(
        calls: MutableList<String>,
        exitCode: Int = 0,
        stdout: String = "",
        stderr: String = "",
        transferCalls: MutableList<String>? = null,
        transferExitCode: Int = 0,
    ): DockerRuntime {
        val backend: (suspend (String, String, Boolean, Long) -> RuntimeExecutionResult)? = transferCalls?.let { events ->
            { local, remote, upload, _ ->
                events += (if (upload) "upload" else "download") + ":" + local + "->" + remote
                RuntimeExecutionResult("ssh:srv1", "scp", transferExitCode, "scp-ok", if (transferExitCode == 0) "" else "scp failed", "test-scp")
            }
        }
        return DockerRuntime(
            serverId = "srv1",
            serverLabel = "SSH test",
            sshTransfer = backend,
            remoteExecute = { command, _ ->
                calls += command
                RuntimeExecutionResult("ssh:srv1", command, exitCode, stdout, stderr, "test")
            },
        )
    }

    @Test
    fun capabilitiesAreHonestAboutControlledContainerSurface() = runTest {
        val caps = runtime(mutableListOf(), transferCalls = mutableListOf()).capabilities()
        assertEquals("docker:srv1", caps.id)
        assertEquals(RuntimeType.CONTAINER, caps.type)
        assertFalse(caps.canShell)
        assertTrue(caps.canTransferFiles)
        assertTrue(caps.canCancel)
        assertTrue(caps.limitations.contains("no arbitrary docker CLI flags"))
    }

    @Test
    fun controlledRunQuotesInnerCommandAndAppliesIsolationAndLimits() = runTest {
        val calls = mutableListOf<String>()
        val result = runtime(calls).execute(RuntimeExecutionRequest("run alpine:3.20 mem=512m cpus=1.5 network=none -- echo hello && pwd"))
        assertTrue(result.success)
        val remote = calls.single()
        assertTrue(remote.contains("'docker' 'run' '--rm'"))
        assertTrue(remote.contains("'--cap-drop=ALL'"))
        assertTrue(remote.contains("'--security-opt' 'no-new-privileges'"))
        assertTrue(remote.contains("'--pids-limit=256'"))
        assertTrue(remote.contains("'--label' 'com.nexusai.managed=true'"))
        assertTrue(remote.contains("'--memory' '512m'"))
        assertTrue(remote.contains("'--cpus' '1.5'"))
        assertTrue(remote.contains("'--network' 'none'"))
        assertTrue(remote.endsWith("'alpine:3.20' 'sh' '-lc' 'echo hello && pwd'"))
    }

    @Test
    fun detachedStartRequiresNexusNameAndKeepsContainerManageable() = runTest {
        val calls = mutableListOf<String>()
        val result = runtime(calls).execute(RuntimeExecutionRequest("start nexus-build-1 registry.example.com/team/builder@sha256:abc123 mem=1G cpus=2 -- ./build.sh"))
        assertTrue(result.success)
        assertTrue(calls.single().contains("'-d' '--name' 'nexus-build-1'"))
        assertTrue(calls.single().contains("'registry.example.com/team/builder@sha256:abc123'"))
    }

    @Test
    fun rejectsHostNetworkingVolumesFlagsAndShellishImagesBeforeTouchingSsh() = runTest {
        val calls = mutableListOf<String>()
        val rt = runtime(calls)
        listOf(
            "run alpine network=host -- id",
            "run alpine volume=/tmp -- id",
            "run 'alpine -- id",
            "run alpine --privileged -- id",
            "start root alpine -- id",
        ).forEach { command ->
            val result = rt.execute(RuntimeExecutionRequest(command))
            assertFalse(result.success)
            assertTrue(result.stderr.contains("docker operations") || result.stderr.contains("unsupported docker option") || result.stderr.contains("host networking") || result.stderr.contains("container"))
        }
        assertTrue(calls.isEmpty())
    }

    @Test
    fun processListingParsesContainersAndMarksOnlyNexusNamesManageable() = runTest {
        val rows = "abc123|nexus-job|alpine:3.20|Up 2 minutes|true\ndef456|system-sidecar|nginx:latest|Up 3 hours|\n"
        val output = runtime(mutableListOf(), stdout = rows).listProcesses()
        assertTrue(output.contains("process=container:nexus-job"))
        assertTrue(output.contains("nexus_manageable=yes"))
        assertTrue(output.contains("process=container:system-sidecar"))
        assertTrue(output.contains("nexus_manageable=no"))
    }

    @Test
    fun logsAndStopOnlyUseValidatedNexusContainerNames() = runTest {
        val calls = mutableListOf<String>()
        val rt = runtime(calls, stdout = "line1\nline2\n")
        assertTrue(rt.processLogs("container:nexus-job", tailLines = 50).contains("line1"))
        val logCommand = calls.removeAt(0)
        assertTrue(logCommand.startsWith("managed=$(docker inspect -f"))
        assertTrue(logCommand.contains("com.nexusai.managed"))
        assertTrue(logCommand.endsWith("docker logs --tail 50 'nexus-job'"))
        assertTrue(rt.cancelProcess("container:nexus-job").contains("stop requested"))
        val stopCommand = calls.removeAt(0)
        assertTrue(stopCommand.startsWith("managed=$(docker inspect -f"))
        assertTrue(stopCommand.endsWith("docker stop 'nexus-job'"))
        assertTrue(rt.processLogs("container:system-sidecar").startsWith("ERROR:"))
        assertTrue(rt.cancelProcess("container:system-sidecar").startsWith("ERROR: refusing"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun removeUsesPlainDockerRmOnlyForValidatedStoppedNexusContainer() = runTest {
        val calls = mutableListOf<String>()
        val rt = runtime(calls, stdout = "nexus-job\n")
        assertTrue(rt.execute(RuntimeExecutionRequest("remove nexus-job")).success)
        assertTrue(calls.single().startsWith("managed=$(docker inspect -f"))
        assertTrue(calls.single().endsWith("docker rm 'nexus-job'"))
        calls.clear()
        assertFalse(rt.execute(RuntimeExecutionRequest("remove system-sidecar")).success)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun statusAndImagesUseRealRemoteDockerCli() = runTest {
        val calls = mutableListOf<String>()
        val rt = runtime(calls, stdout = "docker_binary=/usr/bin/docker\n")
        assertTrue(rt.execute(RuntimeExecutionRequest("status")).success)
        assertTrue(calls[0].contains("command -v docker"))
        assertTrue(rt.execute(RuntimeExecutionRequest("images")).success)
        assertTrue(calls[1].contains("docker images"))
    }

    @Test
    fun uploadToContainerUsesScpStagingThenVerifiedDockerCpAndCleanup() = runTest {
        val remoteCalls = mutableListOf<String>()
        val transfers = mutableListOf<String>()
        val result = runtime(remoteCalls, transferCalls = transfers).transfer(
            "/phone/file.txt", "container://nexus-job/tmp/file.txt", upload = true, timeoutMs = 10_000,
        )
        assertTrue(result.success)
        assertEquals(1, transfers.size)
        assertTrue(transfers.single().startsWith("upload:/phone/file.txt->/tmp/nexus-docker-transfer-"))
        val stage = transfers.single().substringAfter("->")
        val remote = remoteCalls.single()
        assertTrue(remote.startsWith("managed=$(docker inspect -f"))
        assertTrue(remote.contains("docker cp '$stage' 'nexus-job:/tmp/file.txt'"))
        assertTrue(remote.contains("rm -rf -- '$stage'"))
    }

    @Test
    fun downloadFromContainerUsesVerifiedDockerCpThenScpAndRemoteCleanup() = runTest {
        val remoteCalls = mutableListOf<String>()
        val transfers = mutableListOf<String>()
        val result = runtime(remoteCalls, transferCalls = transfers).transfer(
            "/phone/download.txt", "container://nexus-job/tmp/output.txt", upload = false, timeoutMs = 10_000,
        )
        assertTrue(result.success)
        assertEquals(2, remoteCalls.size)
        assertTrue(remoteCalls[0].contains("docker cp 'nexus-job:/tmp/output.txt' '/tmp/nexus-docker-transfer-"))
        assertTrue(transfers.single().startsWith("download:/tmp/nexus-docker-transfer-"))
        assertTrue(transfers.single().endsWith("->/phone/download.txt"))
        assertTrue(remoteCalls[1].startsWith("rm -rf -- '/tmp/nexus-docker-transfer-"))
    }

    @Test
    fun failedScpStagingDoesNotTouchDockerAndInvalidUriDoesNotTouchEitherBackend() = runTest {
        val remoteCalls = mutableListOf<String>()
        val transfers = mutableListOf<String>()
        val failing = runtime(remoteCalls, transferCalls = transfers, transferExitCode = 1)
        val result = failing.transfer("/phone/file.txt", "container://nexus-job/tmp/file.txt", upload = true, timeoutMs = 10_000)
        assertFalse(result.success)
        assertTrue(result.stderr.contains("SCP staging"))
        assertEquals(1, remoteCalls.size)
        assertTrue(remoteCalls.single().startsWith("rm -rf --"))
        assertFalse(remoteCalls.single().contains("docker cp"))
        remoteCalls.clear()

        transfers.clear()
        val invalid = runtime(remoteCalls, transferCalls = transfers).transfer(
            "/phone/file.txt", "/tmp/not-a-container-target", upload = true, timeoutMs = 10_000,
        )
        assertFalse(invalid.success)
        assertTrue(invalid.stderr.contains("container://"))
        assertTrue(remoteCalls.isEmpty())
        assertTrue(transfers.isEmpty())
    }
}

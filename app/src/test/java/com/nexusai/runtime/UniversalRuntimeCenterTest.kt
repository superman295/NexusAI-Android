package com.nexusai.runtime

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun unavailableRuntimesAreNotSelected() = runTest {
        val center = UniversalRuntimeCenter(listOf(AndroidLocalRuntime(), FakeRuntime(caps("termux", RuntimeType.TERMUX_LOCAL, available = false))))
        assertNull(center.select(RuntimeExecutionRequest("ls")))
    }
}

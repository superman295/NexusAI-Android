package com.nexusai.agent

import com.nexusai.risk.RiskCategory
import com.nexusai.runtime.RuntimeCapabilities
import com.nexusai.runtime.RuntimeExecutionRequest
import com.nexusai.runtime.RuntimeExecutionResult
import com.nexusai.runtime.RuntimeType
import com.nexusai.runtime.UniversalRuntime
import com.nexusai.runtime.UniversalRuntimeCenter
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeProcessModuleTest {
    private class ProcessRuntime : UniversalRuntime {
        var cancelled = 0
        override suspend fun capabilities() = RuntimeCapabilities(
            id = "termux", type = RuntimeType.TERMUX_LOCAL, label = "Termux test", available = true, verified = true,
            canShell = true, canTransferFiles = true, canCancel = true, canPersistAfterPhoneSleeps = false,
            resourceClass = "test", limitations = "test",
        )
        override suspend fun execute(request: RuntimeExecutionRequest) = RuntimeExecutionResult("termux", request.command, 0, "ok", "", "test")
        override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long) = RuntimeExecutionResult("termux", "transfer", 0, "ok", "", "test")
        override suspend fun listProcesses() = "process=p1 running=true pid=7 exit=- cwd=/data command=sleep 60"
        override suspend fun processLogs(processId: String, tailLines: Int) = "logs for $processId tail=$tailLines"
        override suspend fun cancelProcess(processId: String): String {
            cancelled++
            return "cancelled $processId"
        }
    }

    private val context = object : ToolContext {
        override val screen = null
        override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
    }

    @Test
    fun processListingAndLogsUseSelectedRuntimeWithoutConfirmation() = runTest {
        val runtime = ProcessRuntime()
        val module = RuntimeModule(UniversalRuntimeCenter(listOf(runtime)), FakeUserGate())
        val processes = module.run("runtime_processes", buildJsonObject { put("runtime_id", "termux") }, context)
        assertTrue(processes.output.contains("process=p1"))
        val logs = module.run("runtime_logs", buildJsonObject {
            put("runtime_id", "termux")
            put("process_id", "p1")
            put("tail_lines", 25)
        }, context)
        assertTrue(logs.output.contains("tail=25"))
    }

    @Test
    fun cancellationRequiresDeleteConfirmationAndCallsRuntime() = runTest {
        val runtime = ProcessRuntime()
        val gate = FakeUserGate()
        val module = RuntimeModule(UniversalRuntimeCenter(listOf(runtime)), gate)
        val result = module.run("runtime_cancel", buildJsonObject {
            put("runtime_id", "termux")
            put("process_id", "p1")
        }, context)
        assertTrue(result.output.contains("cancelled p1"))
        assertEquals(1, runtime.cancelled)
        assertEquals(RiskCategory.DELETE, gate.confirms.single().first)
    }

    @Test
    fun declinedCancellationDoesNotTouchRuntime() = runTest {
        val runtime = ProcessRuntime()
        val gate = FakeUserGate().apply { confirmResult = false }
        val module = RuntimeModule(UniversalRuntimeCenter(listOf(runtime)), gate)
        val result = module.run("runtime_cancel", buildJsonObject {
            put("runtime_id", "termux")
            put("process_id", "p1")
        }, context)
        assertTrue(result.output.startsWith("DECLINED"))
        assertEquals(0, runtime.cancelled)
    }
}

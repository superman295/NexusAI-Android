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

class RuntimeModuleFeatureGateTest {
    private class FakeRuntime(private val type: RuntimeType, private val id: String) : UniversalRuntime {
        var executions = 0
        override suspend fun capabilities() = RuntimeCapabilities(
            id = id,
            type = type,
            label = id,
            available = true,
            verified = true,
            canShell = type != RuntimeType.GITHUB_ACTIONS && type != RuntimeType.CONTAINER,
            canTransferFiles = type != RuntimeType.GITHUB_ACTIONS && type != RuntimeType.CONTAINER,
            canCancel = true,
            canPersistAfterPhoneSleeps = true,
            resourceClass = "test",
            limitations = "test",
        )
        override suspend fun execute(request: RuntimeExecutionRequest): RuntimeExecutionResult {
            executions++
            return RuntimeExecutionResult(id, request.command, 0, "ok", "", "fake")
        }
        override suspend fun transfer(localPath: String, remotePath: String, upload: Boolean, timeoutMs: Long) =
            RuntimeExecutionResult(id, "transfer", 0, "ok", "", "fake")
    }

    private val context = object : ToolContext {
        override val screen = null
        override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
    }

    @Test
    fun disabledGithubGroupBlocksActionsRuntimeBeforeUsingSavedCredential() = runTest {
        val runtime = FakeRuntime(RuntimeType.GITHUB_ACTIONS, "github-actions")
        val module = RuntimeModule(UniversalRuntimeCenter(listOf(runtime)), FakeUserGate()) { it == "github" }
        val result = module.run("runtime_exec", buildJsonObject {
            put("command", "runs owner/repo")
            put("runtime_id", "github-actions")
        }, context)
        assertTrue(result.output.startsWith("ERROR"))
        assertTrue(result.output.contains("GitHub is disabled"))
        assertEquals(0, runtime.executions)
    }

    @Test
    fun disabledTermuxGroupBlocksTermuxRuntime() = runTest {
        val runtime = FakeRuntime(RuntimeType.TERMUX_LOCAL, "termux")
        val module = RuntimeModule(UniversalRuntimeCenter(listOf(runtime)), FakeUserGate()) { it == "termux" }
        val result = module.run("runtime_exec", buildJsonObject {
            put("command", "echo hi")
            put("runtime_id", "termux")
        }, context)
        assertTrue(result.output.startsWith("ERROR"))
        assertTrue(result.output.contains("Termux and SSH are disabled"))
        assertEquals(0, runtime.executions)
    }


    @Test
    fun explicitDockerRuntimeIsSelectableForControlledOperationsAfterConfirmation() = runTest {
        val runtime = FakeRuntime(RuntimeType.CONTAINER, "docker:srv1")
        val module = RuntimeModule(UniversalRuntimeCenter(listOf(runtime)), FakeUserGate()) { false }
        val result = module.run("runtime_exec", buildJsonObject {
            put("command", "status")
            put("runtime_id", "docker:srv1")
        }, context)
        assertTrue(result.output.contains("runtime=docker:srv1"))
        assertEquals(1, runtime.executions)
    }


    @Test
    fun dockerStopAndRemoveRequireDeleteConfirmationCategory() = runTest {
        val runtime = FakeRuntime(RuntimeType.CONTAINER, "docker:srv1")
        val gate = FakeUserGate()
        val module = RuntimeModule(UniversalRuntimeCenter(listOf(runtime)), gate) { false }
        module.run("runtime_exec", buildJsonObject {
            put("command", "stop nexus-job")
            put("runtime_id", "docker:srv1")
        }, context)
        module.run("runtime_exec", buildJsonObject {
            put("command", "remove nexus-job")
            put("runtime_id", "docker:srv1")
        }, context)
        assertEquals(listOf(RiskCategory.DELETE, RiskCategory.DELETE), gate.confirms.map { it.first })
    }

    @Test
    fun disabledTermuxGroupBlocksDockerContainerRuntimeBeforeSshTransport() = runTest {
        val runtime = FakeRuntime(RuntimeType.CONTAINER, "docker:srv1")
        val module = RuntimeModule(UniversalRuntimeCenter(listOf(runtime)), FakeUserGate()) { it == "termux" }
        val result = module.run("runtime_exec", buildJsonObject {
            put("command", "status")
            put("runtime_id", "docker:srv1")
        }, context)
        assertTrue(result.output.startsWith("ERROR"))
        assertTrue(result.output.contains("Termux and SSH are disabled"))
        assertEquals(0, runtime.executions)
    }
}

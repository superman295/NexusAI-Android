package com.nexusai.agent

import com.nexusai.app.SubagentCenter
import com.nexusai.app.SubagentWriteExecutor
import com.nexusai.files.AdvancedFileTools
import com.nexusai.model.InputItem
import com.nexusai.model.ModelClient
import com.nexusai.model.ModelTurn
import com.nexusai.model.ToolSpec
import com.nexusai.model.Usage
import com.nexusai.projects.SemanticFileLockStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SubagentModuleWriteTest {
    @get:Rule val tmp = TemporaryFolder()

    private val context = object : ToolContext {
        override val screen = null
        override val ownerToken = "test-run"
        override suspend fun settled(head: String, afterTool: String?, launched: String?) = ToolResult(head, null, null, null)
    }

    private fun writeExecutor(root: File) = SubagentWriteExecutor(
        AdvancedFileTools(root),
        SemanticFileLockStore(File(root, "locks.json")),
    )

    @Test
    fun executorSubagentCanWriteOnlyApprovedExactFile() = runTest {
        val root = tmp.newFolder("project")
        val target = File(root, "approved.txt")
        val outside = File(root, "outside.txt")
        val client = object : ModelClient {
            var calls = 0
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                calls++
                if (calls == 1) {
                    assertTrue(tools.any { it.name == SubagentModule.WRITE_FILE })
                    val args = buildJsonObject {
                        put("path", outside.absolutePath)
                        put("content", "bad")
                    }.toString()
                    return ModelTurn(null, listOf(InputItem.FunctionCall("c1", SubagentModule.WRITE_FILE, args)), Usage(1, 1))
                }
                if (calls == 2) {
                    assertTrue(input.filterIsInstance<InputItem.FunctionOutput>().single().output.contains("outside the approved executor write scope"))
                    val args = buildJsonObject {
                        put("path", target.absolutePath)
                        put("content", "approved content")
                    }.toString()
                    return ModelTurn(null, listOf(InputItem.FunctionCall("c2", SubagentModule.WRITE_FILE, args)), Usage(1, 1))
                }
                assertTrue(input.filterIsInstance<InputItem.FunctionOutput>().last().output.contains("wrote"))
                return ModelTurn("done", emptyList(), Usage(1, 1))
            }
        }
        val center = SubagentCenter(backgroundScope)
        val gate = FakeUserGate()
        val module = SubagentModule(center, client, gate, writeExecutor = writeExecutor(root))
        val start = module.run(SubagentModule.START, buildJsonObject {
            put("role", "executor")
            put("task", "write the approved file")
            put("write_paths", target.absolutePath)
        }, context)
        assertFalse(start.output.startsWith("ERROR"))
        repeat(100) {
            if (center.list().firstOrNull()?.result?.contains("done") == true) return@repeat
            delay(5)
        }
        assertEquals("approved content", target.readText())
        assertFalse(outside.exists())
        assertEquals(1, gate.confirms.size)
        assertTrue(gate.confirms.single().second.contains(target.canonicalPath))
        assertTrue(center.list().single().result.contains("done"))
    }

    @Test
    fun writeScopeRequiresExecutorRoleAndExactFiles() = runTest {
        val root = tmp.newFolder("project")
        val target = File(root, "a.txt")
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn("never", emptyList(), Usage(1, 1))
        }
        val gate = FakeUserGate()
        val module = SubagentModule(SubagentCenter(backgroundScope), client, gate, writeExecutor = writeExecutor(root))
        val wrongRole = module.run(SubagentModule.START, buildJsonObject {
            put("role", "researcher")
            put("task", "write")
            put("write_paths", target.absolutePath)
        }, context)
        assertTrue(wrongRole.output.contains("executor/coder/implementer"))
        val directory = module.run(SubagentModule.START, buildJsonObject {
            put("role", "executor")
            put("task", "write")
            put("write_paths", root.absolutePath)
        }, context)
        assertTrue(directory.output.contains("exact files"))
        assertTrue(gate.confirms.isEmpty())
    }
    @Test
    fun teamGrantGivesWriteToolsOnlyToExecutor() = runTest {
        val root = tmp.newFolder("team-project")
        val target = File(root, "approved.txt")
        val sawPlannerReadOnly = java.util.concurrent.atomic.AtomicBoolean(false)
        val sawExecutorWrite = java.util.concurrent.atomic.AtomicBoolean(false)
        val sawAuditorReadOnly = java.util.concurrent.atomic.AtomicBoolean(false)
        val promptsByRole = java.util.concurrent.ConcurrentHashMap<String, String>()
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                val prompt = input.filterIsInstance<InputItem.UserText>().first().text
                val hasWrite = tools.any { it.name == SubagentModule.WRITE_FILE }
                when {
                    prompt.contains("Role: planner") -> {
                        promptsByRole["planner"] = prompt
                        if (!hasWrite) sawPlannerReadOnly.set(true)
                        return ModelTurn("plan done", emptyList(), Usage(1, 1))
                    }
                    prompt.contains("Role: executor") -> {
                        promptsByRole["executor"] = prompt
                        if (hasWrite) sawExecutorWrite.set(true)
                        return ModelTurn("executor done", emptyList(), Usage(1, 1))
                    }
                    prompt.contains("Role: auditor") -> {
                        promptsByRole["auditor"] = prompt
                        if (!hasWrite) sawAuditorReadOnly.set(true)
                        return ModelTurn("audit done", emptyList(), Usage(1, 1))
                    }
                    else -> return ModelTurn("unknown", emptyList(), Usage(1, 1))
                }
            }
        }
        val center = SubagentCenter(backgroundScope)
        val gate = FakeUserGate()
        val module = SubagentModule(center, client, gate, writeExecutor = writeExecutor(root))
        val result = module.run(SubagentModule.DELEGATE_TEAM, buildJsonObject {
            put("objective", "implement and audit a scoped change")
            put("executor_write_paths", target.absolutePath)
            put("team_token_budget", 1000)
        }, context)
        assertFalse(result.output.startsWith("ERROR"))
        assertTrue(result.output.contains("structured pipeline"))
        repeat(120) {
            if (center.list().count { it.result.isNotBlank() } == 3) return@repeat
            kotlinx.coroutines.delay(5)
        }
        assertTrue(sawPlannerReadOnly.get())
        assertTrue(sawExecutorWrite.get())
        assertTrue(sawAuditorReadOnly.get())
        assertTrue(promptsByRole["executor"].orEmpty().contains("plan done"))
        assertTrue(promptsByRole["auditor"].orEmpty().contains("executor done"))
        assertTrue(promptsByRole["executor"].orEmpty().contains("If scoped write tools"))
        assertFalse(promptsByRole["executor"].orEmpty().contains("You are read-only"))
        assertTrue(gate.confirms.single().second.contains(target.canonicalPath))
        assertTrue(center.list().single { it.role == "executor" }.task.contains("Scoped write access"))
        val teamId = Regex("delegated team (team_[a-z0-9]+)").find(result.output)!!.groupValues[1]
        val consolidated = module.run(SubagentModule.TEAM_RESULT, buildJsonObject {
            put("team_id", teamId)
            put("wait_seconds", 0)
        }, context)
        assertFalse(consolidated.output.startsWith("ERROR"))
        assertTrue(consolidated.output.contains("team $teamId complete"))
        assertTrue(consolidated.output.contains("tokens=3/3"))
        assertTrue(consolidated.output.contains("team_token_budget=1000 used=6"))
        assertTrue(center.list().all { it.teamTokenBudget == 1000 })
        assertTrue(consolidated.output.contains("[planner/"))
        assertTrue(consolidated.output.contains("plan done"))
        assertTrue(consolidated.output.contains("[executor/"))
        assertTrue(consolidated.output.contains("executor done"))
        assertTrue(consolidated.output.contains("[auditor/"))
        assertTrue(consolidated.output.contains("audit done"))
        assertTrue(consolidated.output.contains("not consensus"))
    }

    @Test
    fun executorMultiEditIsScopedAndTransactionalThroughSubagent() = runTest {
        val root = tmp.newFolder("multi-edit-project")
        val first = File(root, "first.txt").apply { writeText("alpha one") }
        val second = File(root, "second.txt").apply { writeText("beta two") }
        val outside = File(root, "outside.txt").apply { writeText("outside") }
        val client = object : ModelClient {
            var calls = 0
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                calls++
                if (calls == 1) {
                    assertTrue(tools.any { it.name == SubagentModule.MULTI_EDIT })
                    val args = buildJsonObject {
                        putJsonArray("edits") {
                            add(buildJsonObject {
                                put("path", first.absolutePath)
                                put("oldText", "one")
                                put("newText", "ONE")
                            })
                            add(buildJsonObject {
                                put("path", outside.absolutePath)
                                put("oldText", "outside")
                                put("newText", "BAD")
                            })
                        }
                    }.toString()
                    return ModelTurn(null, listOf(InputItem.FunctionCall("c1", SubagentModule.MULTI_EDIT, args)), Usage(1, 1))
                }
                if (calls == 2) {
                    assertTrue(input.filterIsInstance<InputItem.FunctionOutput>().single().output.contains("outside the approved executor write scope"))
                    assertEquals("alpha one", first.readText())
                    assertEquals("outside", outside.readText())
                    val args = buildJsonObject {
                        putJsonArray("edits") {
                            add(buildJsonObject {
                                put("path", first.absolutePath)
                                put("oldText", "one")
                                put("newText", "ONE")
                            })
                            add(buildJsonObject {
                                put("path", second.absolutePath)
                                put("oldText", "two")
                                put("newText", "TWO")
                            })
                        }
                    }.toString()
                    return ModelTurn(null, listOf(InputItem.FunctionCall("c2", SubagentModule.MULTI_EDIT, args)), Usage(1, 1))
                }
                assertTrue(input.filterIsInstance<InputItem.FunctionOutput>().last().output.contains("applied 2 edit(s)"))
                return ModelTurn("done", emptyList(), Usage(1, 1))
            }
        }
        val center = SubagentCenter(backgroundScope)
        val module = SubagentModule(center, client, FakeUserGate(), writeExecutor = writeExecutor(root))
        val start = module.run(SubagentModule.START, buildJsonObject {
            put("role", "executor")
            put("task", "edit approved files")
            put("write_paths", first.absolutePath + "," + second.absolutePath)
        }, context)
        assertFalse(start.output.startsWith("ERROR"))
        repeat(120) {
            if (center.list().firstOrNull()?.result?.contains("done") == true) return@repeat
            delay(5)
        }
        assertEquals("alpha ONE", first.readText())
        assertEquals("beta TWO", second.readText())
        assertEquals("outside", outside.readText())
    }

    @Test
    fun missingRequiredWriteArgumentsRejectWithoutChangingApprovedFile() = runTest {
        val root = tmp.newFolder("missing-args-project")
        val target = File(root, "approved.txt").apply { writeText("original") }
        val client = object : ModelClient {
            var calls = 0
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit): ModelTurn {
                calls++
                if (calls == 1) {
                    val args = buildJsonObject { put("path", target.absolutePath) }.toString()
                    return ModelTurn(null, listOf(InputItem.FunctionCall("c1", SubagentModule.WRITE_FILE, args)), Usage(1, 1))
                }
                if (calls == 2) {
                    assertTrue(input.filterIsInstance<InputItem.FunctionOutput>().single().output.contains("content required"))
                    val args = buildJsonObject {
                        put("path", target.absolutePath)
                        put("oldText", "original")
                    }.toString()
                    return ModelTurn(null, listOf(InputItem.FunctionCall("c2", SubagentModule.EDIT_FILE, args)), Usage(1, 1))
                }
                assertTrue(input.filterIsInstance<InputItem.FunctionOutput>().last().output.contains("newText required"))
                return ModelTurn("done", emptyList(), Usage(1, 1))
            }
        }
        val center = SubagentCenter(backgroundScope)
        val module = SubagentModule(center, client, FakeUserGate(), writeExecutor = writeExecutor(root))
        val start = module.run(SubagentModule.START, buildJsonObject {
            put("role", "executor")
            put("task", "write")
            put("write_paths", target.absolutePath)
        }, context)
        assertFalse(start.output.startsWith("ERROR"))
        repeat(100) {
            if (center.list().firstOrNull()?.result?.contains("done") == true) return@repeat
            delay(5)
        }
        assertEquals("original", target.readText())
    }

    @Test
    fun writeScopeUsesStrictApprovalGateEvenWhenNormalGateAutoApproves() = runTest {
        val root = tmp.newFolder("strict-gate-project")
        val target = File(root, "approved.txt")
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn("never", emptyList(), Usage(1, 1))
        }
        val normalGate = FakeUserGate().apply { confirmResult = true }
        val strictGate = FakeUserGate().apply { confirmResult = false }
        val module = SubagentModule(
            SubagentCenter(backgroundScope),
            client,
            normalGate,
            writeExecutor = writeExecutor(root),
            writeGate = strictGate,
        )
        val result = module.run(SubagentModule.START, buildJsonObject {
            put("role", "executor")
            put("task", "write")
            put("write_paths", target.absolutePath)
        }, context)
        assertEquals("DECLINED by user", result.output)
        assertTrue(normalGate.confirms.isEmpty())
        assertEquals(com.nexusai.risk.RiskCategory.CHANGE, strictGate.confirms.single().first)
        assertTrue(strictGate.confirms.single().second.contains(target.canonicalPath))
    }

    @Test
    fun writeScopeRespectsDisabledFileFeatureGroup() = runTest {
        val root = tmp.newFolder("disabled-project")
        val target = File(root, "a.txt")
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn("never", emptyList(), Usage(1, 1))
        }
        val gate = FakeUserGate()
        val module = SubagentModule(
            SubagentCenter(backgroundScope),
            client,
            gate,
            writeExecutor = writeExecutor(root),
            isFeatureGroupDisabled = { it == "files" },
        )
        val result = module.run(SubagentModule.START, buildJsonObject {
            put("role", "executor")
            put("task", "write")
            put("write_paths", target.absolutePath)
        }, context)
        assertTrue(result.output.contains("advanced file tools are disabled"))
        assertTrue(gate.confirms.isEmpty())
    }

    @Test
    fun teamConsolidationWarnsWhenLongReportsAreTruncated() = runTest {
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn("x".repeat(1_600), emptyList(), Usage(1, 1))
        }
        val center = SubagentCenter(backgroundScope)
        val module = SubagentModule(center, client, FakeUserGate())
        val delegated = module.run(SubagentModule.DELEGATE_TEAM, buildJsonObject {
            put("objective", "produce long reports")
        }, context)
        assertFalse(delegated.output.startsWith("ERROR"))
        repeat(160) {
            if (center.list().size == 3 && center.list().all { it.status == com.nexusai.app.SubagentStatus.DONE }) return@repeat
            delay(5)
        }
        assertTrue(center.list().all { it.status == com.nexusai.app.SubagentStatus.DONE })
        val teamId = Regex("delegated team (team_[a-z0-9]+)").find(delegated.output)!!.groupValues[1]
        val consolidated = module.run(SubagentModule.TEAM_RESULT, buildJsonObject {
            put("team_id", teamId)
            put("wait_seconds", 0)
        }, context)
        assertFalse(consolidated.output.startsWith("ERROR"))
        assertTrue(consolidated.output.contains("result truncated: showing 1500 of 1600 chars"))
        assertTrue(consolidated.output.contains("use subagent_result"))
    }


    @Test
    fun teamConsolidationDoesNotCallPartialHistoryComplete() = runTest {
        var tick = 0L
        val center = SubagentCenter(backgroundScope, now = { ++tick })
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn("done", emptyList(), Usage(1, 1))
        }
        val module = SubagentModule(center, client, FakeUserGate())
        suspend fun waitTerminal(id: String) {
            repeat(240) {
                val status = center.get(id)?.status
                if (status == com.nexusai.app.SubagentStatus.DONE || status == com.nexusai.app.SubagentStatus.FAILED || status == com.nexusai.app.SubagentStatus.CANCELLED) return
                delay(1)
            }
        }
        val delegated = module.run(SubagentModule.DELEGATE_TEAM, buildJsonObject {
            put("objective", "create a bounded team")
        }, context)
        assertFalse(delegated.output.startsWith("ERROR"))
        val teamId = Regex("delegated team (team_[a-z0-9]+)").find(delegated.output)!!.groupValues[1]
        center.list().filter { it.teamId == teamId }.forEach { waitTerminal(it.id) }
        repeat(18) { index ->
            val extra = center.start(client, "extra$index", "extra task $index")
            waitTerminal(extra.id)
            assertEquals(com.nexusai.app.SubagentStatus.DONE, center.get(extra.id)?.status)
        }
        assertEquals(20, center.list().size)
        val consolidated = module.run(SubagentModule.TEAM_RESULT, buildJsonObject {
            put("team_id", teamId)
            put("wait_seconds", 0)
        }, context)
        assertFalse(consolidated.output.startsWith("ERROR"))
        assertTrue(consolidated.output.contains("team $teamId partial_history"))
        assertTrue(consolidated.output.contains("expected_members=3"))
        assertTrue(consolidated.output.contains("missing_reports=1"))
        assertFalse(consolidated.output.contains("team $teamId complete"))
    }


    @Test
    fun explicitZeroTeamBudgetIsRejectedInsteadOfBecomingUnlimited() = runTest {
        val client = object : ModelClient {
            override suspend fun next(instructions: String, input: List<InputItem>, tools: List<ToolSpec>, onTextDelta: (String) -> Unit) =
                ModelTurn("should not run", emptyList(), Usage(1, 1))
        }
        val center = SubagentCenter(backgroundScope)
        val module = SubagentModule(center, client, FakeUserGate())
        val result = module.run(SubagentModule.DELEGATE_TEAM, buildJsonObject {
            put("objective", "reject invalid budget")
            put("team_token_budget", 0)
        }, context)
        assertTrue(result.output.startsWith("ERROR"))
        assertTrue(result.output.contains("omit it to disable"))
        assertTrue(center.list().isEmpty())
    }


}

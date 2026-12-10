package com.nexusai.app

import com.nexusai.agent.NexusCodeModule
import com.nexusai.agent.ToolContext
import com.nexusai.agent.ToolResult
import com.nexusai.agent.UserGate
import com.nexusai.risk.RiskCategory
import com.nexusai.termux.TermuxCommandRequest
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Deterministic project-workspace actions used by the Projects UI. These calls exercise the same
 * NEXUS Code module and Termux bridge as agent-driven runs, but do not require a model round trip.
 * Mutating verification methods must only be invoked after the UI has shown the exact command and
 * received explicit confirmation; [preconfirmedGate] represents that already-collected approval.
 */
object ProjectDirectActions {
    private val directContext = object : ToolContext {
        override val screen = null
        override val ownerToken: String get() = "ui:projects"
        override suspend fun settled(head: String, afterTool: String?, launched: String?): ToolResult =
            ToolResult("ERROR: screen control is not available in direct project actions", null, null, null)
    }

    private val preconfirmedGate = object : UserGate {
        override suspend fun confirm(category: RiskCategory, summary: String): Boolean = true
        override suspend fun ask(question: String, options: List<String>): String = options.firstOrNull().orEmpty()
        override suspend fun handToUser(reason: String) = Unit
    }

    private suspend fun module(): NexusCodeModule {
        val manualGroups = if (AppGraph.settings.featureManualMode.first()) {
            AppGraph.settings.disabledFeatureGroups.first()
        } else {
            emptySet()
        }
        val requestedMode = AppGraph.settings.operationMode.first()
        val effectiveMode = IntelligenceModes.resolve(
            requestedMode,
            "projeto código programação compilação teste verificação",
        ).effective
        val modeGroups = IntelligenceModes.policy(effectiveMode).disabledFeatureGroups
        val disabled = manualGroups + modeGroups
        return NexusCodeModule(
            AppGraph.projects,
            AppGraph.advancedFiles,
            AppGraph.codeIndex,
            AppGraph.codingEngine,
            preconfirmedGate,
            { cmd, wd, timeout ->
                AppGraph.termuxBridge.execute(TermuxCommandRequest(cmd, workingDir = wd.absolutePath, timeoutMs = timeout))
            },
            AppGraph.semanticFileLocks,
            { group -> group in disabled },
        )
    }

    private suspend fun invoke(tool: String, args: JsonObject): String = runCatching {
        module().run(tool, args, directContext).output
    }.getOrElse { e ->
        "ERROR: ${e.message ?: e.javaClass.simpleName}"
    }

    suspend fun open(projectId: String): String = invoke(
        "nexus_code_open",
        buildJsonObject {
            put("project_id", projectId)
            put("refresh_index", true)
        },
    )

    suspend fun statusAndDiff(projectId: String): String {
        val status = invoke(
            "nexus_code_status",
            buildJsonObject { put("project_id", projectId) },
        )
        val diff = invoke(
            "nexus_code_diff",
            buildJsonObject {
                put("project_id", projectId)
                put("max_chars", 8_000)
            },
        )
        return status + "\n\n" + diff
    }

    /** Caller must have shown [expectedCommand] and collected confirmation before invoking this. */
    suspend fun preconfirmedVerify(projectId: String, kind: String, expectedCommand: String): String = invoke(
        "nexus_code_verify",
        buildJsonObject {
            put("project_id", projectId)
            put("kind", kind)
            put("expected_command", expectedCommand)
        },
    )
}

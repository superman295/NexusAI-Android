package com.nexusai.agent

import com.nexusai.evolution.SelfEvolutionEngine
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Exposes NEXUS Self-Improvement capabilities (dynamic versioned extensions with rollback,
 * plus SecurityCoreGuard-protected native GitHub update workflow) to the main agent.
 */
internal class SelfEvolutionModule(
    private val engine: SelfEvolutionEngine,
    private val gate: UserGate,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "evolution_list" -> {
                    val exts = engine.listExtensions()
                    val proposals = engine.listNativeProposals()
                    val sb = StringBuilder()
                    sb.append("Dynamic Extensions (${exts.size}):\n")
                    exts.forEach { e ->
                        val v = e.versions.firstOrNull { it.version == e.activeVersion }
                        sb.append("- [${e.id}] ${e.name} (${e.kind}) active=v${e.activeVersion}/${e.versions.size} tested=${v?.lastTestPassed ?: false}\n")
                    }
                    if (proposals.isNotEmpty()) {
                        sb.append("Native Proposals (${proposals.size}):\n")
                        proposals.takeLast(5).forEach { p ->
                            sb.append("- [${p.id}] ${p.repo}@${p.branch} (${p.status}): ${p.summary}\n")
                        }
                    }
                    ok(sb.toString().trimEnd())
                }
                "evolution_create_extension" -> {
                    val cmdPreview = args.requireStr("command_template").take(240)
                    if (!gate.confirm(RiskCategory.SECURITY, "Create/update dynamic extension '${args.requireStr("id")}' with executable command: $cmdPreview")) return declined()
                    val rec = engine.createOrUpgradeExtension(
                        id = args.requireStr("id"),
                        name = args.requireStr("name"),
                        kind = args.str("kind") ?: "tool",
                        description = args.requireStr("description"),
                        commandTemplate = args.requireStr("command_template"),
                        scriptContent = args.str("script_content") ?: "",
                        scriptFileName = args.str("script_filename") ?: "",
                        testCommand = args.str("test_command") ?: "",
                    )
                    ok("Installed dynamic extension [${rec.id}] '${rec.name}' v${rec.activeVersion} (no APK rebuild required; script=${rec.scriptPath.ifEmpty { "inline" }})")
                }
                "evolution_test_extension" -> {
                    val extId = args.requireStr("id")
                    val ext = engine.listExtensions().firstOrNull { it.id == extId }
                    val cmdPreview = ext?.versions?.firstOrNull { it.version == ext.activeVersion }
                        ?.let { it.testCommand.ifBlank { it.commandTemplate } }
                        ?.take(200) ?: extId
                    if (!gate.confirm(RiskCategory.SECURITY, "Run test command for extension '$extId': $cmdPreview")) return declined()
                    val (passed, out) = engine.testExtension(extId)
                    if (passed) ok("PASSED:\n$out") else fail("TEST FAILED:\n$out")
                }
                "evolution_rollback" -> {
                    val rollbackId = args.requireStr("id")
                    if (!gate.confirm(RiskCategory.CHANGE, "Roll back dynamic extension '$rollbackId' to a previous version?")) return declined()
                    val rec = engine.rollbackExtension(rollbackId, args.int("target_version"))
                    ok("Rolled back [${rec.id}] to v${rec.activeVersion}")
                }
                "evolution_native_update" -> {
                    val filesObj = args["files"]?.jsonObject ?: throw IllegalArgumentException("files object (path -> content) required")
                    val files = filesObj.mapValues { it.value.jsonPrimitive.content }
                    val owner = args.str("owner") ?: "superman295"
                    val repo = args.str("repo") ?: "NexusAI-Android"
                    val branch = args.requireStr("branch")
                    val summary = args.requireStr("summary")
                    val prompt = "Create GitHub branch '$branch' on $owner/$repo, commit ${files.size} file(s) (${files.keys.joinToString(", ")}), and optionally trigger CI? Summary: $summary"
                    if (!gate.confirm(RiskCategory.SECURITY, prompt)) return declined()
                    val prop = engine.proposeNativeUpdate(
                        owner = owner,
                        repo = repo,
                        baseBranch = args.str("base_branch") ?: "main",
                        newBranch = branch,
                        summary = summary,
                        fileEdits = files,
                        triggerCiWorkflow = args.str("ci_workflow") ?: "ci.yml",
                        userApproved = true,
                    )
                    if (prop.status == "BLOCKED_SECURITY" || prop.status == "FAILED") {
                        fail("${prop.status}: ${prop.detail}")
                    } else {
                        ok("Native update [${prop.id}] (${prop.status}) on ${prop.repo}@${prop.branch}: ${prop.detail}")
                    }
                }
                else -> fail("unknown tool $name")
            }
        } catch (e: Exception) {
            fail(e.message ?: "evolution error")
        }
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("evolution_list", "List dynamically created/installed extensions (with version & test status) and native GitHub update proposals.", obj()),
            ToolSpec(
                "evolution_create_extension",
                "Create or upgrade a versioned dynamic tool/skill/script/automation at runtime without rebuilding the APK. Previous versions are preserved for rollback.",
                obj(
                    "id" to str("Short identifier (e.g. csv_summarizer)."),
                    "name" to str("Human-readable extension name."),
                    "kind" to str("tool, skill, script, or automation."),
                    "description" to str("What the extension does."),
                    "command_template" to str("Shell/Python/Node command to execute."),
                    "script_content" to str("Optional script source saved in the extension workspace."),
                    "script_filename" to str("Optional script filename (default run.py)."),
                    "test_command" to str("Command that verifies the extension works (exit 0 = pass)."),
                    required = listOf("id", "name", "description", "command_template"),
                ),
            ),
            ToolSpec("evolution_test_extension", "Execute the real verification test of a dynamic extension and record pass/fail evidence.", obj("id" to str("Extension ID."), required = listOf("id"))),
            ToolSpec(
                "evolution_rollback",
                "Roll back a dynamic extension to its previous version (or target_version).",
                obj(
                    "id" to str("Extension ID."),
                    "target_version" to buildJsonObject { put("type", "integer"); put("description", "Optional version number to restore.") },
                    required = listOf("id"),
                ),
            ),
            ToolSpec(
                "evolution_native_update",
                "Propose a native Kotlin/Android code update on a GitHub branch and trigger CI (blocked for protected security core paths; resulting APK always requires user approval).",
                obj(
                    "owner" to str("GitHub owner (default superman295)."),
                    "repo" to str("GitHub repo (default NexusAI-Android)."),
                    "base_branch" to str("Base branch (default main)."),
                    "branch" to str("New branch name."),
                    "summary" to str("Short description of the native fix/feature."),
                    "files" to buildJsonObject { put("type", "object"); put("description", "Map of repo-relative path to full file content.") },
                    "ci_workflow" to str("Optional workflow filename (default ci.yml)."),
                    required = listOf("branch", "summary", "files"),
                ),
            ),
        )
    }
}

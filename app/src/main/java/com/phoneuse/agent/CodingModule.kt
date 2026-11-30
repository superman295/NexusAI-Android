package com.phoneuse.agent

import com.phoneuse.model.ToolSpec
import com.phoneuse.projects.CodingSessionEngine
import com.phoneuse.projects.ProjectType
import com.phoneuse.projects.ProjectWorkspaceStore
import com.phoneuse.termux.TermuxCommandBridge
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * ToolModule exposing project management, autonomous coding plans, loop guards,
 * checkpoints, and Minecraft Bedrock add-on scaffolding/packaging.
 */
internal class CodingModule(
    private val store: ProjectWorkspaceStore,
    private val engine: CodingSessionEngine,
    private val termux: TermuxCommandBridge? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "project_create" -> {
                    val pName = args.requireStr("name")
                    val dir = args.requireStr("local_dir")
                    val desc = args.str("description") ?: ""
                    val repo = args.str("github_repo") ?: ""
                    val type = args.str("type")?.let { runCatching { ProjectType.valueOf(it.uppercase()) }.getOrNull() }
                    val rec = store.createOrImport(pName, dir, desc, repo, type)
                    ok("Project '${rec.name}' (id=${rec.id}, type=${rec.type}, languages=${rec.languages}) at ${rec.localDir}")
                }
                "project_list" -> {
                    val list = store.load()
                    if (list.isEmpty()) {
                        ok("No managed projects yet.")
                    } else {
                        ok(list.joinToString("\n") { p ->
                            "[${p.id}] ${p.name} (${p.type}) dir=${p.localDir} repo=${p.githubRepo.ifEmpty { "-" }} tasks=${p.tasks.size} checkpoints=${p.checkpoints.size}"
                        })
                    }
                }
                "project_checkpoint" -> {
                    val pid = args.requireStr("project_id")
                    val label = args.requireStr("label")
                    val summary = args.str("summary") ?: ""
                    val backupId = args.str("backup_id")
                    val cp = store.addCheckpoint(pid, label, summary, backupId)
                        ?: return fail("Project not found: $pid")
                    ok("Checkpoint ${cp.id} saved for project $pid.")
                }
                "coding_plan_start" -> {
                    val pid = args.requireStr("project_id")
                    val goal = args.requireStr("goal")
                    val steps = args["steps"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
                    if (steps.isEmpty()) return fail("steps must not be empty")
                    val reqVer = args.bool("require_verification") ?: true
                    val state = engine.startPlan(pid, goal, steps, reqVer)
                    ok(
                        "Started coding plan for $pid with ${state.steps.size} steps:\n" +
                            state.steps.joinToString("\n") { "${it.id}: ${it.title} [${it.status}]" },
                    )
                }
                "coding_step_update" -> {
                    val pid = args.requireStr("project_id")
                    val sid = args.requireStr("step_id")
                    val status = args.requireStr("status")
                    val out = args.str("output") ?: ""
                    engine.updateStep(pid, sid, status, out)
                    ok("Updated $sid -> $status")
                }
                "coding_verify_record" -> {
                    val pid = args.requireStr("project_id")
                    val kind = args.str("kind") ?: "test"
                    val exitCode = args.int("exit_code") ?: 1
                    val out = args.str("output") ?: ""
                    val fb = engine.recordVerification(pid, kind, exitCode, out)
                    if (fb.passed) ok(fb.message) else fail(fb.message)
                }
                "coding_check_done" -> {
                    val pid = args.requireStr("project_id")
                    val (passed, msg) = engine.checkCompletionGate(pid)
                    if (passed) ok(msg) else fail(msg)
                }
                "bedrock_scaffold" -> {
                    val dir = args.requireStr("target_dir")
                    val addonName = args.requireStr("addon_name")
                    val desc = args.str("description") ?: "Created by OpenPhoneUse Advanced"
                    ok(engine.scaffoldBedrockAddon(dir, addonName, desc))
                }
                "bedrock_package" -> {
                    val dir = args.requireStr("project_dir")
                    val out = args.requireStr("output_path")
                    ok(engine.packageBedrockMcaddon(dir, out))
                }
                "minecraft_native_scaffold" -> ok(engine.scaffoldNativeMod(args.requireStr("target_dir"), args.requireStr("mod_name"), args.str("description") ?: "Native mod created by OpenPhoneUse Advanced"))
                "minecraft_native_build_command" -> ok(engine.nativeBuildCommand(args.requireStr("project_dir")) + "\nRun this exact command through termux_exec after reviewing it; compilation is not simulated.")
                "minecraft_native_package" -> ok(engine.packageNativeMcaddon(args.requireStr("project_dir"), args.requireStr("output_path")))
                "levilauncher_detect" -> execLevi()
                else -> fail("unknown tool $name")
            }
        } catch (e: Exception) {
            fail(e.message ?: "coding tool failed")
        }
    }

    private suspend fun execLevi(): ToolResult {
        val bridge = termux ?: return fail("levilauncher_detect requires Termux bridge in this run")
        val probe = "pkgs=$(pm list packages 2>/dev/null | grep -i levi | sed 's/^package://' | head -5); " +
            "echo \"levi_packages=${'$'}pkgs\"; " +
            "for pkg in ${'$'}pkgs; do apk=$(pm path ${'$'}pkg 2>/dev/null | head -1 | sed 's/^package://'); " +
            "echo \"package=${'$'}pkg apk=${'$'}apk\"; " +
            "if [ -n \"${'$'}apk\" ]; then unzip -l \"${'$'}apk\" 2>/dev/null | grep -E 'lib/(arm64-v8a|armeabi-v7a|x86_64)/.*\\.so' | head -20 || echo no_native_libs_visible; fi; " +
            "done"
        val result = bridge.execute(com.phoneuse.termux.TermuxCommandRequest(probe, timeoutMs = 15_000))
        return ok(result.formatForAgent() + "\nNote: visible package and APK native-library entries are evidence only. LeviLauncher's exact native mod ABI/loader contract still requires its official documentation or source; compatibility is not inferred from .so presence.")
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)

    companion object {
        private fun boolProp(desc: String) = buildJsonObject {
            put("type", JsonPrimitive("boolean"))
            put("description", JsonPrimitive(desc))
        }

        private fun intProp(desc: String) = buildJsonObject {
            put("type", JsonPrimitive("integer"))
            put("description", JsonPrimitive(desc))
        }

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                name = "project_create",
                description = "Create or import a managed software project with auto-detected languages, dependencies, and build config.",
                parameters = obj(
                    "name" to str("Project name."),
                    "local_dir" to str("Local directory path for the project."),
                    "description" to str("Short description."),
                    "github_repo" to str("Optional GitHub repo (owner/name)."),
                    "type" to str("Optional type: ANDROID, PYTHON, JAVASCRIPT, TYPESCRIPT, JAVA, KOTLIN, CPP, WEB, MINECRAFT_BEDROCK, CUSTOM."),
                    required = listOf("name", "local_dir"),
                ),
            ),
            ToolSpec(
                name = "project_list",
                description = "List all managed projects in the workspace.",
                parameters = obj(),
            ),
            ToolSpec(
                name = "project_checkpoint",
                description = "Save a named checkpoint for a project so work can be safely resumed later.",
                parameters = obj(
                    "project_id" to str("Project ID."),
                    "label" to str("Short checkpoint label."),
                    "summary" to str("What was accomplished at this checkpoint."),
                    "backup_id" to str("Optional backup ID from backup_files."),
                    required = listOf("project_id", "label", "summary"),
                ),
            ),
            ToolSpec(
                name = "coding_plan_start",
                description = "Start a structured autonomous coding plan with steps and verification gates.",
                parameters = obj(
                    "project_id" to str("Project ID."),
                    "goal" to str("High-level objective."),
                    "steps" to arr(str("Step title"), "Ordered list of implementation steps."),
                    "require_verification" to boolProp("Require build/test exit 0 before declaring success (default true)."),
                    required = listOf("project_id", "goal", "steps"),
                ),
            ),
            ToolSpec(
                name = "coding_step_update",
                description = "Update the status of a step in the active coding plan.",
                parameters = obj(
                    "project_id" to str("Project ID."),
                    "step_id" to str("Step ID (e.g. step_1)."),
                    "status" to str("pending, in_progress, completed, or failed."),
                    "output" to str("Optional verification summary."),
                    required = listOf("project_id", "step_id", "status"),
                ),
            ),
            ToolSpec(
                name = "coding_verify_record",
                description = "Record a build or test result into the loop guard and completion gate.",
                parameters = obj(
                    "project_id" to str("Project ID."),
                    "kind" to str("'build' or 'test'."),
                    "exit_code" to intProp("Process exit code (0 = pass)."),
                    "output" to str("Build or test output/errors."),
                    required = listOf("project_id", "kind", "exit_code", "output"),
                ),
            ),
            ToolSpec(
                name = "coding_check_done",
                description = "Check whether all plan steps and build/test verification gates are satisfied before reporting completion.",
                parameters = obj(
                    "project_id" to str("Project ID."),
                    required = listOf("project_id"),
                ),
            ),
            ToolSpec(
                name = "bedrock_scaffold",
                description = "Scaffold a Minecraft Bedrock Behavior + Resource Pack add-on with Script API.",
                parameters = obj(
                    "target_dir" to str("Target directory path."),
                    "addon_name" to str("Add-on name."),
                    "description" to str("Add-on description."),
                    required = listOf("target_dir", "addon_name"),
                ),
            ),
            ToolSpec("minecraft_native_scaffold", "Create a real generic Minecraft native C++/CMake mod scaffold with exported entry symbols. Does not falsely claim undocumented LeviLauncher ABI compatibility.", obj("target_dir" to str("Target directory."), "mod_name" to str("Native mod name."), "description" to str("Description."), required = listOf("target_dir", "mod_name"))),
            ToolSpec("minecraft_native_build_command", "Return the exact Termux CMake/Ninja command that builds the native mod and copies the resulting .so into native/arm64-v8a.", obj("project_dir" to str("Project directory."), required = listOf("project_dir"))),
            ToolSpec("minecraft_native_package", "Package a native mod into .mcaddon only after a compiled .so exists in native/arm64-v8a.", obj("project_dir" to str("Project directory."), "output_path" to str("Output .mcaddon path."), required = listOf("project_dir", "output_path"))),
            ToolSpec("levilauncher_detect", "Detect visible Levi packages and inspect native .so entries in their installed APKs when accessible; reports evidence honestly and never infers undocumented ABI compatibility.", obj()),
            ToolSpec(
                name = "bedrock_package",
                description = "Package a Minecraft Bedrock add-on project into an installable .mcaddon file.",
                parameters = obj(
                    "project_dir" to str("Project directory containing behavior_pack / resource_pack."),
                    "output_path" to str("Output .mcaddon file path."),
                    required = listOf("project_dir", "output_path"),
                ),
            ),
        )
    }
}

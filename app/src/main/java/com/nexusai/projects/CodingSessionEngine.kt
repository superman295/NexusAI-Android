package com.nexusai.projects

import com.nexusai.files.AdvancedFileTools
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Autonomous coding loop guard & project scaffolder.
 * Prevents infinite retry loops, enforces build/test verification before declaring completion,
 * and provides real project scaffolding (including Minecraft Bedrock .mcaddon packaging).
 */
class CodingSessionEngine(
    private val store: ProjectWorkspaceStore,
    private val fileTools: AdvancedFileTools,
    private val now: () -> Long = System::currentTimeMillis,
    /** Optional durable state file; when present coding plans survive process death and can be resumed. */
    private val stateFile: File? = null,
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val sessions = mutableMapOf<String, CodingSessionState>()
    private var loaded = false

    private fun ensureLoaded() {
        if (loaded) return
        stateFile?.takeIf { it.isFile }?.let { file ->
            runCatching {
                json.decodeFromString<List<CodingSessionState>>(file.readText()).forEach { sessions[it.projectId] = it }
            }
        }
        loaded = true
    }

    private fun persist() {
        val file = stateFile ?: return
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(sessions.values.toList()))
        tmp.renameTo(file)
    }

    fun startPlan(
        projectId: String,
        goal: String,
        stepTitles: List<String>,
        buildVerificationRequired: Boolean = true,
    ): CodingSessionState {
        ensureLoaded()
        val state = CodingSessionState(
            projectId = projectId,
            goal = goal,
            steps = stepTitles.mapIndexed { idx, title ->
                CodingPlanStep(id = "step_${idx + 1}", title = title)
            },
            buildVerificationRequired = buildVerificationRequired,
            updatedAtMs = now(),
        )
        sessions[projectId] = state
        persist()
        return state
    }

    fun getState(projectId: String): CodingSessionState? {
        ensureLoaded()
        return sessions[projectId]
    }

    fun updateStep(projectId: String, stepId: String, status: String, verificationOutput: String = ""): CodingSessionState {
        ensureLoaded()
        val cur = sessions[projectId] ?: error("No active coding plan for project $projectId")
        val nextSteps = cur.steps.map { s ->
            if (s.id == stepId) s.copy(status = status, verificationOutput = verificationOutput.take(2000)) else s
        }
        val next = cur.copy(steps = nextSteps, updatedAtMs = now())
        sessions[projectId] = next
        persist()
        return next
    }

    /**
     * Records a build or test attempt and detects infinite failure loops.
     * Returns an advisory string telling the agent whether to continue, pivot strategy, or stop.
     */
    fun recordVerification(projectId: String, kind: String, exitCode: Int, output: String): VerificationFeedback {
        ensureLoaded()
        val cur = sessions[projectId] ?: CodingSessionState(projectId = projectId, goal = "")
        val passed = exitCode == 0
        if (passed) {
            val next = cur.copy(
                consecutiveFailures = 0,
                lastErrorSignature = "",
                repeatedErrorCount = 0,
                lastBuildPassed = if (kind == "build") true else cur.lastBuildPassed,
                lastTestPassed = if (kind == "test") true else cur.lastTestPassed,
                updatedAtMs = now(),
            )
            sessions[projectId] = next
            persist()
            return VerificationFeedback(
                passed = true,
                shouldAbortLoop = false,
                message = "$kind verified (exit 0).",
                state = next,
            )
        }

        val sig = extractErrorSignature(output)
        val repeated = if (sig.isNotEmpty() && sig == cur.lastErrorSignature) cur.repeatedErrorCount + 1 else 1
        val consecutive = cur.consecutiveFailures + 1
        val next = cur.copy(
            consecutiveFailures = consecutive,
            lastErrorSignature = sig,
            repeatedErrorCount = repeated,
            lastBuildPassed = if (kind == "build") false else cur.lastBuildPassed,
            lastTestPassed = if (kind == "test") false else cur.lastTestPassed,
            updatedAtMs = now(),
        )
        sessions[projectId] = next
        persist()

        val abort = consecutive >= MAX_CONSECUTIVE_FAILURES || repeated >= MAX_REPEATED_SAME_ERROR
        val msg = when {
            repeated >= MAX_REPEATED_SAME_ERROR ->
                "LOOP GUARD TRIGGERED: The exact same $kind error occurred $repeated times ($sig). Stop repeating the same fix; inspect root cause or ask the user."
            consecutive >= MAX_CONSECUTIVE_FAILURES ->
                "LOOP GUARD TRIGGERED: $consecutive consecutive $kind failures. Pause autonomous retries and summarize blockers to the user."
            else ->
                "$kind failed (exit $exitCode, attempt $consecutive/$MAX_CONSECUTIVE_FAILURES). Error signature: $sig"
        }
        return VerificationFeedback(passed = false, shouldAbortLoop = abort, message = msg, state = next)
    }

    /** A source patch invalidates earlier build/test evidence; the next completion must verify the new tree. */
    fun invalidateVerification(projectId: String, reason: String) {
        ensureLoaded()
        val cur = sessions[projectId] ?: return
        sessions[projectId] = cur.copy(
            lastBuildPassed = false,
            lastTestPassed = false,
            consecutiveFailures = 0,
            lastErrorSignature = "",
            repeatedErrorCount = 0,
            updatedAtMs = now(),
        )
        persist()
    }

    /**
     * Prevents false success declarations when build/test verification was required but not passed.
     */
    fun checkCompletionGate(projectId: String): Pair<Boolean, String> {
        ensureLoaded()
        val state = sessions[projectId] ?: return true to "No active plan constraints."
        val unfinished = state.steps.filter { it.status != "completed" }
        if (unfinished.isNotEmpty()) {
            return false to "Cannot declare success: ${unfinished.size} plan step(s) still incomplete (${unfinished.joinToString { it.title }})."
        }
        if (state.buildVerificationRequired && !state.lastBuildPassed && !state.lastTestPassed) {
            return false to "Cannot declare success: build/test verification has not passed yet. Run build or tests first."
        }
        return true to "All ${state.steps.size} step(s) completed and verification gate satisfied."
    }

    /** Scaffolds a real native C++ mod project. The ABI/API glue is explicit user responsibility because LeviLauncher/native-mod interfaces are not officially stable. */
    fun scaffoldNativeMod(targetDir: String, modName: String, description: String): String {
        val root = fileTools.resolve(targetDir)
        val safe = modName.ifBlank { "NativeMod" }.replace(Regex("[^A-Za-z0-9_]"), "_")
        val native = File(root, "native")
        File(native, "src").mkdirs()
        val escDesc = description.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
        File(native, "CMakeLists.txt").writeText(
            "cmake_minimum_required(VERSION 3.22)\n" +
                "project($safe LANGUAGES CXX)\n" +
                "add_library($safe SHARED src/main.cpp)\n" +
                "target_compile_features($safe PRIVATE cxx_std_17)\n" +
                "set_target_properties($safe PROPERTIES OUTPUT_NAME \"$safe\")\n",
        )
        File(native, "src/main.cpp").writeText(
            "#include <cstdint>\n\n" +
                "extern \"C\" __attribute__((visibility(\"default\")))\n" +
                "const char* opua_native_mod_name() { return \"$safe\"; }\n\n" +
                "extern \"C\" __attribute__((visibility(\"default\")))\n" +
                "const char* opua_native_mod_description() { return \"$escDesc\"; }\n\n" +
                "extern \"C\" __attribute__((visibility(\"default\")))\n" +
                "int32_t opua_native_mod_entry() { return 0; }\n",
        )
        File(root, "native_mod.json").writeText(
            "{\n" +
                "  \"format_version\": 1,\n" +
                "  \"name\": \"$safe\",\n" +
                "  \"description\": \"$escDesc\",\n" +
                "  \"version\": [1, 0, 0],\n" +
                "  \"native_library\": \"native/arm64-v8a/lib$safe.so\",\n" +
                "  \"entry_symbol\": \"opua_native_mod_entry\",\n" +
                "  \"warning\": \"Generic native scaffold. Compatibility is not falsely guaranteed; confirm the exact LeviLauncher/native loader ABI before relying on runtime injection.\"\n" +
                "}\n",
        )
        File(root, "README_NATIVE.txt").writeText("Build with Termux: pkg install cmake clang ninja; cmake -S native -B build -G Ninja; cmake --build build. Copy the resulting .so into native/arm64-v8a before packaging.\n")
        return "Native mod scaffold created at ${root.absolutePath}. Build with minecraft_native_build_command, copy .so to native/arm64-v8a, then package. LeviLauncher ABI is not falsely guaranteed."
    }

    fun nativeBuildCommand(projectDir: String): String {
        val q = fileTools.resolve(projectDir).absolutePath.replace("'", "'\\''")
        return "cd '$q' && cmake -S native -B build -G Ninja -DCMAKE_BUILD_TYPE=Release && cmake --build build && mkdir -p native/arm64-v8a && find build -name 'lib*.so' -type f -exec cp {} native/arm64-v8a/ \\; && ls -l native/arm64-v8a"
    }

    fun packageNativeMcaddon(projectDir: String, outputPath: String): String {
        val root = fileTools.resolve(projectDir)
        val soDir = File(root, "native/arm64-v8a")
        require(soDir.listFiles()?.any { it.extension == "so" } == true) { "no compiled .so found in native/arm64-v8a; run the build first" }
        return packageBedrockMcaddon(projectDir, outputPath)
    }

    /**
     * Scaffolds a Minecraft Bedrock Behavior + Resource Pack add-on with valid UUID v4 manifests
     * and Script API entrypoint, or packages an existing add-on directory into a `.mcaddon` archive.
     */
    fun scaffoldBedrockAddon(targetDir: String, addonName: String, description: String): String {
        val bpUuid = UUID.randomUUID().toString()
        val bpModuleUuid = UUID.randomUUID().toString()
        val bpScriptUuid = UUID.randomUUID().toString()
        val rpUuid = UUID.randomUUID().toString()
        val rpModuleUuid = UUID.randomUUID().toString()

        val bpManifest = """
            {
              "format_version": 2,
              "header": {
                "name": "$addonName BP",
                "description": "$description",
                "uuid": "$bpUuid",
                "version": [1, 0, 0],
                "min_engine_version": [1, 21, 0]
              },
              "modules": [
                {
                  "type": "data",
                  "uuid": "$bpModuleUuid",
                  "version": [1, 0, 0]
                },
                {
                  "type": "script",
                  "language": "javascript",
                  "uuid": "$bpScriptUuid",
                  "entry": "scripts/main.js",
                  "version": [1, 0, 0]
                }
              ],
              "dependencies": [
                {
                  "module_name": "@minecraft/server",
                  "version": "1.14.0"
                }
              ]
            }
        """.trimIndent()

        val rpManifest = """
            {
              "format_version": 2,
              "header": {
                "name": "$addonName RP",
                "description": "$description",
                "uuid": "$rpUuid",
                "version": [1, 0, 0],
                "min_engine_version": [1, 21, 0]
              },
              "modules": [
                {
                  "type": "resources",
                  "uuid": "$rpModuleUuid",
                  "version": [1, 0, 0]
                }
              ]
            }
        """.trimIndent()

        val mainJs = """
            import { world } from "@minecraft/server";

            world.afterEvents.worldInitialize.subscribe(() => {
              console.warn("[$addonName] Behavior Pack initialized");
            });
        """.trimIndent()

        fileTools.writeFile("$targetDir/behavior_pack/manifest.json", bpManifest, createBackup = false)
        fileTools.writeFile("$targetDir/behavior_pack/scripts/main.js", mainJs, createBackup = false)
        fileTools.writeFile("$targetDir/resource_pack/manifest.json", rpManifest, createBackup = false)
        return "Scaffolded Bedrock Add-on '$addonName' at $targetDir (behavior_pack + resource_pack + Script API)."
    }

    fun packageBedrockMcaddon(projectDir: String, outputMcaddonPath: String): String {
        val dir = File(projectDir)
        val packs = listOfNotNull(
            File(dir, "behavior_pack").takeIf { it.isDirectory }?.absolutePath,
            File(dir, "resource_pack").takeIf { it.isDirectory }?.absolutePath,
        )
        if (packs.isEmpty()) {
            return fileTools.zipFiles(listOf(projectDir), outputMcaddonPath)
        }
        return fileTools.zipFiles(packs, outputMcaddonPath)
    }

    data class VerificationFeedback(
        val passed: Boolean,
        val shouldAbortLoop: Boolean,
        val message: String,
        val state: CodingSessionState,
    )

    companion object {
        const val MAX_CONSECUTIVE_FAILURES = 5
        const val MAX_REPEATED_SAME_ERROR = 3

        fun extractErrorSignature(output: String): String {
            val lines = output.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val errLine = lines.firstOrNull { line ->
                line.contains("error:", ignoreCase = true) ||
                    line.contains("exception", ignoreCase = true) ||
                    line.contains("failed", ignoreCase = true) ||
                    line.startsWith("e: ")
            } ?: lines.lastOrNull().orEmpty()
            return errLine.take(140)
        }
    }
}

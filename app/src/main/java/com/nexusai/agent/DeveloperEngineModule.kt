package com.nexusai.agent

import com.nexusai.devengine.DeveloperEngine
import com.nexusai.devengine.DocumentationIndexStore
import com.nexusai.files.AdvancedFileTools
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.security.AuditLogStore
import com.nexusai.termux.TermuxCommandBridge
import com.nexusai.termux.TermuxCommandRequest
import kotlinx.serialization.json.JsonObject

/** Professional developer-engine tools: bounded architecture retrieval, environment probes, JS/C++ validation and native binary evidence. */
internal class DeveloperEngineModule(
    private val files: AdvancedFileTools,
    private val termux: TermuxCommandBridge?,
    private val docs: DocumentationIndexStore,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = try {
        when (name) {
            "dev_architecture_analyze" -> {
                val root = files.resolve(args.requireStr("path"))
                ok(DeveloperEngine.analyzeArchitecture(root, args.int("max_files") ?: 900))
            }
            "dev_environment_probe" -> exec(DeveloperEngine.environmentProbeCommand(), timeoutSec = 30)
            "dev_js_validate" -> {
                val root = files.resolve(args.requireStr("path"))
                val mode = (args.str("mode") ?: "auto").lowercase()
                if (mode !in setOf("auto", "syntax", "test", "build", "eslint")) throw IllegalArgumentException("mode must be auto, syntax, test, build or eslint")
                if ((mode == "build" || mode == "auto") && !gate.confirm(RiskCategory.CHANGE, "Run JavaScript validation in ${root.path}? Existing npm scripts/build outputs may be executed/written; no dependencies are installed automatically.")) declined()
                else exec(DeveloperEngine.jsValidateCommand(root, mode), root.absolutePath, timeoutSec = args.int("timeout_sec") ?: 180)
            }
            "dev_cpp_validate" -> {
                val root = files.resolve(args.requireStr("path"))
                val mode = (args.str("mode") ?: "auto").lowercase()
                if (mode !in setOf("auto", "syntax", "build")) throw IllegalArgumentException("mode must be auto, syntax or build")
                if ((mode == "build" || mode == "auto") && !gate.confirm(RiskCategory.CHANGE, "Run C/C++ validation in ${root.path}? CMake may create build-nexus outputs; no packages are installed automatically.")) declined()
                else exec(DeveloperEngine.cppValidateCommand(root, mode), root.absolutePath, timeoutSec = args.int("timeout_sec") ?: 240)
            }
            "dev_native_so_info" -> {
                val file = files.resolve(args.requireStr("path"))
                exec(DeveloperEngine.nativeInfoCommand(file), timeoutSec = 30)
            }
            "dev_native_crash_analyze" -> {
                val crashText = args.str("crash_text") ?: args.str("crash_file")?.let { files.readFile(it, maxLines = 1_500, maxChars = 100_000) }
                    ?: throw IllegalArgumentException("crash_text or crash_file is required")
                val analysis = DeveloperEngine.analyzeNativeCrash(crashText)
                val binary = args.str("binary_path")?.takeIf { it.isNotBlank() }?.let {
                    "\n\n# binary evidence\n" + runCatching {
                        val bridge = termux ?: error("Termux bridge unavailable")
                        bridge.execute(TermuxCommandRequest(DeveloperEngine.nativeInfoCommand(files.resolve(it)), timeoutMs = 30_000)).formatForAgent()
                    }.getOrElse { err -> "binary evidence unavailable: ${err.message}" }
                }.orEmpty()
                ok(analysis + binary)
            }
            "dev_docs_index" -> {
                val root = files.resolve(args.requireStr("path"))
                ok(docs.build(root, args.int("max_files") ?: 300, args.int("max_chunks") ?: 1_200))
            }
            "dev_docs_search" -> {
                val root = files.resolve(args.requireStr("path"))
                ok(docs.search(root, args.requireStr("query"), args.int("max_results") ?: 6))
            }
            "dev_docs_stats" -> ok(docs.stats(files.resolve(args.requireStr("path"))))
            "dev_specialist_knowledge" -> ok(DeveloperEngine.specialistKnowledge(args.requireStr("topic")))
            else -> fail("unknown tool $name")
        }
    } catch (e: Exception) {
        fail(e.message ?: e.toString())
    }

    private suspend fun exec(command: String, cwd: String = "", timeoutSec: Int): ToolResult {
        val bridge = termux ?: return fail("Termux bridge is unavailable in this run")
        val result = bridge.execute(
            TermuxCommandRequest(
                command = command,
                workingDir = cwd,
                timeoutMs = timeoutSec.coerceIn(5, 600) * 1_000L,
            ),
        )
        audit?.record("DEV_ENGINE", "exec", "cwd=$cwd exit=${result.exitCode} cmd=${command.take(240)}")
        return ok(result.formatForAgent())
    }

    private fun ok(text: String) = ToolResult(text, null, null, null)
    private fun fail(text: String) = ToolResult("ERROR: $text", null, null, null)
    private fun declined() = ToolResult("DECLINED by user", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec("dev_architecture_analyze", "Analyze repository architecture, languages, build files, dependencies, entrypoints and a bounded symbol sample without sending whole files to the model.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Project directory."), "max_files" to prop("integer", "Maximum files scanned, default 900.")))),
            ToolSpec("dev_environment_probe", "Detect available Node/npm/tsc/ESLint/clang/CMake/Ninja/readelf/tree-sitter/LSP tools in Termux and report versions honestly.", schema(props = emptyMap())),
            ToolSpec("dev_js_validate", "Validate JavaScript/TypeScript using only real existing project configuration: node --check for JS, local tsc when tsconfig exists, ESLint only when configured, npm test/build only when scripts exist. Never installs dependencies automatically.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Project directory."), "mode" to prop("string", "auto, syntax, test, build or eslint."), "timeout_sec" to prop("integer", "5-600, default 180.")))),
            ToolSpec("dev_cpp_validate", "Validate C/C++ with clang++/g++ syntax-only checks and real CMake builds when CMakeLists exists. Reports exact exit codes; does not install packages.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Project directory."), "mode" to prop("string", "auto, syntax or build."), "timeout_sec" to prop("integer", "5-600, default 240.")))),
            ToolSpec("dev_native_so_info", "Inspect a native binary/.so with file, sha256, readelf ELF machine/type, NEEDED libraries and relevant symbols. Host ABI is reported separately and never treated as ARM64 evidence.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Native binary path.")))),
            ToolSpec("dev_native_crash_analyze", "Extract signal, fault address, native frames, implicated .so names and PC offsets from logcat/tombstone/crash text; optionally attach readelf evidence for a matching binary. It preserves evidence and does not invent root causes or symbols.", schema(props = mapOf("crash_text" to prop("string", "Crash/logcat/tombstone text."), "crash_file" to prop("string", "Path to a text crash log."), "binary_path" to prop("string", "Optional matching .so/binary to inspect.")))),
            ToolSpec("dev_docs_index", "Build a persistent selective local index of Markdown/text/RST/HTML technical documentation for retrieval on demand.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Documentation directory or project root."), "max_files" to prop("integer", "Default 300."), "max_chunks" to prop("integer", "Default 1200.")))),
            ToolSpec("dev_docs_search", "Retrieve only relevant chunks from an indexed documentation directory.", schema(required = listOf("path", "query"), props = mapOf("path" to prop("string", "Indexed documentation directory."), "query" to prop("string", "Technical question/keywords."), "max_results" to prop("integer", "1-15, default 6.")))),
            ToolSpec("dev_docs_stats", "Show documentation index stats.", schema(required = listOf("path"), props = mapOf("path" to prop("string", "Documentation directory.")))),
            ToolSpec("dev_specialist_knowledge", "Return conservative validated operational procedure/documentation entry points for javascript, typescript, cpp, cmake, bedrock or levilauncher. This is procedural guidance, not invented API documentation.", schema(required = listOf("topic"), props = mapOf("topic" to prop("string", "javascript, typescript, cpp, cmake, bedrock or levilauncher.")))),
        )
    }
}

package com.nexusai.devengine

import java.io.File
import java.util.Locale
import kotlin.math.min

/** Deterministic local project analysis used by the developer tools; never sends whole repositories to a model. */
object DeveloperEngine {
    private val sourceExtensions = setOf(
        "kt", "kts", "java", "py", "js", "jsx", "ts", "tsx", "json", "xml", "yaml", "yml", "md",
        "cpp", "cc", "cxx", "c", "h", "hpp", "cs", "go", "rs", "swift", "php", "rb", "sh", "bash", "css", "html", "cmake",
    )

    fun analyzeArchitecture(root: File, maxFiles: Int = 900): String {
        require(root.isDirectory) { "not a directory: ${root.path}" }
        val files = root.walkTopDown()
            .filter { it.isFile && it.length() <= 1_000_000 }
            .filterNot { it.path.contains("/build/") || it.path.contains("/node_modules/") || it.path.contains("/.git/") }
            .take(maxFiles.coerceIn(1, 5_000))
            .toList()
        val byExt = files.groupingBy { it.extension.lowercase(Locale.ROOT).ifBlank { "(none)" } }.eachCount()
            .entries.sortedByDescending { it.value }
        val dirs = files.mapNotNull { runCatching { it.parentFile?.relativeTo(root)?.path }.getOrNull() }
            .filter { it.isNotBlank() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(12)
        val buildFiles = files.filter {
            it.name in setOf("package.json", "tsconfig.json", "CMakeLists.txt", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts", "Makefile", "Cargo.toml", "pyproject.toml", "requirements.txt", "manifest.json")
        }.map { it.relativeTo(root).path }.sorted()
        val dependencies = buildList {
            files.firstOrNull { it.name == "package.json" }?.let { f ->
                val text = f.readTextSafely()
                val dependencyBlocks = listOf("dependencies", "devDependencies").mapNotNull { key ->
                    Regex("\\\"" + key + "\\\"\\s*:\\s*\\{([^}]*)\\}").find(text)?.groupValues?.get(1)
                }
                val names = dependencyBlocks.flatMap { block ->
                    Regex("\"([^\"\\\\]+)\"\\s*:").findAll(block).map { it.groupValues[1] }.toList()
                }.distinct().take(30)
                if (names.isNotEmpty()) add("package.json names/refs: " + names.joinToString())
            }
            files.filter { it.name == "CMakeLists.txt" }.take(5).forEach { f ->
                val text = f.readTextSafely()
                val libs = Regex("target_link_libraries\\s*\\([^)]+\\)", RegexOption.IGNORE_CASE).findAll(text).take(8).map { it.value }.toList()
                val finds = Regex("find_package\\s*\\([^)]+\\)", RegexOption.IGNORE_CASE).findAll(text).take(8).map { it.value }.toList()
                if (finds.isNotEmpty() || libs.isNotEmpty()) add("${f.relativeTo(root).path}: " + (finds + libs).joinToString(" | "))
            }
            files.filter { it.name.startsWith("build.gradle") }.take(5).forEach { f ->
                val deps = f.readTextSafely().lineSequence()
                    .filter { Regex("implementation|api|compileOnly|testImplementation").containsMatchIn(it) }
                    .map { it.trim().take(140) }.take(20).toList()
                if (deps.isNotEmpty()) add("${f.relativeTo(root).path}: " + deps.joinToString(" | "))
            }
        }
        val symbols = files.filter { it.extension.lowercase(Locale.ROOT) in setOf("kt", "java", "js", "ts", "tsx", "cpp", "cc", "cxx", "h", "hpp", "py") }
            .flatMap { f -> symbolLines(f).take(8).map { f.relativeTo(root).path + ":" + it } }
            .take(80)
        val entrypoints = files.filter {
            it.name in setOf("main.js", "index.js", "index.ts", "main.ts", "main.cpp", "main.c", "Main.kt", "main.py", "CMakeLists.txt", "package.json")
        }.map { it.relativeTo(root).path }.sorted().take(40)
        val bytes = files.sumOf { it.length() }
        return buildString {
            append("architecture_report root=").append(root.absolutePath).append('\n')
            append("files_scanned=").append(files.size).append(" bytes=").append(bytes).append(" truncated=").append(files.size >= maxFiles).append('\n')
            append("languages=").append(byExt.take(16).joinToString { "${it.key}:${it.value}" }).append('\n')
            append("top_directories=").append(dirs.joinToString { "${it.key}:${it.value}" }).append('\n')
            append("build_files=").append(if (buildFiles.isEmpty()) "none detected" else buildFiles.joinToString()).append('\n')
            append("entrypoints=").append(if (entrypoints.isEmpty()) "none detected" else entrypoints.joinToString()).append('\n')
            append("dependencies=").append(if (dependencies.isEmpty()) "none detected" else dependencies.joinToString(" || ").take(1800)).append('\n')
            append("symbols_sample=\n").append(if (symbols.isEmpty()) "none detected" else symbols.joinToString("\n").take(3_000))
        }.take(7_000)
    }

    private fun symbolLines(file: File): List<Pair<Int, String>> {
        val ext = file.extension.lowercase(Locale.ROOT)
        val regex = when (ext) {
            "kt", "java" -> Regex("^\\s*(?:class|interface|object|enum class|fun|suspend fun)\\s+([A-Za-z_][A-Za-z0-9_]*)")
            "js", "ts", "tsx" -> Regex("^\\s*(?:export\\s+)?(?:async\\s+)?(?:function|class)\\s+([A-Za-z_][A-Za-z0-9_]*)|^\\s*(?:export\\s+)?(?:const|let|var)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(?:async\\s*)?(?:\\([^)]*\\)|[A-Za-z_][A-Za-z0-9_]*)\\s*=>")
            "cpp", "cc", "cxx", "h", "hpp" -> Regex("^\\s*(?:class|struct|enum(?:\\s+class)?)\\s+([A-Za-z_][A-Za-z0-9_]*)|^\\s*(?:extern\\s+\"C\"\\s+)?(?:[A-Za-z_][\\w:<>,*&~\\s]+)\\s+([A-Za-z_][A-Za-z0-9_]*)\\s*\\([^;]*\\)\\s*(?:const\\s*)?\\{?")
            "py" -> Regex("^\\s*(?:def|class)\\s+([A-Za-z_][A-Za-z0-9_]*)")
            else -> return emptyList()
        }
        return runCatching {
            file.readLines(Charsets.UTF_8).mapIndexedNotNull { index, line ->
                val m = regex.find(line) ?: return@mapIndexedNotNull null
                val name = m.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: return@mapIndexedNotNull null
                (index + 1) to "$name ${line.trim().take(120)}"
            }
        }.getOrDefault(emptyList())
    }

    fun shellQuote(path: String): String = "'" + path.replace("'", "'\\''") + "'"

    fun environmentProbeCommand(): String = buildString {
        append("for c in node npm npx eslint typescript-language-server tsc clang clang++ cmake ninja readelf llvm-readelf nm tree-sitter java kotlinc python3 git; do ")
        append("if command -v \"\$c\" >/dev/null 2>&1; then printf '%s=' \"\$c\"; command -v \"\$c\"; else echo \"\$c=missing\"; fi; done; ")
        append("echo '--- versions ---'; ")
        append("node --version 2>/dev/null || true; npm --version 2>/dev/null || true; clang++ --version 2>/dev/null | head -1 || true; cmake --version 2>/dev/null | head -1 || true; readelf --version 2>/dev/null | head -1 || true")
    }

    fun jsValidateCommand(root: File, mode: String): String {
        val q = shellQuote(root.absolutePath)
        val runSyntax = mode == "auto" || mode == "syntax"
        val runTests = mode == "auto" || mode == "test"
        val runBuild = mode == "build" || mode == "auto"
        val runLint = mode == "eslint" || mode == "auto"
        return buildString {
            append("cd ").append(q).append(" && status=0; echo 'javascript_validation mode=").append(mode).append("'; ")
            append("if ! command -v node >/dev/null 2>&1; then echo 'ERROR: node not installed in Termux'; exit 127; fi; ")
            if (runSyntax) {
                append("echo '--- node --check (.js only) ---'; count=0; while IFS= read -r -d '' f; do count=\$((count+1)); node --check \"\$f\" || status=1; done < <(find . -path './node_modules' -prune -o -name '*.js' -type f -print0 | head -z -n 40); echo \"checked_js_files=\$count\"; ")
            }
            append("if [ -f tsconfig.json ]; then echo '--- typescript ---'; if command -v npx >/dev/null 2>&1; then npx --no-install tsc --noEmit || status=1; else echo 'npx missing'; status=1; fi; else echo 'tsconfig.json absent: TypeScript compiler validation skipped'; fi; ")
            if (runLint) {
                append("echo '--- eslint ---'; if ls .eslintrc* eslint.config.* >/dev/null 2>&1; then npx --no-install eslint . || status=1; else echo 'ESLint config absent: skipped (not invented)'; fi; ")
            }
            if (runTests) {
                append("echo '--- npm test ---'; if [ -f package.json ] && grep -q '\"test\"[[:space:]]*:' package.json; then npm test || status=1; else echo 'package.json test script absent: skipped'; fi; ")
            }
            if (runBuild) {
                append("echo '--- npm build ---'; if [ -f package.json ] && grep -q '\"build\"[[:space:]]*:' package.json; then npm run build || status=1; else echo 'package.json build script absent: skipped'; fi; ")
            }
            append("exit \$status")
        }
    }

    fun cppValidateCommand(root: File, mode: String): String {
        val q = shellQuote(root.absolutePath)
        val build = mode == "build" || mode == "auto"
        return buildString {
            append("cd ").append(q).append(" && status=0; echo 'cpp_validation mode=").append(mode).append("'; ")
            append("CXX=''; if command -v clang++ >/dev/null 2>&1; then CXX=clang++; elif command -v g++ >/dev/null 2>&1; then CXX=g++; else echo 'ERROR: neither clang++ nor g++ installed'; exit 127; fi; echo \"compiler=\$CXX\"; ")
            if (mode == "auto" || mode == "syntax") {
                append("echo '--- syntax-only compile ---'; count=0; while IFS= read -r -d '' f; do count=\$((count+1)); echo \"checking \$f\"; \"\$CXX\" -std=c++17 -fsyntax-only \"\$f\" || status=1; done < <(find . -path './build*' -prune -o \\( -name '*.cpp' -o -name '*.cc' -o -name '*.cxx' \\) -type f -print0 | head -z -n 30); echo \"checked_cpp_files=\$count\"; ")
            }
            if (build) {
                append("echo '--- cmake build ---'; if [ -f CMakeLists.txt ] || [ -f native/CMakeLists.txt ]; then src='.'; [ -f native/CMakeLists.txt ] && src='native'; if command -v cmake >/dev/null 2>&1; then gen='Unix Makefiles'; command -v ninja >/dev/null 2>&1 && gen='Ninja'; cmake -S \"\$src\" -B build-nexus -G \"\$gen\" -DCMAKE_BUILD_TYPE=Release || status=1; cmake --build build-nexus || status=1; else echo 'cmake missing: build skipped'; status=1; fi; else echo 'CMakeLists.txt absent: build skipped'; fi; ")
            }
            append("exit \$status")
        }
    }

    fun nativeInfoCommand(path: File): String {
        val q = shellQuote(path.absolutePath)
        return "test -f $q && echo '--- file ---' && file $q && echo '--- sha256 ---' && sha256sum $q && " +
            "echo '--- elf header ---' && (readelf -h $q 2>/dev/null | grep -E 'Class:|Type:|Machine:|Entry point' || echo 'readelf header unavailable') && " +
            "echo '--- needed libraries ---' && (readelf -d $q 2>/dev/null | grep NEEDED || echo 'no dynamic dependencies or readelf unavailable') && " +
            "echo '--- exported/named symbols sample ---' && (readelf -Ws $q 2>/dev/null | grep -E 'opua_|entry|JNI|main' | head -40 || nm -D $q 2>/dev/null | head -40 || echo 'symbols unavailable')"
    }


    /** Evidence-preserving native crash extraction; it never invents a root cause or symbol. */
    fun analyzeNativeCrash(crashText: String): String {
        val text = crashText.take(120_000)
        require(text.isNotBlank()) { "crash text is empty" }
        val signal = Regex("(?i)\\b(SIGSEGV|SIGABRT|SIGILL|SIGBUS|SIGFPE|SIGTRAP)\\b").find(text)?.value?.uppercase()
        val abortMessage = Regex("(?i)abort message[:\\s]+([^\\n]+)").find(text)?.groupValues?.get(1)?.trim()
        val faultAddr = Regex("(?i)fault addr(?:ess)?\\s+((?:0x)?[0-9a-f]+)").find(text)?.groupValues?.get(1)
        val frames = text.lineSequence().filter { line ->
            line.contains(".so") && (Regex("#\\d+").containsMatchIn(line) || line.contains(" pc ") || line.contains("backtrace", true))
        }.map { it.trim().take(240) }.distinct().take(40).toList()
        val binaries = frames.flatMap { Regex("([^\\s]+\\.so(?:\\.[0-9]+)*)").findAll(it).map { m -> m.groupValues[1].substringAfterLast('/').removeSuffix("\"").removeSuffix(")").removeSuffix(",") }.toList() }.distinct()
        val pcs = frames.flatMap { Regex("(?:pc|offset)\\s+((?:0x)?[0-9a-fA-F]+)").findAll(it).map { m -> m.groupValues[1] }.toList() }.distinct().take(20)
        return buildString {
            append("native_crash_analysis\n")
            append("signal=").append(signal ?: "not identified in supplied text").append('\n')
            append("fault_address=").append(faultAddr ?: "not identified").append('\n')
            append("abort_message=").append(abortMessage ?: "not identified").append('\n')
            append("native_binaries=").append(if (binaries.isEmpty()) "none extracted" else binaries.joinToString()).append('\n')
            append("pc_offsets=").append(if (pcs.isEmpty()) "none extracted" else pcs.joinToString()).append('\n')
            append("frames:\n").append(if (frames.isEmpty()) "no native frames extracted" else frames.joinToString("\n")).append('\n')
            append("next_verified_steps: run dev_native_so_info for the implicated .so; if unstripped symbols exist use addr2line/llvm-symbolizer locally with the exact matching binary and PC offset; compare ELF Machine/ABI with the device before attributing an ABI crash. Root cause is not inferred without symbols/logs.")
        }.take(8_000)
    }

    fun specialistKnowledge(topic: String): String {
        return when (topic.trim().lowercase()) {
            "javascript", "js", "typescript", "ts", "node" -> """
                JavaScript/TypeScript validated procedure:
                1. Inspect package.json, tsconfig.json and existing scripts before choosing commands.
                2. Use node --check only for JavaScript syntax; TypeScript requires tsc --noEmit with the project's own tsconfig.
                3. Run ESLint only when an ESLint config exists; do not invent project lint rules.
                4. Prefer npm test / npm run build only when those scripts are declared.
                5. Report exact command, exit code and stderr; never infer success from absence of output.
                Useful official documentation entry points: nodejs.org/api, typescriptlang.org/docs, eslint.org/docs.
            """.trimIndent()
            "c++", "cpp", "c", "cmake", "ndk", "native" -> """
                C/C++ native validated procedure:
                1. Inspect CMakeLists.txt, compile flags, include paths and existing source before editing.
                2. Use clang++/g++ -fsyntax-only for fast feedback, then configure/build with CMake when a project file exists.
                3. For Android/ARM64, verify ABI, ELF machine, exported symbols and NEEDED libraries with readelf/nm; host x86_64 output is not evidence of ARM64 compatibility.
                4. Crashes require exact signal/backtrace/logcat or test output; symbols and APIs must come from verified headers/source, never guesses.
                Useful documentation entry points: cmake.org/documentation, clang.llvm.org/docs, developer.android.com/ndk.
            """.trimIndent()
            "bedrock", "minecraft", "mcaddon" -> """
                Minecraft Bedrock validated procedure:
                1. Behavior/Resource Pack manifests must use unique UUIDs and valid format/module versions required by the target game documentation.
                2. Validate JSON syntax and archive structure before packaging .mcaddon.
                3. Script API imports and versions must match the official Microsoft documentation/version selected by the user; do not invent APIs.
                4. A packaged .mcaddon is structural evidence only; in-game behavior requires device testing.
                Official documentation entry point: learn.microsoft.com/minecraft/creator.
            """.trimIndent()
            "levilauncher", "levi", "preloader" -> """
                LeviLauncher/Preloader native-mod caution:
                NEXUS does not invent loader ABI, exported symbol names or SDK contracts. Use only SDK headers/documentation/source present in the project or officially supplied by the user. A generic .so scaffold proves C++ compilation, not LeviLauncher runtime compatibility. Verify ARM64 ELF machine, exported symbols, dependencies and loader documentation before claiming compatibility.
            """.trimIndent()
            else -> "Unknown topic '$topic'. Available: javascript, typescript, cpp, cmake, bedrock, levilauncher."
        }
    }

    private fun File.readTextSafely(maxChars: Int = 300_000): String =
        runCatching { inputStream().bufferedReader().use { it.readText().take(maxChars) } }.getOrDefault("")
}

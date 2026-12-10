package com.nexusai.files

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

@Serializable
data class FileEditOp(
    val path: String,
    val oldText: String,
    val newText: String,
    val replaceAll: Boolean = false,
)

@Serializable
data class BackupEntry(
    val id: String,
    val label: String,
    val createdAtMs: Long,
    val files: List<String>,
)

@Serializable
data class ProjectAnalysis(
    val rootPath: String,
    val totalFiles: Int,
    val totalBytes: Long,
    val languages: Map<String, Int>,
    val buildSystems: List<String>,
    val dependencies: List<String>,
    val entryPoints: List<String>,
    val isMinecraftBedrockAddon: Boolean = false,
)

/**
 * Advanced root-confined file operations complementing [FileTools]:
 * multi-file reading/editing, recursive content/regex/symbol search, unified diff & patch,
 * zip/unzip (with Zip-Slip protection), project structure & dependency analysis, versioned
 * backups/restore, syntax validation, and authorized directory roots.
 */
class AdvancedFileTools(
    primaryRoot: File,
    extraRoots: List<File> = emptyList(),
    private val backupDirName: String = ".NexusAIBackups",
    private val storagePrefix: String = "/storage/emulated/0",
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val primary: File = primaryRoot.canonicalFile
    private val authorizedRoots = LinkedHashSet<File>().apply {
        add(primary)
        extraRoots.forEach { add(it.canonicalFile) }
    }
    private val backupDir: File = File(primary, backupDirName)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val stampFormat = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS").withZone(ZoneId.systemDefault())

    fun addAuthorizedRoot(dir: File) {
        val canon = dir.canonicalFile
        if (!canon.isDirectory) throw FileToolException("not a directory: ${dir.path}")
        authorizedRoots.add(canon)
    }

    fun authorizedRoots(): List<String> = authorizedRoots.map { it.path }

    /** Reads a slice of a text file with 1-based line numbers; safe for very large files. */
    fun readFile(path: String, startLine: Int = 1, maxLines: Int = 250, maxChars: Int = 24_000): String {
        if (startLine < 1) throw FileToolException("startLine must be >= 1")
        if (maxLines < 1) throw FileToolException("maxLines must be >= 1")
        val f = resolveExistingFile(path)
        val out = StringBuilder()
        var lineNo = 0
        var emitted = 0
        var truncatedChars = false
        f.bufferedReader(StandardCharsets.UTF_8).useLines { seq ->
            for (line in seq) {
                lineNo++
                if (lineNo < startLine) continue
                if (emitted < maxLines && !truncatedChars) {
                    val formatted = "$lineNo\t$line\n"
                    if (out.length + formatted.length > maxChars) {
                        truncatedChars = true
                    } else {
                        out.append(formatted)
                        emitted++
                    }
                }
            }
        }
        val header = buildString {
            append("# ").append(display(f))
            append(" (lines ").append(startLine).append("..").append((startLine + emitted - 1).coerceAtLeast(startLine))
            append(" of ").append(lineNo).append(", ").append(f.length()).append(" bytes)")
            if (startLine + emitted - 1 < lineNo) append(" [more lines follow]")
            if (truncatedChars) append(" [char limit reached]")
        }
        return if (out.isEmpty()) "$header\n(empty or startLine past EOF)" else "$header\n$out"
    }

    fun readMultiple(paths: List<String>, maxLinesPerFile: Int = 120): String {
        if (paths.isEmpty()) throw FileToolException("paths is empty")
        return paths.joinToString("\n\n") { p ->
            try {
                readFile(p, startLine = 1, maxLines = maxLinesPerFile, maxChars = 10_000)
            } catch (e: FileToolException) {
                "# $p\nERROR: ${e.message}"
            }
        }
    }

    fun writeFile(path: String, content: String, createBackup: Boolean = true): String {
        val f = resolve(path)
        if (f.isDirectory) throw FileToolException("path is a directory: $path")
        var backupNote = ""
        if (createBackup && f.exists()) {
            val bid = backupSingle(f, "write")
            backupNote = " (backup: $bid)"
        }
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, ".${f.name}.tmp-${now()}")
        tmp.writeText(content, StandardCharsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(content, StandardCharsets.UTF_8)
            tmp.delete()
        }
        val lines = if (content.isEmpty()) 0 else content.count { it == '\n' } + 1
        return "wrote ${display(f)} (${content.toByteArray(StandardCharsets.UTF_8).size} bytes, $lines lines)$backupNote"
    }

    fun editFile(path: String, oldText: String, newText: String, replaceAll: Boolean = false, createBackup: Boolean = true): String {
        if (oldText.isEmpty()) throw FileToolException("oldText must not be empty")
        if (oldText == newText) throw FileToolException("oldText and newText are identical")
        val f = resolveExistingFile(path)
        val original = readBoundedText(f, requireUtf8 = true)
        val occurrences = countOccurrences(original, oldText)
        if (occurrences == 0) throw FileToolException("oldText not found in ${display(f)}")
        if (!replaceAll && occurrences > 1) {
            throw FileToolException("oldText appears $occurrences times in ${display(f)}; provide more context or set replaceAll=true")
        }
        val replacedCount = if (replaceAll) occurrences else 1
        requireEditResultWithinLimit(original.length, oldText.length, newText.length, replacedCount, display(f))
        val updated = if (replaceAll) original.replace(oldText, newText) else original.replaceFirst(oldText, newText)
        val backupId = if (createBackup) backupSingle(f, "edit") else null
        f.writeText(updated, StandardCharsets.UTF_8)
        return "edited ${display(f)}: replaced $replacedCount occurrence(s)" + (backupId?.let { " (backup: $it)" } ?: "")
    }

    /** Applies multiple edits across one or more files transactionally; rolls back all files if any edit fails. */
    fun multiEdit(ops: List<FileEditOp>, createBackup: Boolean = true): String {
        if (ops.isEmpty()) throw FileToolException("edits list is empty")
        val snapshots = LinkedHashMap<File, String>()
        val targetFiles = ops.map { resolveExistingFile(it.path) }.distinct()
        for (f in targetFiles) snapshots[f] = readBoundedText(f, requireUtf8 = true)
        val working = LinkedHashMap(snapshots)
        val summary = ArrayList<String>()
        var writesStarted = false
        try {
            for ((idx, op) in ops.withIndex()) {
                if (op.oldText.isEmpty()) throw FileToolException("edit #${idx + 1}: oldText must not be empty")
                val f = resolveExistingFile(op.path)
                val current = working[f]!!
                val count = countOccurrences(current, op.oldText)
                if (count == 0) throw FileToolException("edit #${idx + 1}: oldText not found in ${display(f)}")
                if (!op.replaceAll && count > 1) {
                    throw FileToolException("edit #${idx + 1}: oldText matched $count times in ${display(f)}")
                }
                val replacementCount = if (op.replaceAll) count else 1
                requireEditResultWithinLimit(current.length, op.oldText.length, op.newText.length, replacementCount, display(f))
                working[f] = if (op.replaceAll) current.replace(op.oldText, op.newText) else current.replaceFirst(op.oldText, op.newText)
                summary += "${display(f)} (${replacementCount}x)"
            }
            val backupId = if (createBackup) backupResolved(targetFiles, "multi-edit") else null
            writesStarted = true
            for ((f, text) in working) f.writeText(text, StandardCharsets.UTF_8)
            return "applied ${ops.size} edit(s) across ${targetFiles.size} file(s): ${summary.joinToString(", ")}" +
                (backupId?.let { " (backup: $it)" } ?: "")
        } catch (e: Exception) {
            if (writesStarted) {
                for ((f, text) in snapshots) {
                    runCatching { f.writeText(text, StandardCharsets.UTF_8) }
                }
            }
            throw if (e is FileToolException) e else FileToolException("multi-edit failed: ${e.message}")
        }
    }

    /** Recursive content search (literal or regex) with optional glob filter. */
    fun grepContent(
        pattern: String,
        under: String = "",
        fileGlob: String? = null,
        useRegex: Boolean = true,
        caseSensitive: Boolean = false,
        maxMatches: Int = 100,
    ): String {
        if (pattern.isBlank()) throw FileToolException("pattern is empty")
        val root = resolve(under)
        if (!root.exists()) throw FileToolException("not found: $under")
        val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        val matcher = try {
            if (useRegex) Regex(pattern, options) else Regex(Regex.escape(pattern), options)
        } catch (e: Exception) {
            throw FileToolException("invalid regex: ${e.message}")
        }
        val globMatcher = fileGlob?.takeIf { it.isNotBlank() }?.let { globToRegex(it) }
        val hits = ArrayList<String>()
        val files = if (root.isFile) listOf(root) else walkSourceFiles(root)
        outer@ for (f in files) {
            if (globMatcher != null && !globMatcher.matches(f.name)) continue
            if (f.length() > MAX_GREP_FILE_BYTES) continue
            try {
                f.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                    var lineNo = 0
                    for (line in lines) {
                        lineNo++
                        if (matcher.containsMatchIn(line)) {
                            hits += "${display(f)}:$lineNo: ${line.trim().take(200)}"
                            if (hits.size >= maxMatches) break
                        }
                    }
                }
            } catch (_: Exception) {
                // Skip unreadable binary files
            }
            if (hits.size >= maxMatches) break@outer
        }
        if (hits.isEmpty()) return "no matches for '$pattern'"
        val tail = if (hits.size >= maxMatches) "\n... (capped at $maxMatches matches)" else ""
        return hits.joinToString("\n") + tail
    }

    /** Finds class, interface, object, function, struct, and method declarations across common languages. */
    fun findSymbols(under: String = "", query: String = "", maxResults: Int = 150): String {
        val root = resolve(under)
        if (!root.exists()) throw FileToolException("not found: $under")
        val files = if (root.isFile) listOf(root) else walkSourceFiles(root)
        val hits = ArrayList<String>()
        for (f in files) {
            if (f.extension.lowercase() !in CODE_EXTENSIONS || f.length() > MAX_GREP_FILE_BYTES) continue
            try {
                f.bufferedReader(StandardCharsets.UTF_8).useLines { lines ->
                    var lineNo = 0
                    for (line in lines) {
                        lineNo++
                        val m = SYMBOL_REGEX.find(line) ?: continue
                        val symbolName = m.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: continue
                        if (query.isBlank() || symbolName.contains(query, ignoreCase = true)) {
                            hits += "${display(f)}:$lineNo  ${line.trim().take(140)}"
                            if (hits.size >= maxResults) return@useLines
                        }
                    }
                }
            } catch (_: Exception) {
            }
            if (hits.size >= maxResults) break
        }
        return if (hits.isEmpty()) "no symbols found" else hits.joinToString("\n")
    }

    /** Produces a unified diff between two files. */
    fun diffFiles(pathA: String, pathB: String): String {
        val a = resolveExistingFile(pathA)
        val b = resolveExistingFile(pathB)
        return unifiedDiff(display(a), display(b), readBoundedText(a).lines(), readBoundedText(b).lines())
    }

    /** Applies a unified diff patch (`@@ -a,b +c,d @@` hunks) to [path] with backup. */
    fun applyPatch(path: String, unifiedPatch: String, createBackup: Boolean = true): String {
        val f = resolveExistingFile(path)
        val originalLines = readBoundedText(f, requireUtf8 = true).lines().toMutableList()
        val patchLines = unifiedPatch.lines()
        val hunks = parseHunks(patchLines)
        if (hunks.isEmpty()) throw FileToolException("no valid unified diff hunks found")

        var offset = 0
        for (hunk in hunks) {
            val startIdx = (hunk.oldStart - 1 + offset).coerceAtLeast(0)
            val expectedOld = hunk.lines.filter { it.startsWith(" ") || it.startsWith("-") }.map { it.substring(1) }
            val replacement = hunk.lines.filter { it.startsWith(" ") || it.startsWith("+") }.map { it.substring(1) }
            val actualIdx = findSlice(originalLines, expectedOld, startIdx)
                ?: throw FileToolException("patch hunk at line ${hunk.oldStart} did not match file content")
            repeat(expectedOld.size) { originalLines.removeAt(actualIdx) }
            originalLines.addAll(actualIdx, replacement)
            offset += replacement.size - expectedOld.size
        }
        val backupId = if (createBackup) backupSingle(f, "patch") else null
        f.writeText(originalLines.joinToString("\n") + "\n", StandardCharsets.UTF_8)
        return "patched ${display(f)} (${hunks.size} hunk(s))" + (backupId?.let { " (backup: $it)" } ?: "")
    }

    /** Creates a zip/mcaddon/mcpack archive from one or more files or directories. */
    fun zipFiles(sources: List<String>, outputZip: String): String {
        if (sources.isEmpty()) throw FileToolException("sources is empty")
        val outFile = resolve(outputZip)
        outFile.parentFile?.mkdirs()
        var entries = 0
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
            for (srcPath in sources) {
                val src = resolve(srcPath)
                if (!src.exists()) throw FileToolException("not found: $srcPath")
                if (src.isDirectory) {
                    src.walkTopDown().filter { it.isFile }.forEach { file ->
                        val rel = file.relativeTo(src.parentFile ?: src).path.replace(File.separatorChar, '/')
                        addZipEntry(zos, file, rel)
                        entries++
                    }
                } else {
                    addZipEntry(zos, src, src.name)
                    entries++
                }
            }
        }
        return "created archive ${display(outFile)} ($entries file(s), ${outFile.length()} bytes)"
    }

    /** Extracts a zip/mcaddon/mcpack archive safely (guards against Zip-Slip path traversal). */
    fun unzipFile(zipPath: String, destDir: String): String {
        val archive = resolveExistingFile(zipPath)
        val dest = resolve(destDir)
        dest.mkdirs()
        val canonDest = dest.canonicalFile
        var extracted = 0
        ZipInputStream(BufferedInputStream(FileInputStream(archive))).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val out = File(canonDest, entry.name).canonicalFile
                if (!out.path.startsWith(canonDest.path + File.separator) && out != canonDest) {
                    throw FileToolException("blocked Zip-Slip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { fos -> zis.copyTo(fos) }
                    extracted++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return "extracted $extracted file(s) from ${display(archive)} to ${display(dest)}"
    }

    /** Analyzes a project directory: languages, build systems, dependencies, entry points, Bedrock add-on detection. */
    fun analyzeProject(dirPath: String = ""): ProjectAnalysis {
        val dir = resolve(dirPath)
        if (!dir.isDirectory) throw FileToolException("not a directory: $dirPath")
        val langCounts = LinkedHashMap<String, Int>()
        val buildSystems = LinkedHashSet<String>()
        val deps = LinkedHashSet<String>()
        val entryPoints = ArrayList<String>()
        var totalFiles = 0
        var totalBytes = 0L
        var isBedrock = false

        for (f in walkSourceFiles(dir)) {
            totalFiles++
            totalBytes += f.length()
            val ext = f.extension.lowercase()
            EXT_TO_LANG[ext]?.let { lang -> langCounts[lang] = (langCounts[lang] ?: 0) + 1 }
            val name = f.name
            when (name) {
                "build.gradle.kts", "build.gradle" -> {
                    buildSystems += "Gradle"
                    extractGradleDeps(f, deps)
                }
                "package.json" -> {
                    buildSystems += "Node/npm"
                    extractPackageJsonDeps(f, deps)
                }
                "pyproject.toml", "requirements.txt" -> {
                    buildSystems += "Python"
                    extractPythonDeps(f, deps)
                }
                "CMakeLists.txt" -> buildSystems += "CMake (C/C++)"
                "Cargo.toml" -> buildSystems += "Cargo (Rust)"
                "AndroidManifest.xml" -> {
                    buildSystems += "Android"
                    entryPoints += display(f)
                }
                "manifest.json" -> {
                    val txt = if (f.length() > MAX_EDIT_FILE_BYTES) "" else runCatching { f.readText(StandardCharsets.UTF_8) }.getOrDefault("")
                    if (txt.contains("\"format_version\"") && txt.contains("\"modules\"")) {
                        isBedrock = true
                        buildSystems += "Minecraft Bedrock Add-on"
                        entryPoints += display(f)
                    }
                }
                "MainActivity.kt", "MainActivity.java", "main.py", "index.ts", "index.js", "main.cpp", "CMakeLists.txt" -> {
                    if (entryPoints.size < 20) entryPoints += display(f)
                }
            }
            if (ext == "so" || ext == "mcaddon" || ext == "mcpack") {
                if (ext == "mcaddon" || ext == "mcpack") isBedrock = true
                if (entryPoints.size < 20) entryPoints += display(f)
            }
        }
        return ProjectAnalysis(
            rootPath = display(dir).ifEmpty { "/" },
            totalFiles = totalFiles,
            totalBytes = totalBytes,
            languages = langCounts.entries.sortedByDescending { it.value }.associate { it.key to it.value },
            buildSystems = buildSystems.toList(),
            dependencies = deps.take(60),
            entryPoints = entryPoints,
            isMinecraftBedrockAddon = isBedrock,
        )
    }

    /** Creates a versioned backup of [paths] under `.NexusAIBackups/<id>/`. */
    fun backupFiles(paths: List<String>, label: String = "manual"): BackupEntry {
        if (paths.isEmpty()) throw FileToolException("paths is empty")
        val resolved = paths.map { resolveExistingFile(it) }
        val id = backupResolved(resolved, label)
        return BackupEntry(id, label, now(), resolved.map { display(it) })
    }

    fun listBackups(): List<BackupEntry> {
        if (!backupDir.isDirectory) return emptyList()
        return backupDir.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.name }?.mapNotNull { dir ->
            val meta = File(dir, ".meta.json")
            if (meta.isFile) runCatching { json.decodeFromString<BackupEntry>(meta.readText()) }.getOrNull()
            else BackupEntry(dir.name, "backup", dir.lastModified(), emptyList())
        }.orEmpty()
    }

    fun restoreBackup(backupId: String): String {
        val cleanId = backupId.trim()
        if (cleanId.contains("/") || cleanId.contains("\\") || cleanId.contains("..")) {
            throw FileToolException("invalid backup id: $backupId")
        }
        val dir = File(backupDir, cleanId)
        if (!dir.isDirectory) throw FileToolException("backup not found: $backupId")
        val metaFile = File(dir, ".meta.json")
        val entry = if (metaFile.isFile) json.decodeFromString<BackupEntry>(metaFile.readText()) else null
        var restored = 0
        dir.walkTopDown().filter { it.isFile && it.name != ".meta.json" }.forEach { backed ->
            val rel = backed.relativeTo(dir).path
            val target = File(primary, rel)
            target.parentFile?.mkdirs()
            backed.copyTo(target, overwrite = true)
            restored++
        }
        return "restored $restored file(s) from backup $cleanId" + (entry?.let { " (${it.label})" } ?: "")
    }

    /** Validates syntax of JSON, XML, or balanced delimiters for code files. */
    fun validateSyntax(path: String): String {
        val f = resolveExistingFile(path)
        val text = readBoundedText(f)
        return when (f.extension.lowercase()) {
            "json", "mcmeta" -> try {
                json.parseToJsonElement(text)
                "OK: valid JSON (${display(f)})"
            } catch (e: Exception) {
                "SYNTAX ERROR in JSON ${display(f)}: ${e.message}"
            }
            "xml" -> try {
                val dbf = DocumentBuilderFactory.newInstance()
                dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                dbf.setFeature("http://xml.org/sax/features/external-general-entities", false)
                dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                dbf.isXIncludeAware = false
                dbf.isExpandEntityReferences = false
                dbf.newDocumentBuilder().parse(text.byteInputStream(StandardCharsets.UTF_8))
                "OK: valid XML (${display(f)})"
            } catch (e: Exception) {
                "SYNTAX ERROR in XML ${display(f)}: ${e.message}"
            }
            else -> checkBalancedDelimiters(display(f), text)
        }
    }

    // --- internal helpers ---

    private fun backupSingle(file: File, label: String): String = backupResolved(listOf(file), label)

    private fun backupResolved(files: List<File>, label: String): String {
        val baseId = "${stampFormat.format(Instant.ofEpochMilli(now()))}-${label.replace(Regex("[^A-Za-z0-9_-]"), "_")}"
        var id = baseId
        var dir = File(backupDir, id)
        var suffix = 2
        while (dir.exists()) {
            id = "$baseId-$suffix"
            dir = File(backupDir, id)
            suffix++
        }
        dir.mkdirs()
        for (f in files) {
            if (!f.isFile) continue
            val rel = display(f).trimStart('/')
            val dest = File(dir, rel)
            dest.parentFile?.mkdirs()
            f.copyTo(dest, overwrite = true)
        }
        val entry = BackupEntry(id, label, now(), files.map { display(it) })
        File(dir, ".meta.json").writeText(json.encodeToString(BackupEntry.serializer(), entry))
        return id
    }

    fun resolve(path: String): File {
        val p = path.trim()
        // Allow direct absolute path if inside any authorized root
        val candidate = when {
            p.isEmpty() -> primary
            p == storagePrefix -> primary
            p.startsWith("$storagePrefix/") -> File(primary, p.substring(storagePrefix.length + 1))
            File(p).isAbsolute -> File(p)
            else -> File(primary, p)
        }
        val canon = try {
            candidate.canonicalFile
        } catch (e: Exception) {
            throw FileToolException("invalid path: $path")
        }
        if (authorizedRoots.none { root -> canon == root || canon.path.startsWith(root.path + File.separator) }) {
            throw FileToolException("path is outside authorized roots: $path")
        }
        return canon
    }

    private fun resolveExistingFile(path: String): File {
        val f = resolve(path)
        if (!f.exists()) throw FileToolException("not found: $path")
        if (!f.isFile) throw FileToolException("not a file: $path")
        return f
    }

    private fun display(f: File): String {
        if (f == primary) return ""
        if (f.path.startsWith(primary.path + File.separator)) {
            return f.path.removePrefix(primary.path + File.separator).replace(File.separatorChar, '/')
        }
        return f.path.replace(File.separatorChar, '/')
    }


    /** Reads bounded text. Mutation paths use strict UTF-8 so they never rewrite malformed bytes lossy; read-only inspection keeps the historical replacement-character decoding. */
    private fun readBoundedText(f: File, requireUtf8: Boolean = false): String {
        if (f.length() > MAX_EDIT_FILE_BYTES) {
            throw FileToolException("file is too large for exact in-memory editing (${f.length()} bytes); use paged reads and smaller targeted operations")
        }
        val bytes = f.readBytes()
        if (!requireUtf8) return String(bytes, StandardCharsets.UTF_8)
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: Exception) {
            throw FileToolException("file is not valid UTF-8 for exact in-memory editing: ${display(f)}; convert it explicitly before editing")
        }
    }

    private fun insideRoots(f: File): Boolean {
        val canon = runCatching { f.canonicalFile }.getOrNull() ?: return false
        return authorizedRoots.any { root -> canon == root || canon.path.startsWith(root.path + File.separator) }
    }

    private fun walkSourceFiles(dir: File): List<File> {
        val out = ArrayList<File>()
        fun walk(d: File) {
            val children = d.listFiles() ?: return
            for (c in children.sortedBy { it.name.lowercase() }) {
                if (!insideRoots(c)) continue
                if (c.isDirectory) {
                    if (c.name in IGNORED_DIRS || c == backupDir) continue
                    walk(c)
                } else if (c.isFile) {
                    out += c
                }
            }
        }
        walk(dir)
        return out
    }

    private fun countOccurrences(text: String, sub: String): Int {
        var count = 0
        var idx = 0
        while (true) {
            val found = text.indexOf(sub, idx)
            if (found < 0) return count
            count++
            idx = found + sub.length
        }
    }

    /** Rejects edit plans whose expanded in-memory result would exceed the exact-edit text budget before allocating it. */
    private fun requireEditResultWithinLimit(currentLength: Int, oldLength: Int, newLength: Int, replacements: Int, label: String) {
        val resultLength = currentLength.toLong() - replacements.toLong() * oldLength + replacements.toLong() * newLength
        if (resultLength > MAX_EDIT_RESULT_CHARS) {
            throw FileToolException("edit in $label would expand text to $resultLength characters (limit $MAX_EDIT_RESULT_CHARS); use smaller targeted edits")
        }
    }

    private fun addZipEntry(zos: ZipOutputStream, file: File, entryName: String) {
        if (!insideRoots(file)) throw FileToolException("blocked archive entry outside authorized roots: ${file.path}")
        zos.putNextEntry(ZipEntry(entryName))
        FileInputStream(file).use { it.copyTo(zos) }
        zos.closeEntry()
    }

    private fun extractGradleDeps(file: File, out: MutableSet<String>) {
        val regex = Regex("""(?:implementation|api|testImplementation|ksp|kapt)\s*\(\s*["']([^"']+)["']\s*\)""")
        runCatching { file.readText() }.getOrNull()?.let { text ->
            regex.findAll(text).forEach { out += it.groupValues[1] }
        }
    }

    private fun extractPackageJsonDeps(file: File, out: MutableSet<String>) {
        val regex = Regex(""""([@a-zA-Z0-9._/-]+)"\s*:\s*"[\^~>=<0-9][^"]*"""")
        runCatching { file.readText() }.getOrNull()?.let { text ->
            regex.findAll(text).forEach { m ->
                val name = m.groupValues[1]
                if (name != "version" && name != "node") out += name
            }
        }
    }

    private fun extractPythonDeps(file: File, out: MutableSet<String>) {
        runCatching { file.readLines() }.getOrNull()?.forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && !trimmed.startsWith("#") && !trimmed.startsWith("[")) {
                val dep = trimmed.substringBefore("==").substringBefore(">=").substringBefore("<=").trim('"', '\'', ',', ' ')
                if (dep.matches(Regex("[A-Za-z0-9_.-]+"))) out += dep
            }
        }
    }

    private fun checkBalancedDelimiters(name: String, text: String): String {
        val stack = ArrayDeque<Pair<Char, Int>>()
        var inSingle = false
        var inDouble = false
        var escaped = false
        var line = 1
        for (ch in text) {
            if (ch == '\n') {
                line++
                escaped = false
                continue
            }
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && (inSingle || inDouble)) {
                escaped = true
                continue
            }
            if (ch == '"' && !inSingle) {
                inDouble = !inDouble
                continue
            }
            if (ch == '\'' && !inDouble) {
                inSingle = !inSingle
                continue
            }
            if (inSingle || inDouble) continue
            when (ch) {
                '(', '[', '{' -> stack.addLast(ch to line)
                ')', ']', '}' -> {
                    val expected = when (ch) {
                        ')' -> '('
                        ']' -> '['
                        else -> '{'
                    }
                    if (stack.isEmpty() || stack.last().first != expected) {
                        return "SYNTAX WARNING in $name: unmatched '$ch' at line $line"
                    }
                    stack.removeLast()
                }
            }
        }
        if (stack.isNotEmpty()) {
            val (open, openLine) = stack.last()
            return "SYNTAX WARNING in $name: unclosed '$open' opened at line $openLine"
        }
        return "OK: balanced delimiters ($name, $line lines)"
    }

    private data class Hunk(val oldStart: Int, val lines: List<String>)

    private fun parseHunks(lines: List<String>): List<Hunk> {
        val headerRegex = Regex("""^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@.*""")
        val hunks = ArrayList<Hunk>()
        var currentStart: Int? = null
        var currentLines = ArrayList<String>()
        for (line in lines) {
            val m = headerRegex.matchEntire(line)
            if (m != null) {
                currentStart?.let { hunks += Hunk(it, currentLines) }
                currentStart = m.groupValues[1].toInt()
                currentLines = ArrayList()
            } else if (currentStart != null && (line.startsWith(" ") || line.startsWith("+") || line.startsWith("-"))) {
                currentLines += line
            }
        }
        currentStart?.let { hunks += Hunk(it, currentLines) }
        return hunks
    }

    private fun findSlice(lines: List<String>, expected: List<String>, hintIndex: Int): Int? {
        if (expected.isEmpty()) return hintIndex.coerceIn(0, lines.size)
        fun matchesAt(idx: Int): Boolean {
            if (idx < 0 || idx + expected.size > lines.size) return false
            for (i in expected.indices) {
                if (lines[idx + i] != expected[i]) return false
            }
            return true
        }
        if (matchesAt(hintIndex)) return hintIndex
        for (delta in 1..25) {
            if (matchesAt(hintIndex - delta)) return hintIndex - delta
            if (matchesAt(hintIndex + delta)) return hintIndex + delta
        }
        for (i in 0..(lines.size - expected.size)) {
            if (matchesAt(i)) return i
        }
        return null
    }

    private fun unifiedDiff(nameA: String, nameB: String, a: List<String>, b: List<String>): String {
        if (a == b) return "(no differences between $nameA and $nameB)"
        val sb = StringBuilder()
        sb.append("--- ").append(nameA).append('\n')
        sb.append("+++ ").append(nameB).append('\n')
        val max = maxOf(a.size, b.size)
        var i = 0
        while (i < max) {
            val la = a.getOrNull(i)
            val lb = b.getOrNull(i)
            if (la != lb) {
                val start = (i - 2).coerceAtLeast(0)
                var end = i
                while (end < max && (a.getOrNull(end) != b.getOrNull(end) || end - i < 2)) end++
                val stop = (end + 2).coerceAtMost(max)
                sb.append("@@ -${start + 1} +${start + 1} @@\n")
                for (k in start until stop) {
                    val ak = a.getOrNull(k)
                    val bk = b.getOrNull(k)
                    if (ak == bk && ak != null) {
                        sb.append(' ').append(ak).append('\n')
                    } else {
                        if (ak != null) sb.append('-').append(ak).append('\n')
                        if (bk != null) sb.append('+').append(bk).append('\n')
                    }
                }
                i = stop
            } else {
                i++
            }
        }
        return sb.toString()
    }

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        for (c in glob) {
            when (c) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                '.', '(', ')', '+', '|', '^', '$', '@', '%', '[', ']', '{', '}', '\\' -> sb.append('\\').append(c)
                else -> sb.append(c)
            }
        }
        sb.append('$')
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    companion object {
        private const val MAX_GREP_FILE_BYTES = 2 * 1024 * 1024L
        private const val MAX_EDIT_FILE_BYTES = 2 * 1024 * 1024L
        private const val MAX_EDIT_RESULT_CHARS = 2 * 1024 * 1024L
        private val IGNORED_DIRS = setOf(".git", ".gradle", "build", "node_modules", "__pycache__", ".venv", "venv", ".idea", "dist", ".NexusAITrash", ".NexusAIBackups")
        private val CODE_EXTENSIONS = setOf("kt", "kts", "java", "py", "js", "mjs", "cjs", "ts", "tsx", "jsx", "c", "h", "cpp", "hpp", "cc", "rs", "go", "sh")
        private val SYMBOL_REGEX = Regex(
            """^\s*(?:(?:public|private|protected|internal|open|abstract|sealed|data|inline|suspend|override|static|final|export|default|async)\s+)*(?:class|interface|object|enum\s+class|fun|function|def|struct|namespace)\s+([A-Za-z_][A-Za-z0-9_]*)""",
        )
        private val EXT_TO_LANG = mapOf(
            "kt" to "Kotlin", "kts" to "Kotlin", "java" to "Java", "py" to "Python",
            "js" to "JavaScript", "mjs" to "JavaScript", "ts" to "TypeScript", "tsx" to "TypeScript",
            "cpp" to "C++", "cc" to "C++", "hpp" to "C++", "c" to "C", "h" to "C/C++",
            "json" to "JSON", "xml" to "XML", "html" to "HTML", "css" to "CSS",
            "sh" to "Shell", "md" to "Markdown", "rs" to "Rust", "go" to "Go",
        )
    }
}

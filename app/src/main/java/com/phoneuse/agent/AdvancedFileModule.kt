package com.phoneuse.agent

import com.phoneuse.files.AdvancedFileTools
import com.phoneuse.files.FileEditOp
import com.phoneuse.files.FileToolException
import com.phoneuse.model.ToolSpec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Advanced file-system tool module for reading, editing, patching, searching, zipping, analyzing,
 * backing up, and validating syntax across project files.
 */
internal class AdvancedFileModule(private val tools: AdvancedFileTools) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "read_file" -> ok(
                    tools.readFile(
                        args.requireStr("path"),
                        args.int("start_line") ?: 1,
                        args.int("max_lines") ?: 250,
                    ),
                )
                "read_files" -> ok(tools.readMultiple(strings(args, "paths"), args.int("max_lines_per_file") ?: 120))
                "write_file" -> ok(tools.writeFile(args.requireStr("path"), args.requireStr("content"), args.bool("backup") ?: true))
                "edit_file" -> ok(
                    tools.editFile(
                        args.requireStr("path"),
                        args.requireStr("old_text"),
                        args.requireStr("new_text"),
                        args.bool("replace_all") ?: false,
                        args.bool("backup") ?: true,
                    ),
                )
                "multi_edit" -> {
                    val arr = args["edits"] as? JsonArray ?: throw IllegalArgumentException("edits array required")
                    val ops = arr.map { el ->
                        val o = el as? JsonObject ?: throw IllegalArgumentException("each edit must be an object")
                        FileEditOp(
                            path = o.requireStr("path"),
                            oldText = o.requireStr("old_text"),
                            newText = o.requireStr("new_text"),
                            replaceAll = (o["replace_all"] as? JsonPrimitive)?.booleanOrNull ?: false,
                        )
                    }
                    ok(tools.multiEdit(ops, args.bool("backup") ?: true))
                }
                "grep_content" -> ok(
                    tools.grepContent(
                        pattern = args.requireStr("pattern"),
                        under = args.str("under") ?: "",
                        fileGlob = args.str("file_glob"),
                        useRegex = args.bool("regex") ?: true,
                        caseSensitive = args.bool("case_sensitive") ?: false,
                        maxMatches = args.int("max_matches") ?: 100,
                    ),
                )
                "find_symbols" -> ok(
                    tools.findSymbols(
                        under = args.str("under") ?: "",
                        query = args.str("query") ?: "",
                        maxResults = args.int("max_results") ?: 150,
                    ),
                )
                "diff_files" -> ok(tools.diffFiles(args.requireStr("path_a"), args.requireStr("path_b")))
                "apply_patch" -> ok(tools.applyPatch(args.requireStr("path"), args.requireStr("patch"), args.bool("backup") ?: true))
                "zip_files" -> ok(tools.zipFiles(strings(args, "sources"), args.requireStr("output_zip")))
                "unzip_file" -> ok(tools.unzipFile(args.requireStr("zip_path"), args.requireStr("dest_dir")))
                "analyze_project" -> {
                    val a = tools.analyzeProject(args.str("path") ?: "")
                    ok(
                        buildString {
                            append("root: ").append(a.rootPath)
                            append("\nfiles: ").append(a.totalFiles).append(" (").append(a.totalBytes).append(" bytes)")
                            append("\nbuild_systems: ").append(a.buildSystems.joinToString(", ").ifEmpty { "none detected" })
                            append("\nminecraft_bedrock_addon: ").append(a.isMinecraftBedrockAddon)
                            append("\nlanguages: ").append(a.languages.entries.joinToString(", ") { "${it.key}=${it.value}" }.ifEmpty { "none" })
                            if (a.dependencies.isNotEmpty()) append("\ndependencies: ").append(a.dependencies.joinToString(", "))
                            if (a.entryPoints.isNotEmpty()) append("\nentry_points: ").append(a.entryPoints.joinToString(", "))
                        },
                    )
                }
                "backup_files" -> {
                    val b = tools.backupFiles(strings(args, "paths"), args.str("label") ?: "manual")
                    ok("backup created: ${b.id} (${b.files.size} files)")
                }
                "restore_backup" -> ok(tools.restoreBackup(args.requireStr("backup_id")))
                "validate_syntax" -> ok(tools.validateSyntax(args.requireStr("path")))
                else -> fail("unknown tool $name")
            }
        } catch (e: FileToolException) {
            fail(e.message ?: "file error")
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        }
    }

    private fun strings(args: JsonObject, key: String): List<String> =
        (args[key] as? JsonArray)
            ?.map { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.contentOrNull ?: throw IllegalArgumentException("$key must be strings") }
            ?: throw IllegalArgumentException("$key required")

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "read_file",
                "Read a text file with line numbers (supports large files via start_line and max_lines).",
                schema(
                    required = listOf("path"),
                    props = mapOf(
                        "path" to prop("string", "File path."),
                        "start_line" to prop("integer", "1-based start line (default 1)."),
                        "max_lines" to prop("integer", "Maximum lines to read (default 250)."),
                    ),
                ),
            ),
            ToolSpec(
                "read_files",
                "Read multiple text files in one call.",
                schema(
                    required = listOf("paths"),
                    props = mapOf(
                        "paths" to buildJsonObject {
                            put("type", "array")
                            put("description", "List of file paths.")
                            putJsonObject("items") { put("type", "string") }
                        },
                        "max_lines_per_file" to prop("integer", "Max lines per file (default 120)."),
                    ),
                ),
            ),
            ToolSpec(
                "write_file",
                "Create or overwrite a text file atomically (backs up existing file by default).",
                schema(
                    required = listOf("path", "content"),
                    props = mapOf(
                        "path" to prop("string", "Target file path."),
                        "content" to prop("string", "Full file content."),
                        "backup" to prop("boolean", "Backup existing file before overwriting (default true)."),
                    ),
                ),
            ),
            ToolSpec(
                "edit_file",
                "Exact search-and-replace edit in a text file with automatic backup.",
                schema(
                    required = listOf("path", "old_text", "new_text"),
                    props = mapOf(
                        "path" to prop("string", "File path."),
                        "old_text" to prop("string", "Exact text to replace."),
                        "new_text" to prop("string", "Replacement text."),
                        "replace_all" to prop("boolean", "Replace all occurrences (default false)."),
                        "backup" to prop("boolean", "Backup before editing (default true)."),
                    ),
                ),
            ),
            ToolSpec(
                "multi_edit",
                "Apply multiple edits across one or more files transactionally (rolls back on any failure).",
                schema(
                    required = listOf("edits"),
                    props = mapOf(
                        "edits" to buildJsonObject {
                            put("type", "array")
                            put("description", "Array of {path, old_text, new_text, replace_all?} objects.")
                            putJsonObject("items") { put("type", "object") }
                        },
                        "backup" to prop("boolean", "Backup modified files (default true)."),
                    ),
                ),
            ),
            ToolSpec(
                "grep_content",
                "Recursively search file contents by regex or literal pattern.",
                schema(
                    required = listOf("pattern"),
                    props = mapOf(
                        "pattern" to prop("string", "Search pattern."),
                        "under" to prop("string", "Subdirectory or file to search."),
                        "file_glob" to prop("string", "Optional filename glob (e.g. *.kt, *.json)."),
                        "regex" to prop("boolean", "Treat pattern as regex (default true)."),
                        "case_sensitive" to prop("boolean", "Case-sensitive search (default false)."),
                        "max_matches" to prop("integer", "Max matches (default 100)."),
                    ),
                ),
            ),
            ToolSpec(
                "find_symbols",
                "Find classes, interfaces, objects, functions, and structs across source files.",
                schema(
                    required = emptyList(),
                    props = mapOf(
                        "under" to prop("string", "Directory to index."),
                        "query" to prop("string", "Optional symbol name substring."),
                        "max_results" to prop("integer", "Max symbols (default 150)."),
                    ),
                ),
            ),
            ToolSpec(
                "diff_files",
                "Compare two text files and return a unified diff.",
                schema(
                    required = listOf("path_a", "path_b"),
                    props = mapOf(
                        "path_a" to prop("string", "First file path."),
                        "path_b" to prop("string", "Second file path."),
                    ),
                ),
            ),
            ToolSpec(
                "apply_patch",
                "Apply a unified diff patch to a file with automatic backup.",
                schema(
                    required = listOf("path", "patch"),
                    props = mapOf(
                        "path" to prop("string", "Target file path."),
                        "patch" to prop("string", "Unified diff text."),
                        "backup" to prop("boolean", "Backup before patching (default true)."),
                    ),
                ),
            ),
            ToolSpec(
                "zip_files",
                "Create a ZIP / .mcaddon / .mcpack archive from files or directories.",
                schema(
                    required = listOf("sources", "output_zip"),
                    props = mapOf(
                        "sources" to buildJsonObject {
                            put("type", "array")
                            put("description", "Source files or directories.")
                            putJsonObject("items") { put("type", "string") }
                        },
                        "output_zip" to prop("string", "Output archive path."),
                    ),
                ),
            ),
            ToolSpec(
                "unzip_file",
                "Extract a ZIP / .mcaddon / .mcpack archive safely into a destination folder.",
                schema(
                    required = listOf("zip_path", "dest_dir"),
                    props = mapOf(
                        "zip_path" to prop("string", "Archive path."),
                        "dest_dir" to prop("string", "Destination folder."),
                    ),
                ),
            ),
            ToolSpec(
                "analyze_project",
                "Analyze a project folder: languages, build systems, dependencies, entry points, and Minecraft Bedrock detection.",
                schema(
                    required = emptyList(),
                    props = mapOf("path" to prop("string", "Project directory path.")),
                ),
            ),
            ToolSpec(
                "backup_files",
                "Create a versioned backup snapshot of one or more files.",
                schema(
                    required = listOf("paths"),
                    props = mapOf(
                        "paths" to buildJsonObject {
                            put("type", "array")
                            put("description", "File paths to back up.")
                            putJsonObject("items") { put("type", "string") }
                        },
                        "label" to prop("string", "Optional backup label."),
                    ),
                ),
            ),
            ToolSpec(
                "restore_backup",
                "Restore files from a previously created backup id.",
                schema(
                    required = listOf("backup_id"),
                    props = mapOf("backup_id" to prop("string", "Backup id to restore.")),
                ),
            ),
            ToolSpec(
                "validate_syntax",
                "Validate syntax of JSON, XML, or balanced code delimiters in a file.",
                schema(
                    required = listOf("path"),
                    props = mapOf("path" to prop("string", "File path to validate.")),
                ),
            ),
        )
    }
}

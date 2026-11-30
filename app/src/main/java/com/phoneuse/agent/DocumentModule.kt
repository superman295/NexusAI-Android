package com.phoneuse.agent

import com.phoneuse.documents.DocumentGenerator
import com.phoneuse.files.AdvancedFileTools
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import kotlinx.serialization.json.JsonObject
import java.io.File

/** Generates real Markdown, HTML, DOCX, PDF, XLSX, PPTX and CSV documents inside the authorized storage roots. */
internal class DocumentModule(
    private val files: AdvancedFileTools,
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        return try {
            when (name) {
                "document_generate" -> generate(args)
                "document_formats" -> ok("markdown (.md), html (.html), docx (.docx), pdf (.pdf), xlsx (.xlsx), pptx (.pptx), csv (.csv). DOCX/XLSX/PPTX are minimal Office Open XML files; PDF is text-oriented simple pagination, not a full layout engine.")
                else -> fail("unknown tool $name")
            }
        } catch (e: IllegalArgumentException) {
            fail("invalid arguments: ${e.message}")
        } catch (e: Exception) {
            fail(e.message ?: "document generation failed")
        }
    }

    private suspend fun generate(args: JsonObject): ToolResult {
        val format = DocumentGenerator.Format.parse(args.requireStr("format"))
        val title = args.requireStr("title")
        val content = args.requireStr("content")
        val requested = args.str("output_path").orEmpty()
        val relative = requested.ifBlank {
            "Documents/OpenPhoneUse/${DocumentGenerator.safeFileName(title)}-${System.currentTimeMillis()}.${format.extension}"
        }
        val output = files.resolve(relative)
        if (output.extension.isBlank()) {
            return fail("output_path must end with .${format.extension}")
        }
        if (!output.extension.equals(format.extension, true)) {
            return fail("output_path extension .${output.extension} does not match format ${format.extension}")
        }
        if (output.exists()) {
            if (!gate.confirm(RiskCategory.CHANGE, "Overwrite existing document ${output.path}? A timestamped backup copy will be kept.")) {
                return ToolResult("DECLINED by user", null, null, null)
            }
            val backup = File(output.parentFile, "${output.name}.bak-${System.currentTimeMillis()}")
            output.copyTo(backup, overwrite = false)
        }
        DocumentGenerator.write(format, title, content, output)
        audit?.record("DOCUMENT", "generate", "${format.name} ${output.path} bytes=${output.length()}")
        return ok("Generated ${format.name} document: ${output.path}\nsize_bytes=${output.length()}")
    }

    private fun ok(output: String) = ToolResult(output, null, null, null)
    private fun fail(reason: String) = ToolResult("ERROR: $reason", null, null, null)

    companion object {
        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "document_generate",
                "Generate a real document file (Markdown, HTML, DOCX, PDF, XLSX, PPTX, or CSV) from supplied content inside authorized storage. Creates directories and asks before overwriting.",
                schema(
                    required = listOf("format", "title", "content"),
                    props = mapOf(
                        "format" to prop("string", "markdown, html, docx, pdf, xlsx, pptx, or csv."),
                        "title" to prop("string", "Document title."),
                        "content" to prop("string", "Document body. Simple #/## headings are recognized for HTML/DOCX."),
                        "output_path" to prop("string", "Optional output path in authorized storage. Default: Documents/OpenPhoneUse/title-timestamp.ext."),
                    ),
                ),
            ),
            ToolSpec("document_formats", "List supported document formats and their real limitations.", schema()),
        )
    }
}

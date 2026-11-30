package com.phoneuse.agent

import com.phoneuse.files.AdvancedFileTools
import com.phoneuse.model.ToolSpec
import com.phoneuse.security.AuditLogStore
import com.phoneuse.vision.LocalOcr
import kotlinx.serialization.json.JsonObject

/** Offline OCR tool. It reads only files inside the same authorized roots as the advanced file tools. */
internal class AndroidOcrModule(
    private val files: AdvancedFileTools,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "ocr_image",
            "Recognize text offline in a local image using ML Kit on-device OCR. Input path must be inside authorized storage roots. No image is sent to a cloud OCR service.",
            schema(
                required = listOf("path"),
                props = mapOf(
                    "path" to prop("string", "Image path in authorized storage (png/jpg/jpeg/webp/bmp)."),
                    "max_chars" to prop("integer", "Maximum recognized characters returned, up to 12000."),
                ),
            ),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        if (name != "ocr_image") return ToolResult("ERROR: unknown tool $name", null, null, null)
        return try {
            val file = files.resolve(args.requireStr("path"))
            val output = LocalOcr.recognize(file, (args.int("max_chars") ?: 12_000).coerceIn(100, 12_000))
            audit?.record("OCR", "ocr_image", file.path)
            ToolResult(output, null, null, null)
        } catch (e: IllegalArgumentException) {
            ToolResult("ERROR: invalid arguments: ${e.message}", null, null, null)
        } catch (e: Exception) {
            ToolResult("ERROR: OCR failed: ${e.message ?: e.toString()}", null, null, null)
        }
    }
}

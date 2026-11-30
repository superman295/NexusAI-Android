package com.nexusai.agent

import com.nexusai.files.AdvancedFileTools
import com.nexusai.model.ToolSpec
import com.nexusai.security.AuditLogStore
import com.nexusai.security.CodeSecurityScanner
import kotlinx.serialization.json.JsonObject

/** Deterministic project security scan, bounded to authorized storage. */
internal class SecurityScanModule(
    private val files: AdvancedFileTools,
    private val audit: AuditLogStore? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "security_scan",
            "Run a deterministic static security audit over source files in an authorized project directory: hardcoded credentials, dynamic execution, weak hashes, cleartext HTTP, exported Android components and permissive modes. Findings are evidence with possible false positives.",
            schema(required = listOf("path"), props = mapOf("path" to prop("string", "Authorized project directory."))),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        if (name != "security_scan") return ToolResult("ERROR: unknown tool $name", null, null, null)
        return try {
            val root = files.resolve(args.requireStr("path"))
            audit?.record("SECURITY_SCAN", "scan", root.path)
            ToolResult(CodeSecurityScanner.scan(root), null, null, null)
        } catch (e: Exception) {
            ToolResult("ERROR: security scan failed: ${e.message ?: e.toString()}", null, null, null)
        }
    }
}

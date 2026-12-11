package com.nexusai.reverse

import com.nexusai.termux.TermuxCommandBridge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class CraftMcpToolset(val id: String, val tools: Int, val enabled: Boolean)
data class CraftMcpToolInfo(val name: String, val description: String)

data class CraftMcpCallResult(
    val success: Boolean,
    val output: String,
    val evidenceId: String = "",
    val operation: String = "",
    val isError: Boolean = false,
)

/**
 * Craft Anything's real progressive MCP protocol, reached through the authenticated localhost termux-mcp stdio proxy.
 * This bypasses NEXUS's fixed 40-tool connector cache deliberately: tools are discovered per case and offered only
 * through this curated bridge instead of being copied wholesale into model context.
 */
class CraftMcpBridge(private val termux: TermuxCommandBridge) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val initialized = HashSet<String>()
    private var nextId = 0

    suspend fun listToolsets(caseId: String, deep: Boolean): List<CraftMcpToolset> {
        val toolResult = callToolRaw(caseId, deep, "list_toolsets", buildJsonObject { })
        val text = textContent(toolResult)
        val payload = jsonObject(text) ?: throw IllegalStateException("list_toolsets returned non-JSON text")
        val root = (payload["result"] as? JsonObject) ?: payload
        val arr = root["toolsets"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            CraftMcpToolset(
                id = o.str("id"),
                tools = (o["tools"] as? JsonPrimitive)?.intOrNull ?: 0,
                enabled = (o["enabled"] as? JsonPrimitive)?.booleanOrNull == true,
            )
        }.filter { it.id.isNotBlank() }
    }

    suspend fun enableToolset(caseId: String, deep: Boolean, toolset: String): String {
        val result = callToolRaw(caseId, deep, "enable_toolset", buildJsonObject { put("toolset", toolset) })
        val structured = (result["structuredContent"] as? JsonObject)
        return structured?.toString()?.take(1_200) ?: textContent(result).take(1_200)
    }

    suspend fun listTools(caseId: String, deep: Boolean): List<CraftMcpToolInfo> {
        initialize(caseId, deep)
        val response = rpc(caseId, deep, "tools/list", buildJsonObject { }, 30_000)
        val result = response["result"] as? JsonObject ?: throw IllegalStateException(errorText(response))
        val arr = result["tools"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o.str("name")
            if (name.isBlank()) null else CraftMcpToolInfo(name, o.str("description").take(180))
        }
    }

    suspend fun callTool(caseId: String, deep: Boolean, tool: String, arguments: JsonObject, timeoutMs: Long = 180_000): CraftMcpCallResult {
        val result = callToolRaw(caseId, deep, tool, arguments, timeoutMs)
        val isError = (result["isError"] as? JsonPrimitive)?.booleanOrNull == true
        val structured = result["structuredContent"] as? JsonObject
        val evidence = structured?.let { CraftJsonParser.evidence(it.toString()) }
        val output = when {
            evidence != null -> buildString {
                append("evidence_id: ").append(evidence.id).append('\n')
                append("operation: ").append(evidence.operation).append('\n')
                if (evidence.summary.isNotBlank()) append("summary: ").append(evidence.summary).append('\n')
                append("confidence: ").append(evidence.confidence).append(" | authority: ").append(evidence.authority)
                if (evidence.host.isNotBlank()) append(" | host: ").append(evidence.host)
                append('\n')
                if (evidence.coverageStatus.isNotBlank()) append("coverage: ").append(evidence.coverageStatus).append('\n')
                if (evidence.limitations.isNotEmpty()) {
                    append("limitations:\n")
                    evidence.limitations.take(8).forEach { append("- ").append(it).append('\n') }
                }
            }.trimEnd()
            structured != null -> structured.toString().take(12_000)
            else -> textContent(result).take(12_000)
        }
        return CraftMcpCallResult(!isError, output.ifBlank { "(empty MCP result)" }, evidence?.id.orEmpty(), evidence?.operation.orEmpty(), isError)
    }

    private suspend fun callToolRaw(caseId: String, deep: Boolean, tool: String, arguments: JsonObject, timeoutMs: Long = 120_000): JsonObject {
        initialize(caseId, deep)
        val response = rpc(caseId, deep, "tools/call", buildJsonObject {
            put("name", tool)
            put("arguments", arguments)
        }, timeoutMs)
        return response["result"] as? JsonObject ?: throw IllegalStateException(errorText(response))
    }

    private suspend fun initialize(caseId: String, deep: Boolean) {
        val key = "$caseId:${if (deep) "deep" else "clean"}"
        mutex.withLock {
            if (key in initialized) return
            val response = rpcLocked(
                caseId,
                deep,
                "initialize",
                buildJsonObject {
                    put("protocolVersion", "2025-06-18")
                    put("capabilities", buildJsonObject { })
                    put("clientInfo", buildJsonObject {
                        put("name", "nexus-ai-android")
                        put("version", "6.0-craft-proof")
                    })
                },
                30_000,
            )
            if (response["result"] !is JsonObject) throw IllegalStateException(errorText(response))
            rpcLocked(caseId, deep, "notifications/initialized", buildJsonObject { }, 10_000, notification = true)
            initialized += key
        }
    }

    private suspend fun rpc(caseId: String, deep: Boolean, method: String, params: JsonObject, timeoutMs: Long, notification: Boolean = false): JsonObject =
        mutex.withLock { rpcLocked(caseId, deep, method, params, timeoutMs, notification) }

    private suspend fun rpcLocked(caseId: String, deep: Boolean, method: String, params: JsonObject, timeoutMs: Long, notification: Boolean = false): JsonObject {
        val id = ++nextId
        val message = buildJsonObject {
            put("jsonrpc", "2.0")
            if (!notification) put("id", id)
            put("method", method)
            put("params", params)
        }
        val res = termux.craftMcp(caseId, deep, message, timeoutMs)
        if (!res.success) throw IllegalStateException(res.error.ifBlank { "Craft MCP proxy error" })
        if (notification) return buildJsonObject { }
        val body = res.body
        val parsed = jsonObject(body) ?: throw IllegalStateException("Craft MCP proxy returned invalid JSON: " + body.take(500))
        return parsed
    }

    private fun textContent(result: JsonObject): String {
        val content = result["content"] as? JsonArray ?: return ""
        return content.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            if (o.str("type") == "text") o.str("text") else null
        }.joinToString("\n")
    }

    private fun jsonObject(text: String): JsonObject? = runCatching {
        json.parseToJsonElement(text.trim()).jsonObject
    }.getOrNull()

    private fun errorText(response: JsonObject): String {
        val err = response["error"] as? JsonObject
        return err?.str("message")?.ifBlank { null } ?: "Craft MCP call failed: " + response.toString().take(700)
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
}

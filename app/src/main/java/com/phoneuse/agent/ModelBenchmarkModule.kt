package com.phoneuse.agent

import com.phoneuse.model.ModelBenchmarker
import com.phoneuse.model.ModelClient
import com.phoneuse.model.ToolSpec
import com.phoneuse.risk.RiskCategory
import com.phoneuse.security.AuditLogStore
import kotlinx.serialization.json.JsonObject

/** Explicit user-confirmed benchmark across configured providers/models. */
internal class ModelBenchmarkModule(
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
    private val candidatesProvider: suspend () -> List<Pair<String, ModelClient>>,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "model_benchmark",
            "Benchmark up to 4 configured providers/models with one tiny fixed prompt after explicit confirmation. Measures connectivity, latency and token usage only; does not measure reasoning quality or automatically switch models.",
            schema(props = mapOf("max_candidates" to prop("integer", "1-4, default 4."))),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        if (name != "model_benchmark") return ToolResult("ERROR: unknown tool $name", null, null, null)
        return try {
            val max = (args.int("max_candidates") ?: 4).coerceIn(1, 4)
            val candidates = candidatesProvider().take(max)
            if (candidates.isEmpty()) return ToolResult("ERROR: no configured model providers available", null, null, null)
            val names = candidates.joinToString { it.first }
            if (!gate.confirm(RiskCategory.CHANGE, "Run a tiny paid metered model benchmark on: $names? One fixed prompt is sent to each configured provider.")) {
                return ToolResult("DECLINED by user", null, null, null)
            }
            val result = ModelBenchmarker.run(candidates, max)
            audit?.record("MODEL", "benchmark", names)
            ToolResult(result, null, null, null)
        } catch (e: Exception) {
            ToolResult("ERROR: model benchmark failed: ${e.message ?: e.toString()}", null, null, null)
        }
    }
}

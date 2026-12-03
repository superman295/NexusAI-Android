package com.nexusai.agent

import com.nexusai.model.ModelBenchmarker
import com.nexusai.model.ModelClient
import com.nexusai.model.ToolSpec
import com.nexusai.risk.RiskCategory
import com.nexusai.security.AuditLogStore
import kotlinx.serialization.json.JsonObject

/** Explicit user-confirmed benchmark across configured providers/models. */
internal class ModelBenchmarkModule(
    private val gate: UserGate,
    private val audit: AuditLogStore? = null,
    private val candidatesProvider: suspend () -> List<Pair<String, ModelClient>>,
    private val reasoningCandidatesFactory: (suspend (String) -> List<Pair<String, ModelClient>>)? = null,
) : ToolModule {
    override val specs: List<ToolSpec> = listOf(
        ToolSpec(
            "model_benchmark",
            "Benchmark up to 4 configured providers/models with one tiny fixed prompt after explicit confirmation. Measures connectivity, latency and token usage only; does not measure reasoning quality or automatically switch models.",
            schema(props = mapOf("max_candidates" to prop("integer", "1-4, default 4."))),
        ),
        ToolSpec(
            "reasoning_benchmark",
            "Compare real reasoning-effort levels across configured providers using bounded JavaScript, C++, problem-solving and Minecraft Bedrock LeviLauncher/Preloader SDK tasks after explicit confirmation. Unsupported levels are reported, never simulated.",
            schema(props = mapOf(
                "levels" to prop("string", "Comma-separated levels, default low,medium,high."),
                "max_candidates" to prop("integer", "1-4 providers per level, default 2."),
            )),
        ),
    )

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
        if (name !in setOf("model_benchmark", "reasoning_benchmark")) return ToolResult("ERROR: unknown tool $name", null, null, null)
        return try {
            if (name == "model_benchmark") {
                val max = (args.int("max_candidates") ?: 4).coerceIn(1, 4)
                val candidates = candidatesProvider().take(max)
                if (candidates.isEmpty()) return ToolResult("ERROR: no configured model providers available", null, null, null)
                val names = candidates.joinToString { it.first }
                if (!gate.confirm(RiskCategory.CHANGE, "Run a tiny paid metered model benchmark on: $names? One fixed prompt is sent to each configured provider.")) {
                    return ToolResult("DECLINED by user", null, null, null)
                }
                val result = ModelBenchmarker.run(candidates, max)
                audit?.record("MODEL", "benchmark", names)
                return ToolResult(result, null, null, null)
            }
            val factory = reasoningCandidatesFactory ?: return ToolResult("ERROR: reasoning benchmark is not configured in this runtime", null, null, null)
            val levels = (args.str("levels") ?: "low,medium,high").split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().take(5)
            val max = (args.int("max_candidates") ?: 2).coerceIn(1, 4)
            val preview = factory(levels.first()).take(max).joinToString { it.first }.ifBlank { "configured reasoning-capable providers" }
            if (!gate.confirm(RiskCategory.MONEY, "Run a paid metered reasoning benchmark across levels ${levels.joinToString()} on $preview? This sends ${levels.size * max * 4} or fewer real model requests and can consume substantial tokens.")) {
                return ToolResult("DECLINED by user", null, null, null)
            }
            val result = ModelBenchmarker.runReasoningBenchmark(levels, factory, max)
            audit?.record("MODEL", "reasoning_benchmark", "levels=${levels.joinToString()} max=$max")
            ToolResult(result, null, null, null)
        } catch (e: Exception) {
            ToolResult("ERROR: model benchmark failed: ${e.message ?: e.toString()}", null, null, null)
        }
    }
}

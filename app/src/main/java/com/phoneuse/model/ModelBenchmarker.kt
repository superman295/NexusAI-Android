package com.phoneuse.model

/** Small explicit benchmark of configured model clients. It measures reachability/latency/tokens, not intelligence. */
object ModelBenchmarker {
    const val PROMPT = "Reply exactly: benchmark-ok"

    suspend fun run(candidates: List<Pair<String, ModelClient>>, maxCandidates: Int = 4): String {
        require(candidates.isNotEmpty()) { "no configured model candidates" }
        val rows = candidates.take(maxCandidates.coerceIn(1, 6)).map { candidate ->
            val label = candidate.first
            val client = candidate.second
            val start = System.nanoTime()
            try {
                val turn = client.next(
                    instructions = "You are running a bounded connectivity benchmark. Reply exactly with the requested token.",
                    input = listOf(InputItem.UserText(PROMPT)),
                    tools = emptyList(),
                )
                val ms = (System.nanoTime() - start) / 1_000_000
                Row(label, true, ms, turn.usage?.inputTokens ?: 0, turn.usage?.outputTokens ?: 0, turn.text.orEmpty().take(80), "")
            } catch (e: Exception) {
                val ms = (System.nanoTime() - start) / 1_000_000
                Row(label, false, ms, 0, 0, "", (e.message ?: e.javaClass.simpleName).take(120))
            }
        }
        val successful = rows.filter { it.ok }.sortedBy { it.latencyMs }
        return buildString {
            append("model_benchmark: fixed prompt, bounded to ").append(rows.size).append(" candidate(s). Measures connectivity/latency/tokens only; it is not an intelligence or cost-accuracy benchmark.\n")
            rows.sortedWith(compareByDescending<Row> { it.ok }.thenBy { it.latencyMs }).forEach { row ->
                append(if (row.ok) "OK" else "FAIL").append(" | ").append(row.label)
                    .append(" | ").append(row.latencyMs).append("ms")
                    .append(" | in=").append(row.inputTokens).append(" out=").append(row.outputTokens)
                if (row.error.isNotBlank()) append(" | error=").append(row.error)
                if (row.output.isNotBlank()) append(" | output=").append(row.output)
                append('\n')
            }
            successful.firstOrNull()?.let { append("fastest_success=").append(it.label) }
        }.trimEnd()
    }

    private data class Row(
        val label: String,
        val ok: Boolean,
        val latencyMs: Long,
        val inputTokens: Int,
        val outputTokens: Int,
        val output: String,
        val error: String,
    )
}

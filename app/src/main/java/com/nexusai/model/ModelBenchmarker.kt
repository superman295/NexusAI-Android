package com.nexusai.model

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

    data class ReasoningTask(
        val id: String,
        val title: String,
        val prompt: String,
        val validator: (String) -> Boolean,
    )

    /** Bounded reasoning-comparison tasks. Validation is static output checking, not hidden prompt stuffing or compilation. */
    val REASONING_TASKS = listOf(
        ReasoningTask(
            "javascript",
            "JavaScript programming",
            "Write a compact JavaScript function `sumPrimesBelow(n)` and show exactly one example whose printed result for 20 is correct. Include real code, not pseudocode.",
            { out -> out.contains("function", true) && (out.contains("console.log", true) || out.contains("sumPrimesBelow", true)) && out.contains("77") },
        ),
        ReasoningTask(
            "cpp",
            "C++ programming",
            "Write a compact valid C++17 program that computes the sum of the first 10 Fibonacci numbers and prints the numeric result. Include real code, not pseudocode.",
            { out -> out.contains("#include") && out.contains("main", true) && out.contains("88") },
        ),
        ReasoningTask(
            "problem_solving",
            "Multi-step problem solving",
            "A project has 3 independent modules. Module A takes 4 hours, B takes 7 hours, C takes 5 hours. Two engineers can work in parallel, one module each. What is the minimum total elapsed time? Explain briefly and end with `ANSWER: <number>`.",
            { out -> out.contains("ANSWER: 9", true) || out.contains("answer: 9", true) },
        ),
        ReasoningTask(
            "minecraft_bedrock",
            "Minecraft Bedrock LeviLauncher/Preloader SDK design",
            "Design a small Minecraft Bedrock native mod loading plan using LeviLauncher and Preloader SDK on Android ARM64: files, initialization order, symbol resolution, safety checks, and one minimal C++ hook example. Be concise and clearly label assumptions.",
            { out -> out.contains("LeviLauncher", true) && out.contains("Preloader", true) && out.contains("ARM64", true) && (out.contains("hook", true) || out.contains("JNI", true)) },
        ),
    )

    /**
     * Compares real requests at real effort levels supplied by the caller. A level omitted/unsupported for a model
     * is reported as skipped; it is never simulated by a prompt.
     */
    suspend fun runReasoningBenchmark(
        levels: List<String>,
        candidatesFactory: suspend (String) -> List<Pair<String, ModelClient>>,
        maxCandidates: Int = 2,
        tasks: List<ReasoningTask> = REASONING_TASKS,
    ): String {
        val rows = mutableListOf<Row>()
        val skipped = mutableListOf<String>()
        for (level in levels.distinct().map { it.lowercase() }) {
            val candidates = candidatesFactory(level).take(maxCandidates.coerceIn(1, 4))
            if (candidates.isEmpty()) {
                skipped += "$level: no configured model supports or accepts this level"
                continue
            }
            for ((label, client) in candidates) {
                for (task in tasks) {
                    val start = System.nanoTime()
                    try {
                        val turn = client.next(
                            instructions = "You are in a bounded benchmark. Solve the task directly. Do not claim execution unless you actually executed it.",
                            input = listOf(InputItem.UserText(task.prompt)),
                            tools = emptyList(),
                        )
                        val ms = (System.nanoTime() - start) / 1_000_000
                        val output = turn.text.orEmpty()
                        val valid = task.validator(output)
                        rows += Row("$label/$level/${task.id}", valid, ms, turn.usage?.inputTokens ?: 0, turn.usage?.outputTokens ?: 0, output.take(90).replace('\n', ' '), if (valid) "" else "static validation failed")
                    } catch (e: Exception) {
                        val ms = (System.nanoTime() - start) / 1_000_000
                        rows += Row("$label/$level/${task.id}", false, ms, 0, 0, "", (e.message ?: e.javaClass.simpleName).take(140))
                    }
                }
            }
        }
        return buildString {
            append("reasoning_benchmark: real provider requests at requested effort levels. Static output validation compares structure/correctness signals plus measured latency/tokens; it does not execute generated code.\n")
            skipped.forEach { append("SKIPPED | ").append(it).append('\n') }
            rows.sortedWith(compareBy<Row> { it.label }.thenBy { it.latencyMs }).forEach { row ->
                append(if (row.ok) "PASS" else "FAIL").append(" | ").append(row.label)
                    .append(" | ").append(row.latencyMs).append("ms")
                    .append(" | in=").append(row.inputTokens).append(" out=").append(row.outputTokens)
                if (row.error.isNotBlank()) append(" | issue=").append(row.error)
                append('\n')
            }
            if (rows.isEmpty()) append("No benchmark request ran.")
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

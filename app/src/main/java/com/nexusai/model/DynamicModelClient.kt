package com.nexusai.model

import java.util.concurrent.ConcurrentHashMap

/** Resolves the configured provider/model at each model turn so an active task can continue after the user changes provider settings. */
class DynamicModelClient(
    private val resolve: suspend () -> Resolved,
    private val onSwitch: suspend (fromLabel: String, toLabel: String) -> Unit = { _, _ -> },
) : ModelClient {
    data class Resolved(val client: ModelClient, val label: String)

    @Volatile var currentLabel: String = "unresolved"
        private set

    private val cache = ConcurrentHashMap<String, ModelClient>()

    private suspend fun current(): Resolved {
        val r = resolve()
        val cached = cache.getOrPut(r.label) { r.client }
        val previous = currentLabel
        if (previous != "unresolved" && previous != r.label) {
            runCatching { onSwitch(previous, r.label) }
        }
        currentLabel = r.label
        return Resolved(cached, r.label)
    }

    override suspend fun next(
        instructions: String,
        input: List<InputItem>,
        tools: List<ToolSpec>,
        onTextDelta: (String) -> Unit,
    ): ModelTurn = current().client.next(instructions, input, tools, onTextDelta)

    override suspend fun next(
        instructions: String,
        input: List<InputItem>,
        tools: List<ToolSpec>,
        onTextDelta: (String) -> Unit,
        onSearch: (WebSearchCall) -> Unit,
    ): ModelTurn = current().client.next(instructions, input, tools, onTextDelta, onSearch)
}

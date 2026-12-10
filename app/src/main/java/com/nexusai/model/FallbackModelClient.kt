package com.nexusai.model

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ordered cross-provider fallback. A fallback is attempted only when the failing client emitted no text; once output
 * started, retrying another provider could duplicate or corrupt the visible turn.
 */
class FallbackModelClient(
    private val primary: ModelClient,
    private val fallbacks: List<ModelClient>,
    private val providerNames: List<String> = emptyList(),
    private val onFallback: suspend (fromProvider: String, toProvider: String, reason: String) -> Unit = { _, _, _ -> },
) : ModelClient {
    override suspend fun next(
        instructions: String,
        input: List<InputItem>,
        tools: List<ToolSpec>,
        onTextDelta: (String) -> Unit,
    ): ModelTurn = next(instructions, input, tools, onTextDelta) { }

    override suspend fun next(
        instructions: String,
        input: List<InputItem>,
        tools: List<ToolSpec>,
        onTextDelta: (String) -> Unit,
        onSearch: (WebSearchCall) -> Unit,
    ): ModelTurn {
        var last: ModelException? = null
        val clients = listOf(primary) + fallbacks
        for ((index, client) in clients.withIndex()) {
            val emitted = AtomicBoolean(false)
            try {
                return client.next(instructions, input, tools, { delta ->
                    emitted.set(true)
                    onTextDelta(delta)
                }, onSearch)
            } catch (e: ModelException) {
                last = e
                if (emitted.get() || e.afterOutput) break
                if (clients.getOrNull(index + 1) != null) {
                    val from = label(index)
                    val to = label(index + 1)
                    val reason = e.message ?: e.javaClass.simpleName
                    ModelRoutingCenter.recordFallback(from, to, reason)
                    runCatching { onFallback(from, to, reason) }
                }
            }
        }
        throw last ?: ModelException(null, "model fallback failed", retryable = false, failure = ModelFailure.BAD_RESPONSE)
    }

    private fun label(index: Int): String = providerNames.getOrNull(index) ?: "provider#$index"
}

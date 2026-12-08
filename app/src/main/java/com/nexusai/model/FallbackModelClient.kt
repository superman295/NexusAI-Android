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
                    ModelRoutingCenter.recordFallback(label(index), label(index + 1), e.message ?: e.javaClass.simpleName)
                }
            }
        }
        throw last ?: ModelException(null, "model fallback failed", retryable = false, failure = ModelFailure.BAD_RESPONSE)
    }

    private fun label(index: Int): String = providerNames.getOrNull(index) ?: "provider#$index"
}

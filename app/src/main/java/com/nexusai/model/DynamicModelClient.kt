package com.nexusai.model

import java.util.concurrent.ConcurrentHashMap

/** Resolves the configured provider/model at each model turn so an active task can continue after the user changes provider settings. */
class DynamicModelClient(
    private val resolve: suspend () -> Resolved,
    private val onSwitch: suspend (fromLabel: String, toLabel: String) -> Unit = { _, _ -> },
    /** Provider-neutral NEXUS memory injected once when the reasoning engine changes. */
    private val continuityState: suspend (fromLabel: String, toLabel: String) -> String = { _, _ -> "" },
) : ModelClient {
    data class Resolved(val client: ModelClient, val label: String, val cacheKey: String = label)

    @Volatile var currentLabel: String = "unresolved"
        private set

    private val cache = ConcurrentHashMap<String, ModelClient>()

    private suspend fun current(): Triple<ModelClient, String, String> {
        val r = resolve()
        val cached = cache.getOrPut(r.cacheKey) { r.client }
        val previous = currentLabel
        var handoff = ""
        if (previous != "unresolved" && previous != r.label) {
            runCatching { onSwitch(previous, r.label) }
            handoff = runCatching { continuityState(previous, r.label) }.getOrElse { "" }.take(8_000)
        }
        currentLabel = r.label
        return Triple(cached, r.label, handoff)
    }

    private suspend fun inputWithContinuity(input: List<InputItem>, handoff: String): List<InputItem> =
        if (handoff.isBlank()) input else input + InputItem.DeveloperText(
            "NEXUS provider-independent continuity handoff. The reasoning engine changed; preserve this state instead of restarting or asking the user to repeat it.\n$handoff",
        )

    override suspend fun next(
        instructions: String,
        input: List<InputItem>,
        tools: List<ToolSpec>,
        onTextDelta: (String) -> Unit,
    ): ModelTurn {
        val (client, _, handoff) = current()
        return client.next(instructions, inputWithContinuity(input, handoff), tools, onTextDelta)
    }

    override suspend fun next(
        instructions: String,
        input: List<InputItem>,
        tools: List<ToolSpec>,
        onTextDelta: (String) -> Unit,
        onSearch: (WebSearchCall) -> Unit,
    ): ModelTurn {
        val (client, _, handoff) = current()
        return client.next(instructions, inputWithContinuity(input, handoff), tools, onTextDelta, onSearch)
    }
}

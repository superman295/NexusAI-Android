package com.nexusai.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Latest real reasoning request/response facts shown in diagnostics; never contains prompts, keys or tokens. */
data class ReasoningRunDiagnostics(
    val timestampMs: Long,
    val provider: String,
    val requestedModel: String,
    val returnedModel: String?,
    val requestedEffort: String,
    val sentEffort: String?,
    val adaptive: Boolean,
    val providerSupport: String,
    val parameter: String,
    val supportedLevels: String,
    val notes: String,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedTokens: Int = 0,
    val latencyMs: Long = 0,
    val status: String = "started",
    val error: String? = null,
) {
    fun summary(): String {
        val returned = returnedModel ?: "not reported"
        val sent = sentEffort ?: "omitted/not configurable"
        return "provider=$provider\nrequested_model=$requestedModel\nreturned_model=$returned\nrequested_effort=$requestedEffort\nsent_effort=$sent\nadaptive=$adaptive\nsupport=$providerSupport\nsupported_levels=$supportedLevels\nparameter=$parameter\ntokens in/out/cached=$inputTokens/$outputTokens/$cachedTokens\nlatency_ms=$latencyMs\nstatus=$status" + (error?.let { "\nerror=$it" } ?: "") + "\nnotes=$notes"
    }
}

object ReasoningDiagnosticsCenter {
    private val mutable = MutableStateFlow<ReasoningRunDiagnostics?>(null)
    val latest: StateFlow<ReasoningRunDiagnostics?> = mutable

    fun begin(selection: ReasoningSelection, requestedModel: String) {
        val c = selection.capability
        mutable.value = ReasoningRunDiagnostics(
            timestampMs = System.currentTimeMillis(),
            provider = c.providerLabel,
            requestedModel = requestedModel,
            returnedModel = null,
            requestedEffort = selection.requested.name.lowercase(),
            sentEffort = selection.providerValue,
            adaptive = selection.adaptive,
            providerSupport = if (c.configurable) "configurable" else "not configurable",
            parameter = c.parameterLabel,
            supportedLevels = c.supported.joinToString(",") { it.name.lowercase() }.ifEmpty { "none" },
            notes = c.notes,
        )
    }

    fun update(transform: (ReasoningRunDiagnostics) -> ReasoningRunDiagnostics) {
        mutable.value = mutable.value?.let(transform)
    }
}

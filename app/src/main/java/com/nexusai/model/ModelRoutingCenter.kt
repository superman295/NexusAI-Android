package com.nexusai.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** User-visible routing evidence for hybrid/fallback model selection; no secrets or prompt contents are recorded. */
data class ModelRoutingEvent(
    val atMs: Long,
    val fromProvider: String,
    val toProvider: String,
    val reason: String,
)

object ModelRoutingCenter {
    private val _events = MutableStateFlow<List<ModelRoutingEvent>>(emptyList())
    val events: StateFlow<List<ModelRoutingEvent>> = _events

    fun recordFallback(fromProvider: String, toProvider: String, reason: String) {
        val cleanReason = reason.replace(Regex("sk-[A-Za-z0-9_-]+"), "[redacted]").take(240)
        _events.value = (_events.value + ModelRoutingEvent(System.currentTimeMillis(), fromProvider, toProvider, cleanReason)).takeLast(30)
    }

    fun render(limit: Int = 5): String {
        val items = _events.value.takeLast(limit)
        if (items.isEmpty()) return "routing: primary model in use; no cross-provider fallback recorded"
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return "routing events:\n" + items.joinToString("\n") {
            "- ${fmt.format(Date(it.atMs))}: ${it.fromProvider} -> ${it.toProvider} (${it.reason})"
        }
    }
}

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
        _events.value = (_events.value + ModelRoutingEvent(System.currentTimeMillis(), fromProvider, toProvider, sanitize(reason))).takeLast(30)
    }

    /** Provider errors can echo request text, URLs or tokens. Keep only a short diagnostic shape, never raw content. */
    private fun sanitize(reason: String): String {
        return reason
            .replace(Regex("https?://\\S+"), "[url]")
            .replace(Regex("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b"), "[email]")
            .replace(Regex("(?i)(bearer|authorization|api[_-]?key|access[_-]?token|token|secret|key)\\s*[:=]\\s*\\S+"), "$1=[redacted]")
            .replace(Regex("\\b(?:sk|pk|ya29|xox[baprs]|ghp|github_pat)_[A-Za-z0-9_-]+\\b"), "[redacted]")
            .replace(Regex("\\b[A-Za-z0-9_-]{24,}\\b"), "[redacted]")
            .lineSequence().firstOrNull().orEmpty()
            .take(160)
            .ifBlank { "provider error" }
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

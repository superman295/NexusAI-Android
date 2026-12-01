package com.nexusai.phone

import java.util.concurrent.ConcurrentHashMap

/** Converts accepted Android notifications into bounded persistent-agent events; no model call happens here. */
object NotificationEventBridge {
    private const val DEDUPE_MS = 10 * 60_000L
    private const val MIN_EVENT_INTERVAL_MS = 2 * 60_000L
    private val seenKeys = ConcurrentHashMap<String, Long>()
    private val lastEventAt = ConcurrentHashMap<String, Long>()

    fun eventNames(n: StoredNotification): List<String> {
        val pkg = n.packageName.lowercase().replace(Regex("[^a-z0-9_.-]"), "_")
        return buildList {
            add("notification")
            add("notification.$pkg")
            if ("gmail" in n.packageName.lowercase() || "com.google.android.gm" == n.packageName.lowercase()) add("gmail.message")
        }.distinct()
    }

    /** In-memory duplicate/rate limiting. The durable hourly budget is in NotificationMonitorStore. */
    fun passedDedupeAndRateLimit(n: StoredNotification, events: List<String>, now: Long = System.currentTimeMillis()): Boolean {
        val previous = seenKeys[n.key]
        if (previous != null && now - previous < DEDUPE_MS) return false
        val accepted = events.any { now - (lastEventAt[it] ?: 0L) >= MIN_EVENT_INTERVAL_MS }
        if (!accepted) return false
        seenKeys[n.key] = now
        events.forEach { lastEventAt[it] = now }
        return true
    }

    fun resetForTests() {
        seenKeys.clear()
        lastEventAt.clear()
    }

    /** Backwards-compatible helper for simple callers; config-aware filtering lives in NotificationMonitorStore. */
    fun eventsFor(n: StoredNotification, now: Long = System.currentTimeMillis()): List<String> {
        val events = eventNames(n)
        return if (passedDedupeAndRateLimit(n, events, now)) events else emptyList()
    }
}

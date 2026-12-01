package com.nexusai.persistent

import com.nexusai.background.BackgroundTaskStore
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExternalEventMonitorStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun firstPollBaselinesAndLaterRealChangeRecordsPersistentEvent() = runBlocking {
        var now = 1_000_000L
        val store = ExternalEventMonitorStore(File(tmp.root, "monitors.json"), settings = null) { now }
        val objectives = PersistentAgentStore(File(tmp.root, "objectives.json")) { now }
        val tasks = BackgroundTaskStore(File(tmp.root, "tasks.json")) { now }
        val memory = ScopedMemoryStore(File(tmp.root, "memory.json")) { now }
        val audit = AuditLogStore(File(tmp.root, "audit.json")) { now }
        val engine = PersistentAgentEngine(objectives, tasks, memory, audit) { now }
        objectives.upsert(PersistentObjective(id = "", title = "API", objective = "React", eventTriggers = listOf("custom.api.changed"), intervalMinutes = 0))

        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("{\"state\":\"one\"}"))
            server.enqueue(MockResponse().setBody("{\"state\":\"one\"}"))
            server.enqueue(MockResponse().setBody("{\"state\":\"two\"}"))
            val monitor = store.upsert(ExternalEventMonitor("", "inbox", server.url("/events").toString(), "custom.api.changed", intervalMinutes = 15))
            assertEquals(0, store.pollDue(OkHttpClient(), engine, audit))
            assertTrue(store.load().single().baselineDone)
            now += 16 * 60_000L
            assertEquals(0, store.pollDue(OkHttpClient(), engine, audit))
            now += 16 * 60_000L
            assertEquals(1, store.pollDue(OkHttpClient(), engine, audit))
            assertEquals(1, engine.tick())
            assertTrue(objectives.load().single().activeTaskId.isNotBlank())
        }
    }

    @Test fun credentialsInUrlAndShortIntervalsAreRejected() {
        val store = ExternalEventMonitorStore(File(tmp.root, "monitors2.json"))
        kotlinx.coroutines.runBlocking {
            try {
                store.upsert(ExternalEventMonitor("", "bad", "https://user:pass@example.com/events", "custom.bad", 15))
                org.junit.Assert.fail("expected invalid URL")
            } catch (_: IllegalArgumentException) {}
            try {
                store.upsert(ExternalEventMonitor("", "short", "https://example.com/events", "custom.short", 5))
                org.junit.Assert.fail("expected interval rejection")
            } catch (_: IllegalArgumentException) {}
        }
    }
}

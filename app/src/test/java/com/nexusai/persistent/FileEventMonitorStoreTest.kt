package com.nexusai.persistent

import com.nexusai.background.BackgroundTaskStore
import com.nexusai.memory.ScopedMemoryStore
import com.nexusai.security.AuditLogStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileEventMonitorStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun baselineThenRealNewFileRecordsEventAndActivatesObjective() = runBlocking {
        var now = 2_000_000L
        val watched = tmp.newFolder("watched")
        val store = FileEventMonitorStore(File(tmp.root, "filemon.json"), settings = null) { now }
        val objectives = PersistentAgentStore(File(tmp.root, "objectives.json")) { now }
        val tasks = BackgroundTaskStore(File(tmp.root, "tasks.json")) { now }
        val memory = ScopedMemoryStore(File(tmp.root, "memory.json")) { now }
        val audit = AuditLogStore(File(tmp.root, "audit.json")) { now }
        val engine = PersistentAgentEngine(objectives, tasks, memory, audit) { now }
        objectives.upsert(PersistentObjective(id = "", title = "Files", objective = "Analyze the new authorized input file.", eventTriggers = listOf("project.input.changed"), intervalMinutes = 0))
        store.upsert(FileEventMonitor("fmtest", "inputs", watched.absolutePath, "project.input.changed", intervalMinutes = 15))
        assertEquals(0, store.pollDue(engine))
        assertTrue(store.list().single().baselineDone)
        File(watched, "requirements.txt").writeText("compile and test the sample")
        now += 16 * 60_000L
        val count = store.pollDue(engine)
        val sig = store.list().single().fileSignatures
        assertEquals("sig=$sig objectives=${objectives.load()}", 1, count)
        assertTrue("signatures=$sig", sig.keys.any { it.contains("requirements.txt") })
        assertEquals(1, engine.tick())
        assertTrue(objectives.load().single().activeTaskId.isNotBlank())
        assertTrue(objectives.load().single().history.any { it.detail.contains("requirements.txt") })
    }

    @Test fun missingOrShortIntervalMonitorIsRejected() {
        val store = FileEventMonitorStore(File(tmp.root, "bad.json"), settings = null)
        runBlocking {
            try {
                store.upsert(FileEventMonitor("missing", "missing", "/definitely/not/here", "file.created", 15))
                org.junit.Assert.fail("expected path rejection")
            } catch (_: IllegalArgumentException) {}
            try {
                store.upsert(FileEventMonitor("short", "short", tmp.root.absolutePath, "file.created", 5))
                org.junit.Assert.fail("expected interval rejection")
            } catch (_: IllegalArgumentException) {}
        }
    }
}

package com.phoneuse.background

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BackgroundTaskQueueAdvancedTest {
    @Test
    fun priorityDependenciesAndDelayControlNextRunnable() = runTest {
        val file = File.createTempFile("tasks", ".json")
        val store = BackgroundTaskStore(file, now = { 1_000L })
        val dep = store.enqueue("dependency", "first", priority = -10)
        val low = store.enqueue("low", "low", priority = -5)
        val high = store.enqueue("high", "high", priority = 10)
        val dependent = store.enqueue("dependent", "after", priority = 100, dependsOn = listOf(dep.id))
        val delayed = store.enqueue("delayed", "later", priority = 100, delayMinutes = 10)
        assertEquals(high.id, store.nextRunnable(true)?.id)
        store.update(high.id) { it.copy(status = BackgroundTaskStatus.COMPLETED) }
        assertEquals(low.id, store.nextRunnable(true)?.id)
        assertNull(store.load().firstOrNull { it.id == dependent.id }?.let { if (storeNextIs(it.id, store)) it else null })
        assertNull(store.load().firstOrNull { it.id == delayed.id }?.let { if (storeNextIs(it.id, store)) it else null })
        file.delete()
    }

    private suspend fun storeNextIs(id: String, store: BackgroundTaskStore): Boolean = store.nextRunnable(true)?.id == id

    @Test
    fun recurringTaskQueuesFreshCopyAfterCompletion() = runTest {
        var now = 1_000L
        val file = File.createTempFile("tasks", ".json")
        val store = BackgroundTaskStore(file, now = { now })
        val rec = store.enqueue("repeat", "again", recurrenceMinutes = 30)
        val completed = store.update(rec.id) { it.copy(status = BackgroundTaskStatus.COMPLETED) }!!
        val next = store.scheduleNextRecurrence(completed)
        assertNotNull(next)
        assertEquals(1_000L + 30 * 60_000L, next!!.nextRunAtMs)
        assertEquals(BackgroundTaskStatus.QUEUED, next.status)
        assertEquals(2, store.load().size)
        file.delete()
    }
}

package com.phoneuse.background

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BackgroundTaskStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun enqueuePauseResumeCrashRecoveryAndScreenLockFiltering() = runBlocking {
        val file = File(tmp.root, "bg_tasks.json")
        val store = BackgroundTaskStore(file)

        val headless = store.enqueue("Build project", "Run pytest in Termux", TaskExecutionMode.HEADLESS)
        val uiTask = store.enqueue("Post message", "Open WhatsApp and send hello", TaskExecutionMode.UI_DEPENDENT)

        // When screen is locked, only HEADLESS task is runnable
        assertEquals(headless.id, store.nextRunnable(isScreenUnlocked = false)?.id)

        // Mark headless running, simulate crash/restart
        store.update(headless.id) { it.copy(status = BackgroundTaskStatus.RUNNING) }
        val reloaded = BackgroundTaskStore(file)
        val recovered = reloaded.recoverInterruptedTasks()
        assertEquals(1, recovered)
        assertEquals(BackgroundTaskStatus.QUEUED, reloaded.get(headless.id)?.status)
        assertEquals(1, reloaded.get(headless.id)?.checkpoints?.size)

        // Pause headless; now with screen locked nothing is runnable, with screen unlocked uiTask is runnable
        reloaded.pause(headless.id)
        assertNull(reloaded.nextRunnable(isScreenUnlocked = false))
        assertEquals(uiTask.id, reloaded.nextRunnable(isScreenUnlocked = true)?.id)

        // Cancel uiTask and resume headless
        reloaded.cancel(uiTask.id)
        assertEquals(BackgroundTaskStatus.CANCELLED, reloaded.get(uiTask.id)?.status)
        reloaded.resume(headless.id)
        assertEquals(BackgroundTaskStatus.QUEUED, reloaded.get(headless.id)?.status)

        val delayed = reloaded.enqueue("Later", "Run later", TaskExecutionMode.HEADLESS, delayMinutes = 10)
        assertEquals(delayed.nextRunAtMs, reloaded.nextScheduledRunAtMs())
        reloaded.pause(headless.id)
        assertNull(reloaded.nextRunnable(isScreenUnlocked = true))
    }
}

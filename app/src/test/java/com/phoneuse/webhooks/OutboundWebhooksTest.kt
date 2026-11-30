package com.phoneuse.webhooks

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboundWebhooksTest {
    @Test
    fun validatesPersistsAndMatchesSubscriptions() = runTest {
        val file = File.createTempFile("hooks", ".json")
        val store = OutboundWebhookStore(file)
        val hook = store.add("local", "http://127.0.0.1:9999/hook", "secret", listOf("task.completed"))
        assertTrue(file.readText().contains("task.completed"))
        assertEquals(listOf(hook.id), OutboundWebhookStore(file).matching("task.completed").map { it.id })
        assertTrue(OutboundWebhookStore(file).matching("task.failed").isEmpty())
    }

    @Test
    fun rejectsInsecureRemoteUrl() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            OutboundWebhookStore.validate("http://example.com/hook")
        }
    }
    @Test
    fun durableQueueIsReprocessedAfterDispatcherRecreation() = runTest {
        val dir = kotlin.io.path.createTempDirectory("opua-webhook-test").toFile()
        val storeFile = File(dir, "hooks.json")
        val queueFile = File(dir, "queue.json")
        val store = OutboundWebhookStore(storeFile)
        val hook = store.add("local", "http://127.0.0.1:1/hook", "secret", listOf("task.completed"))
        queueFile.writeText("[{\"id\":\"del_1\",\"webhookId\":\"${hook.id}\",\"event\":\"task.completed\",\"payloadJson\":\"{}\",\"createdAtMs\":1,\"attempts\":0,\"lastError\":\"\"}]")
        var delivered = false
        val fresh = OutboundWebhookDispatcher(store, this, queueFile, transport = { _, _, _ -> delivered = true; true })
        fresh.flushPending()
        assertTrue(delivered)
        assertTrue(!queueFile.readText().contains(hook.id))
        dir.deleteRecursively()
    }

}

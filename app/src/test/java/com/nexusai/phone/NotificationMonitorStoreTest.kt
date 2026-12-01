package com.nexusai.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NotificationMonitorStoreTest {
    @org.junit.Before fun resetBridge() = NotificationEventBridge.resetForTests()

    private var nextKey = 0
    private fun n(pkg: String = "com.google.android.gm", title: String = "Alice", text: String = "Deploy finished") =
        StoredNotification("key-test-" + (++nextKey), pkg, "Gmail", title, text, 1_000L)

    private fun store() = NotificationMonitorStore(File.createTempFile("monitor", ".json").apply { delete() }, now = { 10_000_000L })

    @Test fun emptyPackageListMonitorsAllAndCreatesGmailEvents() {
        val s = store()
        val d = s.evaluate(NotificationMonitorConfig(), n(), minuteOfDay = 600)
        assertTrue(d.accepted)
        assertTrue("notification" in d.events)
        assertTrue("notification.com.google.android.gm" in d.events)
        assertTrue("gmail.message" in d.events)
    }

    @Test fun packageSenderIncludeExcludeAndHoursFiltersAreApplied() {
        val s = store()
        val base = NotificationMonitorConfig(
            packages = listOf("com.google.android.gm"),
            senderKeywords = listOf("alice"),
            includeKeywords = listOf("deploy"),
            excludeKeywords = listOf("secret"),
            quietStartMinute = 22 * 60,
            quietEndMinute = 7 * 60,
        )
        assertTrue(s.evaluate(base, n(), minuteOfDay = 600).accepted)
        assertEquals("app not selected", s.evaluate(base, n(pkg = "com.whatsapp"), minuteOfDay = 600).reason)
        assertEquals("sender filter did not match", s.evaluate(base, n(title = "Bob"), minuteOfDay = 600).reason)
        assertEquals("keyword filter did not match", s.evaluate(base, n(text = "hello"), minuteOfDay = 600).reason)
        assertEquals("excluded keyword matched", s.evaluate(base, n(text = "deploy secret"), minuteOfDay = 600).reason)
        assertEquals("outside allowed hours", s.evaluate(base, n(), minuteOfDay = 23 * 60).reason)
    }

    @Test fun sensitiveContentIsBlockedBeforeTokenSpending() {
        val s = store()
        val d = s.evaluate(NotificationMonitorConfig(), n(text = "Your verification code is 123456"), minuteOfDay = 600)
        assertFalse(d.accepted)
        assertEquals("sensitive content excluded", d.reason)
    }

    @Test fun duplicateKeysAreRateLimited() {
        val s = store()
        val config = NotificationMonitorConfig()
        val same = n()
        assertTrue(s.evaluate(config, same, minuteOfDay = 600).accepted)
        val second = s.evaluate(config, same, minuteOfDay = 600)
        assertFalse(second.accepted)
        assertEquals("duplicate or rate-limited", second.reason)
    }

    @Test fun notificationServiceIsDeclaredForAndroidSettings() {
        val manifest = File("src/main/AndroidManifest.xml")
        if (!manifest.isFile) return // Robolectric-free JVM tests can run from another working directory.
        val text = manifest.readText()
        assertTrue(text.contains(".phone.NexusAINotificationListener"))
        assertTrue(text.contains("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"))
        assertTrue(text.contains("android.service.notification.NotificationListenerService"))
    }
}

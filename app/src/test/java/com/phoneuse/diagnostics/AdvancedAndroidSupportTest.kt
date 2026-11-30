package com.phoneuse.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedAndroidSupportTest {
    @Test fun adbCommandsAreQuotedAndSerialValidated() {
        val cmd = AdvancedAndroidSupport.adbShellCommand("echo 'hello'", "127.0.0.1:5555")
        assertTrue(cmd.startsWith("adb -s '127.0.0.1:5555' shell "))
        assertTrue(cmd.contains("'echo '\\''hello'\\'''"))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            AdvancedAndroidSupport.adbShellCommand("echo x", "serial;rm -rf /")
        }
    }

    @Test fun diagnosticsAreReadOnlyAndShizukuStatusIsHonestProbe() {
        val diag = AdvancedAndroidSupport.diagnosticsCommand()
        assertFalse(diag.contains("rm "))
        assertTrue(diag.contains("getprop"))
        assertTrue(diag.contains("adb devices"))
        val shizuku = AdvancedAndroidSupport.shizukuStatusCommand()
        assertTrue(shizuku.contains("moe.shizuku.privileged.api"))
        assertTrue(AdvancedAndroidSupport.adbLogcatCommand(50).contains("logcat -d -t 50"))
    }
}

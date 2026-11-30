package com.phoneuse.diagnostics

import com.phoneuse.remote.RemoteServerStore

/** Testable command construction for advanced Android diagnostics through Termux/OpenSSH-style local tools. */
object AdvancedAndroidSupport {
    private val SERIAL = Regex("""^[A-Za-z0-9._:\-]{1,80}$""")

    fun diagnosticsCommand(): String = """
echo '[termux]'
uname -a 2>&1 || true
echo '[android]'
echo model=$(getprop ro.product.model 2>/dev/null)
echo android=$(getprop ro.build.version.release 2>/dev/null)
echo sdk=$(getprop ro.build.version.sdk 2>/dev/null)
echo build=$(getprop ro.build.display.id 2>/dev/null)
echo '[memory]'
cat /proc/meminfo 2>/dev/null | head -8 || true
echo '[storage]'
df -h /data /storage/emulated/0 2>&1 || true
echo '[processes]'
ps -A -o PID,USER,%CPU,%MEM,CMD 2>/dev/null | head -25 || ps -A 2>/dev/null | head -25 || true
echo '[packages]'
pm list packages 2>/dev/null | wc -l || true
echo '[adb]'
if command -v adb >/dev/null 2>&1; then adb version 2>&1 | head -2; adb devices 2>&1; else echo 'adb_not_installed_in_termux'; fi
""".trim().replace("\n", "; ")

    fun adbShellCommand(command: String, serial: String = ""): String {
        require(command.isNotBlank()) { "adb shell command is required" }
        validateSerial(serial)
        val prefix = if (serial.isBlank()) "adb" else "adb -s ${RemoteServerStore.shellQuote(serial)}"
        return "$prefix shell ${RemoteServerStore.shellQuote(command)}"
    }

    fun adbLogcatCommand(lines: Int = 200, serial: String = ""): String {
        validateSerial(serial)
        val n = lines.coerceIn(20, 2000)
        val prefix = if (serial.isBlank()) "adb" else "adb -s ${RemoteServerStore.shellQuote(serial)}"
        return "$prefix shell logcat -d -t $n"
    }

    fun shizukuStatusCommand(): String = """
echo '[local_package]'
pm path moe.shizuku.privileged.api 2>&1 || true
echo '[adb_devices]'
if command -v adb >/dev/null 2>&1; then adb devices 2>&1; adb shell pm path moe.shizuku.privileged.api 2>&1 || true; adb shell 'if command -v shizuku >/dev/null 2>&1; then shizuku --version 2>&1 || true; else echo shizuku_cli_not_found; fi' 2>&1 || true; else echo adb_not_installed_in_termux; fi
""".trim().replace("\n", "; ")

    private fun validateSerial(serial: String) {
        require(serial.isBlank() || SERIAL.matches(serial)) { "adb serial contains unsupported characters" }
    }
}

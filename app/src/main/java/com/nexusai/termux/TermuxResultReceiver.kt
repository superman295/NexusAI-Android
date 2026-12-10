package com.nexusai.termux

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/** Exit-code marker embedded in RUN_COMMAND shell text as a compatibility fallback for Termux callbacks that omit `exitCode`. */
internal object TermuxRunCommandInstrumentation {
    data class Parsed(val stdout: String, val exitCode: Int, val markerSeen: Boolean)

    fun token(requestId: String): String = "__NEXUS_EXIT_CODE_${requestId}__"

    fun instrument(command: String, requestId: String): String {
        val stdoutFile = "nexus-stdout-$requestId"
        val exitFile = "nexus-rc-$requestId"
        return "stdout_file=\"${'$'}{TMPDIR:-/tmp}/$stdoutFile\"\n" +
            "rc_file=\"${'$'}{TMPDIR:-/tmp}/$exitFile\"\n" +
            "rm -f \"${'$'}stdout_file\" \"${'$'}rc_file\"\n" +
            "(\n$command\n) > \"${'$'}stdout_file\"\n" +
            "rc=${'$'}?; printf '%s' \"${'$'}rc\" > \"${'$'}rc_file\"; printf '${token(requestId)}=%s\\n' \"${'$'}rc\"; cat \"${'$'}stdout_file\"; rm -f \"${'$'}stdout_file\"; exit ${'$'}rc;"
    }

    fun parse(requestId: String, stdout: String, reportedExitCode: Int): Parsed {
        val marker = Regex("(?m)^${Regex.escape(token(requestId))}=([0-9]{1,3})\\r?$").findAll(stdout).lastOrNull()
        val cleanStdout = marker?.let { match ->
            var start = match.range.first
            if (start > 0 && stdout[start - 1] == '\n') start--
            var endExclusive = match.range.last + 1
            if (endExclusive < stdout.length && stdout[endExclusive] == '\n') endExclusive++
            stdout.removeRange(start until endExclusive)
        } ?: stdout
        val markerExit = marker?.groupValues?.getOrNull(1)?.toIntOrNull()
        return Parsed(
            stdout = cleanStdout,
            exitCode = if (reportedExitCode >= 0) reportedExitCode else markerExit ?: reportedExitCode,
            markerSeen = markerExit != null,
        )
    }
}

/**
 * Receives asynchronous command results from Termux's official `com.termux.RUN_COMMAND` PendingIntent callback.
 * Non-exported in AndroidManifest.xml; only Termux (given the PendingIntent) can deliver results to it.
 */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val resultBundle = intent.getBundleExtra(EXTRA_RESULT_BUNDLE)
        val rawStdout = resultBundle?.getString("stdout").orEmpty()
        val stderr = resultBundle?.getString("stderr").orEmpty()
        val reportedExitCode = resultBundle?.getInt("exitCode", -1) ?: -1
        val parsed = TermuxRunCommandInstrumentation.parse(requestId, rawStdout, reportedExitCode)
        val stdout = parsed.stdout
        val exitCode = parsed.exitCode
        val errCode = resultBundle?.getInt("err", 0) ?: 0
        val errMsg = resultBundle?.getString("errmsg").orEmpty()
        val combinedStderr = if (errCode != 0 && errMsg.isNotBlank()) {
            if (stderr.isBlank()) errMsg else "$stderr\n$errMsg"
        } else {
            stderr
        }
        val startedAt = startTimes.remove(requestId) ?: System.currentTimeMillis()
        val meta = metas.remove(requestId)
        val result = TermuxCommandResult(
            id = requestId,
            command = meta?.first.orEmpty(),
            workingDir = meta?.second.orEmpty(),
            exitCode = if (errCode != 0 && exitCode == 0) errCode else exitCode,
            stdout = stdout,
            stderr = combinedStderr,
            durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L),
            transport = "run_command_intent",
        )
        pending.remove(requestId)?.complete(result)
    }

    companion object {
        const val ACTION_RESULT = "com.nexusai.android.TERMUX_COMMAND_RESULT"
        const val EXTRA_REQUEST_ID = "request_id"
        const val EXTRA_RESULT_BUNDLE = "result"

        private val pending = ConcurrentHashMap<String, CompletableDeferred<TermuxCommandResult>>()
        private val startTimes = ConcurrentHashMap<String, Long>()
        private val metas = ConcurrentHashMap<String, Pair<String, String>>()

        fun register(requestId: String, command: String, workingDir: String): CompletableDeferred<TermuxCommandResult> {
            val deferred = CompletableDeferred<TermuxCommandResult>()
            pending[requestId] = deferred
            startTimes[requestId] = System.currentTimeMillis()
            metas[requestId] = command to workingDir
            return deferred
        }

        fun unregister(requestId: String) {
            pending.remove(requestId)
            startTimes.remove(requestId)
            metas.remove(requestId)
        }
    }
}

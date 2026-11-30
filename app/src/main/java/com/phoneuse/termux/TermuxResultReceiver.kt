package com.phoneuse.termux

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/**
 * Receives asynchronous command results from Termux's official `com.termux.RUN_COMMAND` PendingIntent callback.
 * Non-exported in AndroidManifest.xml; only Termux (given the PendingIntent) can deliver results to it.
 */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val resultBundle = intent.getBundleExtra(EXTRA_RESULT_BUNDLE)
        val stdout = resultBundle?.getString("stdout").orEmpty()
        val stderr = resultBundle?.getString("stderr").orEmpty()
        val exitCode = resultBundle?.getInt("exitCode", -1) ?: -1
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
        const val ACTION_RESULT = "com.phoneuse.advanced.TERMUX_COMMAND_RESULT"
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

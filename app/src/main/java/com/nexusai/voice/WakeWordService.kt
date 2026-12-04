package com.nexusai.voice

import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.ServiceCompat
import android.content.pm.ServiceInfo
import com.nexusai.app.BRAZILIAN_PORTUGUESE
import com.nexusai.app.BRAZILIAN_PORTUGUESE_TAG
import com.nexusai.app.ReadAloud
import com.nexusai.notify.Notifier
import com.nexusai.ui.MainActivity

/**
 * Optional explicit wake-phrase listener. It uses the installed/on-device Android recognizer and runs only while
 * this user-started foreground service is visible in the notification shade. Android battery and microphone rules apply.
 */
class WakeWordService : Service(), RecognitionListener {
    private var recognizer: SpeechRecognizer? = null
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var restarting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        VoiceAssistantCenter.init(this)
        running = true
        startForegroundNotification()
        startListening()
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = Notifier.builder(this, Notifier.Channel.PROGRESS, quiet = true)
            .setContentTitle("NEXUS wake phrase active")
            .setContentText("Listening locally for \"" + VoiceAssistantCenter.config.value.wakePhrase + "\". Tap to open NEXUS.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            ServiceCompat.startForeground(this, ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(ID, notification)
        }
    }

    private fun startListening() {
        if (!running || restarting) return
        if (ReadAloud.speaking.value) {
            scheduleRestart(500)
            return
        }
        val detected = VoiceRecognizer.detectEngine(this)
        val onDeviceAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(this) }.getOrDefault(false)
        val engine = if (onDeviceAvailable) VoiceEngine.OnDevice else detected
        val r = when (engine) {
            is VoiceEngine.Service -> SpeechRecognizer.createSpeechRecognizer(this, ComponentName(engine.packageName, engine.className))
            VoiceEngine.OnDevice -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SpeechRecognizer.createOnDeviceSpeechRecognizer(this) else null
            VoiceEngine.Dialog -> null
        }
        if (r == null) {
            Log.w(TAG, "no speech recognizer for wake phrase")
            stopSelf()
            return
        }
        recognizer?.destroy()
        recognizer = r
        r.setRecognitionListener(this)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, BRAZILIAN_PORTUGUESE_TAG)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, BRAZILIAN_PORTUGUESE_TAG)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        runCatching { r.startListening(intent) }.onFailure { scheduleRestart(1_500) }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!running || restarting) return
        restarting = true
        main.postDelayed({
            restarting = false
            if (running) startListening()
        }, delayMs)
    }

    private fun wakeMatched(text: String): Boolean =
        wakePhraseMatches(text, VoiceAssistantCenter.config.value.wakePhrase, BRAZILIAN_PORTUGUESE)

    private fun wake(spoken: String = "") {
        val phrase = VoiceAssistantCenter.config.value.wakePhrase
        val command = if (phrase.isBlank()) "" else spoken.replace(Regex(Regex.escape(phrase), RegexOption.IGNORE_CASE), "").trimStart(',', ':', ' ', '.').trim()
        if (command.length > 2) VoiceAssistantCenter.submitSpeech(command)
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_OPEN_VOICE, true)
        startActivity(intent)
        recognizer?.cancel()
        scheduleRestart(1_200)
    }

    override fun onPartialResults(partialResults: Bundle?) {
        // Waiting for the final utterance avoids firing after only the wake phrase when the user is saying
        // "Nexus, <command>" in one breath; it also reduces false activations.
    }

    override fun onResults(results: Bundle?) {
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if (!ReadAloud.speaking.value && wakeMatched(text)) wake(text) else scheduleRestart(350)
    }

    override fun onError(error: Int) = scheduleRestart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1_500 else 500)
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onEvent(eventType: Int, params: Bundle?) {}

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WakeWordService"
        private const val ID = 4317
        const val ACTION_START = "com.nexusai.voice.WAKE_START"
        const val ACTION_STOP = "com.nexusai.voice.WAKE_STOP"
    }
}

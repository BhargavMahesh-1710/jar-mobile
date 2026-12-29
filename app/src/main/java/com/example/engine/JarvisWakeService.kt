package com.example.engine

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

private const val TAG = "JarvisWakeService"
private const val CHANNEL_STATUS = "jarvis_wake_status"
private const val CHANNEL_TRIGGER = "jarvis_wake_trigger"
private const val NOTIF_ID_STATUS = 4101
private const val NOTIF_ID_TRIGGER = 4102

const val ACTION_START_WAKE = "com.example.action.START_WAKE"
const val ACTION_STOP_WAKE = "com.example.action.STOP_WAKE"
const val ACTION_PAUSE_WAKE = "com.example.action.PAUSE_WAKE"
const val ACTION_RESUME_WAKE = "com.example.action.RESUME_WAKE"
const val EXTRA_WAKE_PHRASE = "extra_wake_phrase"
const val EXTRA_WAKE_TRIGGERED = "extra_wake_triggered"
const val EXTRA_WAKE_COMMAND = "extra_wake_command"
const val EXTRA_MATCHED_PHRASE = "extra_matched_phrase"

data class WakeDetection(
    val matchedPhrase: String,
    val trailingCommand: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object WakeWordMatcher {
    fun parsePhrases(rawConfig: String): List<String> {
        val parsed = rawConfig
            .split(",", "|", "/")
            .map { normalize(it) }
            .filter { it.length >= 3 }
        return if (parsed.isEmpty()) listOf("hey mahi", "hey buddy") else parsed.distinct()
    }

    fun normalize(input: String): String =
        input.lowercase(Locale.getDefault())
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun matchTranscript(transcript: String, configuredPhrases: String): WakeDetection? {
        val norm = normalize(transcript)
        if (norm.isEmpty()) return null
        val candidates = parsePhrases(configuredPhrases)
        for (phrase in candidates) {
            val idx = norm.indexOf(phrase)
            if (idx >= 0) {
                val trailing = norm.substring(idx + phrase.length).trim()
                return WakeDetection(matchedPhrase = phrase, trailingCommand = trailing)
            }
            // Common STT phonetic variants for "hey mahi" / "hey buddy"
            if (phrase == "hey mahi") {
                val variants = listOf("hey mahi", "hi mahi", "hay mahi", "hey maahi", "hey my")
                for (v in variants) {
                    val vIdx = norm.indexOf(v)
                    if (vIdx >= 0) {
                        return WakeDetection(
                            matchedPhrase = "hey mahi",
                            trailingCommand = norm.substring(vIdx + v.length).trim()
                        )
                    }
                }
            }
            if (phrase == "hey buddy") {
                val variants = listOf("hey buddy", "hi buddy", "hay buddy", "hey body")
                for (v in variants) {
                    val vIdx = norm.indexOf(v)
                    if (vIdx >= 0) {
                        return WakeDetection(
                            matchedPhrase = "hey buddy",
                            trailingCommand = norm.substring(vIdx + v.length).trim()
                        )
                    }
                }
            }
        }
        return null
    }
}

object WakeServiceState {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _pausedForManualMic = MutableStateFlow(false)
    val pausedForManualMic: StateFlow<Boolean> = _pausedForManualMic.asStateFlow()

    private val _activePhraseConfig = MutableStateFlow("hey mahi, hey buddy")
    val activePhraseConfig: StateFlow<String> = _activePhraseConfig.asStateFlow()

    private val _lastStatusText = MutableStateFlow("Standby")
    val lastStatusText: StateFlow<String> = _lastStatusText.asStateFlow()

    private val _wakeEvents = MutableSharedFlow<WakeDetection>(extraBufferCapacity = 4)
    val wakeEvents: SharedFlow<WakeDetection> = _wakeEvents.asSharedFlow()

    internal fun setRunning(value: Boolean) { _running.value = value }
    internal fun setPaused(value: Boolean) { _pausedForManualMic.value = value }
    internal fun setPhraseConfig(value: String) { _activePhraseConfig.value = value }
    internal fun setStatus(value: String) { _lastStatusText.value = value }
    internal fun emitWake(detection: WakeDetection) { _wakeEvents.tryEmit(detection) }
}

class JarvisWakeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var speechRecognizer: SpeechRecognizer? = null
    private var phraseConfig: String = "hey mahi, hey buddy"
    private var paused = false
    private var destroying = false
    private var isListeningNow = false
    private var lastTriggerMs = 0L

    private val restartRunnable = Runnable {
        if (!destroying && !paused) {
            startRecognitionLoop()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_WAKE -> {
                destroying = true
                handler.removeCallbacks(restartRunnable)
                destroyRecognizer()
                WakeServiceState.setRunning(false)
                WakeServiceState.setPaused(false)
                WakeServiceState.setStatus("Off")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_WAKE -> {
                paused = true
                handler.removeCallbacks(restartRunnable)
                destroyRecognizer()
                WakeServiceState.setPaused(true)
                WakeServiceState.setStatus("Paused for active voice")
                updateStatusNotification("Paused while Jarvis listens directly")
                return START_STICKY
            }
            ACTION_RESUME_WAKE -> {
                paused = false
                WakeServiceState.setPaused(false)
                val nextPhrase = intent.getStringExtra(EXTRA_WAKE_PHRASE)
                if (!nextPhrase.isNullOrBlank()) {
                    phraseConfig = nextPhrase
                    WakeServiceState.setPhraseConfig(phraseConfig)
                }
                WakeServiceState.setStatus("Listening for ${formatDisplayPhrases()}")
                updateStatusNotification("Listening for ${formatDisplayPhrases()}")
                scheduleRestart(350L)
                return START_STICKY
            }
            else -> {
                if (!hasMicPermission()) {
                    WakeServiceState.setRunning(false)
                    WakeServiceState.setStatus("Microphone permission needed")
                    stopSelf()
                    return START_NOT_STICKY
                }
                val newPhrase = intent?.getStringExtra(EXTRA_WAKE_PHRASE)
                if (!newPhrase.isNullOrBlank()) {
                    phraseConfig = newPhrase
                }
                WakeServiceState.setPhraseConfig(phraseConfig)
                destroying = false
                paused = false
                WakeServiceState.setPaused(false)

                val started = startForegroundSafely()
                if (!started) {
                    WakeServiceState.setRunning(false)
                    WakeServiceState.setStatus("Blocked by system policy; open app to start")
                    stopSelf()
                    return START_NOT_STICKY
                }
                WakeServiceState.setRunning(true)
                WakeServiceState.setStatus("Listening for ${formatDisplayPhrases()}")
                scheduleRestart(250L)
                return START_STICKY
            }
        }
    }

    private fun startForegroundSafely(): Boolean {
        val notification = buildStatusNotification("Listening for ${formatDisplayPhrases()}")
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID_STATUS,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIF_ID_STATUS, notification)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Unable to start microphone foreground service", e)
            false
        }
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun formatDisplayPhrases(): String =
        WakeWordMatcher.parsePhrases(phraseConfig)
            .joinToString(" / ") { phrase ->
                "\"" + phrase.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } } + "\""
            }

    private fun scheduleRestart(delayMs: Long) {
        handler.removeCallbacks(restartRunnable)
        handler.postDelayed(restartRunnable, delayMs)
    }

    private fun startRecognitionLoop() {
        if (destroying || paused || !hasMicPermission() || isListeningNow) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            WakeServiceState.setStatus("Speech service unavailable on device")
            return
        }
        destroyRecognizer()
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListeningNow = true
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    isListeningNow = false
                }

                override fun onError(error: Int) {
                    isListeningNow = false
                    val backoff = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            WakeServiceState.setStatus("Mic permission revoked")
                            return
                        }
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1400L
                        SpeechRecognizer.ERROR_CLIENT -> 1200L
                        SpeechRecognizer.ERROR_NETWORK -> 2500L
                        else -> 550L
                    }
                    scheduleRestart(backoff)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    val match = WakeWordMatcher.matchTranscript(text, phraseConfig)
                    if (match != null) {
                        val now = System.currentTimeMillis()
                        if (now - lastTriggerMs > 2800L && match.trailingCommand.isEmpty()) {
                            // Keep waiting briefly in case user says a command right after "hey mahi"
                            return
                        }
                    }
                }

                override fun onResults(results: Bundle?) {
                    isListeningNow = false
                    val candidates = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        .orEmpty()
                    val matched = candidates.firstNotNullOfOrNull {
                        WakeWordMatcher.matchTranscript(it, phraseConfig)
                    }
                    if (matched != null) {
                        val now = System.currentTimeMillis()
                        if (now - lastTriggerMs > 2500L) {
                            lastTriggerMs = now
                            onWakePhraseDetected(matched)
                            // Pause briefly so MainActivity can own the mic/TTS cleanly
                            scheduleRestart(3500L)
                            return
                        }
                    }
                    scheduleRestart(350L)
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            }
            recognizer.startListening(intent)
        } catch (e: Exception) {
            isListeningNow = false
            Log.w(TAG, "Wake recognizer error: ${e.message}")
            scheduleRestart(1500L)
        }
    }

    @Suppress("DEPRECATION")
    private fun onWakePhraseDetected(detection: WakeDetection) {
        WakeServiceState.setStatus("Woke on \"${detection.matchedPhrase}\"")
        WakeServiceState.emitWake(detection)

        // Pulse screen wake lock so display lights up on lock screen where supported
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "jarvis:wake_trigger"
            )
            wl.acquire(4000L)
        } catch (e: Exception) {
            Log.w(TAG, "WakeLock skipped: ${e.message}")
        }

        val wakeIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_WAKE_TRIGGERED, true)
            putExtra(EXTRA_MATCHED_PHRASE, detection.matchedPhrase)
            putExtra(EXTRA_WAKE_COMMAND, detection.trailingCommand)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            901,
            wakeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Direct launch attempt + compliant full-screen notification for locked/backgrounded Android 14+ devices
        try {
            startActivity(wakeIntent)
        } catch (_: Exception) {
            // Android 14+ may defer background activity launch; full-screen notification wakes the HUD cleanly
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val triggerNotif = NotificationCompat.Builder(this, CHANNEL_TRIGGER)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Jarvis V2 Awake")
            .setContentText(
                if (detection.trailingCommand.isNotBlank()) "Running: ${detection.trailingCommand}"
                else "Heard \"${detection.matchedPhrase}\" — tap or unlock to continue"
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setFullScreenIntent(pendingIntent, true)
            .setContentIntent(pendingIntent)
            .build()
        nm.notify(NOTIF_ID_TRIGGER, triggerNotif)
    }

    private fun destroyRecognizer() {
        isListeningNow = false
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {
        }
        speechRecognizer = null
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val statusChannel = NotificationChannel(
                CHANNEL_STATUS,
                "Jarvis Always-On Mic",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent indicator while listening for your wake phrase"
                setShowBadge(false)
            }
            val triggerChannel = NotificationChannel(
                CHANNEL_TRIGGER,
                "Jarvis Wake Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Wakes the screen when Hey Mahi or Hey Buddy is detected"
            }
            nm.createNotificationChannel(statusChannel)
            nm.createNotificationChannel(triggerChannel)
        }
    }

    private fun buildStatusNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, JarvisWakeService::class.java).apply { action = ACTION_STOP_WAKE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_STATUS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Jarvis V2 Wake Guard Active")
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, "Open", openIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun updateStatusNotification(statusText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID_STATUS, buildStatusNotification(statusText))
    }

    override fun onDestroy() {
        destroying = true
        handler.removeCallbacks(restartRunnable)
        destroyRecognizer()
        WakeServiceState.setRunning(false)
        WakeServiceState.setPaused(false)
        super.onDestroy()
    }

    companion object {
        fun start(context: Context, wakePhrase: String) {
            val intent = Intent(context, JarvisWakeService::class.java).apply {
                action = ACTION_START_WAKE
                putExtra(EXTRA_WAKE_PHRASE, wakePhrase)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                Log.w(TAG, "startForegroundService failed: ${e.message}")
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, JarvisWakeService::class.java).apply {
                action = ACTION_STOP_WAKE
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun pause(context: Context) {
            if (!WakeServiceState.running.value) return
            val intent = Intent(context, JarvisWakeService::class.java).apply {
                action = ACTION_PAUSE_WAKE
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun resume(context: Context, wakePhrase: String) {
            if (!WakeServiceState.running.value) return
            val intent = Intent(context, JarvisWakeService::class.java).apply {
                action = ACTION_RESUME_WAKE
                putExtra(EXTRA_WAKE_PHRASE, wakePhrase)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}

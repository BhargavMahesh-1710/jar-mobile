package com.example

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.data.firebase.configureAppCheck
import com.example.engine.EXTRA_MATCHED_PHRASE
import com.example.engine.EXTRA_WAKE_COMMAND
import com.example.engine.EXTRA_WAKE_TRIGGERED
import com.example.engine.WakeDetection
import com.example.ui.JarvisAppRoot
import com.example.ui.theme.JarvisV2Theme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainActivity : ComponentActivity() {
    private val _incomingWake = MutableStateFlow<WakeDetection?>(null)
    val incomingWake: StateFlow<WakeDetection?> = _incomingWake.asStateFlow()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure Firebase App Check with launch intent before any UI or Firebase calls
        configureAppCheck(this, intent)

        // Enable waking & showing Jarvis HUD above the lock screen when triggered by voice
        applyLockScreenFlags()

        // STEP 2: Enable edge-to-edge dark cockpit rendering
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        handleWakeIntent(intent)

        // STEP 3: Mount Compose UI
        setContent {
            JarvisV2Theme {
                JarvisAppRoot(
                    pendingWakeFlow = incomingWake,
                    onConsumeWake = { _incomingWake.value = null },
                    onRequestUnlock = { dismissLockScreenIfPossible() },
                    onWindowBrightnessUpdate = { fraction ->
                        val lp = window.attributes
                        lp.screenBrightness = fraction.coerceIn(0.05f, 1.0f)
                        window.attributes = lp
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun applyLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
    }

    private fun dismissLockScreenIfPossible() {
        applyLockScreenFlags()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked == true) {
                // On Swipe/no-PIN devices this unlocks hands-free; on PIN/biometric devices Android displays the secure unlock prompt.
                km.requestDismissKeyguard(this, null)
            }
        }
    }

    private fun handleWakeIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_WAKE_TRIGGERED, false) == true) {
            val phrase = intent.getStringExtra(EXTRA_MATCHED_PHRASE).orEmpty().ifBlank { "hey mahi" }
            val trailing = intent.getStringExtra(EXTRA_WAKE_COMMAND).orEmpty()
            intent.removeExtra(EXTRA_WAKE_TRIGGERED)
            dismissLockScreenIfPossible()
            _incomingWake.value = WakeDetection(matchedPhrase = phrase, trailingCommand = trailing)
        }
    }
}

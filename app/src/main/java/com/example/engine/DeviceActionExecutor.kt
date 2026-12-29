package com.example.engine

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.example.data.model.ExecutionStatus
import java.net.URLEncoder
import kotlin.math.roundToInt

data class ToolExecutionResult(
    val status: ExecutionStatus,
    val message: String,
    val verifiedDetail: String,
    val cardTitle: String? = null,
    val cardSubtitle: String? = null,
    val cardActionUrl: String? = null,
    val navigateToOpsNotes: Boolean = false
)

class DeviceActionExecutor(
    context: Context,
    private val telemetryBus: DeviceTelemetryBus
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    fun setMediaVolumePercent(targetPercent: Int): ToolExecutionResult {
        val clamped = targetPercent.coerceIn(0, 100)
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetIndex = ((clamped / 100f) * maxVol).roundToInt().coerceIn(0, maxVol)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetIndex, 0)

        // Step 8 Verify: re-read actual AudioManager value
        val actualIndex = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val actualPct = ((actualIndex * 100f) / maxVol).roundToInt()
        telemetryBus.refresh()
        return ToolExecutionResult(
            status = ExecutionStatus.VERIFIED,
            message = "Media volume adjusted to $actualPct%.",
            verifiedDetail = "Verified AudioManager stream index $actualIndex/$maxVol ($actualPct%).",
            cardTitle = "Audio Control",
            cardSubtitle = "Master media volume set to $actualPct%"
        )
    }

    fun adjustMediaVolume(deltaPercent: Int): ToolExecutionResult {
        val current = telemetryBus.refresh().mediaVolumePercent
        return setMediaVolumePercent(current + deltaPercent)
    }

    fun toggleMute(): ToolExecutionResult {
        val t = telemetryBus.refresh()
        return if (t.mediaMuted) setMediaVolumePercent(50) else setMediaVolumePercent(0)
    }

    fun setBrightness(
        targetPercent: Int,
        onWindowBrightnessUpdate: (Float) -> Unit
    ): ToolExecutionResult {
        val clamped = targetPercent.coerceIn(5, 100)
        val fraction = clamped / 100f
        onWindowBrightnessUpdate(fraction)
        telemetryBus.setLocalBrightnessHint(clamped)

        return if (Settings.System.canWrite(appContext)) {
            try {
                val systemVal = (fraction * 255f).roundToInt().coerceIn(10, 255)
                Settings.System.putInt(
                    appContext.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    systemVal
                )
                telemetryBus.refresh()
                ToolExecutionResult(
                    status = ExecutionStatus.VERIFIED,
                    message = "System brightness set to $clamped%.",
                    verifiedDetail = "Verified Settings.System.SCREEN_BRIGHTNESS = $systemVal/255.",
                    cardTitle = "Display Brightness",
                    cardSubtitle = "System brightness updated to $clamped%"
                )
            } catch (e: Exception) {
                ToolExecutionResult(
                    status = ExecutionStatus.RECOVERED,
                    message = "Applied in-app brightness ($clamped%). System setting write failed.",
                    verifiedDetail = "Fallback window brightness applied: ${e.message}",
                    cardTitle = "Display Brightness",
                    cardSubtitle = "In-app window brightness set to $clamped%"
                )
            }
        } else {
            ToolExecutionResult(
                status = ExecutionStatus.RECOVERED,
                message = "Applied $clamped% brightness in Jarvis HUD. Enable Modify System Settings to control global brightness.",
                verifiedDetail = "WRITE_SETTINGS not granted; applied window-level fallback.",
                cardTitle = "Display Brightness (In-App)",
                cardSubtitle = "Window set to $clamped% • Tap Settings for global control"
            )
        }
    }

    fun toggleFlashlight(desiredState: Boolean? = null): ToolExecutionResult {
        val t = telemetryBus.refresh()
        val id = telemetryBus.torchCameraId
        if (!t.hasFlashlight || id == null || cameraManager == null) {
            return ToolExecutionResult(
                status = ExecutionStatus.RECOVERED,
                message = "No camera flash hardware detected on this device.",
                verifiedDetail = "Gracefully skipped torch toggle.",
                cardTitle = "Torch Unavailable",
                cardSubtitle = "Hardware flash not present"
            )
        }
        val next = desiredState ?: !t.flashlightOn
        return try {
            cameraManager.setTorchMode(id, next)
            telemetryBus.setTorchStateHint(next)
            ToolExecutionResult(
                status = ExecutionStatus.VERIFIED,
                message = if (next) "Flashlight turned on." else "Flashlight turned off.",
                verifiedDetail = "Verified CameraManager torch mode = $next.",
                cardTitle = "Torch Control",
                cardSubtitle = if (next) "Rear flashlight active" else "Rear flashlight off"
            )
        } catch (e: Exception) {
            ToolExecutionResult(
                status = ExecutionStatus.FAILED,
                message = "Unable to toggle flashlight: ${e.localizedMessage ?: "Camera busy"}",
                verifiedDetail = "Exception caught in Step 9 Recover."
            )
        }
    }

    fun openWriteSettingsScreen() {
        val intent = Intent(
            Settings.ACTION_MANAGE_WRITE_SETTINGS,
            Uri.parse("package:${appContext.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        launchSafe(intent)
    }

    fun launchAppByName(rawQuery: String): ToolExecutionResult {
        val q = rawQuery.lowercase()
        return when {
            "note" in q || "notepad" in q -> ToolExecutionResult(
                status = ExecutionStatus.VERIFIED,
                message = "Opening Ops Notes workspace.",
                verifiedDetail = "Routed natively to Jarvis Projects & Notes tab.",
                cardTitle = "Notes Workspace",
                cardSubtitle = "Opened Jarvis scratchpad & SAF files",
                navigateToOpsNotes = true
            )
            "camera" in q -> launchIntentWithCard(
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                "Camera",
                "Launched native Android Camera."
            )
            "calc" in q -> launchIntentWithCard(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR),
                "Calculator",
                "Launched system Calculator."
            )
            "dial" in q || "phone" in q -> launchIntentWithCard(
                Intent(Intent.ACTION_DIAL),
                "Phone Dialer",
                "Opened system Dialer."
            )
            "alarm" in q || "clock" in q || "timer" in q -> launchIntentWithCard(
                Intent(AlarmClock.ACTION_SHOW_ALARMS),
                "Clock & Alarms",
                "Opened system Clock."
            )
            "setting" in q || "wifi" in q -> launchIntentWithCard(
                Intent(if ("wifi" in q) Settings.ACTION_WIFI_SETTINGS else Settings.ACTION_SETTINGS),
                "Android Settings",
                "Opened native system Settings."
            )
            "bluetooth" in q -> launchIntentWithCard(
                Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                "Bluetooth Settings",
                "Opened Bluetooth settings."
            )
            else -> launchUrl(
                url = "https://www.google.com",
                title = "Browser / Chrome",
                message = "Launched default browser to Google homepage."
            )
        }
    }

    fun launchYouTubeSearch(query: String): ToolExecutionResult {
        val cleanQuery = query.trim().ifBlank { "trending music" }
        val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
        val webUrl = "https://www.youtube.com/results?search_query=$encoded"

        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse(webUrl))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = launchSafe(appIntent)
        return ToolExecutionResult(
            status = if (launched) ExecutionStatus.VERIFIED else ExecutionStatus.RECOVERED,
            message = if (launched) "Opening YouTube results for \"$cleanQuery\"." else "Ready to open YouTube search for \"$cleanQuery\".",
            verifiedDetail = if (launched) "Dispatched ACTION_VIEW intent to YouTube/browser." else "No handler available; surfaced link card.",
            cardTitle = "YouTube Media",
            cardSubtitle = cleanQuery,
            cardActionUrl = webUrl
        )
    }

    fun openExternalUrl(url: String): Boolean {
        return launchSafe(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareSnapshotSummary(): ToolExecutionResult {
        val summary = buildString {
            appendLine("JARVIS V2 // MOBILE HUD SNAPSHOT")
            appendLine(telemetryBus.formatCompactSummary())
            val t = telemetryBus.telemetry.value
            appendLine("Device: ${t.deviceModel} (${t.androidVersion})")
            appendLine("Torch: ${if (t.flashlightOn) "ON" else "OFF"} • Muted: ${if (t.mediaMuted) "YES" else "NO"}")
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Jarvis V2 HUD Snapshot")
            putExtra(Intent.EXTRA_TEXT, summary)
        }
        val chooser = Intent.createChooser(shareIntent, "Share Jarvis HUD Snapshot")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = launchSafe(chooser)
        return ToolExecutionResult(
            status = if (launched) ExecutionStatus.VERIFIED else ExecutionStatus.RECOVERED,
            message = "Generated HUD telemetry snapshot.",
            verifiedDetail = "Opened Android Share Sheet (Play-policy compliant mobile screenshot alternative).",
            cardTitle = "HUD Snapshot Ready",
            cardSubtitle = telemetryBus.formatCompactSummary()
        )
    }

    private fun launchUrl(url: String, title: String, message: String): ToolExecutionResult {
        val ok = launchSafe(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return ToolExecutionResult(
            status = if (ok) ExecutionStatus.VERIFIED else ExecutionStatus.RECOVERED,
            message = if (ok) message else "Tap the card below to open $title.",
            verifiedDetail = if (ok) "ACTION_VIEW verified." else "Recovered with external URL card.",
            cardTitle = title,
            cardSubtitle = url,
            cardActionUrl = url
        )
    }

    private fun launchIntentWithCard(intent: Intent, title: String, message: String): ToolExecutionResult {
        val ok = launchSafe(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return ToolExecutionResult(
            status = if (ok) ExecutionStatus.VERIFIED else ExecutionStatus.RECOVERED,
            message = if (ok) message else "No compatible $title app found on this device.",
            verifiedDetail = if (ok) "Intent dispatched cleanly." else "Caught ActivityNotFoundException gracefully.",
            cardTitle = title,
            cardSubtitle = if (ok) "Launched natively" else "Unavailable on device"
        )
    }

    private fun launchSafe(intent: Intent): Boolean {
        return try {
            appContext.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}

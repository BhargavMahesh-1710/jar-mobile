package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import com.example.data.model.TelemetrySnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

class DeviceTelemetryBus(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private val _telemetry = MutableStateFlow(TelemetrySnapshot())
    val telemetry: StateFlow<TelemetrySnapshot> = _telemetry.asStateFlow()

    private var torchEnabled = false
    private var appBrightnessPercent = 65

    val torchCameraId: String? by lazy {
        try {
            cameraManager?.cameraIdList?.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (_: Exception) {
            null
        }
    }

    init {
        registerTorchCallback()
        refresh()
    }

    private fun registerTorchCallback() {
        val cm = cameraManager ?: return
        try {
            cm.registerTorchCallback(
                object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        if (cameraId == torchCameraId) {
                            torchEnabled = enabled
                            refresh()
                        }
                    }
                },
                null
            )
        } catch (_: Exception) {
            // Gracefully ignore on devices without flash hardware
        }
    }

    fun setLocalBrightnessHint(percent: Int) {
        appBrightnessPercent = percent.coerceIn(5, 100)
        refresh()
    }

    fun setTorchStateHint(enabled: Boolean) {
        torchEnabled = enabled
        refresh()
    }

    fun refresh(): TelemetrySnapshot {
        val batteryIntent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt() else 0
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempC = (batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val healthCode = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
        val healthLabel = when (healthCode) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Warm"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Degraded"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "High V"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Nominal"
        }

        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)
        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
        val availRamMb = memInfo.availMem / (1024L * 1024L)
        val usedRamMb = (totalRamMb - availRamMb).coerceAtLeast(0L)

        val statFs = StatFs(Environment.getDataDirectory().path)
        val freeStorageGb = statFs.availableBytes / (1024f * 1024f * 1024f)
        val totalStorageGb = (statFs.totalBytes / (1024f * 1024f * 1024f)).coerceAtLeast(1f)

        val activeNetwork = connectivityManager.activeNetwork
        val caps = activeNetwork?.let { connectivityManager.getNetworkCapabilities(it) }
        val connected = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val netLabel = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Connected"
        }

        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val volPct = ((curVol * 100f) / maxVol).roundToInt().coerceIn(0, 100)
        val muted = curVol == 0

        val canWrite = Settings.System.canWrite(appContext)
        val brightPct = if (canWrite) {
            try {
                val raw = Settings.System.getInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                ((raw / 255f) * 100f).roundToInt().coerceIn(1, 100)
            } catch (_: Exception) {
                appBrightnessPercent
            }
        } else {
            appBrightnessPercent
        }

        val hasFlash = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH) &&
            torchCameraId != null

        val snapshot = TelemetrySnapshot(
            batteryPercent = pct,
            charging = charging,
            batteryTempC = tempC,
            batteryVoltageMv = voltageMv,
            batteryHealth = healthLabel,
            ramUsedMb = usedRamMb,
            ramTotalMb = totalRamMb,
            storageFreeGb = freeStorageGb,
            storageTotalGb = totalStorageGb,
            networkLabel = netLabel,
            connected = connected,
            mediaVolumePercent = volPct,
            mediaMuted = muted,
            brightnessPercent = brightPct,
            canWriteSystemSettings = canWrite,
            flashlightOn = torchEnabled,
            hasFlashlight = hasFlash,
            androidVersion = "Android ${Build.VERSION.RELEASE}",
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}"
        )
        _telemetry.value = snapshot
        return snapshot
    }

    fun formatCompactSummary(): String {
        val t = refresh()
        return "Battery ${t.batteryPercent}% (${if (t.charging) "charging" else "discharging"}, ${t.batteryTempC}C), " +
            "RAM ${t.ramUsedMb}/${t.ramTotalMb}MB, Storage ${"%.1f".format(t.storageFreeGb)}/${"%.1f".format(t.storageTotalGb)}GB free, " +
            "Volume ${t.mediaVolumePercent}%, Brightness ${t.brightnessPercent}%, Network ${t.networkLabel}"
    }
}

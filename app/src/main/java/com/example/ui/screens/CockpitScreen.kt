package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.HistoryEntry
import com.example.data.model.RiskLevel
import com.example.data.model.TelemetrySnapshot
import com.example.data.model.UiState
import com.example.ui.components.RiskBadge
import com.example.ui.theme.LocalJarvisColors
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun CockpitScreen(
    telemetry: TelemetrySnapshot,
    historyState: UiState<List<HistoryEntry>>,
    onRefreshTelemetry: () -> Unit,
    onVolumeChange: (Int) -> Unit,
    onToggleMute: () -> Unit,
    onBrightnessChange: (Int) -> Unit,
    onToggleFlashlight: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onLaunchQuickApp: (String) -> Unit
) {
    val jarvis = LocalJarvisColors.current
    var riskFilter by remember { mutableStateOf<RiskLevel?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Cockpit",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${telemetry.deviceModel} • ${telemetry.androidVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefreshTelemetry,
                    modifier = Modifier.testTag("cockpit_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh telemetry",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Live Telemetry 2x2 Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryGaugeCard(
                        title = "BATTERY",
                        primaryValue = "${telemetry.batteryPercent}%",
                        subtitle = "${if (telemetry.charging) "Charging" else "Discharging"} • ${telemetry.batteryTempC}°C",
                        progress = telemetry.batteryPercent / 100f,
                        icon = Icons.Rounded.BatteryChargingFull,
                        accent = if (telemetry.batteryPercent < 20) jarvis.danger else jarvis.verified,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryGaugeCard(
                        title = "RAM USAGE",
                        primaryValue = "${(telemetry.ramUsageFraction * 100).toInt()}%",
                        subtitle = "${telemetry.ramUsedMb} / ${telemetry.ramTotalMb} MB",
                        progress = telemetry.ramUsageFraction,
                        icon = Icons.Rounded.Memory,
                        accent = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryGaugeCard(
                        title = "STORAGE FREE",
                        primaryValue = "${"%.1f".format(telemetry.storageFreeGb)} GB",
                        subtitle = "of ${"%.0f".format(telemetry.storageTotalGb)} GB total",
                        progress = telemetry.storageUsedFraction,
                        icon = Icons.Rounded.Storage,
                        accent = jarvis.caution,
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryGaugeCard(
                        title = "NETWORK",
                        primaryValue = telemetry.networkLabel,
                        subtitle = if (telemetry.connected) "Live telemetry OK" else "Check connection",
                        progress = if (telemetry.connected) 1f else 0.1f,
                        icon = Icons.Rounded.Wifi,
                        accent = if (telemetry.connected) jarvis.verified else jarvis.danger,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Hardware Sliders Card (Volume & Brightness)
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (telemetry.mediaMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Media Volume", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "${telemetry.mediaVolumePercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Slider(
                        value = telemetry.mediaVolumePercent.toFloat(),
                        onValueChange = { onVolumeChange(it.toInt()) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier.testTag("cockpit_volume_slider")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Brightness6,
                                contentDescription = null,
                                tint = jarvis.caution,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Display Brightness", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "${telemetry.brightnessPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = jarvis.caution
                        )
                    }
                    Slider(
                        value = telemetry.brightnessPercent.toFloat(),
                        onValueChange = { onBrightnessChange(it.toInt()) },
                        valueRange = 5f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = jarvis.caution,
                            activeTrackColor = jarvis.caution
                        ),
                        modifier = Modifier.testTag("cockpit_brightness_slider")
                    )
                    if (!telemetry.canWriteSystemSettings) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "In-app preview mode active",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = onOpenWriteSettings) {
                                Text("Enable Global", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        // Quick Controls Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickControlButton(
                    icon = if (telemetry.flashlightOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                    label = if (telemetry.flashlightOn) "Torch ON" else "Torch",
                    active = telemetry.flashlightOn,
                    onClick = onToggleFlashlight,
                    modifier = Modifier.weight(1f).testTag("quick_torch_button")
                )
                QuickControlButton(
                    icon = if (telemetry.mediaMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    label = if (telemetry.mediaMuted) "Muted" else "Mute",
                    active = telemetry.mediaMuted,
                    onClick = onToggleMute,
                    modifier = Modifier.weight(1f).testTag("quick_mute_button")
                )
                QuickControlButton(
                    icon = Icons.Rounded.CameraAlt,
                    label = "Camera",
                    active = false,
                    onClick = { onLaunchQuickApp("camera") },
                    modifier = Modifier.weight(1f).testTag("quick_camera_button")
                )
                QuickControlButton(
                    icon = Icons.Rounded.Settings,
                    label = "System",
                    active = false,
                    onClick = { onLaunchQuickApp("settings") },
                    modifier = Modifier.weight(1f).testTag("quick_settings_button")
                )
            }
        }

        // Activity & Command History Header + Filter Chips
        item {
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text("Execution History", style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(null to "All", RiskLevel.LOW to "LOW", RiskLevel.MEDIUM to "MEDIUM", RiskLevel.HIGH to "HIGH").forEach { (level, label) ->
                    FilterChip(
                        selected = riskFilter == level,
                        onClick = { riskFilter = level },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }

        when (historyState) {
            UiState.Loading -> item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }
            is UiState.Error -> item {
                Surface(
                    color = jarvis.dangerContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = historyState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = jarvis.danger,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
            is UiState.Success -> {
                val filtered = historyState.data.filter { entry ->
                    riskFilter == null || entry.riskLevel == riskFilter?.name
                }
                if (filtered.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.empty_history),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { entry ->
                        HistoryRowCard(entry)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun TelemetryGaugeCard(
    title: String,
    primaryValue: String,
    subtitle: String,
    progress: Float,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            }
            Text(primaryValue, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = accent,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun QuickControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(64.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun HistoryRowCard(entry: HistoryEntry) {
    val jarvis = LocalJarvisColors.current
    val risk = RiskLevel.fromRaw(entry.riskLevel)
    val timeLabel = remember(entry.createdAt) {
        entry.createdAt?.toDate()?.let {
            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(it)
        } ?: "now"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    RiskBadge(riskLevel = risk)
                    Text(
                        text = entry.toolId,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
                Text(
                    text = "$timeLabel • ${entry.latencyMs}ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = entry.directive,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${entry.decision} • ${entry.status} — ${entry.summary}",
                style = MaterialTheme.typography.bodyMedium,
                color = when (entry.status) {
                    "FAILED" -> jarvis.danger
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2
            )
        }
    }
}

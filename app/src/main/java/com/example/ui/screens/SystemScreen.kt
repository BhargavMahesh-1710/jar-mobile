package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.OperatorProfile
import com.example.data.model.TelemetrySnapshot
import com.example.data.model.ToolCatalog
import com.example.ui.components.RiskBadge
import com.example.ui.theme.LocalJarvisColors

@Composable
fun SystemScreen(
    selectedSegment: Int,
    onSelectSegment: (Int) -> Unit,
    profile: OperatorProfile,
    telemetry: TelemetrySnapshot,
    userEmail: String,
    hasMicPermission: Boolean,
    wakeRunning: Boolean,
    wakeStatusText: String,
    onTestToolDirective: (String) -> Unit,
    onSaveProfile: (String, Boolean, Double, Boolean, Boolean, Boolean, String) -> Unit,
    onToggleWakeService: (Boolean) -> Unit,
    onTestWakeTrigger: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        Text("System", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Tools Schema Registry • Operator Settings & Permissions",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))

        val segments = listOf("Tools", "Settings")
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            segments.forEachIndexed { index, label ->
                SegmentedButton(
                    selected = selectedSegment == index,
                    onClick = { onSelectSegment(index) },
                    shape = SegmentedButtonDefaults.itemShape(index, segments.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier.testTag("system_segment_${label.lowercase()}")
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (selectedSegment == 0) {
            ToolsRegistrySection(onTestToolDirective)
        } else {
            SettingsSection(
                profile = profile,
                telemetry = telemetry,
                userEmail = userEmail,
                hasMicPermission = hasMicPermission,
                wakeRunning = wakeRunning,
                wakeStatusText = wakeStatusText,
                onSaveProfile = onSaveProfile,
                onToggleWakeService = onToggleWakeService,
                onTestWakeTrigger = onTestWakeTrigger,
                onOpenWriteSettings = onOpenWriteSettings,
                onSignOut = onSignOut
            )
        }
    }
}

@Composable
private fun ToolsRegistrySection(
    onTestToolDirective: (String) -> Unit
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(ToolCatalog.tools, key = { it.toolId }) { tool ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(tool.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                tool.toolId,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        RiskBadge(tool.riskLevel)
                    }
                    Text(
                        tool.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Try: \"${tool.exampleDirective}\"",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { onTestToolDirective(tool.exampleDirective) },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("test_tool_${tool.toolId}")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SettingsSection(
    profile: OperatorProfile,
    telemetry: TelemetrySnapshot,
    userEmail: String,
    hasMicPermission: Boolean,
    wakeRunning: Boolean,
    wakeStatusText: String,
    onSaveProfile: (String, Boolean, Double, Boolean, Boolean, Boolean, String) -> Unit,
    onToggleWakeService: (Boolean) -> Unit,
    onTestWakeTrigger: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onSignOut: () -> Unit
) {
    val jarvis = LocalJarvisColors.current
    var name by remember(profile.operatorName) { mutableStateOf(profile.operatorName) }
    var autoSpeak by remember(profile.autoSpeak) { mutableStateOf(profile.autoSpeak) }
    var speechRate by remember(profile.speechRate) { mutableDoubleStateOf(profile.speechRate) }
    var batterySaver by remember(profile.batterySaverParticles) { mutableStateOf(profile.batterySaverParticles) }
    var strictMedium by remember(profile.strictMediumConfirm) { mutableStateOf(profile.strictMediumConfirm) }
    var wakeEnabled by remember(profile.wakeWordEnabled) { mutableStateOf(profile.wakeWordEnabled) }
    var wakePhrase by remember(profile.wakePhrase) { mutableStateOf(profile.wakePhrase) }
    var wakePermissionNote by remember { mutableStateOf(false) }

    val wakePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micOk = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission
        if (micOk) {
            wakePermissionNote = false
            wakeEnabled = true
            onToggleWakeService(true)
        } else {
            wakePermissionNote = true
            wakeEnabled = false
        }
    }

    LaunchedEffect(profile) {
        name = profile.operatorName
        autoSpeak = profile.autoSpeak
        speechRate = profile.speechRate
        batterySaver = profile.batterySaverParticles
        strictMedium = profile.strictMediumConfirm
        wakeEnabled = profile.wakeWordEnabled
        wakePhrase = profile.wakePhrase
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Operator Preferences Card
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Operator Profile", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Operator Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SettingToggleRow("Auto-speak replies (TTS)", "Vocalize responses through Wave Release state", autoSpeak) {
                    autoSpeak = it
                }
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("TTS Speech Rate", style = MaterialTheme.typography.bodyMedium)
                        Text("${"%.2f".format(speechRate)}x", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = speechRate.toFloat(),
                        onValueChange = { speechRate = it.toDouble() },
                        valueRange = 0.6f..1.8f
                    )
                }
                SettingToggleRow(
                    "Battery-saver orb physics",
                    "Use 110 particles instead of 210 to extend battery life",
                    batterySaver
                ) { batterySaver = it }
                SettingToggleRow(
                    "Strict MEDIUM-risk Gatekeeper",
                    "Require confirmation modal for brightness & snapshot tools",
                    strictMedium
                ) { strictMedium = it }

                Button(
                    onClick = {
                        val safePhrase = wakePhrase.trim().ifBlank { "hey mahi, hey buddy" }.take(80)
                        onSaveProfile(name, autoSpeak, speechRate, batterySaver, strictMedium, wakeEnabled, safePhrase)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_settings_button")
                ) {
                    Text("Save Preferences")
                }
            }
        }

        // Always-On Voice Wake & Lock-Screen Card
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                1.dp,
                if (wakeRunning) jarvis.verified.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            tint = if (wakeRunning) jarvis.verified else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text("Always-On Voice Wake", style = MaterialTheme.typography.titleLarge)
                    }
                    Surface(
                        color = if (wakeRunning) jarvis.verified.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = if (wakeRunning) "ACTIVE" else "STANDBY",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (wakeRunning) jarvis.verified else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = wakeStatusText.ifBlank {
                        if (wakeRunning) "Listening in background for wake phrase" else "Wake guard is paused"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (wakeRunning) jarvis.verified else MaterialTheme.colorScheme.onSurfaceVariant
                )

                SettingToggleRow(
                    title = "Always keep mic ready for wake word",
                    subtitle = "Runs a visible foreground notification so you can pause or stop anytime",
                    checked = wakeEnabled,
                    switchTestTag = "wake_enabled_switch"
                ) { enabled ->
                    if (!enabled) {
                        wakeEnabled = false
                        wakePermissionNote = false
                        onToggleWakeService(false)
                    } else if (!hasMicPermission || Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            arrayOf(Manifest.permission.RECORD_AUDIO)
                        }
                        wakePermissionLauncher.launch(perms)
                    } else {
                        wakeEnabled = true
                        wakePermissionNote = false
                        onToggleWakeService(true)
                    }
                }

                if (wakePermissionNote) {
                    Text(
                        text = "Microphone permission is required for always-on wake listening.",
                        style = MaterialTheme.typography.labelSmall,
                        color = jarvis.danger
                    )
                }

                Text(
                    text = "Wake Command Presets",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val presets = listOf(
                    "hey mahi, hey buddy",
                    "hey mahi",
                    "hey buddy",
                    "hey jarvis"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        val selected = wakePhrase.trim().equals(preset, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { wakePhrase = preset },
                            label = { Text(preset, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("wake_preset_${preset.replace(Regex("[^a-z0-9]+"), "_")}")
                        )
                    }
                }

                OutlinedTextField(
                    value = wakePhrase,
                    onValueChange = { if (it.length <= 80) wakePhrase = it },
                    label = { Text("Custom wake phrases (comma-separated)") },
                    supportingText = { Text("${wakePhrase.length}/80 • e.g. hey mahi, hey buddy") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wake_phrase_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onTestWakeTrigger,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("test_wake_trigger_button")
                    ) {
                        Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test Wake Trigger", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = {
                            val safePhrase = wakePhrase.trim().ifBlank { "hey mahi, hey buddy" }.take(80)
                            wakePhrase = safePhrase
                            onSaveProfile(name, autoSpeak, speechRate, batterySaver, strictMedium, wakeEnabled, safePhrase)
                        },
                        modifier = Modifier.testTag("save_wake_settings_button")
                    ) {
                        Text("Save Wake")
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Lock-screen note: When your phone uses Swipe or is unlocked, Jarvis opens hands-free immediately. For security, Android requires your PIN, pattern, or biometric to dismiss a locked screen — Jarvis will wake the display, appear over the lock screen, and prompt you to unlock.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // Permissions Health Card
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mobile Permissions Health", style = MaterialTheme.typography.titleLarge)
                PermissionRow("Microphone (Voice & RMS)", hasMicPermission)
                PermissionRow("Always-On Wake Guard Service", wakeRunning)
                PermissionRow("Hardware Torch", telemetry.hasFlashlight)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PermissionRow("Global Brightness Write", telemetry.canWriteSystemSettings, modifier = Modifier.weight(1f))
                    if (!telemetry.canWriteSystemSettings) {
                        TextButton(onClick = onOpenWriteSettings) { Text("Grant") }
                    }
                }
                PermissionRow("Zero-Permission Photo Picker & SAF", true)
            }
        }

        // Account Card
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Google Account", style = MaterialTheme.typography.titleLarge)
                Text(
                    userEmail.ifBlank { "Signed in" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = onSignOut,
                    border = BorderStroke(1.dp, jarvis.danger.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = jarvis.danger),
                    modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.sign_out))
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    switchTestTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier
        )
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    modifier: Modifier = Modifier
) {
    val jarvis = LocalJarvisColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
            contentDescription = null,
            tint = if (granted) jarvis.verified else jarvis.caution,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

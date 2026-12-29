package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.OperatorProfile
import com.example.data.model.PipelineStepSnapshot
import com.example.data.model.ReactorState
import com.example.data.model.TelemetrySnapshot
import com.example.data.model.ToolCatalog
import com.example.ui.components.NeuralReactorCanvas
import com.example.ui.components.PipelineHudStrip
import com.example.ui.theme.LocalJarvisColors

@Composable
fun ReactorScreen(
    isTabActive: Boolean,
    profile: OperatorProfile,
    telemetry: TelemetrySnapshot,
    reactorState: ReactorState,
    rmsLevel: Float,
    listening: Boolean,
    busy: Boolean,
    wakeRunning: Boolean,
    wakeStatusText: String,
    partialTranscript: String,
    lastReply: String,
    pipelineSteps: List<PipelineStepSnapshot>,
    hasMicPermission: () -> Boolean,
    onToggleMic: () -> Unit,
    onToggleWakeService: (Boolean) -> Unit,
    onSubmitDirective: (String) -> Unit
) {
    val jarvisColors = LocalJarvisColors.current
    var commandInput by remember { mutableStateOf("") }
    var micDeniedNote by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micDeniedNote = false
            onToggleMic()
        } else {
            micDeniedNote = true
        }
    }

    val wakePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val micOk = results[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission()
        if (micOk) {
            micDeniedNote = false
            onToggleWakeService(true)
        } else {
            micDeniedNote = true
        }
    }

    val handleWakeToggle = {
        if (wakeRunning) {
            onToggleWakeService(false)
        } else if (hasMicPermission()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                wakePermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
            } else {
                onToggleWakeService(true)
            }
        } else {
            val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                arrayOf(Manifest.permission.RECORD_AUDIO)
            }
            wakePermissionLauncher.launch(perms)
        }
    }

    val handleMicClick = {
        if (listening || hasMicPermission()) {
            micDeniedNote = false
            onToggleMic()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(jarvisColors.deepNavy.copy(alpha = 0.7f), MaterialTheme.colorScheme.background)
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header HUD Status Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "JARVIS V2",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Operator: ${profile.operatorName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudMiniChip(
                    icon = Icons.Rounded.BatteryChargingFull,
                    label = "${telemetry.batteryPercent}%",
                    tint = if (telemetry.batteryPercent < 20) jarvisColors.danger else jarvisColors.verified
                )
                HudMiniChip(
                    icon = Icons.Rounded.Wifi,
                    label = telemetry.networkLabel,
                    tint = if (telemetry.connected) MaterialTheme.colorScheme.primary else jarvisColors.steelTertiary
                )
            }
        }

        // State Label Pill
        Surface(
            color = when (reactorState) {
                ReactorState.ERROR -> jarvisColors.dangerContainer
                ReactorState.LISTENING -> jarvisColors.verifiedContainer
                ReactorState.THINKING -> MaterialTheme.colorScheme.surfaceVariant
                else -> MaterialTheme.colorScheme.primaryContainer
            },
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(
                1.dp,
                when (reactorState) {
                    ReactorState.ERROR -> jarvisColors.danger
                    ReactorState.LISTENING -> jarvisColors.verified
                    else -> MaterialTheme.colorScheme.primary
                }.copy(alpha = 0.55f)
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when (reactorState) {
                                ReactorState.ERROR -> jarvisColors.danger
                                ReactorState.LISTENING -> jarvisColors.verified
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                )
                Text(
                    text = reactorState.displayLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Always-On Wake Phrase Guard Pill ("hey mahi" / "hey buddy")
        Surface(
            onClick = handleWakeToggle,
            color = if (wakeRunning) jarvisColors.verifiedContainer else MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                if (wakeRunning) jarvisColors.verified.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("wake_guard_toggle_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = if (wakeRunning) jarvisColors.verified else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Column {
                        Text(
                            text = if (wakeRunning) "Always-On Wake ACTIVE" else "Enable Always-On Wake Mic",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (wakeRunning) jarvisColors.verified else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (wakeRunning) wakeStatusText else "Say \"Hey Mahi\" or \"Hey Buddy\" to wake HUD",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = if (wakeRunning) "ON" else "START",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (wakeRunning) jarvisColors.verified else MaterialTheme.colorScheme.primary
                )
            }
        }

        // Living 210-particle Neural Reactor Hologram
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp),
            contentAlignment = Alignment.Center
        ) {
            NeuralReactorCanvas(
                state = reactorState,
                rmsLevel = rmsLevel,
                batterySaver = profile.batterySaverParticles,
                active = isTabActive,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("neural_reactor_orb"),
                onTapOrb = handleMicClick
            )
        }

        // Real Mic RMS Meter when listening
        if (listening) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Microphone amplitude",
                    tint = jarvisColors.verified,
                    modifier = Modifier.size(18.dp)
                )
                LinearProgressIndicator(
                    progress = { rmsLevel.coerceIn(0.05f, 1f) },
                    modifier = Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = jarvisColors.verified,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
                Text(
                    text = "${(rmsLevel * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = jarvisColors.verified
                )
            }
        }

        // Primary Mic Toggle Button (generous touch target)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FloatingActionButton(
                onClick = handleMicClick,
                containerColor = if (listening) jarvisColors.danger else MaterialTheme.colorScheme.primary,
                contentColor = if (listening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                shape = CircleShape,
                modifier = Modifier
                    .size(64.dp)
                    .testTag("reactor_mic_button")
            ) {
                Icon(
                    imageVector = if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.cd_mic_toggle),
                    modifier = Modifier.size(30.dp)
                )
            }
        }

        Text(
            text = when {
                listening && partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                listening -> "Listening for live voice waveform…"
                micDeniedNote -> stringResource(R.string.mic_denied_fallback)
                else -> "Tap the orb or mic to speak • Drag orb for repulsion physics"
            },
            style = MaterialTheme.typography.labelSmall,
            color = if (micDeniedNote) jarvisColors.caution else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        // Live 11-Step Pipeline HUD Strip
        PipelineHudStrip(
            steps = pipelineSteps,
            modifier = Modifier.padding(top = 2.dp)
        )

        // Spoken / Last Reply Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (busy) "EXECUTING PIPELINE" else "LATEST RESPONSE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                AnimatedContent(targetState = lastReply, label = "reactor_reply") { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Hackathon Demo Quick Directive Chips
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "QUICK DIRECTIVES",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ToolCatalog.demoDirectives.forEach { directive ->
                    val isRiskDemo = directive.contains("delete", ignoreCase = true)
                    AssistChip(
                        onClick = { onSubmitDirective(directive) },
                        enabled = !busy,
                        label = {
                            Text(
                                text = directive,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isRiskDemo) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = if (isRiskDemo) jarvisColors.dangerContainer else MaterialTheme.colorScheme.surfaceVariant,
                            labelColor = if (isRiskDemo) jarvisColors.danger else MaterialTheme.colorScheme.onSurface
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isRiskDemo) jarvisColors.danger.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.testTag("quick_chip_${directive.replace(" ", "_")}")
                    )
                }
            }
        }

        // Quick Text Directive Bar
        OutlinedTextField(
            value = commandInput,
            onValueChange = { commandInput = it },
            placeholder = {
                Text(
                    stringResource(R.string.compose_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = {
                if (commandInput.isNotBlank() && !busy) {
                    val sent = commandInput.trim()
                    commandInput = ""
                    onSubmitDirective(sent)
                }
            }),
            trailingIcon = {
                IconButton(
                    onClick = {
                        if (commandInput.isNotBlank() && !busy) {
                            val sent = commandInput.trim()
                            commandInput = ""
                            onSubmitDirective(sent)
                        }
                    },
                    enabled = commandInput.isNotBlank() && !busy,
                    modifier = Modifier.testTag("reactor_send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = stringResource(R.string.cd_send_message),
                        tint = if (commandInput.isNotBlank() && !busy) MaterialTheme.colorScheme.primary else jarvisColors.steelTertiary
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("reactor_command_input")
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun HudMiniChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

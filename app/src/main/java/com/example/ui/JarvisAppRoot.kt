package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.firebase.signOut
import com.example.engine.JarvisWakeService
import com.example.engine.WakeDetection
import com.example.ui.components.GatekeeperModal
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.CockpitScreen
import com.example.ui.screens.OpsScreen
import com.example.ui.screens.ReactorScreen
import com.example.ui.screens.SystemScreen
import com.example.viewmodel.JarvisTab
import com.example.viewmodel.JarvisViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.StateFlow

private data class NavDestination(
    val tab: JarvisTab,
    val labelRes: Int,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector
)

private val jarvisDestinations = listOf(
    NavDestination(JarvisTab.REACTOR, R.string.tab_reactor, Icons.Rounded.Radar, Icons.Outlined.Radar),
    NavDestination(JarvisTab.COCKPIT, R.string.tab_cockpit, Icons.Rounded.Dashboard, Icons.Outlined.Dashboard),
    NavDestination(JarvisTab.CHAT, R.string.tab_chat, Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline),
    NavDestination(JarvisTab.OPS, R.string.tab_ops, Icons.Rounded.Layers, Icons.Outlined.Layers),
    NavDestination(JarvisTab.SYSTEM, R.string.tab_system, Icons.Rounded.Tune, Icons.Outlined.Tune)
)

@Composable
fun JarvisAppRoot(
    pendingWakeFlow: StateFlow<WakeDetection?>,
    onConsumeWake: () -> Unit,
    onRequestUnlock: () -> Unit,
    onWindowBrightnessUpdate: (Float) -> Unit
) {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        val user = currentUser
        if (user == null) {
            AuthScreen(
                onAuthSuccess = { currentUser = Firebase.auth.currentUser }
            )
        } else {
            val uid = user.uid
            val email = user.email.orEmpty()
            val displayName = user.displayName?.split(" ")?.firstOrNull().orEmpty().ifBlank { "Mahi" }
            val appContext = LocalContext.current.applicationContext

            key(uid) {
                val vm: JarvisViewModel = viewModel(
                    key = uid,
                    factory = viewModelFactory {
                        initializer {
                            JarvisViewModel(
                                appContext = appContext,
                                userId = uid,
                                defaultDisplayName = displayName
                            )
                        }
                    }
                )
                JarvisAuthenticatedShell(
                    viewModel = vm,
                    userEmail = email,
                    pendingWakeFlow = pendingWakeFlow,
                    onConsumeWake = onConsumeWake,
                    onRequestUnlock = onRequestUnlock,
                    onWindowBrightnessUpdate = onWindowBrightnessUpdate
                )
            }
        }
    }
}

@Composable
private fun JarvisAuthenticatedShell(
    viewModel: JarvisViewModel,
    userEmail: String,
    pendingWakeFlow: StateFlow<WakeDetection?>,
    onConsumeWake: () -> Unit,
    onRequestUnlock: () -> Unit,
    onWindowBrightnessUpdate: (Float) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val opsSegment by viewModel.opsSegment.collectAsStateWithLifecycle()
    val systemSegment by viewModel.systemSegment.collectAsStateWithLifecycle()
    val telemetry by viewModel.telemetry.collectAsStateWithLifecycle()
    val profile by viewModel.profileState.collectAsStateWithLifecycle()
    val reactorState by viewModel.reactorState.collectAsStateWithLifecycle()
    val rmsLevel by viewModel.rmsLevel.collectAsStateWithLifecycle()
    val listening by viewModel.listening.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val partialTranscript by viewModel.partialTranscript.collectAsStateWithLifecycle()
    val lastReply by viewModel.lastReply.collectAsStateWithLifecycle()
    val pipelineSteps by viewModel.pipelineSteps.collectAsStateWithLifecycle()
    val pendingGatekeeper by viewModel.pendingGatekeeper.collectAsStateWithLifecycle()
    val streamingDraft by viewModel.streamingDraft.collectAsStateWithLifecycle()
    val windowBrightness by viewModel.windowBrightness.collectAsStateWithLifecycle()
    val wakeRunning by viewModel.wakeRunning.collectAsStateWithLifecycle()
    val wakeStatusText by viewModel.wakeStatusText.collectAsStateWithLifecycle()
    val pendingWake by pendingWakeFlow.collectAsStateWithLifecycle()

    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val tasksState by viewModel.tasksState.collectAsStateWithLifecycle()
    val notesState by viewModel.notesState.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val historyState by viewModel.historyState.collectAsStateWithLifecycle()

    LaunchedEffect(windowBrightness) {
        if (windowBrightness != null) {
            onWindowBrightnessUpdate(windowBrightness!!)
        }
    }

    LaunchedEffect(profile.wakeWordEnabled, profile.wakePhrase) {
        viewModel.syncWakeServiceWithProfile()
    }

    LaunchedEffect(pendingWake) {
        val wake = pendingWake
        if (wake != null) {
            onConsumeWake()
            viewModel.handleWakeDetection(wake)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.stopListeningForLifecycle()
            } else if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshTelemetry()
                viewModel.syncWakeServiceWithProfile()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = selectedTab != JarvisTab.REACTOR) {
        viewModel.selectTab(JarvisTab.REACTOR)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        jarvisDestinations.forEach { dest ->
                            val selected = selectedTab == dest.tab
                            val label = stringResource(dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.activeIcon else dest.inactiveIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_tab_${dest.tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        jarvisDestinations.forEach { dest ->
                            val selected = selectedTab == dest.tab
                            val label = stringResource(dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.activeIcon else dest.inactiveIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (selectedTab) {
                        JarvisTab.REACTOR -> ReactorScreen(
                            isTabActive = true,
                            profile = profile,
                            telemetry = telemetry,
                            reactorState = reactorState,
                            rmsLevel = rmsLevel,
                            listening = listening,
                            busy = busy,
                            wakeRunning = wakeRunning,
                            wakeStatusText = wakeStatusText,
                            partialTranscript = partialTranscript,
                            lastReply = lastReply,
                            pipelineSteps = pipelineSteps,
                            hasMicPermission = viewModel::hasRecordAudioPermission,
                            onToggleMic = viewModel::toggleVoiceListening,
                            onToggleWakeService = viewModel::toggleWakeWordEnabled,
                            onSubmitDirective = { viewModel.dispatchDirective(it, speakIfEnabled = true) }
                        )
                        JarvisTab.COCKPIT -> CockpitScreen(
                            telemetry = telemetry,
                            historyState = historyState,
                            onRefreshTelemetry = viewModel::refreshTelemetry,
                            onVolumeChange = viewModel::setVolumeDirect,
                            onToggleMute = viewModel::toggleMuteDirect,
                            onBrightnessChange = viewModel::setBrightnessDirect,
                            onToggleFlashlight = viewModel::toggleFlashlightDirect,
                            onOpenWriteSettings = viewModel::openWriteSettings,
                            onLaunchQuickApp = viewModel::launchQuickApp
                        )
                        JarvisTab.CHAT -> ChatScreen(
                            messagesState = messagesState,
                            streamingDraft = streamingDraft,
                            busy = busy,
                            onSendMessage = { viewModel.dispatchDirective(it, speakIfEnabled = true) },
                            onAnalyzePhoto = viewModel::analyzeAttachedPhoto,
                            onOpenUrl = { viewModel.openExternalUrl(it) },
                            onClearChat = viewModel::clearChatHistory
                        )
                        JarvisTab.OPS -> OpsScreen(
                            selectedSegment = opsSegment,
                            onSelectSegment = viewModel::selectOpsSegment,
                            tasksState = tasksState,
                            notesState = notesState,
                            memoriesState = memoriesState,
                            onAddTask = viewModel::addTask,
                            onRunTask = viewModel::runTask,
                            onDeleteTask = viewModel::deleteTask,
                            onAddNote = viewModel::addNote,
                            onDeleteNote = viewModel::deleteNote,
                            onAddMemory = viewModel::addMemory,
                            onDeleteMemory = viewModel::deleteMemory,
                            onRequestClearAllMemories = {
                                viewModel.dispatchDirective("clear all memory", speakIfEnabled = false)
                            }
                        )
                        JarvisTab.SYSTEM -> SystemScreen(
                            selectedSegment = systemSegment,
                            onSelectSegment = viewModel::selectSystemSegment,
                            profile = profile,
                            telemetry = telemetry,
                            userEmail = userEmail,
                            hasMicPermission = viewModel.hasRecordAudioPermission(),
                            wakeRunning = wakeRunning,
                            wakeStatusText = wakeStatusText,
                            onTestToolDirective = { directive ->
                                viewModel.selectTab(JarvisTab.REACTOR)
                                viewModel.dispatchDirective(directive, speakIfEnabled = true)
                            },
                            onSaveProfile = viewModel::updateProfile,
                            onToggleWakeService = viewModel::toggleWakeWordEnabled,
                            onTestWakeTrigger = {
                                onRequestUnlock()
                                viewModel.simulateWakeTest()
                            },
                            onOpenWriteSettings = viewModel::openWriteSettings,
                            onSignOut = {
                                JarvisWakeService.stop(context)
                                viewModel.stopListeningForLifecycle()
                                signOut(credentialManager, scope)
                            }
                        )
                    }
                }
            }
        }
    }

    pendingGatekeeper?.let { req ->
        GatekeeperModal(
            request = req,
            onConfirm = { viewModel.resolveGatekeeper(true) },
            onDeny = { viewModel.resolveGatekeeper(false) }
        )
    }
}

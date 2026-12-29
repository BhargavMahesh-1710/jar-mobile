package com.example.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.JarvisAiService
import com.example.data.firebase.JarvisRepository
import com.example.data.model.AutomationTask
import com.example.data.model.ChatMessage
import com.example.data.model.ExecutionStatus
import com.example.data.model.GatekeeperRequest
import com.example.data.model.HistoryEntry
import com.example.data.model.MemoryFact
import com.example.data.model.OperatorProfile
import com.example.data.model.PipelineStepSnapshot
import com.example.data.model.ProjectNote
import com.example.data.model.ReactorState
import com.example.data.model.RiskLevel
import com.example.data.model.TelemetrySnapshot
import com.example.data.model.UiState
import com.example.engine.DeviceActionExecutor
import com.example.engine.DeviceTelemetryBus
import com.example.engine.JarvisOrchestrator
import com.example.engine.JarvisWakeService
import com.example.engine.VoiceAudioEngine
import com.example.engine.WakeDetection
import com.example.engine.WakeServiceState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class JarvisTab(val route: String) {
    REACTOR("reactor"),
    COCKPIT("cockpit"),
    CHAT("chat"),
    OPS("ops"),
    SYSTEM("system")
}

class JarvisViewModel(
    appContext: Context,
    userId: String,
    defaultDisplayName: String
) : ViewModel() {
    private val context = appContext.applicationContext
    private val repository = JarvisRepository(context, userId)
    private val telemetryBus = DeviceTelemetryBus(context)
    val executor = DeviceActionExecutor(context, telemetryBus)
    private val aiService = JarvisAiService()
    private val voiceEngine = VoiceAudioEngine(context, viewModelScope)
    private val orchestrator = JarvisOrchestrator(telemetryBus, executor, aiService, repository)

    private val _selectedTab = MutableStateFlow(JarvisTab.REACTOR)
    val selectedTab: StateFlow<JarvisTab> = _selectedTab.asStateFlow()

    private val _opsSegment = MutableStateFlow(0) // 0=Tasks, 1=Projects, 2=Memory
    val opsSegment: StateFlow<Int> = _opsSegment.asStateFlow()

    private val _systemSegment = MutableStateFlow(0) // 0=Tools, 1=Settings
    val systemSegment: StateFlow<Int> = _systemSegment.asStateFlow()

    val telemetry: StateFlow<TelemetrySnapshot> = telemetryBus.telemetry
    val pipelineSteps: StateFlow<List<PipelineStepSnapshot>> = orchestrator.pipelineSteps
    val reactorState: StateFlow<ReactorState> = orchestrator.reactorState
    val pendingGatekeeper: StateFlow<GatekeeperRequest?> = orchestrator.pendingGatekeeper

    val rmsLevel: StateFlow<Float> = voiceEngine.rmsLevel
    val listening: StateFlow<Boolean> = voiceEngine.listening
    val speaking: StateFlow<Boolean> = voiceEngine.speaking
    val partialTranscript: StateFlow<String> = voiceEngine.partialTranscript
    val wakeRunning: StateFlow<Boolean> = WakeServiceState.running
    val wakeStatusText: StateFlow<String> = WakeServiceState.lastStatusText

    private val _lastReply = MutableStateFlow("Ready. Tap the mic or pick a quick directive below.")
    val lastReply: StateFlow<String> = _lastReply.asStateFlow()

    private val _streamingDraft = MutableStateFlow<String?>(null)
    val streamingDraft: StateFlow<String?> = _streamingDraft.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _windowBrightness = MutableStateFlow<Float?>(null)
    val windowBrightness: StateFlow<Float?> = _windowBrightness.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    // Firestore-backed streams with two-tier Flow error unwrapping
    val profileState: StateFlow<OperatorProfile> = repository.observeProfile()
        .map { it ?: OperatorProfile(userId = userId, operatorName = defaultDisplayName.ifBlank { "Mahi" }) }
        .catch { error ->
            val fsError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (fsError == null && error is CancellationException) throw error
            emit(OperatorProfile(userId = userId, operatorName = defaultDisplayName.ifBlank { "Mahi" }))
        }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000L),
            OperatorProfile(userId = userId, operatorName = defaultDisplayName.ifBlank { "Mahi" })
        )

    val memoriesState: StateFlow<UiState<List<MemoryFact>>> = repository.observeMemories()
        .toUiStateFlow("Failed to load memories.")

    val tasksState: StateFlow<UiState<List<AutomationTask>>> = repository.observeTasks()
        .toUiStateFlow("Failed to load tasks.")

    val notesState: StateFlow<UiState<List<ProjectNote>>> = repository.observeNotes()
        .toUiStateFlow("Failed to load project notes.")

    val messagesState: StateFlow<UiState<List<ChatMessage>>> = repository.observeMessages()
        .toUiStateFlow("Failed to load chat history.")

    val historyState: StateFlow<UiState<List<HistoryEntry>>> = repository.observeHistory()
        .toUiStateFlow("Failed to load execution history.")

    init {
        viewModelScope.launch {
            repository.ensureProfileAndStarters(defaultDisplayName.ifBlank { "Mahi" })
        }
        // Refresh hardware telemetry periodically without battery drain
        viewModelScope.launch {
            while (isActive) {
                telemetryBus.refresh()
                delay(5000L)
            }
        }
        // Sync TTS speech rate with operator profile
        viewModelScope.launch {
            profileState.collect { profile ->
                voiceEngine.setSpeechRate(profile.speechRate.toFloat())
            }
        }
        // Drive Reactor State A / C / IDLE smoothly from real audio callbacks & avoid mic conflict with WakeService
        viewModelScope.launch {
            voiceEngine.listening.collect { isMicActive ->
                if (isMicActive) {
                    JarvisWakeService.pause(context)
                    orchestrator.setReactorState(ReactorState.LISTENING)
                } else {
                    if (orchestrator.reactorState.value == ReactorState.LISTENING && !_busy.value) {
                        orchestrator.setReactorState(ReactorState.IDLE)
                    }
                    if (profileState.value.wakeWordEnabled && hasRecordAudioPermission()) {
                        JarvisWakeService.resume(context, profileState.value.wakePhrase)
                    }
                }
            }
        }
        viewModelScope.launch {
            voiceEngine.speaking.collect { isTtsActive ->
                if (isTtsActive) {
                    JarvisWakeService.pause(context)
                    orchestrator.setReactorState(ReactorState.RESPONDING)
                } else {
                    if (orchestrator.reactorState.value == ReactorState.RESPONDING && !_busy.value) {
                        orchestrator.setReactorState(ReactorState.IDLE)
                    }
                    if (profileState.value.wakeWordEnabled && hasRecordAudioPermission() && !voiceEngine.listening.value) {
                        JarvisWakeService.resume(context, profileState.value.wakePhrase)
                    }
                }
            }
        }
        // Listen for live wake detections while app is open
        viewModelScope.launch {
            WakeServiceState.wakeEvents.collect { detection ->
                handleWakeDetection(detection)
            }
        }
    }

    private fun <T> Flow<T>.toUiStateFlow(fallbackMessage: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val fsError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (fsError == null && error is CancellationException) throw error
                val root = fsError ?: error
                emit(UiState.Error(root.message ?: fallbackMessage))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    fun selectTab(tab: JarvisTab) {
        if (tab != JarvisTab.REACTOR && voiceEngine.listening.value) {
            voiceEngine.stopListening()
        }
        _selectedTab.value = tab
    }

    fun selectOpsSegment(index: Int) {
        _opsSegment.value = index.coerceIn(0, 2)
    }

    fun selectSystemSegment(index: Int) {
        _systemSegment.value = index.coerceIn(0, 1)
    }

    fun refreshTelemetry() {
        telemetryBus.refresh()
    }

    fun hasRecordAudioPermission(): Boolean = voiceEngine.hasRecordAudioPermission()

    fun syncWakeServiceWithProfile() {
        val profile = profileState.value
        if (profile.wakeWordEnabled && hasRecordAudioPermission()) {
            if (!WakeServiceState.running.value) {
                JarvisWakeService.start(context, profile.wakePhrase)
            } else if (!voiceEngine.listening.value && !voiceEngine.speaking.value) {
                JarvisWakeService.resume(context, profile.wakePhrase)
            }
        } else if (!profile.wakeWordEnabled && WakeServiceState.running.value) {
            JarvisWakeService.stop(context)
        }
    }

    fun toggleWakeWordEnabled(enabled: Boolean) {
        val p = profileState.value
        if (enabled && hasRecordAudioPermission()) {
            JarvisWakeService.start(context, p.wakePhrase)
            _snackbarEvents.tryEmit("Always-on wake active: ${p.wakePhrase}")
        } else if (!enabled) {
            JarvisWakeService.stop(context)
            _snackbarEvents.tryEmit("Always-on wake paused.")
        }
        updateProfile(
            operatorName = p.operatorName,
            autoSpeak = p.autoSpeak,
            speechRate = p.speechRate,
            batterySaverParticles = p.batterySaverParticles,
            strictMediumConfirm = p.strictMediumConfirm,
            wakeWordEnabled = enabled,
            wakePhrase = p.wakePhrase
        )
    }

    fun handleWakeDetection(detection: WakeDetection) {
        selectTab(JarvisTab.REACTOR)
        val cmd = detection.trailingCommand.trim()
        if (cmd.isNotEmpty()) {
            _lastReply.value = "Heard \"${detection.matchedPhrase}\" → Running: $cmd"
            dispatchDirective(cmd, speakIfEnabled = true)
        } else {
            val greet = "Yes ${profileState.value.operatorName}, I'm listening."
            _lastReply.value = "Awoke on \"${detection.matchedPhrase}\". $greet"
            _snackbarEvents.tryEmit("Awoke on \"${detection.matchedPhrase}\"")
            if (profileState.value.autoSpeak) {
                voiceEngine.speak(greet)
            }
            if (hasRecordAudioPermission() && !voiceEngine.listening.value) {
                viewModelScope.launch {
                    delay(1100L)
                    if (!voiceEngine.listening.value && !_busy.value) {
                        toggleVoiceListening()
                    }
                }
            }
        }
    }

    fun simulateWakeTest() {
        handleWakeDetection(
            WakeDetection(
                matchedPhrase = profileState.value.wakePhrase.substringBefore(",").trim().ifBlank { "hey mahi" },
                trailingCommand = ""
            )
        )
    }

    fun toggleVoiceListening() {
        if (voiceEngine.listening.value) {
            voiceEngine.stopListening()
            orchestrator.setReactorState(ReactorState.IDLE)
            return
        }
        voiceEngine.startListening(
            onFinalTranscript = { transcript ->
                dispatchDirective(transcript, speakIfEnabled = true)
            },
            onError = { message ->
                _snackbarEvents.tryEmit(message)
                _lastReply.value = message
                orchestrator.setReactorState(ReactorState.IDLE)
            }
        )
    }

    fun stopListeningForLifecycle() {
        voiceEngine.stopListening()
    }

    fun resolveGatekeeper(approved: Boolean) {
        orchestrator.resolveGatekeeper(approved)
    }

    fun dispatchDirective(rawInput: String, speakIfEnabled: Boolean = true) {
        val text = rawInput.trim()
        if (text.isEmpty() || _busy.value) return
        viewModelScope.launch {
            _busy.value = true
            _streamingDraft.value = null
            repository.addMessage(role = "user", text = text)

            val profile = profileState.value
            val currentMemories = (memoriesState.value as? UiState.Success)?.data.orEmpty()

            val outcome = orchestrator.dispatch(
                rawInput = text,
                operatorName = profile.operatorName,
                memories = currentMemories,
                strictMediumConfirm = profile.strictMediumConfirm,
                onWindowBrightnessUpdate = { brightness -> _windowBrightness.value = brightness },
                onStreamingPartial = { partial -> _streamingDraft.value = partial }
            )

            _streamingDraft.value = null
            _lastReply.value = outcome.replyText

            repository.addMessage(
                role = "assistant",
                text = outcome.replyText,
                toolId = outcome.toolId,
                cardTitle = outcome.cardTitle,
                cardSubtitle = outcome.cardSubtitle,
                cardActionUrl = outcome.cardActionUrl,
                riskLevel = outcome.riskLevel,
                traceSummary = outcome.traceSummary
            )

            if (outcome.navigateToOpsNotes) {
                _opsSegment.value = 1
                _selectedTab.value = JarvisTab.OPS
            }

            _busy.value = false

            if (outcome.status == ExecutionStatus.FAILED) {
                _snackbarEvents.tryEmit(outcome.replyText.take(120))
                delay(2200L)
                if (!_busy.value && !voiceEngine.listening.value) {
                    orchestrator.setReactorState(ReactorState.IDLE)
                }
            } else if (speakIfEnabled && profile.autoSpeak) {
                voiceEngine.speak(outcome.replyText)
            } else {
                delay(1800L)
                if (!_busy.value && !voiceEngine.listening.value && !voiceEngine.speaking.value) {
                    orchestrator.setReactorState(ReactorState.IDLE)
                }
            }
        }
    }

    fun analyzeAttachedPhoto(uri: Uri, promptText: String) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            orchestrator.setReactorState(ReactorState.THINKING)
            val label = promptText.ifBlank { "Analyze this image." }
            repository.addMessage(role = "user", text = "[Photo attached] $label")

            try {
                val bitmap = withContext(Dispatchers.IO) { decodeScaledBitmap(uri, 1024) }
                    ?: throw IllegalStateException("Unable to decode selected image.")
                val reply = aiService.analyzeImageStream(
                    operatorName = profileState.value.operatorName,
                    bitmap = bitmap,
                    userPrompt = label,
                    onPartialText = { partial -> _streamingDraft.value = partial }
                )
                _streamingDraft.value = null
                _lastReply.value = reply
                repository.addMessage(
                    role = "assistant",
                    text = reply,
                    toolId = "vision.analyze",
                    cardTitle = "Multimodal Vision",
                    cardSubtitle = "Analyzed via Gemini",
                    riskLevel = RiskLevel.LOW
                )
                orchestrator.setReactorState(ReactorState.RESPONDING)
                if (profileState.value.autoSpeak) voiceEngine.speak(reply)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _streamingDraft.value = null
                val msg = e.localizedMessage ?: "Image analysis failed."
                _lastReply.value = msg
                _snackbarEvents.tryEmit(msg)
                repository.addMessage(
                    role = "assistant",
                    text = msg,
                    toolId = "vision.analyze",
                    riskLevel = RiskLevel.LOW
                )
                orchestrator.setReactorState(ReactorState.ERROR)
                delay(2200L)
                orchestrator.setReactorState(ReactorState.IDLE)
            } finally {
                _busy.value = false
            }
        }
    }

    private fun decodeScaledBitmap(uri: Uri, maxDim: Int): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    // --- Direct Hardware Controls (Cockpit Tab) ---

    fun setVolumeDirect(percent: Int) {
        executor.setMediaVolumePercent(percent)
    }

    fun toggleMuteDirect() {
        executor.toggleMute()
    }

    fun setBrightnessDirect(percent: Int) {
        executor.setBrightness(percent) { _windowBrightness.value = it }
    }

    fun toggleFlashlightDirect() {
        val res = executor.toggleFlashlight()
        if (res.status != ExecutionStatus.VERIFIED) {
            _snackbarEvents.tryEmit(res.message)
        }
    }

    fun openWriteSettings() = executor.openWriteSettingsScreen()
    fun openExternalUrl(url: String) = executor.openExternalUrl(url)
    fun launchQuickApp(name: String) {
        val res = executor.launchAppByName(name)
        if (res.navigateToOpsNotes) {
            _opsSegment.value = 1
            _selectedTab.value = JarvisTab.OPS
        } else if (res.status == ExecutionStatus.RECOVERED) {
            _snackbarEvents.tryEmit(res.message)
        }
    }

    // --- CRUD Actions (Ops & System Tabs) ---

    fun addTask(title: String, directive: String, schedule: String) {
        val risk = orchestrator.classifyDirective(directive).riskLevel
        viewModelScope.launch {
            repository.addTask(title, directive, schedule, risk)
                .onSuccess { _snackbarEvents.tryEmit("Automation task saved.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save task.") }
        }
    }

    fun runTask(task: AutomationTask) {
        viewModelScope.launch {
            repository.incrementTaskRun(task.id)
        }
        selectTab(JarvisTab.REACTOR)
        dispatchDirective(task.directive, speakIfEnabled = true)
    }

    fun deleteTask(taskId: String) {
        viewModelScope.launch {
            repository.deleteTask(taskId)
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to delete task.") }
        }
    }

    fun addNote(title: String, content: String, attachmentUri: Uri?) {
        viewModelScope.launch {
            var label: String? = null
            var mime: String? = null
            if (attachmentUri != null) {
                mime = context.contentResolver.getType(attachmentUri)
                context.contentResolver.query(attachmentUri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            label = cursor.getString(0)
                        }
                    }
                if (label.isNullOrBlank()) label = "Attached File"
            }
            repository.addNote(title, content, label, attachmentUri?.toString(), mime)
                .onSuccess { _snackbarEvents.tryEmit("Project note saved.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save note.") }
        }
    }

    fun deleteNote(noteId: String) {
        viewModelScope.launch {
            repository.deleteNote(noteId)
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to delete note.") }
        }
    }

    fun addMemory(key: String, value: String, category: String) {
        viewModelScope.launch {
            repository.upsertMemory(key, value, category, source = "manual")
                .onSuccess { _snackbarEvents.tryEmit("Memory committed.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save memory.") }
        }
    }

    fun deleteMemory(memoryId: String) {
        viewModelScope.launch {
            repository.deleteMemory(memoryId)
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to delete memory.") }
        }
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            repository.clearMessages()
                .onSuccess { _snackbarEvents.tryEmit("Chat transcript cleared.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to clear chat.") }
        }
    }

    fun updateProfile(
        operatorName: String,
        autoSpeak: Boolean,
        speechRate: Double,
        batterySaverParticles: Boolean,
        strictMediumConfirm: Boolean,
        wakeWordEnabled: Boolean,
        wakePhrase: String
    ) {
        val cleanPhrase = wakePhrase.trim().ifBlank { "hey mahi, hey buddy" }.take(80)
        viewModelScope.launch {
            repository.updateProfile(
                operatorName,
                autoSpeak,
                speechRate,
                batterySaverParticles,
                strictMediumConfirm,
                wakeWordEnabled,
                cleanPhrase
            ).onSuccess {
                if (wakeWordEnabled && hasRecordAudioPermission()) {
                    JarvisWakeService.start(context, cleanPhrase)
                } else if (!wakeWordEnabled) {
                    JarvisWakeService.stop(context)
                }
                _snackbarEvents.tryEmit("Settings synced.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to update settings.")
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceEngine.release()
    }
}

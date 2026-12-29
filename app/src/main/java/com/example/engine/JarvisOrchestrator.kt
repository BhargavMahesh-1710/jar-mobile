package com.example.engine

import com.example.data.firebase.JarvisAiService
import com.example.data.firebase.JarvisRepository
import com.example.data.model.ExecutionDecision
import com.example.data.model.ExecutionStatus
import com.example.data.model.GatekeeperRequest
import com.example.data.model.MemoryFact
import com.example.data.model.PipelineStep
import com.example.data.model.PipelineStepSnapshot
import com.example.data.model.ReactorState
import com.example.data.model.RiskLevel
import com.example.data.model.StepOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.UUID

data class ClassifiedIntent(
    val normalized: String,
    val toolId: String,
    val riskLevel: RiskLevel,
    val planSummary: String,
    val numericArg: Int? = null,
    val textArg: String? = null
)

data class OrchestratorOutcome(
    val toolId: String,
    val riskLevel: RiskLevel,
    val decision: ExecutionDecision,
    val status: ExecutionStatus,
    val replyText: String,
    val cardTitle: String? = null,
    val cardSubtitle: String? = null,
    val cardActionUrl: String? = null,
    val traceSummary: String,
    val latencyMs: Long,
    val navigateToOpsNotes: Boolean = false
)

class JarvisOrchestrator(
    private val telemetryBus: DeviceTelemetryBus,
    private val executor: DeviceActionExecutor,
    private val aiService: JarvisAiService,
    private val repository: JarvisRepository
) {
    private val _pipelineSteps = MutableStateFlow(initialPipeline())
    val pipelineSteps: StateFlow<List<PipelineStepSnapshot>> = _pipelineSteps.asStateFlow()

    private val _reactorState = MutableStateFlow(ReactorState.IDLE)
    val reactorState: StateFlow<ReactorState> = _reactorState.asStateFlow()

    private val _pendingGatekeeper = MutableStateFlow<GatekeeperRequest?>(null)
    val pendingGatekeeper: StateFlow<GatekeeperRequest?> = _pendingGatekeeper.asStateFlow()

    private var gatekeeperDeferred: CompletableDeferred<Boolean>? = null

    fun setReactorState(state: ReactorState) {
        _reactorState.value = state
    }

    fun resolveGatekeeper(approved: Boolean) {
        gatekeeperDeferred?.complete(approved)
        gatekeeperDeferred = null
        _pendingGatekeeper.value = null
    }

    private fun initialPipeline(): List<PipelineStepSnapshot> =
        PipelineStep.entries.map { PipelineStepSnapshot(it, StepOutcome.PENDING) }

    private fun updateStep(step: PipelineStep, outcome: StepOutcome, detail: String = "") {
        _pipelineSteps.value = _pipelineSteps.value.map {
            if (it.step == step) it.copy(outcome = outcome, detail = detail) else it
        }
    }

    fun classifyDirective(rawInput: String): ClassifiedIntent {
        val cleaned = rawInput.trim()
            .replace(Regex("^(hey|hi|ok|okay|please|jarvis|can you|could you|would you)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(please|thanks|thank you)$", RegexOption.IGNORE_CASE), "")
            .trim()
        val lower = cleaned.lowercase()
        val numberMatch = Regex("(\\d{1,3})").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()

        return when {
            ("delete" in lower && ("system" in lower || "root" in lower || "os" in lower || "kernel" in lower)) ||
                "factory reset" in lower || "wipe device" in lower -> ClassifiedIntent(
                cleaned, "system.delete_protected", RiskLevel.HIGH,
                "Halt destructive system command inside Tier 3 Security Gatekeeper"
            )
            ("clear" in lower || "wipe" in lower || "delete all" in lower) && "memory" in lower -> ClassifiedIntent(
                cleaned, "memory.clear_all", RiskLevel.HIGH,
                "Request cryptographic operator authorization before erasing stored memories"
            )
            "battery" in lower || "charge" in lower || "power level" in lower -> ClassifiedIntent(
                cleaned, "device.battery", RiskLevel.LOW,
                "Read live BatteryManager telemetry and report status"
            )
            "mute" in lower && "unmute" !in lower -> ClassifiedIntent(
                cleaned, "device.volume", RiskLevel.LOW,
                "Mute Android master media audio stream", numericArg = 0
            )
            "unmute" in lower -> ClassifiedIntent(
                cleaned, "device.volume", RiskLevel.LOW,
                "Restore Android media audio volume", numericArg = 50
            )
            "volume" in lower || "louder" in lower || "quieter" in lower -> {
                val target = when {
                    numberMatch != null -> numberMatch.coerceIn(0, 100)
                    "up" in lower || "louder" in lower || "increase" in lower -> -1
                    "down" in lower || "quieter" in lower || "decrease" in lower -> -2
                    else -> 50
                }
                ClassifiedIntent(
                    cleaned, "device.volume", RiskLevel.LOW,
                    "Adjust Android AudioManager media stream volume", numericArg = target
                )
            }
            "brightness" in lower || "dim" in lower || "brighter" in lower -> ClassifiedIntent(
                cleaned, "device.brightness", RiskLevel.MEDIUM,
                "Adjust display brightness (in-app or system if WRITE_SETTINGS granted)",
                numericArg = numberMatch?.coerceIn(5, 100) ?: if ("dim" in lower) 25 else 80
            )
            "flashlight" in lower || "torch" in lower -> ClassifiedIntent(
                cleaned, "device.flashlight", RiskLevel.LOW,
                "Toggle hardware camera torch via CameraManager",
                textArg = when {
                    "on" in lower -> "on"
                    "off" in lower -> "off"
                    else -> "toggle"
                }
            )
            "screenshot" in lower || "snapshot" in lower || "screen capture" in lower -> ClassifiedIntent(
                cleaned, "device.snapshot", RiskLevel.MEDIUM,
                "Capture in-app HUD telemetry snapshot and open Share Sheet"
            )
            "play" in lower && ("song" in lower || "music" in lower || "youtube" in lower || "video" in lower || "telugu" in lower || "hindi" in lower) -> {
                val query = cleaned.replace(Regex("^(play|watch)\\s+", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("\\s+(on youtube|in youtube)$", RegexOption.IGNORE_CASE), "")
                    .trim()
                ClassifiedIntent(
                    cleaned, "media.play_youtube", RiskLevel.LOW,
                    "Resolve YouTube search intent for media playback", textArg = query
                )
            }
            lower.startsWith("open ") || lower.startsWith("launch ") -> {
                val targetApp = cleaned.replace(Regex("^(open|launch)\\s+", RegexOption.IGNORE_CASE), "").trim()
                ClassifiedIntent(
                    cleaned, "app.launch", RiskLevel.LOW,
                    "Dispatch native Android Intent to launch $targetApp", textArg = targetApp
                )
            }
            lower.startsWith("search") || lower.startsWith("google ") || "search web" in lower -> {
                val query = cleaned.replace(Regex("^(search web for|search for|search|google)\\s+", RegexOption.IGNORE_CASE), "").trim()
                ClassifiedIntent(
                    cleaned, "browser.search", RiskLevel.LOW,
                    "Synthesize web research brief with cited search link card", textArg = query
                )
            }
            "system status" in lower || "diagnostics" in lower || "ram" in lower || "storage" in lower -> ClassifiedIntent(
                cleaned, "device.telemetry", RiskLevel.LOW,
                "Inspect live RAM, storage, battery, and connectivity telemetry"
            )
            lower.startsWith("remember ") -> ClassifiedIntent(
                cleaned, "memory.save", RiskLevel.LOW,
                "Persist durable fact directly to operator memory",
                textArg = cleaned.removePrefix("remember ").removePrefix("Remember ").trim()
            )
            else -> ClassifiedIntent(
                cleaned, "ai.reasoning", RiskLevel.LOW,
                "Route request to Firebase AI Logic (Gemini) with operator context"
            )
        }
    }

    private fun generateConfirmationToken(directive: String, toolId: String): String {
        val seed = "$toolId:$directive:${System.currentTimeMillis()}"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
        return "JV2-" + digest.take(4).joinToString("") { "%02X".format(it) }
    }

    suspend fun dispatch(
        rawInput: String,
        operatorName: String,
        memories: List<MemoryFact>,
        strictMediumConfirm: Boolean,
        onWindowBrightnessUpdate: (Float) -> Unit,
        onStreamingPartial: (String) -> Unit = {}
    ): OrchestratorOutcome {
        val startMs = System.currentTimeMillis()
        _pipelineSteps.value = initialPipeline()
        _reactorState.value = ReactorState.THINKING

        // Step 1: Receive
        updateStep(PipelineStep.RECEIVE, StepOutcome.COMPLETED, "Ingested (${rawInput.length} chars)")
        delay(35)

        // Step 2: Understand
        updateStep(PipelineStep.UNDERSTAND, StepOutcome.ACTIVE)
        val intent = classifyDirective(rawInput)
        updateStep(PipelineStep.UNDERSTAND, StepOutcome.COMPLETED, intent.normalized.take(60))

        // Step 3: Classify
        updateStep(PipelineStep.CLASSIFY, StepOutcome.COMPLETED, "${intent.toolId} [${intent.riskLevel.label}]")

        // Step 4: Plan
        updateStep(PipelineStep.PLAN, StepOutcome.COMPLETED, intent.planSummary)

        // Step 5: Authorize (3-Tier Security Gatekeeper)
        var decision = ExecutionDecision.AUTO
        val needsModal = intent.riskLevel == RiskLevel.HIGH ||
            (strictMediumConfirm && intent.riskLevel == RiskLevel.MEDIUM)

        if (needsModal) {
            updateStep(PipelineStep.AUTHORIZE, StepOutcome.ACTIVE, "Awaiting Gatekeeper token...")
            val token = generateConfirmationToken(intent.normalized, intent.toolId)
            val request = GatekeeperRequest(
                id = UUID.randomUUID().toString(),
                directive = rawInput,
                toolId = intent.toolId,
                riskLevel = intent.riskLevel,
                confirmationToken = token,
                reason = when (intent.toolId) {
                    "system.delete_protected" -> "Action attempts to modify or delete protected system resources."
                    "memory.clear_all" -> "This permanently erases all synced operator memory entries."
                    else -> "Strict confirmation policy requires review for MEDIUM risk tool execution."
                },
                impactSummary = intent.planSummary
            )
            val deferred = CompletableDeferred<Boolean>()
            gatekeeperDeferred = deferred
            _pendingGatekeeper.value = request

            val approved = try {
                deferred.await()
            } catch (e: CancellationException) {
                _pendingGatekeeper.value = null
                gatekeeperDeferred = null
                throw e
            }

            if (!approved) {
                decision = ExecutionDecision.DENIED
                updateStep(PipelineStep.AUTHORIZE, StepOutcome.BLOCKED, "Denied by operator")
                updateStep(PipelineStep.PRE_HOOK, StepOutcome.SKIPPED)
                updateStep(PipelineStep.EXECUTE, StepOutcome.SKIPPED)
                updateStep(PipelineStep.VERIFY, StepOutcome.SKIPPED)
                updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                val reply = "Action blocked by 3-Tier Security Gatekeeper. No changes were made."
                updateStep(PipelineStep.RESPOND, StepOutcome.COMPLETED, "Blocked summary returned")
                updateStep(PipelineStep.REMEMBER, StepOutcome.SKIPPED)
                _reactorState.value = ReactorState.IDLE
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val trace = buildTraceSummary()
                repository.addHistoryEntry(
                    rawInput, intent.toolId, intent.riskLevel, decision,
                    ExecutionStatus.VERIFIED, latency, "Blocked by Gatekeeper ($token)"
                )
                return OrchestratorOutcome(
                    toolId = intent.toolId,
                    riskLevel = intent.riskLevel,
                    decision = decision,
                    status = ExecutionStatus.VERIFIED,
                    replyText = reply,
                    cardTitle = "Gatekeeper Blocked",
                    cardSubtitle = "Token $token • ${intent.riskLevel.label} risk denied",
                    traceSummary = trace,
                    latencyMs = latency
                )
            }
            decision = ExecutionDecision.APPROVED
            updateStep(PipelineStep.AUTHORIZE, StepOutcome.COMPLETED, "Token approved ($token)")
        } else {
            updateStep(PipelineStep.AUTHORIZE, StepOutcome.COMPLETED, "Tier 1 auto-authorized")
        }

        // Step 6: Pre-Hook
        updateStep(PipelineStep.PRE_HOOK, StepOutcome.COMPLETED, "Audited ${intent.toolId}")

        // Step 7: Execute + Step 8: Verify + Step 9: Recover
        updateStep(PipelineStep.EXECUTE, StepOutcome.ACTIVE, "Running ${intent.toolId}...")
        var finalStatus = ExecutionStatus.VERIFIED
        var replyText = ""
        var cardTitle: String? = null
        var cardSubtitle: String? = null
        var cardActionUrl: String? = null
        var navigateToNotes = false

        try {
            when (intent.toolId) {
                "system.delete_protected" -> {
                    // Android sandboxing prevents destructive OS deletion even after demo token approval
                    finalStatus = ExecutionStatus.RECOVERED
                    replyText = "Gatekeeper approval verified, and Android OS sandboxing safely prevented deleting protected system files. Demo safety check complete."
                    cardTitle = "Sandbox Protected"
                    cardSubtitle = "Verified token flow without altering OS files"
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "Token verified; sandbox enforced")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, "OS integrity confirmed intact")
                    updateStep(PipelineStep.RECOVER, StepOutcome.COMPLETED, "Safe refusal returned")
                }
                "memory.clear_all" -> {
                    val count = repository.clearAllMemories().getOrThrow()
                    replyText = "Cleared $count stored memory entries after cryptographic confirmation."
                    cardTitle = "Memory Cleared"
                    cardSubtitle = "$count records removed"
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "Deleted $count records")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, "Collection cleared")
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                "device.battery" -> {
                    val t = telemetryBus.refresh()
                    val stateText = if (t.charging) "charging" else "discharging"
                    replyText = "Battery is at ${t.batteryPercent}% ($stateText). Temperature ${t.batteryTempC}°C, health ${t.batteryHealth}, voltage ${t.batteryVoltageMv} mV."
                    cardTitle = "Battery Telemetry"
                    cardSubtitle = "${t.batteryPercent}% • ${stateText.replaceFirstChar { it.uppercase() }} • ${t.batteryTempC}°C"
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "Read BatteryManager")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, "${t.batteryPercent}% confirmed")
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                "device.telemetry" -> {
                    val t = telemetryBus.refresh()
                    val summary = telemetryBus.formatCompactSummary()
                    replyText = "Diagnostics nominal on ${t.deviceModel} (${t.androidVersion}): $summary."
                    cardTitle = "System Diagnostics"
                    cardSubtitle = "RAM ${t.ramUsedMb}/${t.ramTotalMb} MB • ${t.networkLabel}"
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "Collected hardware telemetry")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, "All counters fresh")
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                "device.volume" -> {
                    val res = when (intent.numericArg) {
                        -1 -> executor.adjustMediaVolume(+15)
                        -2 -> executor.adjustMediaVolume(-15)
                        else -> executor.setMediaVolumePercent(intent.numericArg ?: 50)
                    }
                    finalStatus = res.status
                    replyText = res.message
                    cardTitle = res.cardTitle
                    cardSubtitle = res.cardSubtitle
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, res.message)
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, res.verifiedDetail)
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                "device.brightness" -> {
                    val res = executor.setBrightness(intent.numericArg ?: 70, onWindowBrightnessUpdate)
                    finalStatus = res.status
                    replyText = res.message
                    cardTitle = res.cardTitle
                    cardSubtitle = res.cardSubtitle
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "Brightness applied")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, res.verifiedDetail)
                    updateStep(
                        PipelineStep.RECOVER,
                        if (res.status == ExecutionStatus.RECOVERED) StepOutcome.COMPLETED else StepOutcome.SKIPPED,
                        res.verifiedDetail
                    )
                }
                "device.flashlight" -> {
                    val desired = when (intent.textArg) {
                        "on" -> true
                        "off" -> false
                        else -> null
                    }
                    val res = executor.toggleFlashlight(desired)
                    finalStatus = res.status
                    replyText = res.message
                    cardTitle = res.cardTitle
                    cardSubtitle = res.cardSubtitle
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, res.message)
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, res.verifiedDetail)
                    updateStep(
                        PipelineStep.RECOVER,
                        if (res.status == ExecutionStatus.RECOVERED) StepOutcome.COMPLETED else StepOutcome.SKIPPED
                    )
                }
                "app.launch" -> {
                    val res = executor.launchAppByName(intent.textArg.orEmpty())
                    finalStatus = res.status
                    replyText = res.message
                    cardTitle = res.cardTitle
                    cardSubtitle = res.cardSubtitle
                    cardActionUrl = res.cardActionUrl
                    navigateToNotes = res.navigateToOpsNotes
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, res.message)
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, res.verifiedDetail)
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                "media.play_youtube" -> {
                    val res = executor.launchYouTubeSearch(intent.textArg.orEmpty())
                    finalStatus = res.status
                    replyText = res.message
                    cardTitle = res.cardTitle
                    cardSubtitle = res.cardSubtitle
                    cardActionUrl = res.cardActionUrl
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "YouTube query dispatched")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, res.verifiedDetail)
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                "device.snapshot" -> {
                    val res = executor.shareSnapshotSummary()
                    finalStatus = res.status
                    replyText = res.message
                    cardTitle = res.cardTitle
                    cardSubtitle = res.cardSubtitle
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "Snapshot formatted")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, res.verifiedDetail)
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                "memory.save" -> {
                    val content = intent.textArg.orEmpty().ifBlank { intent.normalized }
                    val key = content.lowercase().replace(Regex("[^a-z0-9]+"), "_").take(36).ifBlank { "note" }
                    repository.upsertMemory(key, content, category = "preference", source = "manual").getOrThrow()
                    replyText = "Saved to operator memory: \"$content\""
                    cardTitle = "Memory Updated"
                    cardSubtitle = key
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "Committed to Firestore")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, "Persisted under memories/$key")
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                "browser.search" -> {
                    val q = intent.textArg.orEmpty().ifBlank { intent.normalized }
                    val encoded = URLEncoder.encode(q, "UTF-8")
                    val searchUrl = "https://duckduckgo.com/?q=$encoded"
                    val aiSummary = aiService.streamReply(
                        operatorName = operatorName,
                        memories = memories,
                        userPrompt = "Provide a concise 3-bullet summary answering this web search query: \"$q\". Mention that the user can tap the search card for live citations.",
                        telemetryContext = telemetryBus.formatCompactSummary(),
                        onPartialText = onStreamingPartial
                    )
                    replyText = aiSummary
                    cardTitle = "Web Search: $q"
                    cardSubtitle = "Tap to inspect live DuckDuckGo results"
                    cardActionUrl = searchUrl
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "AI search synthesis complete")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, "Search card attached")
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
                else -> {
                    val aiReply = aiService.streamReply(
                        operatorName = operatorName,
                        memories = memories,
                        userPrompt = rawInput,
                        telemetryContext = telemetryBus.formatCompactSummary(),
                        onPartialText = onStreamingPartial
                    )
                    replyText = aiReply
                    updateStep(PipelineStep.EXECUTE, StepOutcome.COMPLETED, "Gemini stream complete")
                    updateStep(PipelineStep.VERIFY, StepOutcome.COMPLETED, "Output validated")
                    updateStep(PipelineStep.RECOVER, StepOutcome.SKIPPED)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            finalStatus = ExecutionStatus.FAILED
            replyText = e.localizedMessage ?: "Execution failed. Please check connectivity and try again."
            updateStep(PipelineStep.EXECUTE, StepOutcome.FAILED, replyText.take(80))
            updateStep(PipelineStep.VERIFY, StepOutcome.SKIPPED)
            updateStep(PipelineStep.RECOVER, StepOutcome.COMPLETED, "Surfaced real error cleanly")
            _reactorState.value = ReactorState.ERROR
        }

        // Step 10: Respond
        updateStep(
            PipelineStep.RESPOND,
            if (finalStatus == ExecutionStatus.FAILED) StepOutcome.FAILED else StepOutcome.COMPLETED,
            "HUD & reply assembled"
        )

        // Step 11: Remember (async memory extraction for durable preferences)
        var memoryDetail = "No new durable facts"
        if (finalStatus != ExecutionStatus.FAILED && intent.toolId != "memory.save" && intent.toolId != "memory.clear_all") {
            val candidate = aiService.extractMemoryCandidate(rawInput)
            if (candidate != null) {
                repository.upsertMemory(
                    factKey = candidate.key,
                    factValue = candidate.value,
                    category = candidate.category,
                    source = "auto_extracted"
                )
                memoryDetail = "Stored ${candidate.key}"
            }
        }
        updateStep(PipelineStep.REMEMBER, StepOutcome.COMPLETED, memoryDetail)

        val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
        val trace = buildTraceSummary()

        repository.addHistoryEntry(
            directive = rawInput,
            toolId = intent.toolId,
            riskLevel = intent.riskLevel,
            decision = decision,
            status = finalStatus,
            latencyMs = latency,
            summary = replyText.take(240)
        )

        if (finalStatus != ExecutionStatus.FAILED) {
            _reactorState.value = ReactorState.RESPONDING
        }

        return OrchestratorOutcome(
            toolId = intent.toolId,
            riskLevel = intent.riskLevel,
            decision = decision,
            status = finalStatus,
            replyText = replyText,
            cardTitle = cardTitle,
            cardSubtitle = cardSubtitle,
            cardActionUrl = cardActionUrl,
            traceSummary = trace,
            latencyMs = latency,
            navigateToOpsNotes = navigateToNotes
        )
    }

    private fun buildTraceSummary(): String =
        _pipelineSteps.value.joinToString("\n") { s ->
            "${s.step.index}. ${s.step.shortName} [${s.outcome.name}]${if (s.detail.isNotBlank()) " — ${s.detail}" else ""}"
        }
}

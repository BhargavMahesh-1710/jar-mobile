package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RiskLevel(val label: String) {
    LOW("LOW"),
    MEDIUM("MEDIUM"),
    HIGH("HIGH");

    companion object {
        fun fromRaw(raw: String?): RiskLevel =
            entries.firstOrNull { it.name == raw } ?: LOW
    }
}

enum class ExecutionDecision(val label: String) {
    AUTO("AUTO"),
    APPROVED("APPROVED"),
    DENIED("DENIED");

    companion object {
        fun fromRaw(raw: String?): ExecutionDecision =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class ExecutionStatus(val label: String) {
    VERIFIED("VERIFIED"),
    RECOVERED("RECOVERED"),
    FAILED("FAILED");

    companion object {
        fun fromRaw(raw: String?): ExecutionStatus =
            entries.firstOrNull { it.name == raw } ?: FAILED
    }
}

enum class ReactorState(val displayLabel: String) {
    IDLE("IDLE // CELESTIAL ORBIT"),
    LISTENING("STATE A // NEURAL PULSE"),
    THINKING("STATE B // RECOMBINATION"),
    RESPONDING("STATE C // WAVE RELEASE"),
    ERROR("STATE E // ERROR RECOVERY")
}

enum class PipelineStep(val index: Int, val shortName: String) {
    RECEIVE(1, "Receive"),
    UNDERSTAND(2, "Understand"),
    CLASSIFY(3, "Classify"),
    PLAN(4, "Plan"),
    AUTHORIZE(5, "Authorize"),
    PRE_HOOK(6, "Pre-Hook"),
    EXECUTE(7, "Execute"),
    VERIFY(8, "Verify"),
    RECOVER(9, "Recover"),
    RESPOND(10, "Respond"),
    REMEMBER(11, "Remember")
}

enum class StepOutcome {
    PENDING,
    ACTIVE,
    COMPLETED,
    SKIPPED,
    BLOCKED,
    FAILED
}

data class PipelineStepSnapshot(
    val step: PipelineStep,
    val outcome: StepOutcome = StepOutcome.PENDING,
    val detail: String = ""
)

data class GatekeeperRequest(
    val id: String,
    val directive: String,
    val toolId: String,
    val riskLevel: RiskLevel,
    val confirmationToken: String,
    val reason: String,
    val impactSummary: String
)

data class TelemetrySnapshot(
    val batteryPercent: Int = 0,
    val charging: Boolean = false,
    val batteryTempC: Float = 0f,
    val batteryVoltageMv: Int = 0,
    val batteryHealth: String = "Unknown",
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 1L,
    val storageFreeGb: Float = 0f,
    val storageTotalGb: Float = 1f,
    val networkLabel: String = "Offline",
    val connected: Boolean = false,
    val mediaVolumePercent: Int = 0,
    val mediaMuted: Boolean = false,
    val brightnessPercent: Int = 60,
    val canWriteSystemSettings: Boolean = false,
    val flashlightOn: Boolean = false,
    val hasFlashlight: Boolean = false,
    val androidVersion: String = "",
    val deviceModel: String = ""
) {
    val ramUsageFraction: Float
        get() = if (ramTotalMb > 0L) (ramUsedMb.toFloat() / ramTotalMb.toFloat()).coerceIn(0f, 1f) else 0f

    val storageUsedFraction: Float
        get() = if (storageTotalGb > 0f) ((storageTotalGb - storageFreeGb) / storageTotalGb).coerceIn(0f, 1f) else 0f
}

data class ToolSchema(
    val toolId: String,
    val title: String,
    val description: String,
    val riskLevel: RiskLevel,
    val exampleDirective: String,
    val category: String
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

// --- Firestore Models (strict 1:1 parity with firestore.rules) ---

@Keep
@IgnoreExtraProperties
data class OperatorProfile(
    val userId: String = "",
    val operatorName: String = "Mahi",
    val autoSpeak: Boolean = true,
    val speechRate: Double = 1.0,
    val batterySaverParticles: Boolean = false,
    val strictMediumConfirm: Boolean = false,
    val wakeWordEnabled: Boolean = true,
    val wakePhrase: String = "hey mahi, hey buddy",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MemoryFact(
    @DocumentId val id: String = "",
    val userId: String = "",
    val factKey: String = "",
    val factValue: String = "",
    val category: String = "fact",
    val source: String = "manual",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AutomationTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val directive: String = "",
    val scheduleLabel: String = "On demand",
    val riskLevel: String = RiskLevel.LOW.name,
    val enabled: Boolean = true,
    val runCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ProjectNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val attachmentLabel: String? = null,
    val attachmentUri: String? = null,
    val attachmentMime: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user",
    val text: String = "",
    val toolId: String? = null,
    val cardTitle: String? = null,
    val cardSubtitle: String? = null,
    val cardActionUrl: String? = null,
    val riskLevel: String? = null,
    val traceSummary: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class HistoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val directive: String = "",
    val toolId: String = "",
    val riskLevel: String = RiskLevel.LOW.name,
    val decision: String = ExecutionDecision.AUTO.name,
    val status: String = ExecutionStatus.VERIFIED.name,
    val latencyMs: Long = 0L,
    val summary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

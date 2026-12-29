package com.example.data.firebase

import android.content.Context
import com.example.R
import com.example.data.model.AutomationTask
import com.example.data.model.ChatMessage
import com.example.data.model.ExecutionDecision
import com.example.data.model.ExecutionStatus
import com.example.data.model.HistoryEntry
import com.example.data.model.MemoryFact
import com.example.data.model.OperatorProfile
import com.example.data.model.ProjectNote
import com.example.data.model.RiskLevel
import com.example.data.model.ToolCatalog
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class JarvisRepository(
    private val db: FirebaseFirestore,
    private val boundUserId: String
) {
    constructor(context: Context, userId: String) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        boundUserId = userId
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val currentUid = auth.currentUser?.uid
        if (currentUid.isNullOrBlank() || currentUid != boundUserId) {
            throw IllegalStateException("Authenticated Google session required to access Jarvis data.")
        }
        return currentUid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> Flow<T>.handleSnapshotErrors(op: OperationType, path: String): Flow<T> =
        this.catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val toLog = firestoreError ?: (error as? Exception)
            if (toLog != null && auth.currentUser?.uid == boundUserId) {
                handleFirestoreError(toLog, op, path)
            }
            throw error
        }

    // --- Profile ---

    fun observeProfile(): Flow<OperatorProfile?> = flow {
        val uid = requireUserId()
        val path = "users/$uid"
        emitAll(
            userDoc(uid).snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(OperatorProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .handleSnapshotErrors(OperationType.GET, path)
        )
    }

    suspend fun ensureProfileAndStarters(defaultName: String): Result<Unit> {
        val docPath = "users/$boundUserId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid)
            val snap = ref.get().await()
            if (!snap.exists()) {
                val safeName = defaultName.trim().ifBlank { "Mahi" }.take(50)
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "operatorName" to safeName,
                        "autoSpeak" to true,
                        "speechRate" to 1.0,
                        "batterySaverParticles" to false,
                        "strictMediumConfirm" to false,
                        "wakeWordEnabled" to true,
                        "wakePhrase" to "hey mahi, hey buddy",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val tasksSnap = ref.collection("tasks").limit(1).get().await()
            if (tasksSnap.isEmpty) {
                val batch = db.batch()
                ToolCatalog.starterTasks.forEach { (title, directive, schedule) ->
                    val taskRef = ref.collection("tasks").document()
                    batch.set(
                        taskRef,
                        mapOf(
                            "userId" to uid,
                            "title" to title,
                            "directive" to directive,
                            "scheduleLabel" to schedule,
                            "riskLevel" to if (directive.contains("delete", ignoreCase = true)) RiskLevel.HIGH.name else RiskLevel.LOW.name,
                            "enabled" to true,
                            "runCount" to 0L,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        operatorName: String,
        autoSpeak: Boolean,
        speechRate: Double,
        batterySaverParticles: Boolean,
        strictMediumConfirm: Boolean,
        wakeWordEnabled: Boolean,
        wakePhrase: String
    ): Result<Unit> {
        val docPath = "users/$boundUserId"
        return try {
            val uid = requireUserId()
            val cleanName = operatorName.trim().ifBlank { "Mahi" }.take(50)
            val clampedRate = speechRate.coerceIn(0.5, 2.0)
            val cleanPhrase = wakePhrase.trim().ifBlank { "hey mahi, hey buddy" }.take(80)
            userDoc(uid).update(
                mapOf(
                    "operatorName" to cleanName,
                    "autoSpeak" to autoSpeak,
                    "speechRate" to clampedRate,
                    "batterySaverParticles" to batterySaverParticles,
                    "strictMediumConfirm" to strictMediumConfirm,
                    "wakeWordEnabled" to wakeWordEnabled,
                    "wakePhrase" to cleanPhrase,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- Memory Facts ---

    fun observeMemories(): Flow<List<MemoryFact>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/memories"
        emitAll(
            userDoc(uid).collection("memories")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(MemoryFact::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .handleSnapshotErrors(OperationType.LIST, path)
        )
    }

    suspend fun upsertMemory(
        factKey: String,
        factValue: String,
        category: String = "fact",
        source: String = "manual"
    ): Result<Unit> {
        val path = "users/$boundUserId/memories"
        return try {
            val uid = requireUserId()
            val cleanKey = factKey.trim().take(80).ifBlank { "note" }
            val cleanValue = factValue.trim().take(500)
            require(cleanValue.isNotEmpty()) { "Memory content cannot be empty." }
            val validCat = if (category in listOf("preference", "fact", "workflow")) category else "fact"
            val validSource = if (source in listOf("auto_extracted", "manual")) source else "manual"

            val safeDocId = cleanKey.lowercase()
                .replace(Regex("[^a-z0-9_\\-]"), "_")
                .take(64)
                .ifBlank { "mem_${System.currentTimeMillis()}" }
            val docRef = userDoc(uid).collection("memories").document(safeDocId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "factKey" to cleanKey,
                        "factValue" to cleanValue,
                        "category" to validCat,
                        "source" to validSource,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "factKey" to cleanKey,
                        "factValue" to cleanValue,
                        "category" to validCat,
                        "source" to validSource,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> {
        val path = "users/$boundUserId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            userDoc(uid).collection("memories").document(memoryId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAllMemories(): Result<Int> {
        val path = "users/$boundUserId/memories"
        return try {
            val uid = requireUserId()
            val snap = userDoc(uid).collection("memories").get().await()
            val batch = db.batch()
            snap.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            Result.success(snap.size())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Automation Tasks ---

    fun observeTasks(): Flow<List<AutomationTask>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/tasks"
        emitAll(
            userDoc(uid).collection("tasks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(AutomationTask::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .handleSnapshotErrors(OperationType.LIST, path)
        )
    }

    suspend fun addTask(
        title: String,
        directive: String,
        scheduleLabel: String,
        riskLevel: RiskLevel
    ): Result<Unit> {
        val path = "users/$boundUserId/tasks"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(100)
            val cleanDirective = directive.trim().take(300)
            require(cleanTitle.isNotEmpty() && cleanDirective.isNotEmpty()) {
                "Task title and directive are required."
            }
            userDoc(uid).collection("tasks").document().set(
                mapOf(
                    "userId" to uid,
                    "title" to cleanTitle,
                    "directive" to cleanDirective,
                    "scheduleLabel" to scheduleLabel.trim().take(60).ifBlank { "On demand" },
                    "riskLevel" to riskLevel.name,
                    "enabled" to true,
                    "runCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun incrementTaskRun(taskId: String): Result<Unit> {
        val path = "users/$boundUserId/tasks/$taskId"
        return try {
            val uid = requireUserId()
            userDoc(uid).collection("tasks").document(taskId).update(
                mapOf(
                    "runCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteTask(taskId: String): Result<Unit> {
        val path = "users/$boundUserId/tasks/$taskId"
        return try {
            val uid = requireUserId()
            userDoc(uid).collection("tasks").document(taskId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Project Notes ---

    fun observeNotes(): Flow<List<ProjectNote>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/notes"
        emitAll(
            userDoc(uid).collection("notes")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { it.toObjects(ProjectNote::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .handleSnapshotErrors(OperationType.LIST, path)
        )
    }

    suspend fun addNote(
        title: String,
        content: String,
        attachmentLabel: String? = null,
        attachmentUri: String? = null,
        attachmentMime: String? = null
    ): Result<Unit> {
        val path = "users/$boundUserId/notes"
        return try {
            val uid = requireUserId()
            val cleanTitle = title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "Note title cannot be empty." }
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "title" to cleanTitle,
                "content" to content.trim().take(5000),
                "attachmentLabel" to attachmentLabel?.take(200)?.takeIf { it.isNotBlank() },
                "attachmentUri" to attachmentUri?.take(600)?.takeIf { it.isNotBlank() },
                "attachmentMime" to attachmentMime?.take(100)?.takeIf { it.isNotBlank() },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            userDoc(uid).collection("notes").document().set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteNote(noteId: String): Result<Unit> {
        val path = "users/$boundUserId/notes/$noteId"
        return try {
            val uid = requireUserId()
            userDoc(uid).collection("notes").document(noteId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Chat Messages ---

    fun observeMessages(): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/messages"
        emitAll(
            userDoc(uid).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limitToLast(100)
                .snapshots()
                .map { it.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .handleSnapshotErrors(OperationType.LIST, path)
        )
    }

    suspend fun addMessage(
        role: String,
        text: String,
        toolId: String? = null,
        cardTitle: String? = null,
        cardSubtitle: String? = null,
        cardActionUrl: String? = null,
        riskLevel: RiskLevel? = null,
        traceSummary: String? = null
    ): Result<Unit> {
        val path = "users/$boundUserId/messages"
        return try {
            val uid = requireUserId()
            val safeRole = if (role == "assistant") "assistant" else "user"
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "role" to safeRole,
                "text" to text.take(8000),
                "toolId" to toolId?.take(80)?.takeIf { it.isNotBlank() },
                "cardTitle" to cardTitle?.take(160)?.takeIf { it.isNotBlank() },
                "cardSubtitle" to cardSubtitle?.take(400)?.takeIf { it.isNotBlank() },
                "cardActionUrl" to cardActionUrl?.take(600)?.takeIf { it.isNotBlank() },
                "riskLevel" to riskLevel?.name,
                "traceSummary" to traceSummary?.take(2000)?.takeIf { it.isNotBlank() },
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            userDoc(uid).collection("messages").document().set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun clearMessages(): Result<Unit> {
        val path = "users/$boundUserId/messages"
        return try {
            val uid = requireUserId()
            val snap = userDoc(uid).collection("messages").get().await()
            val batch = db.batch()
            snap.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Execution History ---

    fun observeHistory(): Flow<List<HistoryEntry>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/history"
        emitAll(
            userDoc(uid).collection("history")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { it.toObjects(HistoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .handleSnapshotErrors(OperationType.LIST, path)
        )
    }

    suspend fun addHistoryEntry(
        directive: String,
        toolId: String,
        riskLevel: RiskLevel,
        decision: ExecutionDecision,
        status: ExecutionStatus,
        latencyMs: Long,
        summary: String
    ): Result<Unit> {
        val path = "users/$boundUserId/history"
        return try {
            val uid = requireUserId()
            userDoc(uid).collection("history").document().set(
                mapOf(
                    "userId" to uid,
                    "directive" to directive.trim().take(500).ifBlank { "directive" },
                    "toolId" to toolId.trim().take(80).ifBlank { "ai.reasoning" },
                    "riskLevel" to riskLevel.name,
                    "decision" to decision.name,
                    "status" to status.name,
                    "latencyMs" to latencyMs.coerceIn(0L, 120_000L),
                    "summary" to summary.trim().take(500),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}

package com.example.data.firebase

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.MemoryFact
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "JarvisAiService"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ExtractedMemory(
    val key: String,
    val value: String,
    val category: String
)

class JarvisAiService {

    private val systemPrompt = content {
        text(
            "You are JARVIS V2, a concise, sharp, helpful personal AI operating layer running natively on Android. " +
                "Address the operator politely by name when provided. Keep replies clear and mobile-friendly (under 140 words unless detailed steps are requested). " +
                "Never pretend you modified system hardware unless a device tool executed it. For safety-sensitive requests, clearly explain mobile sandboxing."
        )
    }

    private fun createTextModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = systemPrompt,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryTextModel by lazy {
        createTextModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackTextModel by lazy {
        createTextModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private val memoryExtractionSchema = Schema.obj(
        properties = mapOf(
            "shouldRemember" to Schema.boolean(description = "True only if the user explicitly stated a durable preference, personal fact, or workflow"),
            "key" to Schema.string(description = "Short snake_case key under 40 characters"),
            "value" to Schema.string(description = "Concise fact or preference to remember under 200 characters"),
            "category" to Schema.enumeration(values = listOf("preference", "fact", "workflow"))
        )
    )

    private fun memoryConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = memoryExtractionSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryMemoryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = memoryConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackMemoryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = memoryConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_REGEX.containsMatchIn(msg) || TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient failure; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun streamReply(
        operatorName: String,
        memories: List<MemoryFact>,
        userPrompt: String,
        telemetryContext: String,
        onPartialText: (String) -> Unit
    ): String {
        val memoryBlock = if (memories.isEmpty()) "None stored yet."
        else memories.take(10).joinToString("\n") { "- ${it.factKey}: ${it.factValue}" }

        val fullPrompt = buildString {
            appendLine("Operator: $operatorName")
            appendLine("Device telemetry: $telemetryContext")
            appendLine("Known operator memories:\n$memoryBlock")
            appendLine()
            append("Operator request: $userPrompt")
        }

        val text = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(fullPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialText(buffer.toString())
                }
            }
            buffer.toString()
        }
        if (text.isBlank()) {
            throw IllegalStateException("AI model returned an empty response.")
        }
        return text.trim()
    }

    suspend fun analyzeImageStream(
        operatorName: String,
        bitmap: Bitmap,
        userPrompt: String,
        onPartialText: (String) -> Unit
    ): String {
        val prompt = content {
            image(bitmap)
            text(
                "Operator $operatorName attached this image. " +
                    (userPrompt.ifBlank { "Describe what you see and highlight useful details concisely." })
            )
        }
        val text = runWithFallback(primaryTextModel, fallbackTextModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onPartialText(buffer.toString())
                }
            }
            buffer.toString()
        }
        if (text.isBlank()) {
            throw IllegalStateException("Vision model returned an empty response.")
        }
        return text.trim()
    }

    suspend fun extractMemoryCandidate(userPrompt: String): ExtractedMemory? {
        if (userPrompt.length < 10) return null
        val lower = userPrompt.lowercase()
        val hasSignal = listOf("remember", "i like", "i prefer", "my name", "call me", "favorite", "always use", "i live", "i work").any { it in lower }
        if (!hasSignal) return null

        return try {
            val rawJson = runWithFallback(primaryMemoryModel, fallbackMemoryModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(
                    "Extract a durable operator fact/preference if present in this message:\n$userPrompt"
                ).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (rawJson.isBlank()) return null
            val json = JSONObject(rawJson)
            if (!json.optBoolean("shouldRemember", false)) return null
            val key = json.optString("key").trim()
            val value = json.optString("value").trim()
            val category = json.optString("category", "fact").trim()
            if (key.isEmpty() || value.isEmpty()) null
            else ExtractedMemory(key.take(80), value.take(500), category)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Memory extraction skipped: ${e.message}")
            null
        }
    }
}

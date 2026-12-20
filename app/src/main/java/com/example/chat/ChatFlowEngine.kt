/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.chat

import android.util.Log
import com.example.domain.model.ChatMessage
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCatalog
import com.example.imagegen.ImageGenAspectRatio
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

enum class ChatComposerMode(val label: String) {
    STANDARD("Chat"),
    NANO_BANANA("Nano Banana"),
    VIDEO("Video AI"),
    FLOW_AI("Flow AI")
}

data class ChatFlowProgress(
    val intentSummary: String = "Planning multi-step Flow AI pipeline...",
    val steps: List<String> = listOf("Analyze Intent", "Synthesize Content", "Deliver Output"),
    val activeStepIndex: Int = 0,
    val includesVisual: Boolean = false
)

data class ChatFlowPlan(
    val intentSummary: String,
    val steps: List<String>,
    val needsImageGeneration: Boolean,
    val imagePrompt: String,
    val imageAspectRatio: ImageGenAspectRatio,
    val responseDirective: String,
    val followUpActions: List<String>
)

@Singleton
class ChatFlowEngine @Inject constructor() {

    private val planSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "intentSummary" to Schema.string("Short 5-10 word summary of the user's goal"),
                "steps" to Schema.array(
                    items = Schema.string("Concise stage label (2-4 words)"),
                    description = "3 to 4 execution stages for Flow AI"
                ),
                "needsImageGeneration" to Schema.boolean("True when generating or remixing an image/visual adds direct value or was asked for"),
                "imagePrompt" to Schema.string("Detailed English prompt for Nano Banana image generation when needsImageGeneration is true, otherwise empty"),
                "aspectRatio" to Schema.enumeration(
                    values = listOf("1:1", "16:9", "9:16", "4:3"),
                    description = "Best image aspect ratio for the request"
                ),
                "responseDirective" to Schema.string("Clear instruction guiding the final multi-step response structure in the user's language"),
                "followUpActions" to Schema.array(
                    items = Schema.string("Short 2-5 word actionable next-step prompt suggestion"),
                    description = "2 to 3 suggested next steps"
                )
            )
        )
    }

    private fun createPlannerModel(modelId: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                temperature = 0.2f
                maxOutputTokens = 2048
                responseMimeType = "application/json"
                responseSchema = planSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are MYRA Flow AI Planner. Analyze the user's request quickly and output a structured workflow plan JSON. " +
                        "Set needsImageGeneration=true if the user asks for an image, photo, poster, banner, card, logo, thumbnail, illustration, remix, or social post visual."
                )
            }
        )

    private val primaryPlanner by lazy {
        createPlannerModel(ModelCatalog.DEFAULT_TEXT_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackPlanner by lazy {
        createPlannerModel(ModelCatalog.FALLBACK_TEXT_MODEL, ThinkingLevel.MINIMAL)
    }

    suspend fun planFlow(
        userPrompt: String,
        hasAttachedImage: Boolean,
        recentHistory: List<ChatMessage>
    ): Result<ChatFlowPlan> = withContext(Dispatchers.IO) {
        val cleanPrompt = userPrompt.trim()
        val historyContext = recentHistory.takeLast(4).joinToString("\n") { msg ->
            val who = if (msg.resolvedRole() == MessageRole.USER) "User" else "MYRA"
            "$who: ${msg.content.take(180)}"
        }
        val plannerInput = buildString {
            appendLine("User request: $cleanPrompt")
            appendLine("Attached photo present: $hasAttachedImage")
            if (historyContext.isNotBlank()) {
                appendLine("Recent context:")
                appendLine(historyContext)
            }
        }

        val attempts = listOf(
            primaryPlanner to PRIMARY_TIMEOUT_MS,
            fallbackPlanner to FALLBACK_TIMEOUT_MS
        )
        var lastError: Throwable? = null

        for ((index, pair) in attempts.withIndex()) {
            val (model, timeoutMs) = pair
            try {
                val rawJson = withTimeout(timeoutMs) {
                    val sb = StringBuilder()
                    model.generateContentStream(plannerInput).collect { chunk ->
                        val piece = chunk.text.orEmpty()
                        if (piece.isNotEmpty()) sb.append(piece)
                    }
                    sb.toString()
                }
                return@withContext Result.success(parsePlanJson(rawJson, cleanPrompt))
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                lastError = e
                Log.w(TAG, "Flow AI planner timed out on attempt $index")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (!isTransientFailure(e) || index == attempts.lastIndex) {
                    break
                }
                Log.w(TAG, "Flow AI planner transient failure, falling back", e)
            }
        }

        Result.failure(lastError ?: IllegalStateException("Flow AI planner failed."))
    }

    internal fun parsePlanJson(rawJson: String, fallbackPrompt: String): ChatFlowPlan {
        val clean = rawJson.trim()
        require(clean.isNotEmpty()) { "Empty Flow AI plan response." }
        val root = JSONObject(clean)

        val intent = root.optString("intentSummary", "").trim()
            .ifBlank { "Executing Flow AI workflow" }

        val stepsArr = root.optJSONArray("steps") ?: JSONArray()
        val steps = (0 until stepsArr.length())
            .mapNotNull { stepsArr.optString(it, "").trim().takeIf { s -> s.isNotEmpty() } }
            .take(4)
            .ifEmpty { listOf("Analyze Intent", "Synthesize Solution", "Finalize Output") }

        val needsImage = root.optBoolean("needsImageGeneration", false)
        val imagePrompt = root.optString("imagePrompt", "").trim()
            .let { if (needsImage && it.isBlank()) fallbackPrompt else it }

        val ratio = when (root.optString("aspectRatio", "1:1").trim()) {
            "16:9" -> ImageGenAspectRatio.LANDSCAPE_16_9
            "9:16" -> ImageGenAspectRatio.PORTRAIT_9_16
            "4:3" -> ImageGenAspectRatio.CLASSIC_4_3
            else -> ImageGenAspectRatio.SQUARE_1_1
        }

        val directive = root.optString("responseDirective", "").trim()
            .ifBlank { "Provide a clear, structured, step-by-step response matching the user's language." }

        val followUpsArr = root.optJSONArray("followUpActions") ?: JSONArray()
        val followUps = (0 until followUpsArr.length())
            .mapNotNull { followUpsArr.optString(it, "").trim().takeIf { s -> s.isNotEmpty() } }
            .take(3)

        return ChatFlowPlan(
            intentSummary = intent,
            steps = steps,
            needsImageGeneration = needsImage,
            imagePrompt = imagePrompt,
            imageAspectRatio = ratio,
            responseDirective = directive,
            followUpActions = followUps
        )
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        val msg = e.message.orEmpty().lowercase()
        if ("app check" in msg || "appcheck" in msg || "403" in msg || "401" in msg || "400" in msg) {
            return false
        }
        return e is ServerException || "429" in msg || "503" in msg || "504" in msg || "quota" in msg || "overloaded" in msg
    }

    companion object {
        private const val TAG = "ChatFlowEngine"
        private const val PRIMARY_TIMEOUT_MS = 18_000L
        private const val FALLBACK_TIMEOUT_MS = 25_000L
    }
}

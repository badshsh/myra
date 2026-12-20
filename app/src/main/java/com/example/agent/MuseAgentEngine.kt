/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.agent

import android.util.Log
import com.example.domain.model.ModelCatalog
import com.example.location.DeviceLocationSnapshot
import com.example.places.LocalPlacesRepository
import com.example.web.WebSearchAndNewsRepository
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
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class AgentPlanDraft(
    val title: String,
    val summary: String,
    val steps: List<AgentStep>,
    val followUpPrompts: List<String>
)

@Singleton
class MuseAgentEngine @Inject constructor(
    private val webSearchRepository: WebSearchAndNewsRepository,
    private val localPlacesRepository: LocalPlacesRepository
) {
    private val planSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string("Short 3-6 word mission title in the user's language"),
                "summary" to Schema.string("One-sentence plan summary"),
                "steps" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string("Concise 3-5 word action step title"),
                            "description" to Schema.string("One short sentence describing what this step does"),
                            "type" to Schema.enumeration(
                                values = listOf(
                                    "WEB_RESEARCH",
                                    "LOCAL_PLACES",
                                    "OPEN_BROWSER",
                                    "APPROVAL_GATE",
                                    "SYNTHESIZE_REPORT"
                                ),
                                description = "Step execution type"
                            ),
                            "queryOrTarget" to Schema.string("Search query, location query, or HTTPS target URL; empty for SYNTHESIZE_REPORT"),
                            "requiresApproval" to Schema.boolean("True for any sensitive/irreversible external action such as sending messages, posting, booking, or buying"),
                            "approvalReason" to Schema.string("Why user sign-off is needed when requiresApproval is true, otherwise empty")
                        )
                    ),
                    description = "3 to 5 sequential executable steps ending with SYNTHESIZE_REPORT"
                ),
                "followUpPrompts" to Schema.array(
                    items = Schema.string("Short 3-6 word follow-up goal"),
                    description = "2 to 3 actionable follow-up suggestions"
                )
            )
        )
    }

    private fun createPlannerModel(modelId: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                temperature = 0.2f
                maxOutputTokens = 4096
                responseMimeType = "application/json"
                responseSchema = planSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are MYRA Autonomous Agent Planner (Muse-style workspace). " +
                        "Decompose the user's goal into 3 to 5 concrete, real executable steps on Android: " +
                        "WEB_RESEARCH (live DuckDuckGo/News search), LOCAL_PLACES (live OpenStreetMap place lookup), " +
                        "OPEN_BROWSER (open verified HTTPS result inside the live browser tab), " +
                        "APPROVAL_GATE (Sentinel checkpoint before any sensitive/irreversible action like sending emails, publishing, paying, or booking), " +
                        "and ALWAYS finish with SYNTHESIZE_REPORT. Match the user's language (Bangla, Banglish, or English) in titles and summaries. " +
                        "Never fabricate URLs—leave queryOrTarget empty for OPEN_BROWSER so the runner opens the top verified web result."
                )
            }
        )

    private fun createSynthesisModel(modelId: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                temperature = 0.35f
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content {
                text(
                    "You are MYRA Autonomous Agent synthesizing real gathered research. " +
                        "Respond concisely in clean Markdown using the user's language (Bangla, Banglish, or English). " +
                        "Ground every claim strictly in the provided live web results, OpenStreetMap places, and browser page text. " +
                        "Do NOT invent ratings, prices, phone numbers, URLs, or addresses that are not in the gathered data. " +
                        "Include: 1) Direct summary, 2) Structured findings / comparison bullets, 3) Recommended next action."
                )
            }
        )

    private val primaryPlanner by lazy { createPlannerModel(ModelCatalog.DEFAULT_TEXT_MODEL, ThinkingLevel.LOW) }
    private val fallbackPlanner by lazy { createPlannerModel(ModelCatalog.FALLBACK_TEXT_MODEL, ThinkingLevel.MINIMAL) }
    private val primarySynth by lazy { createSynthesisModel(ModelCatalog.DEFAULT_TEXT_MODEL, ThinkingLevel.LOW) }
    private val fallbackSynth by lazy { createSynthesisModel(ModelCatalog.FALLBACK_TEXT_MODEL, ThinkingLevel.MINIMAL) }

    suspend fun planMission(
        goal: String,
        userLocation: DeviceLocationSnapshot?
    ): Result<AgentPlanDraft> = withContext(Dispatchers.IO) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a goal for the agent."))
        }
        val input = buildString {
            appendLine("Goal: $cleanGoal")
            if (userLocation != null) {
                appendLine("User live location: ${userLocation.toPromptContext()}")
            }
        }
        val rawJsonResult = runWithFallback(primaryPlanner, fallbackPlanner) { model ->
            val sb = StringBuilder()
            model.generateContentStream(input).collect { chunk ->
                val delta = chunk.text.orEmpty()
                if (delta.isNotEmpty()) sb.append(delta)
            }
            sb.toString()
        }
        rawJsonResult.mapCatching { rawJson ->
            parsePlanJson(rawJson, cleanGoal)
        }
    }

    suspend fun executeWebResearch(query: String): Result<Pair<String, List<AgentSourceLink>>> =
        withContext(Dispatchers.IO) {
            val report = webSearchRepository.searchWeb(query = query, maxResults = 6)
            if (!report.success || report.results.isEmpty()) {
                Result.failure(IllegalStateException(report.errorMessage ?: "No live web results returned for '$query'."))
            } else {
                val sources = report.results.mapNotNull { item ->
                    val safeUrl = LocalPlacesRepository.sanitizeHttpUrl(item.url)
                    if (safeUrl.isBlank()) null
                    else AgentSourceLink(
                        title = item.title.ifBlank { safeUrl },
                        url = safeUrl,
                        snippet = item.snippet
                    )
                }
                val summary = buildString {
                    appendLine("Found ${sources.size} live web sources for \"$query\".")
                    sources.take(4).forEachIndexed { idx, s ->
                        appendLine("${idx + 1}. ${s.title}: ${s.snippet.take(120)}")
                    }
                }.trim()
                Result.success(summary to sources)
            }
        }

    suspend fun executeLocalPlaces(
        query: String,
        userLocation: DeviceLocationSnapshot?
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        val intent = LocalPlacesRepository.detectLocalPlaceQuery(
            prompt = query,
            hasLiveLocation = userLocation != null
        ) ?: return@withContext Result.failure(
            IllegalStateException("Could not parse a local place target from \"$query\".")
        )
        val block = localPlacesRepository.searchPlaces(
            intent = intent,
            userLocation = userLocation,
            maxResults = 6
        ) ?: return@withContext Result.failure(
            IllegalStateException("No matching OpenStreetMap places found for \"$query\".")
        )
        val summary = buildString {
            appendLine("Found ${block.places.size} real places in ${block.areaLabel.ifBlank { "area" }}.")
            block.places.take(4).forEachIndexed { idx, p ->
                append("${idx + 1}. ${p.name}")
                if (p.area.isNotBlank()) append(" (${p.area})")
                if (p.phone.isNotBlank()) append(" · ${p.phone}")
                appendLine()
            }
        }.trim()
        Result.success(summary to LocalPlacesRepository.encodePlacesBlock(block))
    }

    suspend fun synthesizeFinalReport(
        mission: AgentMission,
        capturedBrowserText: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val contextBlock = buildString {
            appendLine("Mission Goal: ${mission.goal}")
            appendLine()
            mission.steps.forEachIndexed { idx, step ->
                appendLine("Step ${idx + 1} [${step.type.label}] — ${step.title} (${step.status.label}):")
                if (step.outputSummary.isNotBlank()) appendLine(step.outputSummary.take(1200))
                if (step.errorDetail.isNotBlank()) appendLine("Note: ${step.errorDetail}")
                appendLine()
            }
            if (mission.sources.isNotEmpty()) {
                appendLine("Verified Sources:")
                mission.sources.take(8).forEachIndexed { i, src ->
                    appendLine("${i + 1}. ${src.title} — ${src.url}")
                    if (src.snippet.isNotBlank()) appendLine("   ${src.snippet.take(200)}")
                }
                appendLine()
            }
            if (capturedBrowserText.isNotBlank()) {
                appendLine("Live Browser Page Excerpt:")
                appendLine(capturedBrowserText.take(2200))
                appendLine()
            }
            if (mission.placesFencePayload.isNotBlank()) {
                val parsed = LocalPlacesRepository.extractPlacesBlock(mission.placesFencePayload).placesBlock
                if (parsed != null) {
                    appendLine(LocalPlacesRepository.formatPlacesForPrompt(parsed))
                }
            }
        }
        runWithFallback(primarySynth, fallbackSynth) { model ->
            val sb = StringBuilder()
            model.generateContentStream(contextBlock).collect { chunk ->
                val delta = chunk.text.orEmpty()
                if (delta.isNotEmpty()) sb.append(delta)
            }
            sb.toString().trim()
        }.mapCatching { report ->
            if (report.isBlank()) throw IllegalStateException("Agent synthesis returned an empty report.")
            report
        }
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): Result<T> {
        try {
            return Result.success(withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) })
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary agent model timed out; failing over to fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) {
                Log.e(TAG, "Non-transient agent model error", e)
                return Result.failure(e)
            }
            Log.w(TAG, "Primary agent model transient failure; failing over to fallback", e)
        }
        return try {
            Result.success(withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Fallback agent model failed", e)
            Result.failure(e)
        }
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        val msg = e.message.orEmpty().lowercase()
        if ("app check" in msg || "appcheck" in msg || "403" in msg || "401" in msg || "400" in msg) return false
        return e is ServerException || "429" in msg || "503" in msg || "504" in msg || "quota" in msg || "overloaded" in msg
    }

    companion object {
        private const val TAG = "MuseAgentEngine"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val SENSITIVE_KEYWORDS = listOf(
            "send email", "send message", "publish", "post on", "buy ", "purchase",
            "book ", "pay ", "payment", "transfer", "delete ", "submit form",
            "পাঠাও", "পোস্ট", "কেনা", "বুক", "পেমেন্ট", "ডিলিট"
        )

        fun parsePlanJson(rawJson: String, fallbackGoal: String): AgentPlanDraft {
            val clean = rawJson.trim()
            require(clean.isNotEmpty()) { "Empty agent plan response." }
            val root = JSONObject(clean)
            val title = root.optString("title", "").trim()
                .ifBlank { fallbackGoal.take(42) }
            val summary = root.optString("summary", "").trim()
                .ifBlank { "Executing multi-step agent plan for your goal." }

            val stepsArray = root.optJSONArray("steps") ?: JSONArray()
            val parsedSteps = mutableListOf<AgentStep>()
            for (i in 0 until stepsArray.length()) {
                val obj = stepsArray.optJSONObject(i) ?: continue
                val stepTitle = obj.optString("title", "").trim().ifBlank { "Step ${i + 1}" }
                val stepDesc = obj.optString("description", "").trim()
                val rawType = obj.optString("type", "WEB_RESEARCH").trim().uppercase()
                val type = runCatching { AgentStepType.valueOf(rawType) }
                    .getOrDefault(AgentStepType.WEB_RESEARCH)
                val target = obj.optString("queryOrTarget", "").trim()
                val requiresApproval = obj.optBoolean("requiresApproval", false) ||
                    type == AgentStepType.APPROVAL_GATE ||
                    requiresSentinelApproval("$stepTitle $stepDesc $target")
                val reason = obj.optString("approvalReason", "").trim().ifBlank {
                    if (requiresApproval) "Sentinel paused before a sensitive or external action." else ""
                }
                parsedSteps += AgentStep(
                    id = "step_${i + 1}_${UUID.randomUUID().toString().take(6)}",
                    title = stepTitle,
                    description = stepDesc,
                    type = if (requiresApproval && type != AgentStepType.SYNTHESIZE_REPORT && type != AgentStepType.WEB_RESEARCH && type != AgentStepType.LOCAL_PLACES) {
                        AgentStepType.APPROVAL_GATE
                    } else {
                        type
                    },
                    queryOrTarget = if (type == AgentStepType.OPEN_BROWSER) {
                        LocalPlacesRepository.sanitizeHttpUrl(target)
                    } else {
                        target
                    },
                    requiresApproval = requiresApproval && type != AgentStepType.SYNTHESIZE_REPORT,
                    approvalReason = reason
                )
            }

            if (parsedSteps.none { it.type == AgentStepType.SYNTHESIZE_REPORT }) {
                parsedSteps += AgentStep(
                    id = "step_synth_${UUID.randomUUID().toString().take(6)}",
                    title = "Compile Final Report",
                    description = "Synthesize verified findings into an actionable summary.",
                    type = AgentStepType.SYNTHESIZE_REPORT
                )
            }

            val followUpsArr = root.optJSONArray("followUpPrompts") ?: JSONArray()
            val followUps = (0 until followUpsArr.length())
                .mapNotNull { followUpsArr.optString(it, "").trim().takeIf { s -> s.isNotEmpty() } }
                .take(3)

            return AgentPlanDraft(
                title = title,
                summary = summary,
                steps = parsedSteps.take(6),
                followUpPrompts = followUps
            )
        }

        fun requiresSentinelApproval(text: String): Boolean {
            val lc = text.lowercase()
            return SENSITIVE_KEYWORDS.any { lc.contains(it) }
        }
    }
}

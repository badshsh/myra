/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.brain

import com.example.device.DeviceActionResult
import com.example.device.ScreenAnalysisResult
import com.example.device.ScreenContextAnalyzer
import com.example.device.ScreenElementNode
import com.example.device.ScreenSnapshot
import com.example.social.SocialAccessibilityAnalyzer
import com.example.social.SocialUiNode
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ScreenNextActionType {
    CLICK_ELEMENT,
    TAP_COORDINATES,
    TYPE_TEXT,
    SCROLL_DOWN,
    SCROLL_UP,
    SCROLL_LEFT,
    SCROLL_RIGHT,
    OPEN_MENU,
    NAVIGATE_BACK,
    WAIT_FOR_CONTENT,
    ASK_USER_INFO,
    ASK_CONFIRMATION,
    STOP_BLOCKED,
    COMPLETE;

    companion object {
        fun parse(raw: String?): ScreenNextActionType {
            val norm = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_') ?: return COMPLETE
            return entries.firstOrNull { it.name == norm } ?: when {
                norm in setOf("CLICK", "TAP", "TAP_ELEMENT") -> CLICK_ELEMENT
                norm in setOf("TAP_POINT", "TOUCH") -> TAP_COORDINATES
                norm in setOf("TYPE", "INPUT", "INPUT_TEXT", "ENTER_TEXT") -> TYPE_TEXT
                norm in setOf("SCROLL", "SWIPE_DOWN") -> SCROLL_DOWN
                norm == "BACK" -> NAVIGATE_BACK
                norm in setOf("MENU", "MORE_OPTIONS") -> OPEN_MENU
                norm in setOf("DONE", "FINISHED", "SUCCESS") -> COMPLETE
                else -> COMPLETE
            }
        }
    }
}

@Serializable
data class VisualScreenDecision(
    val currentApp: String = "",
    val currentSection: String = "",
    val screenSummary: String = "",
    val ocrExtractedTexts: List<String> = emptyList(),
    val goalAlreadySatisfied: Boolean = false,
    val recommendedAction: String = "COMPLETE",
    val targetLabel: String = "",
    val targetIndex: Int = -1,
    val xPercent: Float = -1f,
    val yPercent: Float = -1f,
    val inputText: String = "",
    val submitAfterTyping: Boolean = false,
    val isTargetAd: Boolean = false,
    val requiresUserConfirmation: Boolean = false,
    val confirmationReason: String = "",
    val missingUserInfoQuestion: String = "",
    val expectedVerificationHint: String = "",
    val confidence: Float = 0.0f,
    val reasoning: String = ""
) {
    fun actionType(): ScreenNextActionType = ScreenNextActionType.parse(recommendedAction)
}

object VisualScreenDecisionParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val SENSITIVE_TARGET_WORDS = listOf(
        "publish", "post", "send", "reply", "delete", "remove", "pay", "purchase",
        "buy", "checkout", "transfer", "confirm", "uninstall", "reset", "save"
    )

    private val SAFE_NAVIGATION_LABELS = setOf(
        "posts", "all posts", "featured posts", "saved", "saved items", "post details",
        "send feedback", "manage posts", "post settings", "replies"
    )

    internal fun isSensitiveUiTarget(label: String): Boolean {
        val clean = label.trim().lowercase()
        if (clean.isEmpty() || clean in SAFE_NAVIGATION_LABELS) return false
        return SENSITIVE_TARGET_WORDS.any { kw ->
            Regex("""\b${Regex.escape(kw)}\b""").containsMatchIn(clean)
        }
    }

    fun parseAndValidate(
        rawResponse: String,
        userGoal: String,
        snapshot: ScreenSnapshot?
    ): Result<VisualScreenDecision> {
        val cleaned = extractJsonObject(rawResponse)
            ?: return Result.failure(IllegalArgumentException("No valid JSON object found in visual decision."))

        val parsed = runCatching {
            json.decodeFromString<VisualScreenDecision>(cleaned)
        }.getOrElse { err ->
            return Result.failure(err)
        }

        val action = parsed.actionType()
        val matchedElement = snapshot?.structuredElements?.firstOrNull { el ->
            (parsed.targetIndex >= 0 && el.index == parsed.targetIndex) ||
                (parsed.targetLabel.isNotBlank() && el.label.equals(parsed.targetLabel, ignoreCase = true))
        }

        val goalAllowsAds = userGoal.lowercase().let { g ->
            "ad " in g || "ads" in g || "sponsored" in g || "advertisement" in g || "বিজ্ঞাপন" in g
        }
        val detectedAd = parsed.isTargetAd ||
            matchedElement?.isSponsoredOrAd == true ||
            ScreenContextAnalyzer.isSponsoredOrAdSignal(parsed.targetLabel)

        val safeDecision = if (detectedAd && !goalAllowsAds && action in setOf(ScreenNextActionType.CLICK_ELEMENT, ScreenNextActionType.TAP_COORDINATES)) {
            parsed.copy(
                recommendedAction = if (snapshot?.hasScrollableContent == true) {
                    ScreenNextActionType.SCROLL_DOWN.name
                } else {
                    ScreenNextActionType.STOP_BLOCKED.name
                },
                isTargetAd = true,
                targetLabel = "",
                reasoning = "Avoided sponsored/ad item ('${parsed.targetLabel.ifBlank { "Ad" }}'); scrolling for organic content."
            )
        } else {
            val resolvedX = if (parsed.xPercent in 0f..100f) parsed.xPercent else matchedElement?.centerXPercent ?: -1f
            val resolvedY = if (parsed.yPercent in 0f..100f) parsed.yPercent else matchedElement?.centerYPercent ?: -1f
            val sensitiveHit = (action in setOf(ScreenNextActionType.CLICK_ELEMENT, ScreenNextActionType.TAP_COORDINATES, ScreenNextActionType.TYPE_TEXT)) &&
                (isSensitiveUiTarget(parsed.targetLabel) ||
                    (parsed.submitAfterTyping && isSensitiveUiTarget(userGoal)))
            parsed.copy(
                recommendedAction = action.name,
                xPercent = resolvedX,
                yPercent = resolvedY,
                requiresUserConfirmation = parsed.requiresUserConfirmation || (sensitiveHit && !userGoal.lowercase().contains("confirm")),
                confirmationReason = parsed.confirmationReason.ifBlank {
                    if (sensitiveHit) "Sensitive action on '${parsed.targetLabel.ifBlank { "screen" }}'" else ""
                },
                confidence = parsed.confidence.coerceIn(0f, 1f)
            )
        }
        return Result.success(safeDecision)
    }

    private fun extractJsonObject(raw: String): String? {
        val stripped = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val firstBrace = stripped.indexOf('{')
        val lastBrace = stripped.lastIndexOf('}')
        if (firstBrace < 0 || lastBrace <= firstBrace) return null
        return stripped.substring(firstBrace, lastBrace + 1)
    }
}

/**
 * Deterministic on-device semantic UI fallback analyzer when Vision LLM calls are offline or unavailable.
 */
object VisualScreenHeuristicAnalyzer {
    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "this", "that", "from", "into", "please", "myra",
        "screen", "open", "find", "click", "tap", "press", "select", "scroll", "down",
        "app", "button", "page", "on", "to", "in", "of", "a", "an", "my"
    )

    fun analyze(
        snapshot: ScreenSnapshot?,
        userGoal: String,
        actionHistory: List<String> = emptyList()
    ): VisualScreenDecision {
        if (snapshot == null) {
            return VisualScreenDecision(
                recommendedAction = ScreenNextActionType.STOP_BLOCKED.name,
                reasoning = "No readable screen snapshot or OCR text is available."
            )
        }

        // Security wall / login / CAPTCHA check first
        val socialNodes = snapshot.visibleTexts.map { SocialUiNode(text = it, isVisible = true) }
        val checkpoint = SocialAccessibilityAnalyzer.detectSecurityCheckpoint(socialNodes)
        if (checkpoint.blocked) {
            return VisualScreenDecision(
                currentApp = snapshot.appLabel,
                currentSection = snapshot.inferredSection,
                screenSummary = snapshot.visibleTexts.take(5).joinToString(" | "),
                recommendedAction = ScreenNextActionType.STOP_BLOCKED.name,
                reasoning = checkpoint.message,
                confidence = 0.95f
            )
        }

        if (SocialAccessibilityAnalyzer.isFacebookLoadingScreen(socialNodes)) {
            return VisualScreenDecision(
                currentApp = snapshot.appLabel,
                currentSection = snapshot.inferredSection,
                screenSummary = "Screen content is still loading.",
                recommendedAction = ScreenNextActionType.WAIT_FOR_CONTENT.name,
                reasoning = "Detected dynamic loading indicator; waiting before acting.",
                confidence = 0.8f
            )
        }

        val lowerGoal = userGoal.trim().lowercase()
        val organicElements = snapshot.structuredElements.filterNot { it.isSponsoredOrAd }
        val goalTokens = lowerGoal
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .distinct()

        // Explicit back / menu navigation intents
        if (lowerGoal in setOf("go back", "back", "previous screen")) {
            return VisualScreenDecision(
                currentApp = snapshot.appLabel,
                currentSection = snapshot.inferredSection,
                recommendedAction = ScreenNextActionType.NAVIGATE_BACK.name,
                reasoning = "User requested navigating back.",
                confidence = 0.9f
            )
        }
        if (("menu" in lowerGoal || "more options" in lowerGoal) && goalTokens.size <= 2) {
            val menuNode = organicElements.firstOrNull { el ->
                el.isClickable && el.label.lowercase().let {
                    it == "menu" || "more options" in it || "navigation" in it || "settings" in it
                }
            }
            if (menuNode != null) {
                return VisualScreenDecision(
                    currentApp = snapshot.appLabel,
                    currentSection = snapshot.inferredSection,
                    recommendedAction = ScreenNextActionType.OPEN_MENU.name,
                    targetLabel = menuNode.label,
                    targetIndex = menuNode.index,
                    xPercent = menuNode.centerXPercent,
                    yPercent = menuNode.centerYPercent,
                    confidence = 0.85f,
                    reasoning = "Located menu trigger '${menuNode.label}'."
                )
            }
        }

        // Read / summarize / OCR inspection goals are satisfied as soon as screen + OCR text is captured
        if (lowerGoal.startsWith("read ") || "what is on" in lowerGoal || "what's on" in lowerGoal || "summarize screen" in lowerGoal) {
            val combinedLines = (snapshot.visibleTexts + snapshot.ocrTexts).distinct().take(10)
            return VisualScreenDecision(
                currentApp = snapshot.appLabel,
                currentSection = snapshot.inferredSection,
                screenSummary = combinedLines.joinToString("; "),
                ocrExtractedTexts = snapshot.ocrTexts,
                goalAlreadySatisfied = combinedLines.isNotEmpty(),
                recommendedAction = ScreenNextActionType.COMPLETE.name,
                confidence = 0.85f,
                reasoning = "Captured readable text from ${snapshot.appLabel}."
            )
        }

        // Search / text input pattern: e.g., "type hello" / "search lofi music"
        val quotedText = Regex("""["']([^"']{1,120})["']""").find(userGoal)?.groupValues?.getOrNull(1)
        val wantsTyping = lowerGoal.startsWith("type ") || lowerGoal.startsWith("write ") || lowerGoal.startsWith("enter ")
        val editableNode = organicElements.firstOrNull { it.isEditable }
        if (wantsTyping && editableNode != null && !quotedText.isNullOrBlank()) {
            return VisualScreenDecision(
                currentApp = snapshot.appLabel,
                currentSection = snapshot.inferredSection,
                recommendedAction = ScreenNextActionType.TYPE_TEXT.name,
                targetLabel = editableNode.label,
                targetIndex = editableNode.index,
                xPercent = editableNode.centerXPercent,
                yPercent = editableNode.centerYPercent,
                inputText = quotedText,
                submitAfterTyping = "send" in lowerGoal || "submit" in lowerGoal || "search" in lowerGoal,
                expectedVerificationHint = quotedText.take(20),
                confidence = 0.82f,
                reasoning = "Found editable input '${editableNode.label}' for text entry."
            )
        }

        // Match best organic interactive element against goal tokens
        val appNameLower = snapshot.appLabel.lowercase()
        val effectiveTokens = goalTokens.filterNot { it == appNameLower }.ifEmpty { goalTokens }
        val scoredNodes = organicElements
            .filter { it.isClickable || it.isEditable || it.role == "VisualOCR" }
            .map { el ->
                val labelLower = el.label.lowercase().trim()
                val hits = effectiveTokens.count { tok -> labelLower.contains(tok) }
                val exactPhraseBonus = if (effectiveTokens.isNotEmpty() && labelLower == effectiveTokens.joinToString(" ")) 2.0 else 0.0
                val exactControlTokenBonus = if (effectiveTokens.any { labelLower == it }) 0.85 else 0.0
                val baseScore = if (effectiveTokens.isEmpty()) 0.0 else hits.toDouble() / effectiveTokens.size.toDouble()
                el to (baseScore + exactPhraseBonus + exactControlTokenBonus)
            }
            .sortedByDescending { it.second }

        val bestMatch = scoredNodes.firstOrNull()
        if (bestMatch != null && bestMatch.second >= 0.45) {
            val target = bestMatch.first
            val sensitive = VisualScreenDecisionParser.isSensitiveUiTarget(target.label)
            return VisualScreenDecision(
                currentApp = snapshot.appLabel,
                currentSection = snapshot.inferredSection,
                screenSummary = snapshot.visibleTexts.take(4).joinToString(" | "),
                ocrExtractedTexts = snapshot.ocrTexts,
                recommendedAction = if (target.role == "VisualOCR" && target.centerXPercent >= 0f) {
                    ScreenNextActionType.TAP_COORDINATES.name
                } else {
                    ScreenNextActionType.CLICK_ELEMENT.name
                },
                targetLabel = target.label,
                targetIndex = target.index,
                xPercent = target.centerXPercent,
                yPercent = target.centerYPercent,
                requiresUserConfirmation = sensitive,
                confirmationReason = if (sensitive) "Confirm sensitive tap on '${target.label}'" else "",
                confidence = (0.55f + (bestMatch.second * 0.35f).toFloat()).coerceIn(0f, 0.96f),
                reasoning = "Matched organic control '${target.label}' for goal tokens."
            )
        }

        // Scroll dynamically if target wasn't visible yet and screen is scrollable
        val scrollActionsCount = actionHistory.count { it.startsWith("SCROLL_DOWN") }
        if (snapshot.hasScrollableContent && scrollActionsCount < 5) {
            return VisualScreenDecision(
                currentApp = snapshot.appLabel,
                currentSection = snapshot.inferredSection,
                screenSummary = snapshot.visibleTexts.take(4).joinToString(" | "),
                recommendedAction = ScreenNextActionType.SCROLL_DOWN.name,
                confidence = 0.72f,
                reasoning = if (snapshot.sponsoredCount > 0) {
                    "Visible items did not match or were sponsored; scrolling down for target content."
                } else {
                    "Target control is not currently visible; scrolling down to locate it."
                }
            )
        }

        return VisualScreenDecision(
            currentApp = snapshot.appLabel,
            currentSection = snapshot.inferredSection,
            screenSummary = snapshot.visibleTexts.take(6).joinToString(" | "),
            ocrExtractedTexts = snapshot.ocrTexts,
            recommendedAction = ScreenNextActionType.STOP_BLOCKED.name,
            confidence = 0.4f,
            reasoning = "Could not locate '$userGoal' on ${snapshot.appLabel} within visible or scrolled view."
        )
    }
}

class AutonomousScreenLoopExecutor(
    private val maxSteps: Int = 7,
    private val maxScrollsWithoutProgress: Int = 2,
    private val stepDelayMs: Long = 260L
) {
    data class LoopExecutionReport(
        val success: Boolean,
        val verifiedState: String,
        val stepsTaken: Int,
        val actionHistory: List<String>,
        val finalDecision: VisualScreenDecision?,
        val requiresUserAction: Boolean = false,
        val missingPermission: String? = null,
        val message: String
    )

    suspend fun run(
        userGoal: String,
        observeScreen: suspend (step: Int) -> ScreenAnalysisResult,
        decideNextAction: suspend (analysis: ScreenAnalysisResult, goal: String, history: List<String>) -> VisualScreenDecision,
        confirmSensitiveAction: suspend (reason: String, decision: VisualScreenDecision) -> Boolean,
        executeDecision: suspend (decision: VisualScreenDecision, snapshot: ScreenSnapshot?) -> DeviceActionResult
    ): LoopExecutionReport {
        val cleanGoal = userGoal.trim()
        if (cleanGoal.isEmpty()) {
            return LoopExecutionReport(
                success = false,
                verifiedState = "missing_goal",
                stepsTaken = 0,
                actionHistory = emptyList(),
                finalDecision = null,
                requiresUserAction = true,
                message = "Please tell me what you want me to do on the screen."
            )
        }

        val actionHistory = mutableListOf<String>()
        val seenActionFingerprints = HashSet<String>()
        var previousFingerprint = ""
        var scrollsWithoutChange = 0
        var waitAttempts = 0
        var lastDecision: VisualScreenDecision? = null

        for (step in 1..maxSteps) {
            val observation = observeScreen(step)
            if (!observation.actionResult.success && observation.snapshot == null) {
                return LoopExecutionReport(
                    success = false,
                    verifiedState = observation.actionResult.verifiedState,
                    stepsTaken = step - 1,
                    actionHistory = actionHistory,
                    finalDecision = lastDecision,
                    requiresUserAction = observation.actionResult.requiresUserAction,
                    missingPermission = observation.actionResult.missingPermission,
                    message = observation.actionResult.message
                )
            }

            val currentSnapshot = observation.snapshot
            val currentFingerprint = currentSnapshot?.layoutFingerprint.orEmpty()
            val decision = decideNextAction(observation, cleanGoal, actionHistory)
            lastDecision = decision

            if (decision.goalAlreadySatisfied || decision.actionType() == ScreenNextActionType.COMPLETE) {
                val summary = decision.screenSummary.ifBlank { decision.reasoning }.ifBlank {
                    "Completed task on ${currentSnapshot?.appLabel ?: "screen"}."
                }
                return LoopExecutionReport(
                    success = true,
                    verifiedState = "autonomous_goal_completed",
                    stepsTaken = step,
                    actionHistory = actionHistory,
                    finalDecision = decision,
                    message = summary
                )
            }

            when (val action = decision.actionType()) {
                ScreenNextActionType.WAIT_FOR_CONTENT -> {
                    waitAttempts++
                    actionHistory += "WAIT_FOR_CONTENT($waitAttempts)"
                    if (waitAttempts > 3) {
                        return LoopExecutionReport(
                            success = false,
                            verifiedState = "content_load_timeout",
                            stepsTaken = step,
                            actionHistory = actionHistory,
                            finalDecision = decision,
                            message = "Timed out waiting for dynamic content to load on ${currentSnapshot?.appLabel ?: "screen"}."
                        )
                    }
                    if (stepDelayMs > 0L) delay(maxOf(stepDelayMs, 650L))
                    continue
                }
                ScreenNextActionType.ASK_USER_INFO -> {
                    return LoopExecutionReport(
                        success = false,
                        verifiedState = "missing_user_info",
                        stepsTaken = step,
                        actionHistory = actionHistory,
                        finalDecision = decision,
                        requiresUserAction = true,
                        message = decision.missingUserInfoQuestion.ifBlank { decision.reasoning }
                    )
                }
                ScreenNextActionType.STOP_BLOCKED -> {
                    return LoopExecutionReport(
                        success = false,
                        verifiedState = "screen_action_blocked",
                        stepsTaken = step,
                        actionHistory = actionHistory,
                        finalDecision = decision,
                        requiresUserAction = true,
                        message = decision.reasoning.ifBlank { "Stopped safely because the requested target could not be verified on screen." }
                    )
                }
                ScreenNextActionType.ASK_CONFIRMATION -> {
                    val approved = confirmSensitiveAction(
                        decision.confirmationReason.ifBlank { "Confirm action '${decision.targetLabel}'" },
                        decision
                    )
                    if (!approved) {
                        return LoopExecutionReport(
                            success = false,
                            verifiedState = "denied_by_user",
                            stepsTaken = step,
                            actionHistory = actionHistory,
                            finalDecision = decision,
                            requiresUserAction = true,
                            message = "Cancelled by user before performing '${decision.targetLabel.ifBlank { "screen action" }}'."
                        )
                    }
                    if (decision.targetLabel.isBlank() && decision.xPercent < 0f) {
                        return LoopExecutionReport(
                            success = true,
                            verifiedState = "confirmed_ready",
                            stepsTaken = step,
                            actionHistory = actionHistory,
                            finalDecision = decision,
                            message = "Confirmed: ready to proceed."
                        )
                    }
                }
                else -> Unit
            }

            val actionKey = "$currentFingerprint|${decision.actionType().name}|${decision.targetLabel.lowercase()}|${decision.inputText}"
            var effectiveDecision = decision
            if (!seenActionFingerprints.add(actionKey)) {
                if (currentSnapshot?.hasScrollableContent == true && scrollsWithoutChange < maxScrollsWithoutProgress) {
                    effectiveDecision = VisualScreenDecision(
                        currentApp = decision.currentApp,
                        currentSection = decision.currentSection,
                        recommendedAction = ScreenNextActionType.SCROLL_DOWN.name,
                        reasoning = "Avoiding duplicate action; scrolling to reach next screen region."
                    )
                } else {
                    return LoopExecutionReport(
                        success = false,
                        verifiedState = "duplicate_action_prevented",
                        stepsTaken = step,
                        actionHistory = actionHistory,
                        finalDecision = decision,
                        requiresUserAction = true,
                        message = "Stopped to avoid repeating the same screen action without UI progress."
                    )
                }
            }

            if (effectiveDecision.requiresUserConfirmation) {
                val approved = confirmSensitiveAction(
                    effectiveDecision.confirmationReason.ifBlank {
                        "Confirm ${effectiveDecision.actionType().name} on '${effectiveDecision.targetLabel.ifBlank { currentSnapshot?.appLabel ?: "screen" }}'"
                    },
                    effectiveDecision
                )
                if (!approved) {
                    return LoopExecutionReport(
                        success = false,
                        verifiedState = "denied_by_user",
                        stepsTaken = step,
                        actionHistory = actionHistory,
                        finalDecision = effectiveDecision,
                        requiresUserAction = true,
                        message = "Action cancelled per your confirmation choice."
                    )
                }
            }

            val execResult = executeDecision(effectiveDecision, currentSnapshot)
            actionHistory += "${effectiveDecision.actionType().name}(${effectiveDecision.targetLabel.ifBlank { effectiveDecision.inputText }})"

            if (!execResult.success) {
                if (effectiveDecision.actionType() == ScreenNextActionType.CLICK_ELEMENT &&
                    currentSnapshot?.hasScrollableContent == true &&
                    scrollsWithoutChange < maxScrollsWithoutProgress
                ) {
                    val scrollDecision = VisualScreenDecision(
                        recommendedAction = ScreenNextActionType.SCROLL_DOWN.name,
                        reasoning = "Recovering after failed click by scrolling."
                    )
                    executeDecision(scrollDecision, currentSnapshot)
                    actionHistory += "SCROLL_DOWN(recovery)"
                    scrollsWithoutChange++
                    previousFingerprint = currentFingerprint
                    if (stepDelayMs > 0L) delay(maxOf(stepDelayMs, 450L))
                    continue
                }
                return LoopExecutionReport(
                    success = false,
                    verifiedState = execResult.verifiedState,
                    stepsTaken = step,
                    actionHistory = actionHistory,
                    finalDecision = effectiveDecision,
                    requiresUserAction = execResult.requiresUserAction,
                    missingPermission = execResult.missingPermission,
                    message = execResult.message
                )
            }

            val isScrollAction = effectiveDecision.actionType() in setOf(
                ScreenNextActionType.SCROLL_DOWN,
                ScreenNextActionType.SCROLL_UP,
                ScreenNextActionType.SCROLL_LEFT,
                ScreenNextActionType.SCROLL_RIGHT
            )
            if (stepDelayMs > 0L) {
                delay(if (isScrollAction) maxOf(stepDelayMs, 480L) else stepDelayMs)
            }

            // Wait & verify state change
            val postObs = observeScreen(step)
            val postFp = postObs.snapshot?.layoutFingerprint.orEmpty()
            val expectedHint = effectiveDecision.expectedVerificationHint.trim().lowercase()
            val hintFound = expectedHint.isNotEmpty() && (
                postObs.snapshot?.visibleTexts?.any { it.lowercase().contains(expectedHint) } == true ||
                    postObs.snapshot?.ocrTexts?.any { it.lowercase().contains(expectedHint) } == true
                )

            if (isScrollAction) {
                if (postFp.isNotEmpty() && postFp == currentFingerprint) {
                    scrollsWithoutChange++
                    if (scrollsWithoutChange >= maxScrollsWithoutProgress) {
                        return LoopExecutionReport(
                            success = false,
                            verifiedState = "end_of_scrollable_content",
                            stepsTaken = step,
                            actionHistory = actionHistory,
                            finalDecision = effectiveDecision,
                            message = "Reached end of scrollable content on ${postObs.snapshot?.appLabel ?: "screen"} without locating target."
                        )
                    }
                } else {
                    scrollsWithoutChange = 0
                }
            } else {
                waitAttempts = 0
                val transitioned = (postFp.isNotEmpty() && postFp != currentFingerprint) ||
                    hintFound ||
                    execResult.verifiedState.startsWith("ui_verified") ||
                    execResult.verifiedState.startsWith("ui_transitioned")
                val lowerGoal = cleanGoal.lowercase()
                val looksMultiStep = listOf(" and ", " then ", ",", "reply", "after ", "before ")
                    .any { it in lowerGoal } ||
                    (listOf("find ", "search ").any { it in lowerGoal } &&
                        listOf("comment", "reply", "open ", "click ", "tap ", "play ", "share ", "write ", "type ").any { it in lowerGoal })
                val singleTargetGoal = !looksMultiStep &&
                    listOf("open ", "click ", "tap ", "select ", "press ").any { lowerGoal.startsWith(it) }
                if (hintFound || (effectiveDecision.actionType() == ScreenNextActionType.CLICK_ELEMENT && transitioned && expectedHint.isBlank() && singleTargetGoal)) {
                    return LoopExecutionReport(
                        success = true,
                        verifiedState = execResult.verifiedState,
                        stepsTaken = step,
                        actionHistory = actionHistory,
                        finalDecision = effectiveDecision,
                        message = execResult.message
                    )
                }
            }
            previousFingerprint = postFp
        }

        return LoopExecutionReport(
            success = false,
            verifiedState = "max_steps_reached",
            stepsTaken = maxSteps,
            actionHistory = actionHistory,
            finalDecision = lastDecision,
            requiresUserAction = true,
            message = if (actionHistory.isNotEmpty()) {
                "Reached the $maxSteps-step limit without verifying task completion. Executed: ${actionHistory.joinToString(" -> ")}."
            } else {
                "Could not complete the screen task within $maxSteps steps."
            }
        )
    }
}

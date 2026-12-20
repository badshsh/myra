/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.brain

import com.example.domain.model.AppSettings
import com.example.gemini.VoiceToolRegistry
import com.example.voice.commands.VoiceToolExecutionReport
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionResponsePart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Internal orchestration and 6-level universal fallback helper embedded inside [GeminiBrainEngine].
 * Coordinates multi-tool sequential/parallel execution, self-replanning with partial progress
 * preservation, and universal Screen Intelligence fallback without duplicating MYRA's Brain.
 */
internal class BrainToolOrchestrator(
    private val dynamicToolRegistry: DynamicToolRegistry,
    private val voiceToolExecutor: VoiceToolExecutor
) {

    fun isParallelSafeTool(toolName: String): Boolean = toolName in PARALLEL_SAFE_TOOLS

    fun isSuccessReport(report: VoiceToolExecutionReport): Boolean =
        report.responsePart.response.optBool("success") ?: true

    fun extractMessage(report: VoiceToolExecutionReport): String =
        report.responsePart.response.optStr("message")
            ?.takeIf { it.isNotBlank() }
            ?: report.summaryNote

    fun annotateReportWithFallback(
        originalCall: FunctionCallPart,
        executedReport: VoiceToolExecutionReport,
        level: FallbackLevel,
        executedToolName: String,
        repaired: Boolean = level != FallbackLevel.LEVEL_1_PRIMARY
    ): VoiceToolExecutionReport {
        val prevObj = executedReport.responsePart.response
        val enriched = buildJsonObject {
            prevObj.forEach { (k, v) -> put(k, v) }
            put("fallbackLevel", level.levelNumber)
            put("fallbackLabel", level.label)
            put("executedTool", executedToolName)
            put("repairedViaFallback", repaired)
        }
        return executedReport.copy(
            responsePart = FunctionResponsePart(originalCall.name, enriched, originalCall.id),
            summaryNote = if (repaired) {
                "[${level.label}: $executedToolName] ${executedReport.summaryNote}"
            } else {
                executedReport.summaryNote
            }
        )
    }

    /**
     * Executes Levels 2 -> 6 of MYRA's Universal Tool Fallback Ladder when Level 1 fails
     * or the requested tool does not exist / is disabled.
     * Caller MUST guarantee user confirmation denials (`DENIED_BY_USER`) never enter this path.
     */
    suspend fun executeUniversalFallbackLadder(
        originalCall: FunctionCallPart,
        primaryError: String,
        primaryMissingPermission: String?,
        settings: AppSettings,
        intentSummary: String,
        promptUserConfirmation: Boolean,
        confirmSensitiveAction: suspend (toolName: String, argsSummary: String) -> Boolean,
        onStageUpdate: (BrainPipelineStage, String, FallbackLevel) -> Unit
    ): Pair<FallbackLevel, VoiceToolExecutionReport> {
        val toolName = originalCall.name
        val attemptedNotes = mutableListOf<String>()
        if (primaryError.isNotBlank()) {
            attemptedNotes += "L1($toolName): $primaryError"
        }

        // If primary failed specifically due to an Android runtime permission (e.g. READ_CONTACTS),
        // preserve that missing permission unless a safe non-blocked alternative succeeds.
        val alternatives = dynamicToolRegistry.findAlternativeTools(
            failedToolId = toolName,
            intentSummary = intentSummary,
            args = originalCall.args
        )

        // LEVEL 2: Discover and run an alternative compatible existing tool
        onStageUpdate(
            BrainPipelineStage.DISCOVERING_TOOLS,
            "Searching compatible alternative for $toolName...",
            FallbackLevel.LEVEL_2_ALTERNATIVE_TOOL
        )
        val level2Candidates = buildLevel2AlternativeCalls(originalCall, intentSummary, alternatives)
        for (altCall in level2Candidates) {
            if (!canRunAlternativeSafely(altCall.name, settings, promptUserConfirmation, confirmSensitiveAction, altCall.args)) {
                attemptedNotes += "L2(${altCall.name}): skipped (awaiting/declined confirmation)"
                continue
            }
            val report = executeSingleBuiltInOrDynamic(altCall)
            if (isSuccessReport(report)) {
                return FallbackLevel.LEVEL_2_ALTERNATIVE_TOOL to annotateReportWithFallback(
                    originalCall = originalCall,
                    executedReport = report,
                    level = FallbackLevel.LEVEL_2_ALTERNATIVE_TOOL,
                    executedToolName = altCall.name
                )
            }
            attemptedNotes += "L2(${altCall.name}): ${extractMessage(report)}"
        }

        // LEVEL 3: Combine multiple compatible tools in sequence
        onStageUpdate(
            BrainPipelineStage.ERROR_RECOVERING,
            "Combining compatible tools for $toolName...",
            FallbackLevel.LEVEL_3_MULTI_TOOL_COMPOSITION
        )
        val level3Result = tryLevel3MultiToolComposition(
            originalCall = originalCall,
            intentSummary = intentSummary,
            settings = settings,
            promptUserConfirmation = promptUserConfirmation,
            confirmSensitiveAction = confirmSensitiveAction
        )
        if (level3Result != null) {
            if (isSuccessReport(level3Result.second)) {
                return FallbackLevel.LEVEL_3_MULTI_TOOL_COMPOSITION to annotateReportWithFallback(
                    originalCall = originalCall,
                    executedReport = level3Result.second,
                    level = FallbackLevel.LEVEL_3_MULTI_TOOL_COMPOSITION,
                    executedToolName = level3Result.first
                )
            }
            attemptedNotes += "L3(${level3Result.first}): ${extractMessage(level3Result.second)}"
        }

        // LEVEL 4: Existing Android OS integrations (System Settings panels, intents)
        onStageUpdate(
            BrainPipelineStage.ERROR_RECOVERING,
            "Checking Android system integrations...",
            FallbackLevel.LEVEL_4_ANDROID_INTEGRATION
        )
        val level4Call = buildLevel4AndroidIntegrationCall(originalCall, intentSummary, primaryError)
        if (level4Call != null) {
            val report = executeSingleBuiltInOrDynamic(level4Call)
            if (isSuccessReport(report)) {
                return FallbackLevel.LEVEL_4_ANDROID_INTEGRATION to annotateReportWithFallback(
                    originalCall = originalCall,
                    executedReport = report,
                    level = FallbackLevel.LEVEL_4_ANDROID_INTEGRATION,
                    executedToolName = level4Call.name
                )
            }
            attemptedNotes += "L4(${level4Call.name}): ${extractMessage(report)}"
        }

        // LEVEL 5: Existing Screen Intelligence + Accessibility + Touch Control
        val uiTarget = extractUiTargetHint(originalCall, intentSummary)
        if (uiTarget != null) {
            onStageUpdate(
                BrainPipelineStage.EXECUTING_TOOLS,
                "Inspecting screen UI for '$uiTarget'...",
                FallbackLevel.LEVEL_5_SCREEN_INTELLIGENCE
            )
            val level5Report = tryLevel5ScreenIntelligence(
                originalCall = originalCall,
                uiTarget = uiTarget,
                intentSummary = intentSummary,
                settings = settings,
                promptUserConfirmation = promptUserConfirmation,
                confirmSensitiveAction = confirmSensitiveAction
            )
            if (level5Report != null) {
                if (isSuccessReport(level5Report)) {
                    return FallbackLevel.LEVEL_5_SCREEN_INTELLIGENCE to annotateReportWithFallback(
                        originalCall = originalCall,
                        executedReport = level5Report,
                        level = FallbackLevel.LEVEL_5_SCREEN_INTELLIGENCE,
                        executedToolName = "analyze_screen+screen_interact"
                    )
                }
                attemptedNotes += "L5(screen_intelligence): ${extractMessage(level5Report)}"
            }
        }

        // LEVEL 6: Honest, clear explanation of limitation
        onStageUpdate(
            BrainPipelineStage.ANALYZING_RESULTS,
            "No safe automatic fallback available; reporting limitation",
            FallbackLevel.LEVEL_6_UNSUPPORTED
        )
        val explanation = buildLevel6LimitationMessage(
            toolName = toolName,
            primaryError = primaryError,
            attemptedNotes = attemptedNotes
        )
        val json = buildJsonObject {
            put("success", false)
            put("fallbackLevel", FallbackLevel.LEVEL_6_UNSUPPORTED.levelNumber)
            put("fallbackLabel", FallbackLevel.LEVEL_6_UNSUPPORTED.label)
            put("repairedViaFallback", false)
            if (!primaryMissingPermission.isNullOrBlank()) {
                put("missingPermission", primaryMissingPermission)
            }
            put("message", explanation)
        }
        return FallbackLevel.LEVEL_6_UNSUPPORTED to VoiceToolExecutionReport(
            responsePart = FunctionResponsePart(originalCall.name, json, originalCall.id),
            summaryNote = explanation,
            missingPermission = primaryMissingPermission
        )
    }

    /**
     * Executes a [MultiToolExecutionPlan] supporting:
     * - Sequential and parallel execution batches
     * - Intermediate result resolution (`{{stepId.field}}`)
     * - Partial progress preservation (completed verified steps never re-run)
     * - Self-replanning on step failure
     * - Optional final screen state verification
     */
    suspend fun executeMultiToolPlan(
        plan: MultiToolExecutionPlan,
        settings: AppSettings,
        promptUserConfirmation: Boolean,
        runToolWithBrain: suspend (
            call: FunctionCallPart,
            intentSummary: String,
            promptUserConfirmation: Boolean,
            enableFallback: Boolean
        ) -> VoiceToolExecutionReport,
        onStageUpdate: (BrainPipelineStage, String, FallbackLevel?, List<String>) -> Unit
    ): UniversalOrchestrationResult {
        val completedStepIds = LinkedHashSet<String>()
        val outcomesByStepId = LinkedHashMap<String, PlanStepOutcome>()
        val orderedOutcomes = mutableListOf<PlanStepOutcome>()
        var replanCount = 0
        var lastOutcome: PlanStepOutcome? = null

        var index = 0
        while (index < plan.steps.size) {
            val currentStep = plan.steps[index]

            // Skip already-verified completed steps to guarantee zero duplicate mutating actions
            if (currentStep.stepId in completedStepIds) {
                val prev = outcomesByStepId[currentStep.stepId]
                if (prev != null) {
                    orderedOutcomes += prev.copy(skippedDuplicate = true)
                }
                index++
                continue
            }

            // Group consecutive parallel steps when their dependencies are already satisfied
            if (currentStep.executionMode == StepExecutionMode.PARALLEL &&
                currentStep.dependsOnStepIds.all { it in completedStepIds }
            ) {
                val batch = mutableListOf(currentStep)
                var lookahead = index + 1
                while (lookahead < plan.steps.size) {
                    val candidate = plan.steps[lookahead]
                    val sameGroup = currentStep.parallelGroup == null ||
                        candidate.parallelGroup == currentStep.parallelGroup
                    if (candidate.executionMode == StepExecutionMode.PARALLEL &&
                        sameGroup &&
                        candidate.stepId !in completedStepIds &&
                        candidate.dependsOnStepIds.all { it in completedStepIds }
                    ) {
                        batch += candidate
                        lookahead++
                    } else {
                        break
                    }
                }

                onStageUpdate(
                    BrainPipelineStage.EXECUTING_TOOLS,
                    "Running ${batch.size} compatible tools in parallel...",
                    FallbackLevel.LEVEL_3_MULTI_TOOL_COMPOSITION,
                    completedStepIds.toList()
                )

                val batchResults = coroutineScope {
                    batch.map { step ->
                        async {
                            val resolvedArgs = resolveStepArgs(step.argsJsonStrings, outcomesByStepId, lastOutcome)
                            val call = FunctionCallPart(
                                name = step.toolName,
                                args = resolvedArgs,
                                id = "${plan.planId}_${step.stepId}"
                            )
                            val report = runToolWithBrain(
                                call,
                                plan.goalSummary,
                                promptUserConfirmation,
                                step.allowFallback
                            )
                            step to report
                        }
                    }.awaitAll()
                }

                var requiredFailureOutcome: Pair<OrchestratedToolStep, PlanStepOutcome>? = null
                for ((step, report) in batchResults) {
                    val outcome = toPlanOutcome(step, report, replanned = false)
                    outcomesByStepId[step.stepId] = outcome
                    orderedOutcomes += outcome
                    lastOutcome = outcome
                    if (outcome.success) {
                        completedStepIds += step.stepId
                    } else if (step.required && requiredFailureOutcome == null) {
                        requiredFailureOutcome = step to outcome
                    }
                }

                if (requiredFailureOutcome != null) {
                    val (failedStep, failedOutcome) = requiredFailureOutcome
                    if (!wasDeniedByUser(failedOutcome.summary)) {
                        val recovered = attemptStepReplan(
                            plan = plan,
                            failedStep = failedStep,
                            failedOutcome = failedOutcome,
                            outcomesByStepId = outcomesByStepId,
                            settings = settings,
                            promptUserConfirmation = promptUserConfirmation,
                            runToolWithBrain = runToolWithBrain,
                            onStageUpdate = onStageUpdate,
                            completedStepIds = completedStepIds
                        )
                        if (recovered != null) {
                            replanCount++
                            outcomesByStepId[failedStep.stepId] = recovered
                            orderedOutcomes += recovered
                            lastOutcome = recovered
                            if (recovered.success) {
                                completedStepIds += failedStep.stepId
                            } else {
                                return finalizePlanResult(
                                    plan = plan,
                                    overallSuccess = false,
                                    completedStepIds = completedStepIds.toList(),
                                    outcomes = orderedOutcomes,
                                    replanCount = replanCount,
                                    verifiedFinalState = null
                                )
                            }
                        } else {
                            return finalizePlanResult(
                                plan = plan,
                                overallSuccess = false,
                                completedStepIds = completedStepIds.toList(),
                                outcomes = orderedOutcomes,
                                replanCount = replanCount,
                                verifiedFinalState = null
                            )
                        }
                    } else {
                        return finalizePlanResult(
                            plan = plan,
                            overallSuccess = false,
                            completedStepIds = completedStepIds.toList(),
                            outcomes = orderedOutcomes,
                            replanCount = replanCount,
                            verifiedFinalState = null
                        )
                    }
                }

                index = lookahead
                continue
            }

            // Sequential step execution
            val resolvedArgs = resolveStepArgs(currentStep.argsJsonStrings, outcomesByStepId, lastOutcome)
            onStageUpdate(
                BrainPipelineStage.EXECUTING_TOOLS,
                "Step ${index + 1}/${plan.steps.size}: ${currentStep.toolName}",
                null,
                completedStepIds.toList()
            )
            val call = FunctionCallPart(
                name = currentStep.toolName,
                args = resolvedArgs,
                id = "${plan.planId}_${currentStep.stepId}"
            )
            val report = runToolWithBrain(
                call,
                plan.goalSummary,
                promptUserConfirmation,
                currentStep.allowFallback
            )
            var outcome = toPlanOutcome(currentStep, report, replanned = false)

            if (outcome.success) {
                completedStepIds += currentStep.stepId
                outcomesByStepId[currentStep.stepId] = outcome
                orderedOutcomes += outcome
                lastOutcome = outcome
                index++
                continue
            }

            if (currentStep.required && currentStep.allowFallback && !wasDeniedByUser(outcome.summary)) {
                val recovered = attemptStepReplan(
                    plan = plan,
                    failedStep = currentStep,
                    failedOutcome = outcome,
                    outcomesByStepId = outcomesByStepId,
                    settings = settings,
                    promptUserConfirmation = promptUserConfirmation,
                    runToolWithBrain = runToolWithBrain,
                    onStageUpdate = onStageUpdate,
                    completedStepIds = completedStepIds
                )
                if (recovered != null) {
                    replanCount++
                    orderedOutcomes += outcome
                    outcome = recovered
                    outcomesByStepId[currentStep.stepId] = recovered
                    orderedOutcomes += recovered
                    lastOutcome = recovered
                    if (recovered.success) {
                        completedStepIds += currentStep.stepId
                        index++
                        continue
                    }
                    if (currentStep.required) {
                        return finalizePlanResult(
                            plan = plan,
                            overallSuccess = false,
                            completedStepIds = completedStepIds.toList(),
                            outcomes = orderedOutcomes,
                            replanCount = replanCount,
                            verifiedFinalState = null
                        )
                    }
                    index++
                    continue
                }
            }

            outcomesByStepId[currentStep.stepId] = outcome
            orderedOutcomes += outcome
            lastOutcome = outcome
            if (currentStep.required) {
                return finalizePlanResult(
                    plan = plan,
                    overallSuccess = false,
                    completedStepIds = completedStepIds.toList(),
                    outcomes = orderedOutcomes,
                    replanCount = replanCount,
                    verifiedFinalState = null
                )
            }
            index++
        }

        // Optional final screen state verification
        val verifiedFinalState = if (plan.verifyFinalScreenState) {
            onStageUpdate(
                BrainPipelineStage.ANALYZING_RESULTS,
                "Verifying final screen state...",
                null,
                completedStepIds.toList()
            )
            val verifyReport = executeSingleBuiltInOrDynamic(
                FunctionCallPart(
                    name = "analyze_screen",
                    args = mapOf(
                        "focus" to JsonPrimitive("summary"),
                        "include_screenshot" to JsonPrimitive(false),
                        "open_settings_if_missing" to JsonPrimitive(false)
                    ),
                    id = "${plan.planId}_final_verify"
                )
            )
            if (isSuccessReport(verifyReport)) {
                verifyReport.responsePart.response.optStr("verifiedState")
                    ?: verifyReport.summaryNote
            } else {
                null
            }
        } else {
            null
        }

        return finalizePlanResult(
            plan = plan,
            overallSuccess = true,
            completedStepIds = completedStepIds.toList(),
            outcomes = orderedOutcomes,
            replanCount = replanCount,
            verifiedFinalState = verifiedFinalState
        )
    }

    private suspend fun attemptStepReplan(
        plan: MultiToolExecutionPlan,
        failedStep: OrchestratedToolStep,
        failedOutcome: PlanStepOutcome,
        outcomesByStepId: Map<String, PlanStepOutcome>,
        settings: AppSettings,
        promptUserConfirmation: Boolean,
        runToolWithBrain: suspend (FunctionCallPart, String, Boolean, Boolean) -> VoiceToolExecutionReport,
        onStageUpdate: (BrainPipelineStage, String, FallbackLevel?, List<String>) -> Unit,
        completedStepIds: Set<String>
    ): PlanStepOutcome? {
        onStageUpdate(
            BrainPipelineStage.ERROR_RECOVERING,
            "Replanning failed step '${failedStep.toolName}' while preserving ${completedStepIds.size} completed step(s)...",
            FallbackLevel.LEVEL_2_ALTERNATIVE_TOOL,
            completedStepIds.toList()
        )

        // If step carries an explicit UI target hint, try Screen Intelligence replan directly
        val hint = failedStep.uiTargetHint?.takeIf { it.isNotBlank() }
        if (hint != null) {
            val screenCall = if (!failedStep.uiInputText.isNullOrBlank()) {
                FunctionCallPart(
                    name = "screen_interact",
                    args = mapOf(
                        "action" to JsonPrimitive("type_text"),
                        "target_text" to JsonPrimitive(hint),
                        "input_text" to JsonPrimitive(failedStep.uiInputText),
                        "submit" to JsonPrimitive(failedStep.uiSubmit),
                        "verify_after" to JsonPrimitive(true)
                    ),
                    id = "${plan.planId}_${failedStep.stepId}_replan_ui"
                )
            } else {
                FunctionCallPart(
                    name = "screen_interact",
                    args = mapOf(
                        "action" to JsonPrimitive("click_element"),
                        "target_text" to JsonPrimitive(hint),
                        "verify_after" to JsonPrimitive(true)
                    ),
                    id = "${plan.planId}_${failedStep.stepId}_replan_ui"
                )
            }
            val uiReport = runToolWithBrain(screenCall, plan.goalSummary, promptUserConfirmation, false)
            if (isSuccessReport(uiReport)) {
                return toPlanOutcome(failedStep, uiReport, replanned = true).copy(
                    fallbackLevel = FallbackLevel.LEVEL_5_SCREEN_INTELLIGENCE
                )
            }
        }

        // Otherwise inspect alternatives discovered from registry
        val resolvedArgs = resolveStepArgs(failedStep.argsJsonStrings, outcomesByStepId, failedOutcome)
        val alternatives = dynamicToolRegistry.findAlternativeTools(
            failedToolId = failedStep.toolName,
            intentSummary = plan.goalSummary,
            args = resolvedArgs
        )
        val syntheticCalls = buildLevel2AlternativeCalls(
            FunctionCallPart(failedStep.toolName, resolvedArgs, "${plan.planId}_${failedStep.stepId}_alt"),
            plan.goalSummary,
            alternatives
        )
        for (alt in syntheticCalls) {
            val report = runToolWithBrain(alt, plan.goalSummary, promptUserConfirmation, false)
            if (isSuccessReport(report)) {
                return toPlanOutcome(failedStep, report, replanned = true).copy(
                    executedTool = alt.name,
                    fallbackLevel = FallbackLevel.LEVEL_2_ALTERNATIVE_TOOL
                )
            }
        }
        return null
    }

    private suspend fun executeSingleBuiltInOrDynamic(call: FunctionCallPart): VoiceToolExecutionReport {
        return try {
            if (VoiceToolRegistry.isBuiltInToolName(call.name)) {
                voiceToolExecutor.execute(call)
            } else {
                val dyn = dynamicToolRegistry.findDynamicTool(call.name)
                    ?: return simpleFailure(call, "Tool '${call.name}' is not available.")
                if (dyn.workflowSteps.isEmpty()) {
                    return simpleFailure(call, "Dynamic tool '${call.name}' has no executable workflow steps.")
                }
                val stepMsgs = mutableListOf<String>()
                var ok = true
                for ((i, s) in dyn.workflowSteps.withIndex()) {
                    if (!VoiceToolRegistry.isBuiltInToolName(s.toolName) || s.toolName == "propose_new_tool") {
                        ok = false
                        stepMsgs += "Blocked step ${s.toolName}"
                        break
                    }
                    val subArgs = s.argsTemplate.mapValues { (_, tmpl) ->
                        var v = tmpl
                        call.args.forEach { (k, argEl) ->
                            val raw = (argEl as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                                ?: argEl.toString()
                            v = v.replace("{{$k}}", raw)
                        }
                        parseSmartPrimitive(v)
                    }
                    val subReport = voiceToolExecutor.execute(
                        FunctionCallPart(s.toolName, subArgs, "${call.id ?: "dyn"}_sub_$i")
                    )
                    stepMsgs += subReport.summaryNote
                    if (!isSuccessReport(subReport)) {
                        ok = false
                        break
                    }
                }
                val msg = stepMsgs.joinToString(" | ")
                VoiceToolExecutionReport(
                    responsePart = FunctionResponsePart(
                        call.name,
                        buildJsonObject {
                            put("success", ok)
                            put("message", msg)
                        },
                        call.id
                    ),
                    summaryNote = msg
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            simpleFailure(call, e.localizedMessage ?: "Alternative tool execution failed.")
        }
    }

    private suspend fun canRunAlternativeSafely(
        altToolName: String,
        settings: AppSettings,
        promptUserConfirmation: Boolean,
        confirmSensitiveAction: suspend (String, String) -> Boolean,
        args: Map<String, JsonElement>
    ): Boolean {
        val desc = dynamicToolRegistry.getTool(altToolName) ?: return false
        if (!desc.isEnabled) return false
        if (promptUserConfirmation && settings.confirmSensitiveActions && dynamicToolRegistry.requiresSensitiveConfirmation(altToolName)) {
            val summary = args.entries.joinToString(", ") { "${it.key}=${it.value}" }.ifBlank { "{}" }
            return confirmSensitiveAction(altToolName, summary)
        }
        return true
    }

    private fun buildLevel2AlternativeCalls(
        call: FunctionCallPart,
        intentSummary: String,
        alternatives: List<DynamicToolDescriptor>
    ): List<FunctionCallPart> {
        val name = call.name
        val args = call.args
        val out = mutableListOf<FunctionCallPart>()
        val enabledIds = alternatives.filter { it.isEnabled }.map { it.toolId }.toSet()

        fun addIfEnabled(targetName: String, targetArgs: Map<String, JsonElement>) {
            if (targetName != name && (targetName in enabledIds || dynamicToolRegistry.getTool(targetName)?.isEnabled == true)) {
                out += FunctionCallPart(targetName, targetArgs, "${call.id ?: "fb"}_l2_${out.size}")
            }
        }

        when (name) {
            "control_wifi" -> {
                val en = args.optBool("enable") ?: true
                addIfEnabled("control_device_toggle", mapOf("feature" to JsonPrimitive("wifi"), "enable" to JsonPrimitive(en)))
            }
            "control_bluetooth" -> {
                val en = args.optBool("enable") ?: true
                addIfEnabled("control_device_toggle", mapOf("feature" to JsonPrimitive("bluetooth"), "enable" to JsonPrimitive(en)))
            }
            "control_flashlight" -> {
                val en = args.optBool("enabled") ?: true
                addIfEnabled("control_device_toggle", mapOf("feature" to JsonPrimitive("flashlight"), "enable" to JsonPrimitive(en)))
            }
            "set_device_volume" -> {
                val stream = args.optStr("stream") ?: "media"
                val pct = args.optInt("percent") ?: 50
                val action = when {
                    pct <= 0 -> "mute"
                    pct >= 55 -> "up"
                    else -> "down"
                }
                addIfEnabled("adjust_volume_step", mapOf("stream" to JsonPrimitive(stream), "action" to JsonPrimitive(action)))
            }
            "adjust_volume_step" -> {
                val stream = args.optStr("stream") ?: "media"
                val action = args.optStr("action")?.lowercase() ?: "up"
                val pct = when (action) {
                    "mute", "off" -> 0
                    "down", "lower", "quieter" -> 25
                    else -> 75
                }
                addIfEnabled("set_device_volume", mapOf("stream" to JsonPrimitive(stream), "percent" to JsonPrimitive(pct)))
            }
            "youtube_control" -> {
                val action = args.optStr("action")?.lowercase().orEmpty()
                val query = args.optStr("query").orEmpty()
                if (action in setOf("play_video", "search", "play_song") && query.isNotBlank()) {
                    addIfEnabled("agent_search_and_navigate", mapOf("mode" to JsonPrimitive("youtube_search"), "query" to JsonPrimitive(query)))
                }
                if (action in setOf("play", "pause", "play_pause", "next", "previous", "forward", "rewind")) {
                    addIfEnabled("control_media_playback", mapOf("action" to JsonPrimitive(action)))
                }
            }
            "control_media_playback" -> {
                val action = args.optStr("action")?.lowercase() ?: "play_pause"
                addIfEnabled("youtube_control", mapOf("action" to JsonPrimitive(action)))
            }
            "web_search" -> {
                val query = args.optStr("query").orEmpty()
                if (query.isNotBlank()) {
                    if (query.contains("news", ignoreCase = true) || query.contains("খবর")) {
                        addIfEnabled("get_latest_news", mapOf("topic" to JsonPrimitive(query)))
                    }
                    addIfEnabled("agent_search_and_navigate", mapOf("mode" to JsonPrimitive("web_search"), "query" to JsonPrimitive(query)))
                }
            }
            "get_latest_news" -> {
                val topic = args.optStr("topic")?.ifBlank { "latest news" } ?: "latest news"
                addIfEnabled("web_search", mapOf("query" to JsonPrimitive("$topic latest news")))
            }
            "diagnose_device_setting" -> {
                val area = args.optStr("setting_area")?.ifBlank { "general" } ?: "general"
                addIfEnabled("open_system_settings", mapOf("section" to JsonPrimitive(area)))
            }
            "set_screen_timeout" -> {
                addIfEnabled("open_system_settings", mapOf("section" to JsonPrimitive("display")))
            }
            "get_battery_health_details" -> {
                addIfEnabled("get_device_status", mapOf("aspect" to JsonPrimitive("battery")))
            }
            "check_app_permissions" -> {
                addIfEnabled("diagnose_device_setting", mapOf("setting_area" to JsonPrimitive("general")))
            }
            "get_installed_app_details" -> {
                val appQuery = args.optStr("app_name").orEmpty()
                if (appQuery.isNotBlank()) {
                    addIfEnabled("find_installed_apps", mapOf("query" to JsonPrimitive(appQuery)))
                    addIfEnabled("open_play_store_search", mapOf("query" to JsonPrimitive(appQuery)))
                }
            }
            "convert_currency_live" -> {
                val amount = args.optStr("amount") ?: "1"
                val from = args.optStr("from_currency") ?: "USD"
                val to = args.optStr("to_currency") ?: "BDT"
                addIfEnabled("web_search", mapOf("query" to JsonPrimitive("$amount $from to $to exchange rate")))
            }
            "check_website_status" -> {
                val rawUrl = args.optStr("url").orEmpty()
                if (rawUrl.isNotBlank()) {
                    addIfEnabled("web_search", mapOf("query" to JsonPrimitive(rawUrl)))
                }
            }
            "export_notes_and_tasks_summary" -> {
                addIfEnabled("get_daily_briefing", emptyMap())
            }
            "generate_whatsapp_direct_link" -> {
                val recipient = args.optStr("phone_or_name").orEmpty()
                val msg = args.optStr("message").orEmpty()
                if (recipient.isNotBlank()) {
                    addIfEnabled(
                        "agent_communicate",
                        buildMap {
                            put("action", JsonPrimitive("send_whatsapp"))
                            put("recipient", JsonPrimitive(recipient))
                            if (msg.isNotBlank()) put("message", JsonPrimitive(msg))
                        }
                    )
                }
            }
            "agent_communicate" -> {
                val act = args.optStr("action")?.lowercase().orEmpty()
                val recipient = args.optStr("recipient").orEmpty()
                val msg = args.optStr("message").orEmpty()
                if (act in setOf("send_whatsapp", "whatsapp") && recipient.isNotBlank()) {
                    addIfEnabled(
                        "generate_whatsapp_direct_link",
                        buildMap {
                            put("phone_or_name", JsonPrimitive(recipient))
                            if (msg.isNotBlank()) put("message", JsonPrimitive(msg))
                            put("open_link", JsonPrimitive(true))
                        }
                    )
                }
            }
            else -> {
                // Unknown/missing tool discovery fallback: map intent + tool name to discovered functional tool
                // (Settings panel is reserved for Level 4; Screen Intelligence is reserved for Level 5)
                if (!VoiceToolRegistry.isBuiltInToolName(name) && dynamicToolRegistry.findDynamicTool(name) == null) {
                    val excludedFromLevel2 = setOf(
                        "propose_new_tool",
                        "open_system_settings",
                        "analyze_screen",
                        "screen_interact"
                    )
                    val genericUiWords = setOf("screen", "button", "click", "tap", "press", "touch", "scroll", "page", "app")
                    val domainTokens = "${name.replace('_', ' ')} $intentSummary"
                        .lowercase()
                        .split(Regex("[^\\p{L}\\p{N}]+"))
                        .filter { it.length >= 3 && it !in genericUiWords }
                        .toSet()

                    val alt = alternatives.firstOrNull { candidate ->
                        candidate.isEnabled &&
                            candidate.toolId !in excludedFromLevel2 &&
                            candidate.capabilities.any { cap ->
                                val capLower = cap.lowercase()
                                domainTokens.any { tok -> capLower == tok || capLower.contains(tok) }
                            }
                    }
                    if (alt != null) {
                        val mappedArgs = mapArgsForDiscoveredTool(alt, call, intentSummary)
                        addIfEnabled(alt.toolId, mappedArgs)
                    }
                }
            }
        }
        return out
    }

    private suspend fun tryLevel3MultiToolComposition(
        originalCall: FunctionCallPart,
        intentSummary: String,
        settings: AppSettings,
        promptUserConfirmation: Boolean,
        confirmSensitiveAction: suspend (String, String) -> Boolean
    ): Pair<String, VoiceToolExecutionReport>? {
        when (originalCall.name) {
            "open_app" -> {
                val query = originalCall.args.optStr("app_name").orEmpty().trim()
                if (query.isBlank()) return null
                val searchReport = executeSingleBuiltInOrDynamic(
                    FunctionCallPart("find_installed_apps", mapOf("query" to JsonPrimitive(query)), "${originalCall.id}_l3_find")
                )
                val appsBlob = searchReport.responsePart.response.optStr("apps").orEmpty()
                val packageMatch = Regex("""\(([^()\s]+\.[^()\s]+)\)""").find(appsBlob)?.groupValues?.getOrNull(1)
                    ?: return null
                val openReport = executeSingleBuiltInOrDynamic(
                    FunctionCallPart("open_app", mapOf("app_name" to JsonPrimitive(packageMatch)), "${originalCall.id}_l3_open")
                )
                return "find_installed_apps+open_app" to openReport
            }
            "agent_communicate" -> {
                val recipient = originalCall.args.optStr("recipient").orEmpty().trim()
                if (recipient.isBlank() || recipient.all { it.isDigit() || it == '+' || it == ' ' }) return null
                val contactReport = executeSingleBuiltInOrDynamic(
                    FunctionCallPart("search_contacts", mapOf("query" to JsonPrimitive(recipient)), "${originalCall.id}_l3_contacts")
                )
                val contactsStr = contactReport.responsePart.response.optStr("contacts").orEmpty()
                val phoneMatch = Regex(""":\s*([+\d][\d\s\-()]{4,})\)""").find(contactsStr)?.groupValues?.getOrNull(1)?.trim()
                    ?: return null
                if (!canRunAlternativeSafely("agent_communicate", settings, promptUserConfirmation, confirmSensitiveAction, originalCall.args)) {
                    return null
                }
                val nextArgs = originalCall.args.toMutableMap().apply {
                    put("recipient", JsonPrimitive(phoneMatch))
                }
                val retryReport = executeSingleBuiltInOrDynamic(
                    FunctionCallPart("agent_communicate", nextArgs, "${originalCall.id}_l3_comm")
                )
                return "search_contacts+agent_communicate" to retryReport
            }
            else -> {
                // If an approved dynamic tool matches the intent, try composing it safely
                val discovered = dynamicToolRegistry.discoverToolsForCapability(
                    query = "${originalCall.name.replace('_', ' ')} $intentSummary",
                    includeDisabled = false,
                    maxResults = 4
                ).firstOrNull {
                    it.origin != ToolOrigin.BUILT_IN && it.toolId != originalCall.name && it.isEnabled
                } ?: return null

                if (!canRunAlternativeSafely(discovered.toolId, settings, promptUserConfirmation, confirmSensitiveAction, originalCall.args)) {
                    return null
                }
                val mappedArgs = mapArgsForDiscoveredTool(discovered, originalCall, intentSummary)
                val dynReport = executeSingleBuiltInOrDynamic(
                    FunctionCallPart(discovered.toolId, mappedArgs, "${originalCall.id}_l3_dyn")
                )
                return discovered.toolId to dynReport
            }
        }
    }

    private fun buildLevel4AndroidIntegrationCall(
        originalCall: FunctionCallPart,
        intentSummary: String,
        primaryError: String
    ): FunctionCallPart? {
        val errLower = primaryError.lowercase()
        if (originalCall.name == "save_contact" &&
            originalCall.args.optBool("allow_intent_fallback") != true &&
            ("write_contacts" in errLower || "write contacts" in errLower || "contacts permission" in errLower)
        ) {
            val withFallback = originalCall.args.toMutableMap().apply {
                put("allow_intent_fallback", JsonPrimitive(true))
                put("confirmed", JsonPrimitive(true))
            }
            return FunctionCallPart(
                name = "save_contact",
                args = withFallback,
                id = "${originalCall.id ?: "fb"}_l4_contact_form"
            )
        }
        if (originalCall.name == "open_system_settings") return null
        val lowerCombined = "${originalCall.name} $intentSummary $primaryError ${originalCall.args.values}".lowercase()
        val settingsSection = when {
            "wifi" in lowerCombined || "wi-fi" in lowerCombined -> "wifi"
            "bluetooth" in lowerCombined -> "bluetooth"
            "brightness" in lowerCombined || "display" in lowerCombined || "timeout" in lowerCombined -> "display"
            "dnd" in lowerCombined || "do_not_disturb" in lowerCombined || "silent" in lowerCombined -> "dnd"
            "volume" in lowerCombined || "sound" in lowerCombined -> "sound"
            "battery" in lowerCombined -> "battery"
            "accessibility" in lowerCombined -> "accessibility"
            "alarm" in lowerCombined -> "alarms"
            "location" in lowerCombined || "gps" in lowerCombined -> "location"
            "airplane" in lowerCombined -> "airplane_mode"
            "lock_device" == originalCall.name || "device_admin" in lowerCombined -> "device_admin"
            "permission" in lowerCombined || "app_details" in lowerCombined -> "permissions"
            else -> null
        } ?: return null

        return if (dynamicToolRegistry.getTool("open_system_settings")?.isEnabled == true) {
            FunctionCallPart(
                name = "open_system_settings",
                args = mapOf("section" to JsonPrimitive(settingsSection)),
                id = "${originalCall.id ?: "fb"}_l4_settings"
            )
        } else {
            null
        }
    }

    private suspend fun tryLevel5ScreenIntelligence(
        originalCall: FunctionCallPart,
        uiTarget: String,
        intentSummary: String,
        settings: AppSettings,
        promptUserConfirmation: Boolean,
        confirmSensitiveAction: suspend (String, String) -> Boolean
    ): VoiceToolExecutionReport? {
        if (dynamicToolRegistry.getTool("analyze_screen")?.isEnabled != true ||
            dynamicToolRegistry.getTool("screen_interact")?.isEnabled != true
        ) {
            return null
        }

        // Step 1: Inspect visible UI tree without popping settings dialog unexpectedly
        val inspectReport = executeSingleBuiltInOrDynamic(
            FunctionCallPart(
                name = "analyze_screen",
                args = mapOf(
                    "focus" to JsonPrimitive("interactive_elements"),
                    "question" to JsonPrimitive("Find control for '$uiTarget' ($intentSummary)"),
                    "include_screenshot" to JsonPrimitive(false),
                    "open_settings_if_missing" to JsonPrimitive(false)
                ),
                id = "${originalCall.id ?: "fb"}_l5_inspect"
            )
        )
        if (!isSuccessReport(inspectReport)) {
            return inspectReport
        }

        val screenContent = inspectReport.responsePart.response.optStr("screenContent").orEmpty()
        val inputText = originalCall.args.optStr("input_text")
            ?: originalCall.args.optStr("text")
            ?: originalCall.args.optStr("post_text")
            ?: originalCall.args.optStr("comment_text")
            ?: originalCall.args.optStr("query")

        // Require confirmation if original or UI interaction is sensitive
        if (promptUserConfirmation && settings.confirmSensitiveActions &&
            (dynamicToolRegistry.requiresSensitiveConfirmation(originalCall.name) ||
                uiTarget.containsAny("publish", "post", "send", "delete", "pay", "confirm", "purchase"))
        ) {
            val approved = confirmSensitiveAction(
                "screen_interact",
                "Screen UI interaction on '$uiTarget' (screen: ${screenContent.take(80)})"
            )
            if (!approved) {
                return simpleFailure(originalCall, "Screen Intelligence interaction on '$uiTarget' was cancelled by user.")
            }
        }

        val discoveredTarget = resolveBestInteractiveLabel(
            uiTarget = uiTarget,
            inspectReport = inspectReport
        )

        val directInput = !inputText.isNullOrBlank() &&
            (originalCall.args.containsKey("input_text") || originalCall.args.containsKey("text"))

        if (discoveredTarget == null && !directInput &&
            dynamicToolRegistry.getTool("autonomous_screen_task")?.isEnabled == true
        ) {
            val autoGoal = if (intentSummary.isNotBlank()) {
                "Find and click '$uiTarget' ($intentSummary)"
            } else {
                "Find and click '$uiTarget'"
            }
            val autoReport = executeSingleBuiltInOrDynamic(
                FunctionCallPart(
                    name = "autonomous_screen_task",
                    args = mapOf(
                        "goal" to JsonPrimitive(autoGoal),
                        "max_steps" to JsonPrimitive(5),
                        "confirmed" to JsonPrimitive(!promptUserConfirmation || !settings.confirmSensitiveActions)
                    ),
                    id = "${originalCall.id ?: "fb"}_l5_auto"
                )
            )
            if (isSuccessReport(autoReport)) {
                return autoReport
            }
        }

        val effectiveTarget = discoveredTarget ?: uiTarget
        val typePayload = inputText?.takeIf { it.isNotBlank() && directInput }
        val interactArgs = if (typePayload != null) {
            mapOf(
                "action" to JsonPrimitive("type_text"),
                "target_text" to JsonPrimitive(effectiveTarget),
                "input_text" to JsonPrimitive(typePayload),
                "submit" to JsonPrimitive(originalCall.args.optBool("submit") ?: true),
                "verify_after" to JsonPrimitive(true),
                "expected_ui_hint" to JsonPrimitive(typePayload.take(24))
            )
        } else {
            mapOf(
                "action" to JsonPrimitive("click_element"),
                "target_text" to JsonPrimitive(effectiveTarget),
                "verify_after" to JsonPrimitive(true)
            )
        }

        return executeSingleBuiltInOrDynamic(
            FunctionCallPart(
                name = "screen_interact",
                args = interactArgs,
                id = "${originalCall.id ?: "fb"}_l5_interact"
            )
        )
    }

    private fun resolveBestInteractiveLabel(
        uiTarget: String,
        inspectReport: VoiceToolExecutionReport
    ): String? {
        val rawArray = inspectReport.responsePart.response["interactiveElements"] as? kotlinx.serialization.json.JsonArray
            ?: return null
        val labels = rawArray.mapNotNull { el ->
            val raw = (el as? JsonPrimitive)
                ?.takeIf { it !is kotlinx.serialization.json.JsonNull }
                ?.content
                ?.trim()
                .orEmpty()
            // Strip "[Button] " or "[Input] " role prefix added by ScreenContextAnalyzer
            raw.replace(Regex("""^\[[^\]]+]\s*"""), "").trim().takeIf { it.isNotEmpty() }
        }
        if (labels.isEmpty()) return null
        val targetLower = uiTarget.lowercase()
        val tokens = targetLower.split(Regex("\\s+")).filter { it.length >= 2 }
        return labels.firstOrNull { it.equals(uiTarget, ignoreCase = true) }
            ?: labels.firstOrNull { it.lowercase().contains(targetLower) }
            ?: labels.firstOrNull { lbl ->
                val l = lbl.lowercase()
                tokens.isNotEmpty() && tokens.all { tok -> l.contains(tok) }
            }
    }

    private fun extractUiTargetHint(call: FunctionCallPart, intentSummary: String): String? {
        val explicit = call.args.optStr("target_text")
            ?: call.args.optStr("target")
            ?: call.args.optStr("button")
            ?: call.args.optStr("label")
            ?: call.args.optStr("element")
        if (!explicit.isNullOrBlank()) return explicit.trim()

        val uiRelevantTools = setOf("screen_interact", "facebook_post_action", "youtube_control")
        if (call.name in uiRelevantTools || !VoiceToolRegistry.isBuiltInToolName(call.name)) {
            val fromQuery = call.args.optStr("query")
                ?: call.args.optStr("action")?.replace('_', ' ')
                ?: intentSummary.takeIf { it.containsAny("click", "tap", "button", "press", "screen", "scroll", "type") }
            return fromQuery?.trim()?.takeIf { it.isNotBlank() }
        }
        return null
    }

    private fun mapArgsForDiscoveredTool(
        targetTool: DynamicToolDescriptor,
        sourceCall: FunctionCallPart,
        intentSummary: String
    ): Map<String, JsonElement> {
        val mapped = linkedMapOf<String, JsonElement>()
        val sourceFirstString = sourceCall.args.values
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is kotlinx.serialization.json.JsonNull }?.content }
            .firstOrNull { it.isNotBlank() }
            ?: intentSummary

        targetTool.parameters.forEach { param ->
            val direct = sourceCall.args[param.name]
            if (direct != null) {
                mapped[param.name] = direct
            } else if (param.required) {
                when (param.type) {
                    ToolParamType.BOOLEAN -> mapped[param.name] = JsonPrimitive(true)
                    ToolParamType.INTEGER -> mapped[param.name] = JsonPrimitive(50)
                    ToolParamType.NUMBER -> mapped[param.name] = JsonPrimitive(50.0)
                    ToolParamType.ENUM -> {
                        val choice = param.enumValues.firstOrNull { ev ->
                            sourceFirstString.contains(ev, ignoreCase = true) ||
                                sourceCall.name.contains(ev, ignoreCase = true)
                        } ?: param.enumValues.firstOrNull() ?: "default"
                        mapped[param.name] = JsonPrimitive(choice)
                    }
                    ToolParamType.STRING -> mapped[param.name] = JsonPrimitive(sourceFirstString)
                }
            }
        }
        return mapped
    }

    private fun resolveStepArgs(
        rawTemplates: Map<String, String>,
        outcomesByStepId: Map<String, PlanStepOutcome>,
        lastOutcome: PlanStepOutcome?
    ): Map<String, JsonElement> = rawTemplates.mapValues { (_, template) ->
        var resolved = template
        if (lastOutcome != null) {
            resolved = resolved.replace("{{prev.summary}}", lastOutcome.summary)
                .replace("{{prev.tool}}", lastOutcome.executedTool)
        }
        outcomesByStepId.forEach { (stepId, outcome) ->
            resolved = resolved.replace("{{$stepId.summary}}", outcome.summary)
                .replace("{{$stepId.tool}}", outcome.executedTool)
        }
        parseSmartPrimitive(resolved)
    }

    private fun toPlanOutcome(
        step: OrchestratedToolStep,
        report: VoiceToolExecutionReport,
        replanned: Boolean
    ): PlanStepOutcome {
        val levelNum = report.responsePart.response.optInt("fallbackLevel") ?: 1
        val level = FallbackLevel.entries.firstOrNull { it.levelNumber == levelNum }
            ?: FallbackLevel.LEVEL_1_PRIMARY
        return PlanStepOutcome(
            stepId = step.stepId,
            requestedTool = step.toolName,
            executedTool = report.responsePart.response.optStr("executedTool") ?: step.toolName,
            fallbackLevel = level,
            success = isSuccessReport(report),
            summary = report.summaryNote,
            dataJson = report.responsePart.response.toString(),
            replanned = replanned
        )
    }

    private fun finalizePlanResult(
        plan: MultiToolExecutionPlan,
        overallSuccess: Boolean,
        completedStepIds: List<String>,
        outcomes: List<PlanStepOutcome>,
        replanCount: Int,
        verifiedFinalState: String?
    ): UniversalOrchestrationResult {
        val summaryMsg = buildString {
            append(if (overallSuccess) "Completed plan '${plan.goalSummary}'" else "Stopped plan '${plan.goalSummary}'")
            append(" (${completedStepIds.size}/${plan.steps.size} steps verified")
            if (replanCount > 0) append(", $replanCount replan(s)")
            append(")")
            if (!verifiedFinalState.isNullOrBlank()) {
                append(" · Final check: $verifiedFinalState")
            }
        }
        return UniversalOrchestrationResult(
            planId = plan.planId,
            goalSummary = plan.goalSummary,
            overallSuccess = overallSuccess,
            completedStepIds = completedStepIds,
            stepOutcomes = outcomes,
            replanCount = replanCount,
            verifiedFinalState = verifiedFinalState,
            summaryMessage = summaryMsg
        )
    }

    private fun buildLevel6LimitationMessage(
        toolName: String,
        primaryError: String,
        attemptedNotes: List<String>
    ): String = buildString {
        append("Could not safely complete '$toolName'. ")
        if (primaryError.isNotBlank()) {
            append(primaryError.trim())
            if (!primaryError.endsWith(".")) append(".")
            append(" ")
        }
        if (attemptedNotes.isNotEmpty()) {
            append("Tried universal fallback: ${attemptedNotes.takeLast(3).joinToString("; ")}.")
        }
    }.trim()

    private fun wasDeniedByUser(message: String): Boolean =
        message.contains("user confirmation was declined", ignoreCase = true) ||
            message.contains("cancelled by user", ignoreCase = true)

    private fun parseSmartPrimitive(value: String): JsonPrimitive = when {
        value.equals("true", ignoreCase = true) -> JsonPrimitive(true)
        value.equals("false", ignoreCase = true) -> JsonPrimitive(false)
        value.toIntOrNull() != null -> JsonPrimitive(value.toInt())
        value.toDoubleOrNull() != null -> JsonPrimitive(value.toDouble())
        else -> JsonPrimitive(value)
    }

    private fun simpleFailure(call: FunctionCallPart, message: String): VoiceToolExecutionReport =
        VoiceToolExecutionReport(
            responsePart = FunctionResponsePart(
                call.name,
                buildJsonObject {
                    put("success", false)
                    put("message", message)
                },
                call.id
            ),
            summaryNote = message
        )

    private fun String.containsAny(vararg needles: String): Boolean =
        needles.any { this.contains(it, ignoreCase = true) }

    private fun Map<String, JsonElement>.optStr(key: String): String? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        return if (prim is kotlinx.serialization.json.JsonNull) null else prim.content
    }

    private fun Map<String, JsonElement>.optBool(key: String): Boolean? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        prim.booleanOrNull?.let { return it }
        return when (prim.content.trim().lowercase()) {
            "true", "yes", "on", "1" -> true
            "false", "no", "off", "0" -> false
            else -> null
        }
    }

    private fun Map<String, JsonElement>.optInt(key: String): Int? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        return prim.content.trim().toIntOrNull()
    }

    companion object {
        private val PARALLEL_SAFE_TOOLS = setOf(
            "get_device_status",
            "web_search",
            "get_latest_news",
            "calculate_or_convert",
            "search_contacts",
            "find_installed_apps",
            "list_reminders",
            "list_alarms_and_timers",
            "list_automation_rules",
            "get_daily_briefing",
            "analyze_screen",
            // Extended read-only device & telemetry tools
            "get_storage_info",
            "get_memory_ram_info",
            "get_device_hardware_info",
            "get_display_info",
            "list_available_sensors",
            "get_installed_app_details",
            "check_app_permissions",
            "get_battery_health_details",
            // Extended finance, health, date & life calculators
            "calculate_bmi",
            "calculate_loan_emi",
            "calculate_tip_and_split",
            "calculate_discount_price",
            "calculate_age_exact",
            "calculate_date_difference",
            "world_clock_convert",
            "count_business_days",
            "calculate_gpa_cgpa",
            "calculate_compound_interest",
            "roll_dice_or_pick_random",
            "convert_unix_timestamp",
            "calculate_fuel_trip_cost",
            "convert_currency_live",
            // Extended pure text & bilingual tools
            "analyze_text_stats",
            "transform_text_case",
            "find_and_replace_text",
            "deduplicate_and_sort_lines",
            "convert_number_words",
            "generate_meeting_agenda",
            "convert_bengali_english_digits",
            // Extended pure developer & security tools
            "generate_secure_password",
            "generate_uuid_batch",
            "compute_text_hash",
            "encode_decode_base64",
            "encode_decode_url",
            "format_or_validate_json",
            "decode_jwt_claims",
            "test_regex_pattern",
            "convert_number_base",
            "convert_color_codes",
            // Extended pure web/QR tools
            "parse_and_clean_url",
            "check_website_status",
            "generate_qr_payload"
        )
    }
}

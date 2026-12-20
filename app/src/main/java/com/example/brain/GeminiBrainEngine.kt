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
import com.example.memory.MemoryContextAnalyzer
import com.example.memory.MemoryManager
import com.example.memory.MemoryRecord
import com.example.memory.MemorySource
import com.example.memory.NaturalLanguageMemoryIntent
import com.example.voice.commands.VoiceToolExecutionReport
import com.example.voice.commands.VoiceToolExecutor
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionResponsePart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Centralized Gemini AI Brain Engine orchestrating:
 * - Intent Detection Engine (multilingual: Bangla, English, Hindi, etc.)
 * - Context & Encrypted Memory Manager
 * - Tool Discovery & Safe Execution Engine (built-in + approved dynamic workflows)
 * - Owner-Confirmed Gate for Sensitive / Irreversible Actions
 * - Auto Tool Proposal Creation on Capability Gaps
 * - Self-Improvement Diagnostics & Error Recovery State
 */
@Singleton
class GeminiBrainEngine @Inject constructor(
    private val dynamicToolRegistry: DynamicToolRegistry,
    private val autoToolCreatorService: AutoToolCreatorService,
    private val voiceToolExecutor: VoiceToolExecutor,
    private val memoryManager: MemoryManager
) {
    private val _runtimeState = MutableStateFlow(BrainRuntimeState())
    val runtimeState: StateFlow<BrainRuntimeState> = _runtimeState.asStateFlow()

    private val confirmationWaiters = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    private val orchestrator = BrainToolOrchestrator(
        dynamicToolRegistry = dynamicToolRegistry,
        voiceToolExecutor = voiceToolExecutor
    )

    fun updateStage(
        stage: BrainPipelineStage,
        detail: String = "",
        intent: DetectedBrainIntent? = _runtimeState.value.activeIntent,
        modelId: String = _runtimeState.value.activeModelId,
        fallbackLevel: FallbackLevel? = _runtimeState.value.activeFallbackLevel,
        completedStepIds: List<String> = _runtimeState.value.completedPlanStepIds
    ) {
        _runtimeState.update {
            it.copy(
                stage = stage,
                activeDetail = detail,
                activeIntent = intent,
                activeModelId = modelId,
                activeFallbackLevel = fallbackLevel,
                completedPlanStepIds = completedStepIds
            )
        }
    }

    fun recordErrorRecovery(errorMessage: String) {
        _runtimeState.update {
            it.copy(
                stage = BrainPipelineStage.ERROR_RECOVERING,
                lastError = errorMessage,
                activeDetail = "Error recovery active: ${errorMessage.take(90)}"
            )
        }
    }

    fun clearRuntimeState() {
        _runtimeState.update {
            it.copy(
                stage = BrainPipelineStage.IDLE,
                activeDetail = "",
                lastError = null,
                activeFallbackLevel = null,
                completedPlanStepIds = emptyList(),
                taskFlowSession = null
            )
        }
    }

    /**
     * Automatically activates a background Task Flow session ONLY when the detected intent
     * requires actual device/app execution. Reuses an already-active session for multi-step
     * tasks so duplicate sessions are never created.
     */
    fun beginTaskFlowIfNeeded(
        intent: DetectedBrainIntent,
        goalSummary: String = intent.summary
    ): TaskFlowSession? {
        if (!intent.isExecutableTask) return null
        val existing = _runtimeState.value.taskFlowSession
        if (existing != null && existing.isActive) {
            if (intent.isMultiStepTask && !existing.isMultiStep) {
                val upgraded = existing.copy(isMultiStep = true)
                _runtimeState.update { it.copy(taskFlowSession = upgraded) }
                return upgraded
            }
            return existing
        }
        val session = TaskFlowSession(
            sessionId = "tf_${UUID.randomUUID().toString().take(8)}",
            intentCategory = intent.category,
            goalSummary = goalSummary.trim().take(140).ifBlank { intent.summary },
            isMultiStep = intent.isMultiStepTask,
            isActive = true
        )
        _runtimeState.update {
            it.copy(
                taskFlowSession = session,
                activeIntent = intent,
                lastTaskFlowTermination = null,
                activeDetail = "Task Flow active: ${session.goalSummary}"
            )
        }
        return session
    }

    fun recordTaskFlowToolResult(
        toolName: String,
        success: Boolean,
        missingPermission: String? = null,
        errorMessage: String? = null
    ) {
        val current = _runtimeState.value.taskFlowSession ?: return
        if (!current.isActive) return
        val updatedTools = if (current.executedToolNames.lastOrNull() == toolName) {
            current.executedToolNames
        } else {
            current.executedToolNames + toolName
        }
        if (!missingPermission.isNullOrBlank()) {
            _runtimeState.update {
                it.copy(
                    taskFlowSession = current.copy(executedToolNames = updatedTools),
                    lastError = errorMessage ?: "Permission required: $missingPermission"
                )
            }
            completeTaskFlow(TaskFlowTerminationReason.PERMISSION_REQUIRED)
            return
        }
        _runtimeState.update {
            it.copy(
                taskFlowSession = current.copy(executedToolNames = updatedTools),
                lastError = if (success) it.lastError else (errorMessage ?: it.lastError)
            )
        }
    }

    fun completeTaskFlow(reason: TaskFlowTerminationReason) {
        val active = _runtimeState.value.taskFlowSession
        if (active == null) {
            if (reason == TaskFlowTerminationReason.CANCELLED_BY_USER) {
                clearRuntimeState()
            }
            return
        }
        if (reason == TaskFlowTerminationReason.CANCELLED_BY_USER) {
            confirmationWaiters.keys.toList().forEach { id ->
                confirmationWaiters.remove(id)?.complete(false)
            }
        }
        _runtimeState.update {
            it.copy(
                stage = BrainPipelineStage.IDLE,
                activeDetail = "",
                pendingConfirmation = if (reason == TaskFlowTerminationReason.CANCELLED_BY_USER) null else it.pendingConfirmation,
                activeFallbackLevel = null,
                completedPlanStepIds = emptyList(),
                taskFlowSession = null,
                lastTaskFlowTermination = reason,
                lastError = if (reason == TaskFlowTerminationReason.COMPLETED_VERIFIED) null else it.lastError
            )
        }
    }

    fun cancelActiveTaskFlow() {
        runCatching { voiceToolExecutor.checkAndTriggerSocialEmergencyStop("cancel") }
        completeTaskFlow(TaskFlowTerminationReason.CANCELLED_BY_USER)
    }

    fun isTaskFlowActive(): Boolean = _runtimeState.value.taskFlowSession?.isActive == true

    fun resolveSensitiveConfirmation(confirmationId: String, approved: Boolean) {
        confirmationWaiters.remove(confirmationId)?.complete(approved)
        _runtimeState.update { state ->
            if (state.pendingConfirmation?.id == confirmationId) {
                state.copy(
                    pendingConfirmation = null,
                    stage = if (approved) BrainPipelineStage.EXECUTING_TOOLS else BrainPipelineStage.ANALYZING_RESULTS,
                    activeDetail = if (approved) "Confirmed by user — executing action" else "Cancelled by user"
                )
            } else {
                state
            }
        }
    }

    fun detectIntent(
        prompt: String,
        preferredLanguage: String = "English"
    ): DetectedBrainIntent {
        val clean = prompt.trim()
        val lower = clean.lowercase()
        val lang = inferLanguageHint(clean, preferredLanguage)
        val memoryIntent = MemoryContextAnalyzer.detectIntent(clean)

        val isInformationalQuestion = isInformationalOrCasualConversation(lower, clean)
        val hasActionVerb = hasExecutableActionVerb(lower)

        val rawCategory = when {
            memoryIntent == NaturalLanguageMemoryIntent.FORGET -> BrainIntentCategory.MEMORY_FORGET
            memoryIntent == NaturalLanguageMemoryIntent.RECALL ||
                memoryIntent == NaturalLanguageMemoryIntent.CONTINUE_PROJECT -> BrainIntentCategory.MEMORY_RECALL
            lower.containsAny("flashlight", "torch", "wifi", "wi-fi", "bluetooth", "volume", "brightness", "battery", "settings", "diagnose", "not working", "no sound", "টর্চ", "ফ্ল্যাশ", "ব্যাটারি", "ওয়াইফাই", "ব্লুটুথ", "সেটিংস", "সমস্যা") ->
                BrainIntentCategory.DEVICE_CONTROL
            lower.containsAny("alarm", "timer", "remind", "reminder", "calendar", "অ্যালার্ম", "রিমাইন্ডার", "টাইমার") ->
                BrainIntentCategory.SCHEDULING
            lower.containsAny("call ", "dial", "whatsapp", "sms", "message", "save contact", "add contact", "create contact", "search contact", "find contact", "contact", "কল ", "ফোন কর", "মেসেজ", "কন্টাক্ট", "সেভ কর") ->
                BrainIntentCategory.COMMUNICATION
            lower.containsAny("youtube", "play video", "play song", "image", "photo", "picture", "video", "draw", "ইউটিউব", "ছবি", "ভিডিও", "গান") ->
                BrainIntentCategory.MEDIA_GENERATION
            lower.containsAny("news", "weather", "search", "google", "খবর", "আবহাওয়া", "সার্চ") ->
                BrainIntentCategory.WEB_SEARCH
            lower.containsAny("facebook", "fb ", "profile", "comment", "reply", "post ", "routine", "automation", "workflow", "create tool", "new tool", "screen", "scroll", "tap", "click", "ফেসবুক", "প্রোফাইল", "কমেন্ট", "রিপ্লাই", "পোস্ট", "নতুন টুল", "স্ক্রিন") ->
                BrainIntentCategory.AUTOMATION_WORKFLOW
            lower.containsAny("open ", "launch ", "খুলে দাও", "খোলো", "ওপেন করো", "open koro", "khule dao", "khulo") ->
                BrainIntentCategory.DEVICE_CONTROL
            else -> BrainIntentCategory.CONVERSATION
        }

        // Normal conversation protection: mentioning "Facebook", "Flashlight", or "Contact"
        // inside an informational question ("Facebook কী?", "Flashlight কীভাবে কাজ করে?",
        // "How do I turn on flashlight?") must stay in Category A and NEVER activate Task Flow.
        val isMemoryCategory = rawCategory == BrainIntentCategory.MEMORY_FORGET ||
            rawCategory == BrainIntentCategory.MEMORY_RECALL
        val isStrictExplanatory = isStrictExplanatoryQuestion(lower)
        val forceConversation = !isMemoryCategory && rawCategory != BrainIntentCategory.CONVERSATION &&
            (isStrictExplanatory || (isInformationalQuestion && !hasActionVerb))
        val category = if (forceConversation) {
            BrainIntentCategory.CONVERSATION
        } else {
            rawCategory
        }

        val isExecutableTask = category in setOf(
            BrainIntentCategory.DEVICE_CONTROL,
            BrainIntentCategory.SCHEDULING,
            BrainIntentCategory.COMMUNICATION,
            BrainIntentCategory.MEDIA_GENERATION,
            BrainIntentCategory.AUTOMATION_WORKFLOW
        ) && !isStrictExplanatory && (!isInformationalQuestion || hasActionVerb)

        val isMultiStepTask = isExecutableTask && isLikelyMultiStepCommand(lower, category)
        val suggested = if (category == BrainIntentCategory.CONVERSATION) emptyList() else discoverRelevantTools(lower, category)
        val isReadOnlyContactLookup = lower.containsAny("search contact", "find contact", "lookup contact", "list contact") &&
            !lower.containsAny("save contact", "add contact", "create contact", "call ", "dial", "sms", "message", "whatsapp")
        val sensitive = (category == BrainIntentCategory.COMMUNICATION && !isReadOnlyContactLookup) ||
            lower.containsAny("lock screen", "lock phone", "post on facebook", "reply to comment", "reply comment", "delete all", "save contact")

        val detected = DetectedBrainIntent(
            category = category,
            confidence = when {
                suggested.isNotEmpty() -> 0.88f
                category == BrainIntentCategory.CONVERSATION -> 0.90f
                else -> 0.72f
            },
            languageHint = lang,
            suggestedTools = suggested,
            requiresSensitiveConfirmation = sensitive,
            summary = "${category.label} ($lang)",
            isExecutableTask = isExecutableTask,
            isMultiStepTask = isMultiStepTask
        )
        _runtimeState.update { state ->
            // Keep IDLE stage for normal conversation so no execution workflow is initialized.
            if (isExecutableTask) {
                state.copy(
                    stage = BrainPipelineStage.DETECTING_INTENT,
                    activeIntent = detected,
                    activeDetail = detected.summary
                )
            } else {
                state.copy(
                    stage = if (state.taskFlowSession?.isActive == true) state.stage else BrainPipelineStage.IDLE,
                    activeIntent = detected,
                    activeDetail = if (state.taskFlowSession?.isActive == true) state.activeDetail else ""
                )
            }
        }
        return detected
    }

    private fun isStrictExplanatoryQuestion(lower: String): Boolean {
        val trimmed = lower.trim()
        val prefixes = listOf(
            "what is ", "what are ", "what's ", "whats ", "how does ", "how do ",
            "how to ", "how can i ", "why is ", "why does ", "explain ",
            "tell me about ", "tell me something", "describe ", "define ",
            "difference between ", "who invented ", "who made ", "what do you think",
            "কিভাবে ", "কীভাবে ", "কেন ", "ব্যাখ্যা ", "সম্পর্কে বলো"
        )
        if (prefixes.any { trimmed.startsWith(it) }) return true
        return trimmed.containsAny(
            "কী?", "কি?", "মানে কি", "মানে কী", "কীভাবে কাজ করে", "কিভাবে কাজ করে",
            "kivabe kaj kore", "kibhabe kaj kore", "mane ki", "ki?"
        )
    }

    private fun isInformationalOrCasualConversation(lower: String, clean: String): Boolean {
        if (lower.isBlank()) return true
        if (isStrictExplanatoryQuestion(lower)) return true
        val greetingOnly = lower.trimEnd('!', '.', '?', '।') in setOf(
            "hi", "hello", "hey", "good morning", "good afternoon", "good evening",
            "good night", "how are you", "what's up", "whats up", "who are you",
            "হ্যালো", "হাই", "কেমন আছো", "কেমন আছেন", "তুমি কে", "ধন্যবাদ", "thanks", "thank you"
        )
        if (greetingOnly) return true
        val infoPhrases = listOf(
            "what is ", "what are ", "what's ", "whats ", "how does ", "how do ",
            "how to ", "why is ", "why does ", "explain ", "tell me about ",
            "tell me something", "describe ", "define ", "difference between ",
            "who invented ", "who made ", "what do you think", "do you like ",
            "কী?", "কিভাবে ", "কীভাবে ", "কেন ", "ব্যাখ্যা", "সম্পর্কে বলো", "মানে কি",
            "মানে কী", "ki?", "kivabe", "kibhabe", "keno ", "mane ki", "samporke"
        )
        if (infoPhrases.any { lower.contains(it) }) return true
        if ((lower.endsWith("?") || lower.endsWith("কী") || lower.endsWith("কি")) && !hasExecutableActionVerb(lower)) {
            return true
        }
        return clean.endsWith("?") && !hasExecutableActionVerb(lower)
    }

    private fun hasExecutableActionVerb(lower: String): Boolean = lower.containsAny(
        "turn on", "turn off", "switch on", "switch off", "enable ", "disable ",
        "open ", "launch ", "start ", "close ", "stop ", "lock ", "unlock ",
        "set ", "change ", "adjust ", "increase ", "decrease ", "mute", "unmute",
        "save ", "add ", "create ", "delete ", "remove ", "edit ", "update ",
        "call ", "dial ", "send ", "message ", "reply ", "comment", "publish",
        "share ", "like ", "react ", "post ", "play ", "pause ", "resume ",
        "next ", "previous ", "skip ", "scroll ", "tap ", "click ", "find ",
        "search ", "check ", "diagnose", "fix ", "navigate", "go to ", "read ",
        "draw ", "generate ", "remind ", "alarm ", "timer ",
        // Bangla & Banglish action verbs
        "অন করো", "অন কর", "অফ করো", "অফ কর", "চালু করো", "চালু কর", "বন্ধ করো", "বন্ধ কর",
        "খুলে দাও", "খোলো", "খোল", "ওপেন করো", "ওপেন কর", "সেভ করো", "সেভ কর",
        "কমেন্ট করো", "কমেন্ট কর", "রিপ্লাই করো", "রিপ্লাই দাও", "পোস্ট করো", "পোস্ট কর",
        "খুঁজে দাও", "খুঁজো", "প্লে করো", "চালাও", "চেক করো", "কল করো", "মেসেজ পাঠাও",
        "সেট করো", "তৈরি করো", "মুছে দাও", "ডিলিট করো", "বাড়াও", "কমাও",
        "on koro", "off koro", "chalu koro", "bondho koro", "khulo", "khule dao",
        "open koro", "save koro", "check koro", "play koro", "chalao", "set koro",
        "comment koro", "reply koro", "post koro", "find koro", "khuji", "pathao",
        "not working", "no sound", "কাজ করে না", "কাজ করছে না"
    )

    private fun isLikelyMultiStepCommand(lower: String, category: BrainIntentCategory): Boolean {
        if (lower.containsAny(" and ", " then ", " after ", " before ", "এবং", "তারপর", "এরপর", " ar ", " tarpor ")) {
            return true
        }
        if (category == BrainIntentCategory.AUTOMATION_WORKFLOW &&
            lower.containsAny("facebook", "fb ", "ফেসবুক") &&
            lower.containsAny("comment", "reply", "post", "find", "কমেন্ট", "রিপ্লাই", "পোস্ট", "খুঁজে", "প্রথম")
        ) {
            return true
        }
        if (category == BrainIntentCategory.MEDIA_GENERATION &&
            lower.containsAny("youtube", "ইউটিউব") &&
            lower.containsAny("play", "search", "চালাও", "প্লে", "খুঁজে")
        ) {
            return true
        }
        return false
    }

    suspend fun retrieveMemoryContext(
        userId: String,
        query: String,
        conversationId: String?
    ): String {
        updateStage(BrainPipelineStage.RETRIEVING_MEMORY, "Checking encrypted memory & context...")
        return runCatching {
            memoryManager.buildMemoryContextForPrompt(
                userId = userId,
                query = query.ifBlank { "recent conversation context" },
                activeConversationId = conversationId
            )
        }.getOrDefault("")
    }

    suspend fun processTurnMemory(
        userId: String,
        conversationId: String,
        userText: String,
        assistantText: String,
        source: MemorySource,
        historySnippets: List<String>
    ) {
        runCatching {
            memoryManager.processConversationTurn(
                userId = userId,
                conversationId = conversationId,
                userText = userText,
                assistantText = assistantText,
                source = source,
                historySnippets = historySnippets
            )
        }
    }

    suspend fun getAllActiveMemories(userId: String): List<MemoryRecord> =
        memoryManager.getAllActiveMemories(userId)

    suspend fun deleteMemory(userId: String, memoryId: String): Boolean =
        memoryManager.deleteMemoryById(userId, memoryId)

    suspend fun clearAllMemories(userId: String): Boolean =
        memoryManager.clearAllMemoriesForUser(userId)

    fun discoverToolsForPrompt(
        query: String,
        category: BrainIntentCategory? = null,
        maxResults: Int = 8
    ): List<DynamicToolDescriptor> =
        dynamicToolRegistry.discoverToolsForCapability(
            query = query,
            intentCategory = category,
            includeDisabled = false,
            maxResults = maxResults
        )

    fun buildToolDiscoveryContext(
        prompt: String,
        intent: DetectedBrainIntent
    ): String {
        val discovered = discoverToolsForPrompt(prompt, intent.category, maxResults = 6)
        if (discovered.isEmpty()) return ""
        return buildString {
            appendLine("[MYRA Brain Discovered Tools for Intent: ${intent.summary}]")
            discovered.forEach { tool ->
                val alts = if (tool.alternativeToolIds.isNotEmpty()) {
                    " | Alternatives: ${tool.alternativeToolIds.joinToString(", ")}"
                } else ""
                appendLine("- ${tool.toolId}: ${tool.description}$alts")
            }
            append("You may call compatible tools in parallel or sequentially, inspect results, and use analyze_screen + screen_interact as universal UI fallback if needed.")
        }
    }

    /**
     * Executes a turn's batch of [FunctionCallPart]s:
     * - Independent read/query calls run concurrently in parallel.
     * - Mutating / confirmation-gated / UI-state-dependent calls run sequentially in order.
     */
    suspend fun executeToolCallsBatch(
        calls: List<FunctionCallPart>,
        settings: AppSettings,
        intentSummary: String = "",
        promptUserConfirmation: Boolean = true,
        enableUniversalFallback: Boolean = true
    ): List<VoiceToolExecutionReport> {
        if (calls.isEmpty()) return emptyList()
        val existingSession = _runtimeState.value.taskFlowSession
        val startedHere = existingSession == null || !existingSession.isActive
        if (startedHere) {
            beginTaskFlowIfNeeded(
                intent = (_runtimeState.value.activeIntent?.takeIf { it.isExecutableTask }) ?: DetectedBrainIntent(
                    category = BrainIntentCategory.AUTOMATION_WORKFLOW,
                    confidence = 0.85f,
                    languageHint = settings.preferredLanguage,
                    suggestedTools = calls.map { it.name },
                    summary = intentSummary.ifBlank { "Tool Execution" },
                    isExecutableTask = true,
                    isMultiStepTask = calls.size > 1
                ),
                goalSummary = intentSummary.ifBlank { "Executing ${calls.size} tool(s)" }
            )
        }
        try {
            if (calls.size == 1) {
                return listOf(
                    executeToolCall(
                        call = calls.first(),
                        settings = settings,
                        intentSummary = intentSummary,
                        promptUserConfirmation = promptUserConfirmation,
                        enableUniversalFallback = enableUniversalFallback
                    )
                )
            }

        val allParallelSafe = calls.all { call ->
            orchestrator.isParallelSafeTool(call.name) &&
                !(promptUserConfirmation && settings.confirmSensitiveActions && dynamicToolRegistry.requiresSensitiveConfirmation(call.name))
        }

        if (allParallelSafe) {
            updateStage(
                stage = BrainPipelineStage.EXECUTING_TOOLS,
                detail = "Running ${calls.size} tools in parallel..."
            )
            return coroutineScope {
                calls.map { call ->
                    async {
                        executeToolCall(
                            call = call,
                            settings = settings,
                            intentSummary = intentSummary,
                            promptUserConfirmation = promptUserConfirmation,
                            enableUniversalFallback = enableUniversalFallback
                        )
                    }
                }.awaitAll()
            }
        }

        // Mixed batch: run parallel-safe read calls concurrently first, then mutating calls sequentially,
        // preserving the exact caller return ordering.
        val indexedResults = arrayOfNulls<VoiceToolExecutionReport>(calls.size)
        val parallelIndices = calls.indices.filter { idx ->
            val call = calls[idx]
            orchestrator.isParallelSafeTool(call.name) &&
                !(promptUserConfirmation && settings.confirmSensitiveActions && dynamicToolRegistry.requiresSensitiveConfirmation(call.name))
        }
        if (parallelIndices.size > 1) {
            val parallelPairs = coroutineScope {
                parallelIndices.map { idx ->
                    async {
                        idx to executeToolCall(
                            call = calls[idx],
                            settings = settings,
                            intentSummary = intentSummary,
                            promptUserConfirmation = promptUserConfirmation,
                            enableUniversalFallback = enableUniversalFallback
                        )
                    }
                }.awaitAll()
            }
            parallelPairs.forEach { (idx, report) -> indexedResults[idx] = report }
        }

        for (idx in calls.indices) {
            if (indexedResults[idx] != null) continue
            indexedResults[idx] = executeToolCall(
                call = calls[idx],
                settings = settings,
                intentSummary = intentSummary,
                promptUserConfirmation = promptUserConfirmation,
                enableUniversalFallback = enableUniversalFallback
            )
        }
        return indexedResults.mapIndexed { idx, rep ->
            rep ?: failureReport(calls[idx], "Tool call did not produce a result.")
        }
        } catch (ce: CancellationException) {
            if (startedHere) completeTaskFlow(TaskFlowTerminationReason.CANCELLED_BY_USER)
            throw ce
        } finally {
            if (startedHere && isTaskFlowActive()) {
                val active = _runtimeState.value.taskFlowSession
                if (active != null && !active.isMultiStep) {
                    completeTaskFlow(
                        if (_runtimeState.value.lastError == null) {
                            TaskFlowTerminationReason.COMPLETED_VERIFIED
                        } else {
                            TaskFlowTerminationReason.FAILED_UNRECOVERABLE
                        }
                    )
                }
            }
        }
    }

    /**
     * Executes a multi-step orchestration plan with parallel batches, intermediate result passing,
     * partial progress preservation, self-replanning on failure, and optional UI state verification.
     */
    suspend fun executeMultiToolPlan(
        plan: MultiToolExecutionPlan,
        settings: AppSettings,
        promptUserConfirmation: Boolean = true
    ): UniversalOrchestrationResult {
        updateStage(
            stage = BrainPipelineStage.DISCOVERING_TOOLS,
            detail = "Planning ${plan.steps.size} step(s): ${plan.goalSummary}",
            completedStepIds = emptyList()
        )
        return orchestrator.executeMultiToolPlan(
            plan = plan,
            settings = settings,
            promptUserConfirmation = promptUserConfirmation,
            runToolWithBrain = { call, summary, confirm, allowFallback ->
                executeToolCall(
                    call = call,
                    settings = settings,
                    intentSummary = summary,
                    promptUserConfirmation = confirm,
                    enableUniversalFallback = allowFallback
                )
            },
            onStageUpdate = { stage, detail, fallbackLevel, completedIds ->
                updateStage(
                    stage = stage,
                    detail = detail,
                    fallbackLevel = fallbackLevel,
                    completedStepIds = completedIds
                )
            }
        )
    }

    /**
     * Central Function-Calling Execution Gateway with:
     * - Dynamic Tool Discovery (built-in + approved workflow tools)
     * - Interactive Confirmation Gate for sensitive / irreversible actions
     * - 6-Level Universal Tool Fallback & Screen Intelligence Recovery
     * - Auto Tool Proposal handling when Gemini calls `propose_new_tool`
     * - Execution Audit Logging & Self-Improvement Failure Diagnostics
     */
    suspend fun executeToolCall(
        call: FunctionCallPart,
        settings: AppSettings,
        intentSummary: String = "",
        promptUserConfirmation: Boolean = true,
        enableUniversalFallback: Boolean = true
    ): VoiceToolExecutionReport {
        val toolName = call.name
        val argsSummary = call.args.entries.joinToString(", ") { "${it.key}=${it.value}" }.ifBlank { "{}" }
        val startMs = System.currentTimeMillis()
        val hadActiveSession = _runtimeState.value.taskFlowSession?.isActive == true
        if (!hadActiveSession) {
            beginTaskFlowIfNeeded(
                intent = DetectedBrainIntent(
                    category = _runtimeState.value.activeIntent?.category?.takeIf { it != BrainIntentCategory.CONVERSATION }
                        ?: BrainIntentCategory.DEVICE_CONTROL,
                    confidence = 0.85f,
                    languageHint = settings.preferredLanguage,
                    suggestedTools = listOf(toolName),
                    summary = intentSummary.ifBlank { toolName },
                    isExecutableTask = true,
                    isMultiStepTask = _runtimeState.value.activeIntent?.isMultiStepTask == true
                ),
                goalSummary = intentSummary.ifBlank { "Running $toolName" }
            )
        }
        updateStage(
            stage = BrainPipelineStage.EXECUTING_TOOLS,
            detail = "Running $toolName...",
            fallbackLevel = FallbackLevel.LEVEL_1_PRIMARY
        )

        // Sensitive / irreversible action confirmation gate (NEVER bypassed by fallback)
        val needsConfirm = promptUserConfirmation &&
            settings.confirmSensitiveActions &&
            dynamicToolRegistry.requiresSensitiveConfirmation(toolName)
        var confirmationStatus = "AUTO"
        if (needsConfirm) {
            val approved = awaitSensitiveConfirmation(toolName, argsSummary)
            if (!approved) {
                confirmationStatus = "DENIED_BY_USER"
                val cancelledMsg = "Action '$toolName' was cancelled because user confirmation was declined."
                dynamicToolRegistry.recordExecutionAudit(
                    toolId = toolName,
                    intentSummary = intentSummary,
                    argumentsSummary = argsSummary,
                    success = false,
                    resultSummary = cancelledMsg,
                    errorMessage = "User declined confirmation",
                    durationMs = System.currentTimeMillis() - startMs,
                    requiresConfirmation = true,
                    confirmationStatus = confirmationStatus,
                    fallbackLevel = FallbackLevel.LEVEL_1_PRIMARY
                )
                recordTaskFlowToolResult(
                    toolName = toolName,
                    success = false,
                    errorMessage = cancelledMsg
                )
                if (!hadActiveSession && isTaskFlowActive()) {
                    completeTaskFlow(TaskFlowTerminationReason.CANCELLED_BY_USER)
                }
                return failureReport(call, cancelledMsg)
            }
            confirmationStatus = "APPROVED_BY_USER"
        }

        val registered = dynamicToolRegistry.getTool(toolName)
        if (registered != null && !registered.isEnabled) {
            val disabledMsg = "Tool '${registered.name}' is currently disabled in AI Brain Tool Registry."
            if (!enableUniversalFallback) {
                dynamicToolRegistry.recordExecutionAudit(
                    toolId = toolName,
                    intentSummary = intentSummary,
                    argumentsSummary = argsSummary,
                    success = false,
                    resultSummary = disabledMsg,
                    errorMessage = disabledMsg,
                    durationMs = System.currentTimeMillis() - startMs,
                    requiresConfirmation = needsConfirm,
                    confirmationStatus = confirmationStatus,
                    fallbackLevel = FallbackLevel.LEVEL_1_PRIMARY
                )
                recordTaskFlowToolResult(
                    toolName = toolName,
                    success = false,
                    errorMessage = disabledMsg
                )
                if (!hadActiveSession && isTaskFlowActive() && _runtimeState.value.taskFlowSession?.isMultiStep != true) {
                    completeTaskFlow(TaskFlowTerminationReason.FAILED_UNRECOVERABLE)
                }
                return failureReport(call, disabledMsg)
            }
            return runUniversalFallbackAndAudit(
                originalCall = call,
                primaryError = disabledMsg,
                primaryMissingPermission = null,
                settings = settings,
                intentSummary = intentSummary,
                argsSummary = argsSummary,
                startMs = startMs,
                needsConfirm = needsConfirm,
                confirmationStatus = confirmationStatus,
                promptUserConfirmation = promptUserConfirmation,
                closeSingleStepSession = !hadActiveSession
            )
        }

        val effectiveCall = if (confirmationStatus == "APPROVED_BY_USER" &&
            toolName in setOf("save_contact", "diagnose_device_setting", "facebook_post_action", "autonomous_screen_task") &&
            call.args["confirmed"] == null
        ) {
            FunctionCallPart(
                name = call.name,
                args = call.args + ("confirmed" to JsonPrimitive(true)),
                id = call.id
            )
        } else {
            call
        }

        voiceToolExecutor.sensitiveConfirmHandler = if (promptUserConfirmation && settings.confirmSensitiveActions) {
            { sensName, sensSummary -> awaitSensitiveConfirmation(sensName, sensSummary) }
        } else {
            null
        }

        val primaryReport = try {
            when {
                toolName == "propose_new_tool" -> handleProposeNewTool(effectiveCall)
                !VoiceToolRegistry.isBuiltInToolName(toolName) -> executeApprovedDynamicWorkflow(
                    call = effectiveCall,
                    settings = settings,
                    promptUserConfirmation = promptUserConfirmation
                )
                else -> voiceToolExecutor.execute(effectiveCall)
            }
        } catch (ce: CancellationException) {
            if (!hadActiveSession && isTaskFlowActive()) {
                completeTaskFlow(TaskFlowTerminationReason.CANCELLED_BY_USER)
            }
            throw ce
        } catch (e: Exception) {
            val errMsg = e.localizedMessage ?: "Tool execution failed"
            recordErrorRecovery(errMsg)
            if (!enableUniversalFallback || toolName == "propose_new_tool") {
                dynamicToolRegistry.recordExecutionAudit(
                    toolId = toolName,
                    intentSummary = intentSummary,
                    argumentsSummary = argsSummary,
                    success = false,
                    resultSummary = errMsg,
                    errorMessage = errMsg,
                    durationMs = System.currentTimeMillis() - startMs,
                    requiresConfirmation = needsConfirm,
                    confirmationStatus = confirmationStatus,
                    fallbackLevel = FallbackLevel.LEVEL_1_PRIMARY
                )
                recordTaskFlowToolResult(
                    toolName = toolName,
                    success = false,
                    errorMessage = errMsg
                )
                if (!hadActiveSession && isTaskFlowActive() && _runtimeState.value.taskFlowSession?.isMultiStep != true) {
                    completeTaskFlow(TaskFlowTerminationReason.FAILED_UNRECOVERABLE)
                }
                return failureReport(call, errMsg)
            }
            return runUniversalFallbackAndAudit(
                originalCall = call,
                primaryError = errMsg,
                primaryMissingPermission = null,
                settings = settings,
                intentSummary = intentSummary,
                argsSummary = argsSummary,
                startMs = startMs,
                needsConfirm = needsConfirm,
                confirmationStatus = confirmationStatus,
                promptUserConfirmation = promptUserConfirmation,
                closeSingleStepSession = !hadActiveSession
            )
        }

        val primarySuccess = primaryReport.responsePart.response.safeBool("success") ?: true
        val deduplicated = primaryReport.responsePart.response.safeBool("deduplicated") == true
        if (primarySuccess || deduplicated || !enableUniversalFallback || toolName == "propose_new_tool") {
            val elapsed = System.currentTimeMillis() - startMs
            val errorNote = if (!primarySuccess) {
                primaryReport.responsePart.response.safeStr("message") ?: primaryReport.summaryNote
            } else null
            dynamicToolRegistry.recordExecutionAudit(
                toolId = toolName,
                intentSummary = intentSummary,
                argumentsSummary = argsSummary,
                success = primarySuccess,
                resultSummary = primaryReport.summaryNote,
                errorMessage = errorNote,
                durationMs = elapsed,
                requiresConfirmation = needsConfirm,
                confirmationStatus = confirmationStatus,
                fallbackLevel = FallbackLevel.LEVEL_1_PRIMARY
            )
            updateStage(
                stage = BrainPipelineStage.ANALYZING_RESULTS,
                detail = primaryReport.summaryNote,
                fallbackLevel = FallbackLevel.LEVEL_1_PRIMARY
            )
            recordTaskFlowToolResult(
                toolName = toolName,
                success = primarySuccess,
                missingPermission = primaryReport.missingPermission,
                errorMessage = errorNote
            )
            if (!hadActiveSession && isTaskFlowActive() && _runtimeState.value.taskFlowSession?.isMultiStep != true) {
                completeTaskFlow(
                    if (primarySuccess) TaskFlowTerminationReason.COMPLETED_VERIFIED
                    else TaskFlowTerminationReason.FAILED_UNRECOVERABLE
                )
            }
            return primaryReport
        }

        val primaryErrMsg = primaryReport.responsePart.response.safeStr("message")
            ?: primaryReport.summaryNote
        return runUniversalFallbackAndAudit(
            originalCall = call,
            primaryError = primaryErrMsg,
            primaryMissingPermission = primaryReport.missingPermission,
            settings = settings,
            intentSummary = intentSummary,
            argsSummary = argsSummary,
            startMs = startMs,
            needsConfirm = needsConfirm,
            confirmationStatus = confirmationStatus,
            promptUserConfirmation = promptUserConfirmation,
            closeSingleStepSession = !hadActiveSession
        )
    }

    private suspend fun runUniversalFallbackAndAudit(
        originalCall: FunctionCallPart,
        primaryError: String,
        primaryMissingPermission: String?,
        settings: AppSettings,
        intentSummary: String,
        argsSummary: String,
        startMs: Long,
        needsConfirm: Boolean,
        confirmationStatus: String,
        promptUserConfirmation: Boolean,
        closeSingleStepSession: Boolean = false
    ): VoiceToolExecutionReport {
        val (resolvedLevel, fallbackReport) = orchestrator.executeUniversalFallbackLadder(
            originalCall = originalCall,
            primaryError = primaryError,
            primaryMissingPermission = primaryMissingPermission,
            settings = settings,
            intentSummary = intentSummary,
            promptUserConfirmation = promptUserConfirmation,
            confirmSensitiveAction = { sensTool, sensArgs ->
                awaitSensitiveConfirmation(sensTool, sensArgs)
            },
            onStageUpdate = { stage, detail, level ->
                updateStage(stage = stage, detail = detail, fallbackLevel = level)
            }
        )

        val finalSuccess = orchestrator.isSuccessReport(fallbackReport)
        val elapsed = System.currentTimeMillis() - startMs
        val errorNote = if (!finalSuccess) orchestrator.extractMessage(fallbackReport) else null

        dynamicToolRegistry.recordExecutionAudit(
            toolId = originalCall.name,
            intentSummary = intentSummary,
            argumentsSummary = argsSummary,
            success = finalSuccess,
            resultSummary = fallbackReport.summaryNote,
            errorMessage = errorNote,
            durationMs = elapsed,
            requiresConfirmation = needsConfirm,
            confirmationStatus = confirmationStatus,
            fallbackLevel = resolvedLevel
        )
        updateStage(
            stage = BrainPipelineStage.ANALYZING_RESULTS,
            detail = fallbackReport.summaryNote,
            fallbackLevel = resolvedLevel
        )
        recordTaskFlowToolResult(
            toolName = originalCall.name,
            success = finalSuccess,
            missingPermission = fallbackReport.missingPermission,
            errorMessage = errorNote
        )
        if (closeSingleStepSession && isTaskFlowActive() && _runtimeState.value.taskFlowSession?.isMultiStep != true) {
            completeTaskFlow(
                if (finalSuccess) TaskFlowTerminationReason.COMPLETED_VERIFIED
                else TaskFlowTerminationReason.FAILED_UNRECOVERABLE
            )
        }
        return fallbackReport
    }

    private suspend fun awaitSensitiveConfirmation(
        toolName: String,
        argsSummary: String
    ): Boolean {
        val confirmId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Boolean>()
        confirmationWaiters[confirmId] = deferred
        val readableName = toolName.split('_').joinToString(" ") { w ->
            w.replaceFirstChar { it.uppercaseChar() }
        }
        _runtimeState.update {
            it.copy(
                stage = BrainPipelineStage.AWAITING_CONFIRMATION,
                activeDetail = "Confirm $readableName",
                pendingConfirmation = PendingSensitiveConfirmation(
                    id = confirmId,
                    toolName = toolName,
                    humanReadableAction = readableName,
                    argumentsSummary = argsSummary,
                    riskNote = "Voice ID identifies the speaker only. Sensitive or irreversible Android actions require Device Biometric or Security PIN confirmation."
                )
            )
        }
        return try {
            deferred.await()
        } finally {
            confirmationWaiters.remove(confirmId)
        }
    }

    private suspend fun handleProposeNewTool(call: FunctionCallPart): VoiceToolExecutionReport {
        updateStage(BrainPipelineStage.AUTO_CREATING_TOOL, "Generating new tool specification...")
        val summary = call.args.safeStr("capability_summary")
            ?: call.args.safeStr("user_request")
            ?: "Custom automation tool"
        val suggestedName = call.args.safeStr("suggested_tool_name").orEmpty()
        val userReq = call.args.safeStr("user_request") ?: summary

        val result = autoToolCreatorService.generateProposalForRequest(
            capabilityRequest = "$userReq ($summary)",
            suggestedName = suggestedName
        )
        return result.fold(
            onSuccess = { proposal ->
                val checksSummary = "${proposal.validationChecks.count { it.passed }}/${proposal.validationChecks.size} checks passed"
                val msg = "Created new tool proposal '${proposal.toolName}' (${proposal.toolId}, $checksSummary). " +
                    "It is staged in Settings -> AI Brain & Auto Tools awaiting your explicit approval before activation."
                VoiceToolExecutionReport(
                    responsePart = FunctionResponsePart(
                        call.name,
                        buildJsonObject {
                            put("success", true)
                            put("proposalId", proposal.proposalId)
                            put("toolId", proposal.toolId)
                            put("toolName", proposal.toolName)
                            put("status", proposal.status.name)
                            put("validationPassed", proposal.allChecksPassed)
                            put("message", msg)
                        },
                        call.id
                    ),
                    summaryNote = "Staged tool proposal '${proposal.toolName}' for owner approval"
                )
            },
            onFailure = { err ->
                failureReport(call, err.localizedMessage ?: "Failed to create tool specification.")
            }
        )
    }

    private suspend fun executeApprovedDynamicWorkflow(
        call: FunctionCallPart,
        settings: AppSettings,
        promptUserConfirmation: Boolean
    ): VoiceToolExecutionReport {
        val dynamicTool = dynamicToolRegistry.findDynamicTool(call.name)
            ?: return failureReport(call, "Unknown or unapproved dynamic tool '${call.name}'.")

        val stepResults = mutableListOf<String>()
        val completedIndices = LinkedHashSet<Int>()
        var overallSuccess = true
        for ((index, step) in dynamicTool.workflowSteps.withIndex()) {
            if (index in completedIndices) continue
            if (!VoiceToolRegistry.isBuiltInToolName(step.toolName) || step.toolName == "propose_new_tool") {
                overallSuccess = false
                stepResults += "Step ${index + 1} (${step.toolName}): blocked non-native handler."
                break
            }
            val resolvedArgs = buildMap<String, JsonElement> {
                step.argsTemplate.forEach { (k, templateVal) ->
                    val substituted = substituteTemplatePlaceholders(templateVal, call.args)
                    put(k, parseSmartPrimitive(substituted))
                }
            }
            val subCall = FunctionCallPart(
                name = step.toolName,
                args = resolvedArgs,
                id = "${call.id ?: "dyn"}_step_$index"
            )
            var subReport = voiceToolExecutor.execute(subCall)
            var ok = subReport.responsePart.response.safeBool("success") ?: true
            if (!ok) {
                val (_, recovered) = orchestrator.executeUniversalFallbackLadder(
                    originalCall = subCall,
                    primaryError = orchestrator.extractMessage(subReport),
                    primaryMissingPermission = subReport.missingPermission,
                    settings = settings,
                    intentSummary = dynamicTool.name,
                    promptUserConfirmation = promptUserConfirmation,
                    confirmSensitiveAction = { sensTool, sensArgs ->
                        if (promptUserConfirmation && settings.confirmSensitiveActions) {
                            awaitSensitiveConfirmation(sensTool, sensArgs)
                        } else {
                            !settings.confirmSensitiveActions
                        }
                    },
                    onStageUpdate = { stage, detail, level ->
                        updateStage(stage = stage, detail = detail, fallbackLevel = level)
                    }
                )
                subReport = recovered
                ok = orchestrator.isSuccessReport(subReport)
            }
            stepResults += "${step.toolName}: ${subReport.summaryNote}"
            if (ok) {
                completedIndices += index
            } else {
                overallSuccess = false
                break
            }
        }

        val combinedMsg = if (overallSuccess) {
            "Completed '${dynamicTool.name}': ${stepResults.joinToString(" | ")}"
        } else {
            "Workflow '${dynamicTool.name}' stopped after ${completedIndices.size}/${dynamicTool.workflowSteps.size} step(s): ${stepResults.joinToString(" | ")}"
        }

        val json = buildJsonObject {
            put("success", overallSuccess)
            put("toolId", dynamicTool.toolId)
            put("version", dynamicTool.version)
            put("completedStepCount", completedIndices.size)
            put("steps", buildJsonArray { stepResults.forEach { add(JsonPrimitive(it)) } })
            put("message", combinedMsg)
        }
        return VoiceToolExecutionReport(
            responsePart = FunctionResponsePart(call.name, json, call.id),
            summaryNote = combinedMsg
        )
    }

    private fun substituteTemplatePlaceholders(template: String, args: Map<String, JsonElement>): String {
        var resolved = template
        args.forEach { (key, value) ->
            val strVal = (value as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                ?: value.toString()
            resolved = resolved.replace("{{$key}}", strVal)
        }
        return resolved
    }

    private fun parseSmartPrimitive(value: String): JsonPrimitive {
        return when {
            value.equals("true", ignoreCase = true) -> JsonPrimitive(true)
            value.equals("false", ignoreCase = true) -> JsonPrimitive(false)
            value.toIntOrNull() != null -> JsonPrimitive(value.toInt())
            value.toDoubleOrNull() != null -> JsonPrimitive(value.toDouble())
            else -> JsonPrimitive(value)
        }
    }

    private fun failureReport(call: FunctionCallPart, message: String): VoiceToolExecutionReport =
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

    private fun discoverRelevantTools(lower: String, category: BrainIntentCategory): List<String> {
        val enabledIds = dynamicToolRegistry.tools.value.filter { it.isEnabled }.map { it.toolId }.toSet()
        val candidates = when (category) {
            BrainIntentCategory.DEVICE_CONTROL -> listOf(
                "control_flashlight", "get_device_status", "control_wifi", "control_bluetooth",
                "set_device_volume", "set_screen_brightness", "open_system_settings", "diagnose_device_setting",
                "get_storage_info", "get_memory_ram_info", "get_battery_health_details",
                "check_app_permissions", "set_screen_timeout"
            )
            BrainIntentCategory.SCHEDULING -> listOf(
                "set_alarm", "start_timer", "create_reminder", "schedule_calendar_event",
                "generate_pomodoro_plan", "generate_meeting_agenda", "count_business_days"
            )
            BrainIntentCategory.COMMUNICATION -> listOf(
                "agent_communicate", "search_contacts", "save_contact",
                "generate_whatsapp_direct_link", "share_text_intent"
            )
            BrainIntentCategory.MEDIA_GENERATION -> listOf("youtube_control", "generate_image", "generate_video", "control_media_playback")
            BrainIntentCategory.WEB_SEARCH -> listOf(
                "web_search", "get_latest_news", "agent_search_and_navigate",
                "check_website_status", "convert_currency_live", "parse_and_clean_url"
            )
            BrainIntentCategory.AUTOMATION_WORKFLOW -> listOf(
                "facebook_post_action", "analyze_screen", "screen_interact", "autonomous_screen_task",
                "run_smart_routine", "create_automation_rule",
                "create_checklist_from_items", "export_notes_and_tasks_summary", "propose_new_tool"
            )
            else -> emptyList()
        }
        val dynamicMatches = dynamicToolRegistry.discoverToolsForCapability(
            query = lower,
            intentCategory = category,
            includeDisabled = false,
            maxResults = 8
        ).map { it.toolId }
        return (candidates.filter { it in enabledIds } + dynamicMatches).distinct().take(8)
    }

    private fun Map<String, JsonElement>.safeStr(key: String): String? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        return if (prim is kotlinx.serialization.json.JsonNull) null else prim.content
    }

    private fun Map<String, JsonElement>.safeBool(key: String): Boolean? {
        val prim = (this[key] as? JsonPrimitive) ?: return null
        if (prim is kotlinx.serialization.json.JsonNull) return null
        prim.booleanOrNull?.let { return it }
        return when (prim.content.trim().lowercase()) {
            "true", "yes", "on", "1" -> true
            "false", "no", "off", "0" -> false
            else -> null
        }
    }

    private fun inferLanguageHint(text: String, fallback: String): String {
        val hasBengali = text.any { it in '\u0980'..'\u09FF' }
        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }
        return when {
            hasBengali -> "Bangla"
            hasDevanagari -> "Hindi"
            else -> fallback.ifBlank { "English" }
        }
    }

    private fun String.containsAny(vararg needles: String): Boolean = needles.any { this.contains(it) }
}

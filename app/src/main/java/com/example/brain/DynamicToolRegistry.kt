/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.brain

import android.Manifest
import android.content.Context
import android.util.Log
import com.example.device.permissions.PermissionInspector
import com.example.gemini.VoiceToolRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class PersistedToolRegistryState(
    val dynamicTools: List<DynamicToolDescriptor> = emptyList(),
    val disabledBuiltInIds: Set<String> = emptySet(),
    val builtInDescriptionOverrides: Map<String, String> = emptyMap(),
    val proposals: List<ToolCreationProposal> = emptyList(),
    val auditLog: List<ToolExecutionAuditEntry> = emptyList(),
    val diagnostics: List<ToolFailureDiagnostic> = emptyList(),
    val builtInVersionHistory: Map<String, List<ToolVersionSnapshot>> = emptyMap(),
    val metricsByToolId: Map<String, ToolMetricRecord> = emptyMap()
)

@Serializable
private data class ToolMetricRecord(
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val lastError: String? = null
)

@Singleton
class DynamicToolRegistry @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val lock = Any()
    private val storageFile: File = File(context.filesDir, "myra_dynamic_tool_registry.json")

    private val _tools = MutableStateFlow<List<DynamicToolDescriptor>>(emptyList())
    val tools: StateFlow<List<DynamicToolDescriptor>> = _tools.asStateFlow()

    private val _proposals = MutableStateFlow<List<ToolCreationProposal>>(emptyList())
    val proposals: StateFlow<List<ToolCreationProposal>> = _proposals.asStateFlow()

    private val _auditLog = MutableStateFlow<List<ToolExecutionAuditEntry>>(emptyList())
    val auditLog: StateFlow<List<ToolExecutionAuditEntry>> = _auditLog.asStateFlow()

    private val _diagnostics = MutableStateFlow<List<ToolFailureDiagnostic>>(emptyList())
    val diagnostics: StateFlow<List<ToolFailureDiagnostic>> = _diagnostics.asStateFlow()

    private var persistedState: PersistedToolRegistryState = PersistedToolRegistryState()

    init {
        loadFromDisk()
        rebuildAndPublish()
    }

    fun getTool(toolId: String): DynamicToolDescriptor? =
        _tools.value.firstOrNull { it.toolId == toolId }

    fun getBuiltInToolIds(): Set<String> =
        VoiceToolRegistry.builtInToolsInfo().map { it.name }.toSet()

    fun findDynamicTool(toolId: String): DynamicToolDescriptor? =
        synchronized(lock) {
            persistedState.dynamicTools.firstOrNull { it.toolId == toolId && it.isEnabled }
        }

    fun requiresSensitiveConfirmation(toolId: String): Boolean {
        val tool = getTool(toolId) ?: return false
        return tool.requiresConfirmation
    }

    fun refreshAvailability() {
        rebuildAndPublish()
    }

    /**
     * Universal tool capability discovery across all built-in + approved dynamic tools.
     * Ranks tools by capability tag overlap, tool ID/name match, description keywords,
     * intent category fit, and runtime availability.
     */
    fun discoverToolsForCapability(
        query: String,
        intentCategory: BrainIntentCategory? = null,
        includeDisabled: Boolean = false,
        maxResults: Int = 8
    ): List<DynamicToolDescriptor> {
        val cleanQuery = query.trim().lowercase()
        val stopWords = setOf(
            "to", "on", "in", "at", "of", "by", "or", "an", "as", "is", "it",
            "the", "and", "for", "with", "from", "this", "that", "into", "please", "myra"
        )
        val shortAllowList = setOf("ui", "bt", "ai", "vr", "ar", "pc", "os", "qr", "bd", "fx", "id", "db")
        val tokens = cleanQuery.split(Regex("[^\\p{L}\\p{N}_]+"))
            .filter { tok ->
                tok !in stopWords && (tok.length >= 3 || tok in shortAllowList)
            }
            .distinct()

        val pool = _tools.value.filter { includeDisabled || it.isEnabled }
        if (tokens.isEmpty() && intentCategory == null) {
            return pool.sortedByDescending { it.availabilityStatus == ToolAvailabilityStatus.READY }
                .take(maxResults)
        }

        return pool.mapNotNull { tool ->
            var score = 0
            val idLower = tool.toolId.lowercase()
            val nameLower = tool.name.lowercase()
            val descLower = tool.description.lowercase()
            val catLower = tool.category.lowercase()
            val capLower = tool.capabilities.map { it.lowercase() }

            if (cleanQuery.isNotEmpty()) {
                if (idLower == cleanQuery || nameLower == cleanQuery) score += 40
                if (idLower.contains(cleanQuery)) score += 18
                if (nameLower.contains(cleanQuery)) score += 16
                if (capLower.any { it == cleanQuery || it.contains(cleanQuery) }) score += 16
            }

            tokens.forEach { tok ->
                val idSegments = idLower.split('_')
                if (capLower.any { it == tok || it.contains(tok) }) score += 10
                if (idSegments.any { it == tok } || idLower.contains(tok)) score += 8
                if (nameLower.contains(tok)) score += 7
                if (descLower.contains(tok)) score += 4
                if (catLower.contains(tok)) score += 3
            }

            if (intentCategory != null) {
                val categoryBoostTools = when (intentCategory) {
                    BrainIntentCategory.DEVICE_CONTROL -> setOf(
                        "control_flashlight", "get_device_status", "control_wifi", "control_bluetooth",
                        "set_device_volume", "adjust_volume_step", "set_screen_brightness", "control_device_toggle",
                        "open_system_settings", "diagnose_device_setting", "control_media_playback", "lock_device",
                        "get_storage_info", "get_memory_ram_info", "get_battery_health_details",
                        "check_app_permissions", "set_screen_timeout", "play_sound_signal"
                    )
                    BrainIntentCategory.SCHEDULING -> setOf(
                        "set_alarm", "start_timer", "create_reminder", "list_reminders",
                        "list_alarms_and_timers", "schedule_calendar_event",
                        "generate_pomodoro_plan", "generate_meeting_agenda", "count_business_days"
                    )
                    BrainIntentCategory.COMMUNICATION -> setOf(
                        "agent_communicate", "search_contacts", "save_contact", "screen_interact",
                        "generate_whatsapp_direct_link", "share_text_intent"
                    )
                    BrainIntentCategory.MEDIA_GENERATION -> setOf("generate_image", "generate_video", "youtube_control")
                    BrainIntentCategory.WEB_SEARCH -> setOf(
                        "web_search", "get_latest_news", "agent_search_and_navigate",
                        "check_website_status", "convert_currency_live", "parse_and_clean_url"
                    )
                    BrainIntentCategory.AUTOMATION_WORKFLOW -> setOf(
                        "run_smart_routine", "create_automation_rule", "list_automation_rules", "propose_new_tool",
                        "autonomous_screen_task", "create_checklist_from_items", "export_notes_and_tasks_summary"
                    )
                    else -> emptySet()
                }
                if (tool.toolId in categoryBoostTools) score += 8
            }

            if (score <= 0) return@mapNotNull null
            if (tool.availabilityStatus == ToolAvailabilityStatus.READY) score += 4
            if (tool.availabilityStatus == ToolAvailabilityStatus.DISABLED) score -= 20
            if (tool.origin != ToolOrigin.BUILT_IN) score += 2
            tool to score
        }.sortedByDescending { it.second }
            .map { it.first }
            .take(maxResults.coerceAtLeast(1))
    }

    /**
     * Resolves compatible alternative tools when [failedToolId] is unavailable, disabled, or fails.
     * Supports universal cross-tool mapping without hardcoding app-only execution as the primary design.
     */
    fun findAlternativeTools(
        failedToolId: String,
        intentSummary: String = "",
        args: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap()
    ): List<DynamicToolDescriptor> {
        val currentTools = _tools.value
        val byId = currentTools.associateBy { it.toolId }
        val explicitAltIds = (byId[failedToolId]?.alternativeToolIds ?: alternativesForTool(failedToolId))
            .filter { it != failedToolId }

        val result = LinkedHashMap<String, DynamicToolDescriptor>()
        explicitAltIds.forEach { altId ->
            val desc = byId[altId]
            if (desc != null && desc.isEnabled && desc.toolId != "propose_new_tool") {
                result[desc.toolId] = desc
            }
        }

        val argValuesQuery = args.values.joinToString(" ") { v ->
            v.toString().trim('"')
        }
        val combinedQuery = listOf(
            failedToolId.replace('_', ' '),
            intentSummary,
            argValuesQuery
        ).filter { it.isNotBlank() }.joinToString(" ")

        discoverToolsForCapability(
            query = combinedQuery,
            includeDisabled = false,
            maxResults = 6
        ).forEach { candidate ->
            if (candidate.toolId != failedToolId && candidate.toolId != "propose_new_tool") {
                result.putIfAbsent(candidate.toolId, candidate)
            }
        }

        return result.values.toList()
    }

    fun setToolEnabled(toolId: String, enabled: Boolean) {
        synchronized(lock) {
            val isBuiltIn = VoiceToolRegistry.isBuiltInToolName(toolId)
            persistedState = if (isBuiltIn) {
                val updatedDisabled = if (enabled) {
                    persistedState.disabledBuiltInIds - toolId
                } else {
                    persistedState.disabledBuiltInIds + toolId
                }
                persistedState.copy(disabledBuiltInIds = updatedDisabled)
            } else {
                val updatedDynamic = persistedState.dynamicTools.map { t ->
                    if (t.toolId == toolId) {
                        t.copy(
                            isEnabled = enabled,
                            availabilityStatus = if (enabled) ToolAvailabilityStatus.READY else ToolAvailabilityStatus.DISABLED,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    } else t
                }
                persistedState.copy(dynamicTools = updatedDynamic)
            }
            saveToDiskLocked()
        }
        rebuildAndPublish()
    }

    fun removeDynamicTool(toolId: String): Boolean {
        if (VoiceToolRegistry.isBuiltInToolName(toolId)) return false
        val removed = synchronized(lock) {
            val before = persistedState.dynamicTools.size
            val next = persistedState.dynamicTools.filterNot { it.toolId == toolId }
            if (next.size == before) {
                false
            } else {
                persistedState = persistedState.copy(dynamicTools = next)
                saveToDiskLocked()
                true
            }
        }
        if (removed) rebuildAndPublish()
        return removed
    }

    fun stageProposal(proposal: ToolCreationProposal): ToolCreationProposal {
        val checks = AutoToolValidator.validateProposal(proposal, getBuiltInToolIds())
        val passed = checks.isNotEmpty() && checks.all { it.passed }
        val verifiedProposal = proposal.copy(
            toolId = AutoToolValidator.sanitizeToolId(proposal.toolId),
            validationChecks = checks,
            allChecksPassed = passed,
            status = ProposalStatus.PENDING_APPROVAL
        )
        synchronized(lock) {
            val next = listOf(verifiedProposal) +
                persistedState.proposals.filterNot { it.proposalId == verifiedProposal.proposalId }
            persistedState = persistedState.copy(proposals = next.take(40))
            saveToDiskLocked()
        }
        rebuildAndPublish()
        return verifiedProposal
    }

    fun approveAndRegisterProposal(proposalId: String): Result<DynamicToolDescriptor> {
        val proposal = synchronized(lock) {
            persistedState.proposals.firstOrNull { it.proposalId == proposalId }
        } ?: return Result.failure(IllegalArgumentException("Tool proposal not found."))

        val checks = AutoToolValidator.validateProposal(proposal, getBuiltInToolIds())
        if (checks.any { !it.passed }) {
            val failedSummary = checks.filterNot { it.passed }.joinToString("; ") { "${it.checkName}: ${it.detail}" }
            return Result.failure(IllegalStateException("Proposal failed automated validation: $failedSummary"))
        }
        val safeId = AutoToolValidator.sanitizeToolId(proposal.toolId)
        if (VoiceToolRegistry.isBuiltInToolName(safeId)) {
            return Result.failure(IllegalStateException("Cannot overwrite built-in tool '$safeId'."))
        }

        val registered = synchronized(lock) {
            val now = System.currentTimeMillis()
            val existing = persistedState.dynamicTools.firstOrNull { it.toolId == safeId }
            val nextVersion = (existing?.version ?: 0) + 1
            val history = if (existing != null) {
                existing.versionHistory + ToolVersionSnapshot(
                    version = existing.version,
                    description = existing.description,
                    parameters = existing.parameters,
                    workflowSteps = existing.workflowSteps,
                    kotlinSnippet = existing.kotlinCode,
                    updatedAtMillis = existing.updatedAtMillis,
                    changeNote = "Replaced by approved update v$nextVersion"
                )
            } else {
                emptyList()
            }

            val descriptor = DynamicToolDescriptor(
                toolId = safeId,
                name = proposal.toolName,
                description = proposal.description,
                category = proposal.category.ifBlank { "Auto-Created Workflows" },
                parameters = proposal.parameters,
                requiredPermissions = proposal.requiredPermissions,
                requiresConfirmation = proposal.requiresConfirmation,
                isEnabled = true,
                availabilityStatus = computeAvailabilityForPermissions(proposal.requiredPermissions, enabled = true),
                origin = ToolOrigin.AUTO_CREATED_WORKFLOW,
                version = nextVersion,
                versionHistory = history.takeLast(10),
                workflowSteps = proposal.workflowSteps,
                kotlinCode = proposal.kotlinCode,
                successCount = existing?.successCount ?: 0,
                failureCount = existing?.failureCount ?: 0,
                createdAtMillis = existing?.createdAtMillis ?: now,
                updatedAtMillis = now
            )

            val updatedDynamic = listOf(descriptor) +
                persistedState.dynamicTools.filterNot { it.toolId == safeId }
            val updatedProposals = persistedState.proposals.map { p ->
                if (p.proposalId == proposalId) {
                    p.copy(
                        status = ProposalStatus.APPROVED,
                        validationChecks = checks,
                        allChecksPassed = true
                    )
                } else p
            }
            persistedState = persistedState.copy(
                dynamicTools = updatedDynamic,
                proposals = updatedProposals
            )
            saveToDiskLocked()
            descriptor
        }
        rebuildAndPublish()
        return Result.success(registered)
    }

    fun rejectProposal(proposalId: String) {
        synchronized(lock) {
            persistedState = persistedState.copy(
                proposals = persistedState.proposals.map { p ->
                    if (p.proposalId == proposalId) p.copy(status = ProposalStatus.REJECTED) else p
                }
            )
            saveToDiskLocked()
        }
        rebuildAndPublish()
    }

    fun deleteProposal(proposalId: String) {
        synchronized(lock) {
            persistedState = persistedState.copy(
                proposals = persistedState.proposals.filterNot { it.proposalId == proposalId }
            )
            saveToDiskLocked()
        }
        rebuildAndPublish()
    }

    fun rollbackToolVersion(toolId: String, targetVersion: Int): Result<DynamicToolDescriptor> {
        val result = synchronized(lock) {
            val now = System.currentTimeMillis()
            val dynamic = persistedState.dynamicTools.firstOrNull { it.toolId == toolId }
            if (dynamic != null) {
                val target = dynamic.versionHistory.firstOrNull { it.version == targetVersion }
                    ?: return@synchronized Result.failure<DynamicToolDescriptor>(
                        IllegalArgumentException("Version v$targetVersion not found for '$toolId'.")
                    )
                val nextVersion = dynamic.version + 1
                val updatedHistory = dynamic.versionHistory + ToolVersionSnapshot(
                    version = dynamic.version,
                    description = dynamic.description,
                    parameters = dynamic.parameters,
                    workflowSteps = dynamic.workflowSteps,
                    kotlinSnippet = dynamic.kotlinCode,
                    updatedAtMillis = dynamic.updatedAtMillis,
                    changeNote = "Rolled back from v${dynamic.version} to v$targetVersion"
                )
                val updated = dynamic.copy(
                    description = target.description,
                    parameters = target.parameters,
                    workflowSteps = target.workflowSteps,
                    kotlinCode = target.kotlinSnippet,
                    version = nextVersion,
                    versionHistory = updatedHistory.takeLast(10),
                    updatedAtMillis = now
                )
                persistedState = persistedState.copy(
                    dynamicTools = persistedState.dynamicTools.map { if (it.toolId == toolId) updated else it }
                )
                saveToDiskLocked()
                return@synchronized Result.success(updated)
            }

            // Built-in description override rollback
            val history = persistedState.builtInVersionHistory[toolId].orEmpty()
            val target = history.firstOrNull { it.version == targetVersion }
                ?: return@synchronized Result.failure(IllegalArgumentException("Built-in snapshot v$targetVersion not found."))
            val updatedOverrides = persistedState.builtInDescriptionOverrides.toMutableMap()
            updatedOverrides[toolId] = target.description
            persistedState = persistedState.copy(builtInDescriptionOverrides = updatedOverrides)
            saveToDiskLocked()
            Result.success(
                DynamicToolDescriptor(
                    toolId = toolId,
                    name = formatToolDisplayName(toolId),
                    description = target.description,
                    version = target.version
                )
            )
        }
        rebuildAndPublish()
        return result
    }

    fun applySelfImprovementDescription(
        toolId: String,
        improvedDescription: String,
        diagnosticId: String? = null
    ): Boolean {
        val clean = improvedDescription.trim()
        if (clean.length < 16) return false
        val applied = synchronized(lock) {
            val now = System.currentTimeMillis()
            val dynamic = persistedState.dynamicTools.firstOrNull { it.toolId == toolId }
            if (dynamic != null) {
                val snapshot = ToolVersionSnapshot(
                    version = dynamic.version,
                    description = dynamic.description,
                    parameters = dynamic.parameters,
                    workflowSteps = dynamic.workflowSteps,
                    kotlinSnippet = dynamic.kotlinCode,
                    updatedAtMillis = dynamic.updatedAtMillis,
                    changeNote = "Before self-improvement update"
                )
                val updated = dynamic.copy(
                    description = clean,
                    version = dynamic.version + 1,
                    versionHistory = (dynamic.versionHistory + snapshot).takeLast(10),
                    availabilityStatus = ToolAvailabilityStatus.READY,
                    updatedAtMillis = now
                )
                persistedState = persistedState.copy(
                    dynamicTools = persistedState.dynamicTools.map { if (it.toolId == toolId) updated else it },
                    diagnostics = markDiagnosticResolvedLocked(persistedState.diagnostics, diagnosticId, toolId)
                )
                saveToDiskLocked()
                true
            } else if (VoiceToolRegistry.isBuiltInToolName(toolId)) {
                val builtIn = VoiceToolRegistry.builtInToolsInfo().firstOrNull { it.name == toolId }
                val existingHistory = persistedState.builtInVersionHistory[toolId].orEmpty()
                val prevDesc = persistedState.builtInDescriptionOverrides[toolId] ?: builtIn?.description.orEmpty()
                val nextVer = existingHistory.size + 1
                val updatedHistoryMap = persistedState.builtInVersionHistory.toMutableMap()
                updatedHistoryMap[toolId] = (existingHistory + ToolVersionSnapshot(
                    version = nextVer,
                    description = prevDesc,
                    updatedAtMillis = now,
                    changeNote = "Built-in description before self-improvement"
                )).takeLast(10)
                val updatedOverrides = persistedState.builtInDescriptionOverrides.toMutableMap()
                updatedOverrides[toolId] = clean
                persistedState = persistedState.copy(
                    builtInDescriptionOverrides = updatedOverrides,
                    builtInVersionHistory = updatedHistoryMap,
                    diagnostics = markDiagnosticResolvedLocked(persistedState.diagnostics, diagnosticId, toolId)
                )
                saveToDiskLocked()
                true
            } else {
                false
            }
        }
        if (applied) rebuildAndPublish()
        return applied
    }

    fun recordExecutionAudit(
        toolId: String,
        intentSummary: String,
        argumentsSummary: String,
        success: Boolean,
        resultSummary: String,
        errorMessage: String? = null,
        durationMs: Long = 0L,
        requiresConfirmation: Boolean = false,
        confirmationStatus: String = "AUTO",
        fallbackLevel: FallbackLevel? = null
    ) {
        synchronized(lock) {
            val now = System.currentTimeMillis()
            val entry = ToolExecutionAuditEntry(
                id = UUID.randomUUID().toString(),
                toolId = toolId,
                toolName = formatToolDisplayName(toolId),
                intentSummary = intentSummary.take(140),
                argumentsSummary = argumentsSummary.take(240),
                success = success,
                resultSummary = resultSummary.take(260),
                errorMessage = errorMessage?.take(220),
                durationMs = durationMs.coerceAtLeast(0L),
                requiresConfirmation = requiresConfirmation,
                confirmationStatus = confirmationStatus,
                fallbackLevel = fallbackLevel,
                timestampMillis = now
            )
            val prevMetric = persistedState.metricsByToolId[toolId] ?: ToolMetricRecord()
            val nextMetric = if (success) {
                prevMetric.copy(successCount = prevMetric.successCount + 1)
            } else {
                prevMetric.copy(
                    failureCount = prevMetric.failureCount + 1,
                    lastError = errorMessage ?: resultSummary
                )
            }
            val nextMetrics = persistedState.metricsByToolId.toMutableMap()
            nextMetrics[toolId] = nextMetric

            val updatedDiagnostics = if (!success) {
                val diag = ToolFailureDiagnostic(
                    id = UUID.randomUUID().toString(),
                    toolId = toolId,
                    errorSummary = (errorMessage ?: resultSummary).take(220),
                    suggestedDescriptionImprovement = buildDeterministicRecoveryHint(toolId, errorMessage ?: resultSummary),
                    suggestedNewToolName = if (toolId !in getBuiltInToolIds() && persistedState.dynamicTools.none { it.toolId == toolId }) {
                        formatToolDisplayName(toolId)
                    } else "",
                    resolved = false,
                    timestampMillis = now
                )
                (listOf(diag) + persistedState.diagnostics).take(50)
            } else {
                persistedState.diagnostics
            }

            persistedState = persistedState.copy(
                auditLog = (listOf(entry) + persistedState.auditLog).take(200),
                metricsByToolId = nextMetrics,
                diagnostics = updatedDiagnostics
            )
            saveToDiskLocked()
        }
        rebuildAndPublish()
    }

    fun clearAuditLog() {
        synchronized(lock) {
            persistedState = persistedState.copy(auditLog = emptyList())
            saveToDiskLocked()
        }
        rebuildAndPublish()
    }

    fun dismissDiagnostic(diagnosticId: String) {
        synchronized(lock) {
            persistedState = persistedState.copy(
                diagnostics = persistedState.diagnostics.filterNot { it.id == diagnosticId }
            )
            saveToDiskLocked()
        }
        rebuildAndPublish()
    }

    private fun markDiagnosticResolvedLocked(
        list: List<ToolFailureDiagnostic>,
        diagnosticId: String?,
        toolId: String
    ): List<ToolFailureDiagnostic> = list.map { d ->
        if ((diagnosticId != null && d.id == diagnosticId) || d.toolId == toolId) {
            d.copy(resolved = true)
        } else d
    }

    private fun rebuildAndPublish() {
        val snapshot = synchronized(lock) { persistedState }

        val builtInDescriptors = VoiceToolRegistry.builtInToolsInfo().map { info ->
            val perms = requiredPermissionsForBuiltIn(info.name)
            val isEnabled = info.name !in snapshot.disabledBuiltInIds
            val metrics = snapshot.metricsByToolId[info.name]
            val versions = snapshot.builtInVersionHistory[info.name].orEmpty()
            val status = when {
                !isEnabled -> ToolAvailabilityStatus.DISABLED
                (metrics?.failureCount ?: 0) >= 3 && (metrics?.failureCount ?: 0) > (metrics?.successCount ?: 0) ->
                    ToolAvailabilityStatus.ERROR_DEGRADED
                else -> computeAvailabilityForPermissions(perms, enabled = true)
            }
            DynamicToolDescriptor(
                toolId = info.name,
                name = formatToolDisplayName(info.name),
                description = snapshot.builtInDescriptionOverrides[info.name] ?: info.description,
                category = categoryForTool(info.name),
                parameters = info.parameters,
                requiredPermissions = perms,
                requiresConfirmation = info.name in SENSITIVE_CONFIRMATION_TOOLS,
                isEnabled = isEnabled,
                availabilityStatus = status,
                origin = ToolOrigin.BUILT_IN,
                version = versions.size + 1,
                versionHistory = versions,
                successCount = metrics?.successCount ?: 0,
                failureCount = metrics?.failureCount ?: 0,
                lastError = metrics?.lastError,
                errorRecoveryHint = metrics?.lastError?.let { buildDeterministicRecoveryHint(info.name, it) },
                capabilities = capabilitiesForTool(info.name),
                alternativeToolIds = alternativesForTool(info.name)
            )
        }

        val dynamicDescriptors = snapshot.dynamicTools.map { dyn ->
            val metrics = snapshot.metricsByToolId[dyn.toolId]
            val status = when {
                !dyn.isEnabled -> ToolAvailabilityStatus.DISABLED
                (metrics?.failureCount ?: dyn.failureCount) >= 3 &&
                    (metrics?.failureCount ?: dyn.failureCount) > (metrics?.successCount ?: dyn.successCount) ->
                    ToolAvailabilityStatus.ERROR_DEGRADED
                else -> computeAvailabilityForPermissions(dyn.requiredPermissions, enabled = true)
            }
            val derivedCaps = dyn.capabilities.ifEmpty {
                (listOf(dyn.toolId.replace('_', ' '), dyn.category) +
                    dyn.workflowSteps.flatMap { capabilitiesForTool(it.toolName) })
                    .distinct()
            }
            val derivedAlts = dyn.alternativeToolIds.ifEmpty {
                dyn.workflowSteps.map { it.toolName }.distinct()
            }
            dyn.copy(
                availabilityStatus = status,
                successCount = metrics?.successCount ?: dyn.successCount,
                failureCount = metrics?.failureCount ?: dyn.failureCount,
                lastError = metrics?.lastError ?: dyn.lastError,
                capabilities = derivedCaps,
                alternativeToolIds = derivedAlts
            )
        }

        VoiceToolRegistry.syncDynamicConfiguration(
            approvedDynamicTools = dynamicDescriptors,
            disabledBuiltIns = snapshot.disabledBuiltInIds,
            descriptionOverrides = snapshot.builtInDescriptionOverrides
        )

        _tools.value = builtInDescriptors + dynamicDescriptors
        _proposals.value = snapshot.proposals
        _auditLog.value = snapshot.auditLog
        _diagnostics.value = snapshot.diagnostics
    }

    private fun computeAvailabilityForPermissions(
        permissions: List<String>,
        enabled: Boolean
    ): ToolAvailabilityStatus {
        if (!enabled) return ToolAvailabilityStatus.DISABLED
        if (permissions.isEmpty()) return ToolAvailabilityStatus.READY
        val missing = permissions.any { perm ->
            when {
                perm.equals("ACCESSIBILITY", true) -> !PermissionInspector.isAccessibilityServiceEnabled(context)
                perm.equals("DND", true) -> !PermissionInspector.isDndAccessGranted(context)
                perm.equals("DEVICE_ADMIN", true) -> !PermissionInspector.isDeviceAdminActive(context)
                perm.equals("OVERLAY", true) -> !PermissionInspector.isOverlayPermissionGranted(context)
                perm == Manifest.permission.RECORD_AUDIO -> !PermissionInspector.isMicGranted(context)
                perm == Manifest.permission.READ_CONTACTS -> !PermissionInspector.isReadContactsGranted(context)
                perm == Manifest.permission.WRITE_CONTACTS -> !PermissionInspector.isWriteContactsGranted(context)
                perm == Manifest.permission.CALL_PHONE -> !PermissionInspector.isCallPhoneGranted(context)
                perm == Manifest.permission.BLUETOOTH_CONNECT -> !PermissionInspector.isBluetoothConnectGranted(context)
                perm == Manifest.permission.ACCESS_FINE_LOCATION -> !PermissionInspector.isLocationGranted(context)
                else -> false
            }
        }
        return if (missing) ToolAvailabilityStatus.MISSING_PERMISSION else ToolAvailabilityStatus.READY
    }

    private fun requiredPermissionsForBuiltIn(toolName: String): List<String> = when (toolName) {
        "control_bluetooth" -> if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT)
        } else emptyList()
        "agent_communicate" -> listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
        "save_contact" -> listOf(Manifest.permission.WRITE_CONTACTS)
        "agent_search_and_navigate" -> listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        "lock_device" -> listOf("DEVICE_ADMIN", "ACCESSIBILITY")
        "analyze_screen", "screen_interact", "autonomous_screen_task", "facebook_post_action", "youtube_control" -> listOf("ACCESSIBILITY")
        "control_device_toggle" -> listOf("DND")
        else -> emptyList()
    }

    private fun categoryForTool(toolName: String): String = when (toolName) {
        "control_flashlight", "get_device_status", "control_wifi", "control_bluetooth",
        "set_device_volume", "adjust_volume_step", "set_screen_brightness", "vibrate_device",
        "lock_device", "control_device_toggle", "control_media_playback", "configure_low_battery_alert",
        "diagnose_device_setting" ->
            "Device Controls"
        "get_storage_info", "get_memory_ram_info", "get_device_hardware_info", "get_display_info",
        "list_available_sensors", "get_installed_app_details", "check_app_permissions",
        "get_battery_health_details", "set_screen_timeout", "play_sound_signal" ->
            "Device & Hardware"
        "create_reminder", "list_reminders", "cancel_reminder", "set_alarm",
        "start_timer", "list_alarms_and_timers", "cancel_alarm_or_timer", "schedule_calendar_event" ->
            "Alarms, Timers & Schedule"
        "web_search", "search_web", "get_latest_news", "calculate_or_convert" ->
            "Web Knowledge & Utility"
        "calculate_bmi", "calculate_loan_emi", "calculate_tip_and_split", "calculate_discount_price",
        "calculate_age_exact", "calculate_date_difference", "world_clock_convert", "count_business_days",
        "calculate_gpa_cgpa", "calculate_compound_interest", "roll_dice_or_pick_random",
        "convert_unix_timestamp", "calculate_fuel_trip_cost", "convert_currency_live" ->
            "Finance, Health & Life"
        "analyze_text_stats", "transform_text_case", "find_and_replace_text", "deduplicate_and_sort_lines",
        "generate_pomodoro_plan", "create_checklist_from_items", "export_notes_and_tasks_summary",
        "convert_number_words", "generate_meeting_agenda", "convert_bengali_english_digits" ->
            "Productivity & Writing"
        "generate_secure_password", "generate_uuid_batch", "compute_text_hash", "encode_decode_base64",
        "encode_decode_url", "format_or_validate_json", "decode_jwt_claims", "test_regex_pattern",
        "convert_number_base", "convert_color_codes" ->
            "Developer & Security"
        "parse_and_clean_url", "generate_whatsapp_direct_link", "share_text_intent",
        "open_play_store_search", "check_website_status", "generate_qr_payload" ->
            "Web, Links & Sharing"
        "open_app", "screen_interact", "analyze_screen", "autonomous_screen_task", "facebook_post_action",
        "manage_social_automation", "youtube_control", "manage_clipboard" ->
            "Screen & App Automation"
        "generate_image", "generate_video" ->
            "Media Creation"
        "propose_new_tool" ->
            "Auto Tool Engine"
        else -> "Assistant & Routines"
    }

    private fun capabilitiesForTool(toolName: String): List<String> = when (toolName) {
        "control_flashlight" -> listOf("flashlight", "torch", "light", "flash", "toggle")
        "get_device_status" -> listOf("status", "battery", "percentage", "charging", "level", "info", "check", "wifi", "bluetooth", "network", "volume", "brightness", "time", "date", "diagnostics")
        "control_wifi" -> listOf("wifi", "wi-fi", "internet", "network", "wireless", "toggle")
        "control_bluetooth" -> listOf("bluetooth", "bt", "wireless", "audio_device", "toggle")
        "set_device_volume", "adjust_volume_step" -> listOf("volume", "audio", "sound", "mute", "louder", "quieter", "media_volume", "ring")
        "set_screen_brightness" -> listOf("brightness", "display", "screen_light", "dim", "bright")
        "vibrate_device" -> listOf("vibrate", "haptic", "vibration")
        "lock_device" -> listOf("lock", "screen_lock", "sleep")
        "control_device_toggle" -> listOf("toggle", "flashlight", "wifi", "bluetooth", "dnd", "silent", "vibrate", "auto_brightness", "auto_rotate", "dark_mode", "hotspot", "location", "airplane", "battery_saver", "nfc")
        "control_media_playback" -> listOf("media", "music", "video", "play", "pause", "next", "previous", "stop")
        "open_app" -> listOf("launch", "open", "app", "application", "start")
        "find_installed_apps" -> listOf("apps", "installed", "package", "search_apps")
        "open_system_settings" -> listOf("settings", "preferences", "android_settings", "panel", "permissions")
        "diagnose_device_setting" -> listOf("diagnose", "troubleshoot", "fix_setting", "settings", "no_sound", "battery_drain", "wifi_issue", "bluetooth_issue", "permissions")
        "web_search" -> listOf("search", "web", "google", "lookup", "facts", "weather", "answer", "internet")
        "get_latest_news" -> listOf("news", "headlines", "breaking", "current_events", "updates")
        "agent_search_and_navigate" -> listOf("navigate", "maps", "directions", "url", "browser", "youtube_search", "play_music")
        "youtube_control" -> listOf("youtube", "video", "song", "play_video", "watch", "skip_ad", "shorts", "fullscreen")
        "search_contacts" -> listOf("contacts", "phonebook", "number", "lookup_contact")
        "save_contact" -> listOf("save_contact", "add_contact", "new_contact", "create_contact", "phonebook", "contacts")
        "agent_communicate" -> listOf("call", "phone", "sms", "text", "whatsapp", "email", "message")
        "analyze_screen" -> listOf("screen", "ui", "read_screen", "inspect", "ocr", "elements", "buttons", "accessibility", "verify")
        "screen_interact" -> listOf("touch", "click", "tap", "scroll", "swipe", "type", "input", "back", "home", "recents", "ui_control", "accessibility")
        "autonomous_screen_task" -> listOf("autonomous", "visual_navigation", "universal_ui", "scroll_and_find", "gemini_vision", "multi_step_ui", "screen_control")
        "facebook_post_action" -> listOf("facebook", "social", "post", "like", "comment", "share")
        "create_reminder", "list_reminders", "cancel_reminder" -> listOf("reminder", "remind", "schedule", "task")
        "set_alarm", "start_timer", "list_alarms_and_timers", "cancel_alarm_or_timer" -> listOf("alarm", "timer", "clock", "countdown", "wake")
        "schedule_calendar_event" -> listOf("calendar", "meeting", "event", "appointment")
        "calculate_or_convert" -> listOf("math", "calculate", "convert", "unit", "percentage", "area", "bigha", "katha", "shotok", "decimal", "sqft", "sqm", "acre", "hisab")
        "manage_clipboard" -> listOf("clipboard", "copy", "paste")
        "run_smart_routine" -> listOf("routine", "focus", "sleep", "battery_saver", "morning", "driving", "workflow")
        "generate_image" -> listOf("image", "photo", "picture", "draw", "illustration")
        "generate_video" -> listOf("video", "clip", "animation", "movie")
        // 50 Extended Tools Capabilities
        "get_storage_info" -> listOf("storage", "space", "disk", "free_space", "rom", "gb", "memory")
        "get_memory_ram_info" -> listOf("ram", "memory", "heap", "low_memory", "performance")
        "get_device_hardware_info" -> listOf("hardware", "cpu", "model", "android_version", "uptime", "specs", "abi")
        "get_display_info" -> listOf("display", "screen_resolution", "dpi", "refresh_rate", "hz", "orientation")
        "list_available_sensors" -> listOf("sensors", "accelerometer", "gyroscope", "magnetometer", "light_sensor", "proximity")
        "get_installed_app_details" -> listOf("app_info", "app_version", "package_name", "target_sdk")
        "check_app_permissions" -> listOf("permissions", "audit", "mic_permission", "accessibility_status", "dnd_status")
        "get_battery_health_details" -> listOf("battery_health", "battery_temperature", "voltage", "charging_source")
        "set_screen_timeout" -> listOf("screen_timeout", "sleep_timeout", "auto_lock", "display_timeout")
        "play_sound_signal" -> listOf("sound", "beep", "chime", "ping", "speaker_test", "sos_tone", "alert_sound")
        "calculate_bmi" -> listOf("bmi", "body_mass_index", "weight", "height", "health", "fitness", "ojon")
        "calculate_loan_emi" -> listOf("emi", "loan", "mortgage", "installment", "interest", "finance", "kisti")
        "calculate_tip_and_split" -> listOf("tip", "split_bill", "restaurant", "vat", "share_cost")
        "calculate_discount_price" -> listOf("discount", "sale_price", "coupon", "savings", "shopping", "char")
        "calculate_age_exact" -> listOf("age", "birthday", "dob", "years_old", "countdown", "boyosh", "jonmodin")
        "calculate_date_difference" -> listOf("date_diff", "days_between", "calendar_math", "offset_date", "tarikh")
        "world_clock_convert" -> listOf("world_clock", "timezone", "time_convert", "city_time", "utc", "dhaka", "chattogram", "london", "shomoy", "somoy")
        "count_business_days" -> listOf("business_days", "workdays", "weekends", "office_days", "working_days")
        "calculate_gpa_cgpa" -> listOf("gpa", "cgpa", "grades", "university", "ssc", "hsc", "score", "result")
        "calculate_compound_interest" -> listOf("compound_interest", "dps", "fdr", "savings", "investment", "maturity", "munafa")
        "analyze_text_stats" -> listOf("word_count", "character_count", "reading_time", "text_stats")
        "transform_text_case" -> listOf("uppercase", "lowercase", "title_case", "camel_case", "snake_case", "case_convert")
        "find_and_replace_text" -> listOf("find_replace", "substitute", "regex_replace", "text_edit")
        "deduplicate_and_sort_lines" -> listOf("sort", "dedupe", "unique_lines", "alphabetize", "clean_list")
        "generate_pomodoro_plan" -> listOf("pomodoro", "study_plan", "focus_timer", "deep_work")
        "create_checklist_from_items" -> listOf("checklist", "batch_tasks", "bulk_notes", "todo_list")
        "export_notes_and_tasks_summary" -> listOf("export", "summary", "markdown", "tasks_report", "notes_digest")
        "convert_number_words" -> listOf("number_to_words", "lakh", "crore", "bangla_digits", "spell_number", "koti")
        "generate_meeting_agenda" -> listOf("meeting_agenda", "agenda", "schedule_plan", "timebox")
        "convert_bengali_english_digits" -> listOf("bangla_digits", "bengali_numbers", "english_digits", "numerals", "shongkha")
        "generate_secure_password" -> listOf("password", "security", "random_password", "strong_password")
        "generate_uuid_batch" -> listOf("uuid", "guid", "unique_id")
        "compute_text_hash" -> listOf("hash", "sha256", "sha512", "md5", "checksum", "digest")
        "encode_decode_base64" -> listOf("base64", "encode", "decode")
        "encode_decode_url" -> listOf("url_encode", "url_decode", "percent_encode")
        "format_or_validate_json" -> listOf("json", "pretty_print", "minify", "validate_json")
        "decode_jwt_claims" -> listOf("jwt", "token", "claims", "expiry", "auth_debug")
        "test_regex_pattern" -> listOf("regex", "regular_expression", "pattern_match")
        "convert_number_base" -> listOf("binary", "hex", "octal", "decimal", "radix", "base_convert")
        "convert_color_codes" -> listOf("color", "hex_color", "rgb", "hsl", "contrast")
        "roll_dice_or_pick_random" -> listOf("dice", "coin_flip", "random", "pick", "shuffle", "lottery", "ludo", "toss")
        "convert_unix_timestamp" -> listOf("unix", "epoch", "timestamp", "iso_date")
        "parse_and_clean_url" -> listOf("clean_url", "strip_utm", "fbclid", "parse_url", "link")
        "generate_whatsapp_direct_link" -> listOf("whatsapp_link", "wa_me", "direct_chat", "whatsapp")
        "share_text_intent" -> listOf("share", "share_sheet", "send_to_app", "export_text")
        "open_play_store_search" -> listOf("play_store", "install_app", "search_store", "download_app")
        "calculate_fuel_trip_cost" -> listOf("fuel_cost", "mileage", "trip_cost", "petrol", "diesel", "octane", "tel")
        "check_website_status" -> listOf("website_status", "ping", "uptime", "http_status", "latency")
        "convert_currency_live" -> listOf("currency", "exchange_rate", "usd", "bdt", "eur", "forex", "taka", "dollar", "fx")
        "generate_qr_payload" -> listOf("qr", "qr_code", "qr_payload", "wifi_qr", "vcard_qr")
        else -> toolName.split('_').filter { it.length >= 2 }
    }

    private fun alternativesForTool(toolName: String): List<String> = when (toolName) {
        "control_wifi" -> listOf("control_device_toggle", "diagnose_device_setting", "open_system_settings")
        "control_bluetooth" -> listOf("control_device_toggle", "diagnose_device_setting", "open_system_settings")
        "control_flashlight" -> listOf("control_device_toggle")
        "set_device_volume" -> listOf("adjust_volume_step", "diagnose_device_setting", "open_system_settings")
        "adjust_volume_step" -> listOf("set_device_volume", "diagnose_device_setting", "open_system_settings")
        "set_screen_brightness" -> listOf("control_device_toggle", "diagnose_device_setting", "open_system_settings")
        "control_device_toggle" -> listOf("control_wifi", "control_bluetooth", "control_flashlight", "open_system_settings")
        "diagnose_device_setting" -> listOf("check_app_permissions", "open_system_settings", "get_device_status")
        "youtube_control" -> listOf("agent_search_and_navigate", "control_media_playback", "autonomous_screen_task", "open_app")
        "control_media_playback" -> listOf("youtube_control", "agent_search_and_navigate")
        "web_search" -> listOf("agent_search_and_navigate", "get_latest_news", "check_website_status")
        "get_latest_news" -> listOf("web_search")
        "open_app" -> listOf("find_installed_apps", "get_installed_app_details", "open_play_store_search")
        "find_installed_apps" -> listOf("get_installed_app_details", "open_play_store_search")
        "agent_search_and_navigate" -> listOf("web_search", "youtube_control", "open_app")
        "agent_communicate" -> listOf("generate_whatsapp_direct_link", "search_contacts", "open_app")
        "save_contact" -> listOf("autonomous_screen_task", "open_app")
        "lock_device" -> listOf("open_system_settings")
        "facebook_post_action" -> listOf("open_app", "autonomous_screen_task", "screen_interact")
        "screen_interact" -> listOf("autonomous_screen_task")
        "calculate_or_convert" -> listOf("convert_currency_live", "calculate_compound_interest")
        "get_battery_health_details" -> listOf("get_device_status")
        "check_app_permissions" -> listOf("diagnose_device_setting", "open_system_settings")
        "get_installed_app_details" -> listOf("find_installed_apps", "open_play_store_search")
        "convert_currency_live" -> listOf("calculate_or_convert", "web_search")
        "check_website_status" -> listOf("web_search", "parse_and_clean_url")
        "export_notes_and_tasks_summary" -> listOf("get_daily_briefing", "share_text_intent")
        "create_checklist_from_items" -> listOf("manage_personal_tasks", "create_reminder")
        "generate_pomodoro_plan" -> listOf("start_timer", "manage_personal_tasks")
        "generate_whatsapp_direct_link" -> listOf("agent_communicate", "share_text_intent")
        "set_screen_timeout" -> listOf("open_system_settings", "diagnose_device_setting")
        else -> emptyList()
    }

    private fun formatToolDisplayName(toolId: String): String =
        toolId.split('_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercaseChar() } }

    private fun buildDeterministicRecoveryHint(toolId: String, err: String): String {
        val lower = err.lowercase()
        return when {
            "permission" in lower || "denied" in lower || "accessibility" in lower ->
                "Missing Android permission or system service for '$toolId'. Direct user to Permissions Center."
            "parameter" in lower || "missing" in lower || "argument" in lower ->
                "Clarify parameter schema descriptions for '$toolId' so Gemini passes required fields."
            else ->
                "Verify device capability and retry '$toolId' or split into simpler sub-steps."
        }
    }

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storageFile.exists()) return
            runCatching {
                val raw = storageFile.readText()
                if (raw.isNotBlank()) {
                    persistedState = json.decodeFromString(raw)
                }
            }.onFailure { err ->
                Log.w(TAG, "Failed to load dynamic tool registry, starting clean: ${err.message}")
            }
        }
    }

    private fun saveToDiskLocked() {
        runCatching {
            storageFile.writeText(json.encodeToString(persistedState))
        }.onFailure { err ->
            Log.w(TAG, "Failed to persist dynamic tool registry: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "DynamicToolRegistry"

        val SENSITIVE_CONFIRMATION_TOOLS = setOf(
            "lock_device",
            "facebook_post_action",
            "agent_communicate",
            "save_contact",
            "delete_automation_rule",
            "cancel_alarm_or_timer"
        )
    }
}

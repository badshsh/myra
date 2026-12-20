/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.brain

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.memory.MemoryRecord
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class BrainStudioTab(val label: String) {
    TOOLS("Tool Registry"),
    AUTO_CREATOR("Auto Creator"),
    AUDIT_SELF_FIX("Audit & Self-Fix"),
    MEMORY("Memory Controls")
}

data class AiBrainUiState(
    val selectedTab: BrainStudioTab = BrainStudioTab.TOOLS,
    val searchQuery: String = "",
    val proposalPrompt: String = "",
    val isGeneratingProposal: Boolean = false,
    val isApplyingFix: Boolean = false,
    val isLoadingMemories: Boolean = false,
    val memories: List<MemoryRecord> = emptyList(),
    val feedbackMessage: String? = null,
    val errorMessage: String? = null
)

@HiltViewModel
class AiBrainViewModel @Inject constructor(
    private val dynamicToolRegistry: DynamicToolRegistry,
    private val autoToolCreatorService: AutoToolCreatorService,
    private val geminiBrainEngine: GeminiBrainEngine,
    private val settingsRepository: SettingsRepository,
    private val firebaseAuth: FirebaseAuth,
    private val multiPersonWakeRepository: com.example.voice.wakeword.MultiPersonWakeRepository
) : ViewModel() {

    fun hasSecurityPin(): Boolean = multiPersonWakeRepository.hasSecurityPin()

    fun verifySecurityPin(pin: String): Boolean = multiPersonWakeRepository.verifySecurityPin(pin)

    private val _userId = MutableStateFlow(firebaseAuth.currentUser?.uid ?: AppSettings.GUEST_UID)
    private val _uiState = MutableStateFlow(AiBrainUiState())
    val uiState: StateFlow<AiBrainUiState> = _uiState.asStateFlow()

    val runtimeState: StateFlow<BrainRuntimeState> = geminiBrainEngine.runtimeState
    val tools: StateFlow<List<DynamicToolDescriptor>> = dynamicToolRegistry.tools
    val proposals: StateFlow<List<ToolCreationProposal>> = dynamicToolRegistry.proposals
    val auditLog: StateFlow<List<ToolExecutionAuditEntry>> = dynamicToolRegistry.auditLog
    val diagnostics: StateFlow<List<ToolFailureDiagnostic>> = dynamicToolRegistry.diagnostics

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AppSettings()
    )

    init {
        refreshAvailability()
        refreshMemories()
    }

    fun bindUser(uid: String) {
        val resolved = uid.ifBlank { AppSettings.GUEST_UID }
        if (_userId.value != resolved) {
            _userId.value = resolved
            refreshMemories()
        }
    }

    fun selectTab(tab: BrainStudioTab) {
        _uiState.update { it.copy(selectedTab = tab, errorMessage = null) }
        if (tab == BrainStudioTab.MEMORY) {
            refreshMemories()
        } else if (tab == BrainStudioTab.TOOLS) {
            refreshAvailability()
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun updateProposalPrompt(prompt: String) {
        _uiState.update { it.copy(proposalPrompt = prompt, errorMessage = null) }
    }

    fun clearNotices() {
        _uiState.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }

    fun refreshAvailability() {
        dynamicToolRegistry.refreshAvailability()
    }

    fun setConfirmSensitiveActions(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setConfirmSensitiveActions(enabled)
            _uiState.update {
                it.copy(
                    feedbackMessage = if (enabled) {
                        "Sensitive Android tool confirmations enabled."
                    } else {
                        "Sensitive action confirmation paused."
                    }
                )
            }
        }
    }

    fun setToolEnabled(toolId: String, enabled: Boolean) {
        dynamicToolRegistry.setToolEnabled(toolId, enabled)
    }

    fun removeDynamicTool(toolId: String) {
        if (dynamicToolRegistry.removeDynamicTool(toolId)) {
            _uiState.update { it.copy(feedbackMessage = "Removed custom tool '$toolId'.") }
        }
    }

    fun rollbackToolVersion(toolId: String, targetVersion: Int) {
        dynamicToolRegistry.rollbackToolVersion(toolId, targetVersion).fold(
            onSuccess = {
                _uiState.update {
                    it.copy(feedbackMessage = "Rolled back '$toolId' to v$targetVersion.", errorMessage = null)
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Rollback failed.")
                }
            }
        )
    }

    fun generateProposal() {
        val prompt = _uiState.value.proposalPrompt.trim()
        if (prompt.isEmpty() || _uiState.value.isGeneratingProposal) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGeneratingProposal = true,
                    feedbackMessage = "Analyzing capability & generating specification...",
                    errorMessage = null
                )
            }
            autoToolCreatorService.generateProposalForRequest(
                capabilityRequest = prompt,
                onProgress = { msg ->
                    _uiState.update { it.copy(feedbackMessage = msg) }
                }
            ).fold(
                onSuccess = { proposal ->
                    _uiState.update {
                        it.copy(
                            isGeneratingProposal = false,
                            proposalPrompt = "",
                            selectedTab = BrainStudioTab.AUTO_CREATOR,
                            feedbackMessage = "Proposal '${proposal.toolName}' created & validated (${proposal.validationChecks.count { c -> c.passed }}/${proposal.validationChecks.size}). Review and approve to enable.",
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isGeneratingProposal = false,
                            errorMessage = err.localizedMessage ?: "Could not generate tool specification."
                        )
                    }
                }
            )
        }
    }

    fun approveProposal(proposalId: String) {
        dynamicToolRegistry.approveAndRegisterProposal(proposalId).fold(
            onSuccess = { registered ->
                _uiState.update {
                    it.copy(
                        feedbackMessage = "Approved & registered '${registered.name}' (${registered.toolId}) into active Gemini tools.",
                        errorMessage = null
                    )
                }
            },
            onFailure = { err ->
                _uiState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Could not approve tool proposal.")
                }
            }
        )
    }

    fun rejectProposal(proposalId: String) {
        dynamicToolRegistry.rejectProposal(proposalId)
        _uiState.update { it.copy(feedbackMessage = "Proposal rejected.") }
    }

    fun deleteProposal(proposalId: String) {
        dynamicToolRegistry.deleteProposal(proposalId)
    }

    fun applySelfImprovementFix(tool: DynamicToolDescriptor, diagnostic: ToolFailureDiagnostic? = null) {
        if (_uiState.value.isApplyingFix) return
        val recentErr = diagnostic?.errorSummary ?: tool.lastError ?: "Parameter ambiguity"
        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingFix = true, errorMessage = null) }
            val aiSuggestion = autoToolCreatorService.suggestDescriptionImprovement(tool, recentErr)
            val finalDescription = aiSuggestion.getOrElse {
                "${tool.description} Verify device capability and pass explicit required parameters (Recovery note: ${recentErr.take(80)})."
            }
            val applied = dynamicToolRegistry.applySelfImprovementDescription(
                toolId = tool.toolId,
                improvedDescription = finalDescription,
                diagnosticId = diagnostic?.id
            )
            _uiState.update {
                it.copy(
                    isApplyingFix = false,
                    feedbackMessage = if (applied) {
                        "Updated '${tool.name}' description & saved previous version snapshot for rollback."
                    } else null,
                    errorMessage = if (!applied) "Could not apply self-improvement update." else null
                )
            }
        }
    }

    fun dismissDiagnostic(diagnosticId: String) {
        dynamicToolRegistry.dismissDiagnostic(diagnosticId)
    }

    fun clearAuditLog() {
        dynamicToolRegistry.clearAuditLog()
        _uiState.update { it.copy(feedbackMessage = "Tool execution audit log cleared.") }
    }

    fun resolvePendingConfirmation(confirmationId: String, approved: Boolean) {
        geminiBrainEngine.resolveSensitiveConfirmation(confirmationId, approved)
    }

    fun refreshMemories() {
        val uid = _userId.value.ifBlank { firebaseAuth.currentUser?.uid ?: AppSettings.GUEST_UID }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMemories = true) }
            val loaded = runCatching { geminiBrainEngine.getAllActiveMemories(uid) }.getOrDefault(emptyList())
            _uiState.update { it.copy(isLoadingMemories = false, memories = loaded) }
        }
    }

    fun deleteMemory(memoryId: String) {
        val uid = _userId.value.ifBlank { firebaseAuth.currentUser?.uid ?: AppSettings.GUEST_UID }
        viewModelScope.launch {
            geminiBrainEngine.deleteMemory(uid, memoryId)
            refreshMemories()
            _uiState.update { it.copy(feedbackMessage = "Deleted memory entry.") }
        }
    }

    fun clearAllMemories() {
        val uid = _userId.value.ifBlank { firebaseAuth.currentUser?.uid ?: AppSettings.GUEST_UID }
        viewModelScope.launch {
            geminiBrainEngine.clearAllMemories(uid)
            refreshMemories()
            _uiState.update { it.copy(feedbackMessage = "All MYRA memories cleared for this account.") }
        }
    }
}

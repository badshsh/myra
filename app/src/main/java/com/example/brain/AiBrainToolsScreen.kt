/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.brain

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.memory.MemoryRecord
import com.example.presentation.components.MyraFloatingChip
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraPrimaryButton
import com.example.presentation.components.StatusBadgePill
import com.example.ui.theme.myraColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiBrainToolsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AiBrainViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val runtimeState by viewModel.runtimeState.collectAsStateWithLifecycle()
    val tools by viewModel.tools.collectAsStateWithLifecycle()
    val proposals by viewModel.proposals.collectAsStateWithLifecycle()
    val auditLog by viewModel.auditLog.collectAsStateWithLifecycle()
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val myra = MaterialTheme.myraColors
    var confirmClearMemories by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("ai_brain_tools_screen")
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                MyraFloatingCircleButton(
                    onClick = onBack,
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    size = 48.dp,
                    modifier = Modifier.testTag("ai_brain_back_button")
                )
                Column {
                    Text(
                        text = "AI Brain & Auto Tools",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${runtimeState.stage.label} · ${tools.count { it.isEnabled }} active tools",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            StatusBadgePill(
                label = if (proposals.any { it.status == ProposalStatus.PENDING_APPROVAL }) {
                    "${proposals.count { it.status == ProposalStatus.PENDING_APPROVAL }} PENDING"
                } else {
                    "BRAIN LIVE"
                },
                accentColor = if (proposals.any { it.status == ProposalStatus.PENDING_APPROVAL }) {
                    myra.warning
                } else {
                    myra.success
                }
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Tab Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BrainStudioTab.entries.forEach { tab ->
                val countBadge = when (tab) {
                    BrainStudioTab.TOOLS -> tools.size
                    BrainStudioTab.AUTO_CREATOR -> proposals.count { it.status == ProposalStatus.PENDING_APPROVAL }
                    BrainStudioTab.AUDIT_SELF_FIX -> diagnostics.count { !it.resolved }
                    BrainStudioTab.MEMORY -> uiState.memories.size
                }
                val label = if (countBadge > 0) "${tab.label} ($countBadge)" else tab.label
                MyraFloatingChip(
                    label = label,
                    selected = uiState.selectedTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    modifier = Modifier.testTag("brain_tab_${tab.name.lowercase()}")
                )
            }
        }

        uiState.feedbackMessage?.let { msg ->
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = myra.success.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, myra.success.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = viewModel::clearNotices) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        uiState.errorMessage?.let { err ->
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = myra.danger.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, myra.danger.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = myra.danger,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = viewModel::clearNotices) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (uiState.selectedTab) {
            BrainStudioTab.TOOLS -> ToolsRegistryTab(
                tools = tools,
                searchQuery = uiState.searchQuery,
                confirmSensitiveActions = settings.confirmSensitiveActions,
                isApplyingFix = uiState.isApplyingFix,
                onSearchChange = viewModel::updateSearchQuery,
                onToggleConfirmSensitive = viewModel::setConfirmSensitiveActions,
                onToggleToolEnabled = viewModel::setToolEnabled,
                onRemoveDynamicTool = viewModel::removeDynamicTool,
                onRollbackVersion = viewModel::rollbackToolVersion,
                onApplySelfFix = { tool -> viewModel.applySelfImprovementFix(tool) }
            )
            BrainStudioTab.AUTO_CREATOR -> AutoCreatorTab(
                prompt = uiState.proposalPrompt,
                isGenerating = uiState.isGeneratingProposal,
                proposals = proposals,
                onPromptChange = viewModel::updateProposalPrompt,
                onGenerate = viewModel::generateProposal,
                onApprove = viewModel::approveProposal,
                onReject = viewModel::rejectProposal,
                onDelete = viewModel::deleteProposal
            )
            BrainStudioTab.AUDIT_SELF_FIX -> AuditAndSelfFixTab(
                diagnostics = diagnostics,
                auditLog = auditLog,
                tools = tools,
                isApplyingFix = uiState.isApplyingFix,
                onFixDiagnostic = { diag ->
                    val tool = tools.firstOrNull { it.toolId == diag.toolId }
                    if (tool != null) viewModel.applySelfImprovementFix(tool, diag)
                },
                onDismissDiagnostic = viewModel::dismissDiagnostic,
                onClearAuditLog = viewModel::clearAuditLog
            )
            BrainStudioTab.MEMORY -> MemoryControlsTab(
                memories = uiState.memories,
                isLoading = uiState.isLoadingMemories,
                onRefresh = viewModel::refreshMemories,
                onDeleteMemory = viewModel::deleteMemory,
                onRequestClearAll = { confirmClearMemories = true }
            )
        }
    }

    if (confirmClearMemories) {
        AlertDialog(
            onDismissRequest = { confirmClearMemories = false },
            title = { Text("Clear All AI Memories?") },
            text = {
                Text("This permanently erases all stored personal preferences, project facts, and conversation summaries for your current account.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearMemories = false
                        viewModel.clearAllMemories()
                    }
                ) {
                    Text("Clear All", color = myra.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearMemories = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ToolsRegistryTab(
    tools: List<DynamicToolDescriptor>,
    searchQuery: String,
    confirmSensitiveActions: Boolean,
    isApplyingFix: Boolean,
    onSearchChange: (String) -> Unit,
    onToggleConfirmSensitive: (Boolean) -> Unit,
    onToggleToolEnabled: (String, Boolean) -> Unit,
    onRemoveDynamicTool: (String) -> Unit,
    onRollbackVersion: (String, Int) -> Unit,
    onApplySelfFix: (DynamicToolDescriptor) -> Unit
) {
    val myra = MaterialTheme.myraColors
    val categories = remember(tools) {
        listOf("All") + tools.map { it.category }.distinct().sorted()
    }
    var selectedCategory by remember { mutableStateOf("All") }
    val q = searchQuery.trim().lowercase()
    val filtered = remember(tools, q, selectedCategory) {
        tools.filter { tool ->
            val matchesCategory = selectedCategory == "All" || tool.category == selectedCategory
            val matchesQuery = q.isEmpty() ||
                tool.name.lowercase().contains(q) ||
                tool.toolId.lowercase().contains(q) ||
                tool.category.lowercase().contains(q) ||
                tool.description.lowercase().contains(q)
            matchesCategory && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "Confirm Sensitive Actions",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Prompt before device lock, calls, social posts, or rule deletion",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = confirmSensitiveActions,
                        onCheckedChange = onToggleConfirmSensitive,
                        modifier = Modifier.testTag("brain_confirm_sensitive_switch")
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search tools by name, ID, or category...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("brain_tools_search_input")
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    categories.forEach { cat ->
                        val catCount = if (cat == "All") tools.size else tools.count { it.category == cat }
                        MyraFloatingChip(
                            label = "$cat ($catCount)",
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat }
                        )
                    }
                }
            }
        }

        items(filtered, key = { it.toolId }) { tool ->
            val statusColor = when (tool.availabilityStatus) {
                ToolAvailabilityStatus.READY -> myra.success
                ToolAvailabilityStatus.MISSING_PERMISSION, ToolAvailabilityStatus.ERROR_DEGRADED -> myra.warning
                ToolAvailabilityStatus.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant
                ToolAvailabilityStatus.PENDING_APPROVAL -> myra.accentPrimary
            }
            MyraGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("brain_tool_card_${tool.toolId}")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${tool.name} · v${tool.version}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "${tool.toolId} · ${tool.origin.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = tool.isEnabled,
                        onCheckedChange = { onToggleToolEnabled(tool.toolId, it) },
                        modifier = Modifier.testTag("brain_tool_switch_${tool.toolId}")
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusBadgePill(label = tool.availabilityStatus.label, accentColor = statusColor)
                    if (tool.requiresConfirmation) {
                        StatusBadgePill(label = "CONFIRMATION", accentColor = myra.warning)
                    }
                    if (tool.successCount > 0 || tool.failureCount > 0) {
                        StatusBadgePill(
                            label = "OK ${tool.successCount} / ERR ${tool.failureCount}",
                            accentColor = if (tool.failureCount > 0) myra.warning else myra.accentSecondary
                        )
                    }
                    tool.requiredPermissions.forEach { perm ->
                        StatusBadgePill(
                            label = perm.substringAfterLast('.'),
                            accentColor = myra.accentPrimary
                        )
                    }
                }
                if (tool.origin != ToolOrigin.BUILT_IN || tool.versionHistory.isNotEmpty() || tool.failureCount > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (tool.failureCount > 0 && !isApplyingFix) {
                            TextButton(onClick = { onApplySelfFix(tool) }) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Self-Improve")
                            }
                        }
                        tool.versionHistory.lastOrNull()?.let { prev ->
                            TextButton(onClick = { onRollbackVersion(tool.toolId, prev.version) }) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Rollback v${prev.version}")
                            }
                        }
                        if (tool.origin != ToolOrigin.BUILT_IN) {
                            TextButton(onClick = { onRemoveDynamicTool(tool.toolId) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = myra.danger, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Remove", color = myra.danger)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoCreatorTab(
    prompt: String,
    isGenerating: Boolean,
    proposals: List<ToolCreationProposal>,
    onPromptChange: (String) -> Unit,
    onGenerate: () -> Unit,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    val myra = MaterialTheme.myraColors
    var expandedCodeIds by remember { mutableStateOf(setOf<String>()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            MyraGlassCard(modifier = Modifier.fillMaxWidth(), highlighted = true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Build, contentDescription = null, tint = myra.accentPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Auto Tool Creation & Validation",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Describe a missing capability or multi-step workflow. Gemini designs the spec, workflow, and Kotlin handler code, runs Play Integrity & safety checks, and waits for your explicit approval before activating.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = prompt,
                    onValueChange = onPromptChange,
                    label = { Text("Capability or automation to create") },
                    placeholder = { Text("e.g., Night Study Mode: lower brightness to 20%, enable DND, start 45m timer") },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auto_tool_prompt_input")
                )
                Spacer(modifier = Modifier.height(10.dp))
                MyraPrimaryButton(
                    text = if (isGenerating) "Analyzing & Validating..." else "Generate Tool Specification",
                    icon = Icons.Rounded.AutoAwesome,
                    enabled = prompt.isNotBlank() && !isGenerating,
                    onClick = onGenerate,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auto_tool_generate_button")
                )
            }
        }

        if (proposals.isEmpty()) {
            item {
                MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No tool proposals staged yet. Ask above—or ask MYRA in Chat/Voice for a new workflow—to stage an owner-reviewed tool proposal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(proposals, key = { it.proposalId }) { proposal ->
                val isCodeExpanded = proposal.proposalId in expandedCodeIds
                val statusAccent = when (proposal.status) {
                    ProposalStatus.PENDING_APPROVAL -> myra.warning
                    ProposalStatus.APPROVED -> myra.success
                    ProposalStatus.REJECTED -> myra.danger
                }
                MyraGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tool_proposal_card_${proposal.toolId}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = proposal.toolName,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = "${proposal.toolId} · ${proposal.category}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusBadgePill(label = proposal.status.label, accentColor = statusAccent)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = proposal.description,
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (proposal.workflowSteps.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Workflow: ${proposal.workflowSteps.joinToString(" -> ") { it.toolName }}",
                            style = MaterialTheme.typography.labelMedium,
                            color = myra.accentPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    proposal.validationChecks.forEach { check ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = if (check.passed) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (check.passed) myra.success else myra.danger,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${check.checkName}: ${check.detail}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            expandedCodeIds = if (isCodeExpanded) {
                                expandedCodeIds - proposal.proposalId
                            } else {
                                expandedCodeIds + proposal.proposalId
                            }
                        }
                    ) {
                        Text(if (isCodeExpanded) "Hide Generated Kotlin Code" else "Inspect Generated Kotlin Code")
                    }

                    if (isCodeExpanded) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = proposal.kotlinCode,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (proposal.status == ProposalStatus.PENDING_APPROVAL) {
                            MyraPrimaryButton(
                                text = "Approve & Enable",
                                enabled = proposal.allChecksPassed,
                                onClick = { onApprove(proposal.proposalId) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("approve_proposal_${proposal.toolId}")
                            )
                            MyraFloatingOutlinedButton(
                                text = "Reject",
                                accentColor = myra.danger,
                                onClick = { onReject(proposal.proposalId) },
                                modifier = Modifier.weight(0.75f)
                            )
                        } else {
                            MyraFloatingOutlinedButton(
                                text = "Delete Proposal",
                                accentColor = myra.danger,
                                onClick = { onDelete(proposal.proposalId) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuditAndSelfFixTab(
    diagnostics: List<ToolFailureDiagnostic>,
    auditLog: List<ToolExecutionAuditEntry>,
    tools: List<DynamicToolDescriptor>,
    isApplyingFix: Boolean,
    onFixDiagnostic: (ToolFailureDiagnostic) -> Unit,
    onDismissDiagnostic: (String) -> Unit,
    onClearAuditLog: () -> Unit
) {
    val myra = MaterialTheme.myraColors
    val timeFormatter = remember { SimpleDateFormat("MMM d, h:mm:ss a", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (diagnostics.any { !it.resolved }) {
            item {
                Text(
                    text = "SELF-IMPROVEMENT SUGGESTIONS",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = myra.warning
                )
            }
            items(diagnostics.filter { !it.resolved }, key = { it.id }) { diag ->
                val hasTool = tools.any { it.toolId == diag.toolId }
                MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Failure Detected: ${diag.toolId}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = diag.errorSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = myra.danger
                    )
                    if (diag.suggestedDescriptionImprovement.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Analysis: ${diag.suggestedDescriptionImprovement}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { onDismissDiagnostic(diag.id) }) {
                            Text("Dismiss")
                        }
                        if (hasTool) {
                            TextButton(
                                enabled = !isApplyingFix,
                                onClick = { onFixDiagnostic(diag) }
                            ) {
                                Text("Apply AI Self-Fix")
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = myra.accentSecondary)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "EXECUTION AUDIT LOG (${auditLog.size})",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                if (auditLog.isNotEmpty()) {
                    TextButton(onClick = onClearAuditLog) {
                        Text("Clear Log", color = myra.danger)
                    }
                }
            }
        }

        if (auditLog.isEmpty()) {
            item {
                MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No tool executions recorded yet. All Gemini tool calls are logged here with arguments, permissions, confirmation status, and outcomes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(auditLog, key = { it.id }) { entry ->
                MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = entry.toolName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f)
                        )
                        StatusBadgePill(
                            label = if (entry.success) "OK · ${entry.durationMs}ms" else "FAILED",
                            accentColor = if (entry.success) myra.success else myra.danger
                        )
                    }
                    Text(
                        text = buildString {
                            append("${timeFormatter.format(Date(entry.timestampMillis))} · Args: ${entry.argumentsSummary}")
                            entry.fallbackLevel?.takeIf { it != FallbackLevel.LEVEL_1_PRIMARY }?.let { lvl ->
                                append(" · ${lvl.label}")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = entry.resultSummary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoryControlsTab(
    memories: List<MemoryRecord>,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onDeleteMemory: (String) -> Unit,
    onRequestClearAll: () -> Unit
) {
    val myra = MaterialTheme.myraColors

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Psychology, contentDescription = null, tint = myra.accentPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Encrypted Long-Term Memory (${memories.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "AES encrypted per account with full user control",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh memories")
                    }
                }
                if (memories.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    MyraFloatingOutlinedButton(
                        text = "Clear All Memories",
                        icon = Icons.Rounded.DeleteForever,
                        accentColor = myra.danger,
                        onClick = onRequestClearAll,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("memory_clear_all_button")
                    )
                }
            }
        }

        if (isLoading) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        } else if (memories.isEmpty()) {
            item {
                MyraGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No active long-term memories stored yet. MYRA learns preferences and project facts as you chat or say \"Remember that...\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(memories, key = { it.id }) { mem ->
                MyraGlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_item_${mem.id}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            StatusBadgePill(
                                label = mem.category.name.replace('_', ' '),
                                accentColor = myra.accentSecondary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = mem.content,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Source: ${mem.source.name} · Importance ${(mem.importanceScore * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onDeleteMemory(mem.id) },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("delete_memory_${mem.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete memory",
                                tint = myra.danger
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BrainSensitiveConfirmationDialog(
    confirmation: PendingSensitiveConfirmation,
    onApprove: () -> Unit,
    onDecline: () -> Unit,
    hasSecurityPin: Boolean = false,
    onVerifyPin: (String) -> Boolean = { false }
) {
    val myra = MaterialTheme.myraColors
    val context = LocalContext.current
    val deviceCred = remember(context) {
        com.example.security.SensitiveBiometricGate.inspectCapability(context)
    }
    var pinInput by remember(confirmation.id) { mutableStateOf("") }
    var authError by remember(confirmation.id) { mutableStateOf<String?>(null) }

    val keyguardLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            onApprove()
        } else {
            authError = "Device lock screen verification cancelled."
        }
    }

    AlertDialog(
        onDismissRequest = onDecline,
        icon = {
            Icon(Icons.Rounded.Security, contentDescription = null, tint = myra.warning)
        },
        title = { Text("Verify ${confirmation.humanReadableAction}?") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = myra.warning.copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, myra.warning.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = myra.warning,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Voice ID identifies speaker only — verify with Device Biometric or Security PIN",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Text(confirmation.riskNote, style = MaterialTheme.typography.bodyMedium)
                HorizontalDivider()
                Text(
                    text = "Tool: ${confirmation.toolName}\nArgs: ${confirmation.argumentsSummary}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (hasSecurityPin) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { next ->
                            if (next.length <= 8 && next.all { it.isDigit() }) {
                                pinInput = next
                                authError = null
                            }
                        },
                        label = { Text("Enter App Security PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sensitive_confirm_pin_input")
                    )
                }

                if (deviceCred.canAuthenticateWithDevice) {
                    MyraFloatingOutlinedButton(
                        text = "Verify with Biometric / Device Lock",
                        icon = Icons.Rounded.Fingerprint,
                        accentColor = myra.accentPrimary,
                        onClick = {
                            authError = null
                            com.example.security.SensitiveBiometricGate.authenticateWithBiometricOrCredential(
                                context = context,
                                title = "Authorize ${confirmation.humanReadableAction}",
                                subtitle = "MYRA Sensitive Action Gate",
                                description = confirmation.riskNote,
                                onSuccess = onApprove,
                                onFallbackToKeyguardIntent = { intent -> keyguardLauncher.launch(intent) },
                                onError = { msg -> authError = msg }
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sensitive_confirm_biometric_button")
                    )
                }

                authError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = myra.danger,
                        modifier = Modifier.testTag("sensitive_confirm_error")
                    )
                }
            }
        },
        confirmButton = {
            if (hasSecurityPin) {
                TextButton(
                    onClick = {
                        if (onVerifyPin(pinInput)) {
                            onApprove()
                        } else {
                            authError = "Incorrect Security PIN. Try again or use Biometric."
                        }
                    },
                    modifier = Modifier.testTag("confirm_sensitive_approve")
                ) {
                    Text("Verify PIN & Allow", fontWeight = FontWeight.Bold)
                }
            } else {
                TextButton(
                    onClick = {
                        if (deviceCred.canAuthenticateWithDevice) {
                            com.example.security.SensitiveBiometricGate.authenticateWithBiometricOrCredential(
                                context = context,
                                title = "Authorize ${confirmation.humanReadableAction}",
                                subtitle = "MYRA Sensitive Action Gate",
                                description = confirmation.riskNote,
                                onSuccess = onApprove,
                                onFallbackToKeyguardIntent = { intent -> keyguardLauncher.launch(intent) },
                                onError = { msg -> authError = msg }
                            )
                        } else {
                            onApprove()
                        }
                    },
                    modifier = Modifier.testTag("confirm_sensitive_approve")
                ) {
                    Text(
                        text = if (deviceCred.canAuthenticateWithDevice) "Authenticate & Allow" else "Allow Action",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDecline, modifier = Modifier.testTag("confirm_sensitive_decline")) {
                Text("Cancel", color = myra.danger)
            }
        }
    )
}

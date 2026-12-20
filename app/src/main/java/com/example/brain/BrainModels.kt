/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.brain

import kotlinx.serialization.Serializable

@Serializable
enum class ToolAvailabilityStatus(val label: String) {
    READY("Ready"),
    DISABLED("Disabled"),
    MISSING_PERMISSION("Permission Required"),
    PENDING_APPROVAL("Pending Approval"),
    ERROR_DEGRADED("Needs Review")
}

@Serializable
enum class ToolOrigin(val label: String) {
    BUILT_IN("Built-in Android Tool"),
    AUTO_CREATED_WORKFLOW("Auto-Created (Approved)"),
    DEVELOPER_APPROVED("Developer Approved")
}

@Serializable
enum class ToolParamType {
    STRING,
    BOOLEAN,
    INTEGER,
    NUMBER,
    ENUM
}

@Serializable
data class ToolParameterSpec(
    val name: String,
    val type: ToolParamType = ToolParamType.STRING,
    val description: String,
    val required: Boolean = true,
    val enumValues: List<String> = emptyList()
)

@Serializable
data class DynamicToolStep(
    val toolName: String,
    val argsTemplate: Map<String, String> = emptyMap(),
    val note: String = ""
)

@Serializable
data class ToolVersionSnapshot(
    val version: Int,
    val description: String,
    val parameters: List<ToolParameterSpec> = emptyList(),
    val workflowSteps: List<DynamicToolStep> = emptyList(),
    val kotlinSnippet: String = "",
    val updatedAtMillis: Long,
    val changeNote: String = ""
)

@Serializable
data class DynamicToolDescriptor(
    val toolId: String,
    val name: String,
    val description: String,
    val category: String = "Device & Assistant",
    val parameters: List<ToolParameterSpec> = emptyList(),
    val requiredPermissions: List<String> = emptyList(),
    val requiresConfirmation: Boolean = false,
    val isEnabled: Boolean = true,
    val availabilityStatus: ToolAvailabilityStatus = ToolAvailabilityStatus.READY,
    val origin: ToolOrigin = ToolOrigin.BUILT_IN,
    val version: Int = 1,
    val versionHistory: List<ToolVersionSnapshot> = emptyList(),
    val workflowSteps: List<DynamicToolStep> = emptyList(),
    val kotlinCode: String = "",
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val lastError: String? = null,
    val errorRecoveryHint: String? = null,
    val capabilities: List<String> = emptyList(),
    val alternativeToolIds: List<String> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Serializable
enum class FallbackLevel(val levelNumber: Int, val label: String) {
    LEVEL_1_PRIMARY(1, "Primary Tool"),
    LEVEL_2_ALTERNATIVE_TOOL(2, "Alternative Compatible Tool"),
    LEVEL_3_MULTI_TOOL_COMPOSITION(3, "Combined Multi-Tool Strategy"),
    LEVEL_4_ANDROID_INTEGRATION(4, "Android System Integration"),
    LEVEL_5_SCREEN_INTELLIGENCE(5, "Screen Intelligence & Touch Control"),
    LEVEL_6_UNSUPPORTED(6, "Safe Limitation Explained")
}

@Serializable
enum class StepExecutionMode {
    SEQUENTIAL,
    PARALLEL
}

@Serializable
data class OrchestratedToolStep(
    val stepId: String,
    val toolName: String,
    val argsJsonStrings: Map<String, String> = emptyMap(),
    val executionMode: StepExecutionMode = StepExecutionMode.SEQUENTIAL,
    val parallelGroup: String? = null,
    val required: Boolean = true,
    val allowFallback: Boolean = true,
    val uiTargetHint: String? = null,
    val uiInputText: String? = null,
    val uiSubmit: Boolean = false,
    val verifyAfter: Boolean = false,
    val dependsOnStepIds: List<String> = emptyList()
)

@Serializable
data class MultiToolExecutionPlan(
    val planId: String,
    val goalSummary: String,
    val steps: List<OrchestratedToolStep>,
    val verifyFinalScreenState: Boolean = false
)

@Serializable
data class PlanStepOutcome(
    val stepId: String,
    val requestedTool: String,
    val executedTool: String,
    val fallbackLevel: FallbackLevel,
    val success: Boolean,
    val summary: String,
    val dataJson: String = "{}",
    val skippedDuplicate: Boolean = false,
    val replanned: Boolean = false
)

@Serializable
data class UniversalOrchestrationResult(
    val planId: String,
    val goalSummary: String,
    val overallSuccess: Boolean,
    val completedStepIds: List<String> = emptyList(),
    val stepOutcomes: List<PlanStepOutcome> = emptyList(),
    val replanCount: Int = 0,
    val verifiedFinalState: String? = null,
    val summaryMessage: String = ""
)

@Serializable
enum class ProposalStatus(val label: String) {
    PENDING_APPROVAL("Awaiting Approval"),
    APPROVED("Approved & Registered"),
    REJECTED("Rejected")
}

@Serializable
data class ValidationCheckResult(
    val checkName: String,
    val passed: Boolean,
    val detail: String
)

@Serializable
data class ToolCreationProposal(
    val proposalId: String,
    val toolId: String,
    val toolName: String,
    val description: String,
    val category: String,
    val missingCapabilitySummary: String,
    val analysisNotes: String,
    val parameters: List<ToolParameterSpec> = emptyList(),
    val requiredPermissions: List<String> = emptyList(),
    val requiresConfirmation: Boolean = false,
    val workflowSteps: List<DynamicToolStep> = emptyList(),
    val kotlinCode: String = "",
    val validationChecks: List<ValidationCheckResult> = emptyList(),
    val allChecksPassed: Boolean = false,
    val status: ProposalStatus = ProposalStatus.PENDING_APPROVAL,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Serializable
data class ToolExecutionAuditEntry(
    val id: String,
    val toolId: String,
    val toolName: String,
    val intentSummary: String,
    val argumentsSummary: String,
    val success: Boolean,
    val resultSummary: String,
    val errorMessage: String? = null,
    val durationMs: Long = 0L,
    val requiresConfirmation: Boolean = false,
    val confirmationStatus: String = "AUTO",
    val fallbackLevel: FallbackLevel? = null,
    val timestampMillis: Long = System.currentTimeMillis()
)

@Serializable
data class ToolFailureDiagnostic(
    val id: String,
    val toolId: String,
    val errorSummary: String,
    val suggestedDescriptionImprovement: String = "",
    val suggestedNewToolName: String = "",
    val resolved: Boolean = false,
    val timestampMillis: Long = System.currentTimeMillis()
)

enum class BrainPipelineStage(val label: String) {
    IDLE("Ready"),
    DETECTING_INTENT("Detecting Intent"),
    RETRIEVING_MEMORY("Loading Memory & Context"),
    DISCOVERING_TOOLS("Discovering Tools"),
    AWAITING_CONFIRMATION("Awaiting Your Confirmation"),
    EXECUTING_TOOLS("Executing Tool"),
    ANALYZING_RESULTS("Analyzing Tool Results"),
    GENERATING_RESPONSE("Generating Response"),
    AUTO_CREATING_TOOL("Analyzing New Tool Spec"),
    ERROR_RECOVERING("Recovering From Error")
}

enum class BrainIntentCategory(val label: String) {
    DEVICE_CONTROL("Device Control"),
    SCHEDULING("Alarms & Reminders"),
    WEB_SEARCH("Web & News"),
    MEMORY_RECALL("Memory Recall"),
    MEMORY_FORGET("Memory Forget"),
    COMMUNICATION("Calls & Messaging"),
    MEDIA_GENERATION("Photo & Video Creation"),
    AUTOMATION_WORKFLOW("Smart Routine / Automation"),
    MISSING_CAPABILITY("New Capability Request"),
    CONVERSATION("General Intelligence")
}

enum class TaskFlowTerminationReason {
    COMPLETED_VERIFIED,
    FAILED_UNRECOVERABLE,
    CANCELLED_BY_USER,
    PERMISSION_REQUIRED
}

data class TaskFlowSession(
    val sessionId: String,
    val intentCategory: BrainIntentCategory,
    val goalSummary: String,
    val isMultiStep: Boolean = false,
    val isActive: Boolean = true,
    val executedToolNames: List<String> = emptyList(),
    val startedAtMillis: Long = System.currentTimeMillis(),
    val endedAtMillis: Long? = null,
    val terminationReason: TaskFlowTerminationReason? = null
)

data class DetectedBrainIntent(
    val category: BrainIntentCategory,
    val confidence: Float,
    val languageHint: String,
    val suggestedTools: List<String>,
    val missingCapability: String? = null,
    val requiresSensitiveConfirmation: Boolean = false,
    val summary: String,
    val isExecutableTask: Boolean = false,
    val isMultiStepTask: Boolean = false
)

data class PendingSensitiveConfirmation(
    val id: String,
    val toolName: String,
    val humanReadableAction: String,
    val argumentsSummary: String,
    val riskNote: String
)

data class BrainRuntimeState(
    val stage: BrainPipelineStage = BrainPipelineStage.IDLE,
    val activeIntent: DetectedBrainIntent? = null,
    val activeDetail: String = "",
    val lastError: String? = null,
    val pendingConfirmation: PendingSensitiveConfirmation? = null,
    val activeModelId: String = "",
    val activeFallbackLevel: FallbackLevel? = null,
    val completedPlanStepIds: List<String> = emptyList(),
    val taskFlowSession: TaskFlowSession? = null,
    val lastTaskFlowTermination: TaskFlowTerminationReason? = null
)

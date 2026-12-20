/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.agent

import kotlinx.serialization.Serializable

@Serializable
enum class AgentRunStatus(val label: String) {
    PLANNING("Planning"),
    RUNNING("Running"),
    AWAITING_APPROVAL("Awaiting Approval"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled"),
    FAILED("Failed")
}

@Serializable
enum class AgentStepType(val label: String) {
    WEB_RESEARCH("Live Web Search"),
    LOCAL_PLACES("Map & Places"),
    OPEN_BROWSER("Live Browser"),
    DEVICE_TOOL("Device Action"),
    APPROVAL_GATE("Sentinel Approval"),
    SYNTHESIZE_REPORT("Final Synthesis")
}

@Serializable
enum class AgentStepStatus(val label: String) {
    PENDING("Queued"),
    RUNNING("Working"),
    AWAITING_APPROVAL("Needs Approval"),
    COMPLETED("Done"),
    SKIPPED("Skipped"),
    FAILED("Failed")
}

@Serializable
data class AgentSourceLink(
    val title: String,
    val url: String,
    val snippet: String = ""
)

@Serializable
data class AgentStep(
    val id: String,
    val title: String,
    val description: String,
    val type: AgentStepType,
    val queryOrTarget: String = "",
    val status: AgentStepStatus = AgentStepStatus.PENDING,
    val outputSummary: String = "",
    val errorDetail: String = "",
    val sources: List<AgentSourceLink> = emptyList(),
    val requiresApproval: Boolean = false,
    val approvalReason: String = "",
    val startedAtMillis: Long? = null,
    val completedAtMillis: Long? = null
)

@Serializable
data class AgentLogEntry(
    val timestampMillis: Long = System.currentTimeMillis(),
    val tag: String,
    val message: String,
    val isError: Boolean = false
)

@Serializable
data class AgentMission(
    val id: String,
    val goal: String,
    val title: String,
    val summary: String = "",
    val status: AgentRunStatus = AgentRunStatus.PLANNING,
    val steps: List<AgentStep> = emptyList(),
    val activeStepIndex: Int = 0,
    val browserUrl: String = "",
    val sources: List<AgentSourceLink> = emptyList(),
    val placesFencePayload: String = "",
    val finalReportMarkdown: String = "",
    val followUpPrompts: List<String> = emptyList(),
    val logs: List<AgentLogEntry> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val completedStepsCount: Int
        get() = steps.count { it.status == AgentStepStatus.COMPLETED || it.status == AgentStepStatus.SKIPPED }

    val progressFraction: Float
        get() = if (steps.isEmpty()) 0f else (completedStepsCount.toFloat() / steps.size.toFloat()).coerceIn(0f, 1f)

    val pendingApprovalStep: AgentStep?
        get() = steps.firstOrNull { it.status == AgentStepStatus.AWAITING_APPROVAL }
}

/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.brain

/**
 * Automated security, permission, schema, and workflow validator for AI-generated tool proposals.
 * Enforces Play Integrity rules (no Dynamic Code Loading, no arbitrary shell/binary loading,
 * no hardcoded credentials, and least-privilege Android permissions).
 */
object AutoToolValidator {

    private val SNAKE_CASE_REGEX = Regex("^[a-z][a-z0-9_]{2,47}$")

    private val PROHIBITED_CODE_PATTERNS = listOf(
        "DexClassLoader",
        "PathClassLoader",
        "InMemoryDexClassLoader",
        "BaseDexClassLoader",
        "System.load",
        "System.loadLibrary",
        "Runtime.getRuntime",
        "ProcessBuilder",
        "AIzaSy",
        "sk-or-",
        "sk-proj-"
    )

    private val RESTRICTED_OR_DISALLOWED_PERMISSIONS = setOf(
        "android.permission.MANAGE_EXTERNAL_STORAGE",
        "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.WRITE_SECURE_SETTINGS"
    )

    fun validateProposal(
        proposal: ToolCreationProposal,
        existingBuiltInToolIds: Set<String>
    ): List<ValidationCheckResult> {
        val checks = mutableListOf<ValidationCheckResult>()

        // 1. Tool ID & Metadata Contract
        val cleanId = proposal.toolId.trim()
        val idValid = SNAKE_CASE_REGEX.matches(cleanId) && proposal.toolName.isNotBlank() &&
            proposal.description.trim().length >= 16
        checks += ValidationCheckResult(
            checkName = "Naming & Description Contract",
            passed = idValid,
            detail = if (idValid) {
                "Tool ID '$cleanId' uses valid snake_case and provides a clear LLM description."
            } else {
                "Tool ID must be snake_case (3-48 chars) with a non-empty name and >=16 char description."
            }
        )

        // 2. Parameter Schema Verification
        val paramNames = proposal.parameters.map { it.name.trim() }
        val paramsValid = proposal.parameters.all { p ->
            SNAKE_CASE_REGEX.matches(p.name.trim()) &&
                p.description.isNotBlank() &&
                (p.type != ToolParamType.ENUM || p.enumValues.isNotEmpty())
        } && paramNames.size == paramNames.distinct().size
        checks += ValidationCheckResult(
            checkName = "Parameter Schema Integrity",
            passed = paramsValid,
            detail = if (paramsValid) {
                "Validated ${proposal.parameters.size} typed parameter definition(s)."
            } else {
                "Invalid, duplicate, or incomplete parameter definitions detected."
            }
        )

        // 3. Security & Play System Integrity Scan (NO DCL / shell / leaked keys)
        val matchedForbidden = PROHIBITED_CODE_PATTERNS.firstOrNull { pattern ->
            proposal.kotlinCode.contains(pattern, ignoreCase = false)
        }
        val codePresent = proposal.kotlinCode.trim().length >= 24
        val securityOk = matchedForbidden == null && codePresent
        checks += ValidationCheckResult(
            checkName = "Security & Play Integrity Scan",
            passed = securityOk,
            detail = when {
                matchedForbidden != null ->
                    "Blocked prohibited pattern '$matchedForbidden' (DCL, shell execution, or secret literal)."
                !codePresent ->
                    "Generated Kotlin implementation snippet is missing or incomplete."
                else ->
                    "Passed static scan: zero dynamic code loading, shell calls, or hardcoded keys."
            }
        )

        // 4. Least-Privilege Permission Check
        val disallowedPerm = proposal.requiredPermissions.firstOrNull {
            it in RESTRICTED_OR_DISALLOWED_PERMISSIONS
        }
        val permsWellFormed = proposal.requiredPermissions.all { it.startsWith("android.permission.") || it.equals("ACCESSIBILITY", true) || it.equals("DND", true) || it.equals("OVERLAY", true) }
        val permissionsOk = disallowedPerm == null && permsWellFormed
        checks += ValidationCheckResult(
            checkName = "Permission Least-Privilege Audit",
            passed = permissionsOk,
            detail = if (permissionsOk) {
                if (proposal.requiredPermissions.isEmpty()) {
                    "No dangerous permissions required."
                } else {
                    "Verified ${proposal.requiredPermissions.size} standard Android permission requirement(s)."
                }
            } else {
                "Permission check failed (${disallowedPerm ?: "malformed permission identifier"})."
            }
        )

        // 5. Execution Workflow Resolution (must map to verified safe built-in actions, never recursive)
        val workflowValid = if (proposal.workflowSteps.isEmpty()) {
            false
        } else {
            proposal.workflowSteps.all { step ->
                step.toolName in existingBuiltInToolIds &&
                    step.toolName != cleanId &&
                    step.toolName != "propose_new_tool"
            }
        }
        checks += ValidationCheckResult(
            checkName = "Safe Workflow Dry-Run Verification",
            passed = workflowValid,
            detail = if (workflowValid) {
                "All ${proposal.workflowSteps.size} workflow step(s) bind cleanly to verified native Android handlers."
            } else {
                "Every auto-created tool must compose at least one verified native Android tool handler (without recursion)."
            }
        )

        return checks
    }

    fun sanitizeToolId(raw: String): String {
        val cleaned = raw.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        val prefixed = if (cleaned.isEmpty() || !cleaned.first().isLetter()) {
            "custom_$cleaned"
        } else {
            cleaned
        }
        return prefixed.take(48).trimEnd('_').ifBlank { "custom_tool_action" }
    }
}

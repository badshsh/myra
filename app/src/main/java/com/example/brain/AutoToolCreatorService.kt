/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.brain

import android.util.Log
import com.example.core.toFriendlyMessage
import com.example.domain.model.ModelCatalog
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AutoToolCreatorService @Inject constructor(
    private val dynamicToolRegistry: DynamicToolRegistry
) {

    private val proposalSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "toolId" to Schema.string("Short snake_case identifier, e.g. prayer_focus_mode"),
                "toolName" to Schema.string("Human-readable tool display name"),
                "description" to Schema.string("Clear description telling Gemini exactly when and how to invoke this tool"),
                "category" to Schema.string("Short category such as Productivity, Device Automation, or Lifestyle"),
                "missingCapabilitySummary" to Schema.string("What gap in existing tools triggered this proposal"),
                "analysisNotes" to Schema.string("Concise technical analysis of parameters, workflow, and safety"),
                "requiresConfirmation" to Schema.boolean("True if this tool mutates sensitive state or triggers external actions"),
                "requiredPermissions" to Schema.array(
                    items = Schema.string("Standard Android permission like android.permission.CALL_PHONE or ACCESSIBILITY or DND")
                ),
                "parameters" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "name" to Schema.string("snake_case parameter name"),
                            "type" to Schema.enumeration(listOf("STRING", "BOOLEAN", "INTEGER", "NUMBER", "ENUM")),
                            "description" to Schema.string("Parameter purpose for Gemini function calling"),
                            "required" to Schema.boolean("Whether parameter is mandatory"),
                            "enumValues" to Schema.array(items = Schema.string("Allowed enum choice"))
                        )
                    )
                ),
                "workflowSteps" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "toolName" to Schema.string("MUST be an existing verified built-in MYRA tool ID"),
                            "argsJson" to Schema.string("JSON object string mapping argument keys to values or {{param_name}} placeholders"),
                            "note" to Schema.string("Purpose of this workflow step")
                        )
                    )
                ),
                "kotlinCode" to Schema.string("Clean, Play-compliant Kotlin handler snippet for owner review (never uses DCL or hardcoded keys)")
            )
        )
    }

    private fun buildModel(modelId: String, thinkingLevel: ThinkingLevel): GenerativeModel =
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                temperature = 0.2f
                maxOutputTokens = 4096
                responseMimeType = "application/json"
                responseSchema = proposalSchema
                thinkingConfig = thinkingConfig {
                    this.thinkingLevel = thinkingLevel
                }
            },
            systemInstruction = content {
                text(
                    "You are MYRA's Senior Android Auto-Tool Architect. " +
                        "When asked to design a new tool, compose safe, Play-compliant multi-step workflows " +
                        "exclusively using existing built-in MYRA tool handlers. Never emit DexClassLoader, " +
                        "Runtime.exec, shell commands, or hardcoded API keys."
                )
            }
        )

    suspend fun generateProposalForRequest(
        capabilityRequest: String,
        suggestedName: String = "",
        onProgress: (String) -> Unit = {}
    ): Result<ToolCreationProposal> = withContext(Dispatchers.IO) {
        val cleanRequest = capabilityRequest.trim()
        if (cleanRequest.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Describe the capability you want MYRA to create a tool for."))
        }

        val existingToolsCatalog = dynamicToolRegistry.tools.value.joinToString("\n") { t ->
            val paramNames = t.parameters.joinToString(", ") { "${it.name}:${it.type.name}" }
            "- ${t.toolId}($paramNames): ${t.description}"
        }

        val prompt = buildString {
            appendLine("Design a reusable, owner-reviewable MYRA Dynamic Tool specification.")
            appendLine("User Request / Capability Gap: $cleanRequest")
            if (suggestedName.isNotBlank()) {
                appendLine("Suggested Name Hint: $suggestedName")
            }
            appendLine()
            appendLine("Available built-in verified Android tool handlers (workflowSteps[].toolName MUST pick ONLY from these IDs, excluding propose_new_tool):")
            appendLine(existingToolsCatalog)
            appendLine()
            appendLine("Requirements:")
            appendLine("1. Choose a unique snake_case toolId not already in the catalog.")
            appendLine("2. Map workflowSteps to 1-5 verified built-in tools with valid argsJson using {{param}} placeholders if parameters exist.")
            appendLine("3. Include clean Kotlin handler code for owner audit.")
            appendLine("4. Flag requiresConfirmation=true if the tool posts publicly, locks screen, places calls/messages, or toggles critical radios.")
        }

        val candidates = listOf(
            ModelCatalog.DEFAULT_TEXT_MODEL to ThinkingLevel.LOW,
            ModelCatalog.FALLBACK_TEXT_MODEL to ThinkingLevel.MINIMAL
        )

        var lastError: Exception? = null
        for ((modelId, thinking) in candidates) {
            onProgress("Analyzing capability with ${ModelCatalog.displayLabelForModel(modelId)}...")
            try {
                val model = buildModel(modelId, thinking)
                val sb = StringBuilder()
                withTimeout(45_000L) {
                    model.generateContentStream(prompt).collect { chunk ->
                        chunk.text?.let { sb.append(it) }
                    }
                }
                val parsed = parseProposalJson(
                    rawJson = sb.toString(),
                    fallbackRequest = cleanRequest
                )
                val staged = dynamicToolRegistry.stageProposal(parsed)
                return@withContext Result.success(staged)
            } catch (ce: CancellationException) {
                throw ce
            } catch (te: TimeoutCancellationException) {
                lastError = te
                Log.w(TAG, "AutoToolCreator timed out on $modelId")
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "AutoToolCreator failed on $modelId: ${e.message}")
            }
        }

        Result.failure(
            IllegalStateException(
                lastError?.toFriendlyMessage("Could not generate tool specification right now.")
                    ?: "Could not generate tool specification right now."
            )
        )
    }

    suspend fun suggestDescriptionImprovement(
        tool: DynamicToolDescriptor,
        recentError: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val modelCandidates = listOf(
            ModelCatalog.FALLBACK_TEXT_MODEL to ThinkingLevel.MINIMAL,
            ModelCatalog.DEFAULT_TEXT_MODEL to ThinkingLevel.LOW
        )
        val prompt = buildString {
            appendLine("A Gemini function-calling tool failed at runtime. Rewrite its description concisely (1-2 sentences) so Gemini passes accurate arguments and avoids this error.")
            appendLine("Tool ID: ${tool.toolId}")
            appendLine("Current Description: ${tool.description}")
            appendLine("Parameters: ${tool.parameters.joinToString { "${it.name}(${it.type}, required=${it.required})" }}")
            appendLine("Observed Error: $recentError")
            appendLine("Respond with ONLY the improved plain-text description (no markdown, no quotes).")
        }
        var lastErr: Exception? = null
        for ((modelId, level) in modelCandidates) {
            try {
                val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                    modelName = modelId,
                    generationConfig = generationConfig {
                        temperature = 0.2f
                        maxOutputTokens = 300
                        thinkingConfig = thinkingConfig { thinkingLevel = level }
                    }
                )
                val sb = StringBuilder()
                withTimeout(25_000L) {
                    model.generateContentStream(prompt).collect { chunk ->
                        chunk.text?.let { sb.append(it) }
                    }
                }
                val cleaned = sb.toString().trim().trim('"')
                if (cleaned.length >= 16) {
                    return@withContext Result.success(cleaned)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                lastErr = e
            }
        }
        Result.failure(lastErr ?: IllegalStateException("Could not synthesize description improvement."))
    }

    internal fun parseProposalJson(
        rawJson: String,
        fallbackRequest: String
    ): ToolCreationProposal {
        val cleaned = extractJsonObject(rawJson)
        val root = JSONObject(cleaned)

        val rawToolId = root.optString("toolId").ifBlank { fallbackRequest.take(28) }
        var safeId = AutoToolValidator.sanitizeToolId(rawToolId)
        val existingIds = dynamicToolRegistry.getBuiltInToolIds()
        if (safeId in existingIds || safeId == "propose_new_tool") {
            safeId = "${safeId.take(38)}_workflow"
        }

        val paramArray = root.optJSONArray("parameters") ?: JSONArray()
        val params = buildList {
            for (i in 0 until paramArray.length()) {
                val obj = paramArray.optJSONObject(i) ?: continue
                val pName = AutoToolValidator.sanitizeToolId(obj.optString("name"))
                val pType = enumValues<ToolParamType>().firstOrNull {
                    it.name.equals(obj.optString("type"), ignoreCase = true)
                } ?: ToolParamType.STRING
                val enumsArr = obj.optJSONArray("enumValues") ?: JSONArray()
                val enumList = buildList {
                    for (j in 0 until enumsArr.length()) {
                        val v = enumsArr.optString(j).trim()
                        if (v.isNotEmpty()) add(v)
                    }
                }
                add(
                    ToolParameterSpec(
                        name = pName,
                        type = if (pType == ToolParamType.ENUM && enumList.isEmpty()) ToolParamType.STRING else pType,
                        description = obj.optString("description").ifBlank { "Input parameter $pName" },
                        required = obj.optBoolean("required", true),
                        enumValues = enumList
                    )
                )
            }
        }

        val permsArray = root.optJSONArray("requiredPermissions") ?: JSONArray()
        val perms = buildList {
            for (i in 0 until permsArray.length()) {
                val p = permsArray.optString(i).trim()
                if (p.isNotEmpty()) add(p)
            }
        }

        val stepsArray = root.optJSONArray("workflowSteps") ?: JSONArray()
        val steps = buildList {
            for (i in 0 until stepsArray.length()) {
                val obj = stepsArray.optJSONObject(i) ?: continue
                val targetTool = obj.optString("toolName").trim()
                if (targetTool.isBlank()) continue
                val argsMap = linkedMapOf<String, String>()
                val argsRaw = obj.optString("argsJson").trim()
                if (argsRaw.startsWith("{")) {
                    runCatching {
                        val parsedArgs = JSONObject(argsRaw)
                        val keys = parsedArgs.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            argsMap[k] = parsedArgs.opt(k)?.toString().orEmpty()
                        }
                    }
                }
                add(
                    DynamicToolStep(
                        toolName = targetTool,
                        argsTemplate = argsMap,
                        note = obj.optString("note").trim()
                    )
                )
            }
        }

        val safeFallbackSteps = if (steps.isEmpty()) {
            listOf(
                DynamicToolStep(
                    toolName = "get_daily_briefing",
                    argsTemplate = emptyMap(),
                    note = "Default status check workflow step"
                )
            )
        } else steps

        return ToolCreationProposal(
            proposalId = UUID.randomUUID().toString(),
            toolId = safeId,
            toolName = root.optString("toolName").ifBlank {
                safeId.split('_').joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } }
            },
            description = root.optString("description").ifBlank {
                "Custom approved MYRA workflow for: $fallbackRequest"
            },
            category = root.optString("category").ifBlank { "Auto-Created Workflows" },
            missingCapabilitySummary = root.optString("missingCapabilitySummary").ifBlank { fallbackRequest },
            analysisNotes = root.optString("analysisNotes").ifBlank { "Generated automatically for developer review." },
            parameters = params,
            requiredPermissions = perms,
            requiresConfirmation = root.optBoolean("requiresConfirmation", false),
            workflowSteps = safeFallbackSteps,
            kotlinCode = root.optString("kotlinCode").ifBlank {
                buildDefaultKotlinPreview(safeId, safeFallbackSteps)
            }
        )
    }

    private fun extractJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        return if (start >= 0 && end > start) raw.substring(start, end + 1) else "{}"
    }

    private fun buildDefaultKotlinPreview(toolId: String, steps: List<DynamicToolStep>): String = buildString {
        appendLine("suspend fun execute_$toolId(")
        appendLine("    args: Map<String, String>,")
        appendLine("    dispatcher: suspend (String, Map<String, String>) -> Boolean")
        appendLine("): Boolean {")
        steps.forEach { step ->
            appendLine("    // Step: ${step.note.ifBlank { step.toolName }}")
            appendLine("    if (!dispatcher(\"${step.toolName}\", args)) return false")
        }
        appendLine("    return true")
        appendLine("}")
    }

    companion object {
        private const val TAG = "AutoToolCreatorService"
    }
}

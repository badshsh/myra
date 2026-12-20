/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.codingagent

import android.util.Log
import com.example.core.toFriendlyMessage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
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
class AndroidAppCodingAgentService @Inject constructor() {

    private val projectSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "appName" to Schema.string("Short Android app name (under 24 characters)"),
                "packageName" to Schema.string("Valid reverse-domain Android package name such as com.example.myapp"),
                "architectureSummary" to Schema.string("Concise 2-3 sentence summary of MVVM architecture, state management, and screens"),
                "screens" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "name" to Schema.string("Screen title"),
                            "headline" to Schema.string("Main header displayed inside the screen"),
                            "subtitle" to Schema.string("Short supportive copy"),
                            "primaryActionLabel" to Schema.string("Primary button label"),
                            "components" to Schema.array(
                                items = Schema.string("UI card, metric, input, or list item summary")
                            )
                        )
                    ),
                    description = "Interactive screen specs rendered in the mobile preview"
                ),
                "dependencies" to Schema.array(
                    items = Schema.string("Gradle library artifact coordinates or Material 3 feature")
                ),
                "files" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "path" to Schema.string("Relative project file path, e.g. app/src/main/java/com/example/app/MainActivity.kt"),
                            "language" to Schema.string("kotlin, xml, gradle, or markdown"),
                            "content" to Schema.string("Complete compilable file source code without placeholders or TODO stubs")
                        )
                    ),
                    description = "Complete Android Studio project source files including build.gradle.kts, AndroidManifest.xml, Theme.kt, ViewModel, and Compose screens"
                ),
                "buildReadme" to Schema.string("Short instructions to open and run the exported ZIP in Android Studio")
            )
        )
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = PRIMARY_MODEL_ID,
            generationConfig = generationConfig {
                temperature = 0.2f
                maxOutputTokens = MAX_OUTPUT_TOKENS
                responseMimeType = "application/json"
                responseSchema = projectSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = content {
                text(SYSTEM_PROMPT)
            }
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = FALLBACK_MODEL_ID,
            generationConfig = generationConfig {
                temperature = 0.25f
                maxOutputTokens = MAX_OUTPUT_TOKENS
                responseMimeType = "application/json"
                responseSchema = projectSchema
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = content {
                text(SYSTEM_PROMPT)
            }
        )
    }

    suspend fun generateAndroidProject(
        prompt: String,
        onStreamProgress: (charsReceived: Int, modelLabel: String) -> Unit = { _, _ -> }
    ): Result<GeneratedAndroidProject> = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Describe the Android app you want MYRA to build."))
        }
        val requestPrompt = buildString {
            appendLine("Build a complete, production-clean Kotlin + Jetpack Compose Material 3 Android app project for:")
            appendLine(cleanPrompt)
            appendLine()
            appendLine("Include at minimum these files:")
            appendLine("1. settings.gradle.kts")
            appendLine("2. build.gradle.kts (root)")
            appendLine("3. app/build.gradle.kts")
            appendLine("4. app/src/main/AndroidManifest.xml")
            appendLine("5. app/src/main/res/values/strings.xml")
            appendLine("6. Theme.kt with Material 3 ColorScheme")
            appendLine("7. ViewModel / State file with real interactive logic (no TODO stubs)")
            appendLine("8. MainActivity.kt & Jetpack Compose Screen file(s)")
        }
        executeStructuredGeneration(
            originalPrompt = cleanPrompt,
            modelPrompt = requestPrompt,
            onStreamProgress = onStreamProgress
        )
    }

    suspend fun refineAndroidProject(
        existing: GeneratedAndroidProject,
        instruction: String,
        onStreamProgress: (charsReceived: Int, modelLabel: String) -> Unit = { _, _ -> }
    ): Result<GeneratedAndroidProject> = withContext(Dispatchers.IO) {
        val cleanInstruction = instruction.trim()
        if (cleanInstruction.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter what you want to add or improve."))
        }
        val existingManifest = existing.files.joinToString("\n") { file ->
            "- ${file.path} (${file.content.length} chars)"
        }
        val requestPrompt = buildString {
            appendLine("Update and refine this existing Android Kotlin + Jetpack Compose project:")
            appendLine("App Name: ${existing.appName}")
            appendLine("Package: ${existing.packageName}")
            appendLine("Original Goal: ${existing.prompt}")
            appendLine("Current Files:")
            appendLine(existingManifest)
            appendLine()
            appendLine("User Refinement Request:")
            appendLine(cleanInstruction)
            appendLine()
            appendLine("Return the complete updated Android Studio project JSON with all required files updated cleanly.")
        }
        executeStructuredGeneration(
            originalPrompt = "${existing.prompt} · Refined: $cleanInstruction",
            modelPrompt = requestPrompt,
            existingId = existing.id,
            onStreamProgress = onStreamProgress
        )
    }

    private suspend fun executeStructuredGeneration(
        originalPrompt: String,
        modelPrompt: String,
        existingId: String? = null,
        onStreamProgress: (charsReceived: Int, modelLabel: String) -> Unit
    ): Result<GeneratedAndroidProject> {
        val attempts = listOf(
            AttemptSpec(primaryModel, PRIMARY_MODEL_ID, PRIMARY_TIMEOUT_MS, "MYRA 4 Hydrogen"),
            AttemptSpec(fallbackModel, FALLBACK_MODEL_ID, FALLBACK_TIMEOUT_MS, "MYRA 3.5 Flash-Lite")
        )
        var lastError: Throwable? = null

        for ((index, attempt) in attempts.withIndex()) {
            try {
                val rawJson = withTimeout(attempt.timeoutMs) {
                    val builder = StringBuilder()
                    attempt.model.generateContentStream(modelPrompt).collect { chunk ->
                        val piece = chunk.text.orEmpty()
                        if (piece.isNotEmpty()) {
                            builder.append(piece)
                            onStreamProgress(builder.length, attempt.label)
                        }
                    }
                    builder.toString()
                }
                val parsed = parseProjectJson(
                    rawJson = rawJson,
                    originalPrompt = originalPrompt,
                    existingId = existingId
                )
                return Result.success(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimeoutCancellationException) {
                lastError = IllegalStateException(
                    "Code generation timed out on ${attempt.label} (${attempt.timeoutMs / 1000}s).",
                    e
                )
                Log.w(TAG, "Coding Agent timeout on ${attempt.modelId}", e)
            } catch (e: QuotaExceededException) {
                lastError = e
                Log.w(TAG, "Coding Agent quota hit on ${attempt.modelId}", e)
            } catch (e: ServerException) {
                lastError = e
                Log.w(TAG, "Coding Agent server error on ${attempt.modelId}", e)
            } catch (e: Exception) {
                lastError = e
                Log.e(TAG, "Coding Agent generation error on ${attempt.modelId}", e)
                if (index == attempts.lastIndex) break
            }
        }

        val err = lastError ?: IllegalStateException("Coding Agent could not generate project files.")
        return Result.failure(IllegalStateException(err.toFriendlyMessage("Android app generation failed.")))
    }

    internal fun parseProjectJson(
        rawJson: String,
        originalPrompt: String,
        existingId: String? = null
    ): GeneratedAndroidProject {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "Empty JSON response from MYRA Coding Agent." }
        val root = JSONObject(trimmed)

        val appName = root.optString("appName", "").trim().ifBlank { "MyraGeneratedApp" }
        val packageName = root.optString("packageName", "")
            .trim()
            .ifBlank { "com.example.${appName.lowercase().filter { it.isLetterOrDigit() }.ifBlank { "app" }}" }
        val summary = root.optString("architectureSummary", "").trim()
            .ifBlank { "Clean MVVM Kotlin & Jetpack Compose Material 3 app." }
        val readme = root.optString("buildReadme", "").trim()
            .ifBlank { "Open this folder in Android Studio Ladybug or newer and click Run." }

        val screens = mutableListOf<GeneratedScreenSpec>()
        val screensArray = root.optJSONArray("screens") ?: JSONArray()
        for (i in 0 until screensArray.length()) {
            val item = screensArray.optJSONObject(i) ?: continue
            val comps = mutableListOf<String>()
            val compArray = item.optJSONArray("components") ?: JSONArray()
            for (c in 0 until compArray.length()) {
                val txt = compArray.optString(c, "").trim()
                if (txt.isNotEmpty()) comps += txt
            }
            screens += GeneratedScreenSpec(
                name = item.optString("name", "Screen ${i + 1}").trim().ifBlank { "Screen ${i + 1}" },
                headline = item.optString("headline", appName).trim().ifBlank { appName },
                subtitle = item.optString("subtitle", "").trim(),
                primaryActionLabel = item.optString("primaryActionLabel", "Action").trim().ifBlank { "Action" },
                components = comps
            )
        }

        val deps = mutableListOf<String>()
        val depsArray = root.optJSONArray("dependencies") ?: JSONArray()
        for (i in 0 until depsArray.length()) {
            val d = depsArray.optString(i, "").trim()
            if (d.isNotEmpty()) deps += d
        }

        val files = mutableListOf<GeneratedAppFile>()
        val filesArray = root.optJSONArray("files") ?: JSONArray()
        for (i in 0 until filesArray.length()) {
            val f = filesArray.optJSONObject(i) ?: continue
            val path = f.optString("path", "").trim().trimStart('/')
            val content = f.optString("content", "")
            if (path.isNotBlank() && content.isNotBlank()) {
                val lang = f.optString("language", inferLanguageFromPath(path)).trim()
                files += GeneratedAppFile(path = path, language = lang, content = content)
            }
        }
        require(files.isNotEmpty()) { "Generated project did not include any source files." }

        if (screens.isEmpty()) {
            screens += GeneratedScreenSpec(
                name = "Home",
                headline = appName,
                subtitle = summary,
                primaryActionLabel = "Get Started",
                components = files.map { it.path.substringAfterLast('/') }.take(4)
            )
        }

        return GeneratedAndroidProject(
            id = existingId ?: "proj_${UUID.randomUUID().toString().take(10)}",
            appName = appName,
            packageName = packageName,
            prompt = originalPrompt,
            architectureSummary = summary,
            screens = screens,
            dependencies = deps,
            files = files,
            buildReadme = readme,
            createdAtMillis = System.currentTimeMillis()
        )
    }

    private fun inferLanguageFromPath(path: String): String = when {
        path.endsWith(".kt") || path.endsWith(".kts") -> "kotlin"
        path.endsWith(".xml") -> "xml"
        path.endsWith(".md") -> "markdown"
        else -> "text"
    }

    private data class AttemptSpec(
        val model: GenerativeModel,
        val modelId: String,
        val timeoutMs: Long,
        val label: String
    )

    companion object {
        private const val TAG = "AndroidCodingAgent"
        const val PRIMARY_MODEL_ID = "gemini-4-hydrogen"
        const val FALLBACK_MODEL_ID = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private const val MAX_OUTPUT_TOKENS = 8192

        private const val SYSTEM_PROMPT =
            "You are a senior Android Kotlin & Jetpack Compose architect. " +
                "Generate clean, modern Material 3 Android Studio project files with real interactive Compose UI, " +
                "StateFlow ViewModels, proper imports, and zero TODO placeholders. " +
                "Keep code concise yet complete and compilable."
    }
}

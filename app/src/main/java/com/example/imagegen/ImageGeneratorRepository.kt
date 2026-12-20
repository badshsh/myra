/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.imagegen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.conversation.UnifiedConversationCoordinator
import com.example.core.toFriendlyMessage
import com.example.data.repository.SettingsRepository
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCatalog
import com.example.media.ChatImageStorage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

enum class ImageGenAspectRatio(
    val label: String,
    val badge: String
) {
    SQUARE_1_1("1:1", "Square"),
    LANDSCAPE_16_9("16:9", "Wide"),
    PORTRAIT_9_16("9:16", "Portrait"),
    CLASSIC_4_3("4:3", "Classic")
}

enum class ImageGenStylePreset(
    val label: String,
    val promptSuffix: String
) {
    NATURAL("Natural", ""),
    PHOTOREAL("Photoreal", "photorealistic photography, crisp natural lighting, high detail"),
    ANIME("Anime", "vibrant modern anime illustration style, expressive lighting, clean lines"),
    RENDER_3D("3D Render", "stylized 3D studio render, soft volumetric lighting, smooth textures"),
    MINIMAL("Minimal", "clean minimalist editorial art, balanced composition, modern palette"),
    WATERCOLOR("Watercolor", "hand-painted watercolor illustration, textured paper, atmospheric washes")
}

@Serializable
data class GeneratedImageRecord(
    val id: String,
    val prompt: String,
    val aspectRatioLabel: String,
    val styleLabel: String,
    val imageUri: String,
    val createdAtMillis: Long,
    val modelId: String = ModelCatalog.DEFAULT_IMAGE_MODEL
)

data class ImageStudioLaunchDraft(
    val id: String = UUID.randomUUID().toString(),
    val prompt: String = "",
    val referenceImageUri: String? = null
)

@OptIn(PublicPreviewAPI::class)
@Singleton
class ImageGeneratorRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val chatImageStorage: ChatImageStorage,
    private val unifiedConversationCoordinator: UnifiedConversationCoordinator,
    private val settingsRepository: SettingsRepository,
    private val okHttpClient: OkHttpClient
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val historyFile: File
        get() = File(context.filesDir, HISTORY_FILE_NAME)

    private val generationMutex = Mutex()
    private val rateLimitCooldownUntilMs = ConcurrentHashMap<String, Long>()
    @Volatile
    private var firebaseQuotaZeroUntilMs: Long = 0L

    private val _history = MutableStateFlow<List<GeneratedImageRecord>>(loadHistoryFromDisk())
    val history: StateFlow<List<GeneratedImageRecord>> = _history.asStateFlow()

    private val _stagedLaunchDraft = MutableStateFlow<ImageStudioLaunchDraft?>(null)
    val stagedLaunchDraft: StateFlow<ImageStudioLaunchDraft?> = _stagedLaunchDraft.asStateFlow()

    fun stageLaunchDraft(prompt: String, referenceImageUri: String? = null) {
        _stagedLaunchDraft.value = ImageStudioLaunchDraft(
            prompt = prompt.trim(),
            referenceImageUri = referenceImageUri?.takeIf { it.isNotBlank() }
        )
    }

    fun consumeLaunchDraft(): ImageStudioLaunchDraft? {
        val current = _stagedLaunchDraft.value
        _stagedLaunchDraft.value = null
        return current
    }

    private fun buildFirebaseImageModel(
        modelId: String,
        aspectRatio: ImageGenAspectRatio,
        includeImageConfig: Boolean
    ): GenerativeModel {
        val sdkAspect = when (aspectRatio) {
            ImageGenAspectRatio.LANDSCAPE_16_9 -> AspectRatio.LANDSCAPE_16x9
            ImageGenAspectRatio.PORTRAIT_9_16 -> AspectRatio.PORTRAIT_9x16
            ImageGenAspectRatio.CLASSIC_4_3 -> AspectRatio.LANDSCAPE_4x3
            ImageGenAspectRatio.SQUARE_1_1 -> AspectRatio.SQUARE_1x1
        }
        return Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelId,
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                if (modelId == ModelCatalog.DEFAULT_IMAGE_MODEL) {
                    // ThinkingLevel.MINIMAL minimizes latency & token quota on Nano Banana 2.1 (never use LOW)
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = ThinkingLevel.MINIMAL
                    }
                }
                if (includeImageConfig && aspectRatio != ImageGenAspectRatio.SQUARE_1_1) {
                    imageConfig = ImageConfig.builder()
                        .setAspectRatio(sdkAspect)
                        .setImageSize(ImageSize.SIZE_1K)
                        .build()
                }
            }
        )
    }

    internal fun buildOrderedCandidateModels(preferredModelId: String): List<String> {
        val allSupported = listOf(
            ModelCatalog.DEFAULT_IMAGE_MODEL,
            ModelCatalog.FALLBACK_IMAGE_MODEL,
            ModelCatalog.PRO_IMAGE_MODEL
        )
        val normalizedPreferred = preferredModelId.trim().takeIf { it in allSupported }
            ?: ModelCatalog.DEFAULT_IMAGE_MODEL
        val ordered = (listOf(normalizedPreferred) + allSupported).distinct()
        val now = System.currentTimeMillis()
        val activeModels = ordered.filter { modelId ->
            (rateLimitCooldownUntilMs[modelId] ?: 0L) <= now
        }
        // Put cooled-down models behind available models, never dropping them completely
        val cooledModels = ordered.filterNot { it in activeModels }
        return activeModels + cooledModels
    }

    fun detectAspectRatio(bitmap: Bitmap): ImageGenAspectRatio {
        val w = bitmap.width.toFloat().coerceAtLeast(1f)
        val h = bitmap.height.toFloat().coerceAtLeast(1f)
        val ratio = w / h
        return when {
            ratio >= 1.52f -> ImageGenAspectRatio.LANDSCAPE_16_9
            ratio <= 0.72f -> ImageGenAspectRatio.PORTRAIT_9_16
            ratio >= 1.18f -> ImageGenAspectRatio.CLASSIC_4_3
            else -> ImageGenAspectRatio.SQUARE_1_1
        }
    }

    suspend fun generateKeyframeBitmap(
        prompt: String,
        aspectRatio: ImageGenAspectRatio = ImageGenAspectRatio.LANDSCAPE_16_9,
        referenceBitmap: Bitmap? = null,
        preferredModelId: String = ModelCatalog.DEFAULT_IMAGE_MODEL,
        onStatusProgress: (String) -> Unit = {}
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        val clean = prompt.trim()
        if (clean.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Empty keyframe prompt."))
        }
        synthesizeBitmapInternal(
            rawCleanPrompt = clean,
            visualSubject = cleanVisualPrompt(clean),
            aspectRatio = aspectRatio,
            style = ImageGenStylePreset.NATURAL,
            referenceBitmap = referenceBitmap,
            preferredModelId = preferredModelId,
            compactKeyframe = true,
            onStatusProgress = onStatusProgress
        ).map { it.first }
    }

    suspend fun generateImage(
        prompt: String,
        aspectRatio: ImageGenAspectRatio = ImageGenAspectRatio.SQUARE_1_1,
        style: ImageGenStylePreset = ImageGenStylePreset.NATURAL,
        referenceBitmap: Bitmap? = null,
        preferredModelId: String = ModelCatalog.DEFAULT_IMAGE_MODEL,
        onStatusProgress: (String) -> Unit = {}
    ): Result<GeneratedImageRecord> = withContext(Dispatchers.IO) {
        val rawCleanPrompt = prompt.trim()
        if (rawCleanPrompt.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter an image prompt first."))
        }

        val visualSubject = if (referenceBitmap != null) {
            cleanEditPrompt(rawCleanPrompt)
        } else {
            cleanVisualPrompt(rawCleanPrompt)
        }

        val synthResult = synthesizeBitmapInternal(
            rawCleanPrompt = rawCleanPrompt,
            visualSubject = visualSubject,
            aspectRatio = aspectRatio,
            style = style,
            referenceBitmap = referenceBitmap,
            preferredModelId = preferredModelId,
            onStatusProgress = onStatusProgress
        )

        synthResult.fold(
            onSuccess = { (bmp, modelId) ->
                saveAndReturnRecord(rawCleanPrompt, aspectRatio, style, modelId, bmp)
            },
            onFailure = { err ->
                Result.failure(err)
            }
        )
    }

    private suspend fun synthesizeBitmapInternal(
        rawCleanPrompt: String,
        visualSubject: String,
        aspectRatio: ImageGenAspectRatio,
        style: ImageGenStylePreset,
        referenceBitmap: Bitmap?,
        preferredModelId: String,
        compactKeyframe: Boolean = false,
        onStatusProgress: (String) -> Unit
    ): Result<Pair<Bitmap, String>> {
        val preparedReference = referenceBitmap?.let { scaleReferenceBitmap(it) }
        val basePrompt = if (preparedReference != null) {
            buildGeminiStyleEditPrompt(visualSubject)
        } else {
            visualSubject
        }
        val finalPrompt = buildString {
            append(basePrompt)
            if (style.promptSuffix.isNotBlank()) {
                append(", ")
                append(style.promptSuffix)
            }
        }

        return generationMutex.withLock {
            val currentSettings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull()
            val customKey = runCatching { settingsRepository.getDecryptedTextApiKey() }.getOrDefault("").trim()
            val isOpenRouterKey = customKey.startsWith("sk-or-", ignoreCase = true)
            val hasPersonalGeminiKey = customKey.isNotBlank() && !isOpenRouterKey
            val preferPersonalKey = currentSettings?.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY &&
                customKey.isNotBlank()

            val candidates = buildOrderedCandidateModels(preferredModelId)
            var lastError: Throwable? = null

            if (preferPersonalKey) {
                if (isOpenRouterKey) {
                    currentCoroutineContext().ensureActive()
                    onStatusProgress(
                        if (preparedReference != null) "Editing photo via OpenRouter..."
                        else "Creating image via OpenRouter..."
                    )
                    val orResult = generateViaOpenRouter(
                        apiKey = customKey,
                        prompt = finalPrompt,
                        aspectRatio = aspectRatio,
                        referenceBitmap = preparedReference
                    )
                    if (orResult.isSuccess) {
                        val bmp = orResult.getOrNull()
                        if (bmp != null) {
                            return@withLock Result.success(bmp to ModelCatalog.OPENROUTER_IMAGE_MODEL)
                        }
                    } else {
                        lastError = orResult.exceptionOrNull()
                    }
                } else if (hasPersonalGeminiKey) {
                    for (modelId in candidates) {
                        currentCoroutineContext().ensureActive()
                        onStatusProgress(
                            if (preparedReference != null) "Editing photo with ${ModelCatalog.displayLabelForModel(modelId)}..."
                            else "Creating image with ${ModelCatalog.displayLabelForModel(modelId)}..."
                        )
                        val restResult = generateViaPersonalGeminiKey(
                            apiKey = customKey,
                            modelId = modelId,
                            prompt = finalPrompt,
                            aspectRatio = aspectRatio,
                            referenceBitmap = preparedReference
                        )
                        if (restResult.isSuccess) {
                            val bmp = restResult.getOrNull()
                            if (bmp != null) {
                                return@withLock Result.success(bmp to modelId)
                            }
                        } else {
                            val err = restResult.exceptionOrNull()
                            lastError = err
                            if (err != null && isRateLimitError(err)) {
                                markCooldown(modelId)
                                delay(RETRY_BACKOFF_MS)
                                continue
                            }
                            if (err != null && !isRetryableImageError(err)) {
                                break
                            }
                        }
                    }
                }
            }

            // Primary Firebase AI Logic pipeline with Nano Banana failover + backoff
            val skipFirebaseForQuotaZero = System.currentTimeMillis() < firebaseQuotaZeroUntilMs
            if (skipFirebaseForQuotaZero) {
                lastError = IllegalStateException("Quota exceeded: limit: 0")
            } else {
                for ((index, modelId) in candidates.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val label = ModelCatalog.displayLabelForModel(modelId)
                    onStatusProgress(
                        when {
                            preparedReference != null && index == 0 -> "Editing photo with $label..."
                            index == 0 -> "Creating image with $label..."
                            else -> "Switching to $label to finish faster..."
                        }
                    )

                    val attemptResult = runFirebaseImageAttempt(
                        modelId = modelId,
                        prompt = finalPrompt,
                        aspectRatio = aspectRatio,
                        referenceBitmap = preparedReference
                    )

                    if (attemptResult.isSuccess) {
                        val bmp = attemptResult.getOrNull()
                        if (bmp != null) {
                            return@withLock Result.success(bmp to modelId)
                        }
                    } else {
                        val err = attemptResult.exceptionOrNull()
                        if (err is CancellationException && err !is TimeoutCancellationException) {
                            throw err
                        }
                        lastError = err
                        Log.w(TAG, "Image generation attempt failed on $modelId: ${err?.message}")

                        if (err != null && isBillingOrQuotaZeroError(err)) {
                            firebaseQuotaZeroUntilMs = System.currentTimeMillis() + QUOTA_ZERO_SKIP_MS
                            candidates.forEach { markCooldown(it) }
                            break
                        } else if (err != null && isRateLimitError(err)) {
                            markCooldown(modelId)
                            if (index < candidates.lastIndex) {
                                onStatusProgress("Rate limit reached on $label — trying next Nano Banana engine...")
                                delay(RETRY_BACKOFF_MS)
                                continue
                            }
                        } else if (err != null && isRetryableImageError(err) && index < candidates.lastIndex) {
                            delay(700L)
                            continue
                        } else if (err != null && !isRetryableImageError(err)) {
                            break
                        }
                    }
                }
            }

            // Optional saved personal key fallback if primary Firebase AI hit rate-limit/quota
            if (!preferPersonalKey && customKey.isNotBlank() && lastError != null &&
                (isRateLimitError(lastError) || isRetryableImageError(lastError))
            ) {
                if (isOpenRouterKey) {
                    currentCoroutineContext().ensureActive()
                    onStatusProgress("Retrying via saved OpenRouter key...")
                    val orResult = generateViaOpenRouter(
                        apiKey = customKey,
                        prompt = finalPrompt,
                        aspectRatio = aspectRatio,
                        referenceBitmap = preparedReference
                    )
                    if (orResult.isSuccess) {
                        val bmp = orResult.getOrNull()
                        if (bmp != null) {
                            return@withLock Result.success(bmp to ModelCatalog.OPENROUTER_IMAGE_MODEL)
                        }
                    } else {
                        lastError = orResult.exceptionOrNull() ?: lastError
                    }
                } else {
                    for (modelId in candidates) {
                        currentCoroutineContext().ensureActive()
                        onStatusProgress("Retrying via saved Gemini key (${ModelCatalog.displayLabelForModel(modelId)})...")
                        val restResult = generateViaPersonalGeminiKey(
                            apiKey = customKey,
                            modelId = modelId,
                            prompt = finalPrompt,
                            aspectRatio = aspectRatio,
                            referenceBitmap = preparedReference
                        )
                        if (restResult.isSuccess) {
                            val bmp = restResult.getOrNull()
                            if (bmp != null) {
                                return@withLock Result.success(bmp to modelId)
                            }
                        } else {
                            lastError = restResult.exceptionOrNull() ?: lastError
                        }
                    }
                }
            }

            // Keyless free AI fallback (supports BOTH Text-to-Image AND Gemini Vision-Guided Photo Editing)
            val canRunFreeCloudFallback = lastError == null ||
                isRateLimitError(lastError) ||
                isRetryableImageError(lastError) ||
                isBillingOrQuotaZeroError(lastError)

            if (canRunFreeCloudFallback) {
                currentCoroutineContext().ensureActive()
                val diffusionPrompt = if (preparedReference != null) {
                    onStatusProgress("Analyzing uploaded photo with MYRA Vision to apply edits...")
                    buildVisionGuidedEditPrompt(
                        referenceBitmap = preparedReference,
                        editInstruction = visualSubject,
                        style = style
                    )
                } else {
                    translatePromptToEnglishIfNeeded(finalPrompt)
                }

                val targetAspect = if (preparedReference != null && aspectRatio == ImageGenAspectRatio.SQUARE_1_1) {
                    detectAspectRatio(preparedReference)
                } else {
                    aspectRatio
                }

                onStatusProgress(
                    if (preparedReference != null) "Applying photo edit with MYRA Vision Edit..."
                    else "Nano Banana busy — painting via MYRA Free Art (Flux)..."
                )
                val fluxResult = generateViaPollinationsFlux(
                    prompt = diffusionPrompt,
                    aspectRatio = targetAspect,
                    compactKeyframe = compactKeyframe
                )
                if (fluxResult.isSuccess) {
                    val bmp = fluxResult.getOrNull()
                    if (bmp != null) {
                        val usedId = if (preparedReference != null) {
                            ModelCatalog.FREE_VISION_EDIT_MODEL
                        } else {
                            ModelCatalog.FREE_FLUX_IMAGE_MODEL
                        }
                        return@withLock Result.success(bmp to usedId)
                    }
                } else {
                    Log.w(TAG, "Pollinations Flux fallback failed: ${fluxResult.exceptionOrNull()?.message}")
                }

                currentCoroutineContext().ensureActive()
                onStatusProgress("Switching to MYRA Community Art cloud engine...")
                val hordeResult = generateViaAiHorde(
                    prompt = diffusionPrompt,
                    aspectRatio = targetAspect,
                    compactKeyframe = compactKeyframe,
                    onStatusProgress = onStatusProgress
                )
                if (hordeResult.isSuccess) {
                    val bmp = hordeResult.getOrNull()
                    if (bmp != null) {
                        val usedId = if (preparedReference != null) {
                            ModelCatalog.FREE_VISION_EDIT_MODEL
                        } else {
                            ModelCatalog.FREE_HORDE_IMAGE_MODEL
                        }
                        return@withLock Result.success(bmp to usedId)
                    }
                } else {
                    Log.w(TAG, "AI Horde fallback failed: ${hordeResult.exceptionOrNull()?.message}")
                    lastError = hordeResult.exceptionOrNull() ?: lastError
                }
            }

            val err = lastError ?: IllegalStateException("No image was returned by MYRA Image Engine.")
            val friendly = when {
                isRateLimitError(err) ->
                    "Image servers are currently busy. Please retry in a few seconds or add a personal Gemini / OpenRouter key in Settings."
                else -> err.toFriendlyMessage("Image generation failed.")
            }
            Result.failure(IllegalStateException(friendly))
        }
    }

    private suspend fun runFirebaseImageAttempt(
        modelId: String,
        prompt: String,
        aspectRatio: ImageGenAspectRatio,
        referenceBitmap: Bitmap?
    ): Result<Bitmap> {
        return try {
            val bitmap = invokeFirebaseModel(
                modelId = modelId,
                prompt = prompt,
                aspectRatio = aspectRatio,
                referenceBitmap = referenceBitmap,
                includeImageConfig = aspectRatio != ImageGenAspectRatio.SQUARE_1_1
            ) ?: return Result.failure(IllegalStateException("No image was returned by $modelId."))
            Result.success(bitmap)
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                Result.failure(e)
            } else {
                throw e
            }
        } catch (e: Exception) {
            val msg = e.message.orEmpty().lowercase()
            // Retry baseline square config once if non-square ImageConfig parameter caused a 400
            if (aspectRatio != ImageGenAspectRatio.SQUARE_1_1 &&
                ("400" in msg || "aspect" in msg || "imageconfig" in msg || "invalid argument" in msg)
            ) {
                return runCatching {
                    invokeFirebaseModel(
                        modelId = modelId,
                        prompt = prompt,
                        aspectRatio = ImageGenAspectRatio.SQUARE_1_1,
                        referenceBitmap = referenceBitmap,
                        includeImageConfig = false
                    ) ?: throw IllegalStateException("No image was returned by $modelId.")
                }
            }
            Result.failure(e)
        }
    }

    private suspend fun invokeFirebaseModel(
        modelId: String,
        prompt: String,
        aspectRatio: ImageGenAspectRatio,
        referenceBitmap: Bitmap?,
        includeImageConfig: Boolean
    ): Bitmap? {
        val model = buildFirebaseImageModel(modelId, aspectRatio, includeImageConfig)
        return withTimeout(IMAGE_TIMEOUT_MS) {
            val response = if (referenceBitmap != null) {
                model.generateContent(
                    content {
                        image(referenceBitmap)
                        text(prompt)
                    }
                )
            } else {
                model.generateContent(prompt)
            }
            response.candidates.firstOrNull()
                ?.content?.parts
                ?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
                ?.image
        }
    }

    private suspend fun generateViaPersonalGeminiKey(
        apiKey: String,
        modelId: String,
        prompt: String,
        aspectRatio: ImageGenAspectRatio,
        referenceBitmap: Bitmap?
    ): Result<Bitmap> {
        val firstTry = runPersonalGeminiRestCall(
            apiKey = apiKey,
            modelId = modelId,
            prompt = prompt,
            aspectRatio = aspectRatio,
            referenceBitmap = referenceBitmap,
            includeImageConfig = aspectRatio != ImageGenAspectRatio.SQUARE_1_1
        )
        if (firstTry.isSuccess) return firstTry
        val errMsg = firstTry.exceptionOrNull()?.message.orEmpty().lowercase()
        if (aspectRatio != ImageGenAspectRatio.SQUARE_1_1 &&
            ("400" in errMsg || "aspect" in errMsg || "imageconfig" in errMsg || "invalid" in errMsg)
        ) {
            return runPersonalGeminiRestCall(
                apiKey = apiKey,
                modelId = modelId,
                prompt = prompt,
                aspectRatio = ImageGenAspectRatio.SQUARE_1_1,
                referenceBitmap = referenceBitmap,
                includeImageConfig = false
            )
        }
        return firstTry
    }

    private suspend fun runPersonalGeminiRestCall(
        apiKey: String,
        modelId: String,
        prompt: String,
        aspectRatio: ImageGenAspectRatio,
        referenceBitmap: Bitmap?,
        includeImageConfig: Boolean
    ): Result<Bitmap> = runCatching {
        val parts = JSONArray().apply {
            if (referenceBitmap != null) {
                val stream = ByteArrayOutputStream()
                referenceBitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)
                val b64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                put(
                    JSONObject().put(
                        "inlineData",
                        JSONObject().apply {
                            put("mimeType", "image/jpeg")
                            put("data", b64)
                        }
                    )
                )
            }
            put(JSONObject().put("text", prompt))
        }

        val bodyJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", parts)
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseModalities", JSONArray().put("IMAGE"))
                    if (includeImageConfig && aspectRatio != ImageGenAspectRatio.SQUARE_1_1) {
                        put(
                            "imageConfig",
                            JSONObject().put("aspectRatio", aspectRatio.label)
                        )
                    }
                }
            )
        }

        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        withTimeout(IMAGE_TIMEOUT_MS) {
            okHttpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("MYRA Image HTTP ${response.code}: ${rawBody.take(240)}")
                }
                val root = JSONObject(rawBody)
                val candidates = root.optJSONArray("candidates") ?: JSONArray()
                for (c in 0 until candidates.length()) {
                    val resParts = candidates.getJSONObject(c)
                        .optJSONObject("content")
                        ?.optJSONArray("parts") ?: continue
                    for (p in 0 until resParts.length()) {
                        val inline = resParts.getJSONObject(p).optJSONObject("inlineData")
                            ?: resParts.getJSONObject(p).optJSONObject("inline_data")
                            ?: continue
                        val b64 = inline.optString("data", "")
                        if (b64.isNotBlank()) {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (decoded != null) return@withTimeout decoded
                        }
                    }
                }
                throw IllegalStateException("No image bytes returned by $modelId.")
            }
        }
    }

    private suspend fun generateViaOpenRouter(
        apiKey: String,
        prompt: String,
        aspectRatio: ImageGenAspectRatio,
        referenceBitmap: Bitmap?
    ): Result<Bitmap> = runCatching {
        val contentArray = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "text")
                put("text", prompt)
            })
            if (referenceBitmap != null) {
                val stream = ByteArrayOutputStream()
                referenceBitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)
                val b64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
                put(JSONObject().apply {
                    put("type", "image_url")
                    put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                })
            }
        }

        val bodyJson = JSONObject().apply {
            put("model", ModelCatalog.OPENROUTER_IMAGE_MODEL)
            put("modalities", JSONArray().put("image").put("text"))
            put(
                "messages",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", contentArray)
                    }
                )
            )
            if (aspectRatio != ImageGenAspectRatio.SQUARE_1_1) {
                put("image_config", JSONObject().put("aspect_ratio", aspectRatio.label))
            }
        }

        val request = Request.Builder()
            .url("https://openrouter.ai/api/v1/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .header("X-Title", "MYRA AI Assistant")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()

        withTimeout(IMAGE_TIMEOUT_MS) {
            okHttpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("OpenRouter Image HTTP ${response.code}: ${rawBody.take(240)}")
                }
                val root = JSONObject(rawBody)
                val message = root.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                val images = message?.optJSONArray("images")
                val firstUrl = images?.optJSONObject(0)
                    ?.optJSONObject("image_url")
                    ?.optString("url")
                    .orEmpty()
                if (firstUrl.isBlank()) {
                    throw IllegalStateException("OpenRouter returned no image payload.")
                }
                decodeDataUriOrDownload(firstUrl)
                    ?: throw IllegalStateException("Unable to decode image from OpenRouter response.")
            }
        }
    }

    private suspend fun translatePromptToEnglishIfNeeded(prompt: String): String {
        val hasNonAscii = prompt.any { it.code > 127 }
        if (!hasNonAscii) return prompt
        return runCatching {
            withTimeout(10_000L) {
                val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                    modelName = ModelCatalog.FALLBACK_TEXT_MODEL,
                    generationConfig = generationConfig {
                        temperature = 0.2f
                        maxOutputTokens = 120
                        thinkingConfig = thinkingConfig {
                            thinkingLevel = ThinkingLevel.MINIMAL
                        }
                    }
                )
                val res = model.generateContent(
                    "Translate this image generation prompt to concise, vivid English visual words only (no quotes, no explanation): $prompt"
                )
                res.text?.trim()?.takeIf { it.isNotBlank() } ?: prompt
            }
        }.getOrDefault(prompt)
    }

    private suspend fun buildVisionGuidedEditPrompt(
        referenceBitmap: Bitmap,
        editInstruction: String,
        style: ImageGenStylePreset
    ): String {
        val styleAddon = if (style.promptSuffix.isNotBlank()) " Style: ${style.promptSuffix}." else ""
        val visionPrompt = runCatching {
            withTimeout(14_000L) {
                val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                    modelName = ModelCatalog.FALLBACK_TEXT_MODEL,
                    generationConfig = generationConfig {
                        temperature = 0.35f
                        maxOutputTokens = 180
                        thinkingConfig = thinkingConfig {
                            thinkingLevel = ThinkingLevel.MINIMAL
                        }
                    }
                )
                val res = model.generateContent(
                    content {
                        image(referenceBitmap)
                        text(
                            "Inspect this uploaded photo and write ONE single vivid English image-generation prompt (under 70 words, no preamble or quotes) " +
                                "that keeps the exact main subject (person/animal/object appearance, pose, expression, framing, camera angle) faithful to the photo " +
                                "while accurately applying this edit request: \"$editInstruction\".$styleAddon"
                        )
                    }
                )
                res.text?.trim()?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()

        return if (!visionPrompt.isNullOrBlank()) {
            visionPrompt
        } else {
            val englishEdit = translatePromptToEnglishIfNeeded(editInstruction)
            if (style.promptSuffix.isNotBlank()) "$englishEdit, ${style.promptSuffix}" else englishEdit
        }
    }

    private suspend fun generateViaPollinationsFlux(
        prompt: String,
        aspectRatio: ImageGenAspectRatio,
        compactKeyframe: Boolean = false
    ): Result<Bitmap> = runCatching {
        val (width, height) = if (compactKeyframe) {
            when (aspectRatio) {
                ImageGenAspectRatio.SQUARE_1_1 -> 640 to 640
                ImageGenAspectRatio.LANDSCAPE_16_9 -> 768 to 432
                ImageGenAspectRatio.PORTRAIT_9_16 -> 432 to 768
                ImageGenAspectRatio.CLASSIC_4_3 -> 640 to 480
            }
        } else {
            when (aspectRatio) {
                ImageGenAspectRatio.SQUARE_1_1 -> 1024 to 1024
                ImageGenAspectRatio.LANDSCAPE_16_9 -> 1280 to 720
                ImageGenAspectRatio.PORTRAIT_9_16 -> 720 to 1280
                ImageGenAspectRatio.CLASSIC_4_3 -> 1024 to 768
            }
        }
        val pathSafePrompt = prompt
            .replace(Regex("[#?/\\\\]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(360)
        val encoded = URLEncoder.encode(pathSafePrompt, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        val seed = Random.nextInt(10_000, 999_999)
        val candidateUrls = listOf(
            "https://image.pollinations.ai/prompt/$encoded?width=$width&height=$height&model=flux&nologo=true&seed=$seed",
            "https://image.pollinations.ai/prompt/$encoded?width=$width&height=$height&model=turbo&nologo=true&seed=$seed",
            "https://image.pollinations.ai/prompt/$encoded?width=$width&height=$height&nologo=true&seed=$seed",
            "https://gen.pollinations.ai/image/$encoded?width=$width&height=$height&model=flux&nologo=true&seed=$seed"
        )

        var lastFailure: Throwable? = null
        for ((idx, url) in candidateUrls.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (idx > 0) delay(500L)
            val attempt = runCatching {
                withTimeout(FREE_FALLBACK_TIMEOUT_MS) {
                    val req = Request.Builder()
                        .url(url)
                        .header("Accept", "image/*")
                        .header("User-Agent", "MYRA-Android/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            throw IllegalStateException("Pollinations HTTP ${resp.code}")
                        }
                        val contentType = resp.header("Content-Type").orEmpty().lowercase()
                        val bytes = resp.body?.bytes() ?: ByteArray(0)
                        if (contentType.startsWith("text/") || contentType.contains("json") || contentType.contains("html")) {
                            throw IllegalStateException("Pollinations returned non-image content ($contentType)")
                        }
                        if (bytes.size <= 1024) {
                            throw IllegalStateException("Pollinations returned empty image payload (${bytes.size} bytes)")
                        }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: throw IllegalStateException("Pollinations image decode failed")
                    }
                }
            }
            if (attempt.isSuccess) {
                return@runCatching attempt.getOrThrow()
            }
            lastFailure = attempt.exceptionOrNull()
        }
        throw (lastFailure ?: IllegalStateException("Pollinations Flux unavailable"))
    }

    private suspend fun generateViaAiHorde(
        prompt: String,
        aspectRatio: ImageGenAspectRatio,
        compactKeyframe: Boolean = false,
        onStatusProgress: (String) -> Unit
    ): Result<Bitmap> = runCatching {
        val (width, height) = if (compactKeyframe) {
            when (aspectRatio) {
                ImageGenAspectRatio.SQUARE_1_1 -> 512 to 512
                ImageGenAspectRatio.LANDSCAPE_16_9 -> 640 to 384
                ImageGenAspectRatio.PORTRAIT_9_16 -> 384 to 640
                ImageGenAspectRatio.CLASSIC_4_3 -> 576 to 448
            }
        } else {
            when (aspectRatio) {
                ImageGenAspectRatio.SQUARE_1_1 -> 512 to 512
                ImageGenAspectRatio.LANDSCAPE_16_9 -> 768 to 448
                ImageGenAspectRatio.PORTRAIT_9_16 -> 448 to 768
                ImageGenAspectRatio.CLASSIC_4_3 -> 640 to 448
            }
        }
        val payload = JSONObject().apply {
            put("prompt", prompt.take(400))
            put("nsfw", false)
            put("censor_nsfw", true)
            put("r2", true)
            put(
                "params",
                JSONObject().apply {
                    put("width", width)
                    put("height", height)
                    put("steps", if (compactKeyframe) 16 else 20)
                    put("n", 1)
                }
            )
        }
        val submitReq = Request.Builder()
            .url("https://aihorde.net/api/v2/generate/async")
            .header("apikey", "0000000000")
            .header("Client-Agent", "MYRA-Android:${BuildConfig.VERSION_NAME}:myra-app")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val jobId = withTimeout(15_000L) {
            okHttpClient.newCall(submitReq).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("AI Horde submit HTTP ${resp.code}: ${raw.take(180)}")
                }
                JSONObject(raw).optString("id").takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("AI Horde returned no job id")
            }
        }

        val deadline = System.currentTimeMillis() + 58_000L
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            delay(2_500L)
            val statusReq = Request.Builder()
                .url("https://aihorde.net/api/v2/generate/status/$jobId")
                .header("Client-Agent", "MYRA-Android:${BuildConfig.VERSION_NAME}:myra-app")
                .get()
                .build()
            val statusJson = withTimeout(10_000L) {
                okHttpClient.newCall(statusReq).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("AI Horde poll HTTP ${resp.code}")
                    }
                    JSONObject(raw)
                }
            }
            if (statusJson.optBoolean("faulted", false)) {
                throw IllegalStateException("AI Horde generation faulted")
            }
            val waitSec = statusJson.optInt("wait_time", 0)
            if (waitSec > 0 && !statusJson.optBoolean("done", false)) {
                onStatusProgress("MYRA Community Art rendering (~${waitSec}s)...")
            }
            if (statusJson.optBoolean("done", false)) {
                val imgRef = statusJson.optJSONArray("generations")
                    ?.optJSONObject(0)
                    ?.optString("img")
                    .orEmpty()
                if (imgRef.isBlank()) {
                    throw IllegalStateException("AI Horde finished without image URL")
                }
                return@runCatching decodeDataUriOrDownload(imgRef)
                    ?: throw IllegalStateException("Unable to decode AI Horde image")
            }
        }
        throw IllegalStateException("AI Horde generation timed out")
    }

    private suspend fun decodeDataUriOrDownload(imageRef: String): Bitmap? {
        if (imageRef.startsWith("data:", ignoreCase = true)) {
            val base64Part = imageRef.substringAfter("base64,", "")
            if (base64Part.isBlank()) return null
            val bytes = Base64.decode(base64Part, Base64.DEFAULT)
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        if (imageRef.startsWith("http://", ignoreCase = true) || imageRef.startsWith("https://", ignoreCase = true)) {
            return withTimeout(25_000L) {
                val req = Request.Builder()
                    .url(imageRef)
                    .header("Accept", "image/*")
                    .get()
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    if (bytes.size <= 1024) return@use null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
        }
        val bytes = Base64.decode(imageRef, Base64.DEFAULT)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }

    private suspend fun saveAndReturnRecord(
        cleanPrompt: String,
        aspectRatio: ImageGenAspectRatio,
        style: ImageGenStylePreset,
        modelId: String,
        bitmap: Bitmap
    ): Result<GeneratedImageRecord> {
        val storedUri = chatImageStorage.saveChatBitmap(bitmap, inGeneratedFolder = true)
            ?: return Result.failure(
                IllegalStateException("Generated image could not be saved to device storage.")
            )
        // Auto-save generated/edited image directly on the phone gallery (never cloud synced).
        runCatching {
            chatImageStorage.saveImageToGallery(
                bitmap = bitmap,
                storedUri = storedUri,
                displayNamePrefix = "MYRA_AI"
            )
        }
        val record = GeneratedImageRecord(
            id = "img_${UUID.randomUUID().toString().take(12)}",
            prompt = cleanPrompt,
            aspectRatioLabel = aspectRatio.label,
            styleLabel = style.label,
            imageUri = storedUri,
            createdAtMillis = System.currentTimeMillis(),
            modelId = modelId
        )
        prependHistoryRecord(record)
        return Result.success(record)
    }

    private fun scaleReferenceBitmap(raw: Bitmap): Bitmap {
        val maxSide = maxOf(raw.width, raw.height)
        if (maxSide <= 1024 || maxSide <= 0) return raw
        val scale = 1024f / maxSide.toFloat()
        return Bitmap.createScaledBitmap(
            raw,
            (raw.width * scale).toInt().coerceAtLeast(1),
            (raw.height * scale).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun markCooldown(modelId: String) {
        rateLimitCooldownUntilMs[modelId] = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
    }

    internal fun buildGeminiStyleEditPrompt(editInstruction: String): String {
        val clean = cleanEditPrompt(editInstruction)
        return "Edit the attached reference photo accurately according to this instruction: $clean. " +
            "Preserve the main subject's identity, face, pose, lighting realism, and composition unless explicitly asked to transform them."
    }

    internal fun cleanEditPrompt(rawPrompt: String): String {
        val original = rawPrompt.trim()
        if (original.isEmpty()) return ""
        var cleaned = original
        val editWrapperPatterns = listOf(
            Regex("^(?i)(?:/edit|please\\s+)?(?:edit|remix|modify|adjust|retouch)\\s+(?:this\\s+)?(?:photo|image|picture|pic)\\s*(?:and|to|by|with|:|-)?\\s*"),
            Regex("(?i)\\b(?:this\\s+)?(?:photo|image|picture|pic|chobi)\\s+(?:edit|remix)\\s*(?:koro|kore\\s+dao|daw|dao|please)?\\b"),
            Regex("^(?:দয়া করে\\s+)?(?:এই\\s+)?(?:ছবিটা|ছবিটি|ফটোটা|ফটো|ইমেজ)\\s*(?:এডিট করো|এডিট কর|ঠিক করো)\\s*[:\\-]*\\s*")
        )
        for (pattern in editWrapperPatterns) {
            cleaned = pattern.replace(cleaned, " ")
        }
        cleaned = cleaned.replace(Regex("\\s+"), " ").trim().trim(':', '-', ',', '.')
        return cleaned.ifBlank { original }
    }

    internal fun cleanVisualPrompt(rawPrompt: String): String {
        val original = rawPrompt.trim()
        if (original.isEmpty()) return ""
        var cleaned = original
        val commandPatterns = listOf(
            Regex("^(?i)(?:/image|please\\s+)?(?:generate|create|make|draw|render|paint)\\s+(?:an?\\s+)?(?:image|photo|picture|pic|artwork|illustration)\\s+(?:of|for|about)?\\s*[:\\-]*\\s*"),
            Regex("^(?i)imagine\\s+"),
            Regex("(?i)\\b(?:image|photo|picture|pic|chobi)\\s+(?:generator|generate|create|maker)\\s*(?:koro|kore\\s+dao|daw|dao|banao|plz|please)?\\b"),
            Regex("(?i)\\b(?:image|photo|picture|pic|chobi)\\s+(?:banao|ako|toiri\\s+koro|toiri\\s+kor|daw|dao)\\b"),
            Regex("(?i)\\b(?:generator|generate)\\s*(?:koro|kor|kore\\s+dao|dao)?\\b$"),
            Regex("(?i)\\b(?:banao|ako|koro|daw|dao)\\b$"),
            Regex("^(?:দয়া করে\\s+)?(?:একটা|একটি)?\\s*(?:ছবি|ইমেজ|ফটো)\\s*(?:বানাও|আঁকো|তৈরি করো|তৈরি কর|দাও|বানিয়ে দাও)\\s*[:\\-]*\\s*"),
            Regex("\\s*(?:এর\\s+)?(?:একটা|একটি)?\\s*(?:ছবি|ইমেজ|ফটো)\\s*(?:বানাও|আঁকো|তৈরি করো|তৈরি কর|দাও|বানিয়ে দাও)\\s*$")
        )
        repeat(2) {
            for (pattern in commandPatterns) {
                cleaned = pattern.replace(cleaned, " ")
            }
            cleaned = cleaned.replace(Regex("\\s+"), " ").trim().trim(':', '-', ',', '.')
        }
        return cleaned.ifBlank { original }
    }

    internal fun isBillingOrQuotaZeroError(e: Throwable): Boolean {
        val msg = e.message.orEmpty().lowercase()
        return "limit: 0" in msg ||
            "limit:0" in msg ||
            "billing" in msg ||
            "free tier" in msg ||
            "paid plan" in msg ||
            "upgrade your plan" in msg
    }

    internal fun isRateLimitError(e: Throwable): Boolean {
        if (e is QuotaExceededException) return true
        val msg = e.message.orEmpty().lowercase()
        return "429" in msg ||
            "rate limit" in msg ||
            "too many requests" in msg ||
            "quota" in msg ||
            "limit: 0" in msg ||
            "resource_exhausted" in msg ||
            "resource exhausted" in msg
    }

    internal fun isRetryableImageError(e: Throwable): Boolean {
        if (e is TimeoutCancellationException || e is RequestTimeoutException ||
            isRateLimitError(e) || isBillingOrQuotaZeroError(e)
        ) {
            return true
        }
        val msg = e.message.orEmpty().lowercase()
        if ("app check" in msg || "appcheck" in msg || "403" in msg || "401" in msg) {
            return false
        }
        if (e is ServerException || "503" in msg || "504" in msg || "500" in msg) {
            return true
        }
        return "overloaded" in msg ||
            "high demand" in msg ||
            "temporarily" in msg ||
            "unavailable" in msg ||
            "not found" in msg ||
            "deadline" in msg
    }

    suspend fun loadBitmap(record: GeneratedImageRecord): Bitmap? =
        chatImageStorage.loadBitmapFromStoredUri(record.imageUri)

    suspend fun loadBitmapFromUri(uriString: String): Bitmap? =
        chatImageStorage.loadBitmapFromStoredUri(uriString)

    suspend fun saveToGallery(record: GeneratedImageRecord): Result<Uri> =
        chatImageStorage.saveImageToGallery(
            storedUri = record.imageUri,
            displayNamePrefix = "MYRA_AI"
        )

    fun resolveShareableUri(record: GeneratedImageRecord): Uri? =
        chatImageStorage.resolveShareableUri(record.imageUri)

    suspend fun sendToUnifiedChat(uid: String, record: GeneratedImageRecord): Result<String> {
        if (uid.isBlank()) {
            return Result.failure(IllegalStateException("No active user workspace available."))
        }
        val modelLabel = ModelCatalog.displayLabelForModel(record.modelId)
        return unifiedConversationCoordinator.appendMessage(
            uid = uid,
            role = MessageRole.MODEL,
            content = "Created with $modelLabel: \"${record.prompt}\" (${record.styleLabel} · ${record.aspectRatioLabel})",
            modelName = record.modelId,
            hasImage = true,
            imageUri = record.imageUri,
            sourceMode = "image_gen",
            defaultTitle = "Image: ${record.prompt.take(36)}"
        )
    }

    fun removeFromHistory(recordId: String) {
        val next = _history.value.filterNot { it.id == recordId }
        _history.value = next
        persistHistoryToDisk(next)
    }

    private fun prependHistoryRecord(record: GeneratedImageRecord) {
        val next = (listOf(record) + _history.value).take(MAX_HISTORY_ITEMS)
        _history.value = next
        persistHistoryToDisk(next)
    }

    private fun loadHistoryFromDisk(): List<GeneratedImageRecord> {
        return runCatching {
            if (!historyFile.exists()) return emptyList()
            val raw = historyFile.readText()
            if (raw.isBlank()) return emptyList()
            json.decodeFromString<List<GeneratedImageRecord>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun persistHistoryToDisk(records: List<GeneratedImageRecord>) {
        runCatching {
            historyFile.writeText(json.encodeToString(records))
        }.onFailure { err ->
            Log.w(TAG, "Unable to persist image studio history", err)
        }
    }

    companion object {
        private const val TAG = "ImageGeneratorRepo"
        const val IMAGE_MODEL_ID = ModelCatalog.DEFAULT_IMAGE_MODEL
        private const val IMAGE_TIMEOUT_MS = 60_000L
        private const val FREE_FALLBACK_TIMEOUT_MS = 45_000L
        private const val RETRY_BACKOFF_MS = 1_200L
        private const val RATE_LIMIT_COOLDOWN_MS = 30_000L
        private const val QUOTA_ZERO_SKIP_MS = 300_000L
        private const val HISTORY_FILE_NAME = "myra_image_studio_history.json"
        private const val MAX_HISTORY_ITEMS = 24
    }
}

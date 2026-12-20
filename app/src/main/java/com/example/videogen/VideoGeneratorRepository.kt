/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.videogen

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import android.util.Log
import com.example.conversation.UnifiedConversationCoordinator
import com.example.core.toFriendlyMessage
import com.example.data.repository.SettingsRepository
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCatalog
import com.example.imagegen.ImageGenAspectRatio
import com.example.imagegen.ImageGeneratorRepository
import com.example.media.ChatImageStorage
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class GeneratedVideoRecord(
    val id: String,
    val prompt: String,
    val aspectRatioLabel: String,
    val durationSeconds: Int,
    val videoUri: String,
    val thumbnailUri: String,
    val createdAtMillis: Long,
    val modelId: String = ModelCatalog.FREE_AI_VIDEO_MODEL
)

@OptIn(PublicPreviewAPI::class)
@Singleton
class VideoGeneratorRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val chatImageStorage: ChatImageStorage,
    private val imageGeneratorRepository: ImageGeneratorRepository,
    private val videoMp4Encoder: VideoMp4Encoder,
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

    private val _history = MutableStateFlow<List<GeneratedVideoRecord>>(loadHistoryFromDisk())
    val history: StateFlow<List<GeneratedVideoRecord>> = _history.asStateFlow()

    suspend fun generateVideo(
        prompt: String,
        aspectRatio: ImageGenAspectRatio = ImageGenAspectRatio.LANDSCAPE_16_9,
        referenceBitmap: Bitmap? = null,
        onStatusProgress: (String) -> Unit = {}
    ): Result<GeneratedVideoRecord> = withContext(Dispatchers.IO) {
        val rawCleanPrompt = prompt.trim()
        if (rawCleanPrompt.isEmpty() && referenceBitmap == null) {
            return@withContext Result.failure(IllegalArgumentException("Describe the video you want to generate."))
        }
        val cleanPrompt = cleanVideoPrompt(rawCleanPrompt).ifBlank {
            "Smooth cinematic motion bringing the scene to life"
        }

        generationMutex.withLock {
            val currentSettings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull()
            val customKey = runCatching { settingsRepository.getDecryptedTextApiKey() }.getOrDefault("").trim()
            val hasPersonalGeminiKey = customKey.isNotBlank() && !customKey.startsWith("sk-or-", ignoreCase = true)

            // 1. Try Veo 2 when a personal Gemini API key is configured
            if (hasPersonalGeminiKey && (currentSettings?.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY || customKey.isNotBlank())) {
                currentCoroutineContext().ensureActive()
                onStatusProgress("Rendering video with Google Veo 2...")
                val veoResult = generateViaVeoPersonalKey(
                    apiKey = customKey,
                    prompt = cleanPrompt,
                    aspectRatio = aspectRatio,
                    referenceBitmap = referenceBitmap,
                    onStatusProgress = onStatusProgress
                )
                if (veoResult.isSuccess) {
                    val outFile = veoResult.getOrNull()
                    if (outFile != null && outFile.exists() && outFile.length() > 10_000L) {
                        val thumbBitmap = extractPosterFrame(outFile)
                        val thumbUri = thumbBitmap?.let {
                            chatImageStorage.saveChatBitmap(it, inGeneratedFolder = true)
                        }.orEmpty()
                        val videoUri = Uri.fromFile(outFile).toString()
                        runCatching {
                            chatImageStorage.saveVideoToGallery(storedUri = videoUri, displayNamePrefix = "MYRA_VIDEO")
                        }
                        val record = GeneratedVideoRecord(
                            id = "vid_${UUID.randomUUID().toString().take(12)}",
                            prompt = rawCleanPrompt.ifBlank { cleanPrompt },
                            aspectRatioLabel = aspectRatio.label,
                            durationSeconds = 6,
                            videoUri = videoUri,
                            thumbnailUri = thumbUri,
                            createdAtMillis = System.currentTimeMillis(),
                            modelId = ModelCatalog.VEO_VIDEO_MODEL
                        )
                        prependHistoryRecord(record)
                        return@withLock Result.success(record)
                    }
                } else {
                    Log.w(TAG, "Veo 2 fallback to MYRA Motion Video AI: ${veoResult.exceptionOrNull()?.message}")
                }
            }

            // 2. Keyless Multi-Scene AI Video Engine (AI Storyboard -> Sequential Keyframes -> H.264 MP4)
            try {
                currentCoroutineContext().ensureActive()
                onStatusProgress("Directing AI video storyboard scenes...")
                val plannedScenes = planVideoScenes(cleanPrompt, referenceBitmap)

                val keyframes: List<Bitmap> = if (referenceBitmap != null) {
                    val frames = mutableListOf(referenceBitmap)
                    for ((idx, scenePrompt) in plannedScenes.drop(1).take(2).withIndex()) {
                        currentCoroutineContext().ensureActive()
                        onStatusProgress("Animating photo motion scene ${idx + 2} of 3...")
                        val res = imageGeneratorRepository.generateKeyframeBitmap(
                            prompt = scenePrompt,
                            aspectRatio = aspectRatio,
                            referenceBitmap = referenceBitmap,
                            onStatusProgress = { note ->
                                onStatusProgress("Scene ${idx + 2}: $note")
                            }
                        )
                        res.getOrNull()?.let { frames += it }
                        delay(450L)
                    }
                    expandToThreeScenesIfPartial(frames)
                } else {
                    val frames = mutableListOf<Bitmap>()
                    var lastSceneError: Throwable? = null
                    val scenesToRender = plannedScenes.take(3)
                    for ((idx, scenePrompt) in scenesToRender.withIndex()) {
                        currentCoroutineContext().ensureActive()
                        if (idx > 0) delay(550L)
                        onStatusProgress("Painting video scene ${idx + 1} of 3...")
                        val attempt = imageGeneratorRepository.generateKeyframeBitmap(
                            prompt = scenePrompt,
                            aspectRatio = aspectRatio,
                            referenceBitmap = null,
                            onStatusProgress = { note ->
                                onStatusProgress("Scene ${idx + 1}/3: $note")
                            }
                        )
                        val bmp = attempt.getOrNull()
                        if (bmp != null) {
                            frames += bmp
                        } else {
                            lastSceneError = attempt.exceptionOrNull() ?: lastSceneError
                            // If Scene 1 failed with rich storyboard prompt, retry once with crisp base prompt
                            if (idx == 0 && scenePrompt != cleanPrompt) {
                                delay(500L)
                                val simpleAttempt = imageGeneratorRepository.generateKeyframeBitmap(
                                    prompt = cleanPrompt,
                                    aspectRatio = aspectRatio,
                                    referenceBitmap = null,
                                    onStatusProgress = { note ->
                                        onStatusProgress("Retrying scene 1: $note")
                                    }
                                )
                                simpleAttempt.getOrNull()?.let { frames += it }
                                if (simpleAttempt.isFailure) {
                                    lastSceneError = simpleAttempt.exceptionOrNull() ?: lastSceneError
                                }
                            }
                            // Stop making extra cloud bursts if Scene 1 failed completely so user isn't stuck waiting 3x
                            if (frames.isEmpty()) break
                        }
                    }
                    if (frames.isEmpty()) {
                        val reason = lastSceneError?.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "Could not synthesize video scenes right now. Check connection and try again."
                        return@withLock Result.failure(IllegalStateException(reason))
                    }
                    expandToThreeScenesIfPartial(frames)
                }

                currentCoroutineContext().ensureActive()
                onStatusProgress("Encoding smooth 24fps H.264 MP4 video...")
                val outputFile = chatImageStorage.allocateGeneratedVideoFile("myra_vid")
                videoMp4Encoder.encodeKeyframesToMp4(
                    keyframes = keyframes,
                    outputFile = outputFile,
                    aspectRatio = aspectRatio,
                    durationSeconds = VideoMp4Encoder.DEFAULT_DURATION_SECONDS,
                    fps = VideoMp4Encoder.DEFAULT_FPS
                ) { pct ->
                    val percentInt = (pct * 100f).toInt().coerceIn(0, 100)
                    onStatusProgress("Encoding MP4 video ($percentInt%)...")
                }

                if (!outputFile.exists() || outputFile.length() <= 1024L) {
                    return@withLock Result.failure(
                        IllegalStateException("MP4 video encoder did not produce a valid file.")
                    )
                }

                val posterBitmap = extractPosterFrame(outputFile) ?: keyframes.first()
                val thumbUri = chatImageStorage.saveChatBitmap(posterBitmap, inGeneratedFolder = true).orEmpty()
                val videoUri = Uri.fromFile(outputFile).toString()

                // Auto-save generated video strictly to phone gallery (Movies/MYRA, never cloud synced).
                runCatching {
                    chatImageStorage.saveVideoToGallery(storedUri = videoUri, displayNamePrefix = "MYRA_VIDEO")
                }

                val record = GeneratedVideoRecord(
                    id = "vid_${UUID.randomUUID().toString().take(12)}",
                    prompt = rawCleanPrompt.ifBlank { cleanPrompt },
                    aspectRatioLabel = aspectRatio.label,
                    durationSeconds = VideoMp4Encoder.DEFAULT_DURATION_SECONDS,
                    videoUri = videoUri,
                    thumbnailUri = thumbUri,
                    createdAtMillis = System.currentTimeMillis(),
                    modelId = ModelCatalog.FREE_AI_VIDEO_MODEL
                )
                prependHistoryRecord(record)
                Result.success(record)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video generation failed", e)
                Result.failure(IllegalStateException(e.toFriendlyMessage("Video generation failed.")))
            }
        }
    }

    internal fun expandToThreeScenesIfPartial(frames: List<Bitmap>): List<Bitmap> {
        if (frames.size >= 3 || frames.isEmpty()) return frames
        val base = frames.first()
        val bw = base.width
        val bh = base.height
        val result = frames.toMutableList()
        while (result.size < 3) {
            if (bw >= 32 && bh >= 32) {
                val cropW = (bw * 0.84f).toInt().coerceAtLeast(16)
                val cropH = (bh * 0.84f).toInt().coerceAtLeast(16)
                val left = if (result.size == 1) ((bw - cropW) / 3).coerceAtLeast(0) else ((bw - cropW) * 2 / 3).coerceAtLeast(0)
                val top = ((bh - cropH) / 2).coerceAtLeast(0)
                val cropped = runCatching { Bitmap.createBitmap(base, left, top, cropW, cropH) }.getOrDefault(base)
                result += cropped
            } else {
                result += base
            }
        }
        return result
    }

    internal suspend fun planVideoScenes(
        cleanPrompt: String,
        referenceBitmap: Bitmap?
    ): List<String> {
        val planned = runCatching {
            withTimeout(12_000L) {
                val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                    modelName = ModelCatalog.FALLBACK_TEXT_MODEL,
                    generationConfig = generationConfig {
                        temperature = 0.35f
                        maxOutputTokens = 360
                        responseMimeType = "application/json"
                        thinkingConfig = thinkingConfig {
                            thinkingLevel = ThinkingLevel.MINIMAL
                        }
                    }
                )
                val instruction = buildString {
                    append(
                        "Break this video prompt into a JSON object {\"scenes\": [\"scene1\", \"scene2\", \"scene3\"]} with 3 vivid English visual prompts " +
                            "representing a smooth 6-second continuous cinematic progression (Start -> Motion/Action -> Climax/Detail) with consistent subject & style. " +
                            "User prompt: \"$cleanPrompt\""
                    )
                }
                val res = if (referenceBitmap != null) {
                    model.generateContent(
                        content {
                            image(referenceBitmap)
                            text(instruction)
                        }
                    )
                } else {
                    model.generateContent(instruction)
                }
                parseScenePromptsJson(res.text.orEmpty(), cleanPrompt)
            }
        }.getOrNull()

        return if (!planned.isNullOrEmpty()) {
            planned
        } else {
            buildLocalSceneFallback(cleanPrompt)
        }
    }

    internal fun parseScenePromptsJson(rawJson: String, fallbackPrompt: String): List<String> {
        val clean = rawJson.trim()
        if (clean.isEmpty()) return buildLocalSceneFallback(fallbackPrompt)
        return runCatching {
            val obj = JSONObject(clean)
            val arr = obj.optJSONArray("scenes") ?: JSONArray()
            val scenes = (0 until arr.length())
                .mapNotNull { arr.optString(it, "").trim().takeIf { s -> s.isNotEmpty() } }
                .take(3)
            when {
                scenes.size >= 3 -> scenes
                scenes.isNotEmpty() -> (scenes + buildLocalSceneFallback(scenes.first())).take(3)
                else -> buildLocalSceneFallback(fallbackPrompt)
            }
        }.getOrElse { buildLocalSceneFallback(fallbackPrompt) }
    }

    internal fun buildLocalSceneFallback(prompt: String): List<String> = listOf(
        "$prompt, wide cinematic establishing shot, atmospheric natural lighting",
        "$prompt, dynamic mid-shot motion with rich detail and depth",
        "$prompt, expressive close-up angle with glowing cinematic highlights"
    )

    internal fun cleanVideoPrompt(rawPrompt: String): String {
        val original = rawPrompt.trim()
        if (original.isEmpty()) return ""
        var cleaned = original
        val patterns = listOf(
            Regex("^(?i)(?:/video|please\\s+)?(?:generate|create|make|render|animate)\\s+(?:an?\\s+)?(?:video|clip|animation|reel|short)\\s+(?:of|about|for|from)?\\s*[:\\-]*\\s*"),
            Regex("(?i)\\b(?:video|clip|animation)\\s+(?:generator|generate|create|maker)\\s*(?:koro|kore\\s+dao|daw|dao|banao|plz|please)?\\b"),
            Regex("(?i)\\b(?:video|clip)\\s+(?:banao|toiri\\s+koro|toiri\\s+kor|daw|dao)\\b"),
            Regex("^(?:দয়া করে\\s+)?(?:একটা|একটি)?\\s*(?:ভিডিও|এনিমেশন)\\s*(?:বানাও|তৈরি করো|তৈরি কর|দাও|বানিয়ে দাও)\\s*[:\\-]*\\s*"),
            Regex("\\s*(?:এর\\s+)?(?:একটা|একটি)?\\s*(?:ভিডিও|এনিমেশন)\\s*(?:বানাও|তৈরি করো|তৈরি কর|দাও|বানিয়ে দাও)\\s*$")
        )
        repeat(2) {
            for (pattern in patterns) {
                cleaned = pattern.replace(cleaned, " ")
            }
            cleaned = cleaned.replace(Regex("\\s+"), " ").trim().trim(':', '-', ',', '.')
        }
        return cleaned.ifBlank { original }
    }

    private suspend fun generateViaVeoPersonalKey(
        apiKey: String,
        prompt: String,
        aspectRatio: ImageGenAspectRatio,
        referenceBitmap: Bitmap?,
        onStatusProgress: (String) -> Unit
    ): Result<File> = runCatching {
        val ratioStr = when (aspectRatio) {
            ImageGenAspectRatio.PORTRAIT_9_16 -> "9:16"
            ImageGenAspectRatio.LANDSCAPE_16_9 -> "16:9"
            else -> "16:9"
        }
        val instanceObj = JSONObject().apply {
            put("prompt", prompt)
            if (referenceBitmap != null) {
                val stream = ByteArrayOutputStream()
                referenceBitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)
                put(
                    "image",
                    JSONObject().apply {
                        put("bytesBase64Encoded", Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP))
                        put("mimeType", "image/jpeg")
                    }
                )
            }
        }
        val payload = JSONObject().apply {
            put("instances", JSONArray().put(instanceObj))
            put(
                "parameters",
                JSONObject().apply {
                    put("aspectRatio", ratioStr)
                    put("personGeneration", "allow_adult")
                }
            )
        }
        val startReq = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/${ModelCatalog.VEO_VIDEO_MODEL}:predictLongRunning")
            .header("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val operationName = withTimeout(20_000L) {
            okHttpClient.newCall(startReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Veo HTTP ${resp.code}: ${body.take(220)}")
                }
                JSONObject(body).optString("name").takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("Veo did not return an operation name")
            }
        }

        val deadline = System.currentTimeMillis() + 75_000L
        while (System.currentTimeMillis() < deadline) {
            currentCoroutineContext().ensureActive()
            delay(4_000L)
            onStatusProgress("Google Veo 2 rendering frames...")
            val pollReq = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/$operationName")
                .header("x-goog-api-key", apiKey)
                .get()
                .build()
            val pollJson = withTimeout(15_000L) {
                okHttpClient.newCall(pollReq).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IllegalStateException("Veo poll HTTP ${resp.code}")
                    JSONObject(raw)
                }
            }
            if (pollJson.optBoolean("done", false)) {
                val videoUri = pollJson.optJSONObject("response")
                    ?.optJSONObject("generateVideoResponse")
                    ?.optJSONArray("generatedSamples")
                    ?.optJSONObject(0)
                    ?.optJSONObject("video")
                    ?.optString("uri")
                    .orEmpty()
                if (videoUri.isBlank()) {
                    throw IllegalStateException("Veo completed without downloadable video URI")
                }
                val dlReq = Request.Builder()
                    .url(videoUri)
                    .header("x-goog-api-key", apiKey)
                    .get()
                    .build()
                val outFile = chatImageStorage.allocateGeneratedVideoFile("myra_veo")
                withTimeout(30_000L) {
                    okHttpClient.newCall(dlReq).execute().use { dlResp ->
                        if (!dlResp.isSuccessful) throw IllegalStateException("Veo download HTTP ${dlResp.code}")
                        val bytes = dlResp.body?.bytes() ?: ByteArray(0)
                        if (bytes.size <= 10_000) throw IllegalStateException("Veo returned empty MP4")
                        outFile.writeBytes(bytes)
                    }
                }
                return@runCatching outFile
            }
        }
        throw IllegalStateException("Veo operation timed out")
    }

    private fun extractPosterFrame(videoFile: File): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun saveToGallery(record: GeneratedVideoRecord): Result<Uri> =
        chatImageStorage.saveVideoToGallery(
            storedUri = record.videoUri,
            displayNamePrefix = "MYRA_VIDEO"
        )

    fun resolveShareableUri(record: GeneratedVideoRecord): Uri? =
        chatImageStorage.resolveShareableUri(record.videoUri)

    suspend fun sendToUnifiedChat(uid: String, record: GeneratedVideoRecord): Result<String> {
        if (uid.isBlank()) {
            return Result.failure(IllegalStateException("No active user workspace available."))
        }
        val modelLabel = ModelCatalog.displayLabelForModel(record.modelId)
        return unifiedConversationCoordinator.appendMessage(
            uid = uid,
            role = MessageRole.MODEL,
            content = "Generated ${record.durationSeconds}s video with $modelLabel: \"${record.prompt}\" (${record.aspectRatioLabel})",
            modelName = record.modelId,
            hasImage = false,
            imageUri = record.videoUri,
            sourceMode = "video_gen",
            defaultTitle = "Video: ${record.prompt.take(36)}"
        )
    }

    fun removeFromHistory(recordId: String) {
        val next = _history.value.filterNot { it.id == recordId }
        _history.value = next
        persistHistoryToDisk(next)
    }

    private fun prependHistoryRecord(record: GeneratedVideoRecord) {
        val next = (listOf(record) + _history.value).take(MAX_HISTORY_ITEMS)
        _history.value = next
        persistHistoryToDisk(next)
    }

    private fun loadHistoryFromDisk(): List<GeneratedVideoRecord> = runCatching {
        if (!historyFile.exists()) return emptyList()
        val raw = historyFile.readText()
        if (raw.isBlank()) return emptyList()
        json.decodeFromString<List<GeneratedVideoRecord>>(raw)
    }.getOrDefault(emptyList())

    private fun persistHistoryToDisk(records: List<GeneratedVideoRecord>) {
        runCatching {
            historyFile.writeText(json.encodeToString(records))
        }.onFailure { err ->
            Log.w(TAG, "Unable to persist video studio history", err)
        }
    }

    companion object {
        private const val TAG = "VideoGeneratorRepo"
        private const val HISTORY_FILE_NAME = "myra_video_studio_history.json"
        private const val MAX_HISTORY_ITEMS = 16
    }
}

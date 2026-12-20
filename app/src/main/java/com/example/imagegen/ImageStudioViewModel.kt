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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.NetworkMonitor
import com.example.domain.model.ModelCatalog
import com.example.videogen.GeneratedVideoRecord
import com.example.videogen.VideoGeneratorRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class StudioMode(val label: String) {
    PHOTO_EDIT("Photo & Edit AI"),
    VIDEO_AI("Video AI")
}

sealed interface ImageGenUiState {
    data object Idle : ImageGenUiState
    data object Loading : ImageGenUiState
    data class Success(val record: GeneratedImageRecord) : ImageGenUiState
    data class Error(val message: String) : ImageGenUiState
}

sealed interface VideoGenUiState {
    data object Idle : VideoGenUiState
    data object Loading : VideoGenUiState
    data class Success(val record: GeneratedVideoRecord) : VideoGenUiState
    data class Error(val message: String) : VideoGenUiState
}

data class ImageStudioControlsState(
    val studioMode: StudioMode = StudioMode.PHOTO_EDIT,
    val prompt: String = "",
    val aspectRatio: ImageGenAspectRatio = ImageGenAspectRatio.SQUARE_1_1,
    val style: ImageGenStylePreset = ImageGenStylePreset.NATURAL,
    val preferredModelId: String = ModelCatalog.DEFAULT_IMAGE_MODEL,
    val autoLinkToChat: Boolean = true,
    val generationProgress: String? = null,
    val referenceBitmap: Bitmap? = null,
    val statusNotice: String? = null
)

@HiltViewModel
class ImageStudioViewModel @Inject constructor(
    private val repository: ImageGeneratorRepository,
    private val videoRepository: VideoGeneratorRepository,
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    private var boundUserId: String = ""

    private val _uiState = MutableStateFlow<ImageGenUiState>(ImageGenUiState.Idle)
    val uiState: StateFlow<ImageGenUiState> = _uiState.asStateFlow()

    private val _videoUiState = MutableStateFlow<VideoGenUiState>(VideoGenUiState.Idle)
    val videoUiState: StateFlow<VideoGenUiState> = _videoUiState.asStateFlow()

    private val _controls = MutableStateFlow(ImageStudioControlsState())
    val controls: StateFlow<ImageStudioControlsState> = _controls.asStateFlow()

    val history: StateFlow<List<GeneratedImageRecord>> = repository.history
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val videoHistory: StateFlow<List<GeneratedVideoRecord>> = videoRepository.history
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = true
        )

    init {
        viewModelScope.launch {
            repository.stagedLaunchDraft.collect { draft ->
                if (draft != null) {
                    applyStagedDraft()
                }
            }
        }
    }

    fun consumeStagedDraftIfNeeded() {
        if (repository.stagedLaunchDraft.value != null) {
            viewModelScope.launch {
                applyStagedDraft()
            }
        }
    }

    private suspend fun applyStagedDraft() {
        val draft = repository.consumeLaunchDraft() ?: return
        val loadedBitmap = draft.referenceImageUri?.let { uri ->
            repository.loadBitmapFromUri(uri)
        }
        _controls.update { current ->
            current.copy(
                prompt = draft.prompt.ifBlank { current.prompt },
                referenceBitmap = loadedBitmap ?: current.referenceBitmap,
                statusNotice = if (loadedBitmap != null) {
                    "Loaded photo from Text Chat for Nano Banana remix."
                } else {
                    "Loaded prompt from Text Chat into Image Studio."
                }
            )
        }
    }

    fun bindUser(userId: String) {
        boundUserId = userId
    }

    fun selectStudioMode(mode: StudioMode) {
        _controls.update { current ->
            val adjustedRatio = if (mode == StudioMode.VIDEO_AI && current.aspectRatio == ImageGenAspectRatio.SQUARE_1_1) {
                ImageGenAspectRatio.LANDSCAPE_16_9
            } else {
                current.aspectRatio
            }
            current.copy(studioMode = mode, aspectRatio = adjustedRatio, statusNotice = null)
        }
    }

    fun updatePrompt(value: String) {
        _controls.update { it.copy(prompt = value, statusNotice = null) }
    }

    fun selectAspectRatio(ratio: ImageGenAspectRatio) {
        _controls.update { it.copy(aspectRatio = ratio) }
    }

    fun selectStyle(style: ImageGenStylePreset) {
        _controls.update { it.copy(style = style) }
    }

    fun selectModel(modelId: String) {
        _controls.update { it.copy(preferredModelId = modelId, statusNotice = null) }
    }

    fun toggleAutoLinkToChat(enabled: Boolean) {
        _controls.update { it.copy(autoLinkToChat = enabled) }
    }

    fun attachCameraBitmap(bitmap: Bitmap) {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        val scaled = if (maxSide <= 1024 || maxSide <= 0) {
            bitmap
        } else {
            val scale = 1024f / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        }
        _controls.update { it.copy(referenceBitmap = scaled, statusNotice = null) }
    }

    fun attachReferenceFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it)
                    } ?: return@runCatching null
                    val maxSide = maxOf(raw.width, raw.height)
                    if (maxSide <= 1024 || maxSide <= 0) raw
                    else {
                        val scale = 1024f / maxSide.toFloat()
                        Bitmap.createScaledBitmap(
                            raw,
                            (raw.width * scale).toInt().coerceAtLeast(1),
                            (raw.height * scale).toInt().coerceAtLeast(1),
                            true
                        )
                    }
                }.getOrNull()
            }
            if (bitmap != null) {
                _controls.update { it.copy(referenceBitmap = bitmap, statusNotice = null) }
            } else {
                _controls.update { it.copy(statusNotice = "Could not load selected reference photo.") }
            }
        }
    }

    fun clearReferenceBitmap() {
        _controls.update { it.copy(referenceBitmap = null) }
    }

    fun remixRecord(record: GeneratedImageRecord) {
        viewModelScope.launch {
            val bmp = repository.loadBitmap(record)
            _controls.update {
                it.copy(
                    prompt = record.prompt,
                    referenceBitmap = bmp,
                    preferredModelId = record.modelId,
                    statusNotice = if (bmp != null) {
                        "Loaded image for editing — describe your changes and tap Generate."
                    } else {
                        "Original bitmap unavailable, prompt loaded."
                    }
                )
            }
        }
    }

    fun selectHistoryRecord(record: GeneratedImageRecord) {
        _uiState.value = ImageGenUiState.Success(record)
    }

    fun generate() {
        val current = _controls.value
        val prompt = current.prompt.trim()
        if (prompt.isEmpty()) {
            _uiState.value = ImageGenUiState.Error("Describe what you want MYRA to create.")
            return
        }
        if (!networkMonitor.isOnlineNow()) {
            _uiState.value = ImageGenUiState.Error("No internet connection. Connect to generate images.")
            return
        }
        if (_uiState.value is ImageGenUiState.Loading) return

        viewModelScope.launch {
            _uiState.value = ImageGenUiState.Loading
            _controls.update {
                it.copy(
                    statusNotice = null,
                    generationProgress = "Preparing ${ModelCatalog.displayLabelForModel(current.preferredModelId)}..."
                )
            }
            try {
                val res = repository.generateImage(
                    prompt = prompt,
                    aspectRatio = current.aspectRatio,
                    style = current.style,
                    referenceBitmap = current.referenceBitmap,
                    preferredModelId = current.preferredModelId,
                    onStatusProgress = { note ->
                        _controls.update { it.copy(generationProgress = note) }
                    }
                )
                res.fold(
                    onSuccess = { record ->
                        _uiState.value = ImageGenUiState.Success(record)
                        val modelLabel = ModelCatalog.displayLabelForModel(record.modelId)
                        if (current.autoLinkToChat && boundUserId.isNotBlank()) {
                            repository.sendToUnifiedChat(boundUserId, record).fold(
                                onSuccess = {
                                    _controls.update {
                                        it.copy(
                                            generationProgress = null,
                                            statusNotice = "Created with $modelLabel & saved on your phone (Pictures/MYRA + Chat)."
                                        )
                                    }
                                },
                                onFailure = {
                                    _controls.update {
                                        it.copy(
                                            generationProgress = null,
                                            statusNotice = "Created with $modelLabel & saved on your phone."
                                        )
                                    }
                                }
                            )
                        } else {
                            _controls.update {
                                it.copy(
                                    generationProgress = null,
                                    statusNotice = "Created with $modelLabel & saved on your phone (Pictures/MYRA)."
                                )
                            }
                        }
                    },
                    onFailure = { err ->
                        _controls.update { it.copy(generationProgress = null) }
                        _uiState.value = ImageGenUiState.Error(
                            err.localizedMessage ?: "Failed to generate image."
                        )
                    }
                )
            } catch (e: CancellationException) {
                _controls.update { it.copy(generationProgress = null) }
                throw e
            } catch (e: Exception) {
                _controls.update { it.copy(generationProgress = null) }
                _uiState.value = ImageGenUiState.Error(
                    e.localizedMessage ?: "Unexpected error generating image."
                )
            }
        }
    }

    suspend fun saveToGallery(record: GeneratedImageRecord): Result<Uri> =
        repository.saveToGallery(record)

    fun resolveShareableUri(record: GeneratedImageRecord): Uri? =
        repository.resolveShareableUri(record)

    suspend fun saveVideoToGallery(record: GeneratedVideoRecord): Result<Uri> =
        videoRepository.saveToGallery(record)

    suspend fun saveVideoToGallery(storedUri: String): Result<Uri> {
        val matching = videoHistory.value.firstOrNull { it.videoUri == storedUri }
        return if (matching != null) {
            videoRepository.saveToGallery(matching)
        } else {
            videoRepository.saveToGallery(
                GeneratedVideoRecord(
                    id = "temp",
                    prompt = "",
                    aspectRatioLabel = "16:9",
                    durationSeconds = 6,
                    videoUri = storedUri,
                    thumbnailUri = "",
                    createdAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    fun resolveShareableVideoUri(storedUri: String): Uri? =
        videoRepository.resolveShareableUri(
            GeneratedVideoRecord(
                id = "temp",
                prompt = "",
                aspectRatioLabel = "16:9",
                durationSeconds = 6,
                videoUri = storedUri,
                thumbnailUri = "",
                createdAtMillis = System.currentTimeMillis()
            )
        )

    fun generateVideo() {
        val current = _controls.value
        val prompt = current.prompt.trim()
        if (prompt.isEmpty() && current.referenceBitmap == null) {
            _videoUiState.value = VideoGenUiState.Error("Describe the video you want MYRA to create.")
            return
        }
        if (!networkMonitor.isOnlineNow()) {
            _videoUiState.value = VideoGenUiState.Error("No internet connection. Connect to generate videos.")
            return
        }
        if (_videoUiState.value is VideoGenUiState.Loading) return

        viewModelScope.launch {
            _videoUiState.value = VideoGenUiState.Loading
            _controls.update {
                it.copy(
                    statusNotice = null,
                    generationProgress = "Preparing MYRA Video AI storyboard..."
                )
            }
            try {
                val res = videoRepository.generateVideo(
                    prompt = prompt.ifBlank { "Animate this photo with smooth cinematic camera motion" },
                    aspectRatio = current.aspectRatio,
                    referenceBitmap = current.referenceBitmap,
                    onStatusProgress = { note ->
                        _controls.update { it.copy(generationProgress = note) }
                    }
                )
                res.fold(
                    onSuccess = { record ->
                        _videoUiState.value = VideoGenUiState.Success(record)
                        val label = ModelCatalog.displayLabelForModel(record.modelId)
                        if (current.autoLinkToChat && boundUserId.isNotBlank()) {
                            videoRepository.sendToUnifiedChat(boundUserId, record).fold(
                                onSuccess = {
                                    _controls.update {
                                        it.copy(
                                            generationProgress = null,
                                            statusNotice = "Created ${record.durationSeconds}s video with $label & saved on your phone (Movies/MYRA + Chat)."
                                        )
                                    }
                                },
                                onFailure = {
                                    _controls.update {
                                        it.copy(
                                            generationProgress = null,
                                            statusNotice = "Created ${record.durationSeconds}s video with $label & saved on your phone."
                                        )
                                    }
                                }
                            )
                        } else {
                            _controls.update {
                                it.copy(
                                    generationProgress = null,
                                    statusNotice = "Created ${record.durationSeconds}s video with $label & saved on your phone (Movies/MYRA)."
                                )
                            }
                        }
                    },
                    onFailure = { err ->
                        _controls.update { it.copy(generationProgress = null) }
                        _videoUiState.value = VideoGenUiState.Error(
                            err.localizedMessage ?: "Failed to generate video."
                        )
                    }
                )
            } catch (e: CancellationException) {
                _controls.update { it.copy(generationProgress = null) }
                throw e
            } catch (e: Exception) {
                _controls.update { it.copy(generationProgress = null) }
                _videoUiState.value = VideoGenUiState.Error(
                    e.localizedMessage ?: "Unexpected error generating video."
                )
            }
        }
    }

    fun selectVideoHistoryRecord(record: GeneratedVideoRecord) {
        _videoUiState.value = VideoGenUiState.Success(record)
    }

    fun deleteVideoHistoryRecord(record: GeneratedVideoRecord) {
        videoRepository.removeFromHistory(record.id)
        val current = _videoUiState.value
        if (current is VideoGenUiState.Success && current.record.id == record.id) {
            _videoUiState.value = VideoGenUiState.Idle
        }
    }

    fun sendVideoRecordToChat(record: GeneratedVideoRecord, onSentToChat: () -> Unit) {
        if (boundUserId.isBlank()) {
            _controls.update { it.copy(statusNotice = "Sign in or enter guest workspace first.") }
            return
        }
        viewModelScope.launch {
            videoRepository.sendToUnifiedChat(boundUserId, record).fold(
                onSuccess = {
                    _controls.update { it.copy(statusNotice = "Sent video to active chat thread.") }
                    onSentToChat()
                },
                onFailure = { err ->
                    _controls.update {
                        it.copy(statusNotice = err.localizedMessage ?: "Could not send video to chat.")
                    }
                }
            )
        }
    }

    fun sendRecordToChat(record: GeneratedImageRecord, onSentToChat: () -> Unit) {
        if (boundUserId.isBlank()) {
            _controls.update { it.copy(statusNotice = "Sign in or enter guest workspace first.") }
            return
        }
        viewModelScope.launch {
            repository.sendToUnifiedChat(boundUserId, record).fold(
                onSuccess = {
                    _controls.update { it.copy(statusNotice = "Sent to active chat thread.") }
                    onSentToChat()
                },
                onFailure = { err ->
                    _controls.update {
                        it.copy(statusNotice = err.localizedMessage ?: "Could not send image to chat.")
                    }
                }
            )
        }
    }

    fun deleteHistoryRecord(record: GeneratedImageRecord) {
        repository.removeFromHistory(record.id)
        val current = _uiState.value
        if (current is ImageGenUiState.Success && current.record.id == record.id) {
            _uiState.value = ImageGenUiState.Idle
        }
    }

    fun clearStatusNotice() {
        _controls.update { it.copy(statusNotice = null) }
    }
}

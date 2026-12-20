/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.brain.BrainIntentCategory
import com.example.conversation.UnifiedConversationCoordinator
import com.example.core.ChatHapticCue
import com.example.core.NetworkMonitor
import com.example.core.toFriendlyMessage
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.GuestLocalChatRepository
import com.example.data.repository.LocalPhoneMediaStore
import com.example.data.repository.SettingsRepository
import com.example.imagegen.ImageGenAspectRatio
import com.example.imagegen.ImageGenStylePreset
import com.example.imagegen.ImageGeneratorRepository
import com.example.media.ChatImageStorage
import com.example.videogen.VideoGeneratorRepository
import com.example.device.DeviceCommandEngine
import com.example.device.ScreenContextAnalyzer
import com.example.device.ScreenSnapshot
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.ChatMessage
import com.example.domain.model.Conversation
import com.example.domain.model.MessageRole
import com.example.domain.model.ModelCatalog
import com.example.domain.model.UserProfile
import com.example.gemini.GeminiTextService
import com.example.location.DeviceLocationSnapshot
import com.example.location.LiveLocationProvider
import com.example.memory.MemoryContextAnalyzer
import com.example.memory.MemoryManager
import com.example.memory.MemorySource
import com.example.memory.NaturalLanguageMemoryIntent
import com.example.personality.EmotionStateSnapshot
import com.example.personality.MyraEmotionEngine
import com.example.places.LocalPlacesBlock
import com.example.places.LocalPlacesRepository
import com.example.web.LiveQueryKind
import com.example.web.WebSearchAndNewsRepository
import com.example.voice.commands.VoiceToolExecutionReport
import com.example.voice.commands.VoiceToolExecutor
import com.example.voice.selection.VoicePreviewPlayer
import com.example.voice.selection.VoicePreviewState
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ChatUiState(
    val activeConversationId: String? = null,
    val activeConversationTitle: String = "New Chat",
    val inputText: String = "",
    val attachedBitmap: Bitmap? = null,
    val isGenerating: Boolean = false,
    val streamingText: String = "",
    val errorMessage: String? = null,
    val statusNote: String? = null,
    val availableScreenSnapshot: ScreenSnapshot? = null,
    val isScreenReaderEnabled: Boolean = false,
    val composerMode: ChatComposerMode = ChatComposerMode.STANDARD,
    val preferredImageModelId: String = ModelCatalog.DEFAULT_IMAGE_MODEL,
    val selectedAspectRatio: ImageGenAspectRatio = ImageGenAspectRatio.SQUARE_1_1,
    val flowProgress: ChatFlowProgress? = null,
    val flowFollowUpSuggestions: List<String> = emptyList(),
    val isWebSearching: Boolean = false,
    val webSearchStatusLabel: String = "",
    val isLocationSearch: Boolean = false,
    val liveLocation: DeviceLocationSnapshot? = null,
    val isFetchingLocation: Boolean = false,
    val liveLocationEnabled: Boolean = false,
    val currentEmotion: EmotionStateSnapshot = EmotionStateSnapshot()
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val firestoreRepository: FirestoreRepository,
    private val guestLocalChatRepository: GuestLocalChatRepository,
    private val settingsRepository: SettingsRepository,
    private val geminiTextService: GeminiTextService,
    private val networkMonitor: NetworkMonitor,
    private val memoryManager: MemoryManager,
    private val deviceCommandEngine: DeviceCommandEngine,
    private val voiceToolExecutor: VoiceToolExecutor,
    private val chatImageStorage: ChatImageStorage,
    private val unifiedConversationCoordinator: UnifiedConversationCoordinator,
    private val imageGeneratorRepository: ImageGeneratorRepository,
    private val videoGeneratorRepository: VideoGeneratorRepository,
    private val voicePreviewPlayer: VoicePreviewPlayer,
    private val chatFlowEngine: ChatFlowEngine,
    private val localPhoneMediaStore: LocalPhoneMediaStore,
    private val geminiBrainEngine: com.example.brain.GeminiBrainEngine,
    private val liveLocationProvider: LiveLocationProvider,
    private val localPlacesRepository: LocalPlacesRepository
) : ViewModel() {

    val voicePreviewState: StateFlow<VoicePreviewState> = voicePreviewPlayer.state
    private val _userId = MutableStateFlow<String?>(null)
    private val _activeConversationId = MutableStateFlow<String?>(null)
    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    @Volatile
    private var latestUserProfile: UserProfile? = null

    init {
        viewModelScope.launch {
            unifiedConversationCoordinator.activeConversationId.collect { sharedId ->
                if (_activeConversationId.value != sharedId) {
                    _activeConversationId.value = sharedId
                    _uiState.update {
                        it.copy(
                            activeConversationId = sharedId,
                            activeConversationTitle = unifiedConversationCoordinator.activeConversationTitle.value
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { cfg ->
                val targetImageModel = cfg.imageModelId.ifBlank { ModelCatalog.DEFAULT_IMAGE_MODEL }
                if (_uiState.value.preferredImageModelId != targetImageModel) {
                    _uiState.update { it.copy(preferredImageModelId = targetImageModel) }
                }
            }
        }
    }

    fun updateUserProfile(profile: UserProfile?) {
        latestUserProfile = profile
    }

    private val _hapticEvents = MutableSharedFlow<ChatHapticCue>(extraBufferCapacity = 8)
    val hapticEvents: SharedFlow<ChatHapticCue> = _hapticEvents.asSharedFlow()

    private val _permissionRequests = MutableSharedFlow<List<String>>(extraBufferCapacity = 4)
    val permissionRequests: SharedFlow<List<String>> = _permissionRequests.asSharedFlow()

    private var generationJob: Job? = null

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AppSettings()
        )

    val routingBadgeLabel: StateFlow<String> = settings.map { cfg ->
        if (cfg.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY) {
            val key = runCatching { settingsRepository.getDecryptedTextApiKey() }.getOrDefault("")
            if (key.startsWith("sk-or-", ignoreCase = true) || cfg.activeTextModel.contains("/")) {
                "OpenRouter Key"
            } else if (key.isNotBlank()) {
                "Personal Key"
            } else {
                "MYRA Cloud AI"
            }
        } else {
            "MYRA Cloud AI"
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = "MYRA Cloud AI"
    )

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = true
        )

    val conversations: StateFlow<List<Conversation>> = _userId
        .flatMapLatest { uid ->
            when {
                uid.isNullOrBlank() -> flowOf(emptyList())
                uid == AppSettings.GUEST_UID -> guestLocalChatRepository.observeConversations()
                else -> firestoreRepository.observeConversations(uid)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing conversations", firestoreError ?: error)
                        emit(emptyList())
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = emptyList()
        )

    val messages: StateFlow<List<ChatMessage>> = combine(_userId, _activeConversationId) { uid, cid ->
        uid to cid
    }.flatMapLatest { (uid, cid) ->
        when {
            uid.isNullOrBlank() || cid.isNullOrBlank() -> flowOf(emptyList())
            uid == AppSettings.GUEST_UID -> guestLocalChatRepository.observeMessages(cid)
            else -> {
                val remoteFlow = firestoreRepository.observeMessages(uid, cid)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        _uiState.update {
                            it.copy(
                                errorMessage = (firestoreError ?: error).toFriendlyMessage("Failed to load messages.")
                            )
                        }
                        emit(emptyList())
                    }
                val phoneMediaFlow = localPhoneMediaStore.observeMessages(uid, cid) ?: flowOf(emptyList())
                combine(remoteFlow, phoneMediaFlow) { remoteMsgs, phoneMediaMsgs ->
                    (remoteMsgs + phoneMediaMsgs).sortedWith(
                        compareBy<ChatMessage> { it.timestamp?.toDate()?.time ?: Long.MAX_VALUE }
                            .thenBy { it.id }
                    )
                }
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = emptyList()
    )

    fun bindUser(userId: String) {
        if (_userId.value != userId) {
            _userId.value = userId
            unifiedConversationCoordinator.bindUser(userId)
            startNewConversation()
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { memoryManager.verifyIntegrityAndCleanupDuplicates(userId) }
            }
        }
    }

    fun openConversation(conversation: Conversation) {
        summarizeActiveThreadInBackground()
        generationJob?.cancel()
        _activeConversationId.value = conversation.id
        unifiedConversationCoordinator.setActiveConversation(conversation.id, conversation.title)
        _uiState.update {
            it.copy(
                activeConversationId = conversation.id,
                activeConversationTitle = conversation.title,
                isGenerating = false,
                streamingText = "",
                errorMessage = null
            )
        }
    }

    fun startNewConversation() {
        summarizeActiveThreadInBackground()
        generationJob?.cancel()
        _activeConversationId.value = null
        unifiedConversationCoordinator.clearActiveConversation()
        _uiState.update {
            it.copy(
                activeConversationId = null,
                activeConversationTitle = "New Chat",
                attachedBitmap = null,
                isGenerating = false,
                streamingText = "",
                errorMessage = null,
                currentEmotion = MyraEmotionEngine.baselineEmotionFor(settings.value.personalityMode)
            )
        }
    }

    fun calmDownEmotion() {
        val baseline = MyraEmotionEngine.baselineEmotionFor(settings.value.personalityMode)
        _uiState.update {
            it.copy(
                currentEmotion = baseline,
                statusNote = "Mood reset to ${baseline.emotion.displayLabel}."
            )
        }
    }

    fun onInputChanged(text: String) {
        _uiState.update { it.copy(inputText = text, errorMessage = null) }
    }

    fun attachImageFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    decodeAndResizeBitmap(context, uri, maxDimension = 1280)
                }
                if (bitmap != null) {
                    _uiState.update { it.copy(attachedBitmap = bitmap, errorMessage = null) }
                } else {
                    _uiState.update { it.copy(errorMessage = "Could not load selected image.") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Image error: ${e.localizedMessage}") }
            }
        }
    }

    fun attachCameraBitmap(bitmap: Bitmap) {
        val scaled = scaleBitmapIfNeeded(bitmap, maxDimension = 1280)
        _uiState.update { it.copy(attachedBitmap = scaled, errorMessage = null) }
    }

    fun sendCameraVisionMessage(bitmap: Bitmap, prompt: String) {
        val scaled = scaleBitmapIfNeeded(bitmap, maxDimension = 1280)
        _uiState.update {
            it.copy(
                attachedBitmap = scaled,
                inputText = prompt,
                errorMessage = null
            )
        }
        sendMessage()
    }

    fun refreshScreenAnalysisAvailability(context: Context) {
        val enabled = PermissionInspector.isAccessibilityServiceEnabled(context)
        val snapshot = deviceCommandEngine.peekAvailableScreenSnapshot(preferRecentExternal = true)
        _uiState.update {
            it.copy(
                availableScreenSnapshot = snapshot,
                isScreenReaderEnabled = enabled
            )
        }
    }

    fun analyzeCapturedScreenContext(question: String = "Summarize and explain what is on this screen.") {
        viewModelScope.launch {
            val result = deviceCommandEngine.analyzeCurrentScreen(
                focus = "summary",
                question = question,
                includeScreenshotBitmap = true,
                openAccessibilityIfMissing = false
            )
            if (!result.actionResult.success) {
                _uiState.update { it.copy(errorMessage = result.actionResult.message) }
                _hapticEvents.tryEmit(ChatHapticCue.ERROR)
                return@launch
            }
            val cleanQuestion = question.trim().ifBlank { "Analyze and summarize this screen clearly." }
            val composedPrompt = buildString {
                appendLine("[MYRA Screen Analysis]")
                appendLine("Request: $cleanQuestion")
                appendLine()
                append(result.structuredPromptContext)
            }
            val scaledBitmap = result.screenshotBitmap?.let { scaleBitmapIfNeeded(it, maxDimension = 1280) }
            _uiState.update {
                it.copy(
                    attachedBitmap = scaledBitmap,
                    inputText = composedPrompt,
                    availableScreenSnapshot = result.snapshot,
                    errorMessage = null
                )
            }
            sendMessage()
        }
    }

    private fun scaleBitmapIfNeeded(raw: Bitmap, maxDimension: Int): Bitmap {
        val maxSide = maxOf(raw.width, raw.height)
        if (maxSide <= maxDimension || maxSide <= 0) return raw
        val scale = maxDimension.toFloat() / maxSide.toFloat()
        val w = (raw.width * scale).toInt().coerceAtLeast(1)
        val h = (raw.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(raw, w, h, true)
    }

    fun clearAttachedImage() {
        _uiState.update { it.copy(attachedBitmap = null) }
    }

    fun selectQuickModel(modelId: String) {
        _uiState.update {
            it.copy(
                composerMode = if (it.composerMode == ChatComposerMode.NANO_BANANA) {
                    ChatComposerMode.STANDARD
                } else {
                    it.composerMode
                },
                errorMessage = null
            )
        }
        viewModelScope.launch {
            settingsRepository.setActiveTextModel(modelId, isCustom = false)
            _userId.value?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }?.let { uid ->
                firestoreRepository.updateUserProfile(userId = uid, preferredTextModelId = modelId)
            }
        }
    }

    fun setComposerMode(mode: ChatComposerMode) {
        _uiState.update {
            it.copy(
                composerMode = mode,
                errorMessage = null,
                flowFollowUpSuggestions = if (mode == ChatComposerMode.FLOW_AI) it.flowFollowUpSuggestions else emptyList()
            )
        }
    }

    fun selectNanoBananaModel(modelId: String) {
        _uiState.update {
            it.copy(
                preferredImageModelId = modelId,
                composerMode = ChatComposerMode.NANO_BANANA,
                errorMessage = null
            )
        }
        viewModelScope.launch {
            settingsRepository.setImageModelId(modelId)
            _userId.value?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }?.let { uid ->
                firestoreRepository.updateUserProfile(userId = uid, preferredImageModelId = modelId)
            }
        }
    }

    fun selectComposerAspectRatio(ratio: ImageGenAspectRatio) {
        _uiState.update { it.copy(selectedAspectRatio = ratio) }
    }

    fun openPhotoInImageStudio(prompt: String, imageUri: String?) {
        imageGeneratorRepository.stageLaunchDraft(prompt = prompt, referenceImageUri = imageUri)
    }

    fun stagePhotoForEditInChat(imageUri: String) {
        viewModelScope.launch {
            val bmp = chatImageStorage.loadBitmapFromStoredUri(imageUri)
            if (bmp != null) {
                val scaled = scaleBitmapIfNeeded(bmp, maxDimension = 1280)
                _uiState.update {
                    it.copy(
                        attachedBitmap = scaled,
                        composerMode = ChatComposerMode.NANO_BANANA,
                        errorMessage = null
                    )
                }
            } else {
                _uiState.update { it.copy(errorMessage = "Photo file is no longer available on this device.") }
            }
        }
    }

    fun sendQuickPrompt(prompt: String) {
        _uiState.update { it.copy(inputText = prompt) }
        sendMessage()
    }

    fun sendMessage() {
        val uid = _userId.value ?: return
        val state = _uiState.value
        val prompt = state.inputText.trim()
        val image = state.attachedBitmap

        if (prompt.isEmpty() && image == null) {
            _uiState.update { it.copy(errorMessage = "Enter a message or attach an image first.") }
            _hapticEvents.tryEmit(ChatHapticCue.ERROR)
            return
        }
        if (!networkMonitor.isOnlineNow()) {
            _uiState.update {
                it.copy(errorMessage = "No internet connection. Connect to send messages to MYRA.")
            }
            _hapticEvents.tryEmit(ChatHapticCue.ERROR)
            return
        }
        if (state.isGenerating) return

        val currentSettings = settings.value
        val priorHistory = messages.value
        val previousEmotion = state.currentEmotion.emotion
        val nextEmotion = MyraEmotionEngine.analyzeTransition(
            userMessage = prompt,
            personalityMode = currentSettings.personalityMode,
            previousEmotion = previousEmotion
        )

        _hapticEvents.tryEmit(ChatHapticCue.MESSAGE_SENT)
        _uiState.update {
            it.copy(
                inputText = "",
                attachedBitmap = null,
                isGenerating = true,
                streamingText = "",
                errorMessage = null,
                flowProgress = if (state.composerMode == ChatComposerMode.FLOW_AI) ChatFlowProgress() else null,
                flowFollowUpSuggestions = emptyList(),
                currentEmotion = nextEmotion
            )
        }

        generationJob = viewModelScope.launch {
            val isGuest = uid == AppSettings.GUEST_UID
            try {
                val convId = _activeConversationId.value ?: run {
                    val autoTitle = prompt.ifBlank { "Image Analysis" }.take(48)
                    unifiedConversationCoordinator.ensureActiveConversation(
                        uid = uid,
                        defaultTitle = autoTitle,
                        modelName = currentSettings.activeTextModel
                    ).getOrThrow().also { createdId ->
                        _activeConversationId.value = createdId
                        _uiState.update {
                            it.copy(
                                activeConversationId = createdId,
                                activeConversationTitle = autoTitle
                            )
                        }
                    }
                }

                val savedImageUri = if (image != null) {
                    chatImageStorage.saveChatBitmap(image, inGeneratedFolder = false).orEmpty()
                } else {
                    ""
                }
                val savedPrompt = prompt.ifBlank { "[Image attached]" }
                if (isGuest) {
                    guestLocalChatRepository.addMessage(
                        conversationId = convId,
                        role = MessageRole.USER,
                        content = savedPrompt,
                        modelName = currentSettings.activeTextModel,
                        hasImage = image != null,
                        imageUri = savedImageUri,
                        sourceMode = "text"
                    )
                } else if (image != null) {
                    // User photos stay strictly on the phone and are never synced to Firestore.
                    localPhoneMediaStore.addMessage(
                        userId = uid,
                        conversationId = convId,
                        role = MessageRole.USER,
                        content = savedPrompt,
                        modelName = currentSettings.activeTextModel,
                        hasImage = true,
                        imageUri = savedImageUri,
                        sourceMode = "text"
                    )
                } else {
                    firestoreRepository.addMessage(
                        userId = uid,
                        conversationId = convId,
                        role = MessageRole.USER,
                        content = savedPrompt,
                        modelName = currentSettings.activeTextModel,
                        hasImage = false,
                        imageUri = "",
                        sourceMode = "text"
                    ).getOrThrow()
                }

                val runAsVideo = state.composerMode == ChatComposerMode.VIDEO ||
                    (state.composerMode == ChatComposerMode.STANDARD && looksLikeVideoGenerationPrompt(prompt))

                if (runAsVideo) {
                    val effectiveVideoPrompt = prompt.ifBlank {
                        "Animate this scene with smooth cinematic camera motion"
                    }
                    val videoAspect = when {
                        image != null && state.composerMode != ChatComposerMode.VIDEO ->
                            imageGeneratorRepository.detectAspectRatio(image)
                        state.composerMode == ChatComposerMode.VIDEO -> state.selectedAspectRatio
                        else -> ImageGenAspectRatio.LANDSCAPE_16_9
                    }
                    _uiState.update {
                        it.copy(statusNote = "Directing AI video scenes (may take 30–75s)...")
                    }
                    val vidResult = videoGeneratorRepository.generateVideo(
                        prompt = effectiveVideoPrompt,
                        aspectRatio = videoAspect,
                        referenceBitmap = image,
                        onStatusProgress = { note ->
                            _uiState.update { it.copy(statusNote = note) }
                        }
                    )
                    vidResult.fold(
                        onSuccess = { record ->
                            val usedLabel = ModelCatalog.displayLabelForModel(record.modelId)
                            val replyText = if (image != null) {
                                "Animated your photo (${record.durationSeconds}s video) with $usedLabel: \"$effectiveVideoPrompt\""
                            } else {
                                "Created ${record.durationSeconds}s video with $usedLabel: \"$effectiveVideoPrompt\""
                            }
                            if (isGuest) {
                                guestLocalChatRepository.addMessage(
                                    conversationId = convId,
                                    role = MessageRole.MODEL,
                                    content = replyText,
                                    modelName = record.modelId,
                                    hasImage = false,
                                    imageUri = record.videoUri,
                                    sourceMode = "video_gen"
                                )
                            } else {
                                localPhoneMediaStore.addMessage(
                                    userId = uid,
                                    conversationId = convId,
                                    role = MessageRole.MODEL,
                                    content = replyText,
                                    modelName = record.modelId,
                                    hasImage = false,
                                    imageUri = record.videoUri,
                                    sourceMode = "video_gen"
                                )
                            }
                            _hapticEvents.tryEmit(ChatHapticCue.RESPONSE_RECEIVED)
                        },
                        onFailure = { err ->
                            _hapticEvents.tryEmit(ChatHapticCue.ERROR)
                            _uiState.update {
                                it.copy(errorMessage = err.localizedMessage ?: "Failed to generate video.")
                            }
                        }
                    )
                    return@launch
                }

                val runAsNanoBanana = state.composerMode == ChatComposerMode.NANO_BANANA ||
                    (state.composerMode == ChatComposerMode.STANDARD &&
                        ((image == null && shouldHandleAsInlineImageGeneration(prompt)) ||
                            (image != null && looksLikePhotoEditPrompt(prompt))))

                if (runAsNanoBanana) {
                    val effectiveImagePrompt = prompt.ifBlank {
                        "Artistically enhance and restyle this image with crisp detail"
                    }
                    val modelLabel = ModelCatalog.displayLabelForModel(state.preferredImageModelId)
                    _uiState.update {
                        it.copy(
                            statusNote = if (image != null) {
                                "Editing uploaded photo with $modelLabel..."
                            } else {
                                "Synthesizing with $modelLabel (may take 30–60s)..."
                            }
                        )
                    }
                    val genResult = imageGeneratorRepository.generateImage(
                        prompt = effectiveImagePrompt,
                        aspectRatio = state.selectedAspectRatio,
                        style = ImageGenStylePreset.NATURAL,
                        referenceBitmap = image,
                        preferredModelId = state.preferredImageModelId,
                        onStatusProgress = { progressNote ->
                            _uiState.update { it.copy(statusNote = progressNote) }
                        }
                    )
                    genResult.fold(
                        onSuccess = { record ->
                            val usedLabel = ModelCatalog.displayLabelForModel(record.modelId)
                            val replyText = if (image != null) {
                                "Edited your photo with $usedLabel: \"$effectiveImagePrompt\""
                            } else {
                                "Created with $usedLabel: \"$effectiveImagePrompt\""
                            }
                            if (isGuest) {
                                guestLocalChatRepository.addMessage(
                                    conversationId = convId,
                                    role = MessageRole.MODEL,
                                    content = replyText,
                                    modelName = record.modelId,
                                    hasImage = true,
                                    imageUri = record.imageUri,
                                    sourceMode = "image_gen"
                                )
                            } else {
                                localPhoneMediaStore.addMessage(
                                    userId = uid,
                                    conversationId = convId,
                                    role = MessageRole.MODEL,
                                    content = replyText,
                                    modelName = record.modelId,
                                    hasImage = true,
                                    imageUri = record.imageUri,
                                    sourceMode = "image_gen"
                                )
                            }
                            _hapticEvents.tryEmit(ChatHapticCue.RESPONSE_RECEIVED)
                        },
                        onFailure = { err ->
                            _hapticEvents.tryEmit(ChatHapticCue.ERROR)
                            _uiState.update {
                                it.copy(errorMessage = err.localizedMessage ?: "Failed to generate image.")
                            }
                        }
                    )
                    return@launch
                }

                val historySnippets = priorHistory
                    .filter { it.resolvedRole() == MessageRole.USER }
                    .takeLast(4)
                    .map { it.content }
                val preIntent = MemoryContextAnalyzer.detectIntent(prompt)
                if (preIntent == NaturalLanguageMemoryIntent.FORGET) {
                    runCatching {
                        memoryManager.processConversationTurn(
                            userId = uid,
                            conversationId = convId,
                            userText = prompt,
                            assistantText = "",
                            source = MemorySource.EXPLICIT_COMMAND,
                            historySnippets = historySnippets
                        )
                    }
                }

                val detectedIntent = geminiBrainEngine.detectIntent(
                    prompt = savedPrompt,
                    preferredLanguage = currentSettings.preferredLanguage
                )
                val autoTaskFlowSession = geminiBrainEngine.beginTaskFlowIfNeeded(
                    intent = detectedIntent,
                    goalSummary = savedPrompt
                )
                val memoryContext = if (detectedIntent.isExecutableTask ||
                    detectedIntent.category == BrainIntentCategory.MEMORY_RECALL ||
                    detectedIntent.category == BrainIntentCategory.MEMORY_FORGET
                ) {
                    geminiBrainEngine.retrieveMemoryContext(
                        userId = uid,
                        query = prompt.ifBlank { "recent context image analysis" },
                        conversationId = convId
                    )
                } else {
                    runCatching {
                        memoryManager.buildMemoryContextForPrompt(
                            userId = uid,
                            query = prompt.ifBlank { "recent context image analysis" },
                            activeConversationId = convId
                        )
                    }.getOrDefault("")
                }

                val isFlowMode = state.composerMode == ChatComposerMode.FLOW_AI
                val flowPlan = if (isFlowMode) {
                    _uiState.update {
                        it.copy(
                            statusNote = "Flow AI Stage 1: Planning multi-step execution...",
                            flowProgress = ChatFlowProgress(
                                intentSummary = "Mapping best steps for your request...",
                                steps = listOf("Analyze Intent", "Generate Output", "Prepare Visual / Next Steps"),
                                activeStepIndex = 0
                            )
                        )
                    }
                    chatFlowEngine.planFlow(
                        userPrompt = savedPrompt,
                        hasAttachedImage = image != null,
                        recentHistory = priorHistory
                    ).getOrNull()
                } else {
                    null
                }

                if (isFlowMode) {
                    val activeSteps = flowPlan?.steps ?: listOf("Analyze Intent", "Synthesize Solution", "Finalize Flow")
                    _uiState.update {
                        it.copy(
                            statusNote = flowPlan?.intentSummary ?: "Flow AI Stage 2: Synthesizing structured response...",
                            flowProgress = ChatFlowProgress(
                                intentSummary = flowPlan?.intentSummary ?: "Flow AI executing...",
                                steps = activeSteps,
                                activeStepIndex = if (activeSteps.size > 1) 1 else 0,
                                includesVisual = flowPlan?.needsImageGeneration == true
                            )
                        )
                    }
                }

                val liveQueryIntent = WebSearchAndNewsRepository.detectLiveQueryIntent(savedPrompt)
                val localPlaceIntent = LocalPlacesRepository.detectLocalPlaceQuery(
                    prompt = savedPrompt,
                    hasLiveLocation = _uiState.value.liveLocation != null
                )
                var currentLocation = _uiState.value.liveLocation
                var resolvedPlacesBlock: LocalPlacesBlock? = null

                if (localPlaceIntent != null) {
                    _uiState.update {
                        it.copy(
                            isWebSearching = true,
                            isLocationSearch = true,
                            webSearchStatusLabel = if (localPlaceIntent.useDeviceLocation && currentLocation == null && liveLocationProvider.hasLocationPermission()) {
                                "Getting live location..."
                            } else {
                                "Searching live places & map..."
                            }
                        )
                    }
                    if (localPlaceIntent.useDeviceLocation && currentLocation == null) {
                        if (liveLocationProvider.hasLocationPermission()) {
                            liveLocationProvider.fetchCurrentLocation().onSuccess { snapshot ->
                                currentLocation = snapshot
                                _uiState.update {
                                    it.copy(
                                        liveLocation = snapshot,
                                        liveLocationEnabled = true,
                                        webSearchStatusLabel = "Finding nearby places..."
                                    )
                                }
                            }
                        } else {
                            _permissionRequests.tryEmit(
                                listOf(
                                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                    }
                    resolvedPlacesBlock = localPlacesRepository.searchPlaces(
                        intent = localPlaceIntent,
                        userLocation = currentLocation
                    )
                    if (resolvedPlacesBlock != null) {
                        _uiState.update {
                            it.copy(
                                isWebSearching = true,
                                isLocationSearch = true,
                                webSearchStatusLabel = "Preparing map & place cards..."
                            )
                        }
                    }
                } else if (liveQueryIntent != null) {
                    _uiState.update {
                        it.copy(
                            isWebSearching = true,
                            isLocationSearch = false,
                            webSearchStatusLabel = if (liveQueryIntent.kind == LiveQueryKind.LATEST_NEWS) {
                                "Searching latest news..."
                            } else {
                                "Searching the web..."
                            }
                        )
                    }
                }

                val discoveryContext = if (autoTaskFlowSession != null) {
                    geminiBrainEngine.buildToolDiscoveryContext(savedPrompt, detectedIntent)
                } else {
                    ""
                }
                val effectiveMemoryContext = buildString {
                    if (memoryContext.isNotBlank()) appendLine(memoryContext)
                    if (discoveryContext.isNotBlank()) appendLine(discoveryContext)
                    if (currentLocation != null) {
                        appendLine(currentLocation!!.toPromptContext())
                    }
                    if (resolvedPlacesBlock != null) {
                        appendLine(LocalPlacesRepository.formatPlacesForPrompt(resolvedPlacesBlock))
                    }
                    if (flowPlan != null) {
                        appendLine("[MYRA Flow AI Active Plan]")
                        appendLine("Goal: ${flowPlan.intentSummary}")
                        appendLine("Stages: ${flowPlan.steps.joinToString(" -> ")}")
                        append("Response Directive: ${flowPlan.responseDirective}")
                    }
                }.trim()

                val buffer = StringBuilder()
                var responseStartNotified = false
                geminiTextService.streamReply(
                    history = priorHistory,
                    prompt = prompt,
                    attachedImage = image,
                    settings = currentSettings,
                    memoryContext = effectiveMemoryContext,
                    userProfile = latestUserProfile,
                    previousEmotion = previousEmotion,
                    onToolCall = { call -> executeToolSafely(call) },
                    onToolCallsBatch = { calls -> executeToolCallsBatchSafely(calls) }
                ).collect { chunk ->
                    buffer.append(chunk)
                    if (!responseStartNotified && chunk.isNotEmpty()) {
                        responseStartNotified = true
                        _hapticEvents.tryEmit(ChatHapticCue.RESPONSE_STARTED)
                        if (_uiState.value.isWebSearching) {
                            _uiState.update {
                                it.copy(
                                    isWebSearching = false,
                                    webSearchStatusLabel = "",
                                    isLocationSearch = false
                                )
                            }
                        }
                    }
                    _uiState.update { it.copy(streamingText = buffer.toString()) }
                }

                var finalReply = buffer.toString().trim()
                if (resolvedPlacesBlock != null) {
                    val fenced = LocalPlacesRepository.encodePlacesBlock(resolvedPlacesBlock)
                    finalReply = if (finalReply.isBlank()) {
                        fenced
                    } else {
                        "$finalReply\n\n$fenced"
                    }
                }
                var flowGeneratedImageUri = ""

                if (isFlowMode && (flowPlan?.needsImageGeneration == true || (image == null && shouldHandleAsInlineImageGeneration(prompt)))) {
                    val visualPrompt = flowPlan?.imagePrompt?.takeIf { it.isNotBlank() } ?: prompt
                    val visualRatio = flowPlan?.imageAspectRatio ?: state.selectedAspectRatio
                    val stepList = flowPlan?.steps ?: listOf("Analyze", "Synthesize", "Nano Banana Visual")
                    _uiState.update {
                        it.copy(
                            statusNote = "Flow AI creating your visual asset...",
                            flowProgress = ChatFlowProgress(
                                intentSummary = flowPlan?.intentSummary ?: "Creating Flow AI visual...",
                                steps = stepList,
                                activeStepIndex = (stepList.size - 1).coerceAtLeast(0),
                                includesVisual = true
                            )
                        )
                    }
                    val visualResult = imageGeneratorRepository.generateImage(
                        prompt = visualPrompt,
                        aspectRatio = visualRatio,
                        style = ImageGenStylePreset.NATURAL,
                        referenceBitmap = image,
                        preferredModelId = state.preferredImageModelId,
                        onStatusProgress = { note -> _uiState.update { it.copy(statusNote = note) } }
                    )
                    visualResult.fold(
                        onSuccess = { rec ->
                            flowGeneratedImageUri = rec.imageUri
                            if (finalReply.isBlank()) {
                                finalReply = "Flow AI created your visual for: \"$visualPrompt\""
                            }
                        },
                        onFailure = { err ->
                            val visualErr = err.localizedMessage ?: "Visual step hit a rate limit."
                            finalReply = if (finalReply.isBlank()) {
                                visualErr
                            } else {
                                "$finalReply\n\n> *Flow AI Visual Note: $visualErr*"
                            }
                        }
                    )
                }

                if (finalReply.isNotEmpty()) {
                    val sourceMode = if (isFlowMode) "flow_ai" else "text"
                    if (isGuest) {
                        guestLocalChatRepository.addMessage(
                            conversationId = convId,
                            role = MessageRole.MODEL,
                            content = finalReply,
                            modelName = currentSettings.activeTextModel,
                            hasImage = flowGeneratedImageUri.isNotBlank(),
                            imageUri = flowGeneratedImageUri,
                            sourceMode = sourceMode
                        )
                    } else if (flowGeneratedImageUri.isNotBlank()) {
                        // Keep Flow AI replies with generated photos strictly on the phone.
                        localPhoneMediaStore.addMessage(
                            userId = uid,
                            conversationId = convId,
                            role = MessageRole.MODEL,
                            content = finalReply,
                            modelName = currentSettings.activeTextModel,
                            hasImage = true,
                            imageUri = flowGeneratedImageUri,
                            sourceMode = sourceMode
                        )
                    } else {
                        firestoreRepository.addMessage(
                            userId = uid,
                            conversationId = convId,
                            role = MessageRole.MODEL,
                            content = finalReply,
                            modelName = currentSettings.activeTextModel,
                            hasImage = false,
                            imageUri = "",
                            sourceMode = sourceMode
                        )
                    }
                    val followUps = flowPlan?.followUpActions.orEmpty()
                    if (isFlowMode && followUps.isNotEmpty()) {
                        _uiState.update { it.copy(flowFollowUpSuggestions = followUps) }
                    }
                    _hapticEvents.tryEmit(ChatHapticCue.RESPONSE_RECEIVED)

                    // Background automatic memory extraction + periodic conversation summary (never blocks UI)
                    val completedTurns = extractTurnPairs(priorHistory) + (savedPrompt to finalReply)
                    viewModelScope.launch(Dispatchers.IO) {
                        runCatching {
                            if (preIntent != NaturalLanguageMemoryIntent.FORGET) {
                                memoryManager.processConversationTurn(
                                    userId = uid,
                                    conversationId = convId,
                                    userText = prompt,
                                    assistantText = finalReply,
                                    source = MemorySource.TEXT_CHAT,
                                    historySnippets = historySnippets
                                )
                            }
                            if (completedTurns.size >= 2) {
                                memoryManager.summarizeConversationIfNeeded(uid, convId, completedTurns)
                            }
                        }
                    }
                } else {
                    _hapticEvents.tryEmit(ChatHapticCue.ERROR)
                    _uiState.update {
                        it.copy(errorMessage = "MYRA returned an empty response. Try again.")
                    }
                }
            } catch (e: CancellationException) {
                val partial = _uiState.value.streamingText.trim()
                val convId = _activeConversationId.value
                if (partial.isNotEmpty() && convId != null) {
                    if (isGuest) {
                        guestLocalChatRepository.addMessage(
                            conversationId = convId,
                            role = MessageRole.MODEL,
                            content = "$partial\n\n*(Stopped)*",
                            modelName = currentSettings.activeTextModel
                        )
                    } else {
                        firestoreRepository.addMessage(
                            userId = uid,
                            conversationId = convId,
                            role = MessageRole.MODEL,
                            content = "$partial\n\n*(Stopped)*",
                            modelName = currentSettings.activeTextModel
                        )
                    }
                }
                geminiBrainEngine.completeTaskFlow(com.example.brain.TaskFlowTerminationReason.CANCELLED_BY_USER)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat generation failed", e)
                val msg = e.toFriendlyMessage("Failed to generate response.")
                geminiBrainEngine.recordErrorRecovery(msg)
                geminiBrainEngine.completeTaskFlow(com.example.brain.TaskFlowTerminationReason.FAILED_UNRECOVERABLE)
                _hapticEvents.tryEmit(ChatHapticCue.ERROR)
                _uiState.update {
                    it.copy(errorMessage = msg)
                }
            } finally {
                if (geminiBrainEngine.isTaskFlowActive()) {
                    geminiBrainEngine.completeTaskFlow(com.example.brain.TaskFlowTerminationReason.COMPLETED_VERIFIED)
                }
                geminiBrainEngine.clearRuntimeState()
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        streamingText = "",
                        statusNote = null,
                        flowProgress = null,
                        isWebSearching = false,
                        webSearchStatusLabel = "",
                        isLocationSearch = false
                    )
                }
            }
        }
    }

    fun stopGeneration() {
        geminiBrainEngine.cancelActiveTaskFlow()
        generationJob?.cancel()
    }

    fun regenerateLastResponse() {
        val uid = _userId.value ?: return
        val convId = _activeConversationId.value ?: return
        val currentMessages = messages.value
        val lastUserIdx = currentMessages.indexOfLast { it.resolvedRole() == MessageRole.USER }
        if (lastUserIdx == -1 || _uiState.value.isGenerating) return

        val lastUserPrompt = currentMessages[lastUserIdx].content
        val historyBeforeLastUser = currentMessages.take(lastUserIdx)
        val trailingModelMsg = currentMessages.drop(lastUserIdx + 1).lastOrNull {
            it.resolvedRole() == MessageRole.MODEL
        }

        val currentSettings = settings.value
        _hapticEvents.tryEmit(ChatHapticCue.LIGHT_TAP)
        _uiState.update {
            it.copy(
                isGenerating = true,
                streamingText = "",
                errorMessage = null
            )
        }

        generationJob = viewModelScope.launch {
            val isGuest = uid == AppSettings.GUEST_UID
            try {
                if (trailingModelMsg != null) {
                    if (isGuest) {
                        guestLocalChatRepository.deleteMessage(convId, trailingModelMsg.id)
                    } else if (trailingModelMsg.id.startsWith(LocalPhoneMediaStore.PHONE_MEDIA_ID_PREFIX)) {
                        localPhoneMediaStore.deleteMessage(uid, convId, trailingModelMsg.id)
                    } else {
                        firestoreRepository.deleteMessage(uid, convId, trailingModelMsg.id)
                    }
                }

                val memoryContext = runCatching {
                    memoryManager.buildMemoryContextForPrompt(
                        userId = uid,
                        query = lastUserPrompt,
                        activeConversationId = convId
                    )
                }.getOrDefault("")

                val detectedIntent = geminiBrainEngine.detectIntent(
                    prompt = lastUserPrompt,
                    preferredLanguage = currentSettings.preferredLanguage
                )
                val autoTaskFlowSession = geminiBrainEngine.beginTaskFlowIfNeeded(detectedIntent, lastUserPrompt)
                val discoveryContext = if (autoTaskFlowSession != null) {
                    geminiBrainEngine.buildToolDiscoveryContext(lastUserPrompt, detectedIntent)
                } else {
                    ""
                }
                val effectiveRegenContext = buildString {
                    if (memoryContext.isNotBlank()) appendLine(memoryContext)
                    if (discoveryContext.isNotBlank()) append(discoveryContext)
                }.trim()

                val buffer = StringBuilder()
                var responseStartNotified = false
                geminiTextService.streamReply(
                    history = historyBeforeLastUser,
                    prompt = lastUserPrompt,
                    attachedImage = null,
                    settings = currentSettings,
                    memoryContext = effectiveRegenContext,
                    userProfile = latestUserProfile,
                    onToolCall = { call -> executeToolSafely(call) },
                    onToolCallsBatch = { calls -> executeToolCallsBatchSafely(calls) }
                ).collect { chunk ->
                    buffer.append(chunk)
                    if (!responseStartNotified && chunk.isNotEmpty()) {
                        responseStartNotified = true
                        _hapticEvents.tryEmit(ChatHapticCue.RESPONSE_STARTED)
                    }
                    _uiState.update { it.copy(streamingText = buffer.toString()) }
                }

                val finalReply = buffer.toString().trim()
                if (finalReply.isNotEmpty()) {
                    if (isGuest) {
                        guestLocalChatRepository.addMessage(
                            conversationId = convId,
                            role = MessageRole.MODEL,
                            content = finalReply,
                            modelName = currentSettings.activeTextModel
                        )
                    } else {
                        firestoreRepository.addMessage(
                            userId = uid,
                            conversationId = convId,
                            role = MessageRole.MODEL,
                            content = finalReply,
                            modelName = currentSettings.activeTextModel
                        )
                    }
                    _hapticEvents.tryEmit(ChatHapticCue.RESPONSE_RECEIVED)
                } else {
                    _hapticEvents.tryEmit(ChatHapticCue.ERROR)
                }
            } catch (e: CancellationException) {
                geminiBrainEngine.completeTaskFlow(com.example.brain.TaskFlowTerminationReason.CANCELLED_BY_USER)
                throw e
            } catch (e: Exception) {
                geminiBrainEngine.completeTaskFlow(com.example.brain.TaskFlowTerminationReason.FAILED_UNRECOVERABLE)
                _hapticEvents.tryEmit(ChatHapticCue.ERROR)
                _uiState.update {
                    it.copy(errorMessage = e.toFriendlyMessage("Regeneration failed."))
                }
            } finally {
                if (geminiBrainEngine.isTaskFlowActive()) {
                    geminiBrainEngine.completeTaskFlow(com.example.brain.TaskFlowTerminationReason.COMPLETED_VERIFIED)
                }
                _uiState.update { it.copy(isGenerating = false, streamingText = "", statusNote = null) }
            }
        }
    }

    private suspend fun executeToolCallsBatchSafely(calls: List<FunctionCallPart>): List<VoiceToolExecutionReport> {
        if (calls.isEmpty()) return emptyList()
        if (calls.size == 1) return listOf(executeToolSafely(calls.first()))
        _uiState.update { it.copy(statusNote = "Orchestrating ${calls.size} tools...") }
        return try {
            val reports = geminiBrainEngine.executeToolCallsBatch(
                calls = calls,
                settings = settings.value,
                intentSummary = geminiBrainEngine.runtimeState.value.activeIntent?.summary ?: "Chat Request",
                promptUserConfirmation = true
            )
            val missingPerms = reports
                .mapNotNull { it.missingPermission?.takeIf { p -> p.startsWith("android.permission.") } }
                .distinct()
            if (missingPerms.isNotEmpty()) {
                _permissionRequests.tryEmit(missingPerms)
            }
            reports.lastOrNull()?.summaryNote?.let { note ->
                _uiState.update { it.copy(statusNote = note) }
            }
            reports
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errMsg = "Command failed: ${e.localizedMessage ?: "unexpected error"}"
            geminiBrainEngine.recordErrorRecovery(errMsg)
            _uiState.update { it.copy(statusNote = errMsg) }
            calls.map { call ->
                VoiceToolExecutionReport(
                    responsePart = FunctionResponsePart(
                        call.name,
                        buildJsonObject {
                            put("success", false)
                            put("message", errMsg)
                        },
                        call.id
                    ),
                    summaryNote = errMsg
                )
            }
        }
    }

    private suspend fun executeToolSafely(call: FunctionCallPart): VoiceToolExecutionReport {
        _uiState.update { it.copy(statusNote = "Executing ${call.name.replace('_', ' ')}...") }
        return try {
            val report = geminiBrainEngine.executeToolCall(
                call = call,
                settings = settings.value,
                intentSummary = geminiBrainEngine.runtimeState.value.activeIntent?.summary ?: "Chat Request",
                promptUserConfirmation = true
            )
            report.missingPermission?.takeIf { it.startsWith("android.permission.") }?.let { perm ->
                _permissionRequests.tryEmit(listOf(perm))
            }
            _uiState.update { it.copy(statusNote = report.summaryNote) }
            report
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errMsg = "Command failed: ${e.localizedMessage ?: "unexpected error"}"
            geminiBrainEngine.recordErrorRecovery(errMsg)
            _uiState.update { it.copy(statusNote = errMsg) }
            VoiceToolExecutionReport(
                responsePart = FunctionResponsePart(
                    call.name,
                    buildJsonObject {
                        put("success", false)
                        put("message", errMsg)
                    },
                    call.id
                ),
                summaryNote = errMsg
            )
        }
    }

    fun renameCurrentConversation(newTitle: String) {
        val uid = _userId.value ?: return
        val cid = _activeConversationId.value ?: return
        viewModelScope.launch {
            if (uid == AppSettings.GUEST_UID) {
                guestLocalChatRepository.renameConversation(cid, newTitle)
                _uiState.update { it.copy(activeConversationTitle = newTitle.trim()) }
            } else {
                firestoreRepository.renameConversation(uid, cid, newTitle).fold(
                    onSuccess = {
                        _uiState.update { it.copy(activeConversationTitle = newTitle.trim()) }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(errorMessage = err.toFriendlyMessage("Could not rename chat."))
                        }
                    }
                )
            }
        }
    }

    fun deleteCurrentConversation() {
        val uid = _userId.value ?: return
        val cid = _activeConversationId.value ?: return
        viewModelScope.launch {
            if (uid == AppSettings.GUEST_UID) {
                guestLocalChatRepository.deleteConversation(cid)
                startNewConversation()
            } else {
                localPhoneMediaStore.deleteConversation(uid, cid)
                firestoreRepository.deleteConversation(uid, cid).fold(
                    onSuccess = { startNewConversation() },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(errorMessage = err.toFriendlyMessage("Could not delete chat."))
                        }
                    }
                )
            }
        }
    }

    fun executeQuickTool(toolName: String, args: Map<String, JsonElement>) {
        viewModelScope.launch {
            _hapticEvents.tryEmit(ChatHapticCue.LIGHT_TAP)
            val report = executeToolSafely(
                FunctionCallPart(
                    name = toolName,
                    args = args,
                    id = "quick_${System.currentTimeMillis()}"
                )
            )
            val success = report.responsePart.response["success"]?.jsonPrimitive?.content == "true"
            _hapticEvents.tryEmit(if (success) ChatHapticCue.RESPONSE_RECEIVED else ChatHapticCue.ERROR)
        }
    }

    suspend fun saveChatImageToGallery(storedUri: String): Result<Uri> =
        chatImageStorage.saveImageToGallery(storedUri = storedUri)

    suspend fun saveChatVideoToGallery(storedUri: String): Result<Uri> =
        chatImageStorage.saveVideoToGallery(storedUri = storedUri)

    fun resolveShareableImageUri(storedUri: String): Uri? =
        chatImageStorage.resolveShareableUri(storedUri)

    fun clearStatusNote() {
        _uiState.update { it.copy(statusNote = null) }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun toggleLiveLocation() {
        if (_uiState.value.liveLocationEnabled && _uiState.value.liveLocation != null) {
            _uiState.update {
                it.copy(
                    liveLocationEnabled = false,
                    liveLocation = null,
                    statusNote = "Live location turned off."
                )
            }
            return
        }
        refreshLiveLocation()
    }

    fun refreshLiveLocation() {
        if (!liveLocationProvider.hasLocationPermission()) {
            _permissionRequests.tryEmit(
                listOf(
                    android.Manifest.permission.ACCESS_FINE_LOCATION,
                    android.Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }
        if (_uiState.value.isFetchingLocation) return
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingLocation = true, statusNote = "Getting live GPS location...") }
            liveLocationProvider.fetchCurrentLocation().fold(
                onSuccess = { snapshot ->
                    _uiState.update {
                        it.copy(
                            isFetchingLocation = false,
                            liveLocation = snapshot,
                            liveLocationEnabled = true,
                            statusNote = "Live location: ${snapshot.shortLabel}"
                        )
                    }
                    _hapticEvents.tryEmit(ChatHapticCue.RESPONSE_RECEIVED)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isFetchingLocation = false,
                            statusNote = null,
                            errorMessage = err.localizedMessage ?: "Could not fetch live location."
                        )
                    }
                }
            )
        }
    }

    private fun decodeAndResizeBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int
    ): Bitmap? {
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it)
        } ?: return null

        val maxSide = maxOf(raw.width, raw.height)
        if (maxSide <= maxDimension) return raw
        val scale = maxDimension.toFloat() / maxSide.toFloat()
        val w = (raw.width * scale).toInt().coerceAtLeast(1)
        val h = (raw.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(raw, w, h, true).also {
            if (it !== raw) raw.recycle()
        }
    }

    private fun summarizeActiveThreadInBackground() {
        val uid = _userId.value ?: return
        val cid = _activeConversationId.value ?: return
        val turns = extractTurnPairs(messages.value)
        if (turns.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                memoryManager.summarizeConversationIfNeeded(uid, cid, turns)
            }
        }
    }

    private fun extractTurnPairs(list: List<ChatMessage>): List<Pair<String, String>> {
        val turns = mutableListOf<Pair<String, String>>()
        var pendingUser: String? = null
        for (msg in list) {
            when (msg.resolvedRole()) {
                MessageRole.USER -> {
                    pendingUser?.let { turns += it to "" }
                    pendingUser = msg.content
                }
                MessageRole.MODEL -> {
                    val userPrompt = pendingUser
                    if (userPrompt != null) {
                        turns += userPrompt to msg.content
                        pendingUser = null
                    }
                }
            }
        }
        pendingUser?.let { turns += it to "" }
        return turns
    }

    private fun shouldHandleAsInlineImageGeneration(rawPrompt: String): Boolean =
        looksLikeImageGenerationPrompt(rawPrompt)

    fun toggleSpeakMessage(msg: ChatMessage) {
        val currentSettings = settings.value
        val readableText = LocalPlacesRepository.toReadablePlainText(msg.content)
        val emotionHint = _uiState.value.currentEmotion.emotion.ttsStyleHint
        voicePreviewPlayer.speakMessage(
            messageId = msg.id,
            text = readableText,
            voiceName = currentSettings.voiceName,
            language = currentSettings.preferredLanguage,
            outputVolume = currentSettings.voiceOutputVolume,
            emotionDeliveryHint = emotionHint
        )
    }

    override fun onCleared() {
        voicePreviewPlayer.stop()
        super.onCleared()
    }

    companion object {
        private const val TAG = "ChatViewModel"

        internal fun looksLikeImageGenerationPrompt(rawPrompt: String): Boolean {
            val lower = rawPrompt.trim().lowercase()
            if (lower.isBlank() || lower.length > 360) return false
            return listOf(
                "generate image",
                "generate an image",
                "generate a picture",
                "generate photo",
                "generate a photo",
                "image generator",
                "photo generator",
                "picture generator",
                "image generate",
                "photo generate",
                "create image",
                "create an image",
                "create a picture",
                "create photo",
                "create a photo",
                "draw a ",
                "draw an ",
                "make an image",
                "make a photo",
                "make a picture",
                "imagine ",
                "/image ",
                "chobi banao",
                "chobi ako",
                "chobi daw",
                "chobi dao",
                "chobi toiri",
                "image banao",
                "photo banao",
                "picture banao",
                "pic banao",
                "image daw",
                "image dao",
                "photo daw",
                "photo dao",
                "ছবি বানাও",
                "ছবি আঁকো",
                "ছবি দাও",
                "ছবি তৈরি কর",
                "ছবি বানিয়ে দাও",
                "ইমেজ বানাও",
                "ফটো বানাও"
            ).any { lower.startsWith(it) || lower.contains(it) }
        }

        internal fun looksLikeVideoGenerationPrompt(rawPrompt: String): Boolean {
            val lower = rawPrompt.trim().lowercase()
            if (lower.isBlank() || lower.length > 360) return false
            return listOf(
                "generate video",
                "generate a video",
                "generate clip",
                "create video",
                "create a video",
                "make video",
                "make a video",
                "video generator",
                "video generate",
                "video banao",
                "video dao",
                "video daw",
                "video toiri",
                "animate this",
                "animate photo",
                "/video ",
                "ভিডিও বানাও",
                "ভিডিও তৈরি কর",
                "ভিডিও দাও",
                "এনিমেশন বানাও"
            ).any { lower.startsWith(it) || lower.contains(it) }
        }

        internal fun looksLikePhotoEditPrompt(rawPrompt: String): Boolean {
            val lower = rawPrompt.trim().lowercase()
            if (lower.isBlank() || lower.length > 360) return false
            return listOf(
                "edit this",
                "edit photo",
                "edit image",
                "photo edit",
                "image edit",
                "chobi edit",
                "remix",
                "change background",
                "remove background",
                "background change",
                "replace ",
                "change the ",
                "change my ",
                "add sunglasses",
                "add a ",
                "make it anime",
                "make it cartoon",
                "turn into",
                "turn this into",
                "cartoonize",
                "ghibli",
                "colorize",
                "blur background",
                "retouch",
                "pore dao",
                "banao",
                "kore dao",
                "bodlao",
                "এডিট কর",
                "ব্যাকগ্রাউন্ড",
                "বদলাও",
                "চেঞ্জ কর",
                "অ্যাড কর",
                "বানাও"
            ).any { lower.contains(it) }
        }
    }
}

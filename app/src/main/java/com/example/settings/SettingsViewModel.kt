/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.settings

import android.content.Context
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationRepository
import com.example.core.NetworkMonitor
import com.example.core.toFriendlyMessage
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.GuestLocalChatRepository
import com.example.data.repository.SettingsRepository
import com.example.device.permissions.PermissionAuditItem
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.AiPersonality
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.KeyHealthStatus
import com.example.domain.model.ModelCatalog
import com.example.domain.model.MyraVoicePreset
import com.example.domain.model.ProfileValidator
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserProfile
import com.example.domain.model.VadSensitivityLevel
import com.example.firebase.onGoogleSignInClicked
import com.example.firebase.signOut
import com.example.gemini.GeminiLiveService
import com.example.gemini.GeminiTextService
import com.example.notifications.BatteryMonitorWorker
import com.example.notifications.DailyBriefingWorker
import com.example.personality.BehaviorProfileRepository
import com.example.personality.PersonalityMode
import com.example.personality.PersonalityModeManager
import com.example.reminders.ReminderRepository
import com.example.security.ApiKeyCloudSyncManager
import com.example.security.ApiKeySyncUiStatus
import com.example.security.ApiKeyValidator
import com.example.tasks.AgentItemType
import com.example.tasks.AgentTaskRepository
import com.example.voice.audio.BackgroundVoiceService
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.audio.WakeWordSoundEffects
import com.example.voice.personality.VoiceBehaviorConfig
import com.example.voice.personality.VoiceLanguageSettings
import com.example.voice.personality.VoicePromptTemplate
import com.example.voice.selection.AudioQualityPreference
import com.example.voice.selection.VoiceOption
import com.example.voice.selection.VoicePreviewPlayer
import com.example.voice.selection.VoicePreviewState
import com.example.voice.session.SmartVoiceSessionController
import com.example.voice.wakeword.EnrolledSpeakerProfile
import com.example.voice.wakeword.MultiPersonWakeRepository
import com.example.voice.wakeword.WakeListenerState
import com.example.voice.wakeword.WakeVerificationResult
import com.example.voice.wakeword.WakeWordProfileStore
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject

data class AgentOverviewCounts(
    val pendingTasks: Int = 0,
    val savedNotes: Int = 0,
    val activeReminders: Int = 0,
    val activeAlarms: Int = 0,
    val enabledAutomations: Int = 0
)

data class SettingsUiState(
    val maskedTextKey: String = "Not set",
    val maskedVoiceKey: String = "Not set",
    val hasTextKey: Boolean = false,
    val hasVoiceKey: Boolean = false,
    val isTestingTextModel: Boolean = false,
    val textTestResult: String? = null,
    val textTestSuccess: Boolean? = null,
    val isTestingVoiceModel: Boolean = false,
    val voiceTestResult: String? = null,
    val voiceTestSuccess: Boolean? = null,
    val permissionAudit: List<PermissionAuditItem> = emptyList(),
    val isBusy: Boolean = false,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val firestoreRepository: FirestoreRepository,
    private val guestLocalChatRepository: GuestLocalChatRepository,
    private val geminiTextService: GeminiTextService,
    private val geminiLiveService: GeminiLiveService,
    private val voicePreviewPlayer: VoicePreviewPlayer,
    private val wakeWordProfileStore: WakeWordProfileStore,
    private val multiPersonWakeRepository: MultiPersonWakeRepository,
    private val smartVoiceController: SmartVoiceSessionController,
    private val networkMonitor: NetworkMonitor,
    private val okHttpClient: OkHttpClient,
    private val personalityModeManager: PersonalityModeManager,
    private val apiKeyCloudSyncManager: ApiKeyCloudSyncManager,
    reminderRepository: ReminderRepository,
    alarmTimerRepository: AlarmTimerRepository,
    automationRepository: AutomationRepository,
    agentTaskRepository: AgentTaskRepository
) : ViewModel() {

    private val _userId = MutableStateFlow<String?>(null)
    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    val apiKeySyncStatus: StateFlow<ApiKeySyncUiStatus> = apiKeyCloudSyncManager.syncStatus

    private val askedPermissions = mutableSetOf<String>()

    val voicePreviewState: StateFlow<VoicePreviewState> = voicePreviewPlayer.state
    val wakeProfile: StateFlow<EnrolledSpeakerProfile?> = wakeWordProfileStore.profileFlow
    val enrolledSpeakerCount: StateFlow<Int> = multiPersonWakeRepository.state
        .map { state -> state.persons.count { it.isEligibleForMatching } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = multiPersonWakeRepository.persons.count { it.isEligibleForMatching }
        )
    val wakeListenerState: StateFlow<WakeListenerState> = VoiceForegroundBridge.wakeListenerState
    val lastWakeVerification: StateFlow<WakeVerificationResult?> = VoiceForegroundBridge.lastVerificationResult
    val isOrbOverlayVisible: StateFlow<Boolean> = VoiceForegroundBridge.isOrbOverlayVisible

    val agentOverview: StateFlow<AgentOverviewCounts> = combine(
        agentTaskRepository.itemsFlow,
        reminderRepository.remindersFlow,
        alarmTimerRepository.itemsFlow,
        automationRepository.rulesFlow
    ) { items, reminders, alarms, rules ->
        AgentOverviewCounts(
            pendingTasks = items.count { it.type == AgentItemType.TASK && !it.completed },
            savedNotes = items.count { it.type == AgentItemType.NOTE },
            activeReminders = reminders.count { it.active },
            activeAlarms = alarms.count { it.active },
            enabledAutomations = rules.count { it.enabled }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AgentOverviewCounts()
    )

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AppSettings()
        )

    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = true
        )

    val isGuest: StateFlow<Boolean> = _userId
        .map { it == AppSettings.GUEST_UID }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = false
        )

    val userProfile: StateFlow<UserProfile?> = _userId
        .flatMapLatest { uid ->
            if (uid.isNullOrBlank() || uid == AppSettings.GUEST_UID) flowOf(null)
            else firestoreRepository.observeUserProfile(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Error observing profile in settings", firestoreError ?: error)
                    emit(null)
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    init {
        refreshMaskedKeys()
        refreshPermissionAudit()
        viewModelScope.launch {
            apiKeyCloudSyncManager.localKeysVersion.collect {
                refreshMaskedKeys()
            }
        }
    }

    fun bindUser(userId: String) {
        if (_userId.value != userId) {
            _userId.value = userId
        }
        apiKeyCloudSyncManager.bindAuthenticatedUser(userId)
        refreshMaskedKeys()
    }

    fun refreshPermissionAudit(customContext: Context = context) {
        val audit = PermissionInspector.inspectAll(customContext, askedPermissions)
        _uiState.update { it.copy(permissionAudit = audit) }
    }

    fun markPermissionRequested(permission: String) {
        askedPermissions.add(permission)
    }

    fun refreshMaskedKeys() {
        viewModelScope.launch {
            val textKey = settingsRepository.getDecryptedTextApiKey()
            val voiceKey = settingsRepository.getDecryptedVoiceApiKey()
            _uiState.update {
                it.copy(
                    maskedTextKey = ApiKeyValidator.maskKey(textKey),
                    maskedVoiceKey = ApiKeyValidator.maskKey(voiceKey),
                    hasTextKey = textKey.isNotBlank(),
                    hasVoiceKey = voiceKey.isNotBlank()
                )
            }
        }
    }

    fun clearNotices() {
        _uiState.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }

    private var lastSyncedRemoteProfileSignature: String? = null

    fun updateTextModelConfig(
        modelId: String,
        customModelId: String,
        useCustomModel: Boolean,
        temperature: Float,
        maxOutputTokens: Int
    ) {
        viewModelScope.launch {
            settingsRepository.updateTextModelConfig(
                modelId = modelId,
                customModelId = customModelId,
                useCustomModel = useCustomModel,
                temperature = temperature,
                maxOutputTokens = maxOutputTokens
            )
            val effectiveModel = if (useCustomModel && customModelId.isNotBlank()) {
                customModelId.trim()
            } else {
                ModelCatalog.normalizeTextModelId(modelId)
            }
            _userId.value?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }?.let { uid ->
                firestoreRepository.updateUserProfile(
                    userId = uid,
                    preferredTextModelId = effectiveModel
                )
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = "Text model preferences saved and linked to profile.",
                    errorMessage = null
                )
            }
        }
    }

    fun updateVoiceModelConfig(
        voiceModelId: String,
        customVoiceModelId: String,
        useCustomVoiceModel: Boolean,
        voicePreset: MyraVoicePreset,
        vadSensitivity: VadSensitivityLevel,
        interruptionEnabled: Boolean,
        autoGainControl: Boolean
    ) {
        viewModelScope.launch {
            settingsRepository.updateVoiceConfig(
                voiceModelId = voiceModelId,
                customVoiceModelId = customVoiceModelId,
                useCustomVoiceModel = useCustomVoiceModel,
                voicePreset = voicePreset,
                vadSensitivity = vadSensitivity,
                interruptionEnabled = interruptionEnabled,
                autoGainControl = autoGainControl
            )
            val effectiveVoiceModel = if (useCustomVoiceModel && customVoiceModelId.isNotBlank()) {
                customVoiceModelId.trim()
            } else {
                voiceModelId.ifBlank { ModelCatalog.DEFAULT_LIVE_MODEL }
            }
            _userId.value?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }?.let { uid ->
                firestoreRepository.updateUserProfile(
                    userId = uid,
                    voiceName = voicePreset.apiVoiceName,
                    preferredVoiceModelId = effectiveVoiceModel
                )
                firestoreRepository.syncVoicePreferences(uid, settingsRepository.settingsFlow.first())
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = "Voice model preferences saved and linked to profile.",
                    errorMessage = null
                )
            }
        }
    }

    fun setImageModelId(modelId: String) {
        val clean = modelId.trim().ifBlank { ModelCatalog.DEFAULT_IMAGE_MODEL }
        viewModelScope.launch {
            settingsRepository.setImageModelId(clean)
            _userId.value?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }?.let { uid ->
                firestoreRepository.updateUserProfile(
                    userId = uid,
                    preferredImageModelId = clean
                )
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = "Image model set to ${ModelCatalog.displayLabelForModel(clean)} and linked to profile.",
                    errorMessage = null
                )
            }
        }
    }

    fun setCallForYouName(rawName: String) {
        val clean = rawName.trim()
        val error = ProfileValidator.validateCallForYouName(clean)
        if (error != null) {
            _uiState.update { it.copy(errorMessage = error, feedbackMessage = null) }
            return
        }
        viewModelScope.launch {
            settingsRepository.setCallForYouName(clean)
            _userId.value?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }?.let { uid ->
                firestoreRepository.updateUserProfile(
                    userId = uid,
                    callForYouName = clean
                )
            }
            val effectiveLabel = clean.ifBlank { "Boss (default)" }
            _uiState.update {
                it.copy(
                    feedbackMessage = "MYRA will now call you \"$effectiveLabel\" across voice & chat.",
                    errorMessage = null
                )
            }
        }
    }

    fun syncFromRemoteProfile(profile: UserProfile?) {
        if (profile == null) {
            lastSyncedRemoteProfileSignature = null
            return
        }
        val signature = listOf(
            profile.effectiveUid,
            profile.callForYouName.trim(),
            profile.preferredTextModelId.trim(),
            profile.preferredVoiceModelId.trim(),
            profile.preferredImageModelId.trim()
        ).joinToString("|")
        if (signature == lastSyncedRemoteProfileSignature) return
        lastSyncedRemoteProfileSignature = signature

        viewModelScope.launch {
            val current = settingsRepository.settingsFlow.first()
            val remoteCall = profile.callForYouName.trim()
            if (remoteCall != current.callForYouName.trim() && remoteCall.isNotEmpty()) {
                settingsRepository.setCallForYouName(remoteCall)
            }
            val remoteText = profile.preferredTextModelId.trim()
            if (remoteText.isNotEmpty() && !current.useCustomTextModel && remoteText != current.textModelId) {
                val isKnown = ModelCatalog.textModels.any { it.id == remoteText }
                settingsRepository.setActiveTextModel(remoteText, isCustom = !isKnown)
            }
            val remoteVoice = profile.preferredVoiceModelId.trim()
            if (remoteVoice.isNotEmpty() && !current.useCustomVoiceModel && remoteVoice != current.voiceModelId) {
                val isKnown = ModelCatalog.voiceModels.any { it.id == remoteVoice }
                settingsRepository.updateVoiceConfig(
                    voiceModelId = if (isKnown) remoteVoice else current.voiceModelId,
                    customVoiceModelId = if (isKnown) current.customVoiceModelId else remoteVoice,
                    useCustomVoiceModel = !isKnown,
                    voicePreset = current.voicePreset,
                    vadSensitivity = current.vadSensitivity,
                    interruptionEnabled = current.interruptionEnabled,
                    autoGainControl = current.autoGainControl
                )
            }
            val remoteImage = profile.preferredImageModelId.trim()
            if (remoteImage.isNotEmpty() && remoteImage != current.imageModelId) {
                settingsRepository.setImageModelId(remoteImage)
            }
        }
    }

    fun selectVoiceOption(voice: VoiceOption) {
        viewModelScope.launch {
            settingsRepository.setSelectedVoiceName(voice.apiVoiceName)
            _userId.value?.let { uid ->
                firestoreRepository.updateUserProfile(userId = uid, voiceName = voice.apiVoiceName)
                firestoreRepository.syncVoicePreferences(uid, settingsRepository.settingsFlow.first())
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = "Voice switched to ${voice.displayName} (${voice.category.label}).",
                    errorMessage = null
                )
            }
        }
    }

    fun previewVoiceOption(voice: VoiceOption) {
        val current = settings.value
        voicePreviewPlayer.previewVoice(
            voice = voice,
            modelId = current.activeVoiceModel,
            language = current.voiceLanguageSettings.defaultLanguage,
            outputVolume = current.voiceOutputVolume
        )
    }

    fun stopVoicePreview() {
        voicePreviewPlayer.stop()
    }

    fun clearVoicePreviewError() {
        voicePreviewPlayer.clearError()
    }

    fun updateVoiceLanguageSettings(config: VoiceLanguageSettings) {
        viewModelScope.launch {
            settingsRepository.updateVoiceLanguageSettings(config)
            _userId.value?.let { uid ->
                firestoreRepository.updateUserProfile(userId = uid, preferredLanguage = config.defaultLanguage)
                firestoreRepository.syncVoicePreferences(uid, settingsRepository.settingsFlow.first())
            }
            _uiState.update {
                it.copy(feedbackMessage = "Voice language updated to ${config.defaultLanguage}.")
            }
        }
    }

    fun updateVoiceAudioPreferences(
        speakingSpeed: Float,
        outputVolume: Float,
        micSensitivityGain: Float,
        audioQuality: AudioQualityPreference,
        vadSensitivity: VadSensitivityLevel,
        interruptionEnabled: Boolean,
        autoGainControl: Boolean,
        noiseSuppressionEnabled: Boolean,
        echoCancellationEnabled: Boolean,
        backgroundListeningEnabled: Boolean,
        wakePhraseEnabled: Boolean
    ) {
        viewModelScope.launch {
            settingsRepository.updateVoiceAudioPreferences(
                speakingSpeed = speakingSpeed,
                outputVolume = outputVolume,
                micSensitivityGain = micSensitivityGain,
                audioQuality = audioQuality,
                vadSensitivity = vadSensitivity,
                interruptionEnabled = interruptionEnabled,
                autoGainControl = autoGainControl,
                noiseSuppressionEnabled = noiseSuppressionEnabled,
                echoCancellationEnabled = echoCancellationEnabled,
                backgroundListeningEnabled = backgroundListeningEnabled,
                wakePhraseEnabled = wakePhraseEnabled
            )
            _userId.value?.let { uid ->
                val latest = settingsRepository.settingsFlow.first()
                firestoreRepository.syncVoicePreferences(uid, latest)
                firestoreRepository.syncPermissionPreferences(uid, latest)
            }
            _uiState.update { it.copy(feedbackMessage = "Voice speed and audio settings updated.") }
        }
    }

    fun saveEnrolledWakeProfile(profile: EnrolledSpeakerProfile, enableAlwaysOn: Boolean) {
        viewModelScope.launch {
            wakeWordProfileStore.saveProfile(profile)
            val current = settings.value
            if (enableAlwaysOn) {
                smartVoiceController.activateEchoCooldown(950L)
                settingsRepository.setWakeWordAlwaysOnEnabled(true)
                com.example.voice.audio.WakeWordWatchdogWorker.schedulePeriodic(context)
            }
            BackgroundVoiceService.syncBackgroundState(context)
            if (enableAlwaysOn) {
                WakeWordSoundEffects.playConnectChimeAsync(
                    context = context,
                    outputVolume = current.voiceOutputVolume,
                    enabled = current.wakeWordSoundEffectsEnabled
                )
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = "Voiceprint saved (${profile.myraSamples.size} × 'Myra' + ${profile.heyMyraSamples.size} × 'Hey Myra')." +
                        if (enableAlwaysOn) " Always-on wake word is armed." else "",
                    errorMessage = null
                )
            }
        }
    }

    fun clearWakeProfile() {
        viewModelScope.launch {
            val wasEnabled = settings.value.wakeWordAlwaysOnEnabled
            val current = settings.value
            wakeWordProfileStore.clearProfile()
            settingsRepository.setWakeWordAlwaysOnEnabled(false)
            if (!current.backgroundOrbEnabled) {
                com.example.voice.audio.WakeWordWatchdogWorker.cancelPeriodic(context)
            }
            BackgroundVoiceService.syncBackgroundState(context)
            if (wasEnabled) {
                WakeWordSoundEffects.playDisconnectChimeAsync(
                    context = context,
                    outputVolume = current.voiceOutputVolume,
                    enabled = current.wakeWordSoundEffectsEnabled
                )
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = "Enrolled wake-word voiceprint cleared.",
                    errorMessage = null
                )
            }
        }
    }

    fun setWakeWordAlwaysOnEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val hasEnrolled = multiPersonWakeRepository.hasAnyEnrolledPerson() ||
                wakeWordProfileStore.currentProfile()?.isComplete == true
            if (enabled && !hasEnrolled) {
                _uiState.update {
                    it.copy(
                        errorMessage = "Please add and enroll at least one person's voice profile first.",
                        feedbackMessage = null
                    )
                }
                return@launch
            }
            val current = settings.value
            if (enabled) {
                smartVoiceController.activateEchoCooldown(950L)
                com.example.voice.audio.WakeWordWatchdogWorker.schedulePeriodic(context)
            } else if (!current.backgroundOrbEnabled) {
                com.example.voice.audio.WakeWordWatchdogWorker.cancelPeriodic(context)
            }
            settingsRepository.setWakeWordAlwaysOnEnabled(enabled)
            BackgroundVoiceService.syncBackgroundState(context)
            if (enabled) {
                WakeWordSoundEffects.playConnectChimeAsync(
                    context = context,
                    outputVolume = current.voiceOutputVolume,
                    enabled = current.wakeWordSoundEffectsEnabled
                )
            } else {
                WakeWordSoundEffects.playDisconnectChimeAsync(
                    context = context,
                    outputVolume = current.voiceOutputVolume,
                    enabled = current.wakeWordSoundEffectsEnabled
                )
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = if (enabled) {
                        "Background wake-word active ('Hey Myra' / 'মায়রা') with speaker verification."
                    } else {
                        "Background wake-word paused."
                    },
                    errorMessage = null
                )
            }
        }
    }

    fun setWakeWordSoundEffectsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWakeWordSoundEffectsEnabled(enabled)
            if (enabled) {
                smartVoiceController.activateEchoCooldown(900L)
                WakeWordSoundEffects.playConnectChimeAsync(
                    context = context,
                    outputVolume = settings.value.voiceOutputVolume,
                    enabled = true
                )
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = if (enabled) {
                        "Wake word connect & disconnect sounds enabled."
                    } else {
                        "Wake word connect & disconnect sounds muted."
                    },
                    errorMessage = null
                )
            }
        }
    }

    fun setRequireSpeakerVerification(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setRequireSpeakerVerification(enabled)
            _uiState.update {
                it.copy(
                    feedbackMessage = if (enabled) {
                        "Strict speaker verification enabled before MYRA activates."
                    } else {
                        "Standard wake verification sensitivity selected."
                    },
                    errorMessage = null
                )
            }
        }
    }

    fun setBackgroundOrbEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBackgroundOrbEnabled(enabled)
            if (enabled) {
                com.example.voice.audio.WakeWordWatchdogWorker.schedulePeriodic(context)
            } else if (!settings.value.wakeWordAlwaysOnEnabled) {
                com.example.voice.audio.WakeWordWatchdogWorker.cancelPeriodic(context)
            }
            BackgroundVoiceService.syncBackgroundState(context)
            _uiState.update {
                it.copy(
                    feedbackMessage = if (enabled) {
                        "Floating MYRA background orb enabled."
                    } else {
                        "Floating MYRA background orb hidden."
                    },
                    errorMessage = null
                )
            }
        }
    }

    fun syncBackgroundServicesIfNeeded() {
        viewModelScope.launch {
            if (VoiceForegroundBridge.isBackgroundManuallyPaused.value) return@launch
            val current = settingsRepository.settingsFlow.first()
            val wantsOrb = current.backgroundOrbEnabled &&
                android.provider.Settings.canDrawOverlays(context)
            val wantsWake = current.wakeWordAlwaysOnEnabled &&
                (multiPersonWakeRepository.hasAnyEnrolledPerson() ||
                    wakeWordProfileStore.currentProfile()?.isComplete == true)
            if (wantsOrb || wantsWake) {
                com.example.voice.audio.WakeWordWatchdogWorker.schedulePeriodic(context)
                BackgroundVoiceService.syncBackgroundState(context)
            } else {
                com.example.voice.audio.WakeWordWatchdogWorker.cancelPeriodic(context)
            }
        }
    }

    fun updateVoiceBehavior(config: VoiceBehaviorConfig, feedback: String = "Voice personality & prompt saved.") {
        viewModelScope.launch {
            settingsRepository.updateVoiceBehaviorConfig(config)
            _userId.value?.let { uid ->
                firestoreRepository.syncVoicePreferences(uid, settingsRepository.settingsFlow.first())
            }
            _uiState.update { it.copy(feedbackMessage = feedback, errorMessage = null) }
        }
    }

    fun applyVoicePromptTemplate(template: VoicePromptTemplate) {
        val current = settings.value.voiceBehavior
        updateVoiceBehavior(
            config = current.copy(
                personality = template.personality,
                responseStyle = template.responseStyle,
                emotionalStyle = template.emotionalStyle,
                customPrompt = template.prompt
            ),
            feedback = "Applied '${template.name}' voice template."
        )
    }

    fun resetVoiceBehaviorToDefault() {
        updateVoiceBehavior(
            config = VoiceBehaviorConfig(),
            feedback = "Voice behavior and custom prompt reset to defaults."
        )
    }

    fun setPreferredLanguage(language: String) {
        viewModelScope.launch {
            settingsRepository.setPreferredLanguage(language)
            _userId.value?.let { uid ->
                firestoreRepository.updateUserProfile(userId = uid, preferredLanguage = language)
            }
            _uiState.update { it.copy(feedbackMessage = "Language updated to $language.") }
        }
    }

    fun setPersonalityMode(mode: PersonalityMode) {
        viewModelScope.launch {
            val result = personalityModeManager.activateMode(mode, explicitUserAction = true)
            _userId.value?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }?.let { uid ->
                val latest = settingsRepository.settingsFlow.first()
                firestoreRepository.updateUserProfile(
                    userId = uid,
                    personality = BehaviorProfileRepository.toCompatibleAiPersonality(mode).name,
                    personalityMode = mode.name
                )
                firestoreRepository.syncVoicePreferences(uid, latest)
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = result.message,
                    errorMessage = null
                )
            }
        }
    }

    fun setPersonality(personality: AiPersonality) {
        setPersonalityMode(BehaviorProfileRepository.migrateLegacy(personality.name, null))
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(themeMode)
        }
    }

    fun setSocialAutomationPolicy(
        autoPublishEnabled: Boolean? = null,
        confirmPublicActions: Boolean? = null
    ) {
        viewModelScope.launch {
            settingsRepository.setSocialAutomationPolicy(
                autoPublishEnabled = autoPublishEnabled,
                confirmPublicActions = confirmPublicActions
            )
            _uiState.update {
                it.copy(
                    feedbackMessage = "Voice social publishing policy updated.",
                    errorMessage = null
                )
            }
        }
    }

    fun updateChatBehavior(
        streamingEnabled: Boolean,
        markdownEnabled: Boolean,
        hapticFeedback: Boolean,
        saveVoiceTranscripts: Boolean
    ) {
        viewModelScope.launch {
            settingsRepository.updateChatBehavior(
                streamingEnabled = streamingEnabled,
                markdownEnabled = markdownEnabled,
                hapticFeedback = hapticFeedback,
                saveVoiceTranscripts = saveVoiceTranscripts
            )
        }
    }

    fun setDailyBriefingNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDailyBriefingNotificationsEnabled(enabled)
            if (enabled) {
                DailyBriefingWorker.schedulePeriodic(context)
            } else {
                DailyBriefingWorker.cancelPeriodic(context)
            }
            _uiState.update {
                it.copy(
                    feedbackMessage = if (enabled) {
                        "Morning agenda briefing notifications enabled (8:30 AM)."
                    } else {
                        "Morning agenda briefing notifications paused."
                    },
                    errorMessage = null
                )
            }
        }
    }

    fun setLowBatteryAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setLowBatteryAlertConfig(enabled = enabled)
            if (enabled) {
                BatteryMonitorWorker.schedulePeriodic(context)
            } else {
                BatteryMonitorWorker.cancelPeriodic(context)
            }
            val threshold = settings.value.lowBatteryThresholdPercent
            _uiState.update {
                it.copy(
                    feedbackMessage = if (enabled) {
                        "Low-battery background monitor enabled (alerts below $threshold%)."
                    } else {
                        "Low-battery background alerts paused."
                    },
                    errorMessage = null
                )
            }
        }
    }

    fun setTextRoutingMode(mode: ApiRoutingMode) {
        viewModelScope.launch {
            val current = settings.value
            if (mode == ApiRoutingMode.CUSTOM_USER_KEY &&
                settingsRepository.getDecryptedTextApiKey().isBlank()
            ) {
                _uiState.update {
                    it.copy(errorMessage = "Add a personal Text API key first before switching to BYOK mode.")
                }
                return@launch
            }
            settingsRepository.setRoutingModes(mode, current.voiceRoutingMode)
            apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
            _uiState.update { it.copy(feedbackMessage = "Text routing set to ${mode.label}.", errorMessage = null) }
        }
    }

    fun setVoiceRoutingMode(mode: ApiRoutingMode) {
        viewModelScope.launch {
            val current = settings.value
            if (mode == ApiRoutingMode.CUSTOM_USER_KEY &&
                settingsRepository.getDecryptedVoiceApiKey().isBlank()
            ) {
                _uiState.update {
                    it.copy(errorMessage = "Add a personal Voice API key first before switching to BYOK mode.")
                }
                return@launch
            }
            settingsRepository.setRoutingModes(current.textRoutingMode, mode)
            apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
            _uiState.update { it.copy(feedbackMessage = "Voice routing set to ${mode.label}.", errorMessage = null) }
        }
    }

    fun saveTextApiKey(rawKey: String) {
        val check = ApiKeyValidator.validateFormat(rawKey, allowOpenRouter = true)
        if (!check.isValid) {
            _uiState.update { it.copy(errorMessage = check.message, feedbackMessage = null) }
            return
        }
        viewModelScope.launch {
            runCatching {
                settingsRepository.saveTextApiKey(rawKey, KeyHealthStatus.VALID_FORMAT)
                val current = settingsRepository.settingsFlow.first()
                settingsRepository.setRoutingModes(ApiRoutingMode.CUSTOM_USER_KEY, current.voiceRoutingMode)
                apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
            }.onSuccess {
                refreshMaskedKeys()
                val syncedToCloud = _userId.value?.let { it != AppSettings.GUEST_UID } == true &&
                    settings.value.apiKeyCloudSyncEnabled &&
                    networkMonitor.isOnlineNow()
                _uiState.update {
                    it.copy(
                        feedbackMessage = if (syncedToCloud) {
                            "Text API key encrypted, activated (BYOK), and synced to Firebase."
                        } else {
                            "Text API key encrypted, saved, and activated for Text Chat (BYOK)."
                        },
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        errorMessage = err.toFriendlyMessage("Could not save Text API key."),
                        feedbackMessage = null
                    )
                }
            }
        }
    }

    fun saveVoiceApiKey(rawKey: String) {
        val check = ApiKeyValidator.validateFormat(rawKey)
        if (!check.isValid) {
            _uiState.update { it.copy(errorMessage = check.message, feedbackMessage = null) }
            return
        }
        viewModelScope.launch {
            runCatching {
                settingsRepository.saveVoiceApiKey(rawKey, KeyHealthStatus.VALID_FORMAT)
                val current = settingsRepository.settingsFlow.first()
                settingsRepository.setRoutingModes(current.textRoutingMode, ApiRoutingMode.CUSTOM_USER_KEY)
                apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
            }.onSuccess {
                refreshMaskedKeys()
                val syncedToCloud = _userId.value?.let { it != AppSettings.GUEST_UID } == true &&
                    settings.value.apiKeyCloudSyncEnabled &&
                    networkMonitor.isOnlineNow()
                _uiState.update {
                    it.copy(
                        feedbackMessage = if (syncedToCloud) {
                            "Voice API key encrypted, activated (BYOK), and synced to Firebase."
                        } else {
                            "Voice API key encrypted, saved, and activated for MYRA Live (BYOK)."
                        },
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        errorMessage = err.toFriendlyMessage("Could not save Voice API key."),
                        feedbackMessage = null
                    )
                }
            }
        }
    }

    fun removeTextApiKey() {
        viewModelScope.launch {
            settingsRepository.clearTextApiKey()
            apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
            refreshMaskedKeys()
            _uiState.update {
                it.copy(
                    feedbackMessage = "Text API key removed. Switched back to Firebase AI Logic.",
                    textTestResult = null,
                    textTestSuccess = null,
                    errorMessage = null
                )
            }
        }
    }

    fun removeVoiceApiKey() {
        viewModelScope.launch {
            settingsRepository.clearVoiceApiKey()
            apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
            refreshMaskedKeys()
            _uiState.update {
                it.copy(
                    feedbackMessage = "Voice API key removed. Switched back to Firebase AI Logic.",
                    voiceTestResult = null,
                    voiceTestSuccess = null,
                    errorMessage = null
                )
            }
        }
    }

    fun setApiKeyCloudSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val uid = _userId.value
            if (uid == null || uid == AppSettings.GUEST_UID) {
                _uiState.update {
                    it.copy(errorMessage = "Sign in with Google to enable Firebase API key sync.")
                }
                return@launch
            }
            apiKeyCloudSyncManager.setCloudSyncEnabled(uid, enabled).fold(
                onSuccess = {
                    refreshMaskedKeys()
                    _uiState.update {
                        it.copy(
                            feedbackMessage = if (enabled) {
                                "Firebase API key sync enabled."
                            } else {
                                "Firebase API key sync paused."
                            },
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.toFriendlyMessage("Could not update sync setting."))
                    }
                }
            )
        }
    }

    fun syncApiKeysNow() {
        viewModelScope.launch {
            val uid = _userId.value
            if (uid == null || uid == AppSettings.GUEST_UID) {
                _uiState.update {
                    it.copy(errorMessage = "Sign in with Google to sync API keys with Firebase.")
                }
                return@launch
            }
            if (!networkMonitor.isOnlineNow()) {
                _uiState.update {
                    it.copy(errorMessage = "You are offline. Reconnect to sync API keys with Firebase.")
                }
                return@launch
            }
            apiKeyCloudSyncManager.syncNow(uid).fold(
                onSuccess = {
                    refreshMaskedKeys()
                    _uiState.update {
                        it.copy(
                            feedbackMessage = apiKeyCloudSyncManager.syncStatus.value.statusDetail
                                .ifBlank { "API keys synced with Firebase." },
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.toFriendlyMessage("Firebase API key sync failed."))
                    }
                }
            )
        }
    }

    fun deleteCloudApiKeyBackup() {
        viewModelScope.launch {
            val uid = _userId.value
            if (uid == null || uid == AppSettings.GUEST_UID) {
                _uiState.update {
                    it.copy(errorMessage = "Sign in with Google to manage cloud backups.")
                }
                return@launch
            }
            apiKeyCloudSyncManager.deleteCloudBackup(uid).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            feedbackMessage = "Cloud API key backup deleted from Firebase. Local keys remain intact.",
                            errorMessage = null
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.toFriendlyMessage("Failed to delete cloud backup."))
                    }
                }
            )
        }
    }

    fun testTextConnection() {
        if (!networkMonitor.isOnlineNow()) {
            _uiState.update {
                it.copy(
                    textTestSuccess = false,
                    textTestResult = "You are offline. Reconnect to test the model connection."
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingTextModel = true, textTestResult = null) }
            val current = settings.value
            val customKey = settingsRepository.getDecryptedTextApiKey()
            if (current.textRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY && customKey.isNotBlank()) {
                val res = ApiKeyValidator.testTextKey(okHttpClient, customKey, current.activeTextModel)
                settingsRepository.updateTextKeyStatus(
                    if (res.isValid) KeyHealthStatus.VERIFIED else KeyHealthStatus.INVALID
                )
                apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
                _uiState.update {
                    it.copy(
                        isTestingTextModel = false,
                        textTestSuccess = res.isValid,
                        textTestResult = res.message
                    )
                }
            } else {
                val res = geminiTextService.testFirebaseConnection(current.activeTextModel)
                _uiState.update {
                    it.copy(
                        isTestingTextModel = false,
                        textTestSuccess = res.isSuccess,
                        textTestResult = res.fold(
                            onSuccess = { msg -> msg },
                            onFailure = { err -> err.toFriendlyMessage("Text connection failed.") }
                        )
                    )
                }
            }
        }
    }

    fun testStoredTextKey() {
        if (!networkMonitor.isOnlineNow()) {
            _uiState.update { it.copy(errorMessage = "Internet connection required to validate API key.") }
            return
        }
        viewModelScope.launch {
            val key = settingsRepository.getDecryptedTextApiKey()
            if (key.isBlank()) {
                _uiState.update { it.copy(errorMessage = "No personal Text API key is saved yet.") }
                return@launch
            }
            _uiState.update { it.copy(isTestingTextModel = true, errorMessage = null) }
            val res = ApiKeyValidator.testTextKey(okHttpClient, key, settings.value.activeTextModel)
            settingsRepository.updateTextKeyStatus(
                if (res.isValid) KeyHealthStatus.VERIFIED else KeyHealthStatus.INVALID
            )
            apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
            _uiState.update {
                it.copy(
                    isTestingTextModel = false,
                    textTestSuccess = res.isValid,
                    textTestResult = res.message,
                    feedbackMessage = if (res.isValid) res.message else null,
                    errorMessage = if (!res.isValid) res.message else null
                )
            }
        }
    }

    fun testVoiceConnection() {
        if (!networkMonitor.isOnlineNow()) {
            _uiState.update {
                it.copy(
                    voiceTestSuccess = false,
                    voiceTestResult = "You are offline. Reconnect to test MYRA Live."
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingVoiceModel = true, voiceTestResult = null) }
            val current = settings.value
            val customVoiceKey = settingsRepository.getDecryptedVoiceApiKey()
            if (current.voiceRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY && customVoiceKey.isNotBlank()) {
                val res = ApiKeyValidator.testGeminiRestKey(okHttpClient, customVoiceKey, current.activeVoiceModel)
                settingsRepository.updateVoiceKeyStatus(
                    if (res.isValid) KeyHealthStatus.VERIFIED else KeyHealthStatus.INVALID
                )
                apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
                _uiState.update {
                    it.copy(
                        isTestingVoiceModel = false,
                        voiceTestSuccess = res.isValid,
                        voiceTestResult = res.message
                    )
                }
            } else {
                val res = geminiLiveService.testLiveConnection(current.activeVoiceModel)
                _uiState.update {
                    it.copy(
                        isTestingVoiceModel = false,
                        voiceTestSuccess = res.isSuccess,
                        voiceTestResult = res.fold(
                            onSuccess = { msg -> msg },
                            onFailure = { err -> err.toFriendlyMessage("MYRA Live connection test failed.") }
                        )
                    )
                }
            }
        }
    }

    fun testStoredVoiceKey() {
        if (!networkMonitor.isOnlineNow()) {
            _uiState.update { it.copy(errorMessage = "Internet connection required to validate Voice API key.") }
            return
        }
        viewModelScope.launch {
            val key = settingsRepository.getDecryptedVoiceApiKey()
            if (key.isBlank()) {
                _uiState.update { it.copy(errorMessage = "No personal Voice API key is saved yet.") }
                return@launch
            }
            _uiState.update { it.copy(isTestingVoiceModel = true, errorMessage = null) }
            val res = ApiKeyValidator.testGeminiRestKey(okHttpClient, key, settings.value.activeVoiceModel)
            settingsRepository.updateVoiceKeyStatus(
                if (res.isValid) KeyHealthStatus.VERIFIED else KeyHealthStatus.INVALID
            )
            apiKeyCloudSyncManager.pushLocalKeysIfEnabled(_userId.value)
            _uiState.update {
                it.copy(
                    isTestingVoiceModel = false,
                    voiceTestSuccess = res.isValid,
                    voiceTestResult = res.message,
                    feedbackMessage = if (res.isValid) res.message else null,
                    errorMessage = if (!res.isValid) res.message else null
                )
            }
        }
    }

    fun updateDisplayName(newName: String) {
        val uid = _userId.value ?: return
        val clean = newName.trim()
        if (clean.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Display name cannot be empty.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            if (uid == AppSettings.GUEST_UID) {
                settingsRepository.setGuestDisplayName(clean)
                _uiState.update { it.copy(isBusy = false, feedbackMessage = "Guest display name updated.") }
                return@launch
            }
            firestoreRepository.updateUserProfile(userId = uid, displayName = clean).fold(
                onSuccess = {
                    _uiState.update { it.copy(isBusy = false, feedbackMessage = "Profile updated.") }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.toFriendlyMessage("Could not update profile.")
                        )
                    }
                }
            )
        }
    }

    fun clearAllChatHistory() {
        val uid = _userId.value ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, errorMessage = null) }
            if (uid == AppSettings.GUEST_UID) {
                guestLocalChatRepository.clearAll()
                _uiState.update {
                    it.copy(isBusy = false, feedbackMessage = "All local guest conversations deleted.")
                }
                return@launch
            }
            firestoreRepository.clearAllConversations(uid).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(isBusy = false, feedbackMessage = "All cloud conversations deleted.")
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            errorMessage = err.toFriendlyMessage("Failed to clear history.")
                        )
                    }
                }
            )
        }
    }

    fun wipeLocalVaultAndPreferences() {
        viewModelScope.launch {
            settingsRepository.clearAllLocalCredentialsAndSettings()
            settingsRepository.setOnboardingLocalCompleted(true)
            refreshMaskedKeys()
            _uiState.update {
                it.copy(
                    feedbackMessage = "Local API keys wiped & settings reset to defaults.",
                    errorMessage = null
                )
            }
        }
    }

    fun upgradeGuestWithGoogle(
        activityContext: Context,
        credentialManager: CredentialManager
    ) {
        _uiState.update { it.copy(isBusy = true, errorMessage = null) }
        onGoogleSignInClicked(
            context = activityContext,
            credentialManager = credentialManager,
            onAuthSuccess = {
                viewModelScope.launch {
                    settingsRepository.setGuestMode(false)
                    _uiState.update {
                        it.copy(
                            isBusy = false,
                            feedbackMessage = "Signed in with Google."
                        )
                    }
                }
            },
            onAuthError = { msg ->
                _uiState.update { it.copy(isBusy = false, errorMessage = msg) }
            },
            scope = viewModelScope,
            onAuthCancelled = {
                _uiState.update {
                    it.copy(
                        isBusy = false,
                        errorMessage = "Google Sign-In was cancelled. Tap Sign in with Google again or verify a Google account is active on this device."
                    )
                }
            }
        )
    }

    fun signOutUser(credentialManager: CredentialManager, onSignOutComplete: () -> Unit = {}) {
        voicePreviewPlayer.stop()
        geminiLiveService.endSession()
        geminiLiveService.clearTranscripts()
        val wasGuest = _userId.value == AppSettings.GUEST_UID
        _userId.value = null
        apiKeyCloudSyncManager.unbindUser(isGuest = false)
        viewModelScope.launch {
            settingsRepository.setGuestMode(false)
            if (wasGuest) {
                onSignOutComplete()
            } else {
                signOut(
                    credentialManager = credentialManager,
                    scope = viewModelScope,
                    onSignOutComplete = onSignOutComplete
                )
            }
        }
    }

    override fun onCleared() {
        voicePreviewPlayer.stop()
        super.onCleared()
    }

    private companion object {
        const val TAG = "SettingsViewModel"
    }
}

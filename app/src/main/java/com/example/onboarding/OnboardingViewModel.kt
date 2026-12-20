package com.example.onboarding

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.toFriendlyMessage
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.SettingsRepository
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.AiPersonality
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.KeyHealthStatus
import com.example.domain.model.ModelCatalog
import com.example.domain.model.UserProfile
import com.example.gemini.GeminiLiveService
import com.example.gemini.GeminiTextService
import com.example.personality.BehaviorProfileRepository
import com.example.personality.PersonalityMode
import com.example.security.ApiKeyValidator
import com.example.voice.personality.VoiceLanguageSettings
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceCategory
import com.example.voice.selection.VoiceOption
import com.example.voice.selection.VoicePreviewPlayer
import com.example.voice.selection.VoicePreviewState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject

data class OnboardingUiState(
    val currentStep: Int = 0,
    val totalSteps: Int = 16,
    val displayName: String = "",
    val preferredLanguage: String = "English",
    val autoDetectLanguage: Boolean = true,
    val banglaEnglishMixedSpeech: Boolean = true,
    val selectedVoiceCategory: VoiceCategory = VoiceCategory.FEMALE,
    val selectedVoice: VoiceOption = VoiceCatalog.femaleVoices.first(),
    val selectedPersonalityMode: PersonalityMode = PersonalityMode.DEFAULT,
    val textModelId: String = ModelCatalog.DEFAULT_TEXT_MODEL,
    val voiceModelId: String = ModelCatalog.DEFAULT_LIVE_MODEL,
    val optionalApiKeyInput: String = "",
    val useCustomKey: Boolean = false,
    val isTestingText: Boolean = false,
    val textTestMessage: String? = null,
    val isTestingLive: Boolean = false,
    val liveTestMessage: String? = null,
    val micGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val bluetoothGranted: Boolean = false,
    val locationGranted: Boolean = false,
    val exactAlarmsGranted: Boolean = false,
    val deviceAdminGranted: Boolean = false,
    val defaultAssistantGranted: Boolean = false,
    val accessibilityGranted: Boolean = false,
    val dndAccessGranted: Boolean = false,
    val writeSettingsGranted: Boolean = false,
    val allFilesGranted: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val backgroundListeningOptIn: Boolean = false,
    val saveVoiceTranscripts: Boolean = true,
    val wakePhraseEnabled: Boolean = true,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val firestoreRepository: FirestoreRepository,
    private val settingsRepository: SettingsRepository,
    private val geminiTextService: GeminiTextService,
    private val geminiLiveService: GeminiLiveService,
    private val voicePreviewPlayer: VoicePreviewPlayer,
    private val okHttpClient: OkHttpClient
) : ViewModel() {

    private val _uiState = MutableStateFlow(OnboardingUiState())
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    val previewState: StateFlow<VoicePreviewState> = voicePreviewPlayer.state

    init {
        viewModelScope.launch {
            val saved = settingsRepository.settingsFlow.first()
            val resolvedVoice = VoiceCatalog.resolveVoice(saved.voiceName)
            _uiState.update { state ->
                state.copy(
                    currentStep = saved.onboardingStep.coerceIn(0, 15),
                    preferredLanguage = saved.voiceLanguageSettings.defaultLanguage,
                    autoDetectLanguage = saved.voiceLanguageSettings.autoDetectLanguage,
                    banglaEnglishMixedSpeech = saved.voiceLanguageSettings.banglaEnglishMixedSpeech,
                    selectedVoiceCategory = resolvedVoice.category,
                    selectedVoice = resolvedVoice,
                    selectedPersonalityMode = saved.personalityMode,
                    textModelId = saved.textModelId,
                    voiceModelId = saved.voiceModelId,
                    backgroundListeningOptIn = saved.backgroundListeningEnabled,
                    saveVoiceTranscripts = saved.saveVoiceTranscripts,
                    wakePhraseEnabled = saved.wakePhraseEnabled
                )
            }
            refreshOsPermissions()
        }
    }

    private var seededUserId: String? = null

    fun seedFromProfile(profile: UserProfile?, userId: String = "") {
        val effectiveId = profile?.userId ?: userId
        if (effectiveId.isNotBlank() && seededUserId != effectiveId) {
            seededUserId = effectiveId
            val resolvedVoice = profile?.let { VoiceCatalog.resolveVoice(it.voiceName) }
            _uiState.update { state ->
                state.copy(
                    currentStep = if (profile?.setupCompleted == false) 0 else state.currentStep,
                    displayName = profile?.displayName.orEmpty(),
                    preferredLanguage = profile?.preferredLanguage?.ifBlank { state.preferredLanguage }
                        ?: state.preferredLanguage,
                    selectedVoice = resolvedVoice ?: state.selectedVoice,
                    selectedVoiceCategory = resolvedVoice?.category ?: state.selectedVoiceCategory,
                    selectedPersonalityMode = profile?.resolvedPersonalityMode() ?: state.selectedPersonalityMode,
                    errorMessage = null
                )
            }
        }
    }

    fun refreshOsPermissions() {
        _uiState.update { state ->
            val alarmOk = PermissionInspector.canScheduleExactAlarms(context)
            val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            val batteryOk = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
            state.copy(
                micGranted = PermissionInspector.isMicGranted(context),
                notificationsGranted = PermissionInspector.isNotificationsGranted(context),
                bluetoothGranted = PermissionInspector.isBluetoothConnectGranted(context),
                locationGranted = PermissionInspector.isLocationGranted(context),
                exactAlarmsGranted = alarmOk,
                deviceAdminGranted = PermissionInspector.isDeviceAdminActive(context),
                defaultAssistantGranted = PermissionInspector.isDefaultAssistant(context),
                accessibilityGranted = PermissionInspector.isAccessibilityServiceEnabled(context),
                dndAccessGranted = PermissionInspector.isDndAccessGranted(context),
                writeSettingsGranted = android.provider.Settings.System.canWrite(context),
                allFilesGranted = PermissionInspector.isAllFilesAccessGranted(context),
                batteryUnrestricted = batteryOk
            )
        }
    }

    fun nextStep() {
        val next = (_uiState.value.currentStep + 1).coerceAtMost(15)
        setStep(next)
    }

    fun previousStep() {
        val prev = (_uiState.value.currentStep - 1).coerceAtLeast(0)
        setStep(prev)
    }

    fun setStep(step: Int) {
        val clamped = step.coerceIn(0, 15)
        voicePreviewPlayer.stop()
        _uiState.update { it.copy(currentStep = clamped, errorMessage = null) }
        viewModelScope.launch {
            settingsRepository.setOnboardingStep(clamped)
        }
    }

    fun updateDisplayName(name: String) {
        _uiState.update { it.copy(displayName = name) }
    }

    fun updateLanguage(language: String) {
        _uiState.update { it.copy(preferredLanguage = language) }
    }

    fun updateAutoDetectLanguage(enabled: Boolean) {
        _uiState.update { it.copy(autoDetectLanguage = enabled) }
    }

    fun updateBanglaEnglishMixed(enabled: Boolean) {
        _uiState.update { it.copy(banglaEnglishMixedSpeech = enabled) }
    }

    fun selectVoiceCategory(category: VoiceCategory) {
        _uiState.update { it.copy(selectedVoiceCategory = category) }
    }

    fun selectVoice(voice: VoiceOption) {
        _uiState.update {
            it.copy(
                selectedVoice = voice,
                selectedVoiceCategory = voice.category
            )
        }
    }

    fun previewVoice(voice: VoiceOption) {
        val state = _uiState.value
        voicePreviewPlayer.previewVoice(
            voice = voice,
            modelId = state.voiceModelId,
            language = state.preferredLanguage
        )
    }

    fun clearVoicePreviewError() {
        voicePreviewPlayer.clearError()
    }

    fun updatePersonalityMode(mode: PersonalityMode) {
        _uiState.update { it.copy(selectedPersonalityMode = mode) }
    }

    fun updateTextModel(modelId: String) {
        _uiState.update { it.copy(textModelId = modelId) }
    }

    fun updateVoiceModel(modelId: String) {
        _uiState.update { it.copy(voiceModelId = modelId) }
    }

    fun updateOptionalApiKey(key: String) {
        _uiState.update {
            it.copy(
                optionalApiKeyInput = key,
                useCustomKey = key.isNotBlank(),
                textTestMessage = null
            )
        }
    }

    fun setBackgroundListeningOptIn(enabled: Boolean) {
        _uiState.update { it.copy(backgroundListeningOptIn = enabled) }
    }

    fun setSaveVoiceTranscripts(enabled: Boolean) {
        _uiState.update { it.copy(saveVoiceTranscripts = enabled) }
    }

    fun setWakePhraseEnabled(enabled: Boolean) {
        _uiState.update { it.copy(wakePhraseEnabled = enabled) }
    }

    fun testTextModelConnection() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingText = true, textTestMessage = null) }
            try {
                if (state.useCustomKey && state.optionalApiKeyInput.isNotBlank()) {
                    val result = ApiKeyValidator.testGeminiRestKey(
                        okHttpClient = okHttpClient,
                        apiKey = state.optionalApiKeyInput,
                        modelId = state.textModelId
                    )
                    _uiState.update {
                        it.copy(isTestingText = false, textTestMessage = result.message)
                    }
                } else {
                    val result = geminiTextService.testFirebaseConnection(state.textModelId)
                    _uiState.update {
                        it.copy(
                            isTestingText = false,
                            textTestMessage = result.fold(
                                onSuccess = { msg -> msg },
                                onFailure = { err -> err.toFriendlyMessage("Text connection test failed.") }
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun testLiveVoiceConnection() {
        val state = _uiState.value
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingLive = true, liveTestMessage = null) }
            try {
                val result = geminiLiveService.testLiveConnection(state.voiceModelId)
                _uiState.update {
                    it.copy(
                        isTestingLive = false,
                        liveTestMessage = result.fold(
                            onSuccess = { msg -> msg },
                            onFailure = { err -> err.toFriendlyMessage("Live Voice connection test failed.") }
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun completeSetup(userId: String, onCompleted: () -> Unit) {
        val state = _uiState.value
        voicePreviewPlayer.stop()
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val safeName = state.displayName.trim().ifEmpty { "MYRA Explorer" }.take(80)
                val mappedTextPersonality = BehaviorProfileRepository.toCompatibleAiPersonality(
                    state.selectedPersonalityMode
                )

                settingsRepository.setPreferredLanguage(state.preferredLanguage)
                settingsRepository.updateVoiceLanguageSettings(
                    VoiceLanguageSettings(
                        defaultLanguage = state.preferredLanguage,
                        autoDetectLanguage = state.autoDetectLanguage,
                        multilingualConversation = true,
                        banglaEnglishMixedSpeech = state.banglaEnglishMixedSpeech,
                        regionalPronunciationBoost = true
                    )
                )
                settingsRepository.setSelectedVoiceName(state.selectedVoice.apiVoiceName)
                settingsRepository.setPersonalityMode(state.selectedPersonalityMode)
                settingsRepository.updateTextModelConfig(
                    modelId = state.textModelId,
                    customModelId = "",
                    useCustomModel = false,
                    temperature = 0.7f,
                    maxOutputTokens = 2048
                )
                val current = settingsRepository.settingsFlow.first()
                settingsRepository.updateVoiceAudioPreferences(
                    speakingSpeed = current.speakingSpeed,
                    outputVolume = current.voiceOutputVolume,
                    micSensitivityGain = current.micSensitivityGain,
                    audioQuality = current.audioQuality,
                    vadSensitivity = current.vadSensitivity,
                    interruptionEnabled = current.interruptionEnabled,
                    autoGainControl = current.autoGainControl,
                    noiseSuppressionEnabled = current.noiseSuppressionEnabled,
                    echoCancellationEnabled = current.echoCancellationEnabled,
                    backgroundListeningEnabled = state.backgroundListeningOptIn,
                    wakePhraseEnabled = state.wakePhraseEnabled
                )
                settingsRepository.updateChatBehavior(
                    streamingEnabled = current.streamingEnabled,
                    markdownEnabled = current.markdownEnabled,
                    hapticFeedback = current.hapticFeedback,
                    saveVoiceTranscripts = state.saveVoiceTranscripts
                )

                val trimmedKey = state.optionalApiKeyInput.trim()
                if (state.useCustomKey && trimmedKey.isNotEmpty()) {
                    val check = ApiKeyValidator.validateFormat(trimmedKey)
                    if (!check.isValid) {
                        _uiState.update { it.copy(isSaving = false, errorMessage = check.message) }
                        return@launch
                    }
                    settingsRepository.saveTextApiKey(trimmedKey, KeyHealthStatus.VALID_FORMAT)
                    settingsRepository.saveVoiceApiKey(trimmedKey, KeyHealthStatus.VALID_FORMAT)
                    settingsRepository.setRoutingModes(
                        textMode = ApiRoutingMode.CUSTOM_USER_KEY,
                        voiceMode = ApiRoutingMode.FIREBASE_AI_LOGIC
                    )
                } else {
                    settingsRepository.setRoutingModes(
                        textMode = ApiRoutingMode.FIREBASE_AI_LOGIC,
                        voiceMode = ApiRoutingMode.FIREBASE_AI_LOGIC
                    )
                }

                settingsRepository.setOnboardingStep(15)
                settingsRepository.setOnboardingLocalCompleted(true)

                if (userId.isBlank() || userId == com.example.domain.model.AppSettings.GUEST_UID) {
                    settingsRepository.setGuestDisplayName(safeName)
                    _uiState.update { it.copy(isSaving = false) }
                    onCompleted()
                    return@launch
                }

                val updatedSettings = settingsRepository.settingsFlow.first()
                val profileResult = firestoreRepository.updateUserProfile(
                    userId = userId,
                    displayName = safeName,
                    preferredLanguage = state.preferredLanguage,
                    personality = mappedTextPersonality.name,
                    personalityMode = state.selectedPersonalityMode.name,
                    voiceName = state.selectedVoice.apiVoiceName,
                    setupCompleted = true
                )
                firestoreRepository.syncVoicePreferences(userId, updatedSettings)
                firestoreRepository.syncPermissionPreferences(userId, updatedSettings)

                profileResult.fold(
                    onSuccess = {
                        _uiState.update { it.copy(isSaving = false) }
                        onCompleted()
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                isSaving = false,
                                errorMessage = err.toFriendlyMessage("Could not save profile setup.")
                            )
                        }
                    }
                )
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    override fun onCleared() {
        voicePreviewPlayer.stop()
        super.onCleared()
    }
}

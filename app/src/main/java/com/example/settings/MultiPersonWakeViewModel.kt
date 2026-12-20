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
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.background.AnnouncementEngine
import com.example.background.AnnouncementLanguage
import com.example.data.repository.SettingsRepository
import com.example.personality.PersonalityMode
import com.example.voice.audio.BackgroundVoiceService
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.selection.VoiceOption
import com.example.voice.wakeword.BuiltInWakeWord
import com.example.voice.wakeword.MultiPersonWakeRepository
import com.example.voice.wakeword.MultiPersonWakeStateSnapshot
import com.example.voice.wakeword.MultiSpeakerIdentificationResult
import com.example.voice.wakeword.MultiSpeakerVoiceRecognizer
import com.example.voice.wakeword.SpeakerPersonProfile
import com.example.voice.wakeword.SpeakerVoicePreferences
import com.example.voice.wakeword.StoredVoiceSampleDto
import com.example.voice.wakeword.VoiceProfileStatus
import com.example.voice.wakeword.WakePhraseType
import com.example.voice.wakeword.WakeWordEnrollmentRecorder
import com.example.voice.wakeword.WakeWordSpeakerVerifier
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import javax.inject.Inject

data class MultiPersonEnrollmentUiState(
    val isDialogOpen: Boolean = false,
    val editingPersonId: String? = null,
    val draftPersonId: String = "person_${UUID.randomUUID().toString().take(8)}",
    val personName: String = "",
    val avatarFilePath: String? = null,
    val preferredLanguage: String = "Bangla",
    val selectedVoiceOptionName: String = "Zephyr",
    val speakingSpeed: Float = 1.0f,
    val personalityModeName: String = PersonalityMode.FRIENDLY.name,
    val customGreeting: String = "",
    val recordedSamples: List<StoredVoiceSampleDto> = emptyList(),
    val selectedPromptIndex: Int = 0,
    val isRecording: Boolean = false,
    val liveMicLevel: Float = 0f,
    val liveWaveBars: List<Float> = List(16) { 0.08f },
    val liveAccuracyPercent: Int = 0,
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val canSave: Boolean
        get() = personName.isNotBlank() && recordedSamples.size >= SpeakerPersonProfile.MIN_ENROLLMENT_SAMPLES && !isRecording
}

data class MultiPersonLiveTestUiState(
    val isRecordingTest: Boolean = false,
    val liveWaveBars: List<Float> = List(16) { 0.08f },
    val lastResult: MultiSpeakerIdentificationResult? = null,
    val testError: String? = null
)

@HiltViewModel
class MultiPersonWakeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: MultiPersonWakeRepository,
    private val recognizer: MultiSpeakerVoiceRecognizer,
    private val settingsRepository: SettingsRepository,
    private val announcementEngine: AnnouncementEngine,
    private val firebaseAuth: FirebaseAuth
) : ViewModel() {

    val wakeState: StateFlow<MultiPersonWakeStateSnapshot> = repository.state

    private val _enrollmentUi = MutableStateFlow(MultiPersonEnrollmentUiState())
    val enrollmentUi: StateFlow<MultiPersonEnrollmentUiState> = _enrollmentUi.asStateFlow()

    private val _liveTestUi = MutableStateFlow(MultiPersonLiveTestUiState())
    val liveTestUi: StateFlow<MultiPersonLiveTestUiState> = _liveTestUi.asStateFlow()

    private val _bannerFeedback = MutableStateFlow<String?>(null)
    val bannerFeedback: StateFlow<String?> = _bannerFeedback.asStateFlow()

    private val _bannerError = MutableStateFlow<String?>(null)
    val bannerError: StateFlow<String?> = _bannerError.asStateFlow()

    private var enrollmentCaptureJob: Job? = null

    fun clearNotices() {
        _bannerFeedback.value = null
        _bannerError.value = null
    }

    // region Enrollment & Person Profile CRUD

    fun openAddNewPersonDialog() {
        _enrollmentUi.value = MultiPersonEnrollmentUiState(
            isDialogOpen = true,
            draftPersonId = "person_${UUID.randomUUID().toString().take(8)}",
            statusMessage = "Enter person's name and record at least ${SpeakerPersonProfile.MIN_ENROLLMENT_SAMPLES} clear voice samples."
        )
    }

    fun openEditPersonDialog(person: SpeakerPersonProfile) {
        val calibratedAccuracy = person.recognitionAccuracyPercent.takeIf { it > 0 }
            ?: if (person.samples.isNotEmpty()) MultiPersonWakeRepository.calibrateSpeakerMetrics(person.samples).accuracyPercent else 0
        _enrollmentUi.value = MultiPersonEnrollmentUiState(
            isDialogOpen = true,
            editingPersonId = person.personId,
            draftPersonId = person.personId,
            personName = person.name,
            avatarFilePath = person.avatarFilePath,
            preferredLanguage = person.preferences.preferredLanguage,
            selectedVoiceOptionName = person.preferences.voiceOptionName,
            speakingSpeed = person.preferences.speakingSpeed,
            personalityModeName = person.preferences.personalityModeName,
            customGreeting = person.preferences.customGreeting,
            recordedSamples = person.samples,
            liveAccuracyPercent = calibratedAccuracy,
            statusMessage = "Edit details, personal voice preferences, or record additional samples."
        )
    }

    fun dismissEnrollmentDialog() {
        enrollmentCaptureJob?.cancel()
        enrollmentCaptureJob = null
        VoiceForegroundBridge.setEnrollmentActive(false)
        _enrollmentUi.update {
            it.copy(
                isDialogOpen = false,
                isRecording = false,
                liveMicLevel = 0f,
                liveWaveBars = List(16) { 0.08f }
            )
        }
    }

    fun updateDraftName(name: String) {
        _enrollmentUi.update { it.copy(personName = name, errorMessage = null) }
    }

    fun updateDraftLanguage(language: String) {
        _enrollmentUi.update { it.copy(preferredLanguage = language) }
    }

    fun updateDraftVoice(voiceOption: VoiceOption) {
        _enrollmentUi.update { it.copy(selectedVoiceOptionName = voiceOption.apiVoiceName) }
    }

    fun updateDraftSpeakingSpeed(speed: Float) {
        _enrollmentUi.update { it.copy(speakingSpeed = speed.coerceIn(0.75f, 1.45f)) }
    }

    fun updateDraftPersonality(mode: PersonalityMode) {
        _enrollmentUi.update { it.copy(personalityModeName = mode.name) }
    }

    fun updateDraftCustomGreeting(greeting: String) {
        _enrollmentUi.update { it.copy(customGreeting = greeting) }
    }

    fun selectEnrollmentPrompt(index: Int) {
        _enrollmentUi.update { it.copy(selectedPromptIndex = index.coerceAtLeast(0)) }
    }

    fun importAvatarUri(uri: Uri) {
        val draftId = _enrollmentUi.value.draftPersonId
        val savedPath = repository.saveAvatarFromPickerUri(draftId, uri)
        if (savedPath != null) {
            _enrollmentUi.update { it.copy(avatarFilePath = savedPath, errorMessage = null) }
        } else {
            _enrollmentUi.update { it.copy(errorMessage = "Could not load selected photo.") }
        }
    }

    fun clearDraftAvatar() {
        _enrollmentUi.update { it.copy(avatarFilePath = null) }
    }

    fun removeDraftSample(index: Int) {
        _enrollmentUi.update { cur ->
            if (index !in cur.recordedSamples.indices) return@update cur
            val next = cur.recordedSamples.toMutableList().apply { removeAt(index) }
            val nextAcc = if (next.size >= 2) {
                MultiPersonWakeRepository.calibrateSpeakerMetrics(next).accuracyPercent
            } else {
                0
            }
            cur.copy(recordedSamples = next, liveAccuracyPercent = nextAcc)
        }
    }

    fun recordNextSample(phraseEntry: BuiltInWakeWord?) {
        if (_enrollmentUi.value.isRecording) return
        val builtInWords = repository.wakeWords
        val targetWord = phraseEntry
            ?: builtInWords.getOrNull(_enrollmentUi.value.recordedSamples.size % builtInWords.size.coerceAtLeast(1))
        val phraseText = targetWord?.phrase ?: "Hey Myra"
        val phraseType = if ((targetWord?.syllableTarget ?: 3) <= 2) {
            WakePhraseType.MYRA
        } else {
            WakePhraseType.HEY_MYRA
        }

        enrollmentCaptureJob?.cancel()
        enrollmentCaptureJob = viewModelScope.launch {
            VoiceForegroundBridge.setEnrollmentActive(true)
            VoiceForegroundBridge.awaitWakeMicReleased()
            _enrollmentUi.update {
                it.copy(
                    isRecording = true,
                    errorMessage = null,
                    statusMessage = "Listening... Say \"$phraseText\" clearly"
                )
            }
            try {
                val samples = WakeWordEnrollmentRecorder.recordUtterance(
                    maxDurationMs = 2400,
                    onWaveBars = { bars ->
                        _enrollmentUi.update { cur -> cur.copy(liveWaveBars = bars) }
                    },
                    onLevel = { lvl ->
                        _enrollmentUi.update { cur -> cur.copy(liveMicLevel = lvl) }
                    }
                )
                val quality = WakeWordSpeakerVerifier.assessCaptureQuality(samples, phraseType)
                if (!quality.isAcceptable) {
                    _enrollmentUi.update {
                        it.copy(
                            isRecording = false,
                            liveMicLevel = 0f,
                            errorMessage = quality.feedbackMessage.replace(phraseType.displayPhrase, phraseText)
                        )
                    }
                    return@launch
                }
                val extracted = WakeWordSpeakerVerifier.extractSample(samples, phraseType)
                if (extracted == null) {
                    _enrollmentUi.update {
                        it.copy(
                            isRecording = false,
                            liveMicLevel = 0f,
                            errorMessage = "Voiceprint unclear. Please speak \"$phraseText\" naturally."
                        )
                    }
                    return@launch
                }
                val dto = StoredVoiceSampleDto.fromSample(
                    sample = extracted,
                    wakePhraseText = phraseText,
                    qualityScore = (extracted.rmsLevel * 6f).coerceIn(0.65f, 0.99f)
                )
                _enrollmentUi.update { cur ->
                    val nextList = cur.recordedSamples + dto
                    val metrics = if (nextList.size >= 2) {
                        MultiPersonWakeRepository.calibrateSpeakerMetrics(nextList)
                    } else {
                        null
                    }
                    val acc = metrics?.accuracyPercent ?: 78
                    val nextPromptIdx = if (builtInWords.isNotEmpty()) {
                        nextList.size % builtInWords.size
                    } else {
                        0
                    }
                    cur.copy(
                        isRecording = false,
                        liveMicLevel = 0f,
                        liveWaveBars = List(16) { 0.08f },
                        recordedSamples = nextList,
                        liveAccuracyPercent = acc,
                        selectedPromptIndex = nextPromptIdx,
                        statusMessage = "Captured sample #${nextList.size} (\"$phraseText\") · Accuracy $acc%",
                        errorMessage = null
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _enrollmentUi.update {
                    it.copy(
                        isRecording = false,
                        liveMicLevel = 0f,
                        errorMessage = e.localizedMessage ?: "Microphone capture failed."
                    )
                }
            } finally {
                VoiceForegroundBridge.setEnrollmentActive(false)
            }
        }
    }

    fun savePersonProfile(enableAlwaysOn: Boolean = true) {
        val draft = _enrollmentUi.value
        val prefs = SpeakerVoicePreferences(
            preferredLanguage = draft.preferredLanguage,
            voiceOptionName = draft.selectedVoiceOptionName,
            speakingSpeed = draft.speakingSpeed,
            personalityModeName = draft.personalityModeName,
            customGreeting = draft.customGreeting.trim()
        )
        val result = if (draft.editingPersonId != null) {
            repository.updatePersonProfile(
                personId = draft.editingPersonId,
                name = draft.personName,
                avatarFilePath = draft.avatarFilePath,
                clearAvatar = draft.avatarFilePath == null,
                preferences = prefs,
                newSamples = draft.recordedSamples
            )
        } else {
            repository.createPersonProfile(
                name = draft.personName,
                samples = draft.recordedSamples,
                preferences = prefs,
                avatarFilePath = draft.avatarFilePath,
                firebaseUserId = firebaseAuth.currentUser?.uid
            )
        }

        result.fold(
            onSuccess = { saved ->
                _enrollmentUi.update { it.copy(isDialogOpen = false, isRecording = false) }
                _bannerFeedback.value = "Saved voice profile for ${saved.name} (${saved.recognitionAccuracyPercent}% accuracy)."
                _bannerError.value = null
                if (enableAlwaysOn) {
                    viewModelScope.launch {
                        settingsRepository.setWakeWordAlwaysOnEnabled(true)
                        com.example.voice.audio.WakeWordWatchdogWorker.schedulePeriodic(context)
                        BackgroundVoiceService.syncBackgroundState(context)
                    }
                } else {
                    BackgroundVoiceService.syncBackgroundState(context)
                }
            },
            onFailure = { err ->
                _enrollmentUi.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Could not save voice profile.")
                }
            }
        )
    }

    fun togglePersonStatus(person: SpeakerPersonProfile) {
        val next = if (person.status == VoiceProfileStatus.ACTIVE) {
            VoiceProfileStatus.PAUSED
        } else {
            VoiceProfileStatus.ACTIVE
        }
        repository.updatePersonProfile(personId = person.personId, status = next).onSuccess {
            _bannerFeedback.value = "${person.name}'s voice profile is now ${next.label}."
            BackgroundVoiceService.syncBackgroundState(context)
        }
    }

    fun deletePersonProfile(personId: String) {
        val name = wakeState.value.persons.firstOrNull { it.personId == personId }?.name ?: "Person"
        if (repository.deletePersonProfile(personId)) {
            _bannerFeedback.value = "Deleted $name's voice profile and all associated voice data."
            _bannerError.value = null
            if (!repository.hasAnyEnrolledPerson()) {
                viewModelScope.launch {
                    val s = runCatching { settingsRepository.settingsFlow.first() }.getOrNull()
                    if (s?.wakeWordAlwaysOnEnabled == true) {
                        settingsRepository.setWakeWordAlwaysOnEnabled(false)
                    }
                    if (s?.backgroundOrbEnabled != true) {
                        com.example.voice.audio.WakeWordWatchdogWorker.cancelPeriodic(context)
                    }
                    BackgroundVoiceService.syncBackgroundState(context)
                }
            } else {
                BackgroundVoiceService.syncBackgroundState(context)
            }
        }
    }

    // endregion

    // region Live Speaker Identification Test

    fun runLiveSpeakerIdentificationTest() {
        if (_liveTestUi.value.isRecordingTest) return
        viewModelScope.launch {
            VoiceForegroundBridge.setEnrollmentActive(true)
            VoiceForegroundBridge.awaitWakeMicReleased()
            _liveTestUi.update {
                it.copy(isRecordingTest = true, testError = null)
            }
            try {
                val samples = WakeWordEnrollmentRecorder.recordUtterance(
                    maxDurationMs = 2600,
                    onWaveBars = { bars ->
                        _liveTestUi.update { cur -> cur.copy(liveWaveBars = bars) }
                    },
                    onLevel = {}
                )
                val settings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull()
                val res = recognizer.identifyWithPrefixFallback(
                    rawSamples = samples,
                    strictSpeakerVerification = settings?.requireSpeakerVerification ?: true
                )
                _liveTestUi.update {
                    it.copy(
                        isRecordingTest = false,
                        liveWaveBars = List(16) { 0.08f },
                        lastResult = res,
                        testError = null
                    )
                }
                if (res.wakeWordMatched && res.greetingMessage.isNotBlank() && settings != null) {
                    val person = res.identifiedPerson
                    val voice = person?.preferences?.resolvedVoiceOption() ?: settings.activeVoiceOption
                    val lang = if (res.greetingMessage.any { c -> c in '\u0980'..'\u09FF' }) {
                        AnnouncementLanguage.BANGLA
                    } else {
                        AnnouncementLanguage.ENGLISH
                    }
                    announcementEngine.speakAndAwait(
                        message = res.greetingMessage,
                        language = lang,
                        selectedVoice = voice,
                        voiceModelId = settings.activeVoiceModel,
                        outputVolume = settings.voiceOutputVolume
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _liveTestUi.update {
                    it.copy(
                        isRecordingTest = false,
                        liveWaveBars = List(16) { 0.08f },
                        testError = e.localizedMessage ?: "Live test failed."
                    )
                }
            } finally {
                VoiceForegroundBridge.setEnrollmentActive(false)
            }
        }
    }

    // endregion

    // region Security & Privacy Controls

    fun setAllowUnknownSpeakerPrompt(enabled: Boolean) {
        repository.setAllowUnknownSpeakerPrompt(enabled)
        _bannerFeedback.value = if (enabled) {
            "Unrecognized speakers will be greeted politely without auto-saving voice data."
        } else {
            "Only enrolled voice profiles can activate MYRA hands-free."
        }
    }

    fun setSecurityPin(pin: String): Result<Unit> = repository.setSecurityPin(pin).onSuccess {
        _bannerFeedback.value = "Security PIN saved with salted hash inside Android Keystore storage."
        _bannerError.value = null
    }.onFailure { err ->
        _bannerError.value = err.localizedMessage ?: "Invalid PIN."
    }

    fun verifySecurityPin(pin: String): Boolean = repository.verifySecurityPin(pin)

    fun clearSecurityPin() {
        repository.clearSecurityPin()
        _bannerFeedback.value = "App Security PIN cleared."
    }

    override fun onCleared() {
        enrollmentCaptureJob?.cancel()
        VoiceForegroundBridge.setEnrollmentActive(false)
        super.onCleared()
    }

    // endregion
}

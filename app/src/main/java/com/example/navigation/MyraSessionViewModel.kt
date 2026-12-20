package com.example.navigation

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.core.toFriendlyMessage
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.MyraVoicePreset
import com.example.domain.model.UserProfile
import com.example.personality.PersonalityMode
import com.example.security.ApiKeyCloudSyncManager
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MyraSessionViewModel @Inject constructor(
    private val firestoreRepository: FirestoreRepository,
    private val settingsRepository: SettingsRepository,
    private val apiKeyCloudSyncManager: ApiKeyCloudSyncManager
) : ViewModel() {

    private val _boundUid = MutableStateFlow<String?>(null)
    private val _bootstrapError = MutableStateFlow<String?>(null)
    val bootstrapError: StateFlow<String?> = _bootstrapError.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.migrateLegacyPersonalityIfNeeded()
        }
    }

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AppSettings()
        )

    val profileState: StateFlow<UiState<UserProfile?>> = _boundUid
        .flatMapLatest { uid ->
            if (uid.isNullOrBlank()) {
                flowOf(UiState.Loading)
            } else {
                firestoreRepository.observeUserProfile(uid)
                    .map<UserProfile?, UiState<UserProfile?>> { profile ->
                        if (profile != null && profile.setupCompleted) {
                            syncProfileToLocalSettings(profile)
                        }
                        UiState.Success(profile)
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Profile listener error", rootError)
                        emit(UiState.Error(rootError.toFriendlyMessage("Failed to load profile.")))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    fun bindAuthenticatedUser(user: FirebaseUser) {
        if (_boundUid.value == user.uid && _bootstrapError.value == null) return
        _boundUid.value = user.uid
        _bootstrapError.value = null
        viewModelScope.launch {
            settingsRepository.setGuestMode(false)
            firestoreRepository.ensureUserProfile(user).fold(
                onSuccess = { profile ->
                    if (profile.setupCompleted) {
                        settingsRepository.setOnboardingLocalCompleted(true)
                    }
                    apiKeyCloudSyncManager.bindAuthenticatedUser(user.uid)
                },
                onFailure = { err ->
                    _bootstrapError.value = err.toFriendlyMessage("Unable to initialize MYRA workspace.")
                }
            )
        }
    }

    fun clearSession() {
        _boundUid.value = null
        _bootstrapError.value = null
        apiKeyCloudSyncManager.unbindUser(isGuest = settings.value.isGuestMode)
    }

    fun enterGuestMode() {
        viewModelScope.launch {
            settingsRepository.setGuestMode(true)
            apiKeyCloudSyncManager.unbindUser(isGuest = true)
        }
    }

    fun exitGuestMode() {
        viewModelScope.launch {
            settingsRepository.setGuestMode(false)
        }
    }

    fun retryBootstrap(user: FirebaseUser) {
        _bootstrapError.value = null
        viewModelScope.launch {
            settingsRepository.setGuestMode(false)
            firestoreRepository.ensureUserProfile(user).fold(
                onSuccess = { profile ->
                    if (profile.setupCompleted) {
                        settingsRepository.setOnboardingLocalCompleted(true)
                    }
                    apiKeyCloudSyncManager.bindAuthenticatedUser(user.uid)
                },
                onFailure = { err ->
                    _bootstrapError.value = err.toFriendlyMessage("Still unable to connect to Firestore.")
                }
            )
        }
    }

    private suspend fun syncProfileToLocalSettings(profile: UserProfile) {
        val current = settings.value
        if (profile.preferredLanguage.isNotBlank() && profile.preferredLanguage != current.preferredLanguage) {
            settingsRepository.setPreferredLanguage(profile.preferredLanguage)
        }
        val explicitRemoteMode = PersonalityMode.entries.firstOrNull { it.name == profile.personalityMode }
        if (explicitRemoteMode != null && explicitRemoteMode != current.personalityMode) {
            settingsRepository.setPersonalityMode(explicitRemoteMode)
        } else if (profile.personalityMode.isBlank() && current.personalityMode == PersonalityMode.DEFAULT) {
            val migrated = profile.resolvedPersonalityMode()
            if (migrated != current.personalityMode) {
                settingsRepository.setPersonalityMode(migrated)
            }
        }
        if (profile.voiceName.isNotBlank() && profile.voiceName != current.voiceName) {
            settingsRepository.setSelectedVoiceName(profile.voiceName)
        }
        val voice = MyraVoicePreset.entries.firstOrNull { it.apiVoiceName == profile.voiceName }
        if (voice != null && voice != current.voicePreset) {
            settingsRepository.setVoicePreset(voice)
        }
    }

    private companion object {
        const val TAG = "MyraSessionViewModel"
    }
}

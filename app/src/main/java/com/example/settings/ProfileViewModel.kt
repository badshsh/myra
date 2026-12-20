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
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.NetworkMonitor
import com.example.core.toFriendlyMessage
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.ProfileStorageRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.ModelCatalog
import com.example.domain.model.ProfileValidator
import com.example.domain.model.UserProfile
import com.example.firebase.authStateFlow
import com.example.firebase.changeUserPassword
import com.example.firebase.hasGoogleProvider
import com.example.firebase.hasPasswordProvider
import com.example.firebase.mapFirebaseAuthError
import com.example.firebase.reauthenticateWithGoogle
import com.example.firebase.reauthenticateWithPassword
import com.example.firebase.sendPasswordReset
import com.example.firebase.syncFirebaseAuthProfile
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ProfileActionUiState(
    val isSavingProfile: Boolean = false,
    val isUploadingPhoto: Boolean = false,
    val isSecurityActionBusy: Boolean = false,
    val successMessage: String? = null,
    val errorMessage: String? = null,
    val profileSavedEvent: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val firestoreRepository: FirestoreRepository,
    private val profileStorageRepository: ProfileStorageRepository,
    private val settingsRepository: SettingsRepository,
    private val auth: FirebaseAuth,
    private val networkMonitor: NetworkMonitor
) : ViewModel() {

    private val _userId = MutableStateFlow<String?>(null)
    private val _uiState = MutableStateFlow(ProfileActionUiState())
    val uiState: StateFlow<ProfileActionUiState> = _uiState.asStateFlow()

    val currentUser: StateFlow<FirebaseUser?> = auth.authStateFlow()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = auth.currentUser
        )

    val settings: StateFlow<AppSettings> = settingsRepository.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = AppSettings()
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
            if (uid.isNullOrBlank() || uid == AppSettings.GUEST_UID) {
                flowOf(null)
            } else {
                firestoreRepository.observeUserProfile(uid)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing user profile", firestoreError ?: error)
                        emit(null)
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = null
        )

    fun bindUser(userId: String) {
        if (_userId.value != userId) {
            _userId.value = userId
        }
    }

    fun clearNotices() {
        _uiState.update {
            it.copy(
                successMessage = null,
                errorMessage = null,
                profileSavedEvent = false
            )
        }
    }

    fun saveEditedProfile(
        fullName: String,
        username: String,
        phoneNumber: String,
        bio: String,
        country: String,
        language: String,
        newPhotoUri: Uri?,
        removeExistingPhoto: Boolean,
        callForYouName: String? = null,
        preferredTextModelId: String? = null,
        preferredVoiceModelId: String? = null,
        preferredImageModelId: String? = null
    ) {
        val uid = _userId.value ?: return
        val validationError = ProfileValidator.validate(
            fullName = fullName,
            username = username,
            phoneNumber = phoneNumber,
            bio = bio,
            country = country,
            language = language
        ) ?: callForYouName?.let { ProfileValidator.validateCallForYouName(it) }
        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError, successMessage = null) }
            return
        }

        viewModelScope.launch {
            if (uid == AppSettings.GUEST_UID) {
                _uiState.update { it.copy(isSavingProfile = true, errorMessage = null, successMessage = null) }
                settingsRepository.setGuestDisplayName(fullName.trim())
                settingsRepository.setPreferredLanguage(language.trim())
                applyLinkedPrefsLocally(
                    callForYouName = callForYouName,
                    preferredTextModelId = preferredTextModelId,
                    preferredVoiceModelId = preferredVoiceModelId,
                    preferredImageModelId = preferredImageModelId
                )
                _uiState.update {
                    it.copy(
                        isSavingProfile = false,
                        successMessage = "Local guest profile & linked AI preferences updated.",
                        profileSavedEvent = true
                    )
                }
                return@launch
            }

            if (!networkMonitor.isOnlineNow()) {
                _uiState.update {
                    it.copy(
                        errorMessage = "You appear to be offline. Reconnect to save profile changes to Firebase.",
                        successMessage = null
                    )
                }
                return@launch
            }

            val firebaseUser = auth.currentUser
            if (firebaseUser == null || firebaseUser.uid != uid) {
                _uiState.update {
                    it.copy(errorMessage = "Session expired. Please sign in again.", successMessage = null)
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    isSavingProfile = true,
                    isUploadingPhoto = newPhotoUri != null,
                    errorMessage = null,
                    successMessage = null,
                    profileSavedEvent = false
                )
            }

            val existingPhotoUrl = userProfile.value?.photoUrl
            var finalPhotoUrl: String? = existingPhotoUrl
            var updatePhotoFlag = false

            if (newPhotoUri != null) {
                val uploadRes = profileStorageRepository.uploadProfilePhoto(
                    userId = uid,
                    imageUri = newPhotoUri,
                    previousPhotoUrl = existingPhotoUrl
                )
                uploadRes.fold(
                    onSuccess = { downloadUrl ->
                        finalPhotoUrl = downloadUrl
                        updatePhotoFlag = true
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                isSavingProfile = false,
                                isUploadingPhoto = false,
                                errorMessage = err.toFriendlyMessage("Failed to upload profile photo. Ensure Storage is enabled in Firebase Console.")
                            )
                        }
                        return@launch
                    }
                )
            } else if (removeExistingPhoto && !existingPhotoUrl.isNullOrBlank()) {
                profileStorageRepository.deleteProfilePhotoIfManaged(uid, existingPhotoUrl)
                finalPhotoUrl = null
                updatePhotoFlag = true
            }

            _uiState.update { it.copy(isUploadingPhoto = false) }

            val saveRes = firestoreRepository.updateProfileDetails(
                userId = uid,
                fullName = fullName,
                username = username,
                phoneNumber = phoneNumber,
                bio = bio,
                country = country,
                language = language,
                callForYouName = callForYouName,
                preferredTextModelId = preferredTextModelId,
                preferredVoiceModelId = preferredVoiceModelId,
                preferredImageModelId = preferredImageModelId,
                photoUrl = finalPhotoUrl,
                updatePhotoUrl = updatePhotoFlag
            )

            saveRes.fold(
                onSuccess = {
                    settingsRepository.setPreferredLanguage(language.trim())
                    applyLinkedPrefsLocally(
                        callForYouName = callForYouName,
                        preferredTextModelId = preferredTextModelId,
                        preferredVoiceModelId = preferredVoiceModelId,
                        preferredImageModelId = preferredImageModelId
                    )
                    syncFirebaseAuthProfile(
                        user = firebaseUser,
                        fullName = fullName.trim(),
                        photoUrl = if (updatePhotoFlag) (finalPhotoUrl ?: "") else null
                    )
                    _uiState.update {
                        it.copy(
                            isSavingProfile = false,
                            successMessage = "Profile & linked AI models saved to Firebase.",
                            errorMessage = null,
                            profileSavedEvent = true
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSavingProfile = false,
                            errorMessage = err.toFriendlyMessage("Could not update profile in Firestore.")
                        )
                    }
                }
            )
        }
    }

    private suspend fun applyLinkedPrefsLocally(
        callForYouName: String?,
        preferredTextModelId: String?,
        preferredVoiceModelId: String?,
        preferredImageModelId: String?
    ) {
        callForYouName?.let { settingsRepository.setCallForYouName(it) }
        preferredTextModelId?.trim()?.takeIf { it.isNotEmpty() }?.let { textId ->
            val known = ModelCatalog.textModels.any { it.id == textId }
            settingsRepository.setActiveTextModel(textId, isCustom = !known)
        }
        preferredVoiceModelId?.trim()?.takeIf { it.isNotEmpty() }?.let { voiceId ->
            val current = settings.value
            val known = ModelCatalog.voiceModels.any { it.id == voiceId }
            settingsRepository.updateVoiceConfig(
                voiceModelId = if (known) voiceId else current.voiceModelId,
                customVoiceModelId = if (known) current.customVoiceModelId else voiceId,
                useCustomVoiceModel = !known,
                voicePreset = current.voicePreset,
                vadSensitivity = current.vadSensitivity,
                interruptionEnabled = current.interruptionEnabled,
                autoGainControl = current.autoGainControl
            )
        }
        preferredImageModelId?.trim()?.takeIf { it.isNotEmpty() }?.let { imageId ->
            settingsRepository.setImageModelId(imageId)
        }
    }

    fun updateLinkedAiModels(
        callForYouName: String? = null,
        textModelId: String? = null,
        voiceModelId: String? = null,
        imageModelId: String? = null
    ) {
        val uid = _userId.value ?: return
        callForYouName?.let { raw ->
            val err = ProfileValidator.validateCallForYouName(raw)
            if (err != null) {
                _uiState.update { it.copy(errorMessage = err, successMessage = null) }
                return
            }
        }
        viewModelScope.launch {
            applyLinkedPrefsLocally(
                callForYouName = callForYouName,
                preferredTextModelId = textModelId,
                preferredVoiceModelId = voiceModelId,
                preferredImageModelId = imageIdClean(imageModelId)
            )
            if (uid != AppSettings.GUEST_UID) {
                firestoreRepository.updateUserProfile(
                    userId = uid,
                    callForYouName = callForYouName,
                    preferredTextModelId = textModelId,
                    preferredVoiceModelId = voiceModelId,
                    preferredImageModelId = imageIdClean(imageModelId)
                ).fold(
                    onSuccess = {
                        _uiState.update {
                            it.copy(
                                successMessage = "Profile linked with selected AI preferences.",
                                errorMessage = null
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                errorMessage = err.toFriendlyMessage("Saved locally; cloud sync will retry online."),
                                successMessage = null
                            )
                        }
                    }
                )
            } else {
                _uiState.update {
                    it.copy(
                        successMessage = "Linked AI preferences updated.",
                        errorMessage = null
                    )
                }
            }
        }
    }

    private fun imageIdClean(raw: String?): String? =
        raw?.trim()?.takeIf { it.isNotEmpty() }

    fun sendPasswordResetToCurrentUser() {
        val user = auth.currentUser
        val email = user?.email.orEmpty()
        if (email.isBlank()) {
            _uiState.update { it.copy(errorMessage = "No email address found for this account.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSecurityActionBusy = true, errorMessage = null, successMessage = null) }
            sendPasswordReset(auth, email).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSecurityActionBusy = false,
                            successMessage = "Password reset link sent to $email."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSecurityActionBusy = false,
                            errorMessage = err.toFriendlyMessage("Could not send password reset email.")
                        )
                    }
                }
            )
        }
    }

    fun updateAccountPassword(currentPassword: String, newPassword: String) {
        val user = auth.currentUser
        if (user == null) {
            _uiState.update { it.copy(errorMessage = "Sign in to change your password.") }
            return
        }
        if (!user.hasPasswordProvider()) {
            _uiState.update {
                it.copy(
                    errorMessage = "This account signs in via Google. Manage your password in your Google Account settings."
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSecurityActionBusy = true, errorMessage = null, successMessage = null) }
            changeUserPassword(user, currentPassword, newPassword).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isSecurityActionBusy = false,
                            successMessage = "Password changed successfully."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSecurityActionBusy = false,
                            errorMessage = err.toFriendlyMessage("Could not change password.")
                        )
                    }
                }
            )
        }
    }

    fun sendVerificationEmail() {
        val user = auth.currentUser ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isSecurityActionBusy = true, errorMessage = null, successMessage = null) }
            try {
                user.sendEmailVerification().await()
                _uiState.update {
                    it.copy(
                        isSecurityActionBusy = false,
                        successMessage = "Verification email sent to ${user.email}."
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSecurityActionBusy = false,
                        errorMessage = mapFirebaseAuthError(e)
                    )
                }
            }
        }
    }

    fun deleteAccount(
        activityContext: Context,
        credentialManager: CredentialManager,
        currentPassword: String?,
        onAccountDeleted: () -> Unit
    ) {
        val user = auth.currentUser
        if (user == null) {
            _uiState.update { it.copy(errorMessage = "No active signed-in account.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSecurityActionBusy = true, errorMessage = null, successMessage = null) }

            val reauthResult = when {
                user.hasPasswordProvider() && !currentPassword.isNullOrBlank() ->
                    reauthenticateWithPassword(user, currentPassword)
                user.hasGoogleProvider() ->
                    reauthenticateWithGoogle(activityContext, credentialManager, user)
                else ->
                    Result.failure(IllegalArgumentException("Please enter your password or verify with Google to delete your account."))
            }

            reauthResult.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        isSecurityActionBusy = false,
                        errorMessage = err.toFriendlyMessage("Re-authentication required before deleting account.")
                    )
                }
                return@launch
            }

            val uid = user.uid
            profileStorageRepository.deleteAllProfilePhotos(uid)
            val dataDelete = firestoreRepository.deleteAllUserData(uid)
            if (dataDelete.isFailure) {
                _uiState.update {
                    it.copy(
                        isSecurityActionBusy = false,
                        errorMessage = dataDelete.exceptionOrNull()?.toFriendlyMessage("Failed to remove cloud profile data.")
                    )
                }
                return@launch
            }

            try {
                withContext(NonCancellable) {
                    user.delete().await()
                    runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
                    settingsRepository.clearAllLocalCredentialsAndSettings()
                }
                _userId.value = null
                _uiState.update { it.copy(isSecurityActionBusy = false) }
                onAccountDeleted()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isSecurityActionBusy = false,
                        errorMessage = mapFirebaseAuthError(e)
                    )
                }
            }
        }
    }

    private companion object {
        const val TAG = "ProfileViewModel"
    }
}

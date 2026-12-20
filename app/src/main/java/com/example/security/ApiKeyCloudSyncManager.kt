package com.example.security

import android.util.Log
import com.example.core.NetworkMonitor
import com.example.core.toFriendlyMessage
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.ApiKeySyncProfile
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.KeyHealthStatus
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ApiKeyCloudSyncPhase {
    LOCAL_ONLY_GUEST,
    DISABLED,
    SYNCING,
    SYNCED,
    OFFLINE,
    ERROR
}

data class ApiKeySyncUiStatus(
    val phase: ApiKeyCloudSyncPhase = ApiKeyCloudSyncPhase.SYNCED,
    val lastSyncedAtMillis: Long = 0L,
    val hasCloudBackup: Boolean = false,
    val hasPendingLocalChanges: Boolean = false,
    val statusDetail: String = ""
)

class ApiKeyCloudSyncManager(
    private val projectScope: String,
    private val settingsRepository: SettingsRepository,
    private val firestoreRepository: FirestoreRepository,
    private val networkMonitor: NetworkMonitor,
    private val auth: FirebaseAuth
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()

    private val _syncStatus = MutableStateFlow(ApiKeySyncUiStatus())
    val syncStatus: StateFlow<ApiKeySyncUiStatus> = _syncStatus.asStateFlow()

    private val _localKeysVersion = MutableStateFlow(0L)
    val localKeysVersion: StateFlow<Long> = _localKeysVersion.asStateFlow()

    private var boundUid: String? = null
    private var remoteObserverJob: Job? = null
    private var onlineObserverJob: Job? = null

    fun bindAuthenticatedUser(userId: String) {
        if (userId.isBlank() || userId == AppSettings.GUEST_UID) {
            unbindUser(isGuest = userId == AppSettings.GUEST_UID)
            return
        }
        if (boundUid == userId && remoteObserverJob?.isActive == true) {
            return
        }

        remoteObserverJob?.cancel()
        onlineObserverJob?.cancel()
        boundUid = userId

        scope.launch {
            syncNowInternal(userId, forcePullOrPush = true)
        }

        remoteObserverJob = scope.launch {
            firestoreRepository.observeSyncedApiKeys(userId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    Log.w(TAG, "Realtime API key observer paused", firestoreError ?: error)
                }
                .collect { remoteProfile ->
                    if (boundUid == userId && auth.currentUser?.uid == userId) {
                        syncMutex.withLock {
                            reconcileWithRemote(userId, remoteProfile)
                        }
                    }
                }
        }

        onlineObserverJob = scope.launch {
            networkMonitor.isOnline
                .distinctUntilChanged()
                .collect { online ->
                    if (online && boundUid == userId && auth.currentUser?.uid == userId) {
                        val settings = settingsRepository.settingsFlow.first()
                        if (settings.apiKeyCloudSyncEnabled &&
                            settings.localApiKeyUpdatedAtMillis > settings.lastApiKeySyncAtMillis
                        ) {
                            syncNowInternal(userId, forcePullOrPush = false)
                        }
                    }
                }
        }
    }

    fun unbindUser(isGuest: Boolean) {
        boundUid = null
        remoteObserverJob?.cancel()
        onlineObserverJob?.cancel()
        remoteObserverJob = null
        onlineObserverJob = null
        _syncStatus.value = if (isGuest) {
            ApiKeySyncUiStatus(
                phase = ApiKeyCloudSyncPhase.LOCAL_ONLY_GUEST,
                statusDetail = "Guest mode keeps keys in local Android Keystore only. Sign in with Google to enable Firebase sync."
            )
        } else {
            ApiKeySyncUiStatus(
                phase = ApiKeyCloudSyncPhase.DISABLED,
                statusDetail = "Sign in with Google to sync API keys across devices."
            )
        }
    }

    suspend fun syncOnSignIn(userId: String): Result<Unit> =
        syncNowInternal(userId, forcePullOrPush = true)

    suspend fun syncNow(userId: String? = boundUid ?: auth.currentUser?.uid): Result<Unit> {
        val targetUid = userId?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }
            ?: return Result.failure(IllegalStateException("Sign in with Google to sync API keys."))
        return syncNowInternal(targetUid, forcePullOrPush = true)
    }

    suspend fun pushLocalKeysIfEnabled(userId: String? = boundUid ?: auth.currentUser?.uid): Result<Unit> {
        val targetUid = userId?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }
            ?: run {
                _syncStatus.value = ApiKeySyncUiStatus(
                    phase = ApiKeyCloudSyncPhase.LOCAL_ONLY_GUEST,
                    statusDetail = "Saved locally in Android Keystore. Sign in with Google to sync to Firebase."
                )
                return Result.success(Unit)
            }

        val currentSettings = settingsRepository.settingsFlow.first()
        if (!currentSettings.apiKeyCloudSyncEnabled) {
            _syncStatus.value = ApiKeySyncUiStatus(
                phase = ApiKeyCloudSyncPhase.DISABLED,
                lastSyncedAtMillis = currentSettings.lastApiKeySyncAtMillis,
                hasCloudBackup = _syncStatus.value.hasCloudBackup,
                statusDetail = "Saved locally. Firebase API key sync is paused."
            )
            return Result.success(Unit)
        }

        if (!networkMonitor.isOnlineNow()) {
            _syncStatus.value = ApiKeySyncUiStatus(
                phase = ApiKeyCloudSyncPhase.OFFLINE,
                lastSyncedAtMillis = currentSettings.lastApiKeySyncAtMillis,
                hasCloudBackup = _syncStatus.value.hasCloudBackup,
                hasPendingLocalChanges = true,
                statusDetail = "Saved locally. Will sync encrypted key to Firebase once online."
            )
            return Result.success(Unit)
        }

        if (auth.currentUser?.uid != targetUid) {
            return Result.failure(IllegalStateException("Signed-in session changed before syncing."))
        }

        return syncMutex.withLock {
            pushLocalStateLocked(targetUid, currentSettings)
        }
    }

    suspend fun setCloudSyncEnabled(
        userId: String?,
        enabled: Boolean
    ): Result<Unit> {
        settingsRepository.setApiKeyCloudSyncEnabled(enabled)
        val targetUid = userId?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }
        if (targetUid == null || auth.currentUser?.uid != targetUid) {
            _syncStatus.value = ApiKeySyncUiStatus(
                phase = if (targetUid == null) ApiKeyCloudSyncPhase.LOCAL_ONLY_GUEST else ApiKeyCloudSyncPhase.DISABLED,
                statusDetail = if (targetUid == null) {
                    "Guest mode saves keys locally only."
                } else {
                    "Sign in with Google to sync API keys."
                }
            )
            return Result.success(Unit)
        }

        if (!enabled) {
            if (networkMonitor.isOnlineNow()) {
                syncMutex.withLock {
                    val latest = settingsRepository.settingsFlow.first()
                    pushLocalStateLocked(
                        userId = targetUid,
                        settings = latest.copy(
                            apiKeyCloudSyncEnabled = false,
                            localApiKeyUpdatedAtMillis = System.currentTimeMillis()
                        )
                    )
                }
            }
            _syncStatus.value = _syncStatus.value.copy(
                phase = ApiKeyCloudSyncPhase.DISABLED,
                statusDetail = "Firebase API key sync paused. Existing keys stay encrypted locally."
            )
            return Result.success(Unit)
        }

        return syncNowInternal(targetUid, forcePullOrPush = true)
    }

    suspend fun deleteCloudBackup(userId: String? = boundUid ?: auth.currentUser?.uid): Result<Unit> {
        val targetUid = userId?.takeIf { it.isNotBlank() && it != AppSettings.GUEST_UID }
            ?: return Result.failure(IllegalStateException("No signed-in Google account."))
        if (auth.currentUser?.uid != targetUid) {
            return Result.failure(IllegalStateException("Signed-in account mismatch."))
        }
        if (!networkMonitor.isOnlineNow()) {
            return Result.failure(IllegalStateException("Internet connection required to delete cloud backup."))
        }

        return syncMutex.withLock {
            _syncStatus.value = _syncStatus.value.copy(
                phase = ApiKeyCloudSyncPhase.SYNCING,
                statusDetail = "Removing encrypted API key backup from Firebase..."
            )
            firestoreRepository.deleteSyncedApiKeys(targetUid).onSuccess {
                _syncStatus.value = ApiKeySyncUiStatus(
                    phase = if (settingsRepository.settingsFlow.first().apiKeyCloudSyncEnabled) {
                        ApiKeyCloudSyncPhase.SYNCED
                    } else {
                        ApiKeyCloudSyncPhase.DISABLED
                    },
                    lastSyncedAtMillis = System.currentTimeMillis(),
                    hasCloudBackup = false,
                    hasPendingLocalChanges = false,
                    statusDetail = "Cloud API key backup deleted from Firebase."
                )
            }.onFailure { err ->
                _syncStatus.value = _syncStatus.value.copy(
                    phase = ApiKeyCloudSyncPhase.ERROR,
                    statusDetail = err.toFriendlyMessage("Could not remove cloud backup.")
                )
            }
        }
    }

    private suspend fun syncNowInternal(
        userId: String,
        forcePullOrPush: Boolean
    ): Result<Unit> {
        if (auth.currentUser?.uid != userId) {
            return Result.failure(IllegalStateException("Signed-in user mismatch."))
        }
        val settings = settingsRepository.settingsFlow.first()
        if (!networkMonitor.isOnlineNow()) {
            _syncStatus.value = _syncStatus.value.copy(
                phase = ApiKeyCloudSyncPhase.OFFLINE,
                lastSyncedAtMillis = settings.lastApiKeySyncAtMillis,
                hasPendingLocalChanges = settings.localApiKeyUpdatedAtMillis > settings.lastApiKeySyncAtMillis,
                statusDetail = "Offline — using locally encrypted Android Keystore keys."
            )
            return Result.success(Unit)
        }

        return syncMutex.withLock {
            _syncStatus.value = _syncStatus.value.copy(
                phase = ApiKeyCloudSyncPhase.SYNCING,
                statusDetail = "Syncing encrypted API keys with Firebase..."
            )
            val remoteResult = firestoreRepository.getSyncedApiKeys(userId)
            remoteResult.fold(
                onSuccess = { remote ->
                    reconcileWithRemote(userId, remote, forceSyncDisabledCheck = !forcePullOrPush)
                },
                onFailure = { err ->
                    _syncStatus.value = _syncStatus.value.copy(
                        phase = ApiKeyCloudSyncPhase.ERROR,
                        statusDetail = err.toFriendlyMessage("Firebase API key sync failed.")
                    )
                    Result.failure(err)
                }
            )
        }
    }

    private suspend fun reconcileWithRemote(
        userId: String,
        remote: ApiKeySyncProfile?,
        forceSyncDisabledCheck: Boolean = false
    ): Result<Unit> {
        val settings = settingsRepository.settingsFlow.first()
        val localTextKey = settingsRepository.getDecryptedTextApiKey()
        val localVoiceKey = settingsRepository.getDecryptedVoiceApiKey()
        val hasLocalKeys = localTextKey.isNotBlank() || localVoiceKey.isNotBlank()
        val localUpdatedAt = settings.localApiKeyUpdatedAtMillis

        if (remote == null) {
            if (!settings.apiKeyCloudSyncEnabled) {
                _syncStatus.value = ApiKeySyncUiStatus(
                    phase = ApiKeyCloudSyncPhase.DISABLED,
                    lastSyncedAtMillis = settings.lastApiKeySyncAtMillis,
                    hasCloudBackup = false,
                    statusDetail = "Firebase API key sync is paused."
                )
                return Result.success(Unit)
            }
            if (hasLocalKeys ||
                settings.textRoutingMode != ApiRoutingMode.FIREBASE_AI_LOGIC ||
                settings.voiceRoutingMode != ApiRoutingMode.FIREBASE_AI_LOGIC
            ) {
                return pushLocalStateLocked(userId, settings)
            }
            _syncStatus.value = ApiKeySyncUiStatus(
                phase = ApiKeyCloudSyncPhase.SYNCED,
                lastSyncedAtMillis = settings.lastApiKeySyncAtMillis,
                hasCloudBackup = false,
                hasPendingLocalChanges = false,
                statusDetail = "Synced with Firebase. Add an API key anytime to back it up."
            )
            return Result.success(Unit)
        }

        val remoteUpdatedAt = if (remote.clientUpdatedAtMillis > 0L) {
            remote.clientUpdatedAtMillis
        } else {
            remote.updatedAt?.toDate()?.time ?: 0L
        }

        val remoteTextKey = if (remote.encryptedTextApiKey.isNotBlank()) {
            CloudApiKeyCipher.decryptForUser(remote.encryptedTextApiKey, userId, projectScope)
        } else {
            ""
        }
        val remoteVoiceKey = if (remote.encryptedVoiceApiKey.isNotBlank()) {
            CloudApiKeyCipher.decryptForUser(remote.encryptedVoiceApiKey, userId, projectScope)
        } else {
            ""
        }
        val textDecryptOk = remote.encryptedTextApiKey.isBlank() || remoteTextKey.isNotBlank()
        val voiceDecryptOk = remote.encryptedVoiceApiKey.isBlank() || remoteVoiceKey.isNotBlank()
        val hasRemoteKeys = remoteTextKey.isNotBlank() || remoteVoiceKey.isNotBlank()

        if (!remote.syncEnabled) {
            if (remoteUpdatedAt > localUpdatedAt && !forceSyncDisabledCheck) {
                settingsRepository.setApiKeyCloudSyncEnabled(false)
            }
            if (!settingsRepository.settingsFlow.first().apiKeyCloudSyncEnabled) {
                _syncStatus.value = ApiKeySyncUiStatus(
                    phase = ApiKeyCloudSyncPhase.DISABLED,
                    lastSyncedAtMillis = settings.lastApiKeySyncAtMillis,
                    hasCloudBackup = hasRemoteKeys,
                    statusDetail = "Firebase API key sync is paused."
                )
                return Result.success(Unit)
            }
        }

        if (!settings.apiKeyCloudSyncEnabled && localUpdatedAt >= remoteUpdatedAt) {
            _syncStatus.value = ApiKeySyncUiStatus(
                phase = ApiKeyCloudSyncPhase.DISABLED,
                lastSyncedAtMillis = settings.lastApiKeySyncAtMillis,
                hasCloudBackup = hasRemoteKeys,
                statusDetail = "Firebase API key sync is paused."
            )
            return Result.success(Unit)
        }

        val shouldPullFreshDevice = !hasLocalKeys && hasRemoteKeys && localUpdatedAt == 0L
        val shouldPullRemoteNewer = remoteUpdatedAt > localUpdatedAt && textDecryptOk && voiceDecryptOk
        val shouldPushLocalNewer = localUpdatedAt > remoteUpdatedAt ||
            (hasLocalKeys && !hasRemoteKeys && remoteUpdatedAt == 0L)

        return when {
            shouldPullFreshDevice || shouldPullRemoteNewer -> {
                val safeTextKey = if (textDecryptOk) remoteTextKey else localTextKey
                val safeVoiceKey = if (voiceDecryptOk) remoteVoiceKey else localVoiceKey
                val safeTextRouting = if (safeTextKey.isNotBlank()) {
                    remote.resolvedTextRoutingMode()
                } else {
                    ApiRoutingMode.FIREBASE_AI_LOGIC
                }
                val safeVoiceRouting = if (safeVoiceKey.isNotBlank()) {
                    remote.resolvedVoiceRoutingMode()
                } else {
                    ApiRoutingMode.FIREBASE_AI_LOGIC
                }
                val safeTextStatus = if (safeTextKey.isNotBlank()) {
                    remote.resolvedTextKeyStatus().takeIf { it != KeyHealthStatus.NOT_CONFIGURED }
                        ?: KeyHealthStatus.VALID_FORMAT
                } else {
                    KeyHealthStatus.NOT_CONFIGURED
                }
                val safeVoiceStatus = if (safeVoiceKey.isNotBlank()) {
                    remote.resolvedVoiceKeyStatus().takeIf { it != KeyHealthStatus.NOT_CONFIGURED }
                        ?: KeyHealthStatus.VALID_FORMAT
                } else {
                    KeyHealthStatus.NOT_CONFIGURED
                }

                val now = System.currentTimeMillis()
                settingsRepository.restoreSyncedApiKeys(
                    plainTextKey = safeTextKey,
                    plainVoiceKey = safeVoiceKey,
                    textRoutingMode = safeTextRouting,
                    voiceRoutingMode = safeVoiceRouting,
                    textKeyStatus = safeTextStatus,
                    voiceKeyStatus = safeVoiceStatus,
                    syncEnabled = remote.syncEnabled,
                    remoteUpdatedAtMillis = remoteUpdatedAt,
                    syncedAtMillis = now
                )
                _localKeysVersion.value = _localKeysVersion.value + 1L
                _syncStatus.value = ApiKeySyncUiStatus(
                    phase = ApiKeyCloudSyncPhase.SYNCED,
                    lastSyncedAtMillis = now,
                    hasCloudBackup = safeTextKey.isNotBlank() || safeVoiceKey.isNotBlank(),
                    hasPendingLocalChanges = false,
                    statusDetail = if (safeTextKey.isNotBlank() || safeVoiceKey.isNotBlank()) {
                        "Synced & restored encrypted API keys from Firebase."
                    } else {
                        "Synced with Firebase."
                    }
                )
                Result.success(Unit)
            }

            shouldPushLocalNewer -> {
                pushLocalStateLocked(userId, settings)
            }

            else -> {
                val now = System.currentTimeMillis()
                settingsRepository.markApiKeySynced(now)
                _syncStatus.value = ApiKeySyncUiStatus(
                    phase = ApiKeyCloudSyncPhase.SYNCED,
                    lastSyncedAtMillis = now,
                    hasCloudBackup = hasRemoteKeys,
                    hasPendingLocalChanges = false,
                    statusDetail = if (hasRemoteKeys) {
                        "Encrypted API keys are up to date with Firebase."
                    } else {
                        "Synced with Firebase."
                    }
                )
                Result.success(Unit)
            }
        }
    }

    private suspend fun pushLocalStateLocked(
        userId: String,
        settings: AppSettings
    ): Result<Unit> {
        val textKey = settingsRepository.getDecryptedTextApiKey().trim()
        val voiceKey = settingsRepository.getDecryptedVoiceApiKey().trim()
        val encryptedText = if (textKey.isNotEmpty()) {
            CloudApiKeyCipher.encryptForUser(textKey, userId, projectScope)
        } else {
            ""
        }
        val encryptedVoice = if (voiceKey.isNotEmpty()) {
            CloudApiKeyCipher.encryptForUser(voiceKey, userId, projectScope)
        } else {
            ""
        }
        val maskedText = if (textKey.isNotEmpty()) ApiKeyValidator.maskKey(textKey) else "Not set"
        val maskedVoice = if (voiceKey.isNotEmpty()) ApiKeyValidator.maskKey(voiceKey) else "Not set"
        val effectiveTextStatus = if (textKey.isNotEmpty()) {
            settings.textKeyStatus.takeIf { it != KeyHealthStatus.NOT_CONFIGURED }
                ?: KeyHealthStatus.VALID_FORMAT
        } else {
            KeyHealthStatus.NOT_CONFIGURED
        }
        val effectiveVoiceStatus = if (voiceKey.isNotEmpty()) {
            settings.voiceKeyStatus.takeIf { it != KeyHealthStatus.NOT_CONFIGURED }
                ?: KeyHealthStatus.VALID_FORMAT
        } else {
            KeyHealthStatus.NOT_CONFIGURED
        }
        val effectiveTextRouting = if (textKey.isNotEmpty()) {
            settings.textRoutingMode
        } else {
            ApiRoutingMode.FIREBASE_AI_LOGIC
        }
        val effectiveVoiceRouting = if (voiceKey.isNotEmpty()) {
            settings.voiceRoutingMode
        } else {
            ApiRoutingMode.FIREBASE_AI_LOGIC
        }
        val timestampMillis = settings.localApiKeyUpdatedAtMillis.takeIf { it > 0L }
            ?: System.currentTimeMillis()

        val result = firestoreRepository.syncApiKeys(
            userId = userId,
            encryptedTextApiKey = encryptedText,
            encryptedVoiceApiKey = encryptedVoice,
            maskedTextKey = maskedText,
            maskedVoiceKey = maskedVoice,
            textRoutingMode = effectiveTextRouting,
            voiceRoutingMode = effectiveVoiceRouting,
            textKeyStatus = effectiveTextStatus,
            voiceKeyStatus = effectiveVoiceStatus,
            syncEnabled = settings.apiKeyCloudSyncEnabled,
            clientUpdatedAtMillis = timestampMillis
        )

        return result.onSuccess {
            val now = System.currentTimeMillis()
            settingsRepository.markApiKeySynced(now)
            val hasBackup = encryptedText.isNotEmpty() || encryptedVoice.isNotEmpty()
            _syncStatus.value = ApiKeySyncUiStatus(
                phase = if (settings.apiKeyCloudSyncEnabled) {
                    ApiKeyCloudSyncPhase.SYNCED
                } else {
                    ApiKeyCloudSyncPhase.DISABLED
                },
                lastSyncedAtMillis = now,
                hasCloudBackup = hasBackup,
                hasPendingLocalChanges = false,
                statusDetail = when {
                    !settings.apiKeyCloudSyncEnabled -> "Firebase API key sync paused."
                    hasBackup -> "Encrypted API keys synced to Firebase."
                    else -> "Synced with Firebase."
                }
            )
        }.onFailure { err ->
            _syncStatus.value = _syncStatus.value.copy(
                phase = ApiKeyCloudSyncPhase.ERROR,
                hasPendingLocalChanges = true,
                statusDetail = err.toFriendlyMessage("Could not sync API keys to Firebase.")
            )
        }
    }

    private companion object {
        const val TAG = "ApiKeyCloudSyncManager"
    }
}

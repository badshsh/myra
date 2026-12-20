/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.alarms.AlarmTimerKind
import com.example.alarms.AlarmTimerRepository
import com.example.automation.AutomationRepository
import com.example.conversation.UnifiedConversationCoordinator
import com.example.core.NetworkMonitor
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.GuestLocalChatRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.MessageRole
import com.example.domain.model.OrbState
import com.example.domain.model.UserProfile
import com.example.domain.model.VoiceTranscriptEntry
import com.example.gemini.GeminiLiveService
import com.example.media.ChatImageStorage
import com.example.reminders.ReminderRepository
import com.example.tasks.AgentItemType
import com.example.tasks.AgentTaskRepository
import com.example.voice.audio.BackgroundVoiceService
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.commands.VoiceToolExecutor
import com.example.voice.session.SpeakerVoiceDetectionState
import com.example.voice.session.VoiceSessionPhase
import com.example.voice.wakeword.EnrolledSpeakerProfile
import com.example.voice.wakeword.WakeListenerState
import com.example.voice.wakeword.WakeWordProfileStore
import com.google.firebase.ai.type.FunctionCallPart
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import com.google.firebase.appcheck.FirebaseAppCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class AgentDigestSummary(
    val pendingTasksCount: Int = 0,
    val notesCount: Int = 0,
    val activeRemindersCount: Int = 0,
    val activeAlarmsCount: Int = 0,
    val enabledAutomationsCount: Int = 0,
    val nextAgendaLabel: String? = null
)

@HiltViewModel
class VoiceViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val geminiLiveService: GeminiLiveService,
    private val settingsRepository: SettingsRepository,
    private val firestoreRepository: FirestoreRepository,
    private val guestLocalChatRepository: GuestLocalChatRepository,
    private val networkMonitor: NetworkMonitor,
    wakeWordProfileStore: WakeWordProfileStore,
    reminderRepository: ReminderRepository,
    alarmTimerRepository: AlarmTimerRepository,
    automationRepository: AutomationRepository,
    agentTaskRepository: AgentTaskRepository,
    private val voiceToolExecutor: VoiceToolExecutor,
    private val unifiedConversationCoordinator: UnifiedConversationCoordinator,
    private val chatImageStorage: ChatImageStorage,
    private val geminiBrainEngine: com.example.brain.GeminiBrainEngine
) : ViewModel() {

    private var currentUserId: String? = null
    private var currentUserName: String = "Explorer"
    private var latestUserProfile: UserProfile? = null
    private var profileObserverJob: Job? = null
    private val _currentDisplayName = MutableStateFlow("Explorer")
    val currentDisplayName: StateFlow<String> = _currentDisplayName.asStateFlow()
    private val _quickToolNote = MutableStateFlow<String?>(null)
    val quickToolNote: StateFlow<String?> = _quickToolNote.asStateFlow()
    private val _localPermissionRequests = MutableSharedFlow<List<String>>(extraBufferCapacity = 4)

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { FirebaseAppCheck.getInstance().getAppCheckToken(false) }
        }
    }

    val agentDigest: StateFlow<AgentDigestSummary> = combine(
        agentTaskRepository.itemsFlow,
        reminderRepository.remindersFlow,
        alarmTimerRepository.itemsFlow,
        automationRepository.rulesFlow
    ) { items, reminders, alarms, rules ->
        val pendingTasks = items.filter { it.type == AgentItemType.TASK && !it.completed }
        val notes = items.filter { it.type == AgentItemType.NOTE }
        val activeReminders = reminders.filter { it.active }.sortedBy { it.triggerAtMillis }
        val activeAlarms = alarms.filter { it.active }.sortedBy { it.triggerAtMillis }
        val enabledRules = rules.filter { it.enabled }

        val timeFormatter = SimpleDateFormat("h:mm a", Locale.getDefault())
        val nextReminder = activeReminders.firstOrNull()
        val nextAlarm = activeAlarms.firstOrNull()
        val nextAgendaLabel = when {
            nextReminder != null && (nextAlarm == null || nextReminder.triggerAtMillis <= nextAlarm.triggerAtMillis) ->
                "Next reminder: ${nextReminder.title} (${timeFormatter.format(Date(nextReminder.triggerAtMillis))})"
            nextAlarm != null ->
                "Next ${if (nextAlarm.kind == AlarmTimerKind.TIMER) "timer" else "alarm"}: ${nextAlarm.label.ifBlank { "Alert" }} (${timeFormatter.format(Date(nextAlarm.triggerAtMillis))})"
            pendingTasks.isNotEmpty() ->
                "Top task: ${pendingTasks.first().title}"
            else -> null
        }

        AgentDigestSummary(
            pendingTasksCount = pendingTasks.size,
            notesCount = notes.size,
            activeRemindersCount = activeReminders.size,
            activeAlarmsCount = activeAlarms.size,
            enabledAutomationsCount = enabledRules.size,
            nextAgendaLabel = nextAgendaLabel
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AgentDigestSummary()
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

    val orbState: StateFlow<OrbState> = geminiLiveService.orbState
    val sessionPhase: StateFlow<VoiceSessionPhase> = geminiLiveService.sessionPhase
    val inactivitySecondsRemaining: StateFlow<Int?> = geminiLiveService.inactivitySecondsRemaining
    val isMuted: StateFlow<Boolean> = geminiLiveService.isMuted
    val isConnected: StateFlow<Boolean> = geminiLiveService.isConnected
    val audioLevel: StateFlow<Float> = geminiLiveService.audioLevel
    val statusText: StateFlow<String> = geminiLiveService.statusText
    val errorMessage: StateFlow<String?> = geminiLiveService.errorMessage
    val transcripts: StateFlow<List<VoiceTranscriptEntry>> = geminiLiveService.transcripts
    val lastToolSummary: StateFlow<String?> = geminiLiveService.lastToolSummary
    val permissionRequests: SharedFlow<List<String>> = merge(
        geminiLiveService.permissionRequests,
        _localPermissionRequests
    ).shareIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), replay = 0)
    val isForegroundActive: StateFlow<Boolean> = VoiceForegroundBridge.isForegroundActive
    val wakeListenerState: StateFlow<WakeListenerState> = VoiceForegroundBridge.wakeListenerState
    val isOrbOverlayVisible: StateFlow<Boolean> = VoiceForegroundBridge.isOrbOverlayVisible
    val wakeProfile: StateFlow<EnrolledSpeakerProfile?> = wakeWordProfileStore.profileFlow
    val isCameraVisionActive: StateFlow<Boolean> = geminiLiveService.isCameraVisionActive
    val detectedSpeakerVoice: StateFlow<SpeakerVoiceDetectionState> = geminiLiveService.detectedSpeakerVoice
    val activeConversationTitle: StateFlow<String> = unifiedConversationCoordinator.activeConversationTitle

    fun bindUser(userId: String, displayName: String? = null) {
        val userChanged = currentUserId != userId
        if (userChanged) {
            unifiedConversationCoordinator.bindUser(userId)
        }
        if (currentUserId != null && userChanged) {
            if (isConnected.value) {
                geminiLiveService.endSession()
            }
            geminiLiveService.clearTranscripts()
            latestUserProfile = null
            geminiLiveService.updateUserProfile(null)
        }
        currentUserId = userId
        if (!displayName.isNullOrBlank()) {
            currentUserName = displayName
            _currentDisplayName.value = displayName
        }
        if (userChanged) {
            profileObserverJob?.cancel()
            if (userId.isNotBlank() && userId != AppSettings.GUEST_UID) {
                profileObserverJob = viewModelScope.launch {
                    firestoreRepository.observeUserProfile(userId).collectLatest { profile ->
                        if (profile != null) {
                            updateUserProfile(profile)
                        }
                    }
                }
            }
        }
    }

    fun updateUserProfile(profile: UserProfile?) {
        latestUserProfile = profile
        val resolvedName = profile?.effectiveFullName?.ifBlank { null }
        if (resolvedName != null) {
            currentUserName = resolvedName
            _currentDisplayName.value = resolvedName
        }
        geminiLiveService.updateUserProfile(profile)
    }

    fun startOrToggleSession() {
        if (!networkMonitor.isOnlineNow()) return
        if (isConnected.value) {
            toggleMute()
        } else {
            geminiLiveService.startSession(
                settings = settings.value,
                userName = currentUserName,
                userId = currentUserId.orEmpty(),
                userProfile = latestUserProfile
            )
        }
    }

    fun startSession() {
        if (!networkMonitor.isOnlineNow()) return
        geminiLiveService.startSession(
            settings = settings.value,
            userName = currentUserName,
            userId = currentUserId.orEmpty(),
            userProfile = latestUserProfile
        )
    }

    fun reconnect() {
        if (!networkMonitor.isOnlineNow()) return
        geminiLiveService.reconnect(
            settings = settings.value,
            userName = currentUserName,
            userId = currentUserId.orEmpty(),
            userProfile = latestUserProfile
        )
    }

    fun toggleMute() {
        geminiLiveService.toggleMute()
    }

    fun setBackgroundListening(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setBackgroundListeningEnabled(enabled)
            if (enabled && isConnected.value) {
                BackgroundVoiceService.start(context)
            } else {
                BackgroundVoiceService.syncBackgroundState(context)
            }
        }
    }

    fun sendTextInLiveSession(prompt: String) {
        geminiLiveService.sendTextPromptDuringLive(prompt)
    }

    fun setCameraVisionActive(active: Boolean) {
        if (active && !isConnected.value && networkMonitor.isOnlineNow()) {
            geminiLiveService.startSession(
                settings = settings.value,
                userName = currentUserName,
                userId = currentUserId.orEmpty(),
                userProfile = latestUserProfile
            )
        }
        geminiLiveService.setCameraVisionActive(active)
    }

    fun toggleCameraVision() {
        setCameraVisionActive(!isCameraVisionActive.value)
    }

    fun sendLiveCameraFrame(bitmap: Bitmap) {
        geminiLiveService.sendLiveCameraFrame(bitmap)
    }

    fun runQuickTool(toolName: String, args: Map<String, JsonElement>) {
        viewModelScope.launch {
            _quickToolNote.value = "Running ${toolName.replace('_', ' ')}..."
            val report = geminiBrainEngine.executeToolCall(
                call = FunctionCallPart(
                    name = toolName,
                    args = args,
                    id = "voice_quick_${System.currentTimeMillis()}"
                ),
                settings = settings.value,
                intentSummary = "Quick Voice Action",
                promptUserConfirmation = true
            )
            report.missingPermission?.takeIf { it.startsWith("android.permission.") }?.let { perm ->
                _localPermissionRequests.tryEmit(listOf(perm))
            }
            _quickToolNote.value = report.summaryNote
        }
    }

    fun clearQuickToolNote() {
        _quickToolNote.value = null
    }

    suspend fun saveVoiceMediaToGallery(uri: String, isVideo: Boolean): Result<android.net.Uri> =
        if (isVideo) {
            chatImageStorage.saveVideoToGallery(storedUri = uri, displayNamePrefix = "MYRA_VOICE_VIDEO")
        } else {
            chatImageStorage.saveImageToGallery(storedUri = uri, displayNamePrefix = "MYRA_VOICE_IMG")
        }

    fun resolveVoiceShareUri(uri: String): android.net.Uri? =
        chatImageStorage.resolveShareableUri(uri)

    fun cycleSpeakerVoiceGroup() = geminiLiveService.cycleManualSpeakerVoiceGroup()

    fun endSessionAndArchiveIfEnabled() {
        val snapshotTranscripts = transcripts.value.filter { !it.isToolNote }
        val activeSettings = settings.value
        val uid = currentUserId

        geminiLiveService.endSession()

        if (activeSettings.saveVoiceTranscripts && !uid.isNullOrBlank() && snapshotTranscripts.isNotEmpty()) {
            viewModelScope.launch {
                val alreadyUnified = !unifiedConversationCoordinator.activeConversationId.value.isNullOrBlank()
                if (!alreadyUnified) {
                    val firstUserLine = snapshotTranscripts.firstOrNull { it.isUser }?.text
                        ?: "Voice Session"
                    val title = "Voice: ${firstUserLine.take(36)}"
                    val convResult = unifiedConversationCoordinator.ensureActiveConversation(
                        uid = uid,
                        defaultTitle = title,
                        modelName = activeSettings.activeVoiceModel
                    )
                    convResult.onSuccess {
                        snapshotTranscripts.forEach { entry ->
                            unifiedConversationCoordinator.appendMessage(
                                uid = uid,
                                role = if (entry.isUser) MessageRole.USER else MessageRole.MODEL,
                                content = entry.text,
                                modelName = activeSettings.activeVoiceModel,
                                sourceMode = "voice",
                                defaultTitle = title
                            )
                        }
                    }
                }
                geminiLiveService.clearTranscripts()
            }
        }
    }
}

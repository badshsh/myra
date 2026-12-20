package com.example.gemini

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Log
import com.example.automation.AutomationEngine
import com.example.background.AnnouncementEngine
import com.example.background.AnnouncementLanguage
import com.example.conversation.UnifiedConversationCoordinator
import com.example.core.toFriendlyMessage
import com.example.data.repository.SettingsRepository
import com.example.domain.model.ApiRoutingMode
import com.example.domain.model.AppSettings
import com.example.domain.model.ModelCatalog
import com.example.domain.model.OrbState
import com.example.domain.model.UserProfile
import com.example.domain.model.VadSensitivityLevel
import com.example.domain.model.VoiceTranscriptEntry
import java.io.ByteArrayOutputStream
import com.example.memory.MemoryContextAnalyzer
import com.example.memory.MemoryManager
import com.example.memory.MemorySource
import com.example.memory.NaturalLanguageMemoryIntent
import com.example.personality.BehaviorController
import com.example.personality.BehaviorProfileRepository
import com.example.personality.ResponseStyleProcessor
import com.example.voice.audio.BackgroundVoiceService
import com.example.voice.audio.MyraAudioOutputHelper
import com.example.voice.audio.SpeechPlaybackHandle
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.audio.WakeWordSoundEffects
import com.example.voice.commands.VoiceToolExecutor
import com.example.voice.session.LiveSpeakerProfileDetector
import com.example.voice.session.MicOwner
import com.example.voice.session.SmartVoiceSessionController
import com.example.voice.session.SpeakerVoiceDetectionState
import com.example.voice.session.SpeakerVoiceGroup
import com.example.voice.session.VoiceSessionPhase
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ActivityDetectionConfig
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.RealtimeInputConfig
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.SessionResumptionConfig
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.math.sqrt

@OptIn(PublicPreviewAPI::class)
class GeminiLiveService(
    private val context: Context,
    private val voiceToolExecutor: VoiceToolExecutor,
    private val settingsRepository: SettingsRepository,
    private val automationEngine: AutomationEngine,
    private val memoryManager: MemoryManager? = null,
    private val responseStyleProcessor: ResponseStyleProcessor = ResponseStyleProcessor(
        BehaviorController(BehaviorProfileRepository())
    ),
    private val announcementEngine: AnnouncementEngine? = null,
    private val smartVoiceController: SmartVoiceSessionController = SmartVoiceSessionController.createForTest(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    ),
    private val okHttpClient: OkHttpClient = OkHttpClient(),
    private val unifiedConversationCoordinator: UnifiedConversationCoordinator? = null,
    private val geminiBrainEngine: com.example.brain.GeminiBrainEngine? = null
) {

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught coroutine failure in GeminiLiveService", throwable)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)

    private var session: MyraLiveSessionHandle? = null
    private var connectJob: Job? = null
    private var captureJob: Job? = null
    private var receiveJob: Job? = null
    private var reconnectJob: Job? = null
    private var turnDrainJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var playbackHandle: SpeechPlaybackHandle? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var autoGainControl: AutomaticGainControl? = null

    private var activeResumptionHandle: String? = null
    private var latestSettings: AppSettings? = null
    private var latestUserName: String = "Explorer"
    private var latestUserId: String = ""
    @Volatile
    private var latestUserProfile: UserProfile? = null
    private var activeVoiceSessionId: String = "voice_session_default"
    private var userEndedSession = false
    private var pendingVoiceRefreshAfterTurn = false
    private var lastCommittedUserUtterance: String = ""
    private var lastCommittedAssistantUtterance: String = ""
    private val recordedVoiceTurns = mutableListOf<Pair<String, String>>()

    @Volatile
    private var lastPlaybackQueuedUntilMs: Long = 0L

    @Volatile
    private var cachedMemoryContextUserId: String = ""

    @Volatile
    private var cachedMemoryContextText: String = ""

    private val cancelledCallIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    private val _orbState = MutableStateFlow(OrbState.IDLE)
    val orbState: StateFlow<OrbState> = _orbState.asStateFlow()

    val sessionPhase: StateFlow<VoiceSessionPhase> = smartVoiceController.phase
    val inactivitySecondsRemaining: StateFlow<Int?> = smartVoiceController.inactivitySecondsRemaining

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _statusText = MutableStateFlow("Ready for real-time MYRA Voice")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val liveSpeakerDetector = LiveSpeakerProfileDetector()
    private val _detectedSpeakerVoice = MutableStateFlow(SpeakerVoiceDetectionState())
    val detectedSpeakerVoice: StateFlow<SpeakerVoiceDetectionState> = _detectedSpeakerVoice.asStateFlow()

    private val _transcripts = MutableStateFlow<List<VoiceTranscriptEntry>>(emptyList())
    val transcripts: StateFlow<List<VoiceTranscriptEntry>> = _transcripts.asStateFlow()

    private val _lastToolSummary = MutableStateFlow<String?>(null)
    val lastToolSummary: StateFlow<String?> = _lastToolSummary.asStateFlow()

    private val _permissionRequests = MutableSharedFlow<List<String>>(extraBufferCapacity = 4)
    val permissionRequests: SharedFlow<List<String>> = _permissionRequests.asSharedFlow()

    private val _isCameraVisionActive = MutableStateFlow(false)
    val isCameraVisionActive: StateFlow<Boolean> = _isCameraVisionActive.asStateFlow()

    @Volatile
    private var lastVideoFrameSentAtMs: Long = 0L

    private val inputTranscriptBuffer = StringBuilder()
    private val outputTranscriptBuffer = StringBuilder()
    private var activeInputId: String? = null
    private var activeOutputId: String? = null

    init {
        VoiceForegroundBridge.onToggleMuteRequested = { toggleMute() }
        VoiceForegroundBridge.onEndSessionRequested = { endSession() }
        smartVoiceController.setOnTimeoutShutdownListener { reason ->
            endSessionFromInactivityTimeout(reason)
        }

        scope.launch {
            automationEngine.voiceAnnouncements.collect { announcement ->
                appendToolNote("Automation: $announcement")
                val active = session
                if (active != null && _isConnected.value && !active.isClosed()) {
                    try {
                        smartVoiceController.onThinkingStarted()
                        active.sendText("Automation event triggered: $announcement. Announce this briefly to the user.", true)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun buildLiveSystemInstructionText(
        settings: AppSettings,
        userName: String,
        memoryContext: String = "",
        userProfile: UserProfile? = latestUserProfile
    ): String {
        val base = responseStyleProcessor.buildLiveVoiceSystemInstruction(
            settings = settings,
            userName = userName,
            languageSettings = settings.voiceLanguageSettings,
            speakingSpeed = settings.speakingSpeed,
            memoryContext = memoryContext,
            userProfile = userProfile
        )
        val speakerDirective = LiveSpeakerProfileDetector.buildLiveBehaviorDirective(
            state = liveSpeakerDetector.currentState(),
            activePersonalityMode = settings.personalityMode
        )
        val withSpeakerAdaptation = if (speakerDirective != null) {
            "$base\n\n$speakerDirective"
        } else {
            base
        }
        val activeSpeaker = VoiceForegroundBridge.activeSpeakerProfile.value
        val isGuestUnverified = VoiceForegroundBridge.isGuestUnverifiedSpeaker.value
        return when {
            activeSpeaker != null -> buildString {
                append(withSpeakerAdaptation)
                append("\n\n[Active Voice-Identified Speaker]\n")
                append("Speaker Name: ").append(activeSpeaker.name).append('\n')
                append("Preferred Language: ").append(activeSpeaker.preferences.preferredLanguage).append('\n')
                append("Preferred Voice: ").append(activeSpeaker.preferences.resolvedVoiceOption().displayName).append('\n')
                append("Personality Mode: ").append(activeSpeaker.preferences.resolvedPersonalityMode().name).append('\n')
                append("Address the speaker warmly as ").append(activeSpeaker.name)
                append(" and match their preferred language. Security Rule: Voice identification only personalizes responses; sensitive or irreversible Android actions STILL require explicit Device Biometric or Security PIN confirmation.")
            }
            isGuestUnverified -> buildString {
                append(withSpeakerAdaptation)
                append("\n\n[Unverified Guest Speaker Guardrail]\n")
                append("The current speaker triggered the wake word but did not match an enrolled voice profile. Greet politely in Bangla/English (\"Hello! আমি মায়রা। আপনার নাম কী?\"), NEVER auto-save or create a voice profile without explicit owner permission, and require Biometric/PIN confirmation before sensitive actions.")
            }
            else -> withSpeakerAdaptation
        }
    }

    fun cycleManualSpeakerVoiceGroup() {
        val nextGroup = liveSpeakerDetector.currentState().group.nextManualOverride()
        val updated = liveSpeakerDetector.setManualOverride(nextGroup)
        _detectedSpeakerVoice.value = updated
        val activeSettings = latestSettings
        val activeSession = session
        if (updated.group != SpeakerVoiceGroup.UNKNOWN && activeSession != null && !activeSession.isClosed() && activeSettings != null) {
            val directive = LiveSpeakerProfileDetector.buildLiveBehaviorDirective(
                state = updated,
                activePersonalityMode = activeSettings.personalityMode
            )
            if (directive != null) {
                scope.launch {
                    runCatching {
                        activeSession.sendText("[Silent Live Speaker Profile Update]:\n$directive", false)
                    }
                }
            }
        } else if (updated.group == SpeakerVoiceGroup.UNKNOWN && activeSession != null && !activeSession.isClosed()) {
            scope.launch {
                runCatching {
                    activeSession.sendText(
                        "[Silent Live Speaker Profile Update]: Manual speaker lock cleared. Returning to automatic adaptive tone.",
                        false
                    )
                }
            }
        }
    }

    private fun buildLiveModel(
        settings: AppSettings,
        profile: LiveConnectProfile,
        systemInstructionText: String
    ) =
        Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
            modelName = profile.modelName,
            generationConfig = liveGenerationConfig {
                responseModality = ResponseModality.AUDIO
                // Live native-audio models reject explicit speechConfig.languageCode (e.g. bn-BD)
                // and terminate the setup handshake; language is guided via systemInstruction.
                speechConfig = SpeechConfig(
                    voice = Voice(settings.activeVoiceOption.apiVoiceName)
                )
                if (profile.includeTranscription) {
                    inputAudioTranscription = AudioTranscriptionConfig()
                    outputAudioTranscription = AudioTranscriptionConfig()
                }
                if (profile.includeRealtimeInputConfig) {
                    val sens = if (settings.vadSensitivity == VadSensitivityLevel.HIGH) {
                        ActivityDetectionConfig.Sensitivity.HIGH
                    } else {
                        ActivityDetectionConfig.Sensitivity.LOW
                    }
                    val handling = if (settings.interruptionEnabled) {
                        RealtimeInputConfig.ActivityHandling.INTERRUPT
                    } else {
                        RealtimeInputConfig.ActivityHandling.NO_INTERRUPT
                    }
                    realtimeInputConfig = RealtimeInputConfig.builder()
                        .setAutomaticActivityDetection(
                            ActivityDetectionConfig.builder()
                                .setStartSensitivity(sens)
                                .setEndSensitivity(sens)
                                .setPrefixPaddingMs(30)
                                .setSilenceDurationMs(600)
                                .build()
                        )
                        .setActivityHandling(handling)
                        .setTurnCoverage(RealtimeInputConfig.TurnCoverage.ONLY_ACTIVITY)
                        .build()
                }
            },
            tools = if (profile.includeTools) listOf(VoiceToolRegistry.voiceTool) else emptyList(),
            systemInstruction = content {
                text(systemInstructionText)
            }
        )

    fun updateUserProfile(profile: UserProfile?) {
        val previous = latestUserProfile
        latestUserProfile = profile
        val resolvedName = profile?.effectiveFullName?.ifBlank { null }
        if (resolvedName != null) {
            latestUserName = resolvedName
        }
        if (profile == null || !hasProfileChanged(previous, profile)) return
        val activeSession = session
        if (activeSession != null && _isConnected.value && !activeSession.isClosed()) {
            val summary = buildList {
                if (profile.effectiveFullName.isNotBlank()) add("Name=${profile.effectiveFullName}")
                if (profile.username.isNotBlank()) add("Username=@${profile.username.removePrefix("@")}")
                if (profile.country.isNotBlank()) add("Country=${profile.country}")
                if (profile.effectiveLanguage.isNotBlank()) add("Language=${profile.effectiveLanguage}")
                if (profile.bio.isNotBlank()) add("Bio=${profile.bio}")
            }.joinToString(", ")
            if (summary.isNotBlank()) {
                scope.launch {
                    runCatching {
                        activeSession.sendText("[Updated User Profile Context: $summary]", false)
                    }
                }
            }
        }
    }

    private fun hasProfileChanged(previous: UserProfile?, next: UserProfile): Boolean {
        if (previous == null) return true
        return previous.effectiveFullName != next.effectiveFullName ||
            previous.username != next.username ||
            previous.bio != next.bio ||
            previous.country != next.country ||
            previous.effectiveLanguage != next.effectiveLanguage ||
            previous.email != next.email ||
            previous.phoneNumber != next.phoneNumber
    }

    @SuppressLint("MissingPermission")
    fun startSession(
        settings: AppSettings,
        userName: String = latestUserName,
        userId: String = latestUserId,
        skipActivationAnnouncement: Boolean = false,
        userProfile: UserProfile? = latestUserProfile
    ) {
        if (_orbState.value == OrbState.CONNECTING || _isConnected.value) return
        latestSettings = settings
        if (userProfile != null) {
            latestUserProfile = userProfile
        }
        latestUserName = userProfile?.effectiveFullName?.ifBlank { null }
            ?: userName.ifBlank { latestUserName }
        if (userId.isNotBlank()) latestUserId = userId
        activeVoiceSessionId = "voice_${UUID.randomUUID()}"
        recordedVoiceTurns.clear()
        lastCommittedUserUtterance = ""
        lastCommittedAssistantUtterance = ""
        userEndedSession = false
        pendingVoiceRefreshAfterTurn = false
        _errorMessage.value = null
        _orbState.value = OrbState.CONNECTING
        _statusText.value = "Connecting to ${ModelCatalog.displayLabelForModel(settings.activeVoiceModel)}..."
        smartVoiceController.beginManualActivation()

        launchConnectJob(
            settings = settings,
            userName = latestUserName,
            resumeHandle = null,
            playActivationAnnouncement = !skipActivationAnnouncement,
            startProfileIndex = 0
        )
    }

    private fun launchConnectJob(
        settings: AppSettings,
        userName: String,
        resumeHandle: String?,
        playActivationAnnouncement: Boolean = false,
        startProfileIndex: Int = 0
    ) {
        connectJob?.cancel()
        connectJob = scope.launch {
            connectAndStream(
                settings = settings,
                userName = userName,
                resumeHandle = resumeHandle,
                playActivationAnnouncement = playActivationAnnouncement,
                startProfileIndex = startProfileIndex
            )
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectAndStream(
        settings: AppSettings,
        userName: String,
        resumeHandle: String?,
        playActivationAnnouncement: Boolean = false,
        startProfileIndex: Int = 0
    ) {
        try {
            cleanupSessionResources(keepTranscripts = true)
            val mm = memoryManager
            val uid = latestUserId
            val fastCachedContext = if (uid.isNotBlank() && cachedMemoryContextUserId == uid) {
                cachedMemoryContextText
            } else {
                ""
            }
            val memoryContext = if (uid.isNotBlank() && mm != null) {
                val liveFetch = runCatching {
                    withTimeoutOrNull(220L) {
                        mm.buildMemoryContextForPrompt(
                            userId = uid,
                            query = "user profile identity preferences ongoing projects instructions decisions previous conversation",
                            activeConversationId = activeVoiceSessionId,
                            limit = 8
                        )
                    }
                }.getOrNull()
                if (!liveFetch.isNullOrBlank()) {
                    cachedMemoryContextUserId = uid
                    cachedMemoryContextText = liveFetch
                    liveFetch
                } else {
                    if (fastCachedContext.isBlank()) {
                        scope.launch(Dispatchers.IO) {
                            runCatching {
                                val warmed = mm.buildMemoryContextForPrompt(
                                    userId = uid,
                                    query = "user profile identity preferences ongoing projects instructions decisions previous conversation",
                                    activeConversationId = activeVoiceSessionId,
                                    limit = 8
                                )
                                if (warmed.isNotBlank()) {
                                    cachedMemoryContextUserId = uid
                                    cachedMemoryContextText = warmed
                                }
                            }
                        }
                    }
                    fastCachedContext
                }
            } else {
                ""
            }

            val coordinator = unifiedConversationCoordinator
            val sharedThreadSeed = if (uid.isNotBlank() && coordinator != null) {
                runCatching {
                    withTimeoutOrNull(220L) {
                        coordinator.buildRecentVoiceSeedContext(uid, maxMessages = 8)
                    }
                }.getOrNull().orEmpty()
            } else {
                ""
            }
            val combinedLiveContext = listOf(memoryContext, sharedThreadSeed)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")

            // Prepare AudioTrack playback handle cleanly so audio output is ready the instant Live connects
            setupAudioPlayback(settings.voiceOutputVolume)

            val systemInstructionText = buildLiveSystemInstructionText(settings, userName, combinedLiveContext)
            val customVoiceKey = if (settings.voiceRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY) {
                settingsRepository.getDecryptedVoiceApiKey()
            } else {
                ""
            }
            val profiles = buildLiveConnectProfiles(settings.activeVoiceModel)
            var connectedHandle: MyraLiveSessionHandle? = null
            var connectedProfileIndex = startProfileIndex
            var lastConnectError: Throwable? = null

            for (idx in startProfileIndex.coerceAtLeast(0) until profiles.size) {
                val profile = profiles[idx]
                try {
                    connectedHandle = if (customVoiceKey.isNotBlank()) {
                        ByokGeminiLiveClient.connect(
                            okHttpClient = okHttpClient,
                            apiKey = customVoiceKey,
                            profile = profile,
                            settings = settings,
                            systemInstructionText = systemInstructionText,
                            resumeHandle = resumeHandle
                        )
                    } else {
                        val liveModel = buildLiveModel(settings, profile, systemInstructionText)
                        val sdkSession = withTimeout(18_000L) {
                            if (resumeHandle.isNullOrBlank()) {
                                liveModel.connect()
                            } else {
                                liveModel.connect(SessionResumptionConfig(handle = resumeHandle))
                            }
                        }
                        FirebaseLiveSessionAdapter(sdkSession)
                    }
                    connectedProfileIndex = idx
                    break
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Exception) {
                    lastConnectError = err
                    Log.w(TAG, "Live connect failed with profile[$idx]=${profile}: ${err.message}")
                    if (isNonRetryableLiveAuthError(err) || idx == profiles.lastIndex) {
                        throw err
                    }
                }
            }

            val liveSession = connectedHandle ?: throw (lastConnectError ?: IllegalStateException("Unable to establish MYRA Live channel."))
            session = liveSession
            _isConnected.value = true
            VoiceForegroundBridge.setLiveSessionActive(true)
            val activeVoice = settings.activeVoiceOption

            if (settings.backgroundListeningEnabled || settings.wakeWordAlwaysOnEnabled || settings.backgroundOrbEnabled) {
                BackgroundVoiceService.start(context)
                BackgroundVoiceService.updateStatus(context, "Listening · ${activeVoice.displayName}")
            }

            VoiceForegroundBridge.awaitWakeMicReleased(150L)

            if (playActivationAnnouncement) {
                val effectiveCallName = latestUserProfile?.effectiveCallForYouName(settings.callForYouName)
                    ?: settings.callForYouName
                smartVoiceController.claimActivationAnnouncement(
                    personalityMode = settings.personalityMode,
                    callForYouName = effectiveCallName
                )
                smartVoiceController.markActivationAnnouncementComplete()
            }

            smartVoiceController.setMicOwner(MicOwner.LIVE_VOICE)
            _orbState.value = if (_isMuted.value) OrbState.IDLE else OrbState.LISTENING
            _statusText.value = "Connected · ${activeVoice.displayName} (${settings.voiceLanguageSettings.defaultLanguage})"
            smartVoiceController.onLiveVoiceConnectedReady(startWaitingTimer = !_isMuted.value)

            startMicrophoneCapture(liveSession, settings)
            startReceivingMessages(liveSession, settings, connectedProfileIndex, profiles.size)
        } catch (e: CancellationException) {
            playbackHandle?.release()
            playbackHandle = null
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "MYRA Live connection failed", e)
            playbackHandle?.release()
            playbackHandle = null
            VoiceForegroundBridge.setLiveSessionActive(false)
            smartVoiceController.onSessionShutdownCompleted()
            if (settings.wakeWordSoundEffectsEnabled) {
                smartVoiceController.activateEchoCooldown(1100L)
            }
            WakeWordSoundEffects.playDisconnectChimeAsync(
                context = context,
                outputVolume = settings.voiceOutputVolume,
                enabled = settings.wakeWordSoundEffectsEnabled
            )
            if (settings.wakeWordAlwaysOnEnabled || settings.backgroundOrbEnabled) {
                BackgroundVoiceService.syncBackgroundState(context)
            } else {
                BackgroundVoiceService.stop(context)
            }
            _isConnected.value = false
            _isCameraVisionActive.value = false
            _orbState.value = OrbState.ERROR
            _audioLevel.value = 0f
            _errorMessage.value = e.toFriendlyMessage("Unable to start MYRA Live session.")
            _statusText.value = "Disconnected"
        }
    }

    private fun setupAudioPlayback(outputVolume: Float) {
        playbackHandle?.release()
        playbackHandle = MyraAudioOutputHelper.createSpeechPlayback(
            context = context,
            sampleRate = OUTPUT_SAMPLE_RATE,
            outputVolume = outputVolume
        )
    }

    @SuppressLint("MissingPermission")
    private fun startMicrophoneCapture(liveSession: MyraLiveSessionHandle, settings: AppSettings) {
        val chunkBytes = settings.audioQuality.inputChunkBytes
        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(chunkBytes * 2)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Microphone AudioRecord failed to initialize.")
        }
        audioRecord = recorder

        val sessionId = recorder.audioSessionId
        if (settings.echoCancellationEnabled && AcousticEchoCanceler.isAvailable()) {
            echoCanceler = AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
        }
        if (settings.noiseSuppressionEnabled && NoiseSuppressor.isAvailable()) {
            noiseSuppressor = NoiseSuppressor.create(sessionId)?.apply { enabled = true }
        }
        if (settings.autoGainControl && AutomaticGainControl.isAvailable()) {
            autoGainControl = AutomaticGainControl.create(sessionId)?.apply { enabled = true }
        }

        recorder.startRecording()

        captureJob = scope.launch {
            val buffer = ByteArray(chunkBytes)
            var consecutiveSpeechFrames = 0
            var silentAfterSpeechFrames = 0
            try {
                while (isActive && !liveSession.isClosed()) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        if (!_isMuted.value) {
                            val rawChunk = buffer.copyOf(read)
                            val gain = latestSettings?.micSensitivityGain ?: settings.micSensitivityGain
                            val processedChunk = applyPcmGain(rawChunk, gain)
                            val rms = computeRmsNormalized(processedChunk)
                            val isSelfSpeaking = smartVoiceController.isEchoSuppressionActive()
                            if (!isSelfSpeaking && _orbState.value != OrbState.SPEAKING) {
                                _audioLevel.value = (_audioLevel.value * 0.45f) + (rms * 0.55f)
                            }
                            if (!isSelfSpeaking) {
                                if (rms >= USER_SPEECH_RMS_THRESHOLD) {
                                    consecutiveSpeechFrames += 1
                                    silentAfterSpeechFrames = 0
                                    if (consecutiveSpeechFrames >= 2) {
                                        smartVoiceController.onUserSpeechDetected()
                                        if (_orbState.value == OrbState.IDLE) {
                                            _orbState.value = OrbState.LISTENING
                                        }
                                    }
                                    val changedSpeaker = liveSpeakerDetector.processPcm16(processedChunk)
                                    if (changedSpeaker != null) {
                                        _detectedSpeakerVoice.value = changedSpeaker
                                        val activeMode = (latestSettings ?: settings).personalityMode
                                        val directive = LiveSpeakerProfileDetector.buildLiveBehaviorDirective(
                                            state = changedSpeaker,
                                            activePersonalityMode = activeMode
                                        )
                                        if (directive != null && !liveSession.isClosed()) {
                                            scope.launch {
                                                runCatching {
                                                    liveSession.sendText(
                                                        "[Silent Live Speaker Profile Adaptation]:\n$directive",
                                                        false
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    consecutiveSpeechFrames = 0
                                    if (smartVoiceController.phase.value == VoiceSessionPhase.USER_SPEAKING) {
                                        silentAfterSpeechFrames += 1
                                        if (silentAfterSpeechFrames >= 14) {
                                            smartVoiceController.onProcessingStarted()
                                            silentAfterSpeechFrames = 0
                                        }
                                    }
                                }
                                liveSession.sendAudioPcm(processedChunk)
                            }
                        } else if (_orbState.value != OrbState.SPEAKING) {
                            _audioLevel.value = 0f
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Mic capture loop ended: ${e.message}")
            }
        }
    }

    private fun startReceivingMessages(
        liveSession: MyraLiveSessionHandle,
        settings: AppSettings,
        activeProfileIndex: Int,
        totalProfiles: Int
    ) {
        receiveJob = scope.launch {
            var receivedAnyServerEvent = false
            try {
                liveSession.events().collect { event: MyraLiveEvent ->
                    when (event) {
                        is MyraLiveEvent.Content -> {
                            receivedAnyServerEvent = true
                            handleServerContent(event)
                        }
                        is MyraLiveEvent.ToolCall -> {
                            receivedAnyServerEvent = true
                            handleToolCalls(liveSession, event)
                        }
                        is MyraLiveEvent.ToolCallCancellation -> {
                            cancelledCallIds.addAll(event.functionIds)
                        }
                        is MyraLiveEvent.ResumptionUpdate -> {
                            if (event.resumable && !event.newHandle.isNullOrBlank()) {
                                activeResumptionHandle = event.newHandle
                            }
                        }
                        is MyraLiveEvent.GoAway -> {
                            Log.w(TAG, "Server GoAway received, reconnecting smoothly...")
                            _statusText.value = "Refreshing live session..."
                            scheduleReconnect()
                        }
                    }
                }
                if (!userEndedSession && _isConnected.value) {
                    if (!receivedAnyServerEvent && activeProfileIndex + 1 < totalProfiles) {
                        Log.w(TAG, "Channel closed before first turn; retrying fallback Live profile ${activeProfileIndex + 1}")
                        _orbState.value = OrbState.CONNECTING
                        _statusText.value = "Switching voice channel..."
                        // Detach receiveJob reference before launching next connect so cleanup does not cancel the caller.
                        receiveJob = null
                        launchConnectJob(
                            settings = settings,
                            userName = latestUserName,
                            resumeHandle = null,
                            playActivationAnnouncement = false,
                            startProfileIndex = activeProfileIndex + 1
                        )
                        return@launch
                    } else {
                        scheduleReconnect()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Live receive stream interrupted", e)
                if (!userEndedSession) {
                    if (!receivedAnyServerEvent &&
                        !isNonRetryableLiveAuthError(e) &&
                        activeProfileIndex + 1 < totalProfiles
                    ) {
                        Log.w(TAG, "Early channel failure; falling back to Live profile ${activeProfileIndex + 1}")
                        _orbState.value = OrbState.CONNECTING
                        _statusText.value = "Retrying compatible voice engine..."
                        receiveJob = null
                        launchConnectJob(
                            settings = settings,
                            userName = latestUserName,
                            resumeHandle = null,
                            playActivationAnnouncement = false,
                            startProfileIndex = activeProfileIndex + 1
                        )
                        return@launch
                    }
                    VoiceForegroundBridge.setLiveSessionActive(false)
                    smartVoiceController.onSessionShutdownCompleted()
                    cleanupSessionResources(keepTranscripts = true)
                    val s = latestSettings ?: runCatching { settingsRepository.settingsFlow.first() }.getOrNull()
                    if (s?.wakeWordSoundEffectsEnabled != false) {
                        smartVoiceController.activateEchoCooldown(1100L)
                    }
                    WakeWordSoundEffects.playDisconnectChimeAsync(
                        context = context,
                        outputVolume = s?.voiceOutputVolume ?: 1.0f,
                        enabled = s?.wakeWordSoundEffectsEnabled ?: true
                    )
                    if ((s?.wakeWordAlwaysOnEnabled == true || s?.backgroundOrbEnabled == true) &&
                        !VoiceForegroundBridge.isBackgroundManuallyPaused.value
                    ) {
                        BackgroundVoiceService.syncBackgroundState(context)
                    } else {
                        BackgroundVoiceService.stop(context)
                    }
                    _isConnected.value = false
                    _isCameraVisionActive.value = false
                    _orbState.value = OrbState.ERROR
                    _audioLevel.value = 0f
                    _errorMessage.value = e.toFriendlyMessage("Live voice stream disconnected.")
                    _statusText.value = "Connection lost"
                }
            }
        }
    }

    private suspend fun handleToolCalls(liveSession: MyraLiveSessionHandle, toolCall: MyraLiveEvent.ToolCall) {
        _orbState.value = OrbState.THINKING
        _statusText.value = "Executing command..."
        smartVoiceController.onProcessingStarted()

        val activeCalls = toolCall.functionCalls.filter { call ->
            val callId = call.id
            callId == null || !cancelledCallIds.remove(callId)
        }
        if (activeCalls.isEmpty()) return

        _statusText.value = if (activeCalls.size > 1) {
            "Orchestrating ${activeCalls.size} commands..."
        } else {
            when (activeCalls.first().name) {
                "generate_image" -> "Generating AI photo..."
                "generate_video" -> "Synthesizing AI video..."
                "screen_interact" -> "Touching screen control..."
                else -> "Executing command..."
            }
        }

        val activeSettings = latestSettings ?: AppSettings()
        val reports = try {
            if (geminiBrainEngine != null) {
                geminiBrainEngine.executeToolCallsBatch(
                    calls = activeCalls,
                    settings = activeSettings,
                    intentSummary = "Live Voice Command",
                    promptUserConfirmation = true
                )
            } else {
                activeCalls.map { voiceToolExecutor.execute(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Tool execution error for batch", e)
            val errMsg = "Command failed: ${e.localizedMessage ?: "unexpected error"}"
            activeCalls.map { call ->
                com.example.voice.commands.VoiceToolExecutionReport(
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

        val responses = mutableListOf<FunctionResponsePart>()
        activeCalls.zip(reports).forEach { (call, report) ->
            val callId = call.id
            if (callId != null && cancelledCallIds.remove(callId)) {
                return@forEach
            }
            responses += report.responsePart
            report.missingPermission?.takeIf { it.startsWith("android.permission.") }?.let { perm ->
                _permissionRequests.tryEmit(listOf(perm))
            }
            report.attachedImageBitmap?.let { screenBmp ->
                val bytes = encodeScaledJpeg(screenBmp, maxDimension = 768, quality = 74)
                if (bytes.isNotEmpty() && !liveSession.isClosed()) {
                    runCatching {
                        liveSession.sendVideoJpeg(bytes)
                    }
                }
            }
            _lastToolSummary.value = report.summaryNote
            appendToolNote(
                note = report.summaryNote,
                mediaUri = report.generatedMediaUri.orEmpty(),
                isVideoMedia = report.generatedMediaIsVideo
            )
            val generatedUri = report.generatedMediaUri
            val uid = latestUserId
            if (!generatedUri.isNullOrBlank() && uid.isNotBlank() && unifiedConversationCoordinator != null) {
                val modelId = if (report.generatedMediaIsVideo) {
                    ModelCatalog.FREE_AI_VIDEO_MODEL
                } else {
                    latestSettings?.imageModelId ?: ModelCatalog.DEFAULT_IMAGE_MODEL
                }
                val isVideo = report.generatedMediaIsVideo
                scope.launch {
                    runCatching {
                        unifiedConversationCoordinator.appendMessage(
                            uid = uid,
                            role = com.example.domain.model.MessageRole.MODEL,
                            content = report.summaryNote,
                            modelName = modelId,
                            hasImage = !isVideo,
                            imageUri = generatedUri,
                            sourceMode = if (isVideo) "video_gen" else "image_gen",
                            defaultTitle = report.generatedMediaTitle
                        )
                    }
                }
            }
            if (report.requiresSessionRefresh) {
                pendingVoiceRefreshAfterTurn = true
            }
        }

        if (responses.isNotEmpty() && !liveSession.isClosed()) {
            liveSession.sendFunctionResponses(responses)
        }
    }

    private fun handleServerContent(serverContent: MyraLiveEvent.Content) {
        if (serverContent.interrupted) {
            turnDrainJob?.cancel()
            turnDrainJob = null
            lastPlaybackQueuedUntilMs = 0L
            flushPlaybackBuffer()
            commitOutputTranscriptIfAny()
            smartVoiceController.onInterruptedByUser()
            _orbState.value = OrbState.INTERRUPTED
            _statusText.value = "Interrupted — listening..."
            _audioLevel.value = 0.25f
            scope.launch {
                delay(450)
                if (_orbState.value == OrbState.INTERRUPTED && _isConnected.value) {
                    _orbState.value = if (_isMuted.value) OrbState.IDLE else OrbState.LISTENING
                    _statusText.value = if (_isMuted.value) "Microphone muted" else "Listening..."
                    if (!_isMuted.value) {
                        smartVoiceController.onLiveVoiceConnectedReady(startWaitingTimer = true)
                    }
                }
            }
            return
        }

        serverContent.inputTranscription?.let { chunk ->
            if (chunk.isNotEmpty()) {
                smartVoiceController.onUserSpeechDetected()
                inputTranscriptBuffer.append(chunk)
                val accumulated = inputTranscriptBuffer.toString()
                if (voiceToolExecutor.checkAndTriggerSocialEmergencyStop(accumulated)) {
                    _statusText.value = "Stopped social automation ('Myra Stop')"
                    _lastToolSummary.value = "Emergency stop: Facebook automation cancelled immediately."
                    appendToolNote("Stopped social media automation immediately ('Myra Stop').")
                }
                upsertLiveTranscript(isUser = true, text = accumulated)
                if (_orbState.value == OrbState.LISTENING) {
                    _orbState.value = OrbState.THINKING
                    _statusText.value = "Thinking..."
                }
            }
        }

        serverContent.outputTranscription?.let { chunk ->
            if (chunk.isNotEmpty()) {
                commitInputTranscriptIfAny()
                outputTranscriptBuffer.append(chunk)
                upsertLiveTranscript(isUser = false, text = outputTranscriptBuffer.toString())
            }
        }

        for (bytes in serverContent.audioPcmChunks) {
            turnDrainJob?.cancel()
            turnDrainJob = null
            commitInputTranscriptIfAny()
            smartVoiceController.onMyraSpeakingStarted()
            _orbState.value = OrbState.SPEAKING
            _statusText.value = "MYRA is speaking..."
            _audioLevel.value = (_audioLevel.value * 0.35f) + (computeRmsNormalized(bytes) * 0.65f)
            val durationMs = ((bytes.size / 2L) * 1000L) / OUTPUT_SAMPLE_RATE
            val now = System.currentTimeMillis()
            lastPlaybackQueuedUntilMs = maxOf(lastPlaybackQueuedUntilMs, now) + durationMs
            playbackHandle?.writePcm(bytes)
        }

        if (serverContent.turnComplete) {
            commitInputTranscriptIfAny()
            commitOutputTranscriptIfAny()
            flushVoiceTurnToMemory()
            _audioLevel.value = 0f
            if (pendingVoiceRefreshAfterTurn) {
                pendingVoiceRefreshAfterTurn = false
                scope.launch {
                    delay(350)
                    val refreshed = settingsRepository.settingsFlow.first()
                    latestSettings = refreshed
                    reconnect(refreshed, latestUserName)
                }
            } else if (_isConnected.value) {
                val remainingDrainMs = (lastPlaybackQueuedUntilMs - System.currentTimeMillis()).coerceIn(0L, 1800L)
                turnDrainJob?.cancel()
                turnDrainJob = scope.launch {
                    if (remainingDrainMs > 0L) {
                        delay(remainingDrainMs)
                    }
                    lastPlaybackQueuedUntilMs = 0L
                    if (_isConnected.value && !userEndedSession) {
                        _orbState.value = if (_isMuted.value) OrbState.IDLE else OrbState.LISTENING
                        _statusText.value = if (_isMuted.value) "Microphone muted" else "Listening..."
                        if (_isMuted.value) {
                            smartVoiceController.onMicrophoneMuted()
                        } else {
                            smartVoiceController.onMyraSpeakingFinished()
                        }
                    }
                }
            }
        }
    }

    private fun flushPlaybackBuffer() {
        playbackHandle?.flush()
    }

    private fun commitInputTranscriptIfAny() {
        if (inputTranscriptBuffer.isNotEmpty()) {
            val spoken = inputTranscriptBuffer.toString().trim()
            if (spoken.isNotBlank()) {
                lastCommittedUserUtterance = spoken
                maybeInjectDynamicRecallContext(spoken)
            }
            inputTranscriptBuffer.clear()
            activeInputId = null
        }
    }

    private fun commitOutputTranscriptIfAny() {
        if (outputTranscriptBuffer.isNotEmpty()) {
            val replied = outputTranscriptBuffer.toString().trim()
            if (replied.isNotBlank()) {
                lastCommittedAssistantUtterance = replied
            }
            outputTranscriptBuffer.clear()
            activeOutputId = null
        }
    }

    private fun flushVoiceTurnToMemory() {
        val uid = latestUserId
        val mm = memoryManager
        val userUtterance = lastCommittedUserUtterance.trim()
        val assistantUtterance = lastCommittedAssistantUtterance.trim()
        if (uid.isBlank() || (userUtterance.isBlank() && assistantUtterance.isBlank())) return

        lastCommittedUserUtterance = ""
        lastCommittedAssistantUtterance = ""
        if (userUtterance.isNotBlank()) {
            recordedVoiceTurns += userUtterance to assistantUtterance
        }

        val voiceModel = latestSettings?.activeVoiceModel ?: ModelCatalog.DEFAULT_LIVE_MODEL
        val shouldSyncToChat = latestSettings?.saveVoiceTranscripts ?: true
        val recentHistory = recordedVoiceTurns.takeLast(4).map { it.first }
        scope.launch {
            if (shouldSyncToChat && unifiedConversationCoordinator != null) {
                runCatching {
                    unifiedConversationCoordinator.appendVoiceTurn(
                        uid = uid,
                        userText = userUtterance,
                        assistantText = assistantUtterance,
                        voiceModelName = voiceModel
                    )
                }
            }
            if (mm != null && userUtterance.isNotBlank()) {
                runCatching {
                    mm.processConversationTurn(
                        userId = uid,
                        conversationId = unifiedConversationCoordinator?.activeConversationId?.value ?: activeVoiceSessionId,
                        userText = userUtterance,
                        assistantText = assistantUtterance,
                        source = MemorySource.VOICE_CHAT,
                        historySnippets = recentHistory
                    )
                }
            }
        }
    }

    private fun maybeInjectDynamicRecallContext(spokenUserText: String) {
        val uid = latestUserId
        val mm = memoryManager ?: return
        val activeSession = session ?: return
        if (uid.isBlank() || activeSession.isClosed()) return

        val intent = MemoryContextAnalyzer.detectIntent(spokenUserText)
        if (intent == NaturalLanguageMemoryIntent.RECALL ||
            intent == NaturalLanguageMemoryIntent.CONTINUE_PROJECT ||
            intent == NaturalLanguageMemoryIntent.FORGET
        ) {
            scope.launch {
                runCatching {
                    if (intent == NaturalLanguageMemoryIntent.FORGET) {
                        mm.processConversationTurn(
                            userId = uid,
                            conversationId = activeVoiceSessionId,
                            userText = spokenUserText,
                            assistantText = "",
                            source = MemorySource.EXPLICIT_COMMAND,
                            historySnippets = recordedVoiceTurns.takeLast(3).map { it.first }
                        )
                    } else {
                        val freshContext = mm.buildMemoryContextForPrompt(
                            userId = uid,
                            query = spokenUserText,
                            activeConversationId = activeVoiceSessionId,
                            limit = 8
                        )
                        if (freshContext.isNotBlank() && !activeSession.isClosed()) {
                            activeSession.sendText(
                                "[Silent Long-Term Memory Recall]:\n$freshContext",
                                false
                            )
                        }
                    }
                }
            }
        }
    }

    private fun appendToolNote(
        note: String,
        mediaUri: String = "",
        isVideoMedia: Boolean = false
    ) {
        if (note.isBlank() && mediaUri.isBlank()) return
        val entry = VoiceTranscriptEntry(
            id = UUID.randomUUID().toString(),
            isUser = false,
            text = note,
            isToolNote = true,
            mediaUri = mediaUri,
            isVideoMedia = isVideoMedia
        )
        _transcripts.value = (_transcripts.value + entry).takeLast(40)
    }

    private fun upsertLiveTranscript(isUser: Boolean, text: String) {
        val current = _transcripts.value.toMutableList()
        val id = if (isUser) {
            activeInputId ?: UUID.randomUUID().toString().also { activeInputId = it }
        } else {
            activeOutputId ?: UUID.randomUUID().toString().also { activeOutputId = it }
        }
        val idx = current.indexOfFirst { it.id == id }
        val entry = VoiceTranscriptEntry(id = id, isUser = isUser, text = text.trim())
        if (idx >= 0) {
            current[idx] = entry
        } else {
            current.add(entry)
        }
        _transcripts.value = current.takeLast(40)
    }

    private fun scheduleReconnect() {
        val settings = latestSettings ?: return
        if (reconnectJob?.isActive == true || userEndedSession) return
        reconnectJob = scope.launch {
            _orbState.value = OrbState.CONNECTING
            _statusText.value = "Reconnecting live session..."
            delay(1000)
            launchConnectJob(settings, latestUserName, activeResumptionHandle)
        }
    }

    fun reconnect(
        settings: AppSettings,
        userName: String = latestUserName,
        userId: String = latestUserId,
        userProfile: UserProfile? = latestUserProfile
    ) {
        latestSettings = settings
        if (userProfile != null) {
            latestUserProfile = userProfile
        }
        latestUserName = userProfile?.effectiveFullName?.ifBlank { null }
            ?: userName.ifBlank { latestUserName }
        if (userId.isNotBlank()) latestUserId = userId
        userEndedSession = false
        _errorMessage.value = null
        _orbState.value = OrbState.CONNECTING
        _statusText.value = "Reconnecting..."
        launchConnectJob(settings, latestUserName, activeResumptionHandle)
    }

    fun toggleMute() {
        val next = !_isMuted.value
        _isMuted.value = next
        if (_isConnected.value) {
            if (next) {
                _audioLevel.value = 0f
                smartVoiceController.onMicrophoneMuted()
                if (_orbState.value == OrbState.LISTENING) {
                    _orbState.value = OrbState.IDLE
                    _statusText.value = "Microphone muted"
                }
                BackgroundVoiceService.updateStatus(context, "Microphone muted")
            } else {
                smartVoiceController.onLiveVoiceConnectedReady(startWaitingTimer = true)
                if (_orbState.value == OrbState.IDLE) {
                    _orbState.value = OrbState.LISTENING
                    _statusText.value = "Listening..."
                }
                BackgroundVoiceService.updateStatus(context, "Listening in background")
            }
        }
    }

    fun sendTextPromptDuringLive(prompt: String) {
        val activeSession = session ?: return
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        scope.launch {
            try {
                if (voiceToolExecutor.checkAndTriggerSocialEmergencyStop(clean)) {
                    _statusText.value = "Stopped social automation ('Myra Stop')"
                    _lastToolSummary.value = "Emergency stop: Facebook automation cancelled immediately."
                    appendToolNote("Stopped social media automation immediately ('Myra Stop').")
                }
                smartVoiceController.onThinkingStarted()
                _orbState.value = OrbState.THINKING
                _statusText.value = "Thinking..."
                lastCommittedUserUtterance = clean
                maybeInjectDynamicRecallContext(clean)
                _transcripts.value = (_transcripts.value + VoiceTranscriptEntry(
                    id = UUID.randomUUID().toString(),
                    isUser = true,
                    text = clean
                )).takeLast(40)
                activeSession.sendText(clean, true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorMessage.value = e.toFriendlyMessage("Failed to send live prompt.")
            }
        }
    }

    fun setCameraVisionActive(active: Boolean) {
        _isCameraVisionActive.value = active
        if (!active) {
            lastVideoFrameSentAtMs = 0L
        }
    }

    fun sendLiveCameraFrame(bitmap: Bitmap) {
        val activeSession = session ?: return
        if (!_isCameraVisionActive.value || !_isConnected.value || activeSession.isClosed()) return
        val now = System.currentTimeMillis()
        if (now - lastVideoFrameSentAtMs < LIVE_VISION_FRAME_INTERVAL_MS) return
        lastVideoFrameSentAtMs = now

        scope.launch {
            try {
                val jpegBytes = encodeScaledJpeg(bitmap, maxDimension = 640, quality = 68)
                if (!activeSession.isClosed() && jpegBytes.isNotEmpty()) {
                    activeSession.sendVideoJpeg(jpegBytes)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Live camera frame send skipped: ${e.message}")
            }
        }
    }

    private fun encodeScaledJpeg(bitmap: Bitmap, maxDimension: Int, quality: Int): ByteArray {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        val scaled = if (maxSide > maxDimension && maxSide > 0) {
            val scale = maxDimension.toFloat() / maxSide.toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        return try {
            ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.toByteArray()
            }
        } finally {
            if (scaled !== bitmap) {
                scaled.recycle()
            }
        }
    }

    fun endSession() {
        endSessionInternal(statusText = "Session ended", fromTimeout = false)
    }

    private fun endSessionFromInactivityTimeout(reason: String) {
        Log.i(TAG, "Auto-ending Live Voice session after $reason")
        endSessionInternal(
            statusText = "Standby · Ready for 'Myra' / 'Hey Myra'",
            fromTimeout = true
        )
    }

    private fun endSessionInternal(statusText: String, fromTimeout: Boolean) {
        val hadActiveSession = _isConnected.value ||
            _orbState.value == OrbState.CONNECTING ||
            session != null ||
            captureJob != null ||
            receiveJob != null ||
            VoiceForegroundBridge.isLiveSessionActive.value ||
            smartVoiceController.isSessionActiveOrActivating()
        userEndedSession = true
        _isCameraVisionActive.value = false
        VoiceForegroundBridge.setLiveSessionActive(false)
        reconnectJob?.cancel()
        connectJob?.cancel()
        connectJob = null
        turnDrainJob?.cancel()
        turnDrainJob = null
        lastPlaybackQueuedUntilMs = 0L
        if (!hadActiveSession) {
            smartVoiceController.onSessionShutdownCompleted()
            scope.launch {
                val s = latestSettings ?: runCatching { settingsRepository.settingsFlow.first() }.getOrNull()
                if ((s?.wakeWordAlwaysOnEnabled == true || s?.backgroundOrbEnabled == true) &&
                    !VoiceForegroundBridge.isBackgroundManuallyPaused.value
                ) {
                    BackgroundVoiceService.syncBackgroundState(context)
                }
            }
            return
        }
        val uid = latestUserId
        val sessionId = activeVoiceSessionId
        val turnsSnapshot = recordedVoiceTurns.toList()
        scope.launch {
            if (uid.isNotBlank() && turnsSnapshot.isNotEmpty()) {
                runCatching {
                    memoryManager?.summarizeConversationIfNeeded(uid, sessionId, turnsSnapshot)
                }
            }
            cleanupSessionResources(keepTranscripts = true)
            _isConnected.value = false
            _isMuted.value = false
            _audioLevel.value = 0f
            _orbState.value = OrbState.IDLE
            _statusText.value = statusText
            smartVoiceController.onSessionShutdownCompleted()
            VoiceForegroundBridge.clearActiveSpeakerContext()

            val s = latestSettings ?: runCatching { settingsRepository.settingsFlow.first() }.getOrNull()
            smartVoiceController.activateEchoCooldown(1200L)
            WakeWordSoundEffects.playDisconnectChimeAsync(
                context = context,
                outputVolume = s?.voiceOutputVolume ?: 1.0f,
                enabled = s?.wakeWordSoundEffectsEnabled ?: true
            )
            if ((s?.wakeWordAlwaysOnEnabled == true || s?.backgroundOrbEnabled == true) &&
                !VoiceForegroundBridge.isBackgroundManuallyPaused.value
            ) {
                BackgroundVoiceService.syncBackgroundState(context)
            } else {
                BackgroundVoiceService.stop(context)
            }
        }
    }

    fun clearTranscripts() {
        _transcripts.value = emptyList()
        inputTranscriptBuffer.clear()
        outputTranscriptBuffer.clear()
        activeInputId = null
        activeOutputId = null
    }

    suspend fun testLiveConnection(modelId: String): Result<String> {
        val currentSettings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull() ?: AppSettings()
        val customVoiceKey = if (currentSettings.voiceRoutingMode == ApiRoutingMode.CUSTOM_USER_KEY) {
            runCatching { settingsRepository.getDecryptedVoiceApiKey() }.getOrDefault("")
        } else {
            ""
        }
        val resolvedModel = ModelCatalog.resolveBidirectionalLiveModel(modelId)
        val profiles = buildLiveConnectProfiles(resolvedModel)
        var lastError: Exception? = null
        if (customVoiceKey.isNotBlank()) {
            for (profile in profiles) {
                try {
                    val handle = ByokGeminiLiveClient.connect(
                        okHttpClient = okHttpClient,
                        apiKey = customVoiceKey,
                        profile = profile,
                        settings = currentSettings,
                        systemInstructionText = "Connection health check.",
                        resumeHandle = null
                    )
                    handle.close()
                    return Result.success("MYRA Personal Key Live channel verified for ${ModelCatalog.displayLabelForModel(profile.modelName)}.")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    if (isNonRetryableLiveAuthError(e)) break
                }
            }
            return Result.failure(lastError ?: IllegalStateException("Personal key Live connection test failed."))
        }
        val candidates = listOf(resolvedModel, ModelCatalog.FALLBACK_LIVE_MODEL).distinct()
        for (candidate in candidates) {
            try {
                val model = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                    modelName = candidate,
                    generationConfig = liveGenerationConfig {
                        responseModality = ResponseModality.AUDIO
                    }
                )
                withTimeout(20_000L) {
                    val testSession = model.connect()
                    testSession.close()
                }
                return Result.success("MYRA Live channel verified for ${ModelCatalog.displayLabelForModel(candidate)}.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                Log.w(TAG, "Live connection test failed for $candidate: ${e.message}")
                if (isNonRetryableLiveAuthError(e)) break
            }
        }
        return Result.failure(lastError ?: IllegalStateException("Live connection test failed."))
    }

    private suspend fun cleanupSessionResources(keepTranscripts: Boolean) {
        captureJob?.cancel()
        receiveJob?.cancel()
        captureJob = null
        receiveJob = null
        liveSpeakerDetector.reset()
        _detectedSpeakerVoice.value = SpeakerVoiceDetectionState()

        try {
            echoCanceler?.release()
        } catch (_: Exception) {
        }
        try {
            noiseSuppressor?.release()
        } catch (_: Exception) {
        }
        try {
            autoGainControl?.release()
        } catch (_: Exception) {
        }
        echoCanceler = null
        noiseSuppressor = null
        autoGainControl = null

        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null

        playbackHandle?.release()
        playbackHandle = null

        try {
            session?.close()
        } catch (_: Exception) {
        }
        session = null
        if (!keepTranscripts) {
            clearTranscripts()
        }
    }

    private fun applyPcmGain(pcmBytes: ByteArray, gain: Float): ByteArray {
        if (gain in 0.96f..1.04f || pcmBytes.size < 2) return pcmBytes
        val out = ByteArray(pcmBytes.size)
        val count = pcmBytes.size / 2
        for (i in 0 until count) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            val scaled = (sample * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (scaled and 0xFF).toByte()
            out[i * 2 + 1] = ((scaled shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun computeRmsNormalized(pcmBytes: ByteArray): Float {
        if (pcmBytes.size < 2) return 0f
        var sumSquares = 0.0
        val sampleCount = pcmBytes.size / 2
        for (i in 0 until sampleCount) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            val normalized = sample / 32768.0
            sumSquares += normalized * normalized
        }
        val rms = sqrt(sumSquares / sampleCount).toFloat()
        return (rms * 4.5f).coerceIn(0f, 1f)
    }

    private companion object {
        const val TAG = "GeminiLiveService"
        const val INPUT_SAMPLE_RATE = 16_000
        const val OUTPUT_SAMPLE_RATE = 24_000
        const val LIVE_VISION_FRAME_INTERVAL_MS = 1200L
        const val USER_SPEECH_RMS_THRESHOLD = 0.22f
    }
}

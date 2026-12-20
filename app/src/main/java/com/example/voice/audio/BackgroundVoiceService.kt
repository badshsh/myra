package com.example.voice.audio

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.background.AnnouncementEngine
import com.example.background.AnnouncementLanguage
import com.example.data.repository.SettingsRepository
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.AppSettings
import com.example.gemini.GeminiLiveService
import com.example.navigation.MyraIntentRouter
import com.example.navigation.MyraLaunchTab
import com.example.voice.overlay.FloatingMyraOrbController
import com.example.voice.session.MicOwner
import com.example.voice.session.SmartVoiceSessionController
import com.example.voice.session.VoiceSessionPhase
import com.example.voice.wakeword.AudioFrontEndProcessor
import com.example.voice.wakeword.EnrolledSpeakerProfile
import com.example.voice.wakeword.MultiPersonWakeRepository
import com.example.voice.wakeword.MultiSpeakerIdentificationResult
import com.example.voice.wakeword.MultiSpeakerVoiceRecognizer
import com.example.voice.wakeword.SpeakerPersonProfile
import com.example.voice.wakeword.WakeListenerState
import com.example.voice.wakeword.WakeVerificationResult
import com.example.voice.wakeword.WakeWordProfileStore
import com.example.voice.wakeword.WakeWordSpeakerVerifier
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.math.max
import kotlin.math.sqrt

object VoiceForegroundBridge {
    private val _isForegroundActive = MutableStateFlow(false)
    val isForegroundActive: StateFlow<Boolean> = _isForegroundActive.asStateFlow()

    private val _wakeListenerState = MutableStateFlow(WakeListenerState.OFF)
    val wakeListenerState: StateFlow<WakeListenerState> = _wakeListenerState.asStateFlow()

    private val _lastVerificationResult = MutableStateFlow<WakeVerificationResult?>(null)
    val lastVerificationResult: StateFlow<WakeVerificationResult?> = _lastVerificationResult.asStateFlow()

    private val _isOrbOverlayVisible = MutableStateFlow(false)
    val isOrbOverlayVisible: StateFlow<Boolean> = _isOrbOverlayVisible.asStateFlow()

    private val _isLiveSessionActive = MutableStateFlow(false)
    val isLiveSessionActive: StateFlow<Boolean> = _isLiveSessionActive.asStateFlow()

    private val _isEnrollmentActive = MutableStateFlow(false)
    val isEnrollmentActive: StateFlow<Boolean> = _isEnrollmentActive.asStateFlow()

    private val _isBackgroundManuallyPaused = MutableStateFlow(false)
    val isBackgroundManuallyPaused: StateFlow<Boolean> = _isBackgroundManuallyPaused.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _activeSpeakerProfile = MutableStateFlow<SpeakerPersonProfile?>(null)
    val activeSpeakerProfile: StateFlow<SpeakerPersonProfile?> = _activeSpeakerProfile.asStateFlow()

    private val _lastMultiSpeakerResult = MutableStateFlow<MultiSpeakerIdentificationResult?>(null)
    val lastMultiSpeakerResult: StateFlow<MultiSpeakerIdentificationResult?> = _lastMultiSpeakerResult.asStateFlow()

    private val _isGuestUnverifiedSpeaker = MutableStateFlow(false)
    val isGuestUnverifiedSpeaker: StateFlow<Boolean> = _isGuestUnverifiedSpeaker.asStateFlow()

    var onToggleMuteRequested: (() -> Unit)? = null
    var onEndSessionRequested: (() -> Unit)? = null

    internal fun setForegroundActive(active: Boolean) {
        _isForegroundActive.value = active
    }

    fun setAppInForeground(inForeground: Boolean) {
        _isAppInForeground.value = inForeground
    }

    internal fun setWakeListenerState(state: WakeListenerState) {
        _wakeListenerState.value = state
    }

    internal fun setLastVerificationResult(result: WakeVerificationResult?) {
        _lastVerificationResult.value = result
    }

    internal fun setMultiSpeakerContext(
        result: MultiSpeakerIdentificationResult?,
        person: SpeakerPersonProfile?,
        isGuestUnverified: Boolean
    ) {
        _lastMultiSpeakerResult.value = result
        _activeSpeakerProfile.value = person
        _isGuestUnverifiedSpeaker.value = isGuestUnverified
        if (result != null) {
            _lastVerificationResult.value = result.toLegacyWakeResult()
        }
    }

    fun clearActiveSpeakerContext() {
        _activeSpeakerProfile.value = null
        _isGuestUnverifiedSpeaker.value = false
    }

    internal fun setOrbOverlayVisible(visible: Boolean) {
        _isOrbOverlayVisible.value = visible
    }

    fun setLiveSessionActive(active: Boolean) {
        _isLiveSessionActive.value = active
    }

    fun setEnrollmentActive(active: Boolean) {
        _isEnrollmentActive.value = active
    }

    fun setBackgroundManuallyPaused(paused: Boolean) {
        _isBackgroundManuallyPaused.value = paused
    }

    suspend fun awaitWakeMicReleased(timeoutMs: Long = 500L) {
        if (_wakeListenerState.value != WakeListenerState.ARMED) return
        withTimeoutOrNull(timeoutMs) {
            _wakeListenerState.first { it != WakeListenerState.ARMED }
        }
    }
}

@AndroidEntryPoint
class BackgroundVoiceService : Service() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var wakeWordProfileStore: WakeWordProfileStore

    @Inject
    lateinit var multiPersonWakeRepository: MultiPersonWakeRepository

    @Inject
    lateinit var multiSpeakerVoiceRecognizer: MultiSpeakerVoiceRecognizer

    @Inject
    lateinit var announcementEngine: AnnouncementEngine

    @Inject
    lateinit var smartVoiceController: SmartVoiceSessionController

    @Inject
    lateinit var geminiLiveService: GeminiLiveService

    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        Log.e(TAG, "Uncaught coroutine error in BackgroundVoiceService", throwable)
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val syncMutex = Mutex()

    private var audioManager: AudioManager? = null
    private var powerManager: PowerManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var focusRequest: AudioFocusRequest? = null
    private var floatingOrbController: FloatingMyraOrbController? = null
    private var wakeMonitorJob: Job? = null
    private var phaseSyncJob: Job? = null
    private var settingsObserverJob: Job? = null
    private var profileObserverJob: Job? = null
    private var multiPersonObserverJob: Job? = null
    private var bootRestoreMode = false
    private var liveSessionMode = false
    @Volatile
    private var latestSettingsSnapshot: AppSettings? = null
    @Volatile
    private var latestProfileSnapshot: EnrolledSpeakerProfile? = null
    @Volatile
    private var isScreenInteractive = true
    @Volatile
    private var isPowerSaveMode = false
    @Volatile
    private var powerReceiverRegistered = false
    @Volatile
    private var cachedSoundEffectsEnabled = true
    @Volatile
    private var cachedOutputVolume = 1.0f

    private val powerStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> isScreenInteractive = true
                Intent.ACTION_SCREEN_OFF -> isScreenInteractive = false
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    isPowerSaveMode = powerManager?.isPowerSaveMode ?: false
                }
            }
        }
    }

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                Log.i(TAG, "Permanent audio focus loss")
                if (liveSessionMode) {
                    VoiceForegroundBridge.onEndSessionRequested?.invoke()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                Log.i(TAG, "Transient audio focus loss")
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                Log.i(TAG, "Audio focus regained")
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractive = powerManager?.isInteractive ?: true
        isPowerSaveMode = powerManager?.isPowerSaveMode ?: false
        registerPowerStateReceiver()

        floatingOrbController = FloatingMyraOrbController(applicationContext) {
            onFloatingOrbTapped()
        }
        ensureNotificationChannel()

        settingsObserverJob = serviceScope.launch {
            settingsRepository.settingsFlow.collect { s ->
                val prev = latestSettingsSnapshot
                latestSettingsSnapshot = s
                cachedSoundEffectsEnabled = s.wakeWordSoundEffectsEnabled
                cachedOutputVolume = s.voiceOutputVolume
                val modeChanged = prev != null && (
                    prev.wakeWordAlwaysOnEnabled != s.wakeWordAlwaysOnEnabled ||
                        prev.backgroundOrbEnabled != s.backgroundOrbEnabled
                    )
                if (modeChanged &&
                    VoiceForegroundBridge.isForegroundActive.value &&
                    !VoiceForegroundBridge.isBackgroundManuallyPaused.value
                ) {
                    syncBackgroundState()
                }
            }
        }
        profileObserverJob = serviceScope.launch {
            wakeWordProfileStore.profileFlow.collect { profile ->
                latestProfileSnapshot = profile
            }
        }
        multiPersonObserverJob = serviceScope.launch {
            multiPersonWakeRepository.state.drop(1).collect {
                if (VoiceForegroundBridge.isForegroundActive.value &&
                    !VoiceForegroundBridge.isBackgroundManuallyPaused.value
                ) {
                    syncBackgroundState()
                }
            }
        }

        phaseSyncJob = serviceScope.launch {
            var previousWasActive = false
            combine(
                smartVoiceController.phase,
                VoiceForegroundBridge.isLiveSessionActive,
                VoiceForegroundBridge.wakeListenerState,
                VoiceForegroundBridge.isBackgroundManuallyPaused,
                VoiceForegroundBridge.isAppInForeground
            ) { phase, isLive, wakeState, manuallyPaused, isAppInForeground ->
                OrbSyncSnapshot(phase, isLive, wakeState, manuallyPaused, isAppInForeground)
            }.collect { snapshot ->
                val hasOverlay = runCatching { Settings.canDrawOverlays(this@BackgroundVoiceService) }.getOrDefault(false)
                val sessionActive = snapshot.phase.orbVisible || snapshot.isLive
                if (sessionActive) {
                    previousWasActive = true
                }
                val shouldShowOrb = sessionActive &&
                    hasOverlay &&
                    !snapshot.manuallyPaused &&
                    !snapshot.isAppInForeground
                val shouldShowEdgeGlow = shouldShowOrb
                if (shouldShowOrb) {
                    floatingOrbController?.attachIfPermitted(
                        state = snapshot.wakeState,
                        sessionPhase = snapshot.phase,
                        showScreenEdgeGlow = shouldShowEdgeGlow
                    )
                    VoiceForegroundBridge.setOrbOverlayVisible(true)
                    if (VoiceForegroundBridge.isForegroundActive.value) {
                        val liveStatus = when (snapshot.phase) {
                            VoiceSessionPhase.ANNOUNCING -> "MYRA saying hello..."
                            VoiceSessionPhase.SPEAKING -> "MYRA is speaking..."
                            VoiceSessionPhase.THINKING, VoiceSessionPhase.PROCESSING -> "MYRA is thinking..."
                            VoiceSessionPhase.USER_SPEAKING -> "Listening to you..."
                            VoiceSessionPhase.WAITING_FOR_USER -> "Waiting for you..."
                            else -> "MYRA Live Voice active"
                        }
                        updateNotification(liveStatus)
                    }
                } else {
                    floatingOrbController?.detach()
                    VoiceForegroundBridge.setOrbOverlayVisible(false)
                    val returnedToStandby = previousWasActive &&
                        !sessionActive &&
                        !snapshot.isLive &&
                        (snapshot.phase == VoiceSessionPhase.STANDBY || snapshot.phase == VoiceSessionPhase.IDLE_TIMEOUT)
                    if (returnedToStandby) {
                        previousWasActive = false
                        liveSessionMode = false
                        if (!snapshot.manuallyPaused && VoiceForegroundBridge.isForegroundActive.value) {
                            syncBackgroundState()
                        }
                    }
                }
            }
        }
    }

    private data class OrbSyncSnapshot(
        val phase: VoiceSessionPhase,
        val isLive: Boolean,
        val wakeState: WakeListenerState,
        val manuallyPaused: Boolean,
        val isAppInForeground: Boolean
    )

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val action = intent?.action
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        // Allow microphone FGS for foreground starts, explicit wake sync, and START_STICKY OS restarts (action == null)
        val allowMicNow = hasMic && (
            action == ACTION_START_FOREGROUND ||
                action == ACTION_SYNC_WAKE_ORB ||
                action == null
            )

        when (action) {
            ACTION_TOGGLE_MUTE -> {
                if (!VoiceForegroundBridge.isForegroundActive.value) {
                    val outcome = startForegroundSafely(
                        buildNotification("MYRA Voice Assistant", showLiveActions = liveSessionMode),
                        allowMicFgs = allowMicNow
                    )
                    if (outcome.entered) VoiceForegroundBridge.setForegroundActive(true)
                }
                VoiceForegroundBridge.onToggleMuteRequested?.invoke()
                val muted = intent.getBooleanExtra(EXTRA_MUTED, false)
                if (VoiceForegroundBridge.isForegroundActive.value) {
                    updateNotification(status = if (muted) "Microphone muted" else "Listening in background")
                }
                return START_STICKY
            }
            ACTION_STOP_SERVICE -> {
                val wasLive = liveSessionMode || VoiceForegroundBridge.isLiveSessionActive.value
                val wasWakeActive = VoiceForegroundBridge.wakeListenerState.value == WakeListenerState.ARMED
                liveSessionMode = false
                if (wasLive) {
                    VoiceForegroundBridge.onEndSessionRequested?.invoke()
                    val wantsStayInWake = latestSettingsSnapshot?.wakeWordAlwaysOnEnabled == true ||
                        latestSettingsSnapshot?.backgroundOrbEnabled == true
                    if (wantsStayInWake && !VoiceForegroundBridge.isBackgroundManuallyPaused.value) {
                        val outcome = startForegroundSafely(
                            buildNotification("Returning to MYRA wake standby...", showLiveActions = false),
                            allowMicFgs = hasMic
                        )
                        if (outcome.entered) {
                            VoiceForegroundBridge.setForegroundActive(true)
                            serviceScope.launch {
                                delay(250L)
                                syncBackgroundState()
                            }
                            return START_STICKY
                        }
                    }
                } else {
                    VoiceForegroundBridge.setBackgroundManuallyPaused(true)
                    if (wasWakeActive) {
                        WakeWordSoundEffects.playDisconnectChimeAsync(
                            context = applicationContext,
                            outputVolume = cachedOutputVolume,
                            enabled = cachedSoundEffectsEnabled
                        )
                    }
                }
                stopWakeLoop()
                floatingOrbController?.detach()
                VoiceForegroundBridge.setOrbOverlayVisible(false)
                VoiceForegroundBridge.setWakeListenerState(WakeListenerState.OFF)
                releaseAudioFocus()
                VoiceForegroundBridge.setForegroundActive(false)
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE_STATUS -> {
                if (!VoiceForegroundBridge.isForegroundActive.value) {
                    return START_NOT_STICKY
                }
                val status = intent.getStringExtra(EXTRA_STATUS) ?: "MYRA Voice Live"
                updateNotification(status)
                return START_STICKY
            }
            ACTION_START_FOREGROUND -> {
                VoiceForegroundBridge.setBackgroundManuallyPaused(false)
                liveSessionMode = true
                bootRestoreMode = false
            }
            ACTION_BOOT_RESTORE -> {
                VoiceForegroundBridge.setBackgroundManuallyPaused(false)
                bootRestoreMode = true
            }
            ACTION_SYNC_WAKE_ORB -> {
                VoiceForegroundBridge.setBackgroundManuallyPaused(false)
                bootRestoreMode = false
            }
            null -> {
                // Process/service restarted by OS via START_STICKY
                bootRestoreMode = false
            }
        }

        val initialSummary = when (action) {
            ACTION_START_FOREGROUND -> "MYRA Live Voice active"
            ACTION_BOOT_RESTORE -> "Restoring MYRA background assistant..."
            else -> "MYRA Wake Word standby..."
        }
        val outcome = startForegroundSafely(
            buildNotification(initialSummary, showLiveActions = action == ACTION_START_FOREGROUND),
            allowMicFgs = allowMicNow
        )
        if (!outcome.entered) {
            VoiceForegroundBridge.setForegroundActive(false)
            WakeWordWatchdogWorker.triggerImmediateRecovery(applicationContext, 3L)
            stopSelf()
            return START_NOT_STICKY
        }
        VoiceForegroundBridge.setForegroundActive(true)

        serviceScope.launch(Dispatchers.Main) {
            syncBackgroundState()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val settings = latestSettingsSnapshot
        val wantsKeepAlive = !VoiceForegroundBridge.isBackgroundManuallyPaused.value &&
            (settings?.wakeWordAlwaysOnEnabled == true || settings?.backgroundOrbEnabled == true)
        if (!wantsKeepAlive) return

        WakeWordWatchdogWorker.triggerImmediateRecovery(applicationContext, 1L)
        runCatching {
            val restartIntent = Intent(applicationContext, BackgroundVoiceService::class.java)
                .setAction(ACTION_SYNC_WAKE_ORB)
            val pendingIntent = PendingIntent.getForegroundService(
                applicationContext,
                TASK_RESTART_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            alarmManager?.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 1_500L,
                pendingIntent
            )
        }
    }

    override fun onDestroy() {
        unregisterPowerStateReceiver()
        settingsObserverJob?.cancel()
        settingsObserverJob = null
        profileObserverJob?.cancel()
        profileObserverJob = null
        multiPersonObserverJob?.cancel()
        multiPersonObserverJob = null
        phaseSyncJob?.cancel()
        phaseSyncJob = null
        stopWakeLoop()
        releaseWakeLock()
        floatingOrbController?.detach()
        VoiceForegroundBridge.setOrbOverlayVisible(false)
        VoiceForegroundBridge.setWakeListenerState(WakeListenerState.OFF)
        releaseAudioFocus()
        VoiceForegroundBridge.setForegroundActive(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerPowerStateReceiver() {
        if (powerReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                powerStateReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            powerReceiverRegistered = true
        }
    }

    private fun unregisterPowerStateReceiver() {
        if (!powerReceiverRegistered) return
        runCatching { unregisterReceiver(powerStateReceiver) }
        powerReceiverRegistered = false
    }

    private fun publishWakeState(state: WakeListenerState, flashRejected: Boolean = false) {
        if (VoiceForegroundBridge.wakeListenerState.value != state) {
            VoiceForegroundBridge.setWakeListenerState(state)
        }
        floatingOrbController?.updateState(state, flashRejected = flashRejected)
    }

    private data class ForegroundStartOutcome(
        val entered: Boolean,
        val micFgsGranted: Boolean
    )

    private fun acquireWakeLock() {
        runCatching {
            val lock = wakeLock ?: powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "myra:wake_word_standby"
            )?.apply {
                setReferenceCounted(false)
            }?.also { wakeLock = it }
            if (lock != null && !lock.isHeld) {
                lock.acquire(60L * 60L * 1000L) // Refresh cleanly while wake loop is armed
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { lock ->
                if (lock.isHeld) lock.release()
            }
        }
    }

    private suspend fun syncBackgroundState() = syncMutex.withLock {
        val (settings, profile) = withContext(Dispatchers.IO) {
            val loadedSettings = runCatching { settingsRepository.settingsFlow.first() }.getOrNull()
            val loadedProfile = wakeWordProfileStore.currentProfile()
            loadedSettings to loadedProfile
        }
        settings?.let {
            latestSettingsSnapshot = it
            cachedSoundEffectsEnabled = it.wakeWordSoundEffectsEnabled
            cachedOutputVolume = it.voiceOutputVolume
        }
        profile?.also {
            latestProfileSnapshot = it
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasOverlay = Settings.canDrawOverlays(this)

        val currentPhase = smartVoiceController.phase.value
        val isLive = VoiceForegroundBridge.isLiveSessionActive.value ||
            smartVoiceController.isSessionActiveOrActivating()
        liveSessionMode = isLive
        val manuallyPaused = VoiceForegroundBridge.isBackgroundManuallyPaused.value
        val hasAnyWakeEnrollment = multiPersonWakeRepository.hasAnyEnrolledPerson() || profile?.isComplete == true
        val wantsWake = !manuallyPaused &&
            settings?.wakeWordAlwaysOnEnabled == true &&
            hasAnyWakeEnrollment
        // Active Live Orb must NEVER stay visible during STANDBY; only attach during active session phases.
        val wantsActiveOrb = !manuallyPaused &&
            hasOverlay &&
            (isLive || currentPhase.orbVisible)

        if (!wantsWake) {
            bootRestoreMode = false
        }

        if (!isLive && !wantsWake && !wantsActiveOrb) {
            stopWakeLoop()
            releaseWakeLock()
            floatingOrbController?.detach()
            VoiceForegroundBridge.setOrbOverlayVisible(false)
            VoiceForegroundBridge.setWakeListenerState(WakeListenerState.OFF)
            releaseAudioFocus()
            VoiceForegroundBridge.setForegroundActive(false)
            if (manuallyPaused || settings?.wakeWordAlwaysOnEnabled != true) {
                WakeWordWatchdogWorker.cancelPeriodic(applicationContext)
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return@withLock
        }

        if (wantsWake) {
            WakeWordWatchdogWorker.schedulePeriodic(applicationContext)
        }

        val bootMicRestricted = bootRestoreMode &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            !PermissionInspector.isDefaultAssistant(this)
        val allowMicFgs = hasMic && (isLive || wantsWake) && !bootMicRestricted

        val tentativeSummary = buildNotificationSummary(
            isLive = isLive,
            wantsOrb = wantsActiveOrb,
            wantsWake = wantsWake,
            wakeState = when {
                isLive -> WakeListenerState.PAUSED_FOR_LIVE
                bootMicRestricted -> WakeListenerState.BOOT_STANDBY
                wantsWake && !hasMic -> WakeListenerState.BLOCKED_NO_MIC
                wantsWake -> WakeListenerState.ARMED
                else -> WakeListenerState.OFF
            }
        )
        val outcome = startForegroundSafely(
            buildNotification(tentativeSummary, showLiveActions = isLive),
            allowMicFgs = allowMicFgs
        )
        if (!outcome.entered) {
            VoiceForegroundBridge.setForegroundActive(false)
            WakeWordWatchdogWorker.triggerImmediateRecovery(applicationContext, 5L)
            stopSelf()
            return@withLock
        }

        val osDeniedBgMicFgs = wantsWake &&
            hasMic &&
            !outcome.micFgsGranted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            !VoiceForegroundBridge.isAppInForeground.value

        val initialState = when {
            isLive -> WakeListenerState.PAUSED_FOR_LIVE
            VoiceForegroundBridge.isEnrollmentActive.value -> WakeListenerState.PAUSED_FOR_ENROLLMENT
            wantsWake && !hasMic -> WakeListenerState.BLOCKED_NO_MIC
            wantsWake && (bootMicRestricted || osDeniedBgMicFgs) -> WakeListenerState.BOOT_STANDBY
            wantsWake -> WakeListenerState.ARMED
            else -> WakeListenerState.OFF
        }

        val showOverlayNow = wantsActiveOrb && !VoiceForegroundBridge.isAppInForeground.value
        if (showOverlayNow) {
            floatingOrbController?.attachIfPermitted(
                state = initialState,
                sessionPhase = currentPhase,
                showScreenEdgeGlow = true
            )
            VoiceForegroundBridge.setOrbOverlayVisible(true)
        } else {
            floatingOrbController?.detach()
            VoiceForegroundBridge.setOrbOverlayVisible(false)
        }

        VoiceForegroundBridge.setForegroundActive(true)
        updateNotification(buildNotificationSummary(isLive, wantsActiveOrb, wantsWake, initialState))
        if (isLive) {
            requestVoiceAudioFocus()
        }

        if (wantsWake) {
            if (initialState == WakeListenerState.BOOT_STANDBY || !hasMic) {
                stopWakeLoop()
                releaseWakeLock()
                VoiceForegroundBridge.setWakeListenerState(initialState)
                floatingOrbController?.updateState(initialState)
            } else {
                ensureWakeLoopRunning()
            }
        } else {
            stopWakeLoop()
            releaseWakeLock()
            VoiceForegroundBridge.setWakeListenerState(
                if (isLive) WakeListenerState.PAUSED_FOR_LIVE else WakeListenerState.OFF
            )
            floatingOrbController?.updateState(VoiceForegroundBridge.wakeListenerState.value)
        }
    }

    private fun startForegroundSafely(notification: Notification, allowMicFgs: Boolean): ForegroundStartOutcome {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val preferredType = if (allowMicFgs) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            return try {
                startForeground(NOTIFICATION_ID, notification, preferredType)
                ForegroundStartOutcome(entered = true, micFgsGranted = allowMicFgs)
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Log.w(TAG, "Preferred FGS type blocked (${e.message}), retrying specialUse")
                ForegroundStartOutcome(entered = tryStartSpecialUseFallback(notification), micFgsGranted = false)
            } catch (se: SecurityException) {
                Log.w(TAG, "Microphone FGS blocked (${se.message}), retrying specialUse")
                ForegroundStartOutcome(entered = tryStartSpecialUseFallback(notification), micFgsGranted = false)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return try {
                if (allowMicFgs) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                ForegroundStartOutcome(entered = true, micFgsGranted = allowMicFgs)
            } catch (e: ForegroundServiceStartNotAllowedException) {
                Log.w(TAG, "Background FGS blocked on API ${Build.VERSION.SDK_INT}: ${e.message}")
                ForegroundStartOutcome(entered = false, micFgsGranted = false)
            } catch (se: SecurityException) {
                Log.w(TAG, "Mic FGS blocked on API ${Build.VERSION.SDK_INT}: ${se.message}")
                val entered = if (allowMicFgs) {
                    runCatching { startForeground(NOTIFICATION_ID, notification) }.isSuccess
                } else {
                    false
                }
                ForegroundStartOutcome(entered = entered, micFgsGranted = false)
            } catch (e: Exception) {
                Log.e(TAG, "Unable to enter foreground on API ${Build.VERSION.SDK_INT}", e)
                ForegroundStartOutcome(entered = false, micFgsGranted = false)
            }
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && allowMicFgs) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            ForegroundStartOutcome(entered = true, micFgsGranted = allowMicFgs)
        } catch (se: SecurityException) {
            Log.e(TAG, "Unable to enter foreground", se)
            ForegroundStartOutcome(entered = false, micFgsGranted = false)
        } catch (e: Exception) {
            Log.e(TAG, "Unable to enter foreground", e)
            ForegroundStartOutcome(entered = false, micFgsGranted = false)
        }
    }

    private fun tryStartSpecialUseFallback(notification: Notification): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return try {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
            true
        } catch (e: Exception) {
            Log.e(TAG, "specialUse foreground fallback failed: ${e.message}")
            false
        }
    }

    private fun buildNotificationSummary(
        isLive: Boolean,
        wantsOrb: Boolean,
        wantsWake: Boolean,
        wakeState: WakeListenerState
    ): String {
        val activePhrases = multiPersonWakeRepository.wakeWords
            .take(3)
            .joinToString(", ") { "'${it.phrase}'" }
            .ifBlank { "'Hey Myra', 'মায়রা'" }
        return when {
            isLive -> "MYRA Live Voice active"
            wantsWake && wakeState == WakeListenerState.BOOT_STANDBY ->
                "MYRA Wake Standby · Tap to re-arm mic ($activePhrases)"
            wantsWake && wantsOrb ->
                "MYRA Orb & Wake Word ($activePhrases) active"
            wantsWake ->
                "Wake Word armed ($activePhrases)"
            wantsOrb ->
                "Floating MYRA Orb active on screen"
            else -> "MYRA Assistant standby"
        }
    }

    private fun onFloatingOrbTapped() {
        vibrateBrief(25L)
        if (VoiceForegroundBridge.wakeListenerState.value == WakeListenerState.BOOT_STANDBY) {
            bootRestoreMode = false
        }
        val intent = MyraIntentRouter.buildLaunchIntent(
            context = this,
            tab = MyraLaunchTab.VOICE,
            autoStartVoice = true
        )
        runCatching { startActivity(intent) }
    }

    private fun ensureWakeLoopRunning() {
        if (wakeMonitorJob?.isActive == true) return
        wakeMonitorJob = serviceScope.launch {
            runWakeWordDetectionLoop()
        }
    }

    private fun stopWakeLoop() {
        wakeMonitorJob?.cancel()
        wakeMonitorJob = null
        releaseWakeLock()
    }

    @SuppressLint("MissingPermission")
    private fun createBestAvailableAudioRecord(sampleRate: Int, bufferBytes: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC
        )
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(
                    source,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes
                )
            }.getOrNull()
            if (candidate != null && candidate.state == AudioRecord.STATE_INITIALIZED) {
                return candidate
            }
            runCatching { candidate?.release() }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private suspend fun runWakeWordDetectionLoop() {
        val sampleRate = WakeAudioCaptureBuffers.SAMPLE_RATE
        val maxReadSamples = WakeAudioCaptureBuffers.LOW_POWER_READ_SAMPLES
        var consecutiveZeroSessionRestarts = 0
        var lastZeroRestartMs = 0L

        while (serviceScope.isActive) {
            if (VoiceForegroundBridge.isBackgroundManuallyPaused.value) {
                publishWakeState(WakeListenerState.OFF)
                releaseWakeLock()
                break
            }

            val settings = latestSettingsSnapshot
                ?: runCatching { settingsRepository.settingsFlow.first() }.getOrNull()?.also {
                    latestSettingsSnapshot = it
                    cachedSoundEffectsEnabled = it.wakeWordSoundEffectsEnabled
                    cachedOutputVolume = it.voiceOutputVolume
                }
            val profile = latestProfileSnapshot ?: wakeWordProfileStore.currentProfile()?.also {
                latestProfileSnapshot = it
            }
            val hasMultiOrLegacy = multiPersonWakeRepository.hasAnyEnrolledPerson() || profile?.isComplete == true
            if (settings?.wakeWordAlwaysOnEnabled != true || !hasMultiOrLegacy) {
                publishWakeState(WakeListenerState.OFF)
                releaseWakeLock()
                delay(600L)
                continue
            }

            val currentAudioMode = audioManager?.mode ?: AudioManager.MODE_NORMAL
            if (VoiceForegroundBridge.isLiveSessionActive.value ||
                smartVoiceController.isSessionActiveOrActivating() ||
                smartVoiceController.isEchoSuppressionActive() ||
                WakeWordSoundEffects.isEchoTailActive() ||
                announcementEngine.isSpeakingNow() ||
                smartVoiceController.micOwner.value == MicOwner.LIVE_VOICE ||
                currentAudioMode != AudioManager.MODE_NORMAL
            ) {
                publishWakeState(WakeListenerState.PAUSED_FOR_LIVE)
                releaseWakeLock()
                delay(350L)
                continue
            }

            if (VoiceForegroundBridge.isEnrollmentActive.value) {
                publishWakeState(WakeListenerState.PAUSED_FOR_ENROLLMENT)
                releaseWakeLock()
                delay(350L)
                continue
            }

            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                publishWakeState(WakeListenerState.BLOCKED_NO_MIC)
                releaseWakeLock()
                delay(1500L)
                continue
            }

            // Larger 1-second hardware/HAL ring buffer prevents overruns during 60ms low-power reads
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(sampleRate * 2)

            val recorder = createBestAvailableAudioRecord(sampleRate, minBuf * 2)
            if (recorder == null) {
                Log.w(TAG, "Wake AudioRecord initialization unavailable; retrying")
                releaseWakeLock()
                delay(1400L)
                continue
            }

            val effectsHandle = AudioFrontEndProcessor.attachHardwareEffects(
                audioSessionId = recorder.audioSessionId,
                enableAgc = false
            )
            val chunk = ShortArray(maxReadSamples)
            val captureBuffers = WakeAudioCaptureBuffers()
            var inSpeech = false
            var onsetSpeechMs = 0
            var activeSpeechMs = 0
            var voicedVadChunks = 0
            var trailingSilenceMs = 0
            var utterancePeakRms = 0f
            var checkedContinuousPrefix = false
            var suppressUntilSilence = false
            var silenceMsWhileSuppressed = 0
            var cooldownUntilMs = System.currentTimeMillis() + 750L
            var noiseFloorRms = 0.012f
            var consecutiveReadErrors = 0
            var consecutiveAllZeroMs = 0L

            try {
                acquireWakeLock()
                recorder.startRecording()
                // Discard initial 3 HAL mic-open warmup reads (~120-180ms) so hardware bias pops
                // never contaminate preRoll or trigger spurious ambient wake spikes.
                repeat(3) {
                    if (serviceScope.isActive) {
                        val warmupRead = WakeAudioCaptureBuffers.selectReadSamples(
                            isInteractive = isScreenInteractive,
                            isPowerSaveMode = isPowerSaveMode
                        ).coerceAtMost(chunk.size)
                        recorder.read(chunk, 0, warmupRead)
                    }
                }
                smartVoiceController.setMicOwner(MicOwner.WAKE_WORD)
                publishWakeState(WakeListenerState.ARMED)

                while (serviceScope.isActive &&
                    !VoiceForegroundBridge.isLiveSessionActive.value &&
                    !smartVoiceController.isSessionActiveOrActivating() &&
                    !VoiceForegroundBridge.isEnrollmentActive.value &&
                    !VoiceForegroundBridge.isBackgroundManuallyPaused.value
                ) {
                    val liveSettings = latestSettingsSnapshot ?: settings
                    if (!liveSettings.wakeWordAlwaysOnEnabled) break

                    val loopNowMs = System.currentTimeMillis()
                    val loopAudioMode = audioManager?.mode ?: AudioManager.MODE_NORMAL
                    if (smartVoiceController.isEchoSuppressionActive() ||
                        WakeWordSoundEffects.isEchoTailActive(loopNowMs) ||
                        announcementEngine.isSpeakingNow() ||
                        loopAudioMode != AudioManager.MODE_NORMAL
                    ) {
                        inSpeech = false
                        onsetSpeechMs = 0
                        activeSpeechMs = 0
                        voicedVadChunks = 0
                        trailingSilenceMs = 0
                        utterancePeakRms = 0f
                        checkedContinuousPrefix = false
                        suppressUntilSilence = false
                        silenceMsWhileSuppressed = 0
                        cooldownUntilMs = loopNowMs + 450L
                        captureBuffers.clearAll()
                        delay(180L)
                        continue
                    }

                    val targetRead = WakeAudioCaptureBuffers.selectReadSamples(
                        isInteractive = isScreenInteractive,
                        isPowerSaveMode = isPowerSaveMode
                    ).coerceAtMost(chunk.size)
                    val read = recorder.read(chunk, 0, targetRead)
                    if (read <= 0) {
                        consecutiveReadErrors += 1
                        if (consecutiveReadErrors >= 10) {
                            Log.w(TAG, "AudioRecord stalled (read=$read), reinitializing wake capture")
                            break
                        }
                        delay(35L)
                        continue
                    }
                    consecutiveReadErrors = 0

                    val readMs = ((read * 1000L) / sampleRate).toInt().coerceAtLeast(1)
                    var hasNonZeroSample = false
                    for (i in 0 until read) {
                        if (chunk[i].toInt() != 0) {
                            hasNonZeroSample = true
                            break
                        }
                    }
                    if (!hasNonZeroSample) {
                        consecutiveAllZeroMs += readMs
                        if (consecutiveAllZeroMs >= 4_500L) {
                            Log.w(TAG, "AudioRecord receiving silent zeros for ${consecutiveAllZeroMs}ms; resetting recorder")
                            val now = System.currentTimeMillis()
                            if (now - lastZeroRestartMs < 35_000L) {
                                consecutiveZeroSessionRestarts += 1
                            } else {
                                consecutiveZeroSessionRestarts = 1
                            }
                            lastZeroRestartMs = now
                            if (consecutiveZeroSessionRestarts >= 4 &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                                !VoiceForegroundBridge.isAppInForeground.value &&
                                (audioManager?.mode ?: AudioManager.MODE_NORMAL) == AudioManager.MODE_NORMAL
                            ) {
                                Log.w(TAG, "OS background mic appears muted; entering BOOT_STANDBY until user taps")
                                publishWakeState(WakeListenerState.BOOT_STANDBY)
                                updateNotification("MYRA Wake Standby · Tap to re-arm mic")
                                return
                            }
                            break
                        }
                    } else {
                        consecutiveAllZeroMs = 0L
                        consecutiveZeroSessionRestarts = 0
                    }

                    val rms = computeChunkRms(chunk, read)
                    val nowMs = System.currentTimeMillis()
                    if (suppressUntilSilence) {
                        val quietThreshold = max(0.016f, noiseFloorRms * 1.75f)
                        if (rms < quietThreshold) {
                            silenceMsWhileSuppressed += readMs
                            if (silenceMsWhileSuppressed >= 320) {
                                suppressUntilSilence = false
                                silenceMsWhileSuppressed = 0
                                cooldownUntilMs = nowMs + 500L
                                captureBuffers.clearAll()
                            }
                        } else {
                            silenceMsWhileSuppressed = 0
                        }
                        continue
                    }

                    val mediaActiveBoost = if (audioManager?.isMusicActive == true) 1.45f else 1.0f
                    val vadCheck = AudioFrontEndProcessor.evaluateVad(chunk, read, noiseFloorRms)

                    if (!inSpeech) {
                        if (rms < max(0.026f, noiseFloorRms * 2.15f)) {
                            // Scale EMA smoothing by readMs to keep noise-floor tracking invariant across 40ms/60ms strides
                            val alpha = (0.06f * (readMs / 20f)).coerceIn(0.06f, 0.22f)
                            noiseFloorRms = (noiseFloorRms * (1f - alpha)) + (rms.coerceAtMost(0.065f) * alpha)
                        }
                        // Never pollute pre-roll with cooldown chime tails or click transient samples
                        if (nowMs >= cooldownUntilMs) {
                            captureBuffers.appendPreRoll(chunk, read)
                        }

                        val speechThreshold = max(0.027f, noiseFloorRms * 2.85f) * mediaActiveBoost
                        if (vadCheck.isLikelySpeech && rms >= speechThreshold && nowMs >= cooldownUntilMs) {
                            onsetSpeechMs += readMs
                            voicedVadChunks += 1
                            val requiredOnsetChunks = if (readMs <= 45) 3 else 2
                            val clearSpeechOnset = onsetSpeechMs >= 100 && voicedVadChunks >= requiredOnsetChunks
                            if (clearSpeechOnset) {
                                inSpeech = true
                                activeSpeechMs = onsetSpeechMs
                                trailingSilenceMs = 0
                                utterancePeakRms = rms
                                checkedContinuousPrefix = false
                                captureBuffers.startUtteranceFromPreRoll()
                            }
                        } else {
                            onsetSpeechMs = 0
                            voicedVadChunks = 0
                        }
                    } else {
                        captureBuffers.appendUtterance(chunk, read)
                        val continueThreshold = max(0.020f, noiseFloorRms * 1.85f)
                        if (rms < continueThreshold) {
                            trailingSilenceMs += readMs
                        } else {
                            trailingSilenceMs = 0
                            activeSpeechMs += readMs
                            if (vadCheck.isLikelySpeech) {
                                voicedVadChunks += 1
                            }
                            if (rms > utterancePeakRms) utterancePeakRms = rms
                        }

                        val minPeakRequired = max(0.030f, noiseFloorRms * 2.85f) * mediaActiveBoost
                        val continuousCheckSamples = (sampleRate * 1.15f).toInt()
                        if (!checkedContinuousPrefix &&
                            captureBuffers.utteranceLength >= continuousCheckSamples &&
                            trailingSilenceMs < 120 &&
                            activeSpeechMs >= 360 &&
                            voicedVadChunks >= 4 &&
                            utterancePeakRms >= minPeakRequired
                        ) {
                            checkedContinuousPrefix = true
                            val prefixCandidate = captureBuffers.snapshotCandidate(continuousCheckSamples)
                            val activatedMulti = evaluateAndActivateWakeCandidate(
                                candidate = prefixCandidate,
                                liveSettings = liveSettings,
                                legacyFallback = profile,
                                noiseFloorRms = noiseFloorRms,
                                stopRecorderAction = {
                                    runCatching { effectsHandle.release() }
                                    runCatching { recorder.stop() }
                                    runCatching { recorder.release() }
                                }
                            )
                            if (activatedMulti) {
                                inSpeech = false
                                onsetSpeechMs = 0
                                activeSpeechMs = 0
                                voicedVadChunks = 0
                                trailingSilenceMs = 0
                                utterancePeakRms = 0f
                                captureBuffers.clearAll()
                                delay(600L)
                                break
                            }
                        }

                        val maxUtteranceSamples = (sampleRate * 1.85f).toInt()
                        val minEndSamples = (sampleRate * 0.25f).toInt()
                        if (captureBuffers.utteranceLength >= maxUtteranceSamples && trailingSilenceMs < 120) {
                            // Continuous conversation/rambling speech: wait for quiet pause instead of firing wake verification
                            inSpeech = false
                            onsetSpeechMs = 0
                            activeSpeechMs = 0
                            voicedVadChunks = 0
                            trailingSilenceMs = 0
                            utterancePeakRms = 0f
                            checkedContinuousPrefix = false
                            captureBuffers.clearUtterance()
                            suppressUntilSilence = true
                            silenceMsWhileSuppressed = 0
                            continue
                        }

                        if ((trailingSilenceMs >= 280 && captureBuffers.utteranceLength >= minEndSamples) ||
                            captureBuffers.utteranceLength >= maxUtteranceSamples
                        ) {
                            inSpeech = false
                            onsetSpeechMs = 0
                            val validSpeechMs = activeSpeechMs
                            val voicedCount = voicedVadChunks
                            val peakRms = utterancePeakRms
                            activeSpeechMs = 0
                            voicedVadChunks = 0
                            trailingSilenceMs = 0
                            utterancePeakRms = 0f
                            checkedContinuousPrefix = false
                            val candidate = captureBuffers.drainCandidate()

                            // Fast acoustic pre-gate: avoid waking DSP verification on brief thumps/rustle/clicks
                            if (validSpeechMs < 200 ||
                                voicedCount < 3 ||
                                candidate.size < (sampleRate * 0.25f).toInt() ||
                                peakRms < minPeakRequired
                            ) {
                                cooldownUntilMs = System.currentTimeMillis() + 450L
                                continue
                            }

                            val activated = evaluateAndActivateWakeCandidate(
                                candidate = candidate,
                                liveSettings = liveSettings,
                                legacyFallback = profile,
                                noiseFloorRms = noiseFloorRms,
                                stopRecorderAction = {
                                    runCatching { effectsHandle.release() }
                                    runCatching { recorder.stop() }
                                    runCatching { recorder.release() }
                                }
                            )
                            if (activated) {
                                delay(600L)
                                break
                            } else {
                                cooldownUntilMs = System.currentTimeMillis() + 700L
                                val latestRes = VoiceForegroundBridge.lastVerificationResult.value
                                if (latestRes?.wakeWordMatched == true) {
                                    publishWakeState(WakeListenerState.ARMED, flashRejected = true)
                                }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Wake loop iteration warning: ${e.message}")
                delay(900L)
            } finally {
                if (smartVoiceController.micOwner.value == MicOwner.WAKE_WORD) {
                    smartVoiceController.setMicOwner(MicOwner.NONE)
                }
                releaseWakeLock()
                runCatching { effectsHandle.release() }
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    private suspend fun evaluateAndActivateWakeCandidate(
        candidate: ShortArray,
        liveSettings: AppSettings,
        legacyFallback: EnrolledSpeakerProfile?,
        noiseFloorRms: Float,
        stopRecorderAction: () -> Unit
    ): Boolean {
        val trimmedCandidate = WakeWordSpeakerVerifier.trimSilence(candidate)
        val trimmedDurationMs = (trimmedCandidate.size * 1000) / WakeAudioCaptureBuffers.SAMPLE_RATE
        val minCandidateRms = max(0.022f, noiseFloorRms * 2.2f)
        if (trimmedDurationMs < 235 ||
            WakeWordSpeakerVerifier.computeRmsNormalized(trimmedCandidate) < minCandidateRms
        ) {
            return false
        }

        smartVoiceController.onWakePhraseCandidateDetected(null)
        smartVoiceController.onBeginSpeakerVerification()
        var activatedSuccess = false
        try {
            val multiState = multiPersonWakeRepository.state.value
            val activeMultiPersons = multiState.persons.filter { it.isEligibleForMatching }

            if (activeMultiPersons.isNotEmpty()) {
                val multiResult = multiSpeakerVoiceRecognizer.identifyWithPrefixFallback(
                    rawSamples = candidate,
                    strictSpeakerVerification = liveSettings.requireSpeakerVerification,
                    noiseFloorRms = noiseFloorRms,
                    allowUnknownSpeakerFallback = multiState.allowUnknownSpeakerPrompt
                )
                val activated = smartVoiceController.evaluateMultiSpeakerAndActivate(
                    result = multiResult,
                    allowUnknownGuestGreeting = multiState.allowUnknownSpeakerPrompt
                )
                val isGuestUnverified = activated && multiResult.wakeWordMatched && multiResult.identifiedPerson == null
                VoiceForegroundBridge.setMultiSpeakerContext(
                    result = multiResult,
                    person = if (activated) multiResult.identifiedPerson else null,
                    isGuestUnverified = isGuestUnverified
                )
                if (!activated) return false
                activatedSuccess = true

            stopRecorderAction()
            smartVoiceController.setMicOwner(MicOwner.NONE)

            val person = multiResult.identifiedPerson
            val effectiveSettings = applySpeakerPreferences(liveSettings, person)
            val matchedPhraseDisplay = multiResult.matchedWakeWord?.phrase ?: "Hey Myra"

            VoiceForegroundBridge.setWakeListenerState(WakeListenerState.VERIFIED)
            if (Settings.canDrawOverlays(this@BackgroundVoiceService) &&
                !VoiceForegroundBridge.isAppInForeground.value
            ) {
                floatingOrbController?.attachIfPermitted(
                    state = WakeListenerState.VERIFIED,
                    sessionPhase = VoiceSessionPhase.ACTIVATING,
                    showScreenEdgeGlow = true
                )
                VoiceForegroundBridge.setOrbOverlayVisible(true)
            } else {
                floatingOrbController?.detach()
                VoiceForegroundBridge.setOrbOverlayVisible(false)
            }
            vibrateBrief(45L)
            WakeWordSoundEffects.playConnectChimeAndAwait(
                context = this@BackgroundVoiceService,
                outputVolume = effectiveSettings.voiceOutputVolume,
                enabled = effectiveSettings.wakeWordSoundEffectsEnabled
            )
            val whoLabel = person?.name ?: "Guest (Unverified)"
            updateNotification("Wake '$matchedPhraseDisplay' · $whoLabel")

            val announcement = smartVoiceController.claimPersonalizedActivationAnnouncement(
                person = person,
                fallbackPersonalityMode = effectiveSettings.personalityMode,
                fallbackCallForYouName = person?.name ?: effectiveSettings.callForYouName
            )
            if (announcement != null) {
                floatingOrbController?.updateSessionPhase(VoiceSessionPhase.ANNOUNCING)
                val lang = if (effectiveSettings.preferredLanguage.contains("bangla", ignoreCase = true) ||
                    effectiveSettings.preferredLanguage.equals("bn", ignoreCase = true) ||
                    announcement.phrase.any { it in '\u0980'..'\u09FF' }
                ) {
                    AnnouncementLanguage.BANGLA
                } else {
                    AnnouncementLanguage.ENGLISH
                }
                runCatching {
                    announcementEngine.speakAndAwait(
                        message = announcement.phrase,
                        language = lang,
                        selectedVoice = effectiveSettings.activeVoiceOption,
                        voiceModelId = effectiveSettings.activeVoiceModel,
                        outputVolume = effectiveSettings.voiceOutputVolume,
                        styleGuidance = announcement.styleGuidance
                    )
                }
                smartVoiceController.markActivationAnnouncementComplete()
                delay(160L)
            }

            liveSessionMode = true
            geminiLiveService.startSession(
                settings = effectiveSettings,
                userName = person?.name ?: "Guest",
                skipActivationAnnouncement = true
            )

            if (!Settings.canDrawOverlays(this@BackgroundVoiceService)) {
                val launchIntent = MyraIntentRouter.buildLaunchIntent(
                    context = this,
                    tab = MyraLaunchTab.VOICE,
                    autoStartVoice = true
                )
                postWakeTriggerFallbackNotification(
                    phrase = "$matchedPhraseDisplay · $whoLabel",
                    launchIntent = launchIntent
                )
            }
            return true
        }

        // Legacy single-speaker profile fallback
        val latestProfile = latestProfileSnapshot ?: wakeWordProfileStore.currentProfile() ?: legacyFallback ?: return false
        val result = WakeWordSpeakerVerifier.verifyCandidateWithPrefixFallback(
            rawSamples = candidate,
            profile = latestProfile,
            strictSpeakerVerification = liveSettings.requireSpeakerVerification
        )
        VoiceForegroundBridge.setLastVerificationResult(result)
        Log.d(TAG, "Two-factor wake candidate evaluated: $result")

        val activated = smartVoiceController.evaluateTwoFactorAndActivate(result)
        if (!activated) return false
        activatedSuccess = true

        stopRecorderAction()
        smartVoiceController.setMicOwner(MicOwner.NONE)

        VoiceForegroundBridge.setWakeListenerState(WakeListenerState.VERIFIED)
        if (Settings.canDrawOverlays(this@BackgroundVoiceService) &&
            !VoiceForegroundBridge.isAppInForeground.value
        ) {
            floatingOrbController?.attachIfPermitted(
                state = WakeListenerState.VERIFIED,
                sessionPhase = VoiceSessionPhase.ACTIVATING,
                showScreenEdgeGlow = true
            )
            VoiceForegroundBridge.setOrbOverlayVisible(true)
        } else {
            floatingOrbController?.detach()
            VoiceForegroundBridge.setOrbOverlayVisible(false)
        }
        vibrateBrief(45L)
        WakeWordSoundEffects.playConnectChimeAndAwait(
            context = this@BackgroundVoiceService,
            outputVolume = liveSettings.voiceOutputVolume,
            enabled = liveSettings.wakeWordSoundEffectsEnabled
        )
        updateNotification("Verified (${result.matchedPhrase?.displayPhrase}) · MYRA Awake")

        val announcement = smartVoiceController.claimActivationAnnouncement(
            personalityMode = liveSettings.personalityMode,
            callForYouName = liveSettings.callForYouName
        )
        if (announcement != null) {
            floatingOrbController?.updateSessionPhase(VoiceSessionPhase.ANNOUNCING)
            runCatching {
                announcementEngine.speakAndAwait(
                    message = announcement.phrase,
                    language = AnnouncementLanguage.BANGLA,
                    selectedVoice = liveSettings.activeVoiceOption,
                    voiceModelId = liveSettings.activeVoiceModel,
                    outputVolume = liveSettings.voiceOutputVolume,
                    styleGuidance = announcement.styleGuidance
                )
            }
            smartVoiceController.markActivationAnnouncementComplete()
            delay(160L)
        }

        liveSessionMode = true
        geminiLiveService.startSession(
            settings = liveSettings,
            skipActivationAnnouncement = true
        )

        if (!Settings.canDrawOverlays(this@BackgroundVoiceService)) {
            val launchIntent = MyraIntentRouter.buildLaunchIntent(
                context = this,
                tab = MyraLaunchTab.VOICE,
                autoStartVoice = true
            )
            postWakeTriggerFallbackNotification(
                phrase = result.matchedPhrase?.displayPhrase ?: "Myra",
                launchIntent = launchIntent
            )
        }
        return true
        } finally {
            if (!activatedSuccess) {
                smartVoiceController.resetVerificationToStandby()
            }
        }
    }

    private fun applySpeakerPreferences(
        base: AppSettings,
        person: SpeakerPersonProfile?
    ): AppSettings {
        if (person == null) return base
        val prefs = person.preferences
        return base.copy(
            preferredLanguage = prefs.preferredLanguage.ifBlank { base.preferredLanguage },
            voiceLanguageSettings = base.voiceLanguageSettings.copy(
                defaultLanguage = prefs.preferredLanguage.ifBlank { base.voiceLanguageSettings.defaultLanguage }
            ),
            voiceName = prefs.resolvedVoiceOption().apiVoiceName,
            speakingSpeed = prefs.speakingSpeed.coerceIn(0.75f, 1.5f),
            personalityMode = prefs.resolvedPersonalityMode(),
            callForYouName = person.name
        )
    }

    private fun computeChunkRms(chunk: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sumSq = 0L
        for (i in 0 until count) {
            val s = chunk[i].toLong()
            sumSq += s * s
        }
        val meanSqNorm = sumSq.toDouble() / (count.toDouble() * 32768.0 * 32768.0)
        return sqrt(meanSqNorm).toFloat()
    }

    private fun vibrateBrief(ms: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun requestVoiceAudioFocus() {
        val manager = audioManager ?: return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(MyraAudioOutputHelper.speechPlaybackAttributes())
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(focusChangeListener)
            .build()
        focusRequest = req
        manager.requestAudioFocus(req)
    }

    private fun releaseAudioFocus() {
        val manager = audioManager ?: return
        focusRequest?.let { manager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "MYRA Voice & Background Orb",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps hands-free MYRA wake-word monitoring, floating orb, and live conversations active"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)

        val wakeAlertChannel = NotificationChannel(
            WAKE_ALERT_CHANNEL_ID,
            "MYRA Wake Word Activation",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Quick tap-to-open alert when 'Myra' / 'Hey Myra' is speaker-verified"
        }
        manager.createNotificationChannel(wakeAlertChannel)
    }

    private fun postWakeTriggerFallbackNotification(phrase: String, launchIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            WAKE_ALERT_NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, WAKE_ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_myra_tile)
            .setContentTitle("MYRA Speaker Verified ('$phrase')")
            .setContentText("Tap to start MYRA Live Voice now")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(WAKE_ALERT_NOTIFICATION_ID, notification) }
    }

    private fun updateNotification(status: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching {
            manager.notify(NOTIFICATION_ID, buildNotification(status, showLiveActions = liveSessionMode))
        }
    }

    private fun buildNotification(status: String, showLiveActions: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            MyraIntentRouter.buildLaunchIntent(this, MyraLaunchTab.VOICE, autoStartVoice = true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val muteIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BackgroundVoiceService::class.java).setAction(ACTION_TOGGLE_MUTE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, BackgroundVoiceService::class.java).setAction(ACTION_STOP_SERVICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_myra_tile)
            .setContentTitle("MYRA Voice Assistant")
            .setContentText(status)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .apply {
                if (showLiveActions) {
                    addAction(0, "Mute/Unmute", muteIntent)
                    addAction(0, "End Voice", stopIntent)
                } else {
                    addAction(0, "Open MYRA Voice", openIntent)
                    addAction(0, "Pause Background", stopIntent)
                }
            }
            .build()
    }

    companion object {
        private const val TAG = "BackgroundVoiceService"
        private const val CHANNEL_ID = "myra_live_voice_channel"
        private const val WAKE_ALERT_CHANNEL_ID = "myra_wake_alert_channel"
        private const val NOTIFICATION_ID = 4101
        private const val WAKE_ALERT_NOTIFICATION_ID = 4102
        private const val TASK_RESTART_REQUEST_CODE = 4109

        const val ACTION_START_FOREGROUND = "com.example.voice.ACTION_START_FOREGROUND"
        const val ACTION_SYNC_WAKE_ORB = "com.example.voice.ACTION_SYNC_WAKE_ORB"
        const val ACTION_BOOT_RESTORE = "com.example.voice.ACTION_BOOT_RESTORE"
        const val ACTION_TOGGLE_MUTE = "com.example.voice.ACTION_TOGGLE_MUTE"
        const val ACTION_STOP_SERVICE = "com.example.voice.ACTION_STOP_SERVICE"
        const val ACTION_UPDATE_STATUS = "com.example.voice.ACTION_UPDATE_STATUS"
        const val EXTRA_MUTED = "extra_muted"
        const val EXTRA_STATUS = "extra_status"

        fun start(context: Context): Boolean {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) return false
            VoiceForegroundBridge.setBackgroundManuallyPaused(false)
            val intent = Intent(context, BackgroundVoiceService::class.java)
                .setAction(ACTION_START_FOREGROUND)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to start BackgroundVoiceService: ${e.message}")
                false
            }
        }

        fun syncBackgroundState(context: Context): Boolean {
            VoiceForegroundBridge.setBackgroundManuallyPaused(false)
            val intent = Intent(context, BackgroundVoiceService::class.java)
                .setAction(ACTION_SYNC_WAKE_ORB)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to sync BackgroundVoiceService: ${e.message}")
                false
            }
        }

        fun startFromBoot(context: Context): Boolean {
            VoiceForegroundBridge.setBackgroundManuallyPaused(false)
            val intent = Intent(context, BackgroundVoiceService::class.java)
                .setAction(ACTION_BOOT_RESTORE)
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Boot start BackgroundVoiceService failed: ${e.message}")
                false
            }
        }

        fun updateStatus(context: Context, status: String) {
            if (!VoiceForegroundBridge.isForegroundActive.value) return
            val intent = Intent(context, BackgroundVoiceService::class.java)
                .setAction(ACTION_UPDATE_STATUS)
                .putExtra(EXTRA_STATUS, status)
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, BackgroundVoiceService::class.java))
            } catch (_: Exception) {
            }
            VoiceForegroundBridge.setForegroundActive(false)
            VoiceForegroundBridge.setOrbOverlayVisible(false)
            VoiceForegroundBridge.setWakeListenerState(WakeListenerState.OFF)
        }
    }
}

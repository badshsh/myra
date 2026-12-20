/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.session

import com.example.personality.PersonalityMode
import com.example.voice.wakeword.MultiSpeakerIdentificationResult
import com.example.voice.wakeword.MultiSpeakerVoiceRecognizer
import com.example.voice.wakeword.SpeakerMatchStatus
import com.example.voice.wakeword.SpeakerPersonProfile
import com.example.voice.wakeword.WakePhraseType
import com.example.voice.wakeword.WakeVerificationResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Explicit end-to-end voice session states for MYRA's Two-Factor Wake Activation,
 * Personal Activation Announcement, Live Conversation, and 10s Inactivity Timeout.
 */
enum class VoiceSessionPhase(
    val displayLabel: String,
    val orbVisible: Boolean
) {
    STANDBY("Standby · Wake Ready", orbVisible = false),
    WAKE_WORD_DETECTED("Wake Word Detected", orbVisible = false),
    VERIFYING_SPEAKER("Verifying Voiceprint...", orbVisible = false),
    ACTIVATING("Activating MYRA...", orbVisible = true),
    ANNOUNCING("Saying Hello...", orbVisible = true),
    LISTENING("Listening", orbVisible = true),
    USER_SPEAKING("Listening to You...", orbVisible = true),
    PROCESSING("Processing Request...", orbVisible = true),
    THINKING("Thinking...", orbVisible = true),
    SPEAKING("MYRA Speaking", orbVisible = true),
    WAITING_FOR_USER("Waiting for You...", orbVisible = true),
    IDLE_TIMEOUT("Session Timed Out", orbVisible = false),
    RETURNING_TO_STANDBY("Returning to Standby...", orbVisible = false)
}

enum class MicOwner {
    NONE,
    WAKE_WORD,
    LIVE_VOICE
}

data class ActivationAnnouncement(
    val phrase: String,
    val styleGuidance: String,
    val index: Int
)

/**
 * Selects friendly, non-repeating activation confirmation phrases spoken exclusively
 * through MYRA's configured Gemini Voice engine right after activation verification succeeds.
 */
class ActivationAnnouncementSelector(
    private val phrases: List<String> = DEFAULT_PHRASES,
    private val random: Random = Random.Default
) {
    private var lastIndex: Int = -1

    @Synchronized
    fun next(
        personalityMode: PersonalityMode = PersonalityMode.DEFAULT,
        callForYouName: String = ""
    ): ActivationAnnouncement {
        require(phrases.isNotEmpty()) { "Activation phrases cannot be empty" }
        val activePhrases = if (personalityMode == PersonalityMode.GF && phrases === DEFAULT_PHRASES) {
            GF_PHRASES
        } else {
            phrases
        }
        val chosenIndex = if (activePhrases.size == 1) {
            0
        } else {
            val candidates = activePhrases.indices.filter { it != lastIndex }
            candidates[random.nextInt(candidates.size)]
        }
        lastIndex = chosenIndex
        val styleGuidance = when (personalityMode) {
            PersonalityMode.FUNNY -> "Speak with light, playful warmth and a smile."
            PersonalityMode.PROFESSIONAL -> "Speak crisply, politely, and warmly."
            PersonalityMode.CALM -> "Speak gently, calmly, and reassuringly."
            PersonalityMode.CARING, PersonalityMode.AFFECTIONATE -> "Speak warmly and affectionately."
            PersonalityMode.GF -> "Speak like a real, loving girlfriend answering her phone—soft, smiling, playfully close warmth."
            PersonalityMode.MOTIVATIONAL -> "Speak brightly and energetically."
            PersonalityMode.SCI_FI -> "Speak with crisp futuristic poise and friendly clarity."
            PersonalityMode.TEACHER -> "Speak clearly, warmly, and attentively."
            PersonalityMode.DRAMATIC -> "Speak expressively and cheerfully."
            PersonalityMode.AI_ASSISTANT -> "Speak cleanly, quickly, and attentively."
            PersonalityMode.FRIENDLY, PersonalityMode.DEFAULT -> "Speak naturally, warmly, and slightly playfully."
        }
        val cleanName = callForYouName.trim()
        val rawPhrase = activePhrases[chosenIndex]
        val finalPhrase = if (
            cleanName.isNotEmpty() &&
            !cleanName.equals("Boss", ignoreCase = true) &&
            cleanName != "বস"
        ) {
            rawPhrase.replace("বস", cleanName)
        } else {
            rawPhrase
        }
        return ActivationAnnouncement(
            phrase = finalPhrase,
            styleGuidance = styleGuidance,
            index = chosenIndex
        )
    }

    companion object {
        val DEFAULT_PHRASES = listOf(
            "হ্যাঁ বস, বলুন! আমি শুনছি।",
            "জি বস, Myra হাজির!",
            "বলুন বস, কান খোলা আছে!",
            "হ্যাঁ বস, বলুন—আমি প্রস্তুত!",
            "জি বস, আপনার কথা শুনছি।",
            "Myra অনলাইনে, বস! বলুন কী করতে হবে?",
            "বস, আমি শুনতেছি! বলুন।"
        )

        val GF_PHRASES = listOf(
            "হুম বলো… আমি শুনছি।",
            "এই যে আমি, বলো কী হলো?",
            "কী গো, হঠাৎ ডাকলে যে?",
            "হ্যাঁ বলো, কী করছো?",
            "শুনছি তো, বলো না!",
            "হাই, মনে পড়লো আমার কথা?"
        )
    }
}

@Singleton
class SmartVoiceSessionController private constructor(
    private val scope: CoroutineScope,
    private val clockMs: () -> Long,
    private val inactivityTimeoutMs: Long
) {
    @Inject
    constructor() : this(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        clockMs = { System.currentTimeMillis() },
        inactivityTimeoutMs = DEFAULT_INACTIVITY_TIMEOUT_MS
    )

    private val lock = Any()

    private val _phase = MutableStateFlow(VoiceSessionPhase.STANDBY)
    val phase: StateFlow<VoiceSessionPhase> = _phase.asStateFlow()

    private val _micOwner = MutableStateFlow(MicOwner.NONE)
    val micOwner: StateFlow<MicOwner> = _micOwner.asStateFlow()

    private val _inactivitySecondsRemaining = MutableStateFlow<Int?>(null)
    val inactivitySecondsRemaining: StateFlow<Int?> = _inactivitySecondsRemaining.asStateFlow()

    private val _lastActivationPhrase = MutableStateFlow<String?>(null)
    val lastActivationPhrase: StateFlow<String?> = _lastActivationPhrase.asStateFlow()

    private val _activeWakePhrase = MutableStateFlow<WakePhraseType?>(null)
    val activeWakePhrase: StateFlow<WakePhraseType?> = _activeWakePhrase.asStateFlow()

    private val _isLiveOrbVisible = MutableStateFlow(false)
    val isLiveOrbVisible: StateFlow<Boolean> = _isLiveOrbVisible.asStateFlow()

    private val announcementSelector = ActivationAnnouncementSelector()

    private var timeoutJob: Job? = null
    private var echoSuppressionUntilMs: Long = 0L
    private var announcementPlayedForActivation: Boolean = false
    private var activeSessionToken: Long = 0L

    @Volatile
    private var timeoutShutdownHandler: ((reason: String) -> Unit)? = null

    fun setOnTimeoutShutdownListener(handler: ((reason: String) -> Unit)?) {
        timeoutShutdownHandler = handler
    }

    fun isSessionActiveOrActivating(): Boolean = synchronized(lock) {
        when (_phase.value) {
            VoiceSessionPhase.ACTIVATING,
            VoiceSessionPhase.ANNOUNCING,
            VoiceSessionPhase.LISTENING,
            VoiceSessionPhase.USER_SPEAKING,
            VoiceSessionPhase.PROCESSING,
            VoiceSessionPhase.THINKING,
            VoiceSessionPhase.SPEAKING,
            VoiceSessionPhase.WAITING_FOR_USER -> true
            else -> false
        }
    }

    fun isEchoSuppressionActive(): Boolean = synchronized(lock) {
        clockMs() < echoSuppressionUntilMs ||
            _phase.value == VoiceSessionPhase.ANNOUNCING ||
            _phase.value == VoiceSessionPhase.SPEAKING
    }

    fun activateEchoCooldown(durationMs: Long) {
        synchronized(lock) {
            val targetUntil = clockMs() + durationMs.coerceAtLeast(0L)
            if (targetUntil > echoSuppressionUntilMs) {
                echoSuppressionUntilMs = targetUntil
            }
        }
    }

    fun setMicOwner(owner: MicOwner) {
        synchronized(lock) {
            _micOwner.value = owner
        }
    }

    fun onWakePhraseCandidateDetected(phrase: WakePhraseType? = null): Boolean = synchronized(lock) {
        if (isSessionActiveOrActivating() || isEchoSuppressionActive()) {
            return@synchronized false
        }
        _activeWakePhrase.value = phrase
        transitionLocked(VoiceSessionPhase.WAKE_WORD_DETECTED)
        true
    }

    fun onBeginSpeakerVerification(): Boolean = synchronized(lock) {
        if (isSessionActiveOrActivating() || isEchoSuppressionActive()) {
            return@synchronized false
        }
        transitionLocked(VoiceSessionPhase.VERIFYING_SPEAKER)
        true
    }

    fun resetVerificationToStandby() = synchronized(lock) {
        if (_phase.value == VoiceSessionPhase.WAKE_WORD_DETECTED ||
            _phase.value == VoiceSessionPhase.VERIFYING_SPEAKER
        ) {
            _activeWakePhrase.value = null
            transitionLocked(VoiceSessionPhase.STANDBY)
        }
    }

    /**
     * Enforces mandatory Two-Factor Gate: Wake Word AND Speaker Verification must BOTH pass
     * before transitioning to ACTIVATING. Never activates on single-factor or uncertain results.
     */
    fun evaluateTwoFactorAndActivate(result: WakeVerificationResult): Boolean = synchronized(lock) {
        if (isSessionActiveOrActivating() || isEchoSuppressionActive()) {
            return@synchronized false
        }
        val twoFactorPassed = result.verified &&
            result.wakeWordMatched &&
            result.speakerVerified &&
            result.matchedPhrase != null
        if (!twoFactorPassed) {
            _activeWakePhrase.value = null
            transitionLocked(VoiceSessionPhase.STANDBY)
            return@synchronized false
        }
        _activeWakePhrase.value = result.matchedPhrase
        activeSessionToken += 1L
        announcementPlayedForActivation = false
        transitionLocked(VoiceSessionPhase.ACTIVATING)
        true
    }

    /**
     * Multi-person Wake Word & Speaker Identification gate.
     * - Identified enrolled speakers activate with their personalized name & preferences.
     * - Unrecognized speakers activate ONLY in restricted guest prompt mode if allowed,
     *   without auto-enrolling or granting sensitive action authority.
     */
    fun evaluateMultiSpeakerAndActivate(
        result: MultiSpeakerIdentificationResult,
        allowUnknownGuestGreeting: Boolean = true
    ): Boolean = synchronized(lock) {
        if (isSessionActiveOrActivating() || isEchoSuppressionActive()) {
            return@synchronized false
        }
        if (!result.wakeWordMatched || result.matchedWakeWord == null) {
            _activeWakePhrase.value = null
            transitionLocked(VoiceSessionPhase.STANDBY)
            return@synchronized false
        }
        val canActivate = when (result.matchStatus) {
            SpeakerMatchStatus.IDENTIFIED -> result.identifiedPerson != null
            SpeakerMatchStatus.UNKNOWN_SPEAKER, SpeakerMatchStatus.AMBIGUOUS_SPEAKER -> allowUnknownGuestGreeting
            SpeakerMatchStatus.NO_WAKE_WORD -> false
        }
        if (!canActivate) {
            _activeWakePhrase.value = null
            transitionLocked(VoiceSessionPhase.STANDBY)
            return@synchronized false
        }
        val mappedPhrase = if (result.matchedWakeWord.syllableTarget <= 2) {
            WakePhraseType.MYRA
        } else {
            WakePhraseType.HEY_MYRA
        }
        _activeWakePhrase.value = mappedPhrase
        activeSessionToken += 1L
        announcementPlayedForActivation = false
        transitionLocked(VoiceSessionPhase.ACTIVATING)
        true
    }

    /**
     * Begins a manually tapped or direct Live Voice activation cleanly.
     */
    fun beginManualActivation(): Boolean = synchronized(lock) {
        if (isSessionActiveOrActivating()) {
            return@synchronized false
        }
        _activeWakePhrase.value = null
        activeSessionToken += 1L
        announcementPlayedForActivation = false
        transitionLocked(VoiceSessionPhase.ACTIVATING)
        true
    }

    /**
     * Atomically reserves the one-time activation announcement for the current activation.
     * Returns null if already played for this activation or session is not active.
     */
    fun claimActivationAnnouncement(
        personalityMode: PersonalityMode,
        callForYouName: String = ""
    ): ActivationAnnouncement? =
        synchronized(lock) {
            if (announcementPlayedForActivation) {
                return@synchronized null
            }
            announcementPlayedForActivation = true
            val selected = announcementSelector.next(personalityMode, callForYouName)
            _lastActivationPhrase.value = selected.phrase
            echoSuppressionUntilMs = clockMs() + 15_000L
            transitionLocked(VoiceSessionPhase.ANNOUNCING)
            selected
        }

    fun claimPersonalizedActivationAnnouncement(
        person: SpeakerPersonProfile?,
        fallbackPersonalityMode: PersonalityMode,
        fallbackCallForYouName: String = ""
    ): ActivationAnnouncement? = synchronized(lock) {
        if (announcementPlayedForActivation) {
            return@synchronized null
        }
        announcementPlayedForActivation = true
        val greeting = if (person != null) {
            MultiSpeakerVoiceRecognizer.buildPersonalizedGreeting(person)
        } else {
            MultiSpeakerVoiceRecognizer.UNKNOWN_SPEAKER_GREETING
        }
        val mode = person?.preferences?.resolvedPersonalityMode() ?: fallbackPersonalityMode
        val base = announcementSelector.next(mode, person?.name ?: fallbackCallForYouName)
        val personalized = base.copy(phrase = greeting)
        _lastActivationPhrase.value = personalized.phrase
        echoSuppressionUntilMs = clockMs() + 15_000L
        transitionLocked(VoiceSessionPhase.ANNOUNCING)
        personalized
    }

    fun markActivationAnnouncementComplete(echoTailMs: Long = DEFAULT_ECHO_TAIL_MS) {
        synchronized(lock) {
            echoSuppressionUntilMs = clockMs() + echoTailMs
            if (_phase.value == VoiceSessionPhase.ANNOUNCING || _phase.value == VoiceSessionPhase.ACTIVATING) {
                transitionLocked(VoiceSessionPhase.WAITING_FOR_USER, startTimer = true)
            }
        }
    }

    fun onLiveVoiceConnectedReady(startWaitingTimer: Boolean = true) {
        synchronized(lock) {
            if (_phase.value == VoiceSessionPhase.ANNOUNCING) {
                return@synchronized
            }
            if (startWaitingTimer) {
                transitionLocked(VoiceSessionPhase.WAITING_FOR_USER, startTimer = true)
            } else {
                transitionLocked(VoiceSessionPhase.LISTENING)
            }
        }
    }

    fun onUserSpeechDetected() {
        synchronized(lock) {
            if (isEchoSuppressionActive() || !isSessionActiveOrActivating()) return
            if (_phase.value != VoiceSessionPhase.USER_SPEAKING) {
                transitionLocked(VoiceSessionPhase.USER_SPEAKING)
            } else {
                cancelTimeoutLocked()
            }
        }
    }

    fun onProcessingStarted() {
        synchronized(lock) {
            if (!isSessionActiveOrActivating()) return
            transitionLocked(VoiceSessionPhase.PROCESSING)
        }
    }

    fun onThinkingStarted() {
        synchronized(lock) {
            if (!isSessionActiveOrActivating()) return
            transitionLocked(VoiceSessionPhase.THINKING)
        }
    }

    fun onMyraSpeakingStarted() {
        synchronized(lock) {
            if (!isSessionActiveOrActivating()) return
            echoSuppressionUntilMs = clockMs() + 12_000L
            transitionLocked(VoiceSessionPhase.SPEAKING)
        }
    }

    fun onMyraSpeakingFinished(echoTailMs: Long = DEFAULT_ECHO_TAIL_MS) {
        synchronized(lock) {
            echoSuppressionUntilMs = clockMs() + echoTailMs
            if (!isSessionActiveOrActivating()) return
            // Immediately enter active listening / waiting and start a fresh 10-second timer
            transitionLocked(VoiceSessionPhase.WAITING_FOR_USER, startTimer = true)
        }
    }

    fun onInterruptedByUser() {
        synchronized(lock) {
            if (!isSessionActiveOrActivating()) return
            echoSuppressionUntilMs = 0L
            transitionLocked(VoiceSessionPhase.USER_SPEAKING)
        }
    }

    fun onMicrophoneMuted() {
        synchronized(lock) {
            if (!isSessionActiveOrActivating()) return
            // Keep session alive, do not count user silence while manually muted unless already timed out
            cancelTimeoutLocked()
            transitionLocked(VoiceSessionPhase.LISTENING)
        }
    }

    fun onSessionShutdownCompleted() {
        synchronized(lock) {
            cancelTimeoutLocked()
            echoSuppressionUntilMs = 0L
            announcementPlayedForActivation = false
            _activeWakePhrase.value = null
            _micOwner.value = MicOwner.NONE
            if (_phase.value == VoiceSessionPhase.IDLE_TIMEOUT) {
                transitionLocked(VoiceSessionPhase.RETURNING_TO_STANDBY)
            }
            transitionLocked(VoiceSessionPhase.STANDBY)
        }
    }

    private fun transitionLocked(nextPhase: VoiceSessionPhase, startTimer: Boolean = false) {
        cancelTimeoutLocked()
        _phase.value = nextPhase
        _isLiveOrbVisible.value = nextPhase.orbVisible

        if (nextPhase == VoiceSessionPhase.WAITING_FOR_USER && startTimer) {
            val token = activeSessionToken
            val totalSeconds = (inactivityTimeoutMs / 1000L).toInt().coerceAtLeast(1)
            _inactivitySecondsRemaining.value = totalSeconds
            timeoutJob = scope.launch {
                var remainingMs = inactivityTimeoutMs
                val stepMs = 1000L
                while (remainingMs > 0L) {
                    val waitSlice = minOf(stepMs, remainingMs)
                    delay(waitSlice)
                    remainingMs -= waitSlice
                    val stillWaiting = synchronized(lock) {
                        if (_phase.value != VoiceSessionPhase.WAITING_FOR_USER || activeSessionToken != token) {
                            false
                        } else {
                            val secs = ((remainingMs + 999L) / 1000L).toInt()
                            _inactivitySecondsRemaining.value = if (secs > 0) secs else null
                            true
                        }
                    }
                    if (!stillWaiting) return@launch
                }

                val shouldTriggerTimeout = synchronized(lock) {
                    if (_phase.value == VoiceSessionPhase.WAITING_FOR_USER && activeSessionToken == token) {
                        _inactivitySecondsRemaining.value = null
                        _phase.value = VoiceSessionPhase.IDLE_TIMEOUT
                        _isLiveOrbVisible.value = false
                        true
                    } else {
                        false
                    }
                }
                if (shouldTriggerTimeout) {
                    timeoutShutdownHandler?.invoke("10s continuous user inactivity")
                    onSessionShutdownCompleted()
                }
            }
        }
    }

    private fun cancelTimeoutLocked() {
        timeoutJob?.cancel()
        timeoutJob = null
        _inactivitySecondsRemaining.value = null
    }

    companion object {
        const val DEFAULT_INACTIVITY_TIMEOUT_MS = 10_000L
        const val DEFAULT_ECHO_TAIL_MS = 280L

        fun createForTest(
            scope: CoroutineScope,
            clockMs: () -> Long = { System.currentTimeMillis() },
            inactivityTimeoutMs: Long = DEFAULT_INACTIVITY_TIMEOUT_MS
        ): SmartVoiceSessionController = SmartVoiceSessionController(
            scope = scope,
            clockMs = clockMs,
            inactivityTimeoutMs = inactivityTimeoutMs
        )
    }
}

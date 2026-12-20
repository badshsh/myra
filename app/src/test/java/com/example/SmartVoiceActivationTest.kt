package com.example

import android.content.Context
import android.view.WindowManager
import com.example.background.AnnouncementEngine
import com.example.background.AnnouncementLanguage
import com.example.background.FocusDriver
import com.example.background.VoiceOutputDriver
import com.example.domain.model.ModelCatalog
import com.example.personality.PersonalityMode
import com.example.voice.overlay.FloatingMyraOrbController
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceOption
import com.example.voice.session.ActivationAnnouncementSelector
import com.example.voice.session.MicOwner
import com.example.voice.session.SmartVoiceSessionController
import com.example.voice.session.VoiceSessionPhase
import com.example.voice.wakeword.EnrolledSpeakerProfile
import com.example.voice.wakeword.WakeListenerState
import com.example.voice.wakeword.WakePhraseType
import com.example.voice.wakeword.WakeVerificationResult
import com.example.voice.wakeword.WakeWordSpeakerVerifier
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SmartVoiceActivationTest {

    private fun synthesizeVoicePhrase(
        f0Hz: Float,
        formant1Hz: Float,
        formant2Hz: Float,
        durationMs: Int,
        syllableCount: Int,
        amplitude: Float = 0.45f
    ): ShortArray {
        val sr = WakeWordSpeakerVerifier.SAMPLE_RATE
        val total = (sr * durationMs) / 1000
        val pad = (sr * 60) / 1000
        return ShortArray(total + pad * 2) { idx ->
            if (idx < pad || idx >= pad + total) {
                0
            } else {
                val n = idx - pad
                val t = n.toFloat() / sr
                val progress = n.toFloat() / total
                val syllEnv = abs(sin(PI * syllableCount * progress)).toFloat().coerceAtLeast(0.18f)
                val sig = (
                    0.50f * sin(2f * PI.toFloat() * f0Hz * t) +
                        0.30f * sin(2f * PI.toFloat() * (f0Hz * 2f) * t) +
                        0.45f * sin(2f * PI.toFloat() * formant1Hz * t) +
                        0.28f * sin(2f * PI.toFloat() * formant2Hz * t)
                    ) * amplitude * syllEnv
                (sig.coerceIn(-0.98f, 0.98f) * 32767f).toInt().toShort()
            }
        }
    }

    private fun synthesizeWhiteNoise(durationMs: Int, amplitude: Float = 0.25f): ShortArray {
        val sr = WakeWordSpeakerVerifier.SAMPLE_RATE
        val rng = Random(42)
        val total = (sr * durationMs) / 1000
        return ShortArray(total) {
            ((rng.nextFloat() * 2f - 1f) * amplitude * 32767f).toInt().toShort()
        }
    }

    private fun enrollSpeakerA(): EnrolledSpeakerProfile {
        val myra = List(5) { idx ->
            WakeWordSpeakerVerifier.extractSample(
                synthesizeVoicePhrase(140f + idx * 2f, 520f + idx * 8f, 1550f - idx * 10f, 430 + idx * 15, 2),
                WakePhraseType.MYRA
            )!!
        }
        val heyMyra = List(5) { idx ->
            WakeWordSpeakerVerifier.extractSample(
                synthesizeVoicePhrase(141f + idx * 2f, 530f + idx * 6f, 1580f + idx * 8f, 740 + idx * 20, 3),
                WakePhraseType.HEY_MYRA
            )!!
        }
        return WakeWordSpeakerVerifier.buildEnrolledProfile(myra, heyMyra)
    }

    @Test
    fun `two-factor gate passes genuine wake+speaker and rejects single-factor or imposter or noise`() {
        val profile = enrollSpeakerA()

        // 1. Genuine Speaker A saying "Hey Myra" -> Passes BOTH independently
        val validCandidate = synthesizeVoicePhrase(143f, 532f, 1585f, 760, 3)
        val pass = WakeWordSpeakerVerifier.verifyTwoFactor(validCandidate, profile)
        assertTrue("Expected two-factor pass: ${pass.reason}", pass.verified)
        assertTrue(pass.wakeWordMatched)
        assertTrue(pass.speakerVerified)
        assertEquals(WakePhraseType.HEY_MYRA, pass.matchedPhrase)

        // 2. Wake word rhythm/timing matches, but WRONG speaker -> Rejected
        val wrongSpeaker = synthesizeVoicePhrase(295f, 860f, 2750f, 740, 3)
        val failSpeaker = WakeWordSpeakerVerifier.verifyTwoFactor(wrongSpeaker, profile)
        assertFalse(failSpeaker.verified)
        assertFalse(failSpeaker.speakerVerified)

        // 3. Same speaker pitch, but WRONG / non-wake utterance (too short or 1-syllable long monotone) -> Rejected
        val tooBriefUtterance = synthesizeVoicePhrase(141f, 525f, 1560f, 160, 1)
        val failWake = WakeWordSpeakerVerifier.verifyTwoFactor(tooBriefUtterance, profile)
        assertFalse(failWake.verified)
        assertFalse(failWake.wakeWordMatched)

        // 4. Flat background broadband noise / TV static -> Rejected
        val tvNoise = synthesizeWhiteNoise(750)
        val failNoise = WakeWordSpeakerVerifier.verifyTwoFactor(tvNoise, profile)
        assertFalse(failNoise.verified)
        assertFalse(failNoise.wakeWordMatched)
        assertFalse(failNoise.speakerVerified)
    }

    @Test
    fun `controller enforces two-factor activation gate and rejects wake-only or speaker-only results`() = runTest {
        val controller = SmartVoiceSessionController.createForTest(backgroundScope)

        val wakeOnly = WakeVerificationResult(
            verified = false,
            matchedPhrase = WakePhraseType.MYRA,
            speakerSimilarity = 0.55f,
            phraseScore = 0.85f,
            combinedScore = 0.65f,
            thresholdUsed = 0.80f,
            reason = "Speaker rejected",
            wakeWordMatched = true,
            speakerVerified = false
        )
        assertFalse(controller.evaluateTwoFactorAndActivate(wakeOnly))
        assertEquals(VoiceSessionPhase.STANDBY, controller.phase.value)
        assertFalse(controller.isLiveOrbVisible.value)

        val speakerOnly = WakeVerificationResult(
            verified = false,
            matchedPhrase = null,
            speakerSimilarity = 0.92f,
            phraseScore = 0.42f,
            combinedScore = 0.70f,
            thresholdUsed = 0.80f,
            reason = "Wake phrase did not match",
            wakeWordMatched = false,
            speakerVerified = true
        )
        assertFalse(controller.evaluateTwoFactorAndActivate(speakerOnly))
        assertEquals(VoiceSessionPhase.STANDBY, controller.phase.value)
        assertFalse(controller.isLiveOrbVisible.value)

        val validBoth = WakeVerificationResult(
            verified = true,
            matchedPhrase = WakePhraseType.HEY_MYRA,
            speakerSimilarity = 0.91f,
            phraseScore = 0.88f,
            combinedScore = 0.90f,
            thresholdUsed = 0.80f,
            reason = "Two-factor verified",
            wakeWordMatched = true,
            speakerVerified = true
        )
        assertTrue(controller.evaluateTwoFactorAndActivate(validBoth))
        assertEquals(VoiceSessionPhase.ACTIVATING, controller.phase.value)
        assertTrue(controller.isLiveOrbVisible.value)

        // Resetting back to standby only affects pre-activation verification phases
        controller.onSessionShutdownCompleted()
        assertTrue(controller.onWakePhraseCandidateDetected(WakePhraseType.MYRA))
        assertEquals(VoiceSessionPhase.WAKE_WORD_DETECTED, controller.phase.value)
        controller.resetVerificationToStandby()
        assertEquals(VoiceSessionPhase.STANDBY, controller.phase.value)

        assertTrue(controller.onBeginSpeakerVerification())
        assertEquals(VoiceSessionPhase.VERIFYING_SPEAKER, controller.phase.value)
        controller.resetVerificationToStandby()
        assertEquals(VoiceSessionPhase.STANDBY, controller.phase.value)
    }

    @Test
    fun `activation announcement uses configured MYRA voice, never repeats back-to-back, and plays once per activation`() = runTest {
        val spokenTexts = mutableListOf<String>()
        var capturedVoice: VoiceOption? = null
        var capturedStyle: String? = null
        var capturedLanguage: AnnouncementLanguage? = null

        val fakeDriver = object : VoiceOutputDriver {
            override suspend fun initialize(): Boolean = true
            override fun configure(
                language: AnnouncementLanguage,
                selectedVoice: VoiceOption,
                voiceModelId: String,
                outputVolume: Float,
                styleGuidance: String?
            ): String {
                capturedLanguage = language
                capturedVoice = selectedVoice
                capturedStyle = styleGuidance
                return selectedVoice.displayName
            }

            override suspend fun speakAndAwait(text: String, utteranceId: String, timeoutMs: Long): Boolean {
                spokenTexts += text
                return true
            }

            override suspend fun shutdown() {}
        }
        val fakeFocus = object : FocusDriver {
            override fun requestTransientDuck(): Boolean = true
            override fun abandon() {}
        }

        val engine = AnnouncementEngine.createForTest(
            voiceDriver = fakeDriver,
            focusDriver = fakeFocus,
            dispatcher = StandardTestDispatcher(testScheduler)
        )
        val controller = SmartVoiceSessionController.createForTest(backgroundScope)

        // Test selector never repeats consecutively across 15 picks
        val selector = ActivationAnnouncementSelector()
        var previous: String? = null
        repeat(15) {
            val pick = selector.next(PersonalityMode.FUNNY)
            assertTrue(ActivationAnnouncementSelector.DEFAULT_PHRASES.contains(pick.phrase))
            assertNotEquals(previous, pick.phrase)
            assertTrue(pick.styleGuidance.contains("playful", ignoreCase = true))
            previous = pick.phrase
        }

        // Single announcement per activation
        assertTrue(controller.beginManualActivation())
        val firstClaim = controller.claimActivationAnnouncement(PersonalityMode.PROFESSIONAL)
        assertNotNull(firstClaim)
        assertNull(controller.claimActivationAnnouncement(PersonalityMode.PROFESSIONAL))

        val selectedVoice = VoiceCatalog.maleVoices.first()
        val spokenOk = engine.speakAndAwait(
            message = firstClaim!!.phrase,
            language = AnnouncementLanguage.BANGLA,
            selectedVoice = selectedVoice,
            voiceModelId = ModelCatalog.DEFAULT_LIVE_MODEL,
            outputVolume = 0.9f,
            styleGuidance = firstClaim.styleGuidance
        )
        advanceTimeBy(100L)
        runCurrent()

        assertTrue(spokenOk)
        assertEquals(listOf(firstClaim.phrase), spokenTexts)
        assertEquals(selectedVoice, capturedVoice)
        assertEquals(AnnouncementLanguage.BANGLA, capturedLanguage)
        assertEquals(firstClaim.styleGuidance, capturedStyle)

        // While ANNOUNCING, echo suppression blocks false self-triggering or user speech detection
        assertTrue(controller.isEchoSuppressionActive())
        controller.onUserSpeechDetected()
        assertEquals(VoiceSessionPhase.ANNOUNCING, controller.phase.value)
    }

    @Test
    fun `10-second inactivity timeout never interrupts active states and resets cleanly on speech`() = runTest {
        var nowMs = 1_000L
        val shutdownReasons = mutableListOf<String>()
        val controller = SmartVoiceSessionController.createForTest(
            scope = backgroundScope,
            clockMs = { nowMs },
            inactivityTimeoutMs = 10_000L
        )
        controller.setOnTimeoutShutdownListener { reason -> shutdownReasons += reason }

        assertTrue(controller.beginManualActivation())
        val announcement = controller.claimActivationAnnouncement(PersonalityMode.FRIENDLY)
        assertNotNull(announcement)
        controller.markActivationAnnouncementComplete(echoTailMs = 100L)
        assertEquals(VoiceSessionPhase.WAITING_FOR_USER, controller.phase.value)
        assertEquals(10, controller.inactivitySecondsRemaining.value)

        // Advance past echo tail, simulate user speaking at 4s
        nowMs += 4_000L
        advanceTimeBy(4_000L)
        runCurrent()
        assertEquals(6, controller.inactivitySecondsRemaining.value)

        controller.onUserSpeechDetected()
        assertEquals(VoiceSessionPhase.USER_SPEAKING, controller.phase.value)
        assertNull(controller.inactivitySecondsRemaining.value)

        // Even after 20 seconds of active user speaking, timeout NEVER fires
        nowMs += 20_000L
        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(VoiceSessionPhase.USER_SPEAKING, controller.phase.value)
        assertTrue(shutdownReasons.isEmpty())

        // Move through PROCESSING -> THINKING -> SPEAKING for 25s -> still NEVER times out
        controller.onProcessingStarted()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(VoiceSessionPhase.PROCESSING, controller.phase.value)

        controller.onThinkingStarted()
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(VoiceSessionPhase.THINKING, controller.phase.value)

        controller.onMyraSpeakingStarted()
        advanceTimeBy(10_000L)
        runCurrent()
        assertEquals(VoiceSessionPhase.SPEAKING, controller.phase.value)
        assertTrue(shutdownReasons.isEmpty())

        // Finish speaking -> starts a FRESH 10-second timer in WAITING_FOR_USER
        controller.onMyraSpeakingFinished(echoTailMs = 100L)
        assertEquals(VoiceSessionPhase.WAITING_FOR_USER, controller.phase.value)
        assertEquals(10, controller.inactivitySecondsRemaining.value)

        // Wait 8s (still active), then user speaks again -> timer cancelled/reset
        nowMs += 8_100L
        advanceTimeBy(8_100L)
        runCurrent()
        assertEquals(VoiceSessionPhase.WAITING_FOR_USER, controller.phase.value)
        controller.onUserSpeechDetected()
        assertEquals(VoiceSessionPhase.USER_SPEAKING, controller.phase.value)

        // Finish turn again, now wait full 10 continuous seconds of silence
        controller.onMyraSpeakingFinished(echoTailMs = 100L)
        assertEquals(VoiceSessionPhase.WAITING_FOR_USER, controller.phase.value)
        assertTrue(controller.isLiveOrbVisible.value)

        nowMs += 9_000L
        advanceTimeBy(9_000L)
        runCurrent()
        assertEquals(VoiceSessionPhase.WAITING_FOR_USER, controller.phase.value)
        assertTrue(controller.isLiveOrbVisible.value)

        nowMs += 1_000L
        advanceTimeBy(1_000L)
        runCurrent()

        // Timeout triggered cleanly: orb hidden, shutdown invoked, returned to STANDBY ready for next wake
        assertEquals(1, shutdownReasons.size)
        assertEquals(VoiceSessionPhase.STANDBY, controller.phase.value)
        assertFalse(controller.isLiveOrbVisible.value)
        assertEquals(MicOwner.NONE, controller.micOwner.value)

        // Duplicate activation rejected only while active; now in STANDBY, new activation works cleanly!
        assertTrue(controller.beginManualActivation())
        assertFalse(controller.beginManualActivation())
    }

    @Test
    fun `floating orb attaches as single instance with 4-edge rgb glow in background and detaches cleanly on timeout`() {
        val context = RuntimeEnvironment.getApplication()
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true)
        val controller = FloatingMyraOrbController(context) {}

        // In foreground -> orb only, no edge RGB glow
        controller.attachIfPermitted(
            WakeListenerState.VERIFIED,
            VoiceSessionPhase.ACTIVATING,
            showScreenEdgeGlow = false
        )
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(controller.isVisible())
        assertFalse(controller.isEdgeGlowVisible())

        // In background -> orb AND 4-edge RGB glow both active
        controller.attachIfPermitted(
            WakeListenerState.PAUSED_FOR_LIVE,
            VoiceSessionPhase.LISTENING,
            showScreenEdgeGlow = true
        )
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(controller.isVisible())
        assertTrue(controller.isEdgeGlowVisible())

        // Returning to foreground hides edge glow while keeping orb
        controller.attachIfPermitted(
            WakeListenerState.PAUSED_FOR_LIVE,
            VoiceSessionPhase.SPEAKING,
            showScreenEdgeGlow = false
        )
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(controller.isVisible())
        assertFalse(controller.isEdgeGlowVisible())

        // Detach on standby/timeout hides both orb and edge glow cleanly
        controller.detach()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(controller.isVisible())
        assertFalse(controller.isEdgeGlowVisible())

        // Rapid attach -> detach -> attach cancels stale hide and keeps orb + edge glow visible
        controller.attachIfPermitted(WakeListenerState.VERIFIED, VoiceSessionPhase.ACTIVATING, showScreenEdgeGlow = true)
        controller.detach()
        controller.attachIfPermitted(WakeListenerState.PAUSED_FOR_LIVE, VoiceSessionPhase.SPEAKING, showScreenEdgeGlow = true)
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(controller.isVisible())
        assertTrue(controller.isEdgeGlowVisible())

        com.example.voice.audio.VoiceForegroundBridge.setAppInForeground(true)
        assertTrue(com.example.voice.audio.VoiceForegroundBridge.isAppInForeground.value)
        com.example.voice.audio.VoiceForegroundBridge.setAppInForeground(false)
        assertFalse(com.example.voice.audio.VoiceForegroundBridge.isAppInForeground.value)
    }

    @Test
    fun `activation announcement personalizes Call for you name when customized`() {
        val selector = ActivationAnnouncementSelector()
        val customPick = selector.next(PersonalityMode.FRIENDLY, callForYouName = "Sabbir")
        assertTrue("Expected custom Call-for-you name in phrase: ${customPick.phrase}", customPick.phrase.contains("Sabbir"))
        assertFalse(customPick.phrase.contains("বস"))

        val defaultPick = selector.next(PersonalityMode.FRIENDLY, callForYouName = "Boss")
        assertTrue(ActivationAnnouncementSelector.DEFAULT_PHRASES.contains(defaultPick.phrase))
    }

    @Test
    fun `android default TextToSpeech is completely absent from main source tree`() {
        val mainSrcRoot = File("src/main/java").let {
            if (it.exists()) it else File("app/src/main/java")
        }
        assertTrue("Expected main source directory", mainSrcRoot.exists())
        val offendingFiles = mainSrcRoot.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .filter { file ->
                val text = file.readText()
                text.contains("android.speech.tts.TextToSpeech")
            }
            .map { it.path }
            .toList()
        assertTrue("Found forbidden Android default TextToSpeech in: $offendingFiles", offendingFiles.isEmpty())
    }

    @Test
    fun `wake word connect and disconnect chimes synthesize clean distinct waveforms`() {
        val connect = com.example.voice.audio.WakeWordSoundEffects.buildConnectChimePcm16(outputVolume = 1.0f)
        val disconnect = com.example.voice.audio.WakeWordSoundEffects.buildDisconnectChimePcm16(outputVolume = 1.0f)

        assertTrue("Connect chime must contain audio samples", connect.size > 4000)
        assertTrue("Disconnect chime must contain audio samples", disconnect.size > 4000)
        assertTrue("Connect chime must have non-zero signal", connect.any { it.toInt() != 0 })
        assertTrue("Disconnect chime must have non-zero signal", disconnect.any { it.toInt() != 0 })
        assertFalse("Connect and disconnect chimes must sound distinct", connect.contentEquals(disconnect))
        assertTrue("Connect chime fades cleanly to silence", abs(connect.last().toInt()) < 40)
        assertTrue("Disconnect chime fades cleanly to silence", abs(disconnect.last().toInt()) < 40)

        val ctx = RuntimeEnvironment.getApplication()
        // Must execute safely without throwing even when disabled or on headless Robolectric AudioTrack
        com.example.voice.audio.WakeWordSoundEffects.playConnectChimeAsync(ctx, enabled = false)
        com.example.voice.audio.WakeWordSoundEffects.playDisconnectChimeAsync(ctx, enabled = false)
        com.example.voice.audio.WakeWordSoundEffects.playConnectChimeAsync(ctx, enabled = true)
        com.example.voice.audio.WakeWordSoundEffects.playDisconnectChimeAsync(ctx, enabled = true)
    }

    @Test
    fun `wake audio capture ring buffer preserves wrap-around pre-roll and scales stride for low power`() {
        assertEquals(
            com.example.voice.audio.WakeAudioCaptureBuffers.ACTIVE_READ_SAMPLES,
            com.example.voice.audio.WakeAudioCaptureBuffers.selectReadSamples(isInteractive = true, isPowerSaveMode = false)
        )
        assertEquals(
            com.example.voice.audio.WakeAudioCaptureBuffers.LOW_POWER_READ_SAMPLES,
            com.example.voice.audio.WakeAudioCaptureBuffers.selectReadSamples(isInteractive = false, isPowerSaveMode = false)
        )
        assertEquals(
            com.example.voice.audio.WakeAudioCaptureBuffers.LOW_POWER_READ_SAMPLES,
            com.example.voice.audio.WakeAudioCaptureBuffers.selectReadSamples(isInteractive = true, isPowerSaveMode = true)
        )

        val buffers = com.example.voice.audio.WakeAudioCaptureBuffers(
            preRollCapacity = 6,
            maxUtteranceCapacity = 20
        )
        // Push 4, then 5 -> ring wraps around and keeps the most recent 6 samples [4..9]
        buffers.appendPreRoll(shortArrayOf(1, 2, 3, 4), 4)
        buffers.appendPreRoll(shortArrayOf(5, 6, 7, 8, 9), 5)
        buffers.startUtteranceFromPreRoll()
        buffers.appendUtterance(shortArrayOf(10, 11, 12), 3)

        val drained = buffers.drainCandidate()
        assertEquals(listOf<Short>(4, 5, 6, 7, 8, 9, 10, 11, 12), drained.toList())
        assertEquals(0, buffers.utteranceLength)
    }

    @Test
    fun `standalone Myra phrase still passes two-factor speaker verification cleanly with optimized DSP`() {
        val profile = enrollSpeakerA()
        val standaloneMyra = synthesizeVoicePhrase(142f, 524f, 1545f, 445, 2)
        val result = WakeWordSpeakerVerifier.verifyTwoFactor(standaloneMyra, profile)
        assertTrue("Expected standalone Myra verification pass: ${result.reason}", result.verified)
        assertTrue(result.wakeWordMatched)
        assertTrue(result.speakerVerified)
        assertEquals(WakePhraseType.MYRA, result.matchedPhrase)
    }

    @Test
    fun `continuous Hey Myra plus follow-up speech verifies via prefix fallback while rejecting imposter`() {
        val profile = enrollSpeakerA()
        val sr = WakeWordSpeakerVerifier.SAMPLE_RATE
        // Simulate 760ms genuine "Hey Myra" immediately followed by continuous 1100ms speech command
        val wakeSegment = synthesizeVoicePhrase(142f, 531f, 1582f, 760, 3)
        val trimmedWake = WakeWordSpeakerVerifier.trimSilence(wakeSegment)
        val trailingCommand = synthesizeVoicePhrase(146f, 690f, 1950f, 1100, 4)
        val pad = ShortArray((sr * 60) / 1000)
        val continuousUtterance = pad + trimmedWake + trailingCommand + pad

        val pass = WakeWordSpeakerVerifier.verifyCandidateWithPrefixFallback(
            rawSamples = continuousUtterance,
            profile = profile,
            strictSpeakerVerification = true
        )
        assertTrue("Expected continuous wake prefix verification to pass: ${pass.reason}", pass.verified)
        assertTrue(pass.wakeWordMatched)
        assertTrue(pass.speakerVerified)

        // Different speaker speaking continuously must still be rejected
        val imposterWake = WakeWordSpeakerVerifier.trimSilence(
            synthesizeVoicePhrase(295f, 860f, 2750f, 760, 3)
        )
        val imposterTrailing = synthesizeVoicePhrase(298f, 900f, 2800f, 1000, 4)
        val imposterContinuous = pad + imposterWake + imposterTrailing + pad
        val reject = WakeWordSpeakerVerifier.verifyCandidateWithPrefixFallback(
            rawSamples = imposterContinuous,
            profile = profile,
            strictSpeakerVerification = true
        )
        assertFalse("Expected imposter continuous utterance rejection", reject.verified)

        // Broadband noise must also be rejected
        val longNoise = synthesizeWhiteNoise(1600, amplitude = 0.25f)
        val rejectNoise = WakeWordSpeakerVerifier.verifyCandidateWithPrefixFallback(
            rawSamples = longNoise,
            profile = profile,
            strictSpeakerVerification = false
        )
        assertFalse("Expected noise rejection", rejectNoise.verified)
    }
}

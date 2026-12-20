package com.example

import android.content.Intent
import com.example.automation.BootAndSystemReceiver
import com.example.device.permissions.PermissionActionType
import com.example.device.permissions.PermissionInspector
import com.example.domain.model.AppSettings
import com.example.voice.audio.VoiceForegroundBridge
import com.example.voice.wakeword.VoicePrintSample
import com.example.voice.wakeword.WakeListenerState
import com.example.voice.wakeword.WakePhraseType
import com.example.voice.wakeword.WakeWordProfileStore
import com.example.voice.wakeword.WakeWordSpeakerVerifier
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WakeWordAndOrbTest {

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
                val syllEnv = kotlin.math.abs(sin(PI * syllableCount * progress)).toFloat().coerceAtLeast(0.18f)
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

    @Test
    fun `10-sample enrollment verifies matching speaker and rejects different speaker`() {
        val myraSamples = mutableListOf<VoicePrintSample>()
        val heyMyraSamples = mutableListOf<VoicePrintSample>()

        // Speaker A: baritone fundamental (~140 Hz) with distinct formants (520 Hz / 1550 Hz)
        repeat(5) { idx ->
            val pcm = synthesizeVoicePhrase(
                f0Hz = 138f + idx * 2f,
                formant1Hz = 520f + idx * 8f,
                formant2Hz = 1550f - idx * 10f,
                durationMs = 430 + idx * 15,
                syllableCount = 2
            )
            val quality = WakeWordSpeakerVerifier.assessCaptureQuality(pcm, WakePhraseType.MYRA)
            assertTrue("Expected acceptable capture: ${quality.feedbackMessage}", quality.isAcceptable)
            val extracted = WakeWordSpeakerVerifier.extractSample(pcm, WakePhraseType.MYRA)
            assertNotNull(extracted)
            myraSamples += extracted!!
        }

        repeat(5) { idx ->
            val pcm = synthesizeVoicePhrase(
                f0Hz = 140f + idx * 2f,
                formant1Hz = 530f + idx * 6f,
                formant2Hz = 1580f + idx * 8f,
                durationMs = 740 + idx * 20,
                syllableCount = 3
            )
            val quality = WakeWordSpeakerVerifier.assessCaptureQuality(pcm, WakePhraseType.HEY_MYRA)
            assertTrue("Expected acceptable capture: ${quality.feedbackMessage}", quality.isAcceptable)
            val extracted = WakeWordSpeakerVerifier.extractSample(pcm, WakePhraseType.HEY_MYRA)
            assertNotNull(extracted)
            heyMyraSamples += extracted!!
        }

        val profile = WakeWordSpeakerVerifier.buildEnrolledProfile(myraSamples, heyMyraSamples)
        assertTrue(profile.isComplete)
        assertEquals(10, profile.totalSamples)

        // Genuine Speaker A says "Myra"
        val genuineMyra = synthesizeVoicePhrase(
            f0Hz = 141f,
            formant1Hz = 525f,
            formant2Hz = 1560f,
            durationMs = 445,
            syllableCount = 2
        )
        val resMyra = WakeWordSpeakerVerifier.verifyCandidate(genuineMyra, profile, strictSpeakerVerification = true)
        assertTrue("Expected Speaker A 'Myra' verified: ${resMyra.reason}", resMyra.verified)
        assertEquals(WakePhraseType.MYRA, resMyra.matchedPhrase)

        // Genuine Speaker A says crisp standalone "Myra" quickly with softer onset
        val fastStandaloneMyra = synthesizeVoicePhrase(
            f0Hz = 140f,
            formant1Hz = 524f,
            formant2Hz = 1555f,
            durationMs = 290,
            syllableCount = 2,
            amplitude = 0.24f
        )
        val resFastMyra = WakeWordSpeakerVerifier.verifyCandidate(
            fastStandaloneMyra,
            profile,
            strictSpeakerVerification = true
        )
        assertTrue("Expected fast standalone 'Myra' verified: ${resFastMyra.reason}", resFastMyra.verified)
        assertEquals(WakePhraseType.MYRA, resFastMyra.matchedPhrase)

        // Genuine Speaker A says "Hey Myra"
        val genuineHeyMyra = synthesizeVoicePhrase(
            f0Hz = 143f,
            formant1Hz = 532f,
            formant2Hz = 1585f,
            durationMs = 760,
            syllableCount = 3
        )
        val resHey = WakeWordSpeakerVerifier.verifyCandidate(genuineHeyMyra, profile, strictSpeakerVerification = true)
        assertTrue("Expected Speaker A 'Hey Myra' verified: ${resHey.reason}", resHey.verified)
        assertEquals(WakePhraseType.HEY_MYRA, resHey.matchedPhrase)

        // Imposter Speaker B: higher pitch (295 Hz) and shifted brighter vocal tract (860 Hz / 2750 Hz)
        val imposterVoice = synthesizeVoicePhrase(
            f0Hz = 295f,
            formant1Hz = 860f,
            formant2Hz = 2750f,
            durationMs = 740,
            syllableCount = 3
        )
        val resImposter = WakeWordSpeakerVerifier.verifyCandidate(imposterVoice, profile, strictSpeakerVerification = true)
        assertFalse("Expected imposter voice rejected: ${resImposter.reason}", resImposter.verified)

        // Same speaker A saying a 1-syllable non-wake sound or flat monotone non-wake speech -> Rejected
        val sameSpeakerNonWakeShort = synthesizeVoicePhrase(
            f0Hz = 141f,
            formant1Hz = 525f,
            formant2Hz = 1560f,
            durationMs = 200,
            syllableCount = 1
        )
        val resNonWakeShort = WakeWordSpeakerVerifier.verifyTwoFactor(sameSpeakerNonWakeShort, profile)
        assertFalse("Expected short non-wake sound rejected", resNonWakeShort.verified)

        val sameSpeakerDifferentFormants = synthesizeVoicePhrase(
            f0Hz = 141f,
            formant1Hz = 790f,
            formant2Hz = 2150f,
            durationMs = 880,
            syllableCount = 5
        )
        val resNonWakePhrase = WakeWordSpeakerVerifier.verifyTwoFactor(sameSpeakerDifferentFormants, profile)
        assertFalse("Expected non-wake multi-syllable speech rejected: ${resNonWakePhrase.reason}", resNonWakePhrase.verified)
    }

    @Test
    fun `silence capture quality is rejected cleanly`() {
        val silence = ShortArray(WakeWordSpeakerVerifier.SAMPLE_RATE) { 0 }
        val res = WakeWordSpeakerVerifier.assessCaptureQuality(silence, WakePhraseType.MYRA)
        assertFalse(res.isAcceptable)
    }

    @Test
    fun `voiceprint profile serializes and deserializes losslessly`() {
        val myra = List(5) {
            WakeWordSpeakerVerifier.extractSample(
                synthesizeVoicePhrase(145f, 540f, 1600f, 440, 2),
                WakePhraseType.MYRA
            )!!
        }
        val heyMyra = List(5) {
            WakeWordSpeakerVerifier.extractSample(
                synthesizeVoicePhrase(148f, 550f, 1620f, 740, 3),
                WakePhraseType.HEY_MYRA
            )!!
        }
        val original = WakeWordSpeakerVerifier.buildEnrolledProfile(myra, heyMyra, enrolledAtMillis = 123456789L)
        val json = WakeWordProfileStore.serializeProfile(original)
        val decoded = WakeWordProfileStore.deserializeProfile(json)

        assertTrue(decoded.isComplete)
        assertEquals(2, decoded.version)
        assertEquals(5, decoded.myraSamples.size)
        assertEquals(5, decoded.heyMyraSamples.size)
        assertTrue(decoded.myraSamples.first().temporalTrajectory.isNotEmpty())
        assertTrue(decoded.myraSamples.first().syllablePeakCount > 0)
        assertEquals(original.calibratedThreshold, decoded.calibratedThreshold, 0.0001f)
        assertEquals(original.enrolledAtMillis, decoded.enrolledAtMillis)
    }

    @Test
    fun `boot receiver actions and overlay permission audit are configured`() {
        assertTrue(BootAndSystemReceiver.SUPPORTED_BOOT_ACTIONS.contains(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(BootAndSystemReceiver.SUPPORTED_BOOT_ACTIONS.contains(Intent.ACTION_MY_PACKAGE_REPLACED))

        val context = RuntimeEnvironment.getApplication()
        val audit = PermissionInspector.inspectAll(context)
        val overlayItem = audit.firstOrNull { it.id == "overlay_orb" }
        assertNotNull(overlayItem)
        assertEquals(PermissionActionType.OVERLAY_PERMISSION, overlayItem?.actionType)

        val defaults = AppSettings()
        assertFalse(defaults.wakeWordAlwaysOnEnabled)
        assertTrue(defaults.requireSpeakerVerification)
        assertFalse(defaults.backgroundOrbEnabled)
    }

    @Test
    fun `foreground bridge coordinates enrollment and manual pause without deadlock`() = runTest {
        try {
            VoiceForegroundBridge.setEnrollmentActive(true)
            VoiceForegroundBridge.setBackgroundManuallyPaused(true)
            assertTrue(VoiceForegroundBridge.isEnrollmentActive.value)
            assertTrue(VoiceForegroundBridge.isBackgroundManuallyPaused.value)

            VoiceForegroundBridge.setWakeListenerState(WakeListenerState.OFF)
            VoiceForegroundBridge.awaitWakeMicReleased(timeoutMs = 200L)

            VoiceForegroundBridge.setWakeListenerState(WakeListenerState.ARMED)
            val releaser = launch {
                delay(30L)
                VoiceForegroundBridge.setWakeListenerState(WakeListenerState.PAUSED_FOR_ENROLLMENT)
            }
            VoiceForegroundBridge.awaitWakeMicReleased(timeoutMs = 500L)
            releaser.join()

            assertEquals(WakeListenerState.PAUSED_FOR_ENROLLMENT, VoiceForegroundBridge.wakeListenerState.value)
        } finally {
            VoiceForegroundBridge.setEnrollmentActive(false)
            VoiceForegroundBridge.setBackgroundManuallyPaused(false)
            VoiceForegroundBridge.setWakeListenerState(WakeListenerState.OFF)
        }
    }
}

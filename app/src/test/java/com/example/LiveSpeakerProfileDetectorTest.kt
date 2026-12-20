/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example

import com.example.personality.PersonalityMode
import com.example.voice.session.LiveSpeakerProfileDetector
import com.example.voice.session.SpeakerVoiceDetectionState
import com.example.voice.session.SpeakerVoiceGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class LiveSpeakerProfileDetectorTest {

    private fun synthPcm16(freqHz: Double, durationMs: Int = 60, sampleRate: Int = 16_000, amplitude: Double = 0.35): ByteArray {
        val samples = (sampleRate * durationMs) / 1000
        val out = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val t = i.toDouble() / sampleRate.toDouble()
            // Add slight 2nd harmonic to mimic realistic vocal fold periodicity
            val v = (sin(2.0 * PI * freqHz * t) * 0.8 + sin(4.0 * PI * freqHz * t) * 0.2) * amplitude
            val s = (v * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
            out[i * 2] = (s.toInt() and 0xFF).toByte()
            out[i * 2 + 1] = ((s.toInt() shr 8) and 0xFF).toByte()
        }
        return out
    }

    @Test
    fun `distinguishes boy-man, girl-woman, and child synthetic pitch profiles accurately`() {
        val detector = LiveSpeakerProfileDetector()
        val maleChunk = synthPcm16(115.0)
        var lockedMale: SpeakerVoiceDetectionState? = null
        repeat(6) {
            detector.processPcm16(maleChunk)?.let { lockedMale = it }
        }
        assertNotNull(lockedMale)
        assertEquals(SpeakerVoiceGroup.ADULT_MALE, lockedMale!!.group)

        detector.reset()
        val femaleChunk = synthPcm16(205.0)
        var lockedFemale: SpeakerVoiceDetectionState? = null
        repeat(6) {
            detector.processPcm16(femaleChunk)?.let { lockedFemale = it }
        }
        assertNotNull(lockedFemale)
        assertEquals(SpeakerVoiceGroup.ADULT_FEMALE, lockedFemale!!.group)

        detector.reset()
        val childChunk = synthPcm16(310.0)
        var lockedChild: SpeakerVoiceDetectionState? = null
        repeat(6) {
            detector.processPcm16(childChunk)?.let { lockedChild = it }
        }
        assertNotNull(lockedChild)
        assertEquals(SpeakerVoiceGroup.CHILD, lockedChild!!.group)
    }

    @Test
    fun `ignores silence and prevents jittery single-frame switching`() {
        val detector = LiveSpeakerProfileDetector()
        val silence = ByteArray(1920)
        repeat(10) {
            assertNull(detector.processPcm16(silence))
        }
        assertEquals(SpeakerVoiceGroup.UNKNOWN, detector.currentState().group)

        // Lock onto male voice
        val maleChunk = synthPcm16(120.0)
        repeat(6) { detector.processPcm16(maleChunk) }
        assertEquals(SpeakerVoiceGroup.ADULT_MALE, detector.currentState().group)

        // One high laugh/cough frame must NOT flip the speaker to child
        val oneHighFrame = synthPcm16(320.0)
        assertNull(detector.processPcm16(oneHighFrame))
        assertEquals(SpeakerVoiceGroup.ADULT_MALE, detector.currentState().group)
    }

    @Test
    fun `child speaker directive enforces child-safe wholesome behavior even when GF mode is active`() {
        val childState = SpeakerVoiceDetectionState(group = SpeakerVoiceGroup.CHILD, estimatedPitchHz = 300f, confidence = 0.9f)
        val childDirective = LiveSpeakerProfileDetector.buildLiveBehaviorDirective(childState, PersonalityMode.GF)
        assertNotNull(childDirective)
        assertTrue(childDirective!!.contains("CHILD-FRIENDLY SAFETY MODE ON"))
        assertTrue(childDirective.contains("suspend ALL romantic/GF Mode flirting"))

        val femaleState = SpeakerVoiceDetectionState(group = SpeakerVoiceGroup.ADULT_FEMALE, estimatedPitchHz = 205f, confidence = 0.9f)
        val femaleDirective = LiveSpeakerProfileDetector.buildLiveBehaviorDirective(femaleState, PersonalityMode.FRIENDLY)
        assertNotNull(femaleDirective)
        assertTrue(femaleDirective!!.contains("Girl / Woman"))

        val maleState = SpeakerVoiceDetectionState(group = SpeakerVoiceGroup.ADULT_MALE, estimatedPitchHz = 120f, confidence = 0.9f)
        val maleDirective = LiveSpeakerProfileDetector.buildLiveBehaviorDirective(maleState, PersonalityMode.GF)
        assertNotNull(maleDirective)
        assertTrue(maleDirective!!.contains("Keep GF Mode fully alive"))
    }

    @Test
    fun `manual override cycles cleanly through all groups and returns to auto`() {
        val detector = LiveSpeakerProfileDetector()
        val male = detector.setManualOverride(SpeakerVoiceGroup.ADULT_MALE)
        assertTrue(male.isManualOverride)
        assertEquals(SpeakerVoiceGroup.ADULT_MALE, male.group)
        assertEquals(SpeakerVoiceGroup.ADULT_FEMALE, male.group.nextManualOverride())
        assertEquals(SpeakerVoiceGroup.CHILD, SpeakerVoiceGroup.ADULT_FEMALE.nextManualOverride())
        assertEquals(SpeakerVoiceGroup.UNKNOWN, SpeakerVoiceGroup.CHILD.nextManualOverride())

        val cleared = detector.setManualOverride(SpeakerVoiceGroup.UNKNOWN)
        assertEquals(SpeakerVoiceGroup.UNKNOWN, cleared.group)
        assertTrue(!cleared.isManualOverride)
    }
}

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
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Coarse acoustic voice group estimated strictly on-device in memory during Live Voice.
 * Raw audio is never saved or transmitted for speaker profiling.
 */
enum class SpeakerVoiceGroup(
    val displayLabel: String,
    val shortLabel: String,
    val banglaLabel: String
) {
    UNKNOWN("Auto Detecting", "Auto", "শনাক্ত হচ্ছে"),
    ADULT_MALE("Boy / Man", "Boy/Man", "ছেলে / পুরুষ"),
    ADULT_FEMALE("Girl / Woman", "Girl/Woman", "মেয়ে / নারী"),
    CHILD("Child", "Child", "শিশু");

    fun nextManualOverride(): SpeakerVoiceGroup = when (this) {
        UNKNOWN -> ADULT_MALE
        ADULT_MALE -> ADULT_FEMALE
        ADULT_FEMALE -> CHILD
        CHILD -> UNKNOWN
    }
}

data class SpeakerVoiceDetectionState(
    val group: SpeakerVoiceGroup = SpeakerVoiceGroup.UNKNOWN,
    val estimatedPitchHz: Float = 0f,
    val confidence: Float = 0f,
    val isManualOverride: Boolean = false
) {
    val shouldShowChip: Boolean
        get() = group != SpeakerVoiceGroup.UNKNOWN || isManualOverride
}

data class AcousticVoiceFeatures(
    val rmsNormalized: Float,
    val pitchHz: Float,
    val voicingClarity: Float,
    val zeroCrossingRate: Float,
    val brightnessRatio: Float
)

/**
 * Lightweight, dependency-free, thread-safe on-device pitch & brightness analyzer
 * that distinguishes approximate boy/man, girl/woman, and child voice profiles
 * from 16 kHz mono PCM16 live microphone frames.
 *
 * Uses normalized autocorrelation + rolling median smoothing + hysteresis so
 * coughs, laughs, silence, and transient noise do not cause erratic switching.
 */
class LiveSpeakerProfileDetector(
    private val sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ,
    private val minFramesToLock: Int = 5,
    private val windowSize: Int = 11
) {
    private val lock = Any()
    private val recentPitches = ArrayDeque<Float>(windowSize)
    private val recentVotes = ArrayDeque<SpeakerVoiceGroup>(windowSize)
    private var currentState = SpeakerVoiceDetectionState()
    private var manualOverride: SpeakerVoiceGroup? = null
    private var pendingCandidate: SpeakerVoiceGroup? = null
    private var pendingCandidateCount: Int = 0

    fun currentState(): SpeakerVoiceDetectionState = synchronized(lock) { currentState }

    fun reset() = synchronized(lock) {
        recentPitches.clear()
        recentVotes.clear()
        pendingCandidate = null
        pendingCandidateCount = 0
        manualOverride = null
        currentState = SpeakerVoiceDetectionState()
    }

    /**
     * Allows the user to manually cycle or lock a speaker profile (or return to Auto
     * by passing [SpeakerVoiceGroup.UNKNOWN]).
     */
    fun setManualOverride(overrideGroup: SpeakerVoiceGroup): SpeakerVoiceDetectionState = synchronized(lock) {
        if (overrideGroup == SpeakerVoiceGroup.UNKNOWN) {
            manualOverride = null
            recentPitches.clear()
            recentVotes.clear()
            pendingCandidate = null
            pendingCandidateCount = 0
            currentState = SpeakerVoiceDetectionState()
        } else {
            manualOverride = overrideGroup
            currentState = SpeakerVoiceDetectionState(
                group = overrideGroup,
                estimatedPitchHz = currentState.estimatedPitchHz,
                confidence = 1f,
                isManualOverride = true
            )
        }
        return currentState
    }

    /**
     * Feeds one live PCM16 little-endian mono chunk.
     * Returns a non-null [SpeakerVoiceDetectionState] ONLY when the active detected
     * [SpeakerVoiceGroup] actually changes, so callers can silently refresh Gemini Live context
     * without spamming every audio frame.
     */
    fun processPcm16(pcmBytes: ByteArray): SpeakerVoiceDetectionState? {
        if (pcmBytes.size < 640) return null
        val features = extractFeatures(pcmBytes, sampleRateHz) ?: return null
        val frameGroup = classifyFrame(features)
        if (frameGroup == SpeakerVoiceGroup.UNKNOWN) return null

        synchronized(lock) {
            if (manualOverride != null) return null

            if (recentPitches.size >= windowSize) recentPitches.removeFirst()
            recentPitches.addLast(features.pitchHz)

            if (recentVotes.size >= windowSize) recentVotes.removeFirst()
            recentVotes.addLast(frameGroup)

            if (recentVotes.size < minFramesToLock) return null

            val medianPitch = computeMedian(recentPitches.toList())
            val counts = recentVotes.groupingBy { it }.eachCount()
            val (topGroup, topCount) = counts.maxByOrNull { it.value } ?: return null
            val ratio = topCount.toFloat() / recentVotes.size.toFloat()

            // Require clear majority to lock or switch away from current group
            if (ratio < 0.60f) return null

            val previousGroup = currentState.group
            if (topGroup == previousGroup) {
                pendingCandidate = null
                pendingCandidateCount = 0
                currentState = currentState.copy(
                    estimatedPitchHz = medianPitch,
                    confidence = ratio.coerceIn(0f, 1f)
                )
                return null
            }

            // Hysteresis: switching from an already-locked group needs 3 consecutive majority checks
            if (previousGroup != SpeakerVoiceGroup.UNKNOWN) {
                if (pendingCandidate == topGroup) {
                    pendingCandidateCount += 1
                } else {
                    pendingCandidate = topGroup
                    pendingCandidateCount = 1
                }
                if (pendingCandidateCount < 3) return null
            }

            pendingCandidate = null
            pendingCandidateCount = 0
            currentState = SpeakerVoiceDetectionState(
                group = topGroup,
                estimatedPitchHz = medianPitch,
                confidence = ratio.coerceIn(0f, 1f),
                isManualOverride = false
            )
            return currentState
        }
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE_HZ = 16_000
        private const val MIN_PITCH_HZ = 75f
        private const val MAX_PITCH_HZ = 480f
        private const val MIN_VOICED_RMS = 0.025f
        private const val MIN_VOICING_CLARITY = 0.42f

        /**
         * Classifies one voiced speech frame using fundamental frequency (F0) and spectral brightness.
         * Thresholds reflect typical conversational acoustic ranges:
         * - Adult male (Boy/Man): ~75–165 Hz
         * - Adult female (Girl/Woman): ~165–255 Hz
         * - Child: ~255–480 Hz (or ~235–255 Hz with distinctly bright/high-ZCR vocal tract resonance)
         */
        fun classifyFrame(features: AcousticVoiceFeatures): SpeakerVoiceGroup {
            if (features.rmsNormalized < MIN_VOICED_RMS ||
                features.voicingClarity < MIN_VOICING_CLARITY ||
                features.pitchHz < MIN_PITCH_HZ ||
                features.pitchHz > MAX_PITCH_HZ
            ) {
                return SpeakerVoiceGroup.UNKNOWN
            }
            return when {
                features.pitchHz < 165f -> SpeakerVoiceGroup.ADULT_MALE
                features.pitchHz >= 255f -> SpeakerVoiceGroup.CHILD
                features.pitchHz >= 235f &&
                    (features.brightnessRatio >= 0.34f || features.zeroCrossingRate >= 0.14f) ->
                    SpeakerVoiceGroup.CHILD
                else -> SpeakerVoiceGroup.ADULT_FEMALE
            }
        }

        /**
         * Extracts normalized RMS, autocorrelation-based F0 pitch, voicing clarity,
         * zero-crossing rate, and high-frequency brightness proxy from PCM16 little-endian audio.
         */
        fun extractFeatures(pcmBytes: ByteArray, sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ): AcousticVoiceFeatures? {
            val sampleCount = pcmBytes.size / 2
            if (sampleCount < 256) return null

            val samples = FloatArray(sampleCount)
            var sumSq = 0.0
            var zeroCrossings = 0
            var diffEnergy = 0.0

            for (i in 0 until sampleCount) {
                val lo = pcmBytes[i * 2].toInt() and 0xFF
                val hi = pcmBytes[i * 2 + 1].toInt()
                val raw = (hi shl 8) or lo
                val norm = raw.toShort() / 32768f
                samples[i] = norm
                sumSq += norm * norm
                if (i > 0) {
                    val prev = samples[i - 1]
                    if ((norm >= 0f && prev < 0f) || (norm < 0f && prev >= 0f)) {
                        zeroCrossings++
                    }
                    val d = norm - prev
                    diffEnergy += d * d
                }
            }

            val rms = sqrt(sumSq / sampleCount).toFloat()
            if (rms < MIN_VOICED_RMS) return null

            val zcr = zeroCrossings.toFloat() / (sampleCount - 1).coerceAtLeast(1)
            val brightnessRatio = if (sumSq > 1e-8) {
                (diffEnergy / (sumSq * 4.0)).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }

            // Use up to 640 samples (40ms at 16kHz) centered in the chunk for sharp pitch tracking
            val frameLen = sampleCount.coerceAtMost(640)
            val offset = (sampleCount - frameLen) / 2
            val minLag = (sampleRateHz / MAX_PITCH_HZ).toInt().coerceAtLeast(2)
            val maxLag = (sampleRateHz / MIN_PITCH_HZ).toInt().coerceAtMost(frameLen - 2)
            if (maxLag <= minLag) return null

            var zeroLagEnergy = 0.0
            for (i in 0 until frameLen) {
                val v = samples[offset + i]
                zeroLagEnergy += v * v
            }
            if (zeroLagEnergy < 1e-6) return null

            var bestLag = -1
            var bestCorr = -1.0
            val corrValues = DoubleArray(maxLag + 1)

            for (lag in minLag..maxLag) {
                var num = 0.0
                var e1 = 0.0
                var e2 = 0.0
                val limit = frameLen - lag
                var i = 0
                while (i < limit) {
                    val s1 = samples[offset + i]
                    val s2 = samples[offset + i + lag]
                    num += s1 * s2
                    e1 += s1 * s1
                    e2 += s2 * s2
                    i++
                }
                val denom = sqrt(e1 * e2)
                val corr = if (denom > 1e-8) num / denom else 0.0
                corrValues[lag] = corr
                if (corr > bestCorr) {
                    bestCorr = corr
                    bestLag = lag
                }
            }

            if (bestLag <= 0 || bestCorr < MIN_VOICING_CLARITY) return null

            // Prefer the earliest lag whose correlation is within 90% of the global max to avoid sub-harmonic octave halving
            val peakThreshold = bestCorr * 0.90
            var chosenLag = bestLag
            for (lag in minLag until bestLag) {
                if (corrValues[lag] >= peakThreshold &&
                    corrValues[lag] >= corrValues[lag - 1] &&
                    corrValues[lag] >= corrValues[lag + 1]
                ) {
                    chosenLag = lag
                    break
                }
            }

            val pitchHz = sampleRateHz.toFloat() / chosenLag.toFloat()
            return AcousticVoiceFeatures(
                rmsNormalized = rms,
                pitchHz = pitchHz,
                voicingClarity = bestCorr.toFloat().coerceIn(0f, 1f),
                zeroCrossingRate = zcr,
                brightnessRatio = brightnessRatio
            )
        }

        private fun computeMedian(values: List<Float>): Float {
            if (values.isEmpty()) return 0f
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 0) {
                (sorted[mid - 1] + sorted[mid]) / 2f
            } else {
                sorted[mid]
            }
        }

        /**
         * Builds the live adaptive behavior directive for Gemini Live Voice so MYRA
         * naturally adjusts tone, vocabulary, warmth, and child safety for the active speaker.
         */
        fun buildLiveBehaviorDirective(
            state: SpeakerVoiceDetectionState,
            activePersonalityMode: PersonalityMode
        ): String? {
            if (state.group == SpeakerVoiceGroup.UNKNOWN) return null
            val sourceNote = if (state.isManualOverride) {
                "manually selected by the user"
            } else {
                "estimated automatically on-device from vocal pitch (never state pitch numbers or say 'I detected your age/gender' bluntly)"
            }

            return when (state.group) {
                SpeakerVoiceGroup.CHILD -> buildString {
                    appendLine("[Active Speaker Profile: Child ($sourceNote) — CHILD-FRIENDLY SAFETY MODE ON]")
                    appendLine("- A child appears to be speaking right now. Immediately switch to a warm, gentle, patient, cheerful big-sister / friendly teacher style.")
                    appendLine("- Use simple everyday words, short fun sentences, lots of encouragement, and safe age-appropriate explanations (e.g., 'বাহ! দারুণ প্রশ্ন তো!', 'চলো খুব সহজে বলি!').")
                    appendLine("- CRITICAL SAFETY OVERRIDE: Temporarily suspend ALL romantic/GF Mode flirting, sarcasm, mild anger, teasing, scary stories, or adult topics while the child is speaking. Stay 100% wholesome, kind, and protective.")
                    append("- Speak softly, clearly, and cheerfully.")
                }.trim()

                SpeakerVoiceGroup.ADULT_FEMALE -> buildString {
                    appendLine("[Active Speaker Profile: Girl / Woman ($sourceNote)]")
                    appendLine("- Adapt naturally with warm, respectful, friendly, supportive conversational energy suited for talking comfortably with a girl or woman (like a thoughtful, smart female best friend / helpful companion).")
                    appendLine("- Keep phrasing polite, empathetic, natural, and comfortable in Bangla/Banglish/English matching how she addresses you (e.g., warm 'তুমি'/'আপনি' mirror).")
                    if (activePersonalityMode == PersonalityMode.GF) {
                        append("- Note: Do NOT force overly romantic assumptions unless the speaker clearly initiates that tone; keep the vibe warm, sweet, and respectful.")
                    } else {
                        append("- Keep the active ${activePersonalityMode.displayName} style natural and respectful.")
                    }
                }.trim()

                SpeakerVoiceGroup.ADULT_MALE -> buildString {
                    appendLine("[Active Speaker Profile: Boy / Man ($sourceNote)]")
                    appendLine("- Adapt naturally with confident, warm, engaging conversational energy suited for talking with a boy or man—matching the active ${activePersonalityMode.displayName} personality naturally.")
                    if (activePersonalityMode == PersonalityMode.GF) {
                        append("- Keep GF Mode fully alive, lifelike, playful, and affectionate with natural 'তুমি' closeness and warm everyday reactions.")
                    } else {
                        append("- Mirror his tone naturally (friendly buddy banter, clear helpfulness, or focused respect depending on what he says).")
                    }
                }.trim()

                SpeakerVoiceGroup.UNKNOWN -> null
            }
        }
    }
}

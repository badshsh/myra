/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.wakeword

import com.example.personality.PersonalityMode
import com.example.voice.selection.VoiceCatalog
import com.example.voice.selection.VoiceOption
import kotlinx.serialization.Serializable

/**
 * Immutable built-in wake phrase definition. Custom user-defined wake words are removed
 * so the acoustic verifier and speech recognizer match only the verified built-in triggers.
 */
@Serializable
data class BuiltInWakeWord(
    val id: String,
    val phrase: String,
    val languageTag: String = "mixed",
    val syllableTarget: Int = 3,
    val minSpeechMs: Int = 260
)

@Serializable
enum class VoiceProfileStatus(val label: String) {
    ACTIVE("Active"),
    PAUSED("Paused"),
    DRAFT("Draft"),
    NEEDS_REENROLLMENT("Needs Samples")
}

@Serializable
data class SpeakerVoicePreferences(
    val preferredLanguage: String = "Bangla",
    val voiceOptionName: String = "Zephyr",
    val speakingSpeed: Float = 1.0f,
    val personalityModeName: String = PersonalityMode.FRIENDLY.name,
    val customGreeting: String = ""
) {
    fun resolvedVoiceOption(): VoiceOption =
        VoiceCatalog.resolveVoice(voiceOptionName)

    fun resolvedPersonalityMode(): PersonalityMode =
        PersonalityMode.entries.firstOrNull { it.name == personalityModeName } ?: PersonalityMode.FRIENDLY
}

@Serializable
data class StoredVoiceSampleDto(
    val wakePhraseText: String = "Hey Myra",
    val phraseTypeName: String = WakePhraseType.HEY_MYRA.name,
    val featureVector: List<Float> = emptyList(),
    val envelope: List<Float> = emptyList(),
    val estimatedPitchHz: Float = 0f,
    val durationMs: Int = 0,
    val rmsLevel: Float = 0f,
    val temporalTrajectory: List<Float> = emptyList(),
    val temporalDeltas: List<Float> = emptyList(),
    val syllablePeakCount: Int = 0,
    val qualityScore: Float = 0f,
    val fineTrajectory: List<Float> = emptyList()
) {
    fun toVoicePrintSample(): VoicePrintSample {
        val pType = WakePhraseType.entries.firstOrNull { it.name == phraseTypeName }
            ?: if (syllableTargetFromText(wakePhraseText) <= 2) WakePhraseType.MYRA else WakePhraseType.HEY_MYRA
        return VoicePrintSample(
            phraseType = pType,
            featureVector = featureVector.toFloatArray(),
            envelope = envelope.toFloatArray(),
            estimatedPitchHz = estimatedPitchHz,
            durationMs = durationMs,
            rmsLevel = rmsLevel,
            temporalTrajectory = temporalTrajectory.toFloatArray(),
            temporalDeltas = temporalDeltas.toFloatArray(),
            syllablePeakCount = syllablePeakCount,
            fineTrajectory = fineTrajectory.toFloatArray()
        )
    }

    companion object {
        fun fromSample(
            sample: VoicePrintSample,
            wakePhraseText: String,
            qualityScore: Float = 0.85f
        ): StoredVoiceSampleDto = StoredVoiceSampleDto(
            wakePhraseText = wakePhraseText,
            phraseTypeName = sample.phraseType.name,
            featureVector = sample.featureVector.toList(),
            envelope = sample.envelope.toList(),
            estimatedPitchHz = sample.estimatedPitchHz,
            durationMs = sample.durationMs,
            rmsLevel = sample.rmsLevel,
            temporalTrajectory = sample.temporalTrajectory.toList(),
            temporalDeltas = sample.temporalDeltas.toList(),
            syllablePeakCount = sample.syllablePeakCount,
            qualityScore = qualityScore,
            fineTrajectory = sample.fineTrajectory.toList()
        )

        fun syllableTargetFromText(phrase: String): Int {
            val words = phrase.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            return when {
                words.size >= 3 -> 4
                words.size == 2 -> 3
                else -> 2
            }
        }
    }
}

@Serializable
data class SpeakerPersonProfile(
    val personId: String,
    val name: String,
    val avatarFilePath: String? = null,
    val firebaseUserId: String? = null,
    val isOwner: Boolean = false,
    val status: VoiceProfileStatus = VoiceProfileStatus.ACTIVE,
    val samples: List<StoredVoiceSampleDto> = emptyList(),
    val speakerCentroid: List<Float> = emptyList(),
    val medianPitchHz: Float = 0f,
    val calibratedThreshold: Float = 0.76f,
    val recognitionAccuracyPercent: Int = 0,
    val preferences: SpeakerVoicePreferences = SpeakerVoicePreferences(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val lastMatchedAtMillis: Long? = null
) {
    val sampleCount: Int get() = samples.size

    val isEnrolled: Boolean
        get() = samples.size >= MIN_ENROLLMENT_SAMPLES && speakerCentroid.isNotEmpty()

    val isEligibleForMatching: Boolean
        get() = status == VoiceProfileStatus.ACTIVE && isEnrolled

    companion object {
        const val MIN_ENROLLMENT_SAMPLES = 5
        const val RECOMMENDED_ENROLLMENT_SAMPLES = 6
    }
}

enum class SpeakerMatchStatus(val label: String) {
    IDENTIFIED("Identified Speaker"),
    UNKNOWN_SPEAKER("Unknown Speaker"),
    AMBIGUOUS_SPEAKER("Ambiguous Match"),
    NO_WAKE_WORD("No Wake Word")
}

data class SpeakerCandidateScore(
    val personId: String,
    val personName: String,
    val similarityScore: Float,
    val pitchMatchScore: Float,
    val combinedConfidence: Float
)

data class MultiSpeakerIdentificationResult(
    val wakeWordMatched: Boolean,
    val matchedWakeWord: BuiltInWakeWord?,
    val wakeWordConfidence: Float,
    val matchStatus: SpeakerMatchStatus,
    val identifiedPerson: SpeakerPersonProfile?,
    val speakerConfidence: Float,
    val candidateScores: List<SpeakerCandidateScore> = emptyList(),
    val spokenCommandTranscript: String? = null,
    val voiceIdentifiesOnly: Boolean = true,
    val requiresBiometricOrPinForSensitive: Boolean = true,
    val greetingMessage: String,
    val reason: String,
    val timestampMillis: Long = System.currentTimeMillis()
) {
    fun toLegacyWakeResult(thresholdUsed: Float = 0.76f): WakeVerificationResult {
        val legacyPhrase = when {
            !wakeWordMatched -> null
            matchedWakeWord?.phrase?.contains("hey", ignoreCase = true) == true ||
                matchedWakeWord?.phrase?.contains("ও") == true -> WakePhraseType.HEY_MYRA
            else -> WakePhraseType.MYRA
        }
        return WakeVerificationResult(
            verified = wakeWordMatched && matchStatus == SpeakerMatchStatus.IDENTIFIED,
            matchedPhrase = legacyPhrase,
            speakerSimilarity = speakerConfidence,
            phraseScore = wakeWordConfidence,
            combinedScore = (speakerConfidence * 0.65f + wakeWordConfidence * 0.35f).coerceIn(0f, 1f),
            thresholdUsed = thresholdUsed,
            reason = reason,
            timestampMillis = timestampMillis,
            wakeWordMatched = wakeWordMatched,
            speakerVerified = matchStatus == SpeakerMatchStatus.IDENTIFIED
        )
    }
}

@Serializable
data class MultiPersonWakeStateSnapshot(
    val persons: List<SpeakerPersonProfile> = emptyList(),
    val allowUnknownSpeakerPrompt: Boolean = false,
    val autoEnrollUnknownSpeakers: Boolean = false,
    val sensitiveActionRequiresBiometricOrPin: Boolean = true,
    val securityPinSaltHex: String? = null,
    val securityPinHashHex: String? = null,
    val legacyMigrated: Boolean = false,
    val policyVersion: Int = 0
) {
    companion object {
        const val CURRENT_POLICY_VERSION = 3

        fun builtInWakeWords(): List<BuiltInWakeWord> = listOf(
            BuiltInWakeWord(
                id = "default_hey_myra",
                phrase = "Hey Myra",
                languageTag = "en",
                syllableTarget = 3,
                minSpeechMs = 400
            ),
            BuiltInWakeWord(
                id = "default_bn_mayra",
                phrase = "মায়রা",
                languageTag = "bn",
                syllableTarget = 2,
                minSpeechMs = 240
            ),
            BuiltInWakeWord(
                id = "default_bn_o_mayra",
                phrase = "ও মায়রা",
                languageTag = "bn",
                syllableTarget = 3,
                minSpeechMs = 360
            ),
            BuiltInWakeWord(
                id = "default_myra",
                phrase = "Myra",
                languageTag = "en",
                syllableTarget = 2,
                minSpeechMs = 240
            )
        )
    }
}

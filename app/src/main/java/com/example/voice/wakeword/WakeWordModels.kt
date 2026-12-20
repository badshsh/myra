package com.example.voice.wakeword

enum class WakePhraseType(
    val displayPhrase: String,
    val promptHint: String,
    val requiredSamples: Int,
    val minSpeechMs: Int
) {
    MYRA(
        displayPhrase = "Myra",
        promptHint = "Speak naturally at normal distance: \"Myra\"",
        requiredSamples = 5,
        minSpeechMs = 240
    ),
    HEY_MYRA(
        displayPhrase = "Hey Myra",
        promptHint = "Speak naturally as a short phrase: \"Hey Myra\"",
        requiredSamples = 5,
        minSpeechMs = 360
    )
}

data class VoicePrintSample(
    val phraseType: WakePhraseType,
    val featureVector: FloatArray,
    val envelope: FloatArray,
    val estimatedPitchHz: Float,
    val durationMs: Int,
    val rmsLevel: Float,
    val temporalTrajectory: FloatArray = FloatArray(0),
    val temporalDeltas: FloatArray = FloatArray(0),
    val syllablePeakCount: Int = 0,
    val fineTrajectory: FloatArray = FloatArray(0)
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VoicePrintSample) return false
        return phraseType == other.phraseType &&
            featureVector.contentEquals(other.featureVector) &&
            envelope.contentEquals(other.envelope) &&
            estimatedPitchHz == other.estimatedPitchHz &&
            durationMs == other.durationMs &&
            rmsLevel == other.rmsLevel &&
            temporalTrajectory.contentEquals(other.temporalTrajectory) &&
            temporalDeltas.contentEquals(other.temporalDeltas) &&
            syllablePeakCount == other.syllablePeakCount &&
            fineTrajectory.contentEquals(other.fineTrajectory)
    }

    override fun hashCode(): Int {
        var result = phraseType.hashCode()
        result = 31 * result + featureVector.contentHashCode()
        result = 31 * result + envelope.contentHashCode()
        result = 31 * result + estimatedPitchHz.hashCode()
        result = 31 * result + durationMs
        result = 31 * result + rmsLevel.hashCode()
        result = 31 * result + temporalTrajectory.contentHashCode()
        result = 31 * result + temporalDeltas.contentHashCode()
        result = 31 * result + syllablePeakCount
        result = 31 * result + fineTrajectory.contentHashCode()
        return result
    }
}

data class EnrolledSpeakerProfile(
    val version: Int = 2,
    val myraSamples: List<VoicePrintSample> = emptyList(),
    val heyMyraSamples: List<VoicePrintSample> = emptyList(),
    val speakerCentroid: FloatArray = FloatArray(0),
    val myraEnvelope: FloatArray = FloatArray(0),
    val heyMyraEnvelope: FloatArray = FloatArray(0),
    val medianPitchHz: Float = 0f,
    val calibratedThreshold: Float = 0.78f,
    val enrolledAtMillis: Long = 0L
) {
    val totalSamples: Int get() = myraSamples.size + heyMyraSamples.size

    val isComplete: Boolean
        get() = myraSamples.size >= WakePhraseType.MYRA.requiredSamples &&
            heyMyraSamples.size >= WakePhraseType.HEY_MYRA.requiredSamples &&
            speakerCentroid.isNotEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EnrolledSpeakerProfile) return false
        return version == other.version &&
            myraSamples == other.myraSamples &&
            heyMyraSamples == other.heyMyraSamples &&
            speakerCentroid.contentEquals(other.speakerCentroid) &&
            myraEnvelope.contentEquals(other.myraEnvelope) &&
            heyMyraEnvelope.contentEquals(other.heyMyraEnvelope) &&
            medianPitchHz == other.medianPitchHz &&
            calibratedThreshold == other.calibratedThreshold &&
            enrolledAtMillis == other.enrolledAtMillis
    }

    override fun hashCode(): Int {
        var result = version
        result = 31 * result + myraSamples.hashCode()
        result = 31 * result + heyMyraSamples.hashCode()
        result = 31 * result + speakerCentroid.contentHashCode()
        result = 31 * result + myraEnvelope.contentHashCode()
        result = 31 * result + heyMyraEnvelope.contentHashCode()
        result = 31 * result + medianPitchHz.hashCode()
        result = 31 * result + calibratedThreshold.hashCode()
        result = 31 * result + enrolledAtMillis.hashCode()
        return result
    }
}

data class CaptureQualityResult(
    val isAcceptable: Boolean,
    val durationMs: Int,
    val rmsLevel: Float,
    val feedbackMessage: String
)

data class WakeVerificationResult(
    val verified: Boolean,
    val matchedPhrase: WakePhraseType?,
    val speakerSimilarity: Float,
    val phraseScore: Float,
    val combinedScore: Float,
    val thresholdUsed: Float,
    val reason: String,
    val timestampMillis: Long = System.currentTimeMillis(),
    val wakeWordMatched: Boolean = verified && matchedPhrase != null,
    val speakerVerified: Boolean = verified
)

enum class WakeListenerState(val label: String) {
    OFF("Off"),
    ARMED("Listening for 'Myra' / 'Hey Myra'"),
    PAUSED_FOR_LIVE("Paused (Live Voice Active)"),
    PAUSED_FOR_ENROLLMENT("Paused (Recording Samples)"),
    BOOT_STANDBY("Orb Active · Tap to Arm Mic"),
    BLOCKED_NO_MIC("Microphone Permission Needed"),
    VERIFIED("Speaker Verified · Waking MYRA")
}

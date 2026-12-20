/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.wakeword

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * On-device Multi-Person Wake Word & Speaker Identification Engine.
 *
 * Security & Privacy guarantees:
 * 1. Matches ONLY fixed built-in wake triggers ("Hey Myra", "মায়রা", "ও মায়রা", "Myra").
 * 2. Prevents speaker-independent fallback loopholes when an enrolled voice speaks unrelated words.
 * 3. Compares 4-quarter + 8-slice phonetic trajectory, transition deltas, formant balance, and F0 pitch across ALL enrolled people.
 * 4. Separates Voice Identification from Sensitive Action Authorization (biometric/PIN still required).
 * 5. Unknown speakers never auto-create voice profiles.
 */
@Singleton
class MultiSpeakerVoiceRecognizer @Inject constructor(
    private val repository: MultiPersonWakeRepository
) {
    /**
     * Extracts and scores a single candidate utterance against built-in wake phrases and
     * all active enrolled speaker profiles.
     */
    fun identifySpeaker(
        rawSamples: ShortArray,
        transcriptHint: String? = null,
        strictSpeakerVerification: Boolean = true,
        noiseFloorRms: Float = 0.010f,
        allowUnknownSpeakerFallback: Boolean = true
    ): MultiSpeakerIdentificationResult {
        val state = repository.state.value
        val wakeWords = repository.wakeWords
        if (wakeWords.isEmpty()) {
            return noWakeResult("No built-in wake words available.")
        }

        val denoised = AudioFrontEndProcessor.applyPreEmphasisAndDenoise(rawSamples, noiseFloorRms)
        val trimmed = WakeWordSpeakerVerifier.trimSilence(denoised)
        val durationMs = (trimmed.size * 1000) / WakeWordSpeakerVerifier.SAMPLE_RATE
        if (durationMs < 235 || durationMs > 2500) {
            return noWakeResult("Utterance duration out of wake-phrase window ($durationMs ms).")
        }

        val candidate = WakeWordSpeakerVerifier.extractSample(trimmed, WakePhraseType.MYRA)
            ?: return noWakeResult("Low vocal energy or non-speech background noise.")

        if (!hasVocalQuality(candidate)) {
            return noWakeResult("Rejected non-speech noise or flat acoustic clutter.")
        }

        val activePersons = state.persons.filter { it.isEligibleForMatching }

        // 1. Evaluate Wake Word match (transcript hint + strict phonetic/temporal cadence)
        val wakeEvaluation = evaluateWakeWord(
            candidate = candidate,
            durationMs = durationMs,
            wakeWords = wakeWords,
            activePersons = activePersons,
            transcriptHint = transcriptHint,
            allowUnknownSpeakerFallback = allowUnknownSpeakerFallback
        )

        if (!wakeEvaluation.matched || wakeEvaluation.wakeWord == null) {
            return MultiSpeakerIdentificationResult(
                wakeWordMatched = false,
                matchedWakeWord = null,
                wakeWordConfidence = wakeEvaluation.confidence,
                matchStatus = SpeakerMatchStatus.NO_WAKE_WORD,
                identifiedPerson = null,
                speakerConfidence = 0f,
                candidateScores = emptyList(),
                spokenCommandTranscript = transcriptHint,
                voiceIdentifiesOnly = true,
                requiresBiometricOrPinForSensitive = true,
                greetingMessage = "",
                reason = wakeEvaluation.reason
            )
        }

        // 2. Wake word matched cleanly -> check if there are any enrolled speaker profiles
        if (activePersons.isEmpty()) {
            return MultiSpeakerIdentificationResult(
                wakeWordMatched = true,
                matchedWakeWord = wakeEvaluation.wakeWord,
                wakeWordConfidence = wakeEvaluation.confidence,
                matchStatus = SpeakerMatchStatus.UNKNOWN_SPEAKER,
                identifiedPerson = null,
                speakerConfidence = 0f,
                candidateScores = emptyList(),
                spokenCommandTranscript = transcriptHint,
                voiceIdentifiesOnly = true,
                requiresBiometricOrPinForSensitive = true,
                greetingMessage = UNKNOWN_SPEAKER_GREETING,
                reason = "Wake word '${wakeEvaluation.wakeWord.phrase}' detected, no speaker profiles enrolled."
            )
        }

        // 3. Score EVERY active enrolled person independently
        val rankedScores = activePersons.map { person ->
            scorePerson(
                candidate = candidate,
                person = person,
                matchedWakeWord = wakeEvaluation.wakeWord
            )
        }.sortedByDescending { it.score.combinedConfidence }

        val topEval = rankedScores.first()
        val secondEval = rankedScores.getOrNull(1)
        val topPerson = topEval.person
        val topScore = topEval.score.combinedConfidence

        val effectiveThreshold = if (strictSpeakerVerification) {
            topEval.effectiveThreshold
        } else {
            (topEval.effectiveThreshold - 0.03f).coerceAtLeast(0.72f)
        }

        val scoreMargin = if (secondEval != null) {
            topScore - secondEval.score.combinedConfidence
        } else {
            1f
        }
        val isAmbiguous = secondEval != null &&
            topScore >= effectiveThreshold &&
            secondEval.score.combinedConfidence >= effectiveThreshold - 0.02f &&
            scoreMargin < 0.025f

        val scoresOnly = rankedScores.map { it.score }

        if (isAmbiguous) {
            return MultiSpeakerIdentificationResult(
                wakeWordMatched = true,
                matchedWakeWord = wakeEvaluation.wakeWord,
                wakeWordConfidence = wakeEvaluation.confidence,
                matchStatus = SpeakerMatchStatus.AMBIGUOUS_SPEAKER,
                identifiedPerson = null,
                speakerConfidence = topScore,
                candidateScores = scoresOnly,
                spokenCommandTranscript = transcriptHint,
                voiceIdentifiesOnly = true,
                requiresBiometricOrPinForSensitive = true,
                greetingMessage = UNKNOWN_SPEAKER_GREETING,
                reason = "Wake word '${wakeEvaluation.wakeWord.phrase}' matched, but top speakers (${topPerson.name} vs ${secondEval.person.name}) were too close to distinguish."
            )
        }

        if (topScore < effectiveThreshold) {
            return MultiSpeakerIdentificationResult(
                wakeWordMatched = true,
                matchedWakeWord = wakeEvaluation.wakeWord,
                wakeWordConfidence = wakeEvaluation.confidence,
                matchStatus = SpeakerMatchStatus.UNKNOWN_SPEAKER,
                identifiedPerson = null,
                speakerConfidence = topScore,
                candidateScores = scoresOnly,
                spokenCommandTranscript = transcriptHint,
                voiceIdentifiesOnly = true,
                requiresBiometricOrPinForSensitive = true,
                greetingMessage = UNKNOWN_SPEAKER_GREETING,
                reason = "Wake word '${wakeEvaluation.wakeWord.phrase}' matched, speaker unrecognized (${(topScore * 100).toInt()}% < ${(effectiveThreshold * 100).toInt()}%)."
            )
        }

        // 4. Verified Multi-Speaker Match -> Personalized greeting (NO automatic sensitive authorization)
        repository.recordMatchedTimestamp(topPerson.personId)
        val greeting = buildPersonalizedGreeting(topPerson)
        return MultiSpeakerIdentificationResult(
            wakeWordMatched = true,
            matchedWakeWord = wakeEvaluation.wakeWord,
            wakeWordConfidence = wakeEvaluation.confidence,
            matchStatus = SpeakerMatchStatus.IDENTIFIED,
            identifiedPerson = topPerson,
            speakerConfidence = topScore,
            candidateScores = scoresOnly,
            spokenCommandTranscript = transcriptHint,
            voiceIdentifiesOnly = true,
            requiresBiometricOrPinForSensitive = true,
            greetingMessage = greeting,
            reason = "Identified ${topPerson.name} (${(topScore * 100).toInt()}%) on '${wakeEvaluation.wakeWord.phrase}'."
        )
    }

    /**
     * Supports both standalone wake phrases ("Hey Myra", "মায়রা", "ও মায়রা", "Myra") and continuous
     * utterances where the user speaks a command immediately without pausing.
     */
    fun identifyWithPrefixFallback(
        rawSamples: ShortArray,
        transcriptHint: String? = null,
        strictSpeakerVerification: Boolean = true,
        noiseFloorRms: Float = 0.010f,
        allowUnknownSpeakerFallback: Boolean = true
    ): MultiSpeakerIdentificationResult {
        val fullResult = identifySpeaker(
            rawSamples = rawSamples,
            transcriptHint = transcriptHint,
            strictSpeakerVerification = strictSpeakerVerification,
            noiseFloorRms = noiseFloorRms,
            allowUnknownSpeakerFallback = allowUnknownSpeakerFallback
        )
        if (fullResult.wakeWordMatched && fullResult.matchStatus == SpeakerMatchStatus.IDENTIFIED) {
            return fullResult
        }

        val denoised = AudioFrontEndProcessor.applyPreEmphasisAndDenoise(rawSamples, noiseFloorRms)
        val trimmed = WakeWordSpeakerVerifier.trimSilence(denoised)
        val durationMs = (trimmed.size * 1000) / WakeWordSpeakerVerifier.SAMPLE_RATE
        if (durationMs < 720 || durationMs > 3400) return fullResult

        val prefixWindowsMs = intArrayOf(500, 680, 860, 1060)
        var bestPrefix: MultiSpeakerIdentificationResult? = null
        for (windowMs in prefixWindowsMs) {
            if (windowMs >= durationMs - 140) break
            val prefixSamples = ((windowMs * WakeWordSpeakerVerifier.SAMPLE_RATE) / 1000)
                .coerceAtMost(trimmed.size)
            if (prefixSamples < (WakeWordSpeakerVerifier.SAMPLE_RATE * 240) / 1000) continue
            val prefix = trimmed.copyOfRange(0, prefixSamples)
            val eval = identifySpeaker(
                rawSamples = prefix,
                transcriptHint = transcriptHint,
                strictSpeakerVerification = strictSpeakerVerification,
                noiseFloorRms = noiseFloorRms,
                allowUnknownSpeakerFallback = allowUnknownSpeakerFallback
            )
            if (eval.wakeWordMatched && eval.matchStatus == SpeakerMatchStatus.IDENTIFIED) {
                if (bestPrefix == null || eval.speakerConfidence > bestPrefix.speakerConfidence) {
                    bestPrefix = eval
                }
            } else if (allowUnknownSpeakerFallback &&
                eval.wakeWordMatched &&
                eval.wakeWordConfidence >= 0.80f &&
                bestPrefix == null
            ) {
                bestPrefix = eval
            }
        }
        return bestPrefix ?: fullResult
    }

    private data class WakePhraseEval(
        val matched: Boolean,
        val wakeWord: BuiltInWakeWord?,
        val confidence: Float,
        val reason: String
    )

    private fun evaluateWakeWord(
        candidate: VoicePrintSample,
        durationMs: Int,
        wakeWords: List<BuiltInWakeWord>,
        activePersons: List<SpeakerPersonProfile>,
        transcriptHint: String?,
        allowUnknownSpeakerFallback: Boolean
    ): WakePhraseEval {
        // Check explicit transcript match first (e.g. from Android SpeechRecognizer in Bangla or English)
        val transcriptMatch = transcriptHint?.let {
            OnDeviceSpeechHelper.matchesWakePhraseText(it, wakeWords)
        }
        if (transcriptMatch != null) {
            return WakePhraseEval(
                matched = true,
                wakeWord = transcriptMatch,
                confidence = 0.94f,
                reason = "Matched transcript '${transcriptMatch.phrase}'."
            )
        }

        val allEnrolledSamples = activePersons.flatMap { it.samples }
        if (allEnrolledSamples.isEmpty()) {
            return WakePhraseEval(
                matched = false,
                wakeWord = null,
                confidence = 0f,
                reason = "No enrolled voice samples available to verify wake word acoustics."
            )
        }

        // Prevent the enrolled owner (or acoustically close voices) from bypassing strict phonetic checks
        // via speaker-independent cadence when speaking everyday non-wake words!
        val maxEnrolledVoiceSimilarity = activePersons.maxOfOrNull { person ->
            val centroidArr = person.speakerCentroid.toFloatArray()
            cosine(candidate.featureVector, centroidArr).coerceIn(0f, 1f)
        } ?: 0f
        val permitUnknownFallbackForUtterance = allowUnknownSpeakerFallback && maxEnrolledVoiceSimilarity < 0.58f

        // Acoustic evaluation across fixed built-in wake words using stored voiceprint phrase patterns
        var bestEntry: BuiltInWakeWord? = null
        var bestScore = 0f
        var bestCadenceOk = false

        for (entry in wakeWords) {
            val matchingSamples = allEnrolledSamples.filter {
                it.wakePhraseText.equals(entry.phrase, ignoreCase = true)
            }.ifEmpty {
                // Cross-phrase phonetic reuse ONLY within matching syllable group (2-syllable vs 3-syllable)
                if (entry.syllableTarget <= 2) {
                    allEnrolledSamples.filter {
                        it.phraseTypeName == WakePhraseType.MYRA.name ||
                            StoredVoiceSampleDto.syllableTargetFromText(it.wakePhraseText) <= 2
                    }
                } else {
                    allEnrolledSamples.filter {
                        it.phraseTypeName == WakePhraseType.HEY_MYRA.name ||
                            StoredVoiceSampleDto.syllableTargetFromText(it.wakePhraseText) >= 3
                    }
                }
            }
            if (matchingSamples.isEmpty()) continue

            val eval = scorePhraseGroupAcoustics(
                candidate = candidate,
                entry = entry,
                samples = matchingSamples,
                allowUnknownFallback = permitUnknownFallbackForUtterance
            )
            if (eval.cadenceOk && (!bestCadenceOk || eval.score > bestScore)) {
                bestCadenceOk = true
                bestScore = eval.score
                bestEntry = entry
            } else if (!bestCadenceOk && eval.score > bestScore) {
                bestScore = eval.score
                bestEntry = entry
            }
        }

        val matched = bestCadenceOk && bestEntry != null && bestScore >= 0.77f
        return WakePhraseEval(
            matched = matched,
            wakeWord = if (matched) bestEntry else null,
            confidence = bestScore,
            reason = if (matched) {
                "Acoustic wake phrase matched '${bestEntry.phrase}' (${(bestScore * 100).toInt()}%)."
            } else {
                "Wake phrase acoustics did not match built-in triggers (${(bestScore * 100).toInt()}%)."
            }
        )
    }

    private data class PhraseAcousticScore(
        val score: Float,
        val cadenceOk: Boolean
    )

    private fun scorePhraseGroupAcoustics(
        candidate: VoicePrintSample,
        entry: BuiltInWakeWord,
        samples: List<StoredVoiceSampleDto>,
        allowUnknownFallback: Boolean
    ): PhraseAcousticScore {
        if (samples.isEmpty()) return PhraseAcousticScore(0f, false)

        val isShort = entry.syllableTarget <= 2
        val minDur = entry.minSpeechMs.coerceAtLeast(if (isShort) 235 else 360)
        if (candidate.durationMs < minDur || candidate.durationMs > 2300) {
            return PhraseAcousticScore(0.18f, false)
        }

        val voiceSamples = samples.map { it.toVoicePrintSample() }
        val candSpectral = spectralSubVector(candidate.featureVector)
        val sampleSpectrals = voiceSamples.map { spectralSubVector(it.featureVector) }
        val centroidSpectral = averageL2(sampleSpectrals, SPECTRAL_BANDS)
        val centroidSpectralSim = cosine(candSpectral, centroidSpectral).coerceIn(0f, 1f)
        val maxSampleSpectralSim = (sampleSpectrals.maxOfOrNull { cosine(candSpectral, it) } ?: 0f).coerceIn(0f, 1f)
        val spectralSim = (centroidSpectralSim * 0.65f + maxSampleSpectralSim * 0.35f).coerceIn(0f, 1f)

        val validEnvelopes = voiceSamples.map { it.envelope }.filter { it.isNotEmpty() }
        var envCos = 0.5f
        var envPearson = 0.5f
        val envScore = if (validEnvelopes.isNotEmpty() && candidate.envelope.isNotEmpty()) {
            val meanEnv = averageL2(validEnvelopes, candidate.envelope.size)
            envCos = WakeWordSpeakerVerifier.cosineSimilarity(candidate.envelope, meanEnv).coerceIn(0f, 1f)
            envPearson = WakeWordSpeakerVerifier.pearsonSimilarity(candidate.envelope, meanEnv).coerceIn(0f, 1f)
            (envCos * 0.45f + envPearson * 0.55f).coerceIn(0f, 1f)
        } else {
            0.5f
        }
        val envModulation = candidate.envelope.let { env ->
            val maxE = env.maxOrNull() ?: 0f
            val minE = env.minOrNull() ?: 0f
            if (maxE > 1e-4f) (maxE - minE) / maxE else 0f
        }

        val validTrajs = voiceSamples.map { it.temporalTrajectory }
            .filter { it.size == TRAJECTORY_DIM }
        val trajScore: Float
        val minQuarterOk: Boolean
        if (validTrajs.isNotEmpty() && candidate.temporalTrajectory.size == TRAJECTORY_DIM) {
            val meanTraj = averageSlicedTrajectory(validTrajs, 4)
            val centroidQuarter = slicedTrajectoryMeanAndMin(candidate.temporalTrajectory, meanTraj, 4)
            val quarterEvals = validTrajs.map { slicedTrajectoryMeanAndMin(candidate.temporalTrajectory, it, 4) }
            val bestMean = quarterEvals.maxOf { it.first }
            val bestMinQ = max(centroidQuarter.second, quarterEvals.maxOf { it.second })
            trajScore = (centroidQuarter.first * 0.55f + bestMean * 0.45f).coerceIn(0f, 1f)
            minQuarterOk = bestMinQ >= if (isShort) 0.54f else 0.58f
        } else {
            trajScore = spectralSim
            minQuarterOk = spectralSim >= if (isShort) 0.77f else 0.79f
        }

        val fineTrajs = voiceSamples.map { it.fineTrajectory }
            .filter { it.size == FINE_TRAJECTORY_DIM }
        val fineTrajOk = if (fineTrajs.size >= (voiceSamples.size + 1) / 2 &&
            candidate.fineTrajectory.size == FINE_TRAJECTORY_DIM
        ) {
            val meanFine = averageSlicedTrajectory(fineTrajs, 8)
            val centroidFine = slicedTrajectoryMeanAndMin(candidate.fineTrajectory, meanFine, 8)
            val fineEvals = fineTrajs.map { slicedTrajectoryMeanAndMin(candidate.fineTrajectory, it, 8) }
            val bestFineMean = fineEvals.maxOf { it.first }
            val combinedFineMean = (centroidFine.first * 0.55f + bestFineMean * 0.45f).coerceIn(0f, 1f)
            val bestMinFine = max(centroidFine.second, fineEvals.maxOf { it.second })
            combinedFineMean >= (if (isShort) 0.74f else 0.76f) && bestMinFine >= 0.40f
        } else {
            true
        }

        val dynamicDeltas = voiceSamples.map { it.temporalDeltas }
            .filter { it.size == DELTA_DIM && l2Norm(it) >= 0.25f }
        val deltaOk = if (dynamicDeltas.size >= (voiceSamples.size + 1) / 2 &&
            candidate.temporalDeltas.size == DELTA_DIM
        ) {
            val centroidDelta = averageL2(dynamicDeltas, DELTA_DIM)
            val centroidDeltaSim = WakeWordSpeakerVerifier.cosineSimilarity(candidate.temporalDeltas, centroidDelta)
            val maxDeltaSim = dynamicDeltas.maxOfOrNull {
                WakeWordSpeakerVerifier.cosineSimilarity(candidate.temporalDeltas, it)
            } ?: 0f
            val combinedDelta = (centroidDeltaSim * 0.55f + maxDeltaSim * 0.45f)
            combinedDelta >= if (isShort) 0.46f else 0.50f
        } else {
            true
        }

        val avgDur = voiceSamples.map { it.durationMs }.average().toFloat().coerceAtLeast(minDur.toFloat())
        val durDiffRatio = abs(candidate.durationMs - avgDur) / avgDur
        val durScore = 1f - (durDiffRatio / 0.70f).coerceIn(0f, 1f)

        val syllableCountOk = if (candidate.syllablePeakCount <= 0) {
            false
        } else {
            val expectedMin = if (isShort && candidate.durationMs < 350) 1 else 2
            val expectedMax = entry.syllableTarget + if (isShort) 1 else 0
            candidate.syllablePeakCount in expectedMin..expectedMax
        }

        val combined = (trajScore * 0.40f + spectralSim * 0.25f + envScore * 0.22f + durScore * 0.13f).coerceIn(0f, 1f)
        val speakerIndependentCadence = (envScore * 0.66f + durScore * 0.34f).coerceIn(0f, 1f)

        val matchedEnrolledAcoustics = syllableCountOk &&
            minQuarterOk &&
            fineTrajOk &&
            deltaOk &&
            durScore >= 0.48f &&
            spectralSim >= (if (isShort) 0.77f else 0.79f) &&
            trajScore >= (if (isShort) 0.76f else 0.78f) &&
            envCos >= (if (isShort) 0.80f else 0.82f) &&
            envPearson >= (if (isShort) 0.48f else 0.52f) &&
            envModulation >= 0.36f

        // Unknown-speaker cadence fallback runs ONLY when explicitly allowed AND candidate voice
        // is not acoustically similar to an enrolled speaker (so owner chatter never bypasses phonetics).
        val exactFlatness = WakeWordSpeakerVerifier.recoverFlatnessMean(candidate.featureVector)
        val activeRatioNorm = (candidate.featureVector.getOrElse(22) { 0f } / 1.5f).coerceAtLeast(1e-4f)
        val voicedRatioNorm = candidate.featureVector.getOrElse(21) { 0f } / 1.8f
        val voicedFractionOfActive = voicedRatioNorm / activeRatioNorm
        val strongVocalSpeech = candidate.estimatedPitchHz in 75f..420f &&
            voicedFractionOfActive >= 0.50f &&
            exactFlatness < 0.45f
        val matchedUnknownSpeakerCadence = allowUnknownFallback &&
            strongVocalSpeech &&
            syllableCountOk &&
            envModulation >= 0.45f &&
            durScore >= 0.82f &&
            envCos >= 0.92f &&
            envPearson >= 0.78f

        val finalScore = if (matchedUnknownSpeakerCadence) {
            max(combined, speakerIndependentCadence * 0.88f)
        } else {
            combined
        }.coerceIn(0f, 1f)

        val cadenceOk = matchedEnrolledAcoustics || matchedUnknownSpeakerCadence

        return PhraseAcousticScore(finalScore, cadenceOk)
    }

    private data class PersonEval(
        val person: SpeakerPersonProfile,
        val score: SpeakerCandidateScore,
        val effectiveThreshold: Float
    )

    private fun scorePerson(
        candidate: VoicePrintSample,
        person: SpeakerPersonProfile,
        matchedWakeWord: BuiltInWakeWord
    ): PersonEval {
        val centroidArr = person.speakerCentroid.toFloatArray()
        val centroidSim = WakeWordSpeakerVerifier.cosineSimilarity(candidate.featureVector, centroidArr)
            .coerceIn(0f, 1f)

        val sampleVectors = person.samples.map { it.featureVector.toFloatArray() }.filter { it.isNotEmpty() }
        val phraseSpecificVectors = person.samples
            .filter { it.wakePhraseText.equals(matchedWakeWord.phrase, ignoreCase = true) }
            .map { it.featureVector.toFloatArray() }
            .filter { it.isNotEmpty() }

        val maxSampleSim = sampleVectors.maxOfOrNull {
            WakeWordSpeakerVerifier.cosineSimilarity(candidate.featureVector, it)
        }?.coerceIn(0f, 1f) ?: centroidSim

        val phraseCentroidSim = if (phraseSpecificVectors.isNotEmpty()) {
            val phraseCentroid = averageL2(phraseSpecificVectors, centroidArr.size)
            WakeWordSpeakerVerifier.cosineSimilarity(candidate.featureVector, phraseCentroid).coerceIn(0f, 1f)
        } else {
            centroidSim
        }

        val acousticSim = (max(centroidSim, phraseCentroidSim) * 0.62f + maxSampleSim * 0.38f).coerceIn(0f, 1f)

        val pitchMatchScore = when {
            candidate.estimatedPitchHz !in 65f..440f -> 0f
            person.medianPitchHz !in 65f..440f -> 0.50f
            else -> {
                val relDiff = abs(candidate.estimatedPitchHz - person.medianPitchHz) / person.medianPitchHz
                (1f - (relDiff / 0.42f)).coerceIn(0f, 1f)
            }
        }

        val pitchPenalty = if (person.medianPitchHz > 0f && candidate.estimatedPitchHz > 0f) {
            val ratio = candidate.estimatedPitchHz / person.medianPitchHz
            when {
                ratio > 1.36f || ratio < 0.74f -> ((abs(ratio - 1f) - 0.36f) * 0.30f).coerceIn(0f, 0.28f)
                else -> 0f
            }
        } else {
            0f
        }

        val rawCombined = (acousticSim * 0.84f + pitchMatchScore * 0.16f - pitchPenalty).coerceIn(0f, 1f)
        val centroidFloorPassed = max(centroidSim, phraseCentroidSim) >= 0.73f
        val combined = if (centroidFloorPassed) rawCombined else min(rawCombined, 0.64f)
        val personalThreshold = person.calibratedThreshold.coerceIn(0.76f, 0.88f)

        return PersonEval(
            person = person,
            score = SpeakerCandidateScore(
                personId = person.personId,
                personName = person.name,
                similarityScore = acousticSim,
                pitchMatchScore = pitchMatchScore,
                combinedConfidence = combined
            ),
            effectiveThreshold = personalThreshold
        )
    }

    private fun hasVocalQuality(candidate: VoicePrintSample): Boolean {
        val exactFlatness = WakeWordSpeakerVerifier.recoverFlatnessMean(candidate.featureVector)
        val activeRatioNorm = (candidate.featureVector.getOrElse(22) { 0f } / 1.5f).coerceAtLeast(1e-4f)
        val voicedRatioNorm = candidate.featureVector.getOrElse(21) { 0f } / 1.8f
        val voicedFractionOfActive = voicedRatioNorm / activeRatioNorm
        return exactFlatness < 0.54f &&
            candidate.estimatedPitchHz in 72f..425f &&
            voicedFractionOfActive >= 0.40f
    }

    private fun averageSlicedTrajectory(trajectories: List<FloatArray>, slices: Int): FloatArray {
        val dim = SPECTRAL_BANDS * slices
        val out = FloatArray(dim)
        if (trajectories.isEmpty()) return out
        for (q in 0 until slices) {
            val offset = q * SPECTRAL_BANDS
            val qSum = FloatArray(SPECTRAL_BANDS)
            trajectories.forEach { t ->
                if (t.size == dim) {
                    for (k in 0 until SPECTRAL_BANDS) qSum[k] += t[offset + k]
                }
            }
            var normSq = 0.0
            for (k in 0 until SPECTRAL_BANDS) normSq += qSum[k] * qSum[k]
            val inv = if (normSq > 1e-12) (1.0 / sqrt(normSq)).toFloat() else 0f
            for (k in 0 until SPECTRAL_BANDS) out[offset + k] = qSum[k] * inv
        }
        return out
    }

    private fun slicedTrajectoryMeanAndMin(a: FloatArray, b: FloatArray, slices: Int): Pair<Float, Float> {
        val bands = SPECTRAL_BANDS
        if (a.size != bands * slices || b.size != bands * slices) return 0f to 0f
        var sum = 0f
        var minS = 1f
        for (q in 0 until slices) {
            val offset = q * bands
            var dot = 0.0
            var magA = 0.0
            var magB = 0.0
            for (k in 0 until bands) {
                val av = a[offset + k].toDouble()
                val bv = b[offset + k].toDouble()
                dot += av * bv
                magA += av * av
                magB += bv * bv
            }
            val denom = sqrt(magA) * sqrt(magB)
            val sim = if (denom > 1e-8) (dot / denom).toFloat().coerceIn(-1f, 1f) else 0f
            sum += sim
            if (sim < minS) minS = sim
        }
        return (sum / slices) to minS
    }

    private fun l2Norm(vec: FloatArray): Float {
        var sq = 0.0
        for (v in vec) sq += v * v
        return sqrt(sq).toFloat()
    }

    private fun spectralSubVector(features: FloatArray): FloatArray {
        val out = FloatArray(SPECTRAL_BANDS)
        for (i in 0 until min(SPECTRAL_BANDS, features.size)) {
            out[i] = features[i]
        }
        return out
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float =
        WakeWordSpeakerVerifier.cosineSimilarity(a, b)

    private fun averageL2(vectors: List<FloatArray>, dim: Int): FloatArray {
        if (vectors.isEmpty() || dim <= 0) return FloatArray(dim.coerceAtLeast(0))
        val sum = FloatArray(dim)
        vectors.forEach { v ->
            for (i in 0 until min(dim, v.size)) sum[i] += v[i]
        }
        var normSq = 0.0
        for (x in sum) normSq += x * x
        val inv = if (normSq > 1e-12) (1.0 / sqrt(normSq)).toFloat() else 0f
        return FloatArray(dim) { i -> sum[i] * inv }
    }

    private fun noWakeResult(reason: String) = MultiSpeakerIdentificationResult(
        wakeWordMatched = false,
        matchedWakeWord = null,
        wakeWordConfidence = 0f,
        matchStatus = SpeakerMatchStatus.NO_WAKE_WORD,
        identifiedPerson = null,
        speakerConfidence = 0f,
        candidateScores = emptyList(),
        voiceIdentifiesOnly = true,
        requiresBiometricOrPinForSensitive = true,
        greetingMessage = "",
        reason = reason
    )

    companion object {
        private const val SPECTRAL_BANDS = 16
        private const val TRAJECTORY_DIM = SPECTRAL_BANDS * 4
        private const val FINE_TRAJECTORY_DIM = SPECTRAL_BANDS * 8
        private const val DELTA_DIM = SPECTRAL_BANDS * 3
        const val UNKNOWN_SPEAKER_GREETING = "Hello! আমি মায়রা। আপনার নাম কী?"

        fun buildPersonalizedGreeting(person: SpeakerPersonProfile): String {
            val custom = person.preferences.customGreeting.trim()
            if (custom.isNotBlank()) {
                return custom.replace("{name}", person.name)
            }
            val lang = person.preferences.preferredLanguage.lowercase()
            return if (lang.contains("bangla") || lang.contains("bengali") || lang == "bn") {
                "Hello ${person.name}! বলুন, কীভাবে সাহায্য করতে পারি?"
            } else {
                "Hello ${person.name}! How can I help you?"
            }
        }
    }
}

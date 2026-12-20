package com.example.voice.wakeword

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure Kotlin on-device DSP acoustic extractor and speaker verifier operating on 16 kHz mono PCM.
 * Extracts log-mel spectral band descriptors, spectral shape, autocorrelation F0 pitch,
 * and normalized syllable energy envelopes for 5x "Myra" + 5x "Hey Myra" enrollment and verification.
 */
object WakeWordSpeakerVerifier {

    const val SAMPLE_RATE = 16_000
    private const val FRAME_SIZE = 400 // 25 ms
    private const val HOP_SIZE = 160 // 10 ms
    private const val ENVELOPE_BINS = 16
    private const val FEATURE_DIM = 24
    private const val SPECTRAL_BANDS = 16
    private const val TEMPORAL_QUARTERS = 4
    private const val FINE_SLICES = 8
    private const val TRAJECTORY_DIM = TEMPORAL_QUARTERS * SPECTRAL_BANDS
    private const val FINE_TRAJECTORY_DIM = FINE_SLICES * SPECTRAL_BANDS
    private const val DELTA_DIM = (TEMPORAL_QUARTERS - 1) * SPECTRAL_BANDS

    // 16 mel-spaced frequencies spanning primary vocal formants & harmonics (120 Hz .. 6400 Hz)
    private val MEL_BAND_CENTERS_HZ = floatArrayOf(
        130f, 195f, 275f, 370f,
        485f, 625f, 795f, 1000f,
        1250f, 1550f, 1920f, 2370f,
        2920f, 3600f, 4450f, 5600f
    )

    private val GOERTZEL_COEFFS = DoubleArray(MEL_BAND_CENTERS_HZ.size) { idx ->
        val k = (0.5 + (FRAME_SIZE.toDouble() * MEL_BAND_CENTERS_HZ[idx]) / SAMPLE_RATE).toInt()
        val omega = (2.0 * PI * k) / FRAME_SIZE
        2.0 * cos(omega)
    }

    private val HAMMING_WINDOW = FloatArray(FRAME_SIZE) { n ->
        (0.54f - 0.46f * cos((2.0 * PI * n) / (FRAME_SIZE - 1))).toFloat()
    }

    fun assessCaptureQuality(
        samples: ShortArray,
        phraseType: WakePhraseType
    ): CaptureQualityResult {
        if (samples.size < SAMPLE_RATE / 5) {
            return CaptureQualityResult(
                isAcceptable = false,
                durationMs = (samples.size * 1000) / SAMPLE_RATE,
                rmsLevel = 0f,
                feedbackMessage = "Recording too short. Say \"${phraseType.displayPhrase}\" clearly."
            )
        }
        val trimmed = trimSilence(samples)
        val durationMs = (trimmed.size * 1000) / SAMPLE_RATE
        val rms = computeRmsNormalized(trimmed)

        if (durationMs < phraseType.minSpeechMs) {
            return CaptureQualityResult(
                isAcceptable = false,
                durationMs = durationMs,
                rmsLevel = rms,
                feedbackMessage = "Speech too brief ($durationMs ms). Say \"${phraseType.displayPhrase}\" clearly."
            )
        }
        if (durationMs > 2600) {
            return CaptureQualityResult(
                isAcceptable = false,
                durationMs = durationMs,
                rmsLevel = rms,
                feedbackMessage = "Capture too long — say only \"${phraseType.displayPhrase}\"."
            )
        }
        if (rms < 0.012f) {
            return CaptureQualityResult(
                isAcceptable = false,
                durationMs = durationMs,
                rmsLevel = rms,
                feedbackMessage = "Voice too quiet. Move slightly closer and say \"${phraseType.displayPhrase}\"."
            )
        }
        return CaptureQualityResult(
            isAcceptable = true,
            durationMs = durationMs,
            rmsLevel = rms,
            feedbackMessage = "Sample captured cleanly ($durationMs ms)."
        )
    }

    fun extractSample(
        rawSamples: ShortArray,
        phraseType: WakePhraseType
    ): VoicePrintSample? {
        val trimmed = trimSilence(rawSamples)
        if (trimmed.size < FRAME_SIZE * 2) return null

        val durationMs = (trimmed.size * 1000) / SAMPLE_RATE
        val rms = computeRmsNormalized(trimmed)
        if (rms < 0.012f) return null

        val bandCount = MEL_BAND_CENTERS_HZ.size
        val bandAccum = DoubleArray(bandCount)
        val bandSqAccum = DoubleArray(bandCount)
        val bandExp = DoubleArray(bandCount)
        val activeBandFrames = mutableListOf<DoubleArray>()
        val estimatedFrames = max(1, (trimmed.size - FRAME_SIZE) / HOP_SIZE + 1)
        val frameEnergies = ArrayList<Float>(estimatedFrames)
        val pitches = ArrayList<Float>(estimatedFrames)
        var zcrSum = 0.0
        var centroidSum = 0.0
        var rolloffSum = 0.0
        var flatnessSum = 0.0
        var activeFrames = 0
        var totalFrames = 0

        val frame = FloatArray(FRAME_SIZE)
        var start = 0
        while (start + FRAME_SIZE <= trimmed.size) {
            totalFrames += 1
            var frameEnergySum = 0.0
            var zeroCrossings = 0
            var prevSign = trimmed[start] >= 0

            for (i in 0 until FRAME_SIZE) {
                val sampleNorm = trimmed[start + i] / 32768.0f
                val windowed = sampleNorm * HAMMING_WINDOW[i]
                frame[i] = windowed
                frameEnergySum += (sampleNorm * sampleNorm)
                val sign = trimmed[start + i] >= 0
                if (i > 0 && sign != prevSign) zeroCrossings += 1
                prevSign = sign
            }

            val frameRms = sqrt(frameEnergySum / FRAME_SIZE).toFloat()
            frameEnergies.add(frameRms)

            if (frameRms > max(0.010f, rms * 0.25f)) {
                activeFrames += 1
                zcrSum += zeroCrossings.toDouble() / FRAME_SIZE

                val bandPowers = DoubleArray(bandCount)
                var totalPower = 1e-9
                var weightedFreq = 0.0
                var geomLogSum = 0.0
                var totalBandExp = 0.0

                for (b in 0 until bandCount) {
                    val power = goertzelPowerWithCoeff(frame, GOERTZEL_COEFFS[b])
                    val logMag = ln(1.0 + power * 1200.0)
                    bandPowers[b] = logMag
                    bandAccum[b] += logMag
                    bandSqAccum[b] += logMag * logMag
                    val expVal = expPowerApprox(logMag)
                    bandExp[b] = expVal
                    totalBandExp += expVal
                    totalPower += power
                    weightedFreq += power * MEL_BAND_CENTERS_HZ[b]
                    geomLogSum += ln(power + 1e-9)
                }
                activeBandFrames.add(bandPowers)

                centroidSum += (weightedFreq / totalPower) / 6000.0

                var cumulative = 0.0
                var rolloffIdx = bandCount - 1
                val rolloffTarget = 0.85 * totalBandExp
                for (b in 0 until bandCount) {
                    cumulative += bandExp[b]
                    if (cumulative >= rolloffTarget) {
                        rolloffIdx = b
                        break
                    }
                }
                rolloffSum += MEL_BAND_CENTERS_HZ[rolloffIdx] / 6000.0

                val arithMean = totalPower / bandCount
                val geomMean = kotlin.math.exp(geomLogSum / bandCount)
                flatnessSum += (geomMean / (arithMean + 1e-9)).coerceIn(0.0, 1.0)

                val f0 = estimatePitchHz(frame, SAMPLE_RATE)
                if (f0 in 70f..440f) {
                    pitches.add(f0)
                }
            }

            start += HOP_SIZE
        }

        if (activeFrames < 4) return null

        val features = FloatArray(FEATURE_DIM)
        for (b in MEL_BAND_CENTERS_HZ.indices) {
            features[b] = (bandAccum[b] / activeFrames).toFloat()
        }

        // Mean-normalize spectral shape inside first 16 bands to reduce microphone distance / gain bias
        val spectralMean = (0 until SPECTRAL_BANDS).sumOf { features[it].toDouble() }.toFloat() / SPECTRAL_BANDS
        val spectralStd = sqrt(
            (0 until SPECTRAL_BANDS).sumOf {
                val d = features[it] - spectralMean
                (d * d).toDouble()
            } / SPECTRAL_BANDS.toDouble()
        ).toFloat().coerceAtLeast(1e-4f)
        for (b in 0 until SPECTRAL_BANDS) {
            features[b] = (features[b] - spectralMean) / spectralStd
        }

        val (temporalTrajectory, temporalDeltas) = buildTemporalPhoneticSignature(activeBandFrames)
        val fineTrajectory = buildSlicedPhoneticTrajectory(activeBandFrames, FINE_SLICES)
        val syllablePeakCount = countSyllablePeaks(frameEnergies)

        val medianPitch = if (pitches.isNotEmpty()) {
            val sorted = pitches.sorted()
            sorted[sorted.size / 2]
        } else {
            0f
        }
        val voicedRatio = if (totalFrames > 0) pitches.size.toFloat() / totalFrames else 0f
        val activeRatio = if (totalFrames > 0) activeFrames.toFloat() / totalFrames else 0f
        val zcrMean = (zcrSum / activeFrames).toFloat()
        val centroidMean = (centroidSum / activeFrames).toFloat()
        val rolloffMean = (rolloffSum / activeFrames).toFloat()
        val flatnessMean = (flatnessSum / activeFrames).toFloat()
        val bandSpread = sqrt(
            MEL_BAND_CENTERS_HZ.indices.sumOf { idx ->
                val mean = bandAccum[idx] / activeFrames
                val variance = max(0.0, (bandSqAccum[idx] / activeFrames) - mean * mean)
                variance
            } / MEL_BAND_CENTERS_HZ.size
        ).toFloat()

        // Scale prosodic / spectral summary descriptors cleanly into the voiceprint vector
        features[16] = centroidMean * 2.4f
        features[17] = rolloffMean * 2.0f
        features[18] = flatnessMean * 2.2f
        features[19] = zcrMean * 4.5f
        features[20] = if (medianPitch > 0f) ((medianPitch - 175f) / 140f) else 0f
        features[21] = voicedRatio * 1.8f
        features[22] = activeRatio * 1.5f
        features[23] = bandSpread * 1.4f

        val normalizedFeatures = l2Normalize(features)
        val envelope = buildNormalizedEnvelope(frameEnergies, ENVELOPE_BINS)

        return VoicePrintSample(
            phraseType = phraseType,
            featureVector = normalizedFeatures,
            envelope = envelope,
            estimatedPitchHz = medianPitch,
            durationMs = durationMs,
            rmsLevel = rms,
            temporalTrajectory = temporalTrajectory,
            temporalDeltas = temporalDeltas,
            syllablePeakCount = syllablePeakCount,
            fineTrajectory = fineTrajectory
        )
    }

    fun buildEnrolledProfile(
        myraSamples: List<VoicePrintSample>,
        heyMyraSamples: List<VoicePrintSample>,
        enrolledAtMillis: Long = System.currentTimeMillis()
    ): EnrolledSpeakerProfile {
        val allSamples = myraSamples + heyMyraSamples
        require(allSamples.isNotEmpty()) { "At least one voice sample is required." }

        val dim = allSamples.first().featureVector.size
        val sumVec = FloatArray(dim)
        allSamples.forEach { sample ->
            for (i in 0 until min(dim, sample.featureVector.size)) {
                sumVec[i] += sample.featureVector[i]
            }
        }
        val centroid = l2Normalize(sumVec)

        val myraEnv = averageVectors(myraSamples.map { it.envelope }, ENVELOPE_BINS)
        val heyMyraEnv = averageVectors(heyMyraSamples.map { it.envelope }, ENVELOPE_BINS)

        val validPitches = allSamples.mapNotNull { s ->
            s.estimatedPitchHz.takeIf { it in 70f..440f }
        }.sorted()
        val medianPitch = if (validPitches.isNotEmpty()) validPitches[validPitches.size / 2] else 0f

        val intraSims = allSamples.indices.map { i ->
            val others = allSamples.filterIndexed { idx, _ -> idx != i }
            val looCentroid = if (others.isNotEmpty()) {
                val acc = FloatArray(dim)
                others.forEach { s ->
                    for (k in 0 until min(dim, s.featureVector.size)) {
                        acc[k] += s.featureVector[k]
                    }
                }
                l2Normalize(acc)
            } else {
                centroid
            }
            cosineSimilarity(allSamples[i].featureVector, looCentroid)
        }
        val meanIntra = intraSims.average().toFloat()
        val variance = intraSims.sumOf { ((it - meanIntra) * (it - meanIntra)).toDouble() } / max(1, intraSims.size)
        val stdIntra = sqrt(variance).toFloat()
        val calibrated = (meanIntra - max(0.06f, stdIntra * 2.0f)).coerceIn(0.75f, 0.87f)

        return EnrolledSpeakerProfile(
            version = 2,
            myraSamples = myraSamples,
            heyMyraSamples = heyMyraSamples,
            speakerCentroid = centroid,
            myraEnvelope = myraEnv,
            heyMyraEnvelope = heyMyraEnv,
            medianPitchHz = medianPitch,
            calibratedThreshold = calibrated,
            enrolledAtMillis = enrolledAtMillis
        )
    }

    fun verifyTwoFactor(
        rawSamples: ShortArray,
        profile: EnrolledSpeakerProfile
    ): WakeVerificationResult = verifyCandidate(
        rawSamples = rawSamples,
        profile = profile,
        strictSpeakerVerification = true
    )

    fun verifyCandidate(
        rawSamples: ShortArray,
        profile: EnrolledSpeakerProfile,
        strictSpeakerVerification: Boolean = true
    ): WakeVerificationResult {
        if (!profile.isComplete) {
            return WakeVerificationResult(
                verified = false,
                matchedPhrase = null,
                speakerSimilarity = 0f,
                phraseScore = 0f,
                combinedScore = 0f,
                thresholdUsed = profile.calibratedThreshold,
                reason = "Enrollment incomplete (need 5 'Myra' + 5 'Hey Myra' samples).",
                wakeWordMatched = false,
                speakerVerified = false
            )
        }

        val trimmed = trimSilence(rawSamples)
        val durationMs = (trimmed.size * 1000) / SAMPLE_RATE
        if (durationMs < 250 || durationMs > 2500) {
            return WakeVerificationResult(
                verified = false,
                matchedPhrase = null,
                speakerSimilarity = 0f,
                phraseScore = 0f,
                combinedScore = 0f,
                thresholdUsed = profile.calibratedThreshold,
                reason = "Utterance duration out of wake-phrase window ($durationMs ms).",
                wakeWordMatched = false,
                speakerVerified = false
            )
        }

        val candidate = extractSample(trimmed, WakePhraseType.MYRA)
            ?: return WakeVerificationResult(
                verified = false,
                matchedPhrase = null,
                speakerSimilarity = 0f,
                phraseScore = 0f,
                combinedScore = 0f,
                thresholdUsed = profile.calibratedThreshold,
                reason = "Low speech energy or unvoiced noise.",
                wakeWordMatched = false,
                speakerVerified = false
            )

        // Step 1: Recover exact average spectral flatness (undoing L2-normalization scale cleanly) & reject noise/clutter
        val rawFlatnessMean = recoverFlatnessMean(candidate.featureVector)
        val activeRatioNorm = (candidate.featureVector.getOrElse(22) { 0f } / 1.5f).coerceAtLeast(1e-4f)
        val voicedRatioNorm = candidate.featureVector.getOrElse(21) { 0f } / 1.8f
        val voicedFractionOfActive = voicedRatioNorm / activeRatioNorm
        val hasVocalQuality = rawFlatnessMean < 0.54f &&
            voicedFractionOfActive >= 0.38f &&
            candidate.estimatedPitchHz in 72f..425f

        // Step 2: Independent Wake Word phrase match evaluation
        // Strictly separates phonetic time-trajectory, transition deltas, syllable rhythm & spectral formants
        // from speaker pitch/timbre so non-wake speech by the enrolled owner NEVER passes wakeWordMatched.
        val myraEval = evaluatePhraseCandidate(
            candidate = candidate,
            phraseType = WakePhraseType.MYRA,
            enrolledSamples = profile.myraSamples,
            enrolledEnvelope = profile.myraEnvelope,
            minFallbackDurMs = 280f
        )
        val heyEval = evaluatePhraseCandidate(
            candidate = candidate,
            phraseType = WakePhraseType.HEY_MYRA,
            enrolledSamples = profile.heyMyraSamples,
            enrolledEnvelope = profile.heyMyraEnvelope,
            minFallbackDurMs = 450f
        )

        val (bestPhrase, bestPhraseScore, bestPhraseCadenceOk) = if (heyEval.score > myraEval.score) {
            Triple(WakePhraseType.HEY_MYRA, heyEval.score, heyEval.cadenceAndPhoneticsOk)
        } else {
            Triple(WakePhraseType.MYRA, myraEval.score, myraEval.cadenceAndPhoneticsOk)
        }

        val phraseThreshold = if (bestPhrase == WakePhraseType.MYRA) 0.77f else 0.79f
        val wakeWordMatched = hasVocalQuality && bestPhraseCadenceOk && bestPhraseScore >= phraseThreshold

        // Step 3: Independent Speaker Voiceprint verification (runs even for diagnostic logging,
        // but activation strictly requires BOTH wakeWordMatched && speakerVerified)
        val matchedPhraseSamples = if (bestPhrase == WakePhraseType.MYRA) {
            profile.myraSamples
        } else {
            profile.heyMyraSamples
        }
        val phraseCentroid = averageVectors(
            matchedPhraseSamples.map { it.featureVector },
            profile.speakerCentroid.size
        )
        val centroidSim = cosineSimilarity(candidate.featureVector, profile.speakerCentroid)
        val phraseCentroidSim = cosineSimilarity(candidate.featureVector, phraseCentroid)
        val effectiveCentroidSim = max(centroidSim, phraseCentroidSim)
        val maxSampleSim = (profile.myraSamples + profile.heyMyraSamples)
            .maxOfOrNull { cosineSimilarity(candidate.featureVector, it.featureVector) }
            ?: effectiveCentroidSim
        val rawSpeakerSim = (effectiveCentroidSim * 0.65f + maxSampleSim * 0.35f)

        val pitchPenalty = if (profile.medianPitchHz > 0f && candidate.estimatedPitchHz > 0f) {
            val ratio = candidate.estimatedPitchHz / profile.medianPitchHz
            if (ratio > 1.45f || ratio < 0.69f) {
                ((abs(ratio - 1f) - 0.45f) * 0.20f).coerceIn(0f, 0.24f)
            } else {
                0f
            }
        } else {
            0f
        }
        val speakerSimilarity = (rawSpeakerSim - pitchPenalty).coerceIn(0f, 1f)

        val speakerThreshold = if (strictSpeakerVerification) {
            profile.calibratedThreshold.coerceAtLeast(0.76f)
        } else {
            (profile.calibratedThreshold - 0.03f).coerceAtLeast(0.72f)
        }
        val speakerVerified = hasVocalQuality &&
            effectiveCentroidSim >= 0.73f &&
            speakerSimilarity >= speakerThreshold

        // Mandatory Two-Factor Gate: Wake Word AND Speaker must BOTH pass independently
        val verified = wakeWordMatched && speakerVerified
        val combinedScore = (speakerSimilarity * 0.65f + bestPhraseScore * 0.35f)

        val reason = when {
            verified -> "Two-factor verified: ${bestPhrase.displayPhrase} (${(speakerSimilarity * 100).toInt()}% speaker match)"
            !hasVocalQuality -> "Rejected uncertain or non-speech background sound."
            !wakeWordMatched && speakerVerified -> "Speaker voice matched without valid 'Myra' / 'Hey Myra' wake phrase."
            !wakeWordMatched -> "Wake word 'Myra' / 'Hey Myra' did not match (${(bestPhraseScore * 100).toInt()}%)."
            else -> "Wake word matched, but speaker verification rejected (${(speakerSimilarity * 100).toInt()}% < ${(speakerThreshold * 100).toInt()}%)."
        }

        return WakeVerificationResult(
            verified = verified,
            matchedPhrase = if (wakeWordMatched) bestPhrase else null,
            speakerSimilarity = speakerSimilarity,
            phraseScore = bestPhraseScore,
            combinedScore = combinedScore,
            thresholdUsed = speakerThreshold,
            reason = reason,
            wakeWordMatched = wakeWordMatched,
            speakerVerified = speakerVerified
        )
    }

    /**
     * Evaluates either standalone wake phrases ("Myra" / "Hey Myra") or continuous commands
     * where the user speaks without pausing right after the wake word (e.g., "Hey Myra turn on flashlight").
     */
    fun verifyCandidateWithPrefixFallback(
        rawSamples: ShortArray,
        profile: EnrolledSpeakerProfile,
        strictSpeakerVerification: Boolean = true
    ): WakeVerificationResult {
        val fullResult = verifyCandidate(
            rawSamples = rawSamples,
            profile = profile,
            strictSpeakerVerification = strictSpeakerVerification
        )
        if (fullResult.verified || !profile.isComplete) return fullResult

        val trimmed = trimSilence(rawSamples)
        val durationMs = (trimmed.size * 1000) / SAMPLE_RATE
        if (durationMs < 720 || durationMs > 3400) return fullResult

        val prefixWindowsMs = intArrayOf(500, 680, 860, 1060)
        var bestPrefixResult: WakeVerificationResult? = null
        for (windowMs in prefixWindowsMs) {
            if (windowMs >= durationMs - 140) break
            val prefixSamples = ((windowMs * SAMPLE_RATE) / 1000).coerceAtMost(trimmed.size)
            if (prefixSamples < (SAMPLE_RATE * 240) / 1000) continue
            val prefix = trimmed.copyOfRange(0, prefixSamples)
            val eval = verifyCandidate(
                rawSamples = prefix,
                profile = profile,
                strictSpeakerVerification = strictSpeakerVerification
            )
            if (eval.verified && eval.phraseScore >= 0.78f) {
                if (bestPrefixResult == null || eval.combinedScore > bestPrefixResult.combinedScore) {
                    bestPrefixResult = eval
                }
            }
        }
        return bestPrefixResult?.takeIf { it.verified } ?: fullResult
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var magA = 0.0
        var magB = 0.0
        for (i in a.indices) {
            val av = a[i].toDouble()
            val bv = b[i].toDouble()
            dot += av * bv
            magA += av * av
            magB += bv * bv
        }
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom > 1e-8) (dot / denom).toFloat().coerceIn(-1f, 1f) else 0f
    }

    fun trimSilence(samples: ShortArray): ShortArray {
        if (samples.isEmpty()) return samples
        val chunkSize = 160 // 10ms
        val chunkCount = (samples.size + chunkSize - 1) / chunkSize
        if (chunkCount <= 0) return samples
        val rmsChunks = FloatArray(chunkCount)
        var peakRms = 0f
        var i = 0
        var chunkIdx = 0
        while (i < samples.size) {
            val end = min(samples.size, i + chunkSize)
            var sum = 0.0
            for (j in i until end) {
                val norm = samples[j] / 32768.0
                sum += norm * norm
            }
            val chunkRms = sqrt(sum / (end - i)).toFloat()
            rmsChunks[chunkIdx++] = chunkRms
            if (chunkRms > peakRms) peakRms = chunkRms
            i += chunkSize
        }

        val threshold = max(0.007f, peakRms * 0.09f)

        var firstSpeechChunk = -1
        for (c in 0 until chunkIdx) {
            if (rmsChunks[c] >= threshold) {
                firstSpeechChunk = c
                break
            }
        }
        var lastSpeechChunk = -1
        for (c in chunkIdx - 1 downTo 0) {
            if (rmsChunks[c] >= threshold) {
                lastSpeechChunk = c
                break
            }
        }
        if (firstSpeechChunk == -1 || lastSpeechChunk < firstSpeechChunk) {
            return ShortArray(0)
        }

        val padChunks = 3 // 30ms padding preserves soft /m/ onset without inflating short 1-syllable noises
        val startIdx = max(0, (firstSpeechChunk - padChunks) * chunkSize)
        val endIdx = min(samples.size, (lastSpeechChunk + 1 + padChunks) * chunkSize)
        return samples.copyOfRange(startIdx, endIdx)
    }

    fun computeRmsNormalized(samples: ShortArray): Float {
        if (samples.isEmpty()) return 0f
        var sum = 0.0
        for (s in samples) {
            val v = s / 32768.0
            sum += v * v
        }
        return sqrt(sum / samples.size).toFloat().coerceIn(0f, 1f)
    }

    private fun goertzelPowerWithCoeff(frame: FloatArray, coeff: Double): Double {
        var q0: Double
        var q1 = 0.0
        var q2 = 0.0
        for (x in frame) {
            q0 = coeff * q1 - q2 + x
            q2 = q1
            q1 = q0
        }
        return max(0.0, q1 * q1 + q2 * q2 - coeff * q1 * q2)
    }

    private fun estimatePitchHz(frame: FloatArray, sampleRate: Int): Float {
        val minLag = sampleRate / 420 // ~38
        val maxLag = min(frame.size / 2, sampleRate / 70) // ~200
        if (maxLag <= minLag) return 0f

        var zeroLagEnergy = 0f
        for (i in frame.indices) {
            zeroLagEnergy += frame[i] * frame[i]
        }
        if (zeroLagEnergy < 1e-6f) return 0f

        // Coarse-to-fine normalized autocorrelation: ~6x fewer multiply-adds with identical lag resolution
        var bestCoarseLag = -1
        var bestCoarseCorr = 0f
        var lag = minLag
        while (lag <= maxLag) {
            var corr = 0f
            var energy1 = 0f
            var energy2 = 0f
            val limit = frame.size - lag
            var i = 0
            while (i < limit) {
                val a = frame[i]
                val b = frame[i + lag]
                corr += a * b
                energy1 += a * a
                energy2 += b * b
                i += 2
            }
            val norm = sqrt(energy1 * energy2)
            val normCorr = if (norm > 1e-8f) corr / norm else 0f
            if (normCorr > bestCoarseCorr) {
                bestCoarseCorr = normCorr
                bestCoarseLag = lag
            }
            lag += 3
        }
        if (bestCoarseLag < 0 || bestCoarseCorr < 0.30f) return 0f

        val fineStart = max(minLag, bestCoarseLag - 2)
        val fineEnd = min(maxLag, bestCoarseLag + 2)
        var bestLag = -1
        var bestCorr = 0.0
        for (fineLag in fineStart..fineEnd) {
            var corr = 0.0
            var energy1 = 0.0
            var energy2 = 0.0
            val limit = frame.size - fineLag
            for (i in 0 until limit) {
                val a = frame[i].toDouble()
                val b = frame[i + fineLag].toDouble()
                corr += a * b
                energy1 += a * a
                energy2 += b * b
            }
            val norm = sqrt(energy1 * energy2)
            val normCorr = if (norm > 1e-8) corr / norm else 0.0
            if (normCorr > bestCorr) {
                bestCorr = normCorr
                bestLag = fineLag
            }
        }

        return if (bestLag > 0 && bestCorr >= 0.42) {
            (sampleRate.toFloat() / bestLag)
        } else {
            0f
        }
    }

    private fun buildNormalizedEnvelope(frameEnergies: List<Float>, bins: Int): FloatArray {
        val out = FloatArray(bins)
        if (frameEnergies.isEmpty()) return out
        for (b in 0 until bins) {
            val startIdx = (b * frameEnergies.size) / bins
            val endIdx = max(startIdx + 1, ((b + 1) * frameEnergies.size) / bins)
            var sum = 0f
            for (idx in startIdx until min(frameEnergies.size, endIdx)) {
                sum += frameEnergies[idx]
            }
            out[b] = sum / max(1, min(frameEnergies.size, endIdx) - startIdx)
        }
        return l2Normalize(out)
    }

    private data class PhraseMatchEvaluation(
        val score: Float,
        val cadenceAndPhoneticsOk: Boolean
    )

    private fun evaluatePhraseCandidate(
        candidate: VoicePrintSample,
        phraseType: WakePhraseType,
        enrolledSamples: List<VoicePrintSample>,
        enrolledEnvelope: FloatArray,
        minFallbackDurMs: Float
    ): PhraseMatchEvaluation {
        if (enrolledSamples.isEmpty()) return PhraseMatchEvaluation(0f, false)

        val isShortMyra = phraseType == WakePhraseType.MYRA
        val candSpectral = spectralSubVector(candidate.featureVector)
        val enrolledSpectrals = enrolledSamples.map { spectralSubVector(it.featureVector) }
        val centroidSpectral = averageVectors(enrolledSpectrals, SPECTRAL_BANDS)
        val maxSampleSpectral = enrolledSpectrals.maxOfOrNull { cosineSimilarity(candSpectral, it) } ?: 0f
        val centroidSpectralSim = cosineSimilarity(candSpectral, centroidSpectral)
        val spectralSim = (maxSampleSpectral * 0.50f + centroidSpectralSim * 0.50f).coerceIn(0f, 1f)

        val trajSamples = enrolledSamples.filter { it.temporalTrajectory.size == TRAJECTORY_DIM }
        val hasTemporalTraj = candidate.temporalTrajectory.size == TRAJECTORY_DIM && trajSamples.isNotEmpty()

        val trajSim: Float
        val minQuarterOk: Boolean
        if (hasTemporalTraj) {
            val meanTrajectory = averageSlicedTrajectory(trajSamples.map { it.temporalTrajectory }, TEMPORAL_QUARTERS)
            val sampleScores = trajSamples.map { sample ->
                slicedTrajectorySimilarity(candidate.temporalTrajectory, sample.temporalTrajectory, TEMPORAL_QUARTERS)
            }
            val bestSampleTraj = sampleScores.maxByOrNull { it.meanSim }
            val centroidTraj = slicedTrajectorySimilarity(candidate.temporalTrajectory, meanTrajectory, TEMPORAL_QUARTERS)
            trajSim = (((bestSampleTraj?.meanSim ?: 0f) * 0.45f) + (centroidTraj.meanSim * 0.55f)).coerceIn(0f, 1f)
            val bestMinQuarter = max(bestSampleTraj?.minSliceSim ?: 0f, centroidTraj.minSliceSim)
            minQuarterOk = bestMinQuarter >= if (isShortMyra) 0.54f else 0.58f
        } else {
            trajSim = spectralSim
            minQuarterOk = spectralSim >= if (isShortMyra) 0.77f else 0.79f
        }

        val fineSamples = enrolledSamples.filter { it.fineTrajectory.size == FINE_TRAJECTORY_DIM }
        val hasFineTraj = candidate.fineTrajectory.size == FINE_TRAJECTORY_DIM &&
            fineSamples.size >= (enrolledSamples.size + 1) / 2
        val fineTrajOk = if (hasFineTraj) {
            val meanFine = averageSlicedTrajectory(fineSamples.map { it.fineTrajectory }, FINE_SLICES)
            val centroidFine = slicedTrajectorySimilarity(candidate.fineTrajectory, meanFine, FINE_SLICES)
            val bestSampleFine = fineSamples
                .map { slicedTrajectorySimilarity(candidate.fineTrajectory, it.fineTrajectory, FINE_SLICES) }
                .maxByOrNull { it.meanSim }
            val combinedFineMean = (((bestSampleFine?.meanSim ?: 0f) * 0.45f) + (centroidFine.meanSim * 0.55f))
                .coerceIn(0f, 1f)
            val bestMinFine = max(bestSampleFine?.minSliceSim ?: 0f, centroidFine.minSliceSim)
            combinedFineMean >= (if (isShortMyra) 0.74f else 0.76f) && bestMinFine >= 0.40f
        } else {
            true
        }

        val dynamicDeltaSamples = enrolledSamples.filter {
            it.temporalDeltas.size == DELTA_DIM && vectorMagnitude(it.temporalDeltas) >= 0.25f
        }
        val usesDeltaCheck = candidate.temporalDeltas.size == DELTA_DIM &&
            dynamicDeltaSamples.size >= (enrolledSamples.size + 1) / 2
        val deltaSim: Float
        val deltaOk: Boolean
        if (usesDeltaCheck) {
            val centroidDelta = averageVectors(dynamicDeltaSamples.map { it.temporalDeltas }, DELTA_DIM)
            val maxSampleDelta = dynamicDeltaSamples.maxOfOrNull {
                cosineSimilarity(candidate.temporalDeltas, it.temporalDeltas)
            } ?: 0f
            val centroidDeltaSim = cosineSimilarity(candidate.temporalDeltas, centroidDelta)
            deltaSim = (maxSampleDelta * 0.45f + centroidDeltaSim * 0.55f).coerceIn(0f, 1f)
            deltaOk = deltaSim >= if (isShortMyra) 0.46f else 0.50f
        } else {
            deltaSim = trajSim
            deltaOk = true
        }

        val envCosine = cosineSimilarity(candidate.envelope, enrolledEnvelope).coerceIn(0f, 1f)
        val envPearson = pearsonSimilarity(candidate.envelope, enrolledEnvelope).coerceIn(0f, 1f)
        val envOk = if (isShortMyra) {
            envCosine >= 0.80f && envPearson >= 0.48f
        } else {
            envCosine >= 0.82f && envPearson >= 0.52f
        }

        val avgDur = enrolledSamples.map { it.durationMs }.average().toFloat().coerceAtLeast(minFallbackDurMs)
        val durDiffRatio = abs(candidate.durationMs - avgDur) / avgDur
        val durScore = 1f - (durDiffRatio / if (isShortMyra) 0.75f else 0.72f).coerceIn(0f, 1f)
        val durOk = durScore >= 0.45f

        val enrolledPeaksList = enrolledSamples.mapNotNull { s -> s.syllablePeakCount.takeIf { it > 0 } }.sorted()
        val syllablePeakOk = if (candidate.syllablePeakCount <= 0) {
            false
        } else if (enrolledPeaksList.isNotEmpty()) {
            val medianPeaks = enrolledPeaksList[enrolledPeaksList.size / 2]
            if (isShortMyra) {
                candidate.syllablePeakCount in 1..3 &&
                    (abs(candidate.syllablePeakCount - medianPeaks) <= 1 || (medianPeaks == 2 && candidate.syllablePeakCount == 1))
            } else {
                abs(candidate.syllablePeakCount - medianPeaks) <= 1
            }
        } else {
            candidate.syllablePeakCount in 1..4
        }

        val score = if (usesDeltaCheck) {
            trajSim * 0.40f + envPearson * 0.24f + envCosine * 0.12f + durScore * 0.12f + deltaSim * 0.12f
        } else {
            trajSim * 0.45f + envPearson * 0.27f + envCosine * 0.13f + durScore * 0.15f
        }
        val cadenceAndPhoneticsOk = spectralSim >= (if (isShortMyra) 0.77f else 0.79f) &&
            trajSim >= (if (isShortMyra) 0.76f else 0.78f) &&
            minQuarterOk &&
            fineTrajOk &&
            deltaOk &&
            envOk &&
            durOk &&
            syllablePeakOk

        return PhraseMatchEvaluation(
            score = score.coerceIn(0f, 1f),
            cadenceAndPhoneticsOk = cadenceAndPhoneticsOk
        )
    }

    private data class SliceSimilarity(
        val meanSim: Float,
        val minSliceSim: Float
    )

    private fun slicedTrajectorySimilarity(a: FloatArray, b: FloatArray, sliceCount: Int): SliceSimilarity {
        val expectedDim = sliceCount * SPECTRAL_BANDS
        if (a.size != expectedDim || b.size != expectedDim) {
            return SliceSimilarity(0f, 0f)
        }
        var sum = 0f
        var minS = 1f
        for (q in 0 until sliceCount) {
            val offset = q * SPECTRAL_BANDS
            var dot = 0.0
            var magA = 0.0
            var magB = 0.0
            for (k in 0 until SPECTRAL_BANDS) {
                val av = a[offset + k].toDouble()
                val bv = b[offset + k].toDouble()
                dot += av * bv
                magA += av * av
                magB += bv * bv
            }
            val denom = sqrt(magA) * sqrt(magB)
            val qSim = if (denom > 1e-8) (dot / denom).toFloat().coerceIn(-1f, 1f) else 0f
            sum += qSim
            if (qSim < minS) minS = qSim
        }
        return SliceSimilarity(
            meanSim = sum / sliceCount,
            minSliceSim = minS
        )
    }

    private fun averageSlicedTrajectory(trajectories: List<FloatArray>, sliceCount: Int): FloatArray {
        val expectedDim = sliceCount * SPECTRAL_BANDS
        val out = FloatArray(expectedDim)
        if (trajectories.isEmpty()) return out
        for (q in 0 until sliceCount) {
            val offset = q * SPECTRAL_BANDS
            val qSum = FloatArray(SPECTRAL_BANDS)
            trajectories.forEach { t ->
                if (t.size == expectedDim) {
                    for (k in 0 until SPECTRAL_BANDS) {
                        qSum[k] += t[offset + k]
                    }
                }
            }
            val qNorm = l2Normalize(qSum)
            for (k in 0 until SPECTRAL_BANDS) {
                out[offset + k] = qNorm[k]
            }
        }
        return out
    }

    private fun buildSlicedPhoneticTrajectory(
        activeBandFrames: List<DoubleArray>,
        sliceCount: Int
    ): FloatArray {
        val out = FloatArray(sliceCount * SPECTRAL_BANDS)
        if (activeBandFrames.isEmpty()) return out
        for (s in 0 until sliceCount) {
            val sStart = (s * activeBandFrames.size) / sliceCount
            val sEnd = max(sStart + 1, ((s + 1) * activeBandFrames.size) / sliceCount)
                .coerceAtMost(activeBandFrames.size)
            val count = max(1, sEnd - sStart)
            val raw = FloatArray(SPECTRAL_BANDS)
            for (idx in sStart until sEnd) {
                val frameBands = activeBandFrames[idx]
                for (b in 0 until SPECTRAL_BANDS) {
                    raw[b] += frameBands[b].toFloat()
                }
            }
            for (b in 0 until SPECTRAL_BANDS) {
                raw[b] /= count.toFloat()
            }
            val mean = raw.sum() / SPECTRAL_BANDS
            val std = sqrt(
                raw.sumOf {
                    val d = it - mean
                    (d * d).toDouble()
                } / SPECTRAL_BANDS.toDouble()
            ).toFloat().coerceAtLeast(1e-4f)
            val centered = FloatArray(SPECTRAL_BANDS) { b -> (raw[b] - mean) / std }
            val normalizedSlice = l2Normalize(centered)
            for (b in 0 until SPECTRAL_BANDS) {
                out[s * SPECTRAL_BANDS + b] = normalizedSlice[b]
            }
        }
        return out
    }

    fun recoverFlatnessMean(featureVector: FloatArray): Float {
        if (featureVector.size <= 18) return 1f
        var spectralSq = 0.0
        for (b in 0 until min(SPECTRAL_BANDS, featureVector.size)) {
            val v = featureVector[b].toDouble()
            spectralSq += v * v
        }
        val inv = if (spectralSq > 1e-8) sqrt(spectralSq / SPECTRAL_BANDS.toDouble()).toFloat() else return 1f
        return ((featureVector[18] / inv) / 2.2f).coerceIn(0f, 1f)
    }

    private fun buildTemporalPhoneticSignature(
        activeBandFrames: List<DoubleArray>
    ): Pair<FloatArray, FloatArray> {
        val trajectory = buildSlicedPhoneticTrajectory(activeBandFrames, TEMPORAL_QUARTERS)
        val deltas = FloatArray(DELTA_DIM)
        if (activeBandFrames.isEmpty()) return trajectory to deltas

        val rawDeltas = FloatArray(DELTA_DIM)
        for (d in 0 until (TEMPORAL_QUARTERS - 1)) {
            val nextOff = (d + 1) * SPECTRAL_BANDS
            val curOff = d * SPECTRAL_BANDS
            for (b in 0 until SPECTRAL_BANDS) {
                rawDeltas[d * SPECTRAL_BANDS + b] = trajectory[nextOff + b] - trajectory[curOff + b]
            }
        }
        val deltaNorm = vectorMagnitude(rawDeltas)
        if (deltaNorm >= 0.14f) {
            val normalizedDeltas = l2Normalize(rawDeltas)
            for (i in normalizedDeltas.indices) {
                deltas[i] = normalizedDeltas[i]
            }
        }
        return trajectory to deltas
    }

    private fun countSyllablePeaks(frameEnergies: List<Float>): Int {
        if (frameEnergies.size < 5) return 0
        val smoothed = FloatArray(frameEnergies.size) { i ->
            val prev = frameEnergies[max(0, i - 1)]
            val cur = frameEnergies[i]
            val next = frameEnergies[min(frameEnergies.lastIndex, i + 1)]
            (prev + cur + next) / 3f
        }
        val maxE = smoothed.maxOrNull() ?: return 0
        if (maxE <= 1e-4f) return 0

        val peakMinHeight = maxE * 0.34f
        val minProminence = maxE * 0.08f
        val minDistanceFrames = 6 // 60ms

        var peaks = 0
        var lastPeakIdx = -minDistanceFrames
        for (i in 1 until smoothed.lastIndex) {
            val cur = smoothed[i]
            if (cur >= smoothed[i - 1] && cur > smoothed[i + 1] && cur >= peakMinHeight) {
                if (i - lastPeakIdx >= minDistanceFrames) {
                    val leftMin = if (lastPeakIdx >= 0) {
                        (lastPeakIdx..i).minOf { smoothed[it] }
                    } else {
                        (0..i).minOf { smoothed[it] }
                    }
                    if (cur - leftMin >= minProminence) {
                        peaks += 1
                        lastPeakIdx = i
                    }
                }
            }
        }
        return peaks
    }

    private fun spectralSubVector(features: FloatArray): FloatArray {
        val out = FloatArray(SPECTRAL_BANDS)
        for (i in 0 until min(SPECTRAL_BANDS, features.size)) {
            out[i] = features[i]
        }
        return out
    }

    fun pearsonSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        val meanA = a.sum() / a.size.toFloat()
        val meanB = b.sum() / b.size.toFloat()
        var dot = 0.0
        var magA = 0.0
        var magB = 0.0
        for (i in a.indices) {
            val da = (a[i] - meanA).toDouble()
            val db = (b[i] - meanB).toDouble()
            dot += da * db
            magA += da * da
            magB += db * db
        }
        val denom = sqrt(magA) * sqrt(magB)
        return if (denom > 1e-8) (dot / denom).toFloat().coerceIn(-1f, 1f) else 0f
    }

    private fun vectorMagnitude(vec: FloatArray): Float {
        var normSq = 0.0
        for (v in vec) normSq += v * v
        return sqrt(normSq).toFloat()
    }

    private fun averageVectors(vectors: List<FloatArray>, dim: Int): FloatArray {
        if (vectors.isEmpty()) return FloatArray(dim)
        val sum = FloatArray(dim)
        vectors.forEach { v ->
            for (i in 0 until min(dim, v.size)) {
                sum[i] += v[i]
            }
        }
        return l2Normalize(sum)
    }

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var normSq = 0.0
        for (v in vec) normSq += v * v
        val inv = if (normSq > 1e-12) (1.0 / sqrt(normSq)).toFloat() else 0f
        return FloatArray(vec.size) { i -> vec[i] * inv }
    }

    private fun expPowerApprox(logMag: Double): Double =
        max(0.0, kotlin.math.expm1(logMag))
}

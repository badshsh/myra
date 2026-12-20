/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.wakeword

import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class VadAssessment(
    val rms: Float,
    val zeroCrossingRate: Float,
    val crestFactor: Float,
    val snrRatio: Float,
    val isLikelySpeech: Boolean
)

class HardwareAudioEffectsHandle(
    private val noiseSuppressor: NoiseSuppressor?,
    private val echoCanceler: AcousticEchoCanceler?,
    private val gainControl: AutomaticGainControl?
) {
    val hasNoiseSuppressor: Boolean get() = noiseSuppressor != null
    val hasEchoCanceler: Boolean get() = echoCanceler != null
    val hasGainControl: Boolean get() = gainControl != null

    fun release() {
        runCatching { noiseSuppressor?.release() }
        runCatching { echoCanceler?.release() }
        runCatching { gainControl?.release() }
    }
}

/**
 * Real-time DSP & hardware acoustic front-end for wake-word capture and multi-speaker recognition:
 * - Attaches Android NoiseSuppressor, AcousticEchoCanceler & AutomaticGainControl when available.
 * - Evaluates Speech Voice Activity Detection (VAD) using RMS, SNR, ZCR speech band & crest factor
 *   so background fan/street hum or brief mechanical clicks do not drain battery or trigger false wakes.
 * - Applies DC removal, 0.95 pre-emphasis, and soft spectral noise-gate attenuation.
 */
object AudioFrontEndProcessor {

    private const val PRE_EMPHASIS_ALPHA = 0.95f

    fun attachHardwareEffects(
        audioSessionId: Int,
        enableAgc: Boolean = false
    ): HardwareAudioEffectsHandle {
        val ns = runCatching {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(audioSessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()

        val aec = runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(audioSessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()

        // Hardware AGC boosts silent room noise by +20..35dB in always-on standby, causing false wakes;
        // leave disabled on wake monitoring unless explicitly requested.
        val agc = if (enableAgc) {
            runCatching {
                if (AutomaticGainControl.isAvailable()) {
                    AutomaticGainControl.create(audioSessionId)?.apply { enabled = true }
                } else null
            }.getOrNull()
        } else {
            null
        }

        return HardwareAudioEffectsHandle(
            noiseSuppressor = ns,
            echoCanceler = aec,
            gainControl = agc
        )
    }

    fun evaluateVad(
        chunk: ShortArray,
        count: Int = chunk.size,
        noiseFloorRms: Float = 0.012f
    ): VadAssessment {
        val n = min(count, chunk.size)
        if (n <= 1) {
            return VadAssessment(0f, 0f, 0f, 0f, isLikelySpeech = false)
        }

        var sumSq = 0.0
        var peakAbs = 0f
        var zeroCrossings = 0
        var prevPositive = chunk[0] >= 0

        for (i in 0 until n) {
            val sampleNorm = chunk[i] / 32768.0f
            val absVal = abs(sampleNorm)
            if (absVal > peakAbs) peakAbs = absVal
            sumSq += (sampleNorm * sampleNorm)
            val positive = chunk[i] >= 0
            if (i > 0 && positive != prevPositive) {
                zeroCrossings += 1
            }
            prevPositive = positive
        }

        val rms = sqrt(sumSq / n).toFloat()
        val zcr = zeroCrossings.toFloat() / n.toFloat()
        val crestFactor = if (rms > 1e-5f) (peakAbs / rms).coerceIn(1f, 20f) else 0f
        val safeNoiseFloor = noiseFloorRms.coerceAtLeast(0.005f)
        val snrRatio = rms / safeNoiseFloor

        // Ensure energy is sustained across the frame (rejects sharp claps/clicks/knocks surrounded by silence)
        val subWindowCount = 4
        var activeSubWindows = 0
        if (n >= 64) {
            val subLen = n / subWindowCount
            val subThreshold = max(0.008f, rms * 0.28f)
            for (w in 0 until subWindowCount) {
                val wStart = w * subLen
                val wEnd = if (w == subWindowCount - 1) n else (wStart + subLen)
                var wSum = 0.0
                for (i in wStart until wEnd) {
                    val v = chunk[i] / 32768.0f
                    wSum += v * v
                }
                val wRms = sqrt(wSum / max(1, wEnd - wStart)).toFloat()
                if (wRms >= subThreshold) activeSubWindows += 1
            }
        } else {
            activeSubWindows = subWindowCount
        }

        // Human voiced speech sits reliably inside ZCR ~ 0.014..0.28, crest 1.38..6.8, sustained across frame, and strong SNR
        val speechRmsOk = rms >= max(0.020f, safeNoiseFloor * 2.65f)
        val zcrInSpeechBand = zcr in 0.014f..0.28f
        val crestOk = crestFactor in 1.38f..6.8f
        val sustainedOk = activeSubWindows >= 3
        val isLikelySpeech = speechRmsOk && (snrRatio >= 2.60f) && zcrInSpeechBand && crestOk && sustainedOk

        return VadAssessment(
            rms = rms,
            zeroCrossingRate = zcr,
            crestFactor = crestFactor,
            snrRatio = snrRatio,
            isLikelySpeech = isLikelySpeech
        )
    }

    fun applyPreEmphasisAndDenoise(
        samples: ShortArray,
        noiseFloorRms: Float = 0.010f
    ): ShortArray {
        if (samples.size < 4) return samples
        // Step 1: DC offset estimation & removal
        var mean = 0.0
        for (s in samples) {
            mean += s
        }
        val dc = (mean / samples.size).toFloat()

        // Step 2: Estimate local noise gate threshold in normalized units
        val gateThreshold = max(0.004f, noiseFloorRms * 1.25f).coerceAtMost(0.030f)
        val out = ShortArray(samples.size)

        var prev = ((samples[0] - dc) / 32768f)
        for (i in samples.indices) {
            val cur = ((samples[i] - dc) / 32768f)
            // Soft adaptive noise gate attenuates stationary background hum while keeping soft /m/ & /h/ onsets intact
            val absCur = abs(cur)
            val gain = if (absCur < gateThreshold) {
                (absCur / gateThreshold).coerceIn(0.18f, 1.0f)
            } else {
                1.0f
            }
            // Gentle one-pole DC/rumble stabilization without distorting vocal formant balance
            val smoothed = cur - (0.04f * PRE_EMPHASIS_ALPHA) * prev
            prev = cur
            out[i] = ((smoothed * gain).coerceIn(-0.99f, 0.99f) * 32767f).roundToInt().toShort()
        }
        return out
    }

    fun computeWaveBars(
        chunk: ShortArray,
        count: Int = chunk.size,
        barCount: Int = 16
    ): List<Float> {
        val n = min(count, chunk.size)
        if (n <= 0 || barCount <= 0) return List(barCount.coerceAtLeast(1)) { 0f }
        val bars = ArrayList<Float>(barCount)
        for (b in 0 until barCount) {
            val start = (b * n) / barCount
            val end = max(start + 1, ((b + 1) * n) / barCount).coerceAtMost(n)
            var sumSq = 0.0
            for (i in start until end) {
                val norm = chunk[i] / 32768.0
                sumSq += norm * norm
            }
            val rms = sqrt(sumSq / max(1, end - start)).toFloat()
            bars += (rms * 5.2f).coerceIn(0.06f, 1f)
        }
        return bars
    }
}

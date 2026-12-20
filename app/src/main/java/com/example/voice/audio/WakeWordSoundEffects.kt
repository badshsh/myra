/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.voice.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

enum class WakeSoundCue {
    CONNECTED,
    DISCONNECTED
}

/**
 * Generates crisp, low-latency synthesized chimes for MYRA wake-word connection
 * and disconnection events using AudioTrack MODE_STATIC so no external audio assets
 * or network calls are required.
 */
object WakeWordSoundEffects {

    private const val TAG = "WakeWordSoundEffects"
    const val SAMPLE_RATE = 24_000
    private const val MIN_DEDUPE_WINDOW_MS = 320L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastConnectMs = AtomicLong(0L)
    private val lastDisconnectMs = AtomicLong(0L)
    private val lastEchoUntilMs = AtomicLong(0L)

    fun isEchoTailActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs < lastEchoUntilMs.get()

    fun markEchoWindow(durationMs: Long = 950L) {
        val target = System.currentTimeMillis() + durationMs.coerceAtLeast(0L)
        while (true) {
            val prev = lastEchoUntilMs.get()
            if (target <= prev) break
            if (lastEchoUntilMs.compareAndSet(prev, target)) break
        }
    }

    fun buildConnectChimePcm16(outputVolume: Float = 1.0f): ShortArray {
        val gain = (0.38f * outputVolume.coerceIn(0.15f, 1.5f)).coerceAtMost(0.65f)
        return synthesizeTwoNoteChime(
            firstFreqHz = 659.25f, // E5
            firstDurationMs = 90,
            secondFreqHz = 880.00f, // A5 (ascending warm fifth/fourth interval)
            secondDurationMs = 140,
            gain = gain
        )
    }

    fun buildDisconnectChimePcm16(outputVolume: Float = 1.0f): ShortArray {
        val gain = (0.34f * outputVolume.coerceIn(0.15f, 1.5f)).coerceAtMost(0.60f)
        return synthesizeTwoNoteChime(
            firstFreqHz = 783.99f, // G5
            firstDurationMs = 85,
            secondFreqHz = 523.25f, // C5 (gentle descending cadence)
            secondDurationMs = 150,
            gain = gain
        )
    }

    fun playConnectChimeAsync(
        context: Context,
        outputVolume: Float = 1.0f,
        enabled: Boolean = true
    ) {
        if (!enabled) return
        if (!claimCueSlot(WakeSoundCue.CONNECTED)) return
        markEchoWindow(1050L)
        val appContext = context.applicationContext
        scope.launch {
            playPcm16AndAwaitInternal(appContext, buildConnectChimePcm16(outputVolume))
        }
    }

    fun playDisconnectChimeAsync(
        context: Context,
        outputVolume: Float = 1.0f,
        enabled: Boolean = true
    ) {
        if (!enabled) return
        if (!claimCueSlot(WakeSoundCue.DISCONNECTED)) return
        markEchoWindow(1050L)
        val appContext = context.applicationContext
        scope.launch {
            playPcm16AndAwaitInternal(appContext, buildDisconnectChimePcm16(outputVolume))
        }
    }

    suspend fun playConnectChimeAndAwait(
        context: Context,
        outputVolume: Float = 1.0f,
        enabled: Boolean = true
    ) {
        if (!enabled) return
        if (!claimCueSlot(WakeSoundCue.CONNECTED)) return
        markEchoWindow(1050L)
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            playPcm16AndAwaitInternal(appContext, buildConnectChimePcm16(outputVolume))
        }
    }

    private fun claimCueSlot(cue: WakeSoundCue): Boolean {
        val now = System.currentTimeMillis()
        val stamp = when (cue) {
            WakeSoundCue.CONNECTED -> lastConnectMs
            WakeSoundCue.DISCONNECTED -> lastDisconnectMs
        }
        val prev = stamp.get()
        if (now - prev < MIN_DEDUPE_WINDOW_MS) return false
        return stamp.compareAndSet(prev, now)
    }

    private suspend fun playPcm16AndAwaitInternal(context: Context, samples: ShortArray) {
        if (samples.isEmpty()) return
        val durationMs = ((samples.size * 1000L) / SAMPLE_RATE) + 35L
        markEchoWindow(durationMs + 750L)
        MyraAudioOutputHelper.ensureLoudspeakerReady(context)
        val byteLen = samples.size * 2
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(byteLen)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.onFailure { err ->
            Log.d(TAG, "AudioTrack unavailable for wake chime: ${err.message}")
        }.getOrNull() ?: return

        try {
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                return
            }
            val written = track.write(samples, 0, samples.size)
            if (written <= 0) return
            track.play()
            delay(durationMs)
        } catch (e: Exception) {
            Log.d(TAG, "Wake chime playback skipped: ${e.message}")
        } finally {
            markEchoWindow(650L)
            runCatching {
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.pause()
                    track.flush()
                }
                track.release()
            }
        }
    }

    private fun synthesizeTwoNoteChime(
        firstFreqHz: Float,
        firstDurationMs: Int,
        secondFreqHz: Float,
        secondDurationMs: Int,
        gain: Float
    ): ShortArray {
        val gapSamples = (SAMPLE_RATE * 16) / 1000 // 16ms soft breath gap
        val n1 = (SAMPLE_RATE * firstDurationMs) / 1000
        val n2 = (SAMPLE_RATE * secondDurationMs) / 1000
        val total = n1 + gapSamples + n2
        val out = ShortArray(total)

        renderNoteInto(out, startOffset = 0, sampleCount = n1, freqHz = firstFreqHz, gain = gain)
        renderNoteInto(out, startOffset = n1 + gapSamples, sampleCount = n2, freqHz = secondFreqHz, gain = gain)
        return out
    }

    private fun renderNoteInto(
        dest: ShortArray,
        startOffset: Int,
        sampleCount: Int,
        freqHz: Float,
        gain: Float
    ) {
        if (sampleCount <= 0) return
        val attackSamples = ((SAMPLE_RATE * 8) / 1000).coerceAtLeast(1)
        val releaseSamples = ((SAMPLE_RATE * 24) / 1000).coerceAtLeast(1)
        for (i in 0 until sampleCount) {
            val t = i.toFloat() / SAMPLE_RATE
            val attackEnv = (i.toFloat() / attackSamples).coerceIn(0f, 1f)
            val tailRemaining = (sampleCount - 1 - i).coerceAtLeast(0)
            val releaseEnv = (tailRemaining.toFloat() / releaseSamples).coerceIn(0f, 1f)
            val decay = exp(-3.4f * (i.toFloat() / sampleCount))
            val env = minOf(attackEnv, releaseEnv) * decay

            val fundamental = sin(2.0 * PI * freqHz * t).toFloat()
            val warmHarmonic = 0.22f * sin(2.0 * PI * (freqHz * 2.0f) * t).toFloat()
            val sample = ((fundamental + warmHarmonic) / 1.22f) * env * gain
            dest[startOffset + i] = (sample.coerceIn(-0.98f, 0.98f) * 32767f).roundToInt().toShort()
        }
    }
}

package com.example.voice.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

class SpeechPlaybackHandle(
    val track: AudioTrack?,
    private val loudnessEnhancer: LoudnessEnhancer?,
    private val outputVolume: Float
) {
    private val frameLock = Any()
    private var totalFramesWritten: Long = 0L

    val isReady: Boolean
        get() = track?.state == AudioTrack.STATE_INITIALIZED

    fun writtenFrameCount(): Long = synchronized(frameLock) { totalFramesWritten }

    fun writePcm(pcmBytes: ByteArray): Int {
        val activeTrack = track ?: return 0
        if (pcmBytes.size < 2 || activeTrack.state != AudioTrack.STATE_INITIALIZED) return 0
        val processed = MyraAudioOutputHelper.processOutputPcm16(pcmBytes, outputVolume)
        val written = runCatching {
            if (activeTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                activeTrack.play()
            }
            var offset = 0
            while (offset < processed.size) {
                val res = activeTrack.write(processed, offset, processed.size - offset)
                if (res <= 0) break
                offset += res
            }
            offset
        }.getOrDefault(0)
        if (written >= 2) {
            synchronized(frameLock) {
                totalFramesWritten += (written / 2).toLong()
            }
        }
        return written
    }

    suspend fun drainAndWait(sampleRate: Int, maxWaitMs: Long = 12_000L) {
        val activeTrack = track ?: return
        val targetFrames = synchronized(frameLock) { totalFramesWritten }
        if (activeTrack.state != AudioTrack.STATE_INITIALIZED || targetFrames <= 0L) return

        val safeRate = sampleRate.coerceAtLeast(8_000)
        val expectedDurationMs = ((targetFrames * 1000L) / safeRate).coerceIn(120L, maxWaitMs)
        val startMs = System.currentTimeMillis()
        val deadlineMs = startMs + expectedDurationMs + 500L

        var lastHead = -1L
        var stagnantSinceMs = startMs
        while (System.currentTimeMillis() < deadlineMs) {
            val playedFrames = runCatching {
                activeTrack.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            }.getOrDefault(0L)
            if (playedFrames >= targetFrames) {
                break
            }
            val now = System.currentTimeMillis()
            if (playedFrames != lastHead) {
                lastHead = playedFrames
                stagnantSinceMs = now
            } else if (now - stagnantSinceMs > expectedDurationMs + 250L) {
                break
            }
            delay(40L)
        }
        delay(80L)
    }

    fun flush() {
        val activeTrack = track ?: return
        if (activeTrack.state != AudioTrack.STATE_INITIALIZED) return
        runCatching {
            activeTrack.pause()
            activeTrack.flush()
            synchronized(frameLock) { totalFramesWritten = 0L }
            activeTrack.play()
        }
    }

    fun release() {
        runCatching {
            loudnessEnhancer?.enabled = false
            loudnessEnhancer?.release()
        }
        val activeTrack = track ?: return
        runCatching {
            if (activeTrack.state == AudioTrack.STATE_INITIALIZED) {
                activeTrack.pause()
                activeTrack.flush()
            }
            activeTrack.release()
        }
    }
}

object MyraAudioOutputHelper {

    private const val TAG = "MyraAudioOutputHelper"
    private const val BASE_SPEECH_PREAMP = 2.15f
    private const val SOFT_KNEE_THRESHOLD = 0.70f
    private const val MAX_OUTPUT_CEILING = 0.95f
    private const val DEFAULT_LOUDNESS_MB = 800
    private const val MAX_BOOST_LOUDNESS_MB = 1100

    fun speechPlaybackAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    fun createSpeechPlayback(
        context: Context? = null,
        sampleRate: Int,
        outputVolume: Float
    ): SpeechPlaybackHandle {
        val normalizedVolume = outputVolume.coerceIn(0.1f, 1.5f)
        context?.let { ensureLoudspeakerReady(it) }

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 5 * 2)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(speechPlaybackAttributes())
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.onFailure { err ->
            Log.w(TAG, "AudioTrack build failed: ${err.message}")
        }.getOrNull()?.let { built ->
            if (built.state == AudioTrack.STATE_INITIALIZED) {
                runCatching {
                    built.setVolume(1.0f)
                    built.play()
                    built
                }.onFailure { err ->
                    Log.w(TAG, "AudioTrack start failed: ${err.message}")
                    runCatching { built.release() }
                }.getOrNull()
            } else {
                Log.w(TAG, "AudioTrack returned STATE_UNINITIALIZED (state=${built.state})")
                runCatching { built.release() }
                null
            }
        }

        val gainMb = calculateEnhancerGainMb(normalizedVolume)
        val enhancer = if (track != null && gainMb > 0) {
            runCatching {
                LoudnessEnhancer(track.audioSessionId).apply {
                    setTargetGain(gainMb)
                    enabled = true
                }
            }.onFailure { err ->
                Log.d(TAG, "LoudnessEnhancer unavailable on this device: ${err.message}")
            }.getOrNull()
        } else {
            null
        }

        return SpeechPlaybackHandle(
            track = track,
            loudnessEnhancer = enhancer,
            outputVolume = normalizedVolume
        )
    }

    internal fun ensureLoudspeakerReady(context: Context) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (audioManager.mode == AudioManager.MODE_IN_COMMUNICATION) {
            runCatching { audioManager.mode = AudioManager.MODE_NORMAL }
        }
    }

    internal fun calculateEnhancerGainMb(outputVolume: Float): Int {
        val v = outputVolume.coerceIn(0.1f, 1.5f)
        return when {
            v <= 0.45f -> 0
            v <= 1.0f -> (((v - 0.45f) / 0.55f) * DEFAULT_LOUDNESS_MB).roundToInt()
            else -> DEFAULT_LOUDNESS_MB + (((v - 1.0f) / 0.5f) * (MAX_BOOST_LOUDNESS_MB - DEFAULT_LOUDNESS_MB)).roundToInt()
        }
    }

    internal fun processOutputPcm16(pcmBytes: ByteArray, outputVolume: Float): ByteArray {
        val usableBytes = pcmBytes.size and 1.inv()
        if (usableBytes < 2) return pcmBytes

        val gain = outputVolume.coerceIn(0.1f, 1.5f) * BASE_SPEECH_PREAMP
        val headroom = MAX_OUTPUT_CEILING - SOFT_KNEE_THRESHOLD
        val out = ByteArray(usableBytes)
        val sampleCount = usableBytes / 2

        for (i in 0 until sampleCount) {
            val lo = pcmBytes[i * 2].toInt() and 0xFF
            val hi = pcmBytes[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            val normalized = (sample / 32768.0f) * gain
            val magnitude = abs(normalized)
            val shapedMagnitude = if (magnitude <= SOFT_KNEE_THRESHOLD) {
                magnitude
            } else {
                val excess = magnitude - SOFT_KNEE_THRESHOLD
                SOFT_KNEE_THRESHOLD + headroom * (excess / (excess + headroom))
            }
            val shaped = normalized.sign * shapedMagnitude
            val pcmOut = (shaped * 32767.0f).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (pcmOut and 0xFF).toByte()
            out[i * 2 + 1] = ((pcmOut shr 8) and 0xFF).toByte()
        }
        return out
    }
}

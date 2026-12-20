package com.example.voice.wakeword

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

object WakeWordEnrollmentRecorder {

    /**
     * Captures a short single wake-phrase utterance (~2.2s max, auto-finishes once speech ends cleanly)
     * on 16kHz PCM mono AudioRecord with hardware NoiseSuppressor/AEC/AGC attached and streams
     * live level + multi-band waveform bars for futuristic enrollment animations.
     */
    @SuppressLint("MissingPermission")
    suspend fun recordUtterance(
        maxDurationMs: Int = 2200,
        onWaveBars: ((List<Float>) -> Unit)? = null,
        onLevel: (Float) -> Unit
    ): ShortArray = withContext(Dispatchers.IO) {
        val sampleRate = WakeWordSpeakerVerifier.SAMPLE_RATE
        val frameSamples = 320 // 20 ms
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(frameSamples * 8)

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Microphone is currently busy or unavailable.")
        }

        val effectsHandle = AudioFrontEndProcessor.attachHardwareEffects(
            audioSessionId = recorder.audioSessionId,
            enableAgc = false
        )
        val maxFrames = (maxDurationMs / 20).coerceAtLeast(25)
        val captured = ArrayList<Short>(maxFrames * frameSamples)
        val chunk = ShortArray(frameSamples)
        var speechDetected = false
        var trailingSilenceFrames = 0
        var noiseFloorRms = 0.010f

        try {
            recorder.startRecording()
            // Discard initial 2 hardware mic-open warmup frames (40ms) to avoid HAL bias click contamination
            repeat(2) {
                if (currentCoroutineContext().isActive) {
                    recorder.read(chunk, 0, chunk.size)
                }
            }
            for (frameIdx in 0 until maxFrames) {
                if (!currentCoroutineContext().isActive) break
                val read = recorder.read(chunk, 0, chunk.size)
                if (read <= 0) continue

                var sumSq = 0.0
                for (i in 0 until read) {
                    captured.add(chunk[i])
                    val v = chunk[i] / 32768.0
                    sumSq += v * v
                }
                val rms = sqrt(sumSq / read).toFloat()
                if (!speechDetected && rms < 0.025f) {
                    noiseFloorRms = (noiseFloorRms * 0.85f) + (rms * 0.15f)
                }
                val level = (rms * 5.2f).coerceIn(0f, 1f)
                onLevel(level)
                onWaveBars?.invoke(AudioFrontEndProcessor.computeWaveBars(chunk, read, barCount = 16))

                val vad = AudioFrontEndProcessor.evaluateVad(chunk, read, noiseFloorRms)
                if (vad.isLikelySpeech || rms > 0.022f) {
                    speechDetected = true
                    trailingSilenceFrames = 0
                } else if (speechDetected) {
                    trailingSilenceFrames += 1
                    // Auto-finish after 420ms silence once speech occurred (~21 frames) & at least 600ms total
                    if (trailingSilenceFrames >= 21 && frameIdx >= 30) {
                        break
                    }
                }
            }
        } finally {
            onLevel(0f)
            onWaveBars?.invoke(List(16) { 0.08f })
            runCatching { effectsHandle.release() }
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }

        val raw = ShortArray(captured.size) { idx -> captured[idx] }
        AudioFrontEndProcessor.applyPreEmphasisAndDenoise(raw, noiseFloorRms)
    }
}

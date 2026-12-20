package com.example

import android.media.AudioAttributes
import com.example.voice.audio.MyraAudioOutputHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AudioOutputHelperTest {

    private fun pcmBytesOf(vararg samples: Short): ByteArray {
        val bytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            bytes[i * 2] = (s and 0xFF).toByte()
            bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return bytes
    }

    private fun decodeSamples(bytes: ByteArray): List<Short> {
        val out = ArrayList<Short>(bytes.size / 2)
        for (i in 0 until bytes.size / 2) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            out.add(((hi shl 8) or lo).toShort())
        }
        return out
    }

    @Test
    fun `quiet speech PCM is amplified cleanly at default volume`() {
        val input = pcmBytesOf(3_000, -3_000, 1_500, -1_500)
        val processed = MyraAudioOutputHelper.processOutputPcm16(input, outputVolume = 1.0f)
        val samples = decodeSamples(processed)

        assertEquals(4, samples.size)
        assertTrue("Expected boosted positive sample > 5500, got ${samples[0]}", samples[0] > 5_500)
        assertTrue("Expected boosted negative sample < -5500, got ${samples[1]}", samples[1] < -5_500)
        assertEquals(samples[0].toInt(), -samples[1].toInt())
    }

    @Test
    fun `loud peaks soft-limit safely without wrapping or overflowing`() {
        val input = pcmBytesOf(28_000, -28_000, Short.MAX_VALUE, Short.MIN_VALUE)
        val processed = MyraAudioOutputHelper.processOutputPcm16(input, outputVolume = 1.5f)
        val samples = decodeSamples(processed)

        assertTrue("Positive peak must stay <= 32767 and > 25000: ${samples[0]}", samples[0] in 25_000..Short.MAX_VALUE)
        assertTrue("Negative peak must stay >= -32768 and < -25000: ${samples[1]}", samples[1] in Short.MIN_VALUE..-25_000)
        assertTrue("Full-scale positive must stay <= 32767: ${samples[2]}", samples[2] in 28_000..Short.MAX_VALUE)
        assertTrue("Full-scale negative must stay >= -32768: ${samples[3]}", samples[3] in Short.MIN_VALUE..-28_000)
    }

    @Test
    fun `low volume attenuates output cleanly and odd trailing byte is safe`() {
        val quietInput = pcmBytesOf(10_000, -10_000)
        val quietSamples = decodeSamples(MyraAudioOutputHelper.processOutputPcm16(quietInput, outputVolume = 0.1f))
        assertTrue("Low volume should attenuate below 4000, got ${quietSamples[0]}", quietSamples[0] in 1_800..3_000)

        val oddInput = byteArrayOf(0x10, 0x05, 0x7F)
        val oddProcessed = MyraAudioOutputHelper.processOutputPcm16(oddInput, outputVolume = 1.0f)
        assertEquals(2, oddProcessed.size)
    }

    @Test
    fun `loudness enhancer gain scales monotonically and uses media speech routing`() {
        assertEquals(0, MyraAudioOutputHelper.calculateEnhancerGainMb(0.3f))
        val midGain = MyraAudioOutputHelper.calculateEnhancerGainMb(0.75f)
        val defaultGain = MyraAudioOutputHelper.calculateEnhancerGainMb(1.0f)
        val maxBoostGain = MyraAudioOutputHelper.calculateEnhancerGainMb(1.5f)

        assertTrue(midGain in 100..799)
        assertEquals(800, defaultGain)
        assertEquals(1100, maxBoostGain)

        val attrs = MyraAudioOutputHelper.speechPlaybackAttributes()
        assertEquals(AudioAttributes.USAGE_MEDIA, attrs.usage)
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, attrs.contentType)
    }

    @Test
    fun `speech playback handle handles null or uninitialized track drain safely`() = kotlinx.coroutines.runBlocking {
        val handle = com.example.voice.audio.SpeechPlaybackHandle(
            track = null,
            loudnessEnhancer = null,
            outputVolume = 1.0f
        )
        assertEquals(0L, handle.writtenFrameCount())
        assertEquals(0, handle.writePcm(pcmBytesOf(1_000, -1_000)))
        handle.drainAndWait(sampleRate = 24_000, maxWaitMs = 500L)
        handle.flush()
        handle.release()
    }
}

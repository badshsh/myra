package com.example.voice.audio

/**
 * Pre-allocated primitive ring & utterance buffers for always-on wake word monitoring.
 * Eliminates per-frame ShortArray copies and boxed java.lang.Short allocations during
 * continuous standby listening.
 */
internal class WakeAudioCaptureBuffers(
    private val preRollCapacity: Int = DEFAULT_PRE_ROLL_SAMPLES,
    private val maxUtteranceCapacity: Int = DEFAULT_MAX_UTTERANCE_SAMPLES
) {
    private val preRollRing = ShortArray(preRollCapacity)
    private var preRollWriteIdx = 0
    private var preRollCount = 0

    private val utteranceBuffer = ShortArray(maxUtteranceCapacity)
    var utteranceLength: Int = 0
        private set

    fun clearAll() {
        preRollWriteIdx = 0
        preRollCount = 0
        utteranceLength = 0
    }

    fun clearPreRoll() {
        preRollWriteIdx = 0
        preRollCount = 0
    }

    fun clearUtterance() {
        utteranceLength = 0
    }

    fun appendPreRoll(samples: ShortArray, count: Int) {
        if (count <= 0 || preRollCapacity <= 0) return
        val n = count.coerceAtMost(samples.size)
        if (n >= preRollCapacity) {
            val offset = n - preRollCapacity
            samples.copyInto(
                destination = preRollRing,
                destinationOffset = 0,
                startIndex = offset,
                endIndex = n
            )
            preRollWriteIdx = 0
            preRollCount = preRollCapacity
            return
        }
        val firstPart = minOf(n, preRollCapacity - preRollWriteIdx)
        samples.copyInto(
            destination = preRollRing,
            destinationOffset = preRollWriteIdx,
            startIndex = 0,
            endIndex = firstPart
        )
        val remaining = n - firstPart
        if (remaining > 0) {
            samples.copyInto(
                destination = preRollRing,
                destinationOffset = 0,
                startIndex = firstPart,
                endIndex = n
            )
        }
        preRollWriteIdx = (preRollWriteIdx + n) % preRollCapacity
        preRollCount = (preRollCount + n).coerceAtMost(preRollCapacity)
    }

    fun startUtteranceFromPreRoll() {
        utteranceLength = 0
        if (preRollCount <= 0) return
        val startIdx = if (preRollCount < preRollCapacity) 0 else preRollWriteIdx
        val firstPart = minOf(preRollCount, preRollCapacity - startIdx)
        val copyFirst = minOf(firstPart, maxUtteranceCapacity)
        if (copyFirst > 0) {
            preRollRing.copyInto(
                destination = utteranceBuffer,
                destinationOffset = 0,
                startIndex = startIdx,
                endIndex = startIdx + copyFirst
            )
            utteranceLength = copyFirst
        }
        val remaining = preRollCount - copyFirst
        if (remaining > 0 && utteranceLength < maxUtteranceCapacity) {
            val copySecond = minOf(remaining, maxUtteranceCapacity - utteranceLength)
            preRollRing.copyInto(
                destination = utteranceBuffer,
                destinationOffset = utteranceLength,
                startIndex = 0,
                endIndex = copySecond
            )
            utteranceLength += copySecond
        }
        clearPreRoll()
    }

    fun appendUtterance(samples: ShortArray, count: Int) {
        if (count <= 0 || utteranceLength >= maxUtteranceCapacity) return
        val toCopy = minOf(count, samples.size, maxUtteranceCapacity - utteranceLength)
        if (toCopy <= 0) return
        samples.copyInto(
            destination = utteranceBuffer,
            destinationOffset = utteranceLength,
            startIndex = 0,
            endIndex = toCopy
        )
        utteranceLength += toCopy
    }

    fun snapshotCandidate(maxSamples: Int = utteranceLength): ShortArray {
        val len = maxSamples.coerceIn(0, utteranceLength)
        if (len <= 0) return ShortArray(0)
        return utteranceBuffer.copyOf(len)
    }

    fun drainCandidate(): ShortArray {
        if (utteranceLength <= 0) return ShortArray(0)
        val out = utteranceBuffer.copyOf(utteranceLength)
        utteranceLength = 0
        return out
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val ACTIVE_READ_SAMPLES = 640 // 40 ms -> 25 reads/sec (half the CPU wakeups of 20 ms)
        const val LOW_POWER_READ_SAMPLES = 960 // 60 ms -> ~16.7 reads/sec when screen off or power saver active
        const val DEFAULT_PRE_ROLL_SAMPLES = 4_800 // 300 ms preserves soft /m/ onset in standalone "Myra"
        const val DEFAULT_MAX_UTTERANCE_SAMPLES = (SAMPLE_RATE * 1.90f).toInt()

        fun selectReadSamples(isInteractive: Boolean, isPowerSaveMode: Boolean): Int {
            return if (!isInteractive || isPowerSaveMode) LOW_POWER_READ_SAMPLES else ACTIVE_READ_SAMPLES
        }
    }
}

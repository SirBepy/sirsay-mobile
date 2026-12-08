package com.github.gafiatulin.parakeetflow.audio

/**
 * Splits a recording into pieces that can be transcribed while it is still running.
 *
 * The pieces are contiguous and never overlap, so no audio is lost or heard twice.
 * Each cut lands in the middle of the quietest stretch between [minSamples] and
 * [maxSamples], which is a pause whenever the speaker made one.
 *
 * Not thread-safe.
 */
class QuietPointChunker(
    private val minSamples: Int = 12 * AudioCaptureManager.SAMPLE_RATE,
    private val maxSamples: Int = 18 * AudioCaptureManager.SAMPLE_RATE
) {
    private companion object {
        const val FRAME = AudioCaptureManager.SAMPLE_RATE / 50 // 20ms
        const val QUIET_FRAMES = 15 // 300ms: longer than the silence inside a word
    }

    init {
        require(minSamples in 1..maxSamples - QUIET_FRAMES * FRAME)
    }

    private val buffer = FloatArray(maxSamples)
    private var size = 0

    /** Adds audio and returns the pieces it completed, usually none. */
    fun add(samples: FloatArray): List<FloatArray> {
        val chunks = mutableListOf<FloatArray>()
        var offset = 0
        while (offset < samples.size) {
            val count = minOf(samples.size - offset, maxSamples - size)
            samples.copyInto(buffer, size, offset, offset + count)
            size += count
            offset += count
            if (size == maxSamples) chunks += cut()
        }
        return chunks
    }

    /** A copy of the audio not yet in any piece. */
    fun pending(): FloatArray = buffer.copyOf(size)

    /** Returns whatever is left once the recording ends. */
    fun flush(): FloatArray? {
        if (size == 0) return null
        return buffer.copyOf(size).also { size = 0 }
    }

    private fun cut(): FloatArray {
        val energy = DoubleArray((maxSamples - minSamples) / FRAME) { frame ->
            val start = minSamples + frame * FRAME
            var sum = 0.0
            for (i in start until start + FRAME) sum += buffer[i].toDouble() * buffer[i]
            sum
        }
        var best = 0
        var bestSum = Double.MAX_VALUE
        for (first in 0..energy.size - QUIET_FRAMES) {
            var sum = 0.0
            for (i in first until first + QUIET_FRAMES) sum += energy[i]
            // Ties go to the later window, which keeps the piece longer.
            if (sum <= bestSum) {
                bestSum = sum
                best = first
            }
        }
        val at = minSamples + best * FRAME + QUIET_FRAMES * FRAME / 2
        val chunk = buffer.copyOf(at)
        buffer.copyInto(buffer, 0, at, size)
        size -= at
        return chunk
    }
}

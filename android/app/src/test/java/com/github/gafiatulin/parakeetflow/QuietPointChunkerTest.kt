package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.audio.QuietPointChunker
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QuietPointChunkerTest {
    private val second = 16_000

    /** Loud noise with silent stretches at the given positions. */
    private fun audio(seconds: Int, pauses: List<IntRange> = emptyList()): FloatArray {
        val random = Random(1)
        val samples = FloatArray(seconds * second) { random.nextFloat() - 0.5f }
        pauses.forEach { samples.fill(0f, it.first, it.last + 1) }
        return samples
    }

    /** Feeds the audio in microphone-sized reads and returns every piece. */
    private fun chunk(samples: FloatArray, read: Int = 1600): List<FloatArray> {
        val chunker = QuietPointChunker()
        val chunks = mutableListOf<FloatArray>()
        for (start in samples.indices step read) {
            chunks += chunker.add(samples.copyOfRange(start, minOf(start + read, samples.size)))
        }
        chunker.flush()?.let { chunks += it }
        return chunks
    }

    private fun join(chunks: List<FloatArray>) =
        chunks.flatMap { it.asList() }.toFloatArray()

    @Test
    fun pieces_cover_the_recording_exactly_once() {
        val samples = audio(95)
        val chunks = chunk(samples)
        assertArrayEquals(samples, join(chunks), 0f)
        assertTrue(chunks.all { it.size <= 18 * second })
        assertTrue(chunks.dropLast(1).all { it.size >= 12 * second })
    }

    @Test
    fun cuts_inside_a_pause() {
        val pause = 14 * second until 14 * second + second / 2
        val first = chunk(audio(30, listOf(pause))).first()
        assertTrue("cut at ${first.size}", first.size in pause)
    }

    @Test
    fun prefers_a_real_pause_over_the_short_silence_inside_a_word() {
        val closure = 17 * second until 17 * second + second / 10
        val pause = 13 * second until 13 * second + second / 2
        val first = chunk(audio(30, listOf(pause, closure))).first()
        assertTrue("cut at ${first.size}", first.size in pause)
    }

    @Test
    fun a_pause_before_the_window_is_ignored() {
        val first = chunk(audio(30, listOf(5 * second until 6 * second))).first()
        assertTrue(first.size >= 12 * second)
    }

    @Test
    fun a_short_recording_stays_whole() {
        val samples = audio(10)
        val chunks = chunk(samples)
        assertEquals(1, chunks.size)
        assertArrayEquals(samples, chunks.single(), 0f)
    }

    @Test
    fun one_large_read_is_split_the_same_way() {
        val samples = audio(50)
        assertEquals(
            chunk(samples).map { it.size },
            chunk(samples, read = samples.size).map { it.size }
        )
    }

    @Test
    fun nothing_recorded_gives_no_piece() {
        assertNull(QuietPointChunker().flush())
    }
}

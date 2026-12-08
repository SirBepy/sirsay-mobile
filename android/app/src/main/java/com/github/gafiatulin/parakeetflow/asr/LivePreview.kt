package com.github.gafiatulin.parakeetflow.asr

import com.github.gafiatulin.parakeetflow.audio.AudioCaptureManager.Companion.SAMPLE_RATE
import com.github.gafiatulin.parakeetflow.audio.PendingAudio
import com.github.gafiatulin.parakeetflow.audio.QuietPointChunker

/**
 * Words for the audio that no finished piece covers yet. Only for the screen: the inserted
 * text never comes from here.
 *
 * The pending audio is cut into short sub-pieces, so one decode stays under about 0.35 s on
 * the Flip4. That bounds how long a decode still running at stop can hold up the final text.
 *
 * Not thread-safe.
 */
class LivePreview(private val transcribe: suspend (FloatArray) -> String) {
    private companion object {
        const val MIN_TAIL = SAMPLE_RATE * 2 / 5 // less than 0.4 s is rarely a whole word
    }

    private var chunkIndex = -1
    private var chunker = newChunker()
    private var fed = 0
    private val settled = mutableListOf<String>()
    private var text = ""

    private fun newChunker() = QuietPointChunker(4 * SAMPLE_RATE, 7 * SAMPLE_RATE)

    suspend fun update(pending: PendingAudio): String {
        if (pending.chunkIndex != chunkIndex) {
            chunkIndex = pending.chunkIndex
            chunker = newChunker()
            fed = 0
            settled.clear()
            text = ""
        }
        // Nothing new to hear, for example while paused.
        if (pending.samples.size == fed) return text

        val pieces = chunker.add(pending.samples.copyOfRange(fed, pending.samples.size))
        fed = pending.samples.size
        pieces.forEach { settled += transcribe(it).trim() }
        val tail = chunker.pending()
        val last = if (tail.size < MIN_TAIL) "" else transcribe(tail).trim()
        text = (settled + last).filter { it.isNotEmpty() }.joinToString(" ")
        return text
    }
}

package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.asr.ChunkTranscriptionSession
import com.github.gafiatulin.parakeetflow.asr.LivePreview
import com.github.gafiatulin.parakeetflow.asr.TranscriptionEngine
import com.github.gafiatulin.parakeetflow.audio.AudioCaptureManager.Companion.SAMPLE_RATE
import com.github.gafiatulin.parakeetflow.audio.PendingAudio
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePreviewTest {
    private val decoded = mutableListOf<Int>()
    private val preview = LivePreview {
        decoded += it.size
        "w${decoded.size}"
    }

    private fun seconds(n: Int) = FloatArray(n * SAMPLE_RATE) { 0.1f }

    @Test
    fun the_whole_pending_audio_is_heard_again_as_it_grows() = runBlocking {
        assertEquals("w1", preview.update(PendingAudio(0, seconds(1))))
        assertEquals("w2", preview.update(PendingAudio(0, seconds(3))))
        assertEquals(listOf(SAMPLE_RATE, 3 * SAMPLE_RATE), decoded)
    }

    @Test
    fun unchanged_audio_is_not_decoded_again() = runBlocking {
        preview.update(PendingAudio(0, seconds(2)))
        assertEquals("w1", preview.update(PendingAudio(0, seconds(2))))
        assertEquals(1, decoded.size)
    }

    @Test
    fun long_audio_is_settled_in_short_pieces_so_one_decode_stays_short() = runBlocking {
        for (n in 1..16) preview.update(PendingAudio(0, seconds(n)))
        assertTrue(decoded.all { it <= 7 * SAMPLE_RATE })
        val last = preview.update(PendingAudio(0, seconds(17)))
        // Earlier pieces stay in the text instead of being decoded again.
        assertTrue(last.split(" ").size >= 3)
    }

    @Test
    fun a_finished_piece_starts_the_preview_over() = runBlocking {
        preview.update(PendingAudio(0, seconds(5)))
        assertEquals("w2", preview.update(PendingAudio(1, seconds(2))))
    }

    /** Engine whose text names the first sample, so pieces and previews can be told apart. */
    private val engine = object : TranscriptionEngine {
        override suspend fun initialize(modelDir: String) = true
        override suspend fun transcribe(pcmSamples: FloatArray) = "t${pcmSamples[0].toInt()}"
        override fun release() = Unit
        override val isReady = true
    }

    private fun tone(value: Float) = FloatArray(SAMPLE_RATE) { value }

    @Test
    fun live_words_are_the_finished_pieces_plus_the_pending_audio() = runBlocking {
        val chunks = Channel<FloatArray>(Channel.UNLIMITED)
        val shown = CompletableDeferred<String>()
        chunks.send(tone(1f))
        val session = ChunkTranscriptionSession(
            engine, chunks, this,
            pendingAudio = { PendingAudio(1, tone(2f)) },
            onLive = { shown.complete(it) },
            liveStepMs = 5
        )
        assertEquals("t1 t2", withTimeout(5000) { shown.await() })
        chunks.close()
        // The preview never ends up in the final text.
        assertEquals("t1", session.finish()!!.text)
    }

    @Test
    fun nothing_is_shown_while_a_cut_piece_is_still_waiting() = runBlocking {
        val chunks = Channel<FloatArray>(Channel.UNLIMITED)
        val shown = mutableListOf<String>()
        val session = ChunkTranscriptionSession(
            engine, chunks, this,
            // One piece has been cut that this session has not received yet.
            pendingAudio = { PendingAudio(1, tone(2f)) },
            onLive = { shown += it },
            liveStepMs = 5
        )
        delay(60)
        chunks.close()
        session.finish()
        assertEquals(emptyList<String>(), shown)
    }

    @Test
    fun the_live_words_are_refreshed_no_more_often_than_every_step() = runBlocking {
        val chunks = Channel<FloatArray>(Channel.UNLIMITED)
        var looks = 0
        val session = ChunkTranscriptionSession(
            engine, chunks, this,
            pendingAudio = {
                looks++
                null
            }
        )
        // No look happens before the first LIVE_STEP_MS has passed.
        delay(1000)
        assertEquals(0, looks)
        assertTrue(ChunkTranscriptionSession.LIVE_STEP_MS >= 1500)
        session.cancel()
    }

    @Test
    fun a_failing_look_at_the_pending_audio_does_not_cost_the_final_text() = runBlocking {
        val chunks = Channel<FloatArray>(Channel.UNLIMITED)
        val looked = CompletableDeferred<Unit>()
        val session = ChunkTranscriptionSession(
            engine, chunks, this,
            pendingAudio = {
                looked.complete(Unit)
                error("no window")
            },
            liveStepMs = 5
        )
        withTimeout(5000) { looked.await() }
        chunks.send(tone(1f))
        chunks.close()
        assertEquals("t1", session.finish()!!.text)
    }

    @Test
    fun no_more_preview_decodes_once_the_final_text_is_asked_for() = runBlocking {
        val chunks = Channel<FloatArray>(Channel.UNLIMITED)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var decodes = 0
        val slow = object : TranscriptionEngine by engine {
            override suspend fun transcribe(pcmSamples: FloatArray): String {
                decodes++
                started.complete(Unit)
                release.await()
                return "x"
            }
        }
        val session = ChunkTranscriptionSession(
            slow, chunks, this,
            // Long enough for several preview decodes in one update.
            pendingAudio = { PendingAudio(0, seconds(17)) },
            liveStepMs = 5
        )
        withTimeout(5000) { started.await() }
        val result = async { session.finish() }
        yield()
        chunks.close()
        release.complete(Unit)
        result.await()
        assertEquals(1, decodes)
    }

    @Test
    fun finished_pieces_can_be_read_before_the_recording_is_closed() = runBlocking {
        val chunks = Channel<FloatArray>(Channel.UNLIMITED)
        val session = ChunkTranscriptionSession(engine, chunks, this)
        chunks.send(tone(1f))
        chunks.send(tone(2f))
        withTimeout(5000) { while (session.processed < 2) delay(5) }
        assertEquals("t1 t2", session.textSoFar)
        session.cancel()
    }

    @Test
    fun a_failing_preview_does_not_cost_the_final_text() = runBlocking {
        val chunks = Channel<FloatArray>(Channel.UNLIMITED)
        val failed = CompletableDeferred<Unit>()
        val session = ChunkTranscriptionSession(
            engine, chunks, this,
            pendingAudio = { PendingAudio(0, tone(2f)) },
            onLive = {
                failed.complete(Unit)
                error("no screen")
            },
            liveStepMs = 5
        )
        withTimeout(5000) { failed.await() }
        chunks.send(tone(1f))
        chunks.close()
        assertEquals("t1", session.finish()!!.text)
    }
}

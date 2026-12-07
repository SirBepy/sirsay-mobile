package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.asr.ChunkTranscriptionSession
import com.github.gafiatulin.parakeetflow.asr.TranscriptionEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChunkTranscriptionSessionTest {
    private val engine = object : TranscriptionEngine {
        override suspend fun initialize(modelDir: String) = true
        override suspend fun transcribe(pcmSamples: FloatArray) = "seg${pcmSamples[0].toInt()}"
        override fun release() = Unit
        override val isReady = true
    }

    private fun channelOf(vararg values: Float) = Channel<FloatArray>(Channel.UNLIMITED).apply {
        values.forEach { trySend(floatArrayOf(it)) }
        close()
    }

    @Test
    fun joins_chunks_in_order() = runBlocking {
        val result = ChunkTranscriptionSession(engine, channelOf(1f, 2f), this).finish()!!
        assertEquals("seg1 seg2", result.text)
        assertEquals(listOf(1, 1), result.chunkSizes)
        assertEquals(2, result.speechChunks)
    }

    @Test
    fun chunks_recorded_while_the_model_loads_are_kept() = runBlocking {
        val channel = Channel<FloatArray>(Channel.UNLIMITED)
        val loaded = CompletableDeferred<Boolean>()
        val session = ChunkTranscriptionSession(engine, channel, this, prepare = { loaded.await() })

        channel.send(floatArrayOf(1f))
        channel.send(floatArrayOf(2f))
        yield()
        assertEquals(0, session.processed)

        loaded.complete(true)
        channel.close()
        assertEquals("seg1 seg2", session.finish()!!.text)
        assertEquals(2, session.processed)
    }

    @Test
    fun a_model_that_cannot_load_gives_no_result() = runBlocking {
        val session = ChunkTranscriptionSession(engine, channelOf(1f), this, prepare = { false })
        assertNull(session.finish())
    }

    @Test
    fun silent_chunks_are_not_transcribed() = runBlocking {
        val result = ChunkTranscriptionSession(
            engine, channelOf(1f, 0f, 2f), this, hasSpeech = { it[0] != 0f }
        ).finish()!!
        assertEquals("seg1 seg2", result.text)
        assertEquals(2, result.speechChunks)
        assertEquals(3, result.chunkSizes.size)
    }
}

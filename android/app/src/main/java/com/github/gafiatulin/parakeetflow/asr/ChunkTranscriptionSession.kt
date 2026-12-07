package com.github.gafiatulin.parakeetflow.asr

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.ReceiveChannel

/**
 * Transcribes the pieces of a recording in order while it is still running.
 * The producer closes [chunks] in AudioCaptureManager.stopCapture().
 *
 * @param prepare loads the engine; pieces queue up while it runs.
 * @param hasSpeech keeps silent pieces away from the model.
 */
class ChunkTranscriptionSession(
    private val engine: TranscriptionEngine,
    private val chunks: ReceiveChannel<FloatArray>,
    scope: CoroutineScope,
    private val prepare: suspend () -> Boolean = { true },
    private val hasSpeech: suspend (FloatArray) -> Boolean = { true }
) {
    data class Result(val text: String, val chunkSizes: List<Int>, val speechChunks: Int)

    private val texts = mutableListOf<String>()
    private val chunkSizes = mutableListOf<Int>()
    private var speechChunks = 0

    /** Pieces handled so far. */
    @Volatile
    var processed = 0
        private set

    // async, not launch: a failure is rethrown by finish() instead of crashing the app.
    private val job = scope.async(Dispatchers.Default) {
        val ready = prepare()
        if (ready) {
            for (chunk in chunks) {
                chunkSizes += chunk.size
                if (hasSpeech(chunk)) {
                    speechChunks++
                    val text = engine.transcribe(chunk).trim()
                    if (text.isNotEmpty()) texts += text
                }
                processed++
            }
        }
        ready
    }

    /** Waits for the remaining pieces. Null when the engine could not be loaded. */
    suspend fun finish(): Result? =
        if (job.await()) Result(texts.joinToString(" "), chunkSizes, speechChunks) else null

    fun cancel() {
        job.cancel()
        chunks.cancel()
    }
}

package com.github.gafiatulin.parakeetflow.asr

import com.github.gafiatulin.parakeetflow.audio.PendingAudio
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select

/**
 * Transcribes the pieces of a recording in order while it is still running.
 * The producer closes [chunks] in AudioCaptureManager.stopCapture().
 *
 * @param prepare loads the engine; pieces queue up while it runs.
 * @param hasSpeech keeps silent pieces away from the model.
 * @param pendingAudio the audio no piece covers yet; with it, [onLive] gets the words so far
 * while the recording runs.
 * @param onPiece gets the text of each piece as soon as it is transcribed.
 */
class ChunkTranscriptionSession(
    private val engine: TranscriptionEngine,
    private val chunks: ReceiveChannel<FloatArray>,
    scope: CoroutineScope,
    private val prepare: suspend () -> Boolean = { true },
    private val hasSpeech: suspend (FloatArray) -> Boolean = { true },
    private val pendingAudio: (() -> PendingAudio?)? = null,
    private val onLive: suspend (String) -> Unit = {},
    private val onPiece: suspend (String) -> Unit = {},
    private val liveStepMs: Long = LIVE_STEP_MS
) {
    companion object {
        /**
         * How often the live words are refreshed. Each refresh decodes the pending tail again and
         * reads the focused field, so on the Flip4 a shorter step made the phone warm up faster
         * without the words arriving any sooner than the reveal can write them in.
         */
        const val LIVE_STEP_MS = 1500L
    }

    data class Result(val text: String, val chunkSizes: List<Int>, val speechChunks: Int)

    private val texts = mutableListOf<String>()
    private val chunkSizes = mutableListOf<Int>()
    private var speechChunks = 0

    /** Pieces handled so far. */
    @Volatile
    var processed = 0
        private set

    /** The text of the pieces transcribed so far, for a dictation given up before the end. */
    @Volatile
    var textSoFar = ""
        private set

    // Set by finish(): from then on a preview decode would only delay the final text.
    @Volatile
    private var stopping = false

    private val preview = LivePreview { if (!stopping && hasSpeech(it)) engine.transcribe(it) else "" }

    // async, not launch: a failure is rethrown by finish() instead of crashing the app.
    private val job = scope.async(Dispatchers.Default) {
        val ready = prepare()
        if (ready) {
            while (true) {
                val next = nextChunk()
                if (next == null) {
                    publishLive()
                    continue
                }
                val chunk = next.getOrNull()
                if (chunk == null) {
                    next.exceptionOrNull()?.let { throw it }
                    break
                }
                chunkSizes += chunk.size
                if (hasSpeech(chunk)) {
                    speechChunks++
                    val text = engine.transcribe(chunk).trim()
                    if (text.isNotEmpty()) {
                        texts += text
                        textSoFar = texts.joinToString(" ")
                        try {
                            onPiece(text)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Settling text early is an optimization; it must never cost the transcript.
                        }
                    }
                }
                processed++
            }
        }
        ready
    }

    /** The next piece, or null when it is time to refresh the live words instead. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun nextChunk(): ChannelResult<FloatArray>? =
        if (pendingAudio == null) {
            chunks.receiveCatching()
        } else {
            // select, not withTimeout: a piece must never be taken off the channel and lost.
            select {
                chunks.onReceiveCatching { it }
                onTimeout(liveStepMs) { null }
            }
        }

    private suspend fun publishLive() {
        if (stopping) return
        try {
            val pending = pendingAudio?.invoke() ?: return
            // A piece was cut but is not transcribed yet: showing now would drop its words.
            if (pending.chunkIndex != processed) return
            val tail = preview.update(pending)
            onLive((texts + tail).filter { it.isNotEmpty() }.joinToString(" "))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The live words are a convenience; they must never cost the final text.
        }
    }

    /** Waits for the remaining pieces. Null when the engine could not be loaded. */
    suspend fun finish(): Result? {
        stopping = true
        return if (job.await()) Result(texts.joinToString(" "), chunkSizes, speechChunks) else null
    }

    fun cancel() {
        job.cancel()
        chunks.cancel()
    }
}

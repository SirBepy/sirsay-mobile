package com.github.gafiatulin.parakeetflow.orchestrator

import com.github.gafiatulin.parakeetflow.llm.CleanupWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus

/** [text] is what the cleanup model gets; [skipCleanup] is true when the model has nothing to change. */
data class Prepared(val text: String, val skipCleanup: Boolean)

/**
 * Cleans the sentences of a dictation that are settled while the user is still talking, so only
 * the last open stretch is left to clean at stop.
 *
 * The pieces arrive through [onPiece], in order. A sentence settles once a later sentence exists,
 * except that a sentence is never settled in front of one that opens on a correction or a list
 * item ("No, make that five", "Second, ..."): the pair has to reach the model together. Anything
 * not settled at stop is cleaned in one call by [finish]; with [enabled] false, that is everything.
 *
 * A spelled correction ("the word is T-H-E-O") only fixes the open text, not a word that was
 * already settled.
 */
class SettledCleanup(
    scope: CoroutineScope,
    private val enabled: suspend () -> Boolean,
    private val prepare: suspend (String) -> Prepared,
    private val clean: suspend (String) -> String,
    private val minSpanWords: Int = MIN_SPAN_WORDS
) {
    companion object {
        /**
         * A settled stretch shorter than this waits for more. Each model call costs a fixed 2 s and
         * reads the whole system prompt again. Measured on the Flip4 (2026-12-15), 8 dictations of
         * 66 s back to back: one call at stop 118 CPU ticks/s, a 15 word minimum (5 calls plus the
         * tail) 136, a 45 word minimum 121. It also bounds what is left at stop to about 45 words
         * plus the newest sentence.
         */
        const val MIN_SPAN_WORDS = 45

        // Parakeet punctuates and capitalizes, so a sentence ends at . ! ? before an opener.
        private val SENTENCE_GAP = Regex("(?<=[.!?])\\s+(?=[\\p{Lu}\\p{N}\"'(\\[])")
        private val LIST_LINE = Regex("(?:^|\\n)\\s*(?:- |\\d+\\. )[^\\n]*$")

        /**
         * Where the open text of [text] starts after settling what can be settled from [from]:
         * [from] itself when nothing settles yet.
         */
        internal fun settledEnd(text: CharSequence, from: Int, minSpanWords: Int): Int {
            val starts = mutableListOf(from)
            SENTENCE_GAP.findAll(text, from).forEach { starts += it.range.last + 1 }
            // The last sentence is the newest speech and stays open.
            for (index in starts.size - 1 downTo 1) {
                val boundary = starts[index]
                if (CleanupWords.opensOnPrevious(text.subSequence(boundary, text.length))) continue
                val words = CleanupWords.countWords(text.subSequence(from, boundary))
                return if (words >= minSpanWords) boundary else from
            }
            return from
        }
    }

    private class Span(val raw: String) {
        val result = CompletableDeferred<String>()
    }

    // Child of the caller's scope, so cancelling the dictation also stops the cleaning.
    private val job = SupervisorJob(scope.coroutineContext[Job])
    private val lock = Any()
    private val pieces = StringBuilder()
    private var settledTo = 0
    private val spans = mutableListOf<Span>()
    private val queue = Channel<Span>(Channel.UNLIMITED)

    /** How many stretches were cleaned before stop, and how many words were left for stop. */
    @Volatile
    var settledSpans = 0
        private set

    @Volatile
    var tailWords = 0
        private set

    init {
        (scope + job + Dispatchers.Default).launch {
            // One at a time: the model runs one conversation at a time anyway, and the order is the text's.
            for (span in queue) {
                span.result.complete(
                    try {
                        cleanText(span.raw)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        span.raw
                    }
                )
            }
        }
    }

    /** [text] is one transcribed piece, exactly as the transcript will contain it. */
    suspend fun onPiece(text: String) {
        val piece = text.trim()
        if (piece.isEmpty() || !enabled()) return
        synchronized(lock) {
            if (pieces.isNotEmpty()) pieces.append(' ')
            pieces.append(piece)
            val end = settledEnd(pieces, settledTo, minSpanWords)
            if (end > settledTo) {
                val span = Span(pieces.substring(settledTo, end).trim())
                settledTo = end
                spans += span
                settledSpans = spans.size
                queue.trySend(span)
            }
        }
    }

    /**
     * The cleaned [transcript]: the settled stretches as they were cleaned while recording, then
     * the rest cleaned now. A transcript that does not continue what was settled is cleaned whole.
     */
    suspend fun finish(transcript: String): String {
        val settled = synchronized(lock) {
            val prefix = pieces.substring(0, settledTo)
            if (transcript.startsWith(prefix)) spans.toList() to settledTo else null
        }
        if (settled == null) {
            cancel()
            tailWords = CleanupWords.countWords(transcript)
            return cleanText(transcript)
        }
        val (done, from) = settled
        val head = done.map { it.result.await() }
        val tail = transcript.substring(from).trim()
        tailWords = CleanupWords.countWords(tail)
        return join(head + if (tail.isEmpty()) "" else cleanText(tail))
    }

    /** Stops the model call in flight and drops the stretches still waiting. */
    fun cancel() {
        job.cancel()
        queue.close()
        synchronized(lock) { spans.forEach { it.result.cancel() } }
    }

    private suspend fun cleanText(raw: String): String {
        val prepared = prepare(raw)
        return when {
            prepared.text.isBlank() -> ""
            prepared.skipCleanup -> prepared.text
            else -> clean(prepared.text)
        }
    }

    // A list item must not swallow the sentence after it.
    // A part that is only a line break ("New line." spoken alone) is kept: it is not blank text.
    private fun join(parts: List<String>): String = parts.filter { it.isNotBlank() || it.contains('\n') }.fold("") { text, part ->
        when {
            text.isEmpty() -> part
            LIST_LINE.containsMatchIn(text) -> "$text\n$part"
            // A spoken line break at either side of a stretch already ends or starts the line.
            text.endsWith('\n') || part.startsWith('\n') -> text + part
            else -> "$text $part"
        }
    }
}

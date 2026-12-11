package com.github.gafiatulin.parakeetflow.bubble

import kotlin.math.max
import kotlin.math.min

/**
 * When each word of the live text starts to appear, so new words are written in one after
 * the other instead of the whole line jumping. Times are in ms on any steady clock.
 *
 * A word that was already shown keeps its place in the queue, so a second batch of words
 * arriving while the first is still being written follows it instead of cutting it short.
 */
internal class WordReveal {
    private var tokens: List<String> = emptyList()
    private var starts: List<Long> = emptyList()

    /** The time after which every word is fully shown. */
    var doneAt: Long = 0L
        private set

    /** [animate] is false when the user turned animations off: every word is shown at once. */
    fun update(
        newTokens: List<String>,
        now: Long,
        animate: Boolean = true,
        // 0 fades all new words in together, for text that is not being heard live.
        stagger: Long = STAGGER_MS
    ) {
        val unchanged = tokens.zip(newTokens).takeWhile { (before, after) -> before == after }.size
        // Live text is rewritten in place ("no" becomes "now"): a word that is already on screen
        // is not hidden and written in again. Text that is not live fades what changed.
        val keep = if (stagger > 0) minOf(tokens.size, newTokens.size) else unchanged
        val kept = starts.take(keep)
        val fresh = newTokens.size - keep

        val added = if (!animate) {
            List(fresh) { now - FADE_MS }
        } else {
            // Behind a word that has not started yet, otherwise right away.
            val first = max(now, (kept.lastOrNull() ?: Long.MIN_VALUE / 2) + stagger)
            val room = max(0L, now + MAX_BACKLOG_MS - first)
            val step = if (fresh > 1) min(stagger, room / (fresh - 1)) else 0L
            List(fresh) { first + it * step }
        }

        tokens = newTokens
        starts = kept + added
        doneAt = (starts.lastOrNull() ?: 0L) + FADE_MS
    }

    /** 0 while a word is waiting for its turn, 1 once it is fully there. */
    fun alpha(index: Int, now: Long): Float {
        val start = starts.getOrNull(index) ?: return 1f
        return ((now - start).toFloat() / FADE_MS).coerceIn(0f, 1f)
    }

    fun isDone(now: Long): Boolean = now >= doneAt

    companion object {
        const val FADE_MS = 160L
        const val STAGGER_MS = 70L

        /** A long batch is written faster, so the text never trails far behind the speech. */
        const val MAX_BACKLOG_MS = 500L
    }
}

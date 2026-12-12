package com.github.gafiatulin.parakeetflow.bubble

import kotlin.math.max
import kotlin.math.min

/**
 * When each unit (a letter, see `revealUnits`) of the live text starts to appear, so new units
 * are written in one after the other instead of the whole line jumping. Times are in ms on any
 * steady clock.
 *
 * A unit that was already shown keeps its place in the queue, so a second batch of units
 * arriving while the first is still being written follows it instead of cutting it short.
 */
internal class WordReveal {
    private var tokens: List<String> = emptyList()
    private var starts: List<Long> = emptyList()

    /** The time after which every word is fully shown. */
    var doneAt: Long = 0L
        private set

    /** [animate] is false when the user turned animations off: every unit is shown at once. */
    fun update(
        newTokens: List<String>,
        now: Long,
        animate: Boolean = true,
        // 0 fades all new units in together, for text that is not being heard live.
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

    /** 0 while a unit is waiting for its turn, 1 once it is fully there. */
    fun alpha(index: Int, now: Long): Float {
        val start = starts.getOrNull(index) ?: return 1f
        return ((now - start).toFloat() / FADE_MS).coerceIn(0f, 1f)
    }

    fun isDone(now: Long): Boolean = now >= doneAt

    companion object {
        const val FADE_MS = 160L
        // Per letter: about 3 words a second is 15 letters a second, so a step's words are
        // written in well inside the 1.5 s between steps.
        const val STAGGER_MS = 20L

        /** A long batch is written faster, so the text never trails far behind the speech. */
        const val MAX_BACKLOG_MS = 500L
    }
}

/** The letters of [text] with runs of white space made one space, so each is written in on its own. */
internal fun revealUnits(text: String): List<String> {
    val clean = text.trim().replace(Regex("\\s+"), " ")
    val units = ArrayList<String>(clean.length)
    var i = 0
    while (i < clean.length) {
        val next = i + Character.charCount(clean.codePointAt(i))
        units.add(clean.substring(i, next))
        i = next
    }
    return units
}

/** A stretch of text drawn at one opacity. */
internal data class RevealRun(val text: String, val alpha: Float)

/**
 * [units] grouped into runs of equal opacity, so a line of settled letters is one span and not
 * one per letter. A unit still waiting is left out when [hideWaiting] is set, except the first.
 * The word that starts at [dimFrom] is drawn at most [dimTo] times as strong.
 */
internal fun revealRuns(
    units: List<String>,
    alphaOf: (Int) -> Float,
    hideWaiting: Boolean,
    dimFrom: Int = Int.MAX_VALUE,
    dimTo: Float = 1f
): List<RevealRun> {
    val runs = ArrayList<RevealRun>()
    var text = StringBuilder()
    var alpha = -1f
    units.forEachIndexed { index, unit ->
        var a = alphaOf(index)
        if (hideWaiting && a <= 0f && index > 0) return@forEachIndexed
        if (index >= dimFrom) a *= dimTo
        if (a != alpha && text.isNotEmpty()) {
            runs.add(RevealRun(text.toString(), alpha))
            text = StringBuilder()
        }
        alpha = a
        text.append(unit)
    }
    if (text.isNotEmpty()) runs.add(RevealRun(text.toString(), alpha))
    return runs
}

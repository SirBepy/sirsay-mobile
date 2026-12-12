package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.bubble.RevealRun
import com.github.gafiatulin.parakeetflow.bubble.WordReveal
import com.github.gafiatulin.parakeetflow.bubble.revealRuns
import com.github.gafiatulin.parakeetflow.bubble.revealUnits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WordRevealTest {
    private fun words(text: String) = text.split(' ')

    @Test
    fun new_words_appear_one_after_the_other() {
        val reveal = WordReveal()
        reveal.update(words("one two three"), now = 1000)
        // The first starts at once, the next ones wait for their turn.
        assertEquals(0f, reveal.alpha(0, 1000), 0f)
        assertTrue(reveal.alpha(0, 1080) > 0f)
        assertEquals(0f, reveal.alpha(2, 1000 + WordReveal.STAGGER_MS), 0f)
        assertTrue(reveal.alpha(0, 1100) > reveal.alpha(1, 1100))
        assertTrue(reveal.alpha(1, 1100) > reveal.alpha(2, 1100))
        assertEquals(1f, reveal.alpha(2, reveal.doneAt), 0f)
    }

    @Test
    fun words_that_were_already_there_do_not_fade_again() {
        val reveal = WordReveal()
        reveal.update(words("one two"), now = 0)
        reveal.update(words("one two three"), now = 5000)
        assertEquals(1f, reveal.alpha(0, 5000), 0f)
        assertEquals(1f, reveal.alpha(1, 5000), 0f)
        assertEquals(0f, reveal.alpha(2, 5000), 0f)
    }

    @Test
    fun a_second_batch_waits_behind_words_still_being_written() {
        val reveal = WordReveal()
        reveal.update(words("a b c d e"), now = 0)
        // Halfway through the first batch: nothing already shown is cut short or restarted.
        reveal.update(words("a b c d e f"), now = 100)
        assertEquals(reveal.alpha(4, 100), reveal.alpha(4, 100), 0f)
        assertTrue(reveal.alpha(5, 100) == 0f)
        assertTrue(reveal.alpha(5, 100 + 4 * WordReveal.STAGGER_MS) < 1f)
        assertEquals(1f, reveal.alpha(5, reveal.doneAt), 0f)
    }

    @Test
    fun a_long_batch_is_written_faster_so_it_never_trails_the_speech() {
        val reveal = WordReveal()
        val many = List(40) { "w$it" }
        reveal.update(many, now = 0)
        assertTrue(reveal.doneAt <= WordReveal.MAX_BACKLOG_MS + WordReveal.FADE_MS)
        assertEquals(1f, reveal.alpha(39, reveal.doneAt), 0f)
        assertTrue(reveal.alpha(39, 0) == 0f)
    }

    @Test
    fun a_live_word_that_is_rewritten_stays_on_screen() {
        val reveal = WordReveal()
        reveal.update(words("at 4 no"), now = 0)
        reveal.update(words("at 4 now"), now = 9000)
        // Not hidden and written in again: "no" becoming "now" must not flicker.
        assertEquals(1f, reveal.alpha(2, 9000), 0f)
        reveal.update(words("at 4 now 5"), now = 9100)
        assertEquals(0f, reveal.alpha(3, 9100), 0f)
    }

    @Test
    fun text_that_is_not_live_fades_in_again_from_the_first_change() {
        val reveal = WordReveal()
        reveal.update(words("at 4 no 5"), now = 0, stagger = 0)
        reveal.update(words("at 4 now 5"), now = 9000, stagger = 0)
        assertEquals(1f, reveal.alpha(1, 9000), 0f)
        assertEquals(0f, reveal.alpha(2, 9000), 0f)
        assertEquals(0f, reveal.alpha(3, 9000), 0f)
    }

    @Test
    fun with_animations_off_every_word_is_there_at_once() {
        val reveal = WordReveal()
        reveal.update(words("one two three four"), now = 1000, animate = false)
        for (i in 0..3) assertEquals(1f, reveal.alpha(i, 1000), 0f)
        assertTrue(reveal.isDone(1000))
    }

    @Test
    fun text_that_is_not_heard_live_fades_in_together() {
        val reveal = WordReveal()
        reveal.update(words("one two three"), now = 1000, stagger = 0)
        assertEquals(reveal.alpha(0, 1080), reveal.alpha(2, 1080), 0f)
        assertEquals(1f, reveal.alpha(2, reveal.doneAt), 0f)
    }

    @Test
    fun text_is_split_into_letters_with_single_spaces() {
        assertEquals(listOf("a", "b", " ", "c"), revealUnits("  ab \n c "))
        assertEquals(listOf("😀"), revealUnits("😀"))
    }

    @Test
    fun letters_are_written_in_one_after_the_other() {
        val reveal = WordReveal()
        val units = revealUnits("hi you")
        reveal.update(units, now = 0)
        val runs = revealRuns(units, { reveal.alpha(it, 50) }, hideWaiting = true)
        // 50 ms in, the first letters are partly there and the last ones are still left out.
        assertTrue(runs.joinToString("") { it.text }.length < units.size)
        assertTrue(runs.first().alpha > 0f)
    }

    @Test
    fun settled_letters_share_one_run_and_the_newest_word_is_dimmed() {
        val units = revealUnits("one two")
        val runs = revealRuns(units, { 1f }, hideWaiting = true, dimFrom = 4, dimTo = 0.5f)
        assertEquals(listOf(RevealRun("one ", 1f), RevealRun("two", 0.5f)), runs)
    }

    @Test
    fun a_waiting_letter_is_left_out_but_the_first_never_is() {
        val runs = revealRuns(listOf("a", "b"), { 0f }, hideWaiting = true)
        assertEquals(listOf(RevealRun("a", 0f)), runs)
        assertEquals(1, revealRuns(listOf("a", "b"), { 0f }, hideWaiting = false).size)
    }

    @Test
    fun an_idle_line_needs_no_more_frames() {
        val reveal = WordReveal()
        assertTrue(reveal.isDone(0))
        reveal.update(words("one two"), now = 1000)
        assertFalse(reveal.isDone(1000))
        assertTrue(reveal.isDone(reveal.doneAt))
    }
}

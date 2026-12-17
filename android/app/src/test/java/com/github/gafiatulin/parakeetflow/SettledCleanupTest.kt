package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.llm.CleanupWords
import com.github.gafiatulin.parakeetflow.llm.PostProcessor
import com.github.gafiatulin.parakeetflow.orchestrator.Prepared
import com.github.gafiatulin.parakeetflow.orchestrator.SettledCleanup
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettledCleanupTest {
    private val inputs = CopyOnWriteArrayList<String>()

    // The fake model wraps what it gets in <>, so the output shows which text reached it.
    private fun cleanup(
        scope: CoroutineScope,
        enabled: Boolean = true,
        minSpanWords: Int = 0,
        skip: (String) -> Boolean = { false },
        clean: suspend (String) -> String = { "<$it>" }
    ) = SettledCleanup(
        scope = scope,
        enabled = { enabled },
        prepare = { Prepared(it, skip(it)) },
        clean = {
            inputs += it
            clean(it)
        },
        minSpanWords = minSpanWords
    )

    // The worker of a SettledCleanup lives until cancelled, so runBlocking would never end.
    private fun run(block: suspend CoroutineScope.() -> Unit) = runBlocking {
        try {
            block()
        } finally {
            this.coroutineContext[Job]!!.children.forEach { it.cancel() }
        }
    }

    @Test
    fun every_sentence_but_the_newest_is_cleaned_before_stop() = run {
        val c = cleanup(this)
        c.onPiece("Hello there. How are you.")
        assertEquals(1, c.settledSpans)
        assertEquals("<Hello there.> <How are you.>", c.finish("Hello there. How are you."))
        assertEquals(listOf("Hello there.", "How are you."), inputs.toList())
        assertEquals(3, c.tailWords)
    }

    @Test
    fun a_single_open_sentence_settles_nothing() = run {
        val c = cleanup(this)
        c.onPiece("Only one sentence so far")
        assertEquals(0, c.settledSpans)
        assertEquals("<Only one sentence so far>", c.finish("Only one sentence so far"))
        assertEquals(listOf("Only one sentence so far"), inputs.toList())
    }

    @Test
    fun a_sentence_cut_across_two_pieces_is_not_split() = run {
        val c = cleanup(this)
        c.onPiece("We talked about the plan and then")
        c.onPiece("we left. Later it rained.")
        assertEquals(1, c.settledSpans)
        c.finish("We talked about the plan and then we left. Later it rained.")
        assertEquals("We talked about the plan and then we left.", inputs.first())
    }

    @Test
    fun a_correction_opening_the_next_piece_keeps_the_sentence_before_it_open() = run {
        val c = cleanup(this)
        c.onPiece("I will meet you at four. I will bring the car.")
        assertEquals(1, c.settledSpans)
        c.onPiece("Actually, bring the bus.")
        // Settling the car sentence now would hide the correction from the model.
        assertEquals(1, c.settledSpans)
        c.finish("I will meet you at four. I will bring the car. Actually, bring the bus.")
        assertEquals(
            listOf("I will meet you at four.", "I will bring the car. Actually, bring the bus."),
            inputs.toList()
        )
    }

    @Test
    fun a_correction_followed_by_more_speech_settles_together_with_what_it_corrects() = run {
        val c = cleanup(this)
        c.onPiece("I will meet you at four. I will bring the car.")
        c.onPiece("Actually, bring the bus. Then we leave.")
        assertEquals(2, c.settledSpans)
        c.finish("I will meet you at four. I will bring the car. Actually, bring the bus. Then we leave.")
        assertEquals(
            listOf("I will meet you at four.", "I will bring the car. Actually, bring the bus.", "Then we leave."),
            inputs.toList()
        )
    }

    @Test
    fun numbered_list_items_stay_in_one_stretch() = run {
        val c = cleanup(this)
        c.onPiece("My list is long. First, buy milk.")
        assertEquals(0, c.settledSpans)
        c.onPiece("Second, call mom. Third, book it. Then we go home.")
        c.finish("My list is long. First, buy milk. Second, call mom. Third, book it. Then we go home.")
        assertEquals("My list is long. First, buy milk. Second, call mom. Third, book it.", inputs.first())
    }

    @Test
    fun a_stretch_shorter_than_the_minimum_waits_for_more_speech() = run {
        val c = cleanup(this, minSpanWords = 15)
        c.onPiece("Short one. Another short.")
        assertEquals(0, c.settledSpans)
        c.onPiece("A third piece of speech arrives with quite a few more words in it now. And one more.")
        assertEquals(1, c.settledSpans)
    }

    @Test
    fun the_default_minimum_leaves_about_one_piece_of_speech_open() {
        val sentence = "one two three four five six seven eight nine ten."
        // 40 words behind the newest sentence wait; 50 settle.
        assertEquals(0, SettledCleanup.settledEnd("${"$sentence ".repeat(4)}Last one here.", 0, SettledCleanup.MIN_SPAN_WORDS))
        assertTrue(SettledCleanup.settledEnd("${"$sentence ".repeat(5)}Last one here.", 0, SettledCleanup.MIN_SPAN_WORDS) > 0)
    }

    @Test
    fun with_the_gpu_option_off_everything_is_cleaned_once_at_stop() = run {
        val c = cleanup(this, enabled = false)
        c.onPiece("Hello there. How are you.")
        c.onPiece("Fine. Thanks.")
        assertEquals(0, c.settledSpans)
        assertEquals("<Hello there. How are you. Fine. Thanks.>", c.finish("Hello there. How are you. Fine. Thanks."))
        assertEquals(listOf("Hello there. How are you. Fine. Thanks."), inputs.toList())
    }

    @Test
    fun a_transcript_that_does_not_continue_the_settled_text_is_cleaned_whole() = run {
        val c = cleanup(this)
        c.onPiece("One is here. Two is here.")
        assertEquals("<Other words. More words.>", c.finish("Other words. More words."))
        assertTrue(inputs.contains("Other words. More words."))
    }

    @Test
    fun cleaned_stretches_join_in_order_and_a_list_item_does_not_swallow_the_next_sentence() = run {
        val c = cleanup(this) { if (it == "Here is the plan.") "Plan:\n- Milk" else "<$it>" }
        c.onPiece("Here is the plan. Then more words follow here.")
        assertEquals("Plan:\n- Milk\n<Then more words follow here.>", c.finish("Here is the plan. Then more words follow here."))
    }

    @Test
    fun a_spoken_line_break_ending_a_stretch_is_not_followed_by_a_space() = run {
        val c = cleanup(this) { if (it == "Hello there.") "Hello there.\n\n" else "<$it>" }
        c.onPiece("Hello there. Then more words follow here.")
        assertEquals("Hello there.\n\n<Then more words follow here.>", c.finish("Hello there. Then more words follow here."))
    }

    @Test
    fun a_stretch_that_is_only_a_line_break_is_kept_and_one_that_starts_with_one_gets_no_space() = run {
        val c = cleanup(this) { if (it == "New line.") "\n" else "<$it>" }
        c.onPiece("Hello there. New line.")
        c.onPiece("Then more words follow here.")
        assertEquals("<Hello there.>\n<Then more words follow here.>", c.finish("Hello there. New line. Then more words follow here."))
        val d = cleanup(this) { if (it == "Everything is ready.") "\nEverything is ready." else "<$it>" }
        d.onPiece("Hello there. Everything is ready.")
        d.onPiece("Then we leave.")
        assertEquals("<Hello there.>\nEverything is ready. <Then we leave.>", d.finish("Hello there. Everything is ready. Then we leave."))
    }

    @Test
    fun a_stretch_the_model_can_skip_is_not_sent_to_it() = run {
        val c = cleanup(this, skip = { it == "Hello there." })
        c.onPiece("Hello there. How are you.")
        assertEquals("Hello there. <How are you.>", c.finish("Hello there. How are you."))
        assertEquals(listOf("How are you."), inputs.toList())
    }

    @Test
    fun a_failed_stretch_keeps_its_own_words() = run {
        val c = cleanup(this) { if (it == "Hello there.") error("model failed") else "<$it>" }
        c.onPiece("Hello there. How are you.")
        assertEquals("Hello there. <How are you.>", c.finish("Hello there. How are you."))
    }

    @Test
    fun cancel_stops_the_model_call_that_is_running() = run {
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val c = cleanup(this) {
            started.complete(Unit)
            try {
                CompletableDeferred<String>().await()
            } finally {
                stopped.complete(Unit)
            }
        }
        c.onPiece("Hello there. How are you.")
        withTimeout(5_000) { started.await() }
        c.cancel()
        withTimeout(5_000) { stopped.await() }
        // Later pieces are not cleaned after a cancel.
        c.onPiece("More words come here. And here.")
        assertEquals(listOf("Hello there."), inputs.toList())
    }

    @Test
    fun sentences_end_only_before_a_capital_or_digit() {
        // "3.5" and "yes" do not start a sentence; "Really" does.
        val text = "It is 3.5 meters long. Really?! yes it is."
        assertEquals(text.indexOf("Really"), SettledCleanup.settledEnd(text, 0, 0))
        assertEquals(0, SettledCleanup.settledEnd("It is 3.5 meters long and yes it is.", 0, 0))
    }

    @Test
    fun openers_that_talk_about_the_sentence_before() {
        assertTrue(CleanupWords.opensOnPrevious("No, make that five."))
        assertTrue(CleanupWords.opensOnPrevious("I mean the other one."))
        assertTrue(CleanupWords.opensOnPrevious("Second, call mom."))
        assertTrue(!CleanupWords.opensOnPrevious("Then we leave."))
    }

    @Test
    fun the_model_gets_longer_for_longer_text() {
        assertEquals(30_000L, PostProcessor.rewriteTimeoutMs("short text"))
        // 862 words took 30 s on the Flip4 and were left uncleaned; the fit is 2 s + 0.043 s per word.
        val words = List(862) { "word" }.joinToString(" ")
        assertTrue(PostProcessor.rewriteTimeoutMs(words) > 2 * (2_000 + 43 * 862))
        val more = List(1_700) { "word" }.joinToString(" ")
        assertTrue(PostProcessor.rewriteTimeoutMs(more) > PostProcessor.rewriteTimeoutMs(words))
    }
}

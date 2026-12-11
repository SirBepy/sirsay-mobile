package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.bubble.CardPlacement
import com.github.gafiatulin.parakeetflow.bubble.CardSpan
import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveWordsDefaultsTest {
    @Test
    fun live_words_start_on_one_line_with_the_controls_beside_the_bubble() {
        val settings = UserSettings()
        assertTrue(settings.liveWordsOneLine)
        assertTrue(settings.bubbleControlsBeside)
    }

    // 1080 px wide, a 64 dp circle at 3x, and controls 108 dp wide with their gap.
    private val circle = 192
    private val inset = 324

    @Test
    fun on_the_right_the_card_runs_from_the_edge_to_the_controls() {
        val circleLeft = 1080 - 48 - circle
        val span = CardPlacement.beside(circleLeft, circle, true, inset, 36, 1080, 48, 288)
        assertEquals(CardSpan(48, circleLeft - inset - 36 - 48), span)
    }

    @Test
    fun on_the_left_the_card_runs_from_the_controls_to_the_edge() {
        val circleLeft = 48
        val span = CardPlacement.beside(circleLeft, circle, false, inset, 36, 1080, 48, 288)
        val left = circleLeft + circle + inset + 36
        assertEquals(CardSpan(left, 1080 - 48 - left), span)
    }

    @Test
    fun with_the_controls_below_the_card_sits_right_next_to_the_bubble() {
        val circleLeft = 1080 - 48 - circle
        val span = CardPlacement.beside(circleLeft, circle, true, 0, 36, 1080, 48, 288)
        assertEquals(circleLeft - 36, span.left + span.width)
    }

    @Test
    fun the_card_never_gets_narrower_than_a_few_words() {
        val span = CardPlacement.beside(300, 600, true, 0, 36, 1080, 48, 288)
        assertEquals(288, span.width)
    }

    @Test
    fun the_card_is_centred_on_the_circle() {
        assertEquals(100 + (192 - 156) / 2, CardPlacement.centredTop(100, 192, 156))
    }

    @Test
    fun the_card_above_the_bubble_keeps_its_old_width() {
        assertEquals(CardSpan(48, 984), CardPlacement.fullSpan(900, 192, true, 1080, 48))
        assertEquals(CardSpan(100, 880), CardPlacement.fullSpan(100, 192, false, 1080, 48))
    }
}

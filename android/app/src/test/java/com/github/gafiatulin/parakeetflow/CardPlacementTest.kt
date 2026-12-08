package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.bubble.CardContent
import com.github.gafiatulin.parakeetflow.bubble.CardPlacement
import com.github.gafiatulin.parakeetflow.bubble.CardStage
import org.junit.Assert.assertEquals
import org.junit.Test

class CardPlacementTest {

    private fun place(circleTop: Int, height: Int, tallest: Int) =
        CardPlacement.around(circleTop, circleTop + 100, height, tallest, gap = 20, minTop = 16)

    @Test
    fun the_card_goes_below_the_bubble_when_there_is_no_room_above() {
        assertEquals(CardPlacement(780, true), place(1000, height = 200, tallest = 200))
        assertEquals(CardPlacement(220, false), place(100, height = 200, tallest = 200))
    }

    @Test
    fun a_short_card_takes_the_side_its_grown_size_fits_on() {
        // 200 px fits above, the grown card does not: start below instead of jumping later.
        assertEquals(CardPlacement(420, false), place(300, height = 200, tallest = 400))
        assertEquals(CardPlacement(780, true), place(1000, height = 200, tallest = 400))
    }

    @Test
    fun one_card_carries_the_dictation_from_live_words_to_the_result() {
        assertEquals(
            CardContent(CardStage.LISTENING, "at 4"),
            CardContent.of(live = "at 4", heard = null, raw = null, result = null)
        )
        assertEquals(
            CardContent(CardStage.TRANSCRIBING, "at 4 no 5"),
            CardContent.of(live = "", heard = "at 4 no 5", raw = null, result = null)
        )
        assertEquals(
            CardContent(CardStage.REWRITING, "at 4 no 5."),
            CardContent.of(live = "", heard = "at 4 no 5", raw = "at 4 no 5.", result = null)
        )
        assertEquals(
            CardContent(CardStage.DONE, "At 5."),
            CardContent.of(live = "", heard = "at 4 no 5", raw = "at 4 no 5.", result = "At 5.")
        )
    }
}

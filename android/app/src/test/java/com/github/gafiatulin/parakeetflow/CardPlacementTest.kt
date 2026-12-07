package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.bubble.CardPlacement
import org.junit.Assert.assertEquals
import org.junit.Test

class CardPlacementTest {

    private fun place(left: Int, top: Int) =
        CardPlacement.around(left, top, 180, 1080, cardHeight = 700, margin = 30, minEdge = 16)

    @Test
    fun `bubble on the lower right keeps the card's bottom right corner on it`() {
        val p = place(left = 884, top = 1500)
        assertEquals(884 + 180, p.x + p.width - 30)
        assertEquals(1500 + 180, p.y + p.height - 30)
    }

    @Test
    fun `bubble on the upper left keeps the card's top left corner on it`() {
        val p = place(left = 16, top = 100)
        assertEquals(16, p.x + 30)
        assertEquals(100, p.y + 30)
    }
}

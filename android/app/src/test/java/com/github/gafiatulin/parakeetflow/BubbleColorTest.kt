package com.github.gafiatulin.parakeetflow

import androidx.compose.ui.graphics.Color
import com.github.gafiatulin.parakeetflow.bubble.bubbleColorFor
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import org.junit.Assert.assertEquals
import org.junit.Test

class BubbleColorTest {

    private val idle = Color(0xFF4F46E5)

    @Test
    fun insertingKeepsTheUsersColour() {
        assertEquals(idle, bubbleColorFor(AppPhase.INSERTING, idle, Color.Red))
        assertEquals(idle, bubbleColorFor(AppPhase.IDLE, idle, Color.Red))
    }
}

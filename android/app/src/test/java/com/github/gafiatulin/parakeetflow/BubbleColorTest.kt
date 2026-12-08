package com.github.gafiatulin.parakeetflow

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.ui.graphics.Color
import com.github.gafiatulin.parakeetflow.bubble.bubbleColorFor
import com.github.gafiatulin.parakeetflow.bubble.bubbleIconFor
import com.github.gafiatulin.parakeetflow.bubble.onColor
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import com.github.gafiatulin.parakeetflow.core.model.BubbleColors
import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BubbleColorTest {

    private val colors = BubbleColors(idle = -1, recording = -2, transcribing = -3, words = -4)

    private fun colorFor(phase: AppPhase) = bubbleColorFor(phase, colors, Color.Red)

    @Test
    fun eachMomentUsesItsOwnColour() {
        assertEquals(Color(colors.idle), colorFor(AppPhase.IDLE))
        assertEquals(Color(colors.idle), colorFor(AppPhase.INSERTING))
        assertEquals(Color(colors.recording), colorFor(AppPhase.RECORDING))
        assertEquals(Color(colors.transcribing), colorFor(AppPhase.PROCESSING))
    }

    @Test
    fun settingsCarryTheFourColours() {
        val settings = UserSettings(bubbleColor = 1, recordingColor = 2, transcribingColor = 3, wordsColor = 4)
        assertEquals(BubbleColors(1, 2, 3, 4), settings.bubbleColors)
    }

    @Test
    fun aWaitingBubbleDoesNotLookMuted() {
        assertNotEquals(Icons.Default.MicOff, bubbleIconFor(AppPhase.IDLE))
        assertNotEquals(Icons.Default.MicOff, bubbleIconFor(AppPhase.INSERTING))
    }

    @Test
    fun cardTextStaysReadable() {
        assertEquals(Color.White, onColor(Color(0xFF4F46E5)))
        assertNotEquals(Color.White, onColor(Color(0xFFFFC107)))
    }
}

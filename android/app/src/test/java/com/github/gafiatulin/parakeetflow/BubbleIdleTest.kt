package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.bubble.bubblePulses
import com.github.gafiatulin.parakeetflow.bubble.bubbleScale
import com.github.gafiatulin.parakeetflow.bubble.quantizedScale
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleIdleTest {
    @Test
    fun onlyARecordingPulses() {
        assertTrue(bubblePulses(AppPhase.RECORDING))
        // A pulse that keeps running while nothing happens costs CPU on a bubble that only sits there.
        for (phase in AppPhase.values().filter { it != AppPhase.RECORDING }) {
            assertEquals("$phase", false, bubblePulses(phase))
        }
    }

    @Test
    fun theScaleMovesInWholePercentSteps() {
        assertEquals(1.07f, quantizedScale(1.0734f), 1e-6f)
        assertEquals(1.08f, quantizedScale(1.0751f), 1e-6f)
        // Frames that land on the same step draw nothing new.
        assertEquals(quantizedScale(1.0711f), quantizedScale(1.0689f), 0f)
    }

    @Test
    fun theScaleIsRestWhenNotPulsingAndTheRangeWhenPulsing() {
        assertEquals(1f, bubbleScale(0.7f, 1.0f, 1.15f, 0f, 0f), 1e-6f)
        assertEquals(1.0f, bubbleScale(0f, 1.0f, 1.15f, 1f, 0f), 1e-6f)
        assertEquals(1.15f, bubbleScale(1f, 1.0f, 1.15f, 1f, 0f), 1e-6f)
        // Hold mode pulses bigger.
        assertEquals(1.7f, bubbleScale(1f, 1.4f, 1.7f, 1f, 0f), 1e-6f)
        // Halfway in, and shrunk next to the dismiss target.
        assertEquals(1.075f, bubbleScale(1f, 1.0f, 1.15f, 0.5f, 0f), 1e-6f)
        assertEquals(0.8f, bubbleScale(0f, 1.0f, 1.15f, 0f, 1f), 1e-6f)
    }
}

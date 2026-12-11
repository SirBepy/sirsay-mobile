package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.bubble.bubblePulses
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
}

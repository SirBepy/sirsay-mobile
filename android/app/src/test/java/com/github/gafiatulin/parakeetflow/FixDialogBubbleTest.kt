package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import com.github.gafiatulin.parakeetflow.service.bubbleStepsAside
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FixDialogBubbleTest {

    @Test
    fun theFixDialogKeepsAnIdleBubbleOffItsSaveButton() {
        assertTrue(bubbleStepsAside(fixDialogOpen = true, phase = AppPhase.IDLE))
        assertTrue(bubbleStepsAside(fixDialogOpen = true, phase = AppPhase.ERROR))
    }

    @Test
    fun aRecordingInProgressKeepsItsBubble() {
        for (phase in listOf(AppPhase.RECORDING, AppPhase.PAUSED, AppPhase.PROCESSING, AppPhase.INSERTING)) {
            assertFalse(phase.name, bubbleStepsAside(fixDialogOpen = true, phase = phase))
        }
    }

    @Test
    fun withTheDialogClosedTheBubbleShowsAsBefore() {
        for (phase in AppPhase.entries) {
            assertFalse(phase.name, bubbleStepsAside(fixDialogOpen = false, phase = phase))
        }
    }
}

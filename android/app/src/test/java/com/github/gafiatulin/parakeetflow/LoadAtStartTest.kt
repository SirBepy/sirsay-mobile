package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import com.github.gafiatulin.parakeetflow.service.loadsAtStart
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadAtStartTest {

    @Test
    fun theSwitchStartsOn() {
        assertTrue(UserSettings().loadAtStart)
    }

    @Test
    fun switchedOffNothingStarts() {
        assertFalse(loadsAtStart(enabled = false, micGranted = true, overlayGranted = true, speechModelReady = true))
    }

    @Test
    fun unfinishedSetupStartsNothing() {
        assertFalse(loadsAtStart(enabled = true, micGranted = false, overlayGranted = true, speechModelReady = true))
        assertFalse(loadsAtStart(enabled = true, micGranted = true, overlayGranted = false, speechModelReady = true))
        assertFalse(loadsAtStart(enabled = true, micGranted = true, overlayGranted = true, speechModelReady = false))
    }

    @Test
    fun finishedSetupStarts() {
        assertTrue(loadsAtStart(enabled = true, micGranted = true, overlayGranted = true, speechModelReady = true))
    }
}

package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.service.DictationService
import com.github.gafiatulin.parakeetflow.service.startsListening
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceStartTest {

    @Test
    fun editingSettingsDoesNotStartAStoppedService() {
        assertFalse(startsListening(DictationService.ACTION_REFRESH_BUBBLE, running = false))
        assertFalse(startsListening(DictationService.ACTION_RELOAD, running = false))
    }

    @Test
    fun startAndRunningServiceStillWork() {
        assertTrue(startsListening(DictationService.ACTION_START, running = false))
        assertTrue(startsListening(DictationService.ACTION_REFRESH_BUBBLE, running = true))
    }
}

package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import org.junit.Assert.assertFalse
import org.junit.Test

class FeedbackDefaultsTest {
    @Test
    fun soundAndVibrationStartOff() {
        val settings = UserSettings()
        assertFalse(settings.audioFeedback)
        assertFalse(settings.hapticFeedback)
    }
}

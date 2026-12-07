package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.model.TranscriptionRecord
import com.github.gafiatulin.parakeetflow.core.util.TodayStats
import com.github.gafiatulin.parakeetflow.core.util.todayStats
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class TodayStatsTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val day = 24 * 60 * 60 * 1000L
    private val midnight = 100 * day

    private fun record(text: String, at: Long) =
        TranscriptionRecord("$at", text, text, text, "App", at, 1000)

    @Test
    fun countsOnlyWhatWasSaidSinceMidnight() {
        val records = listOf(
            record("one two  three", midnight + 10),
            record("four\nfive", midnight),
            record("yesterday words", midnight - 1)
        )
        assertEquals(TodayStats(5, 2), todayStats(records, midnight + 1000, utc))
    }
}

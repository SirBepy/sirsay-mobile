package com.github.gafiatulin.parakeetflow.core.util

import com.github.gafiatulin.parakeetflow.core.model.TranscriptionRecord
import java.util.Calendar
import java.util.TimeZone

data class TodayStats(val words: Int, val dictations: Int)

/** Counts what was inserted since local midnight. */
fun todayStats(
    records: List<TranscriptionRecord>,
    now: Long = System.currentTimeMillis(),
    zone: TimeZone = TimeZone.getDefault()
): TodayStats {
    val midnight = Calendar.getInstance(zone).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val today = records.filter { it.timestampMillis >= midnight }
    val words = today.sumOf { record ->
        record.cleanedText.split(Regex("\\s+")).count { it.isNotEmpty() }
    }
    return TodayStats(words, today.size)
}

package com.github.gafiatulin.parakeetflow.core.model

import kotlinx.serialization.Serializable

@Serializable
data class TranscriptionRecord(
    val id: String,
    val rawText: String,
    val filteredText: String,
    val cleanedText: String,
    val appContext: String,
    val timestampMillis: Long,
    val durationMillis: Long,
    val asrMillis: Long = 0,
    val llmMillis: Long = 0,
    val totalMillis: Long = 0,
    // What the entry said before the user corrected it; null when it was never corrected.
    val editedFrom: String? = null,
    // True when a cloud model cleaned some or all of this take; the text left the phone.
    val cloudCleaned: Boolean = false
)

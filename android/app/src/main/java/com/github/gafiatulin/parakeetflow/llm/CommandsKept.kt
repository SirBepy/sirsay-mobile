package com.github.gafiatulin.parakeetflow.llm

import com.github.gafiatulin.parakeetflow.core.util.VoiceCommands
import com.github.gafiatulin.parakeetflow.llm.cloud.CleanupOutcome

/**
 * Cleans [raw] with [clean] so the spoken commands in it reach the text step intact.
 *
 * The cleanup model treats "new line" and "press enter" as words to tidy away (measured on the
 * Flip4, 2026-12-17: both were dropped from the reply), so they are taken out before it runs and
 * put back after: a line break between the cleaned stretches, the "press send" or "press enter"
 * phrase as the last words. Text with no command goes to [clean] whole, as before.
 *
 * A stretch [skip] says needs no cleanup is kept as spoken, so a command does not cost a model call
 * per piece when the pieces are short.
 */
internal suspend fun cleanKeepingCommands(
    raw: String,
    lineBreaks: Boolean,
    skip: (String) -> Boolean,
    // With press send and press enter both off the phrase is plain words, so the model gets it too.
    trailingCommands: Boolean = true,
    clean: suspend (String) -> CleanupOutcome
): CleanupOutcome {
    val tail = if (trailingCommands) VoiceCommands.tail(raw) else null
    val body = tail?.body ?: raw
    val stretches = if (lineBreaks) VoiceCommands.cutAtBreaks(body) else listOf(VoiceCommands.Stretch(body, ""))
    if (tail == null && stretches.size == 1) return clean(raw)

    var viaCloud = false
    val out = StringBuilder()
    for (stretch in stretches) {
        val cleaned = when {
            stretch.text.isBlank() -> ""
            skip(stretch.text) -> stretch.text
            else -> clean(stretch.text).also { viaCloud = viaCloud || it.viaCloud }.text
        }
        out.append(cleaned.trim()).append(stretch.breakAfter)
    }
    if (tail != null) {
        if (out.isNotEmpty() && !out.endsWith("\n")) out.append(' ')
        out.append(tail.phrase)
    }
    return CleanupOutcome(out.toString(), viaCloud)
}

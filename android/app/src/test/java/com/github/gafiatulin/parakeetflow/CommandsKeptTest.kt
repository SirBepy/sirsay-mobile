package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.snippets.SnippetSet
import com.github.gafiatulin.parakeetflow.core.util.CommandOptions
import com.github.gafiatulin.parakeetflow.core.util.TrailingAction
import com.github.gafiatulin.parakeetflow.core.util.VoiceCommands
import com.github.gafiatulin.parakeetflow.llm.cleanKeepingCommands
import com.github.gafiatulin.parakeetflow.llm.cloud.CleanupOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The on-device cleanup model removes "new line" and "press enter" from what it returns (seen on
 * the Flip4, 2026-12-17), so the commands must never be in what it is given.
 */
class CommandsKeptTest {
    private val on = CommandOptions(send = true, enter = true, lineBreaks = true)
    private val none = SnippetSet()

    // Behaves like the real model on commands: a sentence that is only a command is tidied away.
    private val seen = mutableListOf<String>()
    private val modelThatDropsCommands: suspend (String) -> CleanupOutcome = { text ->
        seen += text
        val kept = text.split(Regex("(?<=[.!?])\\s+"))
            .filterNot { it.trim(' ', '.', '!', '?').lowercase() in setOf("new line", "new paragraph", "press enter", "press send") }
        CleanupOutcome(kept.joinToString(" ").replaceFirstChar { it.uppercase() })
    }

    private fun clean(
        raw: String,
        lineBreaks: Boolean = true,
        skip: (String) -> Boolean = { false },
        trailingCommands: Boolean = true
    ) = runBlocking {
        cleanKeepingCommands(raw, lineBreaks, skip, trailingCommands, modelThatDropsCommands).text
    }

    @Test
    fun `a spoken new line and new paragraph still become breaks after the model drops them`() {
        val raw = "Hello there, my friend. New line. This is the second line. New paragraph. And a third part."
        val cleaned = clean(raw)
        assertEquals(
            "Hello there, my friend.\nThis is the second line.\n\nAnd a third part.",
            VoiceCommands.process(cleaned, on, none).text
        )
        // The model never saw a command.
        assertTrue(seen.none { it.contains("new line", ignoreCase = true) || it.contains("new paragraph", ignoreCase = true) })
    }

    @Test
    fun `a trailing press enter survives the model`() {
        val cleaned = clean("Remember to buy milk and bread. Press enter.")
        assertEquals("Remember to buy milk and bread. Press enter.", cleaned)
        val spoken = VoiceCommands.process(cleaned, on, none)
        assertEquals(TrailingAction.ENTER, spoken.action)
        assertEquals("Remember to buy milk and bread.", spoken.text)
        assertFalse(seen.any { it.contains("press enter", ignoreCase = true) })
    }

    @Test
    fun `a trailing press send survives the model and a break before it is kept`() {
        val cleaned = clean("First line. New line. Second line. Press send.")
        val spoken = VoiceCommands.process(cleaned, on, none)
        assertEquals(TrailingAction.SEND, spoken.action)
        assertEquals("First line.\nSecond line.", spoken.text)
    }

    @Test
    fun `only a command spoken gives only the phrase back`() {
        assertEquals("Press send.", clean("Press send."))
    }

    @Test
    fun `text with no command is cleaned whole in one call`() {
        clean("Please press send the report to Anna before lunch. It is due today.")
        assertEquals(listOf("Please press send the report to Anna before lunch. It is due today."), seen)
    }

    @Test
    fun `with line breaks off a new line is left for the model as words`() {
        clean("Hello there. New line. Second part.", lineBreaks = false)
        assertEquals(listOf("Hello there. New line. Second part."), seen)
    }

    @Test
    fun `with press send and press enter off the model gets the whole text as before`() {
        clean("Ok thanks. Press send.", trailingCommands = false)
        assertEquals(listOf("Ok thanks. Press send."), seen)
    }

    @Test
    fun `a new line inside a sentence is not a command`() {
        clean("I added a new line to the file. Then I saved it.")
        assertEquals(1, seen.size)
    }

    @Test
    fun `a stretch that needs no cleanup is not sent to the model`() {
        val cleaned = clean("Sounds good. New line. Thanks a lot for the long and helpful message yesterday.", skip = { it == "Sounds good." })
        assertEquals("Sounds good.\nThanks a lot for the long and helpful message yesterday.", cleaned)
        assertEquals(listOf("Thanks a lot for the long and helpful message yesterday."), seen)
    }

    @Test
    fun `the cloud flag is kept when any stretch was cleaned there`() = runBlocking {
        var calls = 0
        val outcome = cleanKeepingCommands("One. New line. Two.", true, { false }) {
            calls++
            CleanupOutcome(it, viaCloud = calls == 2)
        }
        assertTrue(outcome.viaCloud)
        assertEquals("One.\nTwo.", outcome.text)
    }
}

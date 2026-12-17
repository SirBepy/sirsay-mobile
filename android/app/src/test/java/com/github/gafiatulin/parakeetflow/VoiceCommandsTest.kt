package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.snippets.Snippet
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetSet
import com.github.gafiatulin.parakeetflow.core.util.CommandOptions
import com.github.gafiatulin.parakeetflow.core.util.SpokenCommands
import com.github.gafiatulin.parakeetflow.core.util.TrailingAction
import com.github.gafiatulin.parakeetflow.core.util.VoiceCommands
import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceCommandsTest {

    private val on = CommandOptions(send = true, enter = true, lineBreaks = true)

    private fun trailing(text: String, options: CommandOptions = on) = VoiceCommands.trailingCommand(text, options)

    // -- press send --

    @Test
    fun `press send inside a sentence does not fire`() {
        val result = trailing("please press send the report tomorrow")
        assertEquals(TrailingAction.NONE, result.action)
        assertEquals("please press send the report tomorrow", result.text)
    }

    @Test
    fun `press send as the last words fires and is taken off`() {
        assertEquals(SpokenCommands("ok thanks", TrailingAction.SEND), trailing("ok thanks press send"))
    }

    @Test
    fun `press send with the cleanup's case and full stop fires`() {
        assertEquals(SpokenCommands("Ok thanks.", TrailingAction.SEND), trailing("Ok thanks press send."))
        assertEquals(TrailingAction.SEND, trailing("Press Send.").action)
        assertEquals(TrailingAction.SEND, trailing("PRESS SEND!").action)
    }

    @Test
    fun `the stop the cleanup gave the sentence is kept`() {
        assertEquals("Ok thanks.", trailing("Ok thanks, press send.").text)
        assertEquals("See you soon!", trailing("See you soon! Press send.").text)
        assertEquals("Ok thanks", trailing("Ok thanks, press send").text)
    }

    @Test
    fun `press sending does not fire`() {
        assertEquals(TrailingAction.NONE, trailing("I am pressing send").action)
        assertEquals(TrailingAction.NONE, trailing("press sending").action)
        assertEquals(TrailingAction.NONE, trailing("press sender").action)
    }

    @Test
    fun `the bare word send never fires`() {
        assertEquals(TrailingAction.NONE, trailing("ok thanks send").action)
        assertEquals(TrailingAction.NONE, trailing("Send.").action)
        assertEquals("ok thanks send", trailing("ok thanks send").text)
    }

    @Test
    fun `the phrase inside a longer word or a quotation does not fire`() {
        assertEquals(TrailingAction.NONE, trailing("compress send").action)
        assertEquals(TrailingAction.NONE, trailing("say \"press send\".").action)
        assertEquals(TrailingAction.NONE, trailing("say \"press send").action)
    }

    @Test
    fun `press send is ignored while its setting is off`() {
        val off = on.copy(send = false)
        val result = trailing("ok thanks press send", off)
        assertEquals(TrailingAction.NONE, result.action)
        assertEquals("ok thanks press send", result.text)
    }

    @Test
    fun `only the command is spoken`() {
        assertEquals(SpokenCommands("", TrailingAction.SEND), trailing("Press send."))
    }

    // -- press enter --

    @Test
    fun `press enter fires only at the very end and only when on`() {
        assertEquals(SpokenCommands("Hello there.", TrailingAction.ENTER), trailing("Hello there. Press enter."))
        assertEquals(TrailingAction.NONE, trailing("press enter to continue").action)
        assertEquals(TrailingAction.NONE, trailing("Hello there. Press enter.", on.copy(enter = false)).action)
    }

    @Test
    fun `send and enter do not stand in for each other`() {
        assertEquals(TrailingAction.NONE, trailing("hi press enter", on.copy(enter = false)).action)
        assertEquals(TrailingAction.ENTER, trailing("hi press enter", on.copy(send = false)).action)
    }

    // -- new line --

    @Test
    fun `new line and new paragraph become breaks`() {
        assertEquals("Hello.\nHow are you?", VoiceCommands.lineBreaks("Hello. New line. How are you?"))
        assertEquals("Hello.\n\nHow are you?", VoiceCommands.lineBreaks("Hello. New paragraph. How are you?"))
        assertEquals("Hello\nhow are you", VoiceCommands.lineBreaks("Hello, new line, how are you"))
    }

    @Test
    fun `new line inside a sentence is left alone`() {
        val text = "I added a new line to the file"
        assertEquals(text, VoiceCommands.lineBreaks(text))
        val other = "Start a new paragraph here."
        assertEquals(other, VoiceCommands.lineBreaks(other))
    }

    @Test
    fun `new line at either end of the text`() {
        assertEquals("\nHello.", VoiceCommands.lineBreaks("New line. Hello."))
        assertEquals("Done.\n", VoiceCommands.lineBreaks("Done. New line."))
    }

    // -- together --

    @Test
    fun `the three steps run in order and a snippet is not read as a command`() {
        val snippets = SnippetSet(snippets = listOf(Snippet("my sign off", "Best,\nJoe. New line. Press send")))
        val result = VoiceCommands.process("Thanks. New line. my sign off. Press send.", on, snippets)
        assertEquals(TrailingAction.SEND, result.action)
        assertEquals("Thanks.\nBest,\nJoe. New line. Press send", result.text.trimEnd('.'))
    }

    @Test
    fun `line breaks can be turned off`() {
        val result = VoiceCommands.process("Hello. New line. Bye.", on.copy(lineBreaks = false), SnippetSet())
        assertEquals("Hello. New line. Bye.", result.text)
    }
}

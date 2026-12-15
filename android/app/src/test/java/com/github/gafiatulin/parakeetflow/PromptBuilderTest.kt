package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryEntry
import com.github.gafiatulin.parakeetflow.core.model.AppContext
import com.github.gafiatulin.parakeetflow.llm.PromptBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {

    private val promptBuilder = PromptBuilder()

    @Test
    fun `prompt forbids answering the transcript`() {
        val prompt = promptBuilder.buildSystemPrompt(AppContext())
        assertTrue(prompt.contains("never answer it"))
        assertTrue(prompt.contains("ONLY the cleaned text"))
    }

    @Test
    fun `prompt contains cleanup rules`() {
        val prompt = promptBuilder.buildSystemPrompt(AppContext())
        assertTrue(prompt.contains("Fix punctuation"))
        assertTrue(prompt.contains("corrects themselves"))
        assertTrue(prompt.contains("numbered list"))
    }

    @Test
    fun `prompt forbids em dashes unless they are allowed`() {
        assertTrue(promptBuilder.buildSystemPrompt(AppContext()).contains("Never write em dashes"))
        assertFalse(promptBuilder.buildSystemPrompt(AppContext(), allowEmDashes = true).contains("em dash"))
    }

    @Test
    fun `prompt ends with the last example`() {
        val prompt = promptBuilder.buildSystemPrompt(AppContext())
        assertTrue(prompt.trimEnd().endsWith("3. Book the flight"))
    }

    @Test
    fun `the names line comes before the examples and only when there are names`() {
        val without = promptBuilder.buildSystemPrompt(AppContext())
        assertFalse(without.contains("Names and terms"))
        val with = promptBuilder.buildSystemPrompt(AppContext(), names = listOf("SirSay", "Handy"))
        assertTrue(with.contains("spell them exactly like this when they come up: SirSay, Handy."))
        assertTrue(with.indexOf("Names and terms") < with.indexOf("Examples"))
        assertTrue(with.trimEnd().endsWith("3. Book the flight"))
    }

    @Test
    fun `the glossary is applied again to what the model wrote`() {
        val glossary = Glossary(entries = listOf(GlossaryEntry("SirSay", listOf("Cersei"))))
        // The model respelled the name the glossary had already fixed.
        assertEquals(
            "Open SirSay now.",
            promptBuilder.chooseReply("open SirSay now", "Open Cersei now.", glossary)
        )
    }

    @Test
    fun `an answer or an empty reply falls back to the raw text`() {
        val glossary = Glossary(entries = listOf(GlossaryEntry("SirSay", listOf("Cersei"))))
        assertEquals("open SirSay", promptBuilder.chooseReply("open SirSay", null, glossary))
        assertEquals("open SirSay", promptBuilder.chooseReply("open SirSay", "  ", glossary))
        assertEquals(
            "yeah",
            promptBuilder.chooseReply("yeah", "Could you please clarify what you are asking? Are you looking for help?", glossary)
        )
    }

    @Test
    fun `prompt asks for a list when one is announced without ordinals`() {
        val prompt = promptBuilder.buildSystemPrompt(AppContext())
        assertTrue(prompt.contains("announces a list"))
        assertTrue(prompt.contains("- Milk\n- Eggs\n- Bread"))
    }

    @Test
    fun `short announced lists are not skipped`() {
        listOf(
            "Shopping list, milk, eggs, bread.",
            "Toto List Laundry Dishes Groceries",
            "To-do: laundry, dishes.",
            "Number 1, milk. Number 2, eggs.",
            "Buy the following: tape, glue."
        ).forEach { assertFalse(it, promptBuilder.canSkipCleanup(it)) }
    }

    @Test
    fun `transcript is wrapped in tags`() {
        assertTrue(promptBuilder.wrapTranscript("hi").contains("<transcript>\nhi\n</transcript>"))
    }

    @Test
    fun `reply to the transcript is flagged as an answer`() {
        val reply = "Could you please clarify what you're asking? For example, are you looking " +
            "for help with a specific question, topic, or need assistance in a particular area?"
        assertTrue(promptBuilder.looksLikeAnswer("Hello? How are you?", reply))
        assertTrue(promptBuilder.looksLikeAnswer("Yeah.", reply))
    }

    @Test
    fun `genuine cleanup is not flagged`() {
        assertFalse(promptBuilder.looksLikeAnswer("Hello? How are you?", "Hello, how are you?"))
        assertFalse(
            promptBuilder.looksLikeAnswer(
                "first buy milk second call mom",
                "1. Buy milk\n2. Call Mom"
            )
        )
        assertFalse(promptBuilder.looksLikeAnswer("yeah", "Yeah."))
    }

    @Test
    fun `short clean messages skip cleanup`() {
        assertTrue(promptBuilder.canSkipCleanup("Hello, how are you?"))
        assertTrue(promptBuilder.canSkipCleanup("Sounds good, see you tomorrow."))
    }

    @Test
    fun `corrections lists fillers stutters and long text are cleaned`() {
        listOf(
            "At 4. No, 5.",
            "First milk. Second bread.",
            "I mean Tuesday.",
            "The the meeting moved.",
            "I wonder if this is going to work fine today."
        ).forEach { assertFalse(it, promptBuilder.canSkipCleanup(it)) }
    }
}

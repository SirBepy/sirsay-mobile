package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.model.AppContext
import com.github.gafiatulin.parakeetflow.llm.PromptBuilder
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
    fun `prompt ends with the last example`() {
        val prompt = promptBuilder.buildSystemPrompt(AppContext())
        assertTrue(prompt.trimEnd().endsWith("3. Book the flight"))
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
}

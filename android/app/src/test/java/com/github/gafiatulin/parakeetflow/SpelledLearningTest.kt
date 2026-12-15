package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.glossary.LearnedWord
import com.github.gafiatulin.parakeetflow.llm.SpelledCorrection
import com.github.gafiatulin.parakeetflow.orchestrator.RewritePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A spoken spelling correction fixes the message and is also kept as a glossary rule. */
class SpelledLearningTest {

    @Test
    fun `the correction reports the wrong spelling and the right one`() {
        val corrected = SpelledCorrection.correct(
            "I talked to Tao yesterday. Oh, I see that you got this word wrong. The actual word is T-H-E-O."
        )
        assertEquals("I talked to Theo yesterday.", corrected.text)
        assertEquals(listOf("Tao" to "Theo"), corrected.spellings)
    }

    @Test
    fun `a spelling that was already right teaches nothing`() {
        val corrected = SpelledCorrection.correct("The package is called Zustand. That's spelled Z U S T A N D.")
        assertEquals("The package is called Zustand.", corrected.text)
        assertTrue(corrected.spellings.isEmpty())
    }

    @Test
    fun `text without a correction is returned as it was`() {
        val corrected = SpelledCorrection.correct("I never know how Wednesday is spelled.")
        assertEquals("I never know how Wednesday is spelled.", corrected.text)
        assertTrue(corrected.spellings.isEmpty())
    }

    @Test
    fun `the pair is kept as a rule that fixes the next message too`() {
        val corrected = SpelledCorrection.correct("Ping Tao. Tao's laptop is ready. The actual word is T H E O.")
        val learning = Glossary().learnPairs(corrected.spellings)
        assertEquals(listOf(LearnedWord("Theo", "Tao")), learning.learned)
        assertEquals("Ask Theo's team", learning.glossary.apply("Ask Tao's team"))
    }

    @Test
    fun `undoing a spoken rule takes it back and blocks it`() {
        var taken = emptyList<LearnedWord>()
        val preview = RewritePreview("heard") { taken = it }
        val word = LearnedWord("Theo", "Tao")
        preview.learned.value = listOf(word)
        preview.undoLearned()
        assertEquals(listOf(word), taken)
        assertTrue(preview.learned.value.isEmpty())
        // A second tap does nothing.
        taken = emptyList()
        preview.undoLearned()
        assertTrue(taken.isEmpty())
    }
}

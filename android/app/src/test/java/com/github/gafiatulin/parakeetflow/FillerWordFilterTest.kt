package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.core.util.FillerWordFilter
import org.junit.Assert.assertEquals
import org.junit.Test

class FillerWordFilterTest {

    @Test
    fun `removes simple fillers`() {
        assertEquals("I think this is great", FillerWordFilter.filter("I um think this is uh great"))
    }

    @Test
    fun `keeps words that can carry meaning`() {
        listOf(
            "I like it",
            "You know I was kind of thinking",
            "So well, that is actually right"
        ).forEach { assertEquals(it, FillerWordFilter.filter(it)) }
    }

    @Test
    fun `preserves clean text`() {
        assertEquals("This is a clean sentence.", FillerWordFilter.filter("This is a clean sentence."))
    }

    @Test
    fun `handles empty string`() {
        assertEquals("", FillerWordFilter.filter(""))
    }

    @Test
    fun `is case insensitive`() {
        assertEquals("I think this is great", FillerWordFilter.filter("UM I think UH this is ERM great"))
    }

    @Test
    fun `collapses multiple spaces`() {
        assertEquals("I think", FillerWordFilter.filter("I  um  uh  think"))
    }

    @Test
    fun `removes repeated words`() {
        assertEquals("I think this works", FillerWordFilter.filter("I I think this this works"))
    }

    @Test
    fun `cleans up spacing before punctuation`() {
        assertEquals("Hello, world.", FillerWordFilter.filter("Hello , world ."))
    }

    @Test
    fun `leading filler takes its comma with it`() {
        assertEquals("Hello there.", FillerWordFilter.filter("Um, hello there."))
        assertEquals("Hello.", FillerWordFilter.filter("Um, uh, hello."))
        assertEquals("Hello.", FillerWordFilter.filter("Um. Hello."))
    }

    @Test
    fun `filler between commas or after a sentence leaves no stray comma`() {
        assertEquals("I, think", FillerWordFilter.filter("I, um, think"))
        assertEquals("Done. Next one.", FillerWordFilter.filter("Done. Um, next one."))
    }

    @Test
    fun `punctuation away from a filler is untouched`() {
        listOf("Use a tool, e.g., adb", "Pears, etc., and milk").forEach {
            assertEquals(it, FillerWordFilter.filter(it))
        }
    }

    @Test
    fun `filler before an end mark or alone in a sentence`() {
        assertEquals("I think.", FillerWordFilter.filter("I think, um."))
        assertEquals("It works?", FillerWordFilter.filter("It works, ah?"))
        assertEquals("Hello. Bye.", FillerWordFilter.filter("Hello. Um. Bye."))
        assertEquals("Um.", FillerWordFilter.filter("Um."))
        assertEquals("iPhone died", FillerWordFilter.filter("Um, iPhone died"))
    }

    @Test
    fun `fillers in neighbouring sentences do not crash`() {
        assertEquals("Yes", FillerWordFilter.filter("Um. Um, yes"))
        assertEquals("Ready? Yes", FillerWordFilter.filter("Ready? Um. Uh, yes"))
    }

    @Test
    fun `a capital filler elsewhere does not capitalize after an abbreviation`() {
        assertEquals("Use e.g. adb. The tool", FillerWordFilter.filter("Use e.g. um adb. Um the tool"))
    }

    @Test
    fun `leading dot of a name is kept`() {
        assertEquals(".NET works", FillerWordFilter.filter(".NET works"))
    }

    @Test
    fun `handles multiple fillers in sequence`() {
        val result = FillerWordFilter.filter("um uh erm I was thinking")
        assertEquals("I was thinking", result)
    }
}

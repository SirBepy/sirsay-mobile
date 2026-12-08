package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.bubble.CardContent
import com.github.gafiatulin.parakeetflow.bubble.CardStage
import com.github.gafiatulin.parakeetflow.insertion.InsertResult
import com.github.gafiatulin.parakeetflow.insertion.splice
import com.github.gafiatulin.parakeetflow.insertion.withSpacing
import com.github.gafiatulin.parakeetflow.orchestrator.NOTICE_NO_SPEECH
import com.github.gafiatulin.parakeetflow.orchestrator.insertNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InsertTextTest {

    @Test
    fun `a second dictation is not glued to the first`() {
        assertEquals(" How are you?", withSpacing("Hello there.", "How are you?"))
        assertEquals(" and more", withSpacing("some", "and more"))
        assertEquals(" it is", withSpacing("He said \"no\"", "it is"))
    }

    @Test
    fun `no space where one would be wrong`() {
        assertEquals("Hello", withSpacing("", "Hello"))
        assertEquals("Hello", withSpacing("Hi ", "Hello"))
        assertEquals("Hello", withSpacing("Hi\n", "Hello"))
        assertEquals(", then", withSpacing("Hi", ", then"))
        assertEquals("note", withSpacing("see (", "note"))
        assertEquals("quoted", withSpacing("he said \"", "quoted"))
        assertEquals("example.com", withSpacing("me@", "example.com"))
        assertEquals("%", withSpacing("50", "%"))
        assertEquals("john.smith" to 10, splice("john.", 5, 5, "smith", spaced = false))
    }

    @Test
    fun `setting a field keeps what it already holds`() {
        assertEquals("Dear Ana, hi Bye" to 12, splice("Dear Ana, Bye", 9, 9, "hi"))
        assertEquals("one three" to 9, splice("one two", 4, 7, "three"))
        assertEquals("hi" to 2, splice("", -1, -1, "hi"))
    }

    @Test
    fun `a field with text and no known cursor is not set`() {
        assertNull(splice("Keep me", -1, -1, "hi"))
    }

    @Test
    fun `every dictation that was not typed says why`() {
        assertNull(insertNotice("hi", InsertResult.INSERTED, sensitive = false))
        assertNotNull(insertNotice("hi", InsertResult.COPIED, sensitive = false))
        assertNotNull(insertNotice("hi", InsertResult.FAILED, sensitive = true))
        assertEquals(NOTICE_NO_SPEECH, insertNotice("", InsertResult.FAILED, sensitive = false))
    }

    @Test
    fun `a notice takes over the card`() {
        assertEquals(
            CardContent(CardStage.NOTICE, "No speech heard"),
            CardContent.of("", heard = "words", raw = "words", result = "Words.", notice = "No speech heard")
        )
    }
}

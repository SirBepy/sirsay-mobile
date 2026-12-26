package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.insertion.Typed
import com.github.gafiatulin.parakeetflow.insertion.endsWithTyped
import com.github.gafiatulin.parakeetflow.insertion.markAfterTakeBack
import com.github.gafiatulin.parakeetflow.insertion.putBack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FixInPlaceTest {

    @Test
    fun `the dictation is taken out only while it is right before the cursor`() {
        assertTrue(endsWithTyped("Hi. How are you", 15, 15, " How are you"))
        assertTrue(endsWithTyped("How are you", 11, 11, "How are you"))
    }

    @Test
    fun `text the user typed after it is never taken`() {
        // Typed more after the dictation, so the dictation is no longer what ends at the cursor.
        assertFalse(endsWithTyped("Hi. How are you, Ana", 20, 20, " How are you"))
        // The cursor moved into the middle of it.
        assertFalse(endsWithTyped("Hi. How are", 11, 11, " How are you"))
        // Something is selected: an edit is under way.
        assertFalse(endsWithTyped("Hi. How are you", 4, 15, " How are you"))
        // The field was cleared or changed.
        assertFalse(endsWithTyped("", 0, 0, " How are you"))
        assertFalse(endsWithTyped("Hi. How are yoU", 15, 15, " How are you"))
        assertFalse(endsWithTyped("anything", 8, 8, ""))
    }

    @Test
    fun `the spot is marked only once the text is really gone`() {
        // Deleted as asked: the mark is what is left before the cursor.
        assertEquals("Hi.", markAfterTakeBack("Hi.", "Hi.", " How are you", shift = null))
        assertEquals("Hi.", markAfterTakeBack("Hi.", "Hi.", " How are you", shift = 12))
        // The delete did nothing: the text is still there, so it was not taken out.
        assertNull(markAfterTakeBack("Hi.", "Hi. How are you", " How are you", shift = null))
        // Text that only repeats reads the same either way; the cursor that did not move tells.
        assertNull(markAfterTakeBack("haha", "haha", "ha", shift = 0))
        assertEquals("haha", markAfterTakeBack("haha", "haha", "ha", shift = 2))
        // Something else changed: the spot is marked as it is now, so put-back checks against that.
        assertEquals("Hi", markAfterTakeBack("Hi.", "Hi", " How are you", shift = null))
    }

    @Test
    fun `saving puts the correction in and cancelling puts back exactly what was taken`() {
        val typed = Typed("chat:12:message", " I talked to Tao.")
        assertEquals("I talked to Theo." to false, putBack(typed, "  I talked to Theo. "))
        assertEquals(" I talked to Tao." to true, putBack(typed, null))
        // A correction emptied out cannot leave the field without its text.
        assertEquals(" I talked to Tao." to true, putBack(typed, "   "))
    }
}

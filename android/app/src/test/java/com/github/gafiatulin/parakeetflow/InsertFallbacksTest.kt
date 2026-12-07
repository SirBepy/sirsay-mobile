package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.insertion.InsertFallback
import com.github.gafiatulin.parakeetflow.insertion.insertFallbacks
import org.junit.Assert.assertEquals
import org.junit.Test

class InsertFallbacksTest {

    @Test
    fun `password text never goes to the clipboard`() {
        assertEquals(
            listOf(InsertFallback.SET_TEXT),
            insertFallbacks(sensitive = true, hasFocusedField = true, fieldIsEmpty = true)
        )
        assertEquals(
            emptyList<InsertFallback>(),
            insertFallbacks(sensitive = true, hasFocusedField = false, fieldIsEmpty = false)
        )
    }

    @Test
    fun `a half typed password is not overwritten`() {
        assertEquals(
            emptyList<InsertFallback>(),
            insertFallbacks(sensitive = true, hasFocusedField = true, fieldIsEmpty = false)
        )
    }

    @Test
    fun `other text is pasted first and set directly if that fails`() {
        assertEquals(
            listOf(InsertFallback.CLIPBOARD_PASTE, InsertFallback.SET_TEXT),
            insertFallbacks(sensitive = false, hasFocusedField = true, fieldIsEmpty = false)
        )
        assertEquals(
            listOf(InsertFallback.CLIPBOARD_PASTE),
            insertFallbacks(sensitive = false, hasFocusedField = false, fieldIsEmpty = false)
        )
    }
}

package com.github.gafiatulin.parakeetflow

import android.view.inputmethod.EditorInfo
import com.github.gafiatulin.parakeetflow.insertion.enterStep
import com.github.gafiatulin.parakeetflow.orchestrator.RewritePreview
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnterKeyTest {

    @Test
    fun `send uses the field's Send action`() {
        assertEquals(EditorInfo.IME_ACTION_SEND, enterStep(EditorInfo.IME_ACTION_SEND, send = true))
        // A multi-line chat box that still names Send as its action.
        val multiline = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        assertEquals(EditorInfo.IME_ACTION_SEND, enterStep(multiline, send = true))
    }

    @Test
    fun `send falls back to the Enter key when the field has no Send action`() {
        assertNull(enterStep(EditorInfo.IME_ACTION_NONE, send = true))
        assertNull(enterStep(EditorInfo.IME_ACTION_DONE, send = true))
        assertNull(enterStep(EditorInfo.IME_ACTION_SEARCH, send = true))
    }

    @Test
    fun `enter does what the keyboard's Enter key does`() {
        assertEquals(EditorInfo.IME_ACTION_SEARCH, enterStep(EditorInfo.IME_ACTION_SEARCH, send = false))
        assertEquals(EditorInfo.IME_ACTION_GO, enterStep(EditorInfo.IME_ACTION_GO, send = false))
        assertNull(enterStep(EditorInfo.IME_ACTION_NONE, send = false))
        assertNull(enterStep(EditorInfo.IME_ACTION_UNSPECIFIED, send = false))
        // The field wants Enter for a new line.
        assertNull(enterStep(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION, send = false))
    }

    @Test
    fun `a send that nobody cancels goes ahead`() = runBlocking {
        assertTrue(RewritePreview().waitToSend(20))
    }

    @Test
    fun `a cancelled send does not go ahead`() = runBlocking {
        val preview = RewritePreview()
        preview.cancelSend()
        assertFalse(preview.waitToSend(5_000))
    }
}

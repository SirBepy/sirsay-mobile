package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.orchestrator.RewritePreview
import com.github.gafiatulin.parakeetflow.service.ServiceBridge
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RewritePreviewTest {

    @Test
    fun `finished rewrite is used when the user does nothing`() = runBlocking {
        assertEquals("At 5.", RewritePreview().choose("at 4 no 5", CompletableDeferred("At 5.")))
    }

    @Test
    fun `use mine returns the raw words without waiting for the rewrite`() = runBlocking {
        val preview = RewritePreview()
        preview.useMine.complete(Unit)
        assertEquals("at 4 no 5", preview.choose("at 4 no 5", CompletableDeferred()))
    }

    @Test
    fun `use mine cancels the abandoned rewrite`() = runBlocking {
        val preview = RewritePreview()
        val rewrite = CompletableDeferred<String>()
        preview.useMine.complete(Unit)
        preview.choose("at 4 no 5", rewrite)
        assertTrue(rewrite.isCancelled)
    }

    @Test
    fun `work that is left alone runs to its end`() = runBlocking {
        var typed = false
        assertTrue(RewritePreview().unlessCancelled { typed = true })
        assertTrue(typed)
    }

    @Test
    fun `cancel stops work that is still waiting`() = runBlocking {
        val preview = RewritePreview()
        val transcript = CompletableDeferred<String>()
        var typed = false
        val finished = async(start = CoroutineStart.UNDISPATCHED) {
            preview.unlessCancelled {
                transcript.await()
                typed = true
            }
        }
        preview.cancel()
        assertFalse(withTimeout(5000) { finished.await() })
        assertFalse(typed)
    }

    @Test
    fun `cancel that arrives with the text still keeps it out of the app`() = runBlocking {
        val preview = RewritePreview()
        var typed = false
        val finished = preview.unlessCancelled {
            preview.cancel()
            if (!preview.seal()) awaitCancellation()
            typed = true
        }
        assertFalse(finished)
        assertFalse(typed)
    }

    @Test
    fun `cancel is ignored once the text is being typed`() = runBlocking {
        val preview = RewritePreview()
        val finished = preview.unlessCancelled {
            assertTrue(preview.seal())
            preview.cancel()
            yield()
        }
        assertTrue(finished)
    }

    @Test
    fun `an older dictation cannot hide a newer card`() {
        val bridge = ServiceBridge()
        val older = RewritePreview()
        val newer = RewritePreview()
        bridge.showRewritePreview(older)
        bridge.showRewritePreview(newer)

        bridge.hideRewritePreview(older)
        assertSame(newer, bridge.rewritePreview.value)

        bridge.hideRewritePreview(newer)
        assertNull(bridge.rewritePreview.value)
    }
}

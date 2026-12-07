package com.github.gafiatulin.parakeetflow

import com.github.gafiatulin.parakeetflow.orchestrator.RewritePreview
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RewritePreviewTest {

    @Test
    fun `finished rewrite is used when the user does nothing`() = runBlocking {
        val preview = RewritePreview("at 4 no 5")
        assertEquals("At 5.", preview.choose(CompletableDeferred("At 5.")))
    }

    @Test
    fun `use mine returns the raw words without waiting for the rewrite`() = runBlocking {
        val preview = RewritePreview("at 4 no 5")
        preview.useMine.complete(Unit)
        assertEquals("at 4 no 5", preview.choose(CompletableDeferred()))
    }
}

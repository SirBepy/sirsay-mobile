package com.github.gafiatulin.parakeetflow.orchestrator

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.selects.select

/** The raw transcript on screen while the rewrite runs; [useMine] completes if the user keeps it. */
class RewritePreview(val rawText: String) {
    val useMine = CompletableDeferred<Unit>()

    /** The rewrite, unless the user asks for their own words first. */
    suspend fun choose(rewrite: Deferred<String>): String = select {
        useMine.onAwait { rawText }
        rewrite.onAwait { it }
    }
}

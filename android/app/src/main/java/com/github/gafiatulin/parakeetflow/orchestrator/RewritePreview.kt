package com.github.gafiatulin.parakeetflow.orchestrator

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.selects.select

/**
 * One dictation's card from the moment recording stops. It starts with the words [heard] live,
 * [words] is null while transcribing, [result] is the finished rewrite and [useMine] completes
 * if the user keeps their own words.
 */
class RewritePreview(val heard: String = "") {
    val words = MutableStateFlow<String?>(null)
    val result = MutableStateFlow<String?>(null)
    val useMine = CompletableDeferred<Unit>()

    /** The rewrite, unless the user asks for [rawText] first, which also cancels the rewrite. */
    suspend fun choose(rawText: String, rewrite: Deferred<String>): String = select {
        useMine.onAwait {
            rewrite.cancel()
            rawText
        }
        rewrite.onAwait { it }
    }
}

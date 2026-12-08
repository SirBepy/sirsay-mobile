package com.github.gafiatulin.parakeetflow.orchestrator

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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

    private val cancelled = CompletableDeferred<Unit>()
    private var sealed = false

    /** The user gives up on this dictation; ignored once its text is on the way into the app. */
    fun cancel() {
        if (!sealed) cancelled.complete(Unit)
    }

    /** Closes the door on [cancel] right before typing. False when it was already used. */
    fun seal(): Boolean {
        sealed = !cancelled.isCompleted
        return sealed
    }

    /** Runs [work] unless the user cancels it first, and returns false if they did. */
    suspend fun unlessCancelled(work: suspend CoroutineScope.() -> Unit): Boolean = coroutineScope {
        val running = launch(block = work)
        select {
            cancelled.onAwait {
                running.cancel()
                false
            }
            running.onJoin { true }
        }
    }

    /** The rewrite, unless the user asks for [rawText] first, which also cancels the rewrite. */
    suspend fun choose(rawText: String, rewrite: Deferred<String>): String = select {
        useMine.onAwait {
            rewrite.cancel()
            rawText
        }
        rewrite.onAwait { it }
    }
}

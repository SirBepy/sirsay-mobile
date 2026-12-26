package com.github.gafiatulin.parakeetflow.orchestrator

import com.github.gafiatulin.parakeetflow.core.glossary.LearnedWord
import com.github.gafiatulin.parakeetflow.insertion.Typed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.selects.select

/**
 * One dictation's card from the moment recording stops. It starts with the words [heard] live,
 * [words] is null while transcribing, [result] is the text about to be typed (rewritten or not)
 * and [useMine] completes if the user keeps their own words.
 */
class RewritePreview(
    val heard: String = "",
    // Takes back what a spoken correction learned.
    private val takeBack: (List<LearnedWord>) -> Unit = {}
) {
    val words = MutableStateFlow<String?>(null)
    val result = MutableStateFlow<String?>(null)
    val useMine = CompletableDeferred<Unit>()

    /** The History entry of this dictation once its text is in: what the card's Fix button opens. */
    val recordId = MutableStateFlow<String?>(null)

    /** What was typed into which field, so Fix can take it back; null when it was not typed. */
    @Volatile
    var typed: Typed? = null

    /** What a spoken spelling correction in this dictation taught the glossary, offered with an Undo. */
    val learned = MutableStateFlow<List<LearnedWord>>(emptyList())

    fun undoLearned() {
        val words = learned.value
        if (words.isEmpty()) return
        learned.value = emptyList()
        takeBack(words)
    }

    /** True while a spoken "press send" waits for its last moment, with a Cancel on the card. */
    val sending = MutableStateFlow(false)
    private val sendCancelled = CompletableDeferred<Unit>()

    fun cancelSend() {
        sendCancelled.complete(Unit)
    }

    /** Waits [millis] for the user to cancel the send; true when nobody did. */
    suspend fun waitToSend(millis: Long): Boolean =
        withTimeoutOrNull(millis) { sendCancelled.await() } == null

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

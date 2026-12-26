package com.github.gafiatulin.parakeetflow.insertion

import com.github.gafiatulin.parakeetflow.orchestrator.PipelineLog
import com.github.gafiatulin.parakeetflow.orchestrator.insertNotice
import com.github.gafiatulin.parakeetflow.service.ServiceBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What goes back into the field when a Fix that took the dictation out of it ends: the corrected
 * text, or the taken text exactly as it was when the user cancels or leaves.
 */
internal fun putBack(typed: Typed, corrected: String?): Pair<String, Boolean> {
    val fixed = corrected?.trim().orEmpty()
    return if (fixed.isEmpty()) typed.text to true else fixed to false
}

/**
 * The card's Fix: the dictation leaves the field while it is corrected in the app, and the
 * corrected text goes back into the same field. Text is only taken out while the field still
 * holds exactly what was typed, so nothing the user typed is ever removed, and it only goes back
 * at the same spot; when the field or the spot does not come back, it is left on the clipboard.
 */
@Singleton
class FixInPlace @Inject constructor(
    private val textInserter: TextInserter,
    private val serviceBridge: ServiceBridge,
    private val pipelineLog: PipelineLog
) {
    private class Taken(val recordId: String, val typed: Typed, val mark: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Only touched on the main thread: the card's tap and the app's screens.
    private var taken: Taken? = null
        set(value) {
            field = value
            _takenOut.value = value?.recordId
        }

    private val _takenOut = MutableStateFlow<String?>(null)

    /** The History entry whose text is out of its field right now, for the Fix screen to say so. */
    val takenOut: StateFlow<String?> = _takenOut.asStateFlow()

    /** Takes [typed] out of its field for correcting [recordId]; false when it was left in place. */
    fun begin(recordId: String, typed: Typed?): Boolean {
        // A Fix still open from before keeps its own text: it goes back first.
        abandon()
        val mark = typed?.let(textInserter::takeBack)
        pipelineLog.add("fix: taken out of the field=${mark != null}")
        if (mark != null) taken = Taken(recordId, typed, mark)
        return mark != null
    }

    /**
     * Ends the Fix of [recordId]: [corrected] goes into the field, or with null the text that was
     * taken out goes back. False when nothing of it was taken out.
     */
    fun finish(recordId: String, corrected: String?): Boolean {
        val current = taken?.takeIf { it.recordId == recordId } ?: return false
        taken = null
        val (text, exact) = putBack(current.typed, corrected)
        scope.launch {
            val result = textInserter.typeInto(current.typed.field, current.mark, text, exact)
            pipelineLog.add("fix: put back corrected=${!exact} result=$result")
            insertNotice(text, result, sensitive = false)?.let(serviceBridge::showNotice)
        }
        return true
    }

    /** The user left the Fix screen without saving or cancelling: the text goes back as it was. */
    fun abandon() {
        taken?.let { finish(it.recordId, null) }
    }
}

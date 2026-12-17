package com.github.gafiatulin.parakeetflow.insertion

import android.view.inputmethod.EditorInfo

/**
 * What to do for a spoken "press enter" or "press send" in a field with [imeOptions]: the editor
 * action to perform, or null to press the Enter key.
 *
 * Send uses the field's Send action when it has one, and the Enter key otherwise. Enter does what the
 * keyboard's Enter key would: the field's action (Go, Search, Done...), or a plain Enter key when the
 * field has none or wants Enter to start a new line.
 */
internal fun enterStep(imeOptions: Int, send: Boolean): Int? {
    val action = imeOptions and EditorInfo.IME_MASK_ACTION
    if (send) return if (action == EditorInfo.IME_ACTION_SEND) action else null
    val wantsNewLine = imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
    return when {
        wantsNewLine -> null
        action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED -> null
        else -> action
    }
}

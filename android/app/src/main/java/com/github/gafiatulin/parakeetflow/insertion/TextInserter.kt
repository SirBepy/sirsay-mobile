package com.github.gafiatulin.parakeetflow.insertion

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import com.github.gafiatulin.parakeetflow.service.ServiceBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

internal enum class InsertFallback { CLIPBOARD_PASTE, SET_TEXT }

/** [COPIED] means nothing was typed, but the text is on the clipboard to paste by hand. */
enum class InsertResult { INSERTED, COPIED, FAILED }

/** The exact [text] a dictation typed, spacing included, and the [field] it went into. */
data class Typed(val field: String, val text: String)

/** [typed] is set only when the text went in through the keyboard connection, the one Fix can undo. */
class Insertion(val result: InsertResult, val typed: Typed? = null)

/**
 * True when [typed] sits right before the cursor, with nothing selected. [before] is the text
 * before the cursor (the field's surrounding text up to [selectionStart]).
 */
internal fun endsWithTyped(before: CharSequence, selectionStart: Int, selectionEnd: Int, typed: String): Boolean =
    typed.isNotEmpty() && selectionStart == selectionEnd && selectionStart in typed.length..before.length &&
        before.subSequence(selectionStart - typed.length, selectionStart).toString() == typed

/** How much of the text on each side of the cursor marks the spot a Fix took its text from. */
internal const val MARK_LENGTH = 40

/** The spot a Fix took its text from: the text right [before] and [after] the cursor. */
data class Spot(val before: String, val after: String)

/**
 * The text before the cursor once [typed] was deleted, or null when the delete did not happen.
 * [expected] is what was before the cursor without [typed] and [now] what is there, both cut to
 * [MARK_LENGTH]. [shift] is how far the cursor moved back, when the field says where it is: it
 * tells a delete that did nothing from text that only repeats ("ha" after "haha").
 */
internal fun markAfterTakeBack(expected: String, now: String, typed: String, shift: Int?): String? = when {
    shift == 0 -> null
    shift != null -> now
    now == expected -> now
    now.endsWith(typed) -> null
    else -> now
}

/**
 * What to try once the input connection is unavailable. Password text never touches the clipboard,
 * and it is only set into an empty field: a filled one shows dots, so its content cannot be kept.
 */
internal fun insertFallbacks(
    sensitive: Boolean,
    hasFocusedField: Boolean,
    fieldIsEmpty: Boolean
): List<InsertFallback> =
    buildList {
        if (!sensitive) add(InsertFallback.CLIPBOARD_PASTE)
        if (hasFocusedField && (!sensitive || fieldIsEmpty)) add(InsertFallback.SET_TEXT)
    }

private const val NO_SPACE_BEFORE = ".,!?;:)]}%"
private const val NO_SPACE_AFTER = "([{<“‘/@#"
private const val STRAIGHT_QUOTES = "\"'"

/** [text] with a leading space when it would otherwise stick to [before], the text left of the cursor. */
internal fun withSpacing(before: String, text: String): String {
    val last = before.lastOrNull() ?: return text
    val first = text.firstOrNull() ?: return text
    if (last.isWhitespace() || first.isWhitespace()) return text
    if (first in NO_SPACE_BEFORE || last in NO_SPACE_AFTER) return text
    // A straight quote at the start or after a space opens a quotation.
    if (last in STRAIGHT_QUOTES && before.dropLast(1).lastOrNull()?.isWhitespace() != false) return text
    return " $text"
}

/**
 * The field's new content with [text] at the selection, and where the cursor goes. Null when the
 * field has content but no known cursor, because setting it would then replace the lot.
 */
internal fun splice(
    existing: String,
    start: Int,
    end: Int,
    text: String,
    spaced: Boolean = true
): Pair<String, Int>? {
    if (existing.isEmpty()) return text to text.length
    if (start !in 0..existing.length || end !in 0..existing.length) return null
    val head = existing.substring(0, minOf(start, end))
    val typed = if (spaced) withSpacing(head, text) else text
    return (head + typed + existing.substring(maxOf(start, end))) to head.length + typed.length
}

/** Passwords and addresses are typed exactly as dictated: a space would break them. */
internal fun takesExactText(inputType: Int): Boolean =
    when (inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)) {
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD -> true
        else -> false
    }

/**
 * Inserts processed text into the currently focused text field.
 *
 * Strategy:
 * 1. Commit through the accessibility input connection (Android 13+).
 * 2. Fall back to clipboard paste via `ACTION_PASTE`, restoring the clipboard afterwards.
 *    Skipped for passwords.
 * 3. Fall back to `ACTION_SET_TEXT`, keeping what the field already holds.
 * 4. Leave the text on the clipboard. Skipped for passwords.
 */
@Singleton
class TextInserter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val serviceBridge: ServiceBridge
) {
    companion object {
        private const val TAG = "TextInserter"
        private const val CLIPBOARD_RESTORE_DELAY_MS = 500L
        // The app the text went into comes back in well under a second once SirSay steps aside.
        private const val FIELD_RETURN_MS = 5000L
        private const val FIELD_POLL_MS = 100L
    }

    private val clipboard
        get() = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    /**
     * Inserts [text] into the currently focused text field.
     *
     * @param sensitive the text was dictated into a password field.
     */
    fun insert(text: String, sensitive: Boolean): Insertion {
        if (text.isEmpty()) return Insertion(InsertResult.FAILED)

        val service = serviceBridge.accessibilityService
        if (service == null) {
            Log.w(TAG, "Accessibility service unavailable, cannot insert text")
            return Insertion(if (sensitive) InsertResult.FAILED else leaveOnClipboard(text))
        }

        // No clipboard, so no "Copied to clipboard" popup.
        val field = service.focusedFieldKey()
        commitViaInputMethod(service, text, sensitive)?.let { committed ->
            // Password text is never offered to Fix, which could leave it on the clipboard.
            val typed = if (sensitive) null else field?.let { Typed(it, committed) }
            return Insertion(InsertResult.INSERTED, typed)
        }
        return Insertion(insertIntoFocusedNode(service, text, sensitive))
    }

    /**
     * Deletes [typed] from its field, but only while that field has the keyboard and still holds
     * exactly that text right before the cursor. Returns the spot for [typeInto], or null with
     * nothing touched.
     */
    fun takeBack(typed: Typed): Spot? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val service = serviceBridge.accessibilityService ?: return null
        if (service.focusedFieldKey() != typed.field) return null
        val connection = service.inputMethod?.currentInputConnection ?: return null
        return try {
            val was = textAround(connection, typed.text.length + MARK_LENGTH) ?: return null
            if (!endsWithTyped(was.before, was.before.length, was.before.length, typed.text)) return null
            val expected = was.before.dropLast(typed.text.length).takeLast(MARK_LENGTH)
            connection.deleteSurroundingText(typed.text.length, 0)
            // A delete over this connection reports nothing back, so the field is read again. When
            // that read fails, the spot check in typeInto still keeps the user's text safe.
            val now = textAround(connection, MARK_LENGTH)
            val shift = if (was.cursor != null && now?.cursor != null) was.cursor - now.cursor else null
            val before = markAfterTakeBack(expected, now?.before ?: expected, typed.text, shift) ?: return null
            Spot(before, now?.after ?: was.after)
        } catch (e: Exception) {
            Log.w(TAG, "Could not take the text back", e)
            null
        }
    }

    /**
     * Types [text] into [field] once it has the keyboard again, after the user left it for the
     * Fix screen, but only with the cursor back at [spot], where it was taken from. [exact]
     * puts back what was taken out as it was, with no space added. Anywhere else, or when the
     * field does not come back in time, the text is left on the clipboard instead.
     */
    suspend fun typeInto(field: String, spot: Spot, text: String, exact: Boolean): InsertResult {
        if (text.isEmpty()) return InsertResult.FAILED
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return leaveOnClipboard(text)
        val deadline = SystemClock.uptimeMillis() + FIELD_RETURN_MS
        // Seen twice in a row, so the field has settled with the keyboard and is not just passing.
        var seen = 0
        while (seen < 2) {
            seen = if (serviceBridge.accessibilityService?.focusedFieldKey() == field) seen + 1 else 0
            if (seen < 2) {
                if (SystemClock.uptimeMillis() > deadline) return leaveOnClipboard(text)
                delay(FIELD_POLL_MS)
            }
        }
        val service = serviceBridge.accessibilityService ?: return leaveOnClipboard(text)
        val connection = service.inputMethod?.currentInputConnection ?: return leaveOnClipboard(text)
        return try {
            // A field without an id shares its key with the app's other fields, so the text around
            // the cursor proves it is the same spot with nothing selected: a commit anywhere else
            // could replace the user's text.
            val here = textAround(connection, MARK_LENGTH) ?: return leaveOnClipboard(text)
            if (Spot(here.before, here.after) != spot) return leaveOnClipboard(text)
            val committed = commitViaInputMethod(service, text, sensitive = exact)
                ?: return leaveOnClipboard(text)
            val landed = textAround(connection, committed.length)?.before
            if (landed != null && !landed.endsWith(committed)) leaveOnClipboard(text) else InsertResult.INSERTED
        } catch (e: Exception) {
            Log.w(TAG, "Could not put the text back", e)
            leaveOnClipboard(text)
        }
    }

    /** [cursor] is where the cursor is in the whole field, null when the field does not say. */
    private class Around(val before: String, val after: String, val cursor: Int?)

    /**
     * The text around the cursor: at most [length] before it and [MARK_LENGTH] after it. Null with
     * a selection or no answer.
     */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun textAround(connection: InputMethod.AccessibilityInputConnection, length: Int): Around? {
        val around = connection.getSurroundingText(length, MARK_LENGTH, 0) ?: return null
        val start = around.selectionStart
        if (start != around.selectionEnd || start !in 0..around.text.length) return null
        return Around(
            before = around.text.subSequence(0, start).toString(),
            after = around.text.subSequence(start, around.text.length).toString(),
            cursor = around.offset.takeIf { it >= 0 }?.plus(start)
        )
    }

    private fun insertIntoFocusedNode(service: AccessibilityService, text: String, sensitive: Boolean): InsertResult {
        var secret = sensitive
        return try {
            val node = service.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            // Focus may have moved onto a password field since the words were spoken.
            secret = sensitive || node?.isPassword == true
            if (insertIntoNode(node, text, secret)) {
                InsertResult.INSERTED
            } else if (secret) {
                InsertResult.FAILED
            } else {
                leaveOnClipboard(text)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error inserting text", e)
            if (secret) InsertResult.FAILED else leaveOnClipboard(text)
        }
    }

    private fun insertIntoNode(node: AccessibilityNodeInfo?, text: String, secret: Boolean): Boolean {
        val existing = node?.takeUnless { it.isShowingHintText }?.text?.toString().orEmpty()
        val start = node?.textSelectionStart ?: -1
        val end = node?.textSelectionEnd ?: -1
        val exact = node == null || takesExactText(node.inputType)
        // Read before the paste overwrites it.
        val previousClip = if (secret || node == null) null else runCatching { clipboard.primaryClip }.getOrNull()
        val inserted = insertFallbacks(secret, node != null, existing.isEmpty()).any { fallback ->
            node != null && when (fallback) {
                InsertFallback.CLIPBOARD_PASTE -> {
                    val before = existing.take(minOf(start, end).coerceAtLeast(0))
                    pasteViaClipboard(if (exact) text else withSpacing(before, text), node)
                }
                InsertFallback.SET_TEXT ->
                    splice(existing, start, end, text, spaced = !exact)?.let { (content, cursor) ->
                        setText(node, content, cursor)
                    } == true
            }
        }
        // Restored only once the text is in: otherwise the dictation has to stay copied.
        if (inserted) previousClip?.let(::restoreLater)
        return inserted
    }

    private fun setText(node: AccessibilityNodeInfo, content: String, cursor: Int): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, content)
        }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
        // Setting the text moves the cursor, so it is put back behind what was dictated.
        node.performAction(
            AccessibilityNodeInfo.ACTION_SET_SELECTION,
            Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
            }
        )
        return true
    }

    /**
     * Types at the cursor like a keyboard does (Android 13 and up). Returns what was typed,
     * spacing included, or null when nothing was. [sensitive] types [text] exactly as it is.
     */
    private fun commitViaInputMethod(
        service: AccessibilityService,
        text: String,
        sensitive: Boolean
    ): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val inputMethod = service.inputMethod ?: return null
        if (!inputMethod.currentInputStarted) return null
        // A TYPE_NULL field may silently ignore committed text, and a commit reports nothing back.
        val editor = inputMethod.currentInputEditorInfo ?: return null
        if (editor.inputType == InputType.TYPE_NULL) return null
        val connection = inputMethod.currentInputConnection ?: return null
        return try {
            // The field is not even read when the text must stay exact.
            val before = if (sensitive || takesExactText(editor.inputType)) {
                ""
            } else {
                runCatching {
                    connection.getSurroundingText(2, 0, 0)?.let {
                        it.text.take(it.selectionStart.coerceAtLeast(0)).toString()
                    }
                }.getOrNull().orEmpty()
            }
            val typed = withSpacing(before, text)
            connection.commitText(typed, 1, null)
            Log.d(TAG, "Text inserted via input connection")
            typed
        } catch (e: Exception) {
            Log.w(TAG, "Input connection commit failed", e)
            null
        }
    }

    private fun pasteViaClipboard(text: String, node: AccessibilityNodeInfo): Boolean {
        clipboard.setPrimaryClip(ClipData.newPlainText("sirsay_dictation", text))
        val pasted = try {
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (e: Exception) {
            Log.e(TAG, "Paste action failed", e)
            false
        }
        if (pasted) Log.d(TAG, "Text inserted via clipboard paste")
        return pasted
    }

    private fun restoreLater(clip: ClipData) {
        // The delay lets a paste complete first.
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                clipboard.setPrimaryClip(clip)
            } catch (e: Exception) {
                Log.w(TAG, "Could not restore previous clipboard", e)
            }
        }, CLIPBOARD_RESTORE_DELAY_MS)
    }

    private fun leaveOnClipboard(text: String): InsertResult = try {
        clipboard.setPrimaryClip(ClipData.newPlainText("sirsay_dictation", text))
        Log.w(TAG, "Nothing typed, text left on the clipboard")
        InsertResult.COPIED
    } catch (e: Exception) {
        Log.e(TAG, "Could not copy the text", e)
        InsertResult.FAILED
    }
}

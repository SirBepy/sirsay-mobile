package com.github.gafiatulin.parakeetflow.insertion

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.github.gafiatulin.parakeetflow.service.ServiceBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

internal enum class InsertFallback { CLIPBOARD_PASTE, SET_TEXT }

/**
 * What to try once the input connection is unavailable. Password text never touches the clipboard,
 * and it is only set into an empty field: setting replaces what is there, hidden behind dots.
 */
internal fun insertFallbacks(
    sensitive: Boolean,
    hasFocusedField: Boolean,
    fieldIsEmpty: Boolean
): List<InsertFallback> =
    buildList {
        // With no field the paste fails; the text stays copied only if there was no clip to restore.
        if (!sensitive) add(InsertFallback.CLIPBOARD_PASTE)
        if (hasFocusedField && (!sensitive || fieldIsEmpty)) add(InsertFallback.SET_TEXT)
    }

/**
 * Inserts processed text into the currently focused text field.
 *
 * Strategy:
 * 1. Commit through the accessibility input connection (Android 13+).
 * 2. Fall back to clipboard paste via `ACTION_PASTE`, restoring the clipboard afterwards.
 *    Skipped for passwords.
 * 3. Fall back to `ACTION_SET_TEXT`.
 */
@Singleton
class TextInserter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val serviceBridge: ServiceBridge
) {
    companion object {
        private const val TAG = "TextInserter"
        private const val CLIPBOARD_RESTORE_DELAY_MS = 500L
    }

    /**
     * Inserts [text] into the currently focused text field.
     *
     * @param sensitive the text was dictated into a password field.
     * @return `true` if the text was successfully inserted.
     */
    fun insert(text: String, sensitive: Boolean): Boolean {
        if (text.isEmpty()) return false

        val service = serviceBridge.accessibilityService
        if (service == null) {
            Log.w(TAG, "Accessibility service unavailable, cannot insert text")
            return false
        }

        // No clipboard, so no "Copied to clipboard" popup.
        if (commitViaInputMethod(service, text)) return true

        var secret = sensitive
        var focusedNode: AccessibilityNodeInfo? = null
        return try {
            focusedNode = service.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            // Focus may have moved onto a password field since the words were spoken.
            secret = sensitive || focusedNode?.isPassword == true
            val empty = focusedNode?.let { it.isShowingHintText || it.text.isNullOrEmpty() } == true
            insertFallbacks(secret, focusedNode != null, empty).any { fallback ->
                when (fallback) {
                    // Inserts at the cursor without reading the existing text.
                    InsertFallback.CLIPBOARD_PASTE -> pasteViaClipboard(text, focusedNode)
                    InsertFallback.SET_TEXT -> focusedNode?.let { setText(it, text) } == true
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error inserting text", e)
            !secret && pasteViaClipboard(text, focusedNode)
        }
    }

    private fun setText(node: AccessibilityNodeInfo, text: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** Types at the cursor like a keyboard does (Android 13 and up). */
    private fun commitViaInputMethod(service: AccessibilityService, text: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val inputMethod = service.inputMethod ?: return false
        if (!inputMethod.currentInputStarted) return false
        // A TYPE_NULL field may silently ignore committed text, and a commit reports nothing back.
        val editor = inputMethod.currentInputEditorInfo ?: return false
        if (editor.inputType == InputType.TYPE_NULL) return false
        val connection = inputMethod.currentInputConnection ?: return false
        return try {
            connection.commitText(text, 1, null)
            Log.d(TAG, "Text inserted via input connection")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Input connection commit failed", e)
            false
        }
    }

    private fun pasteViaClipboard(text: String, focusedNode: AccessibilityNodeInfo?): Boolean {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        // Save previous clipboard content
        val previousClip = try {
            clipboard.primaryClip
        } catch (e: Exception) {
            Log.w(TAG, "Could not read previous clipboard", e)
            null
        }

        // Set our text to clipboard
        clipboard.setPrimaryClip(ClipData.newPlainText("sirsay_dictation", text))

        // Attempt to paste via accessibility
        val pasted = try {
            focusedNode?.performAction(AccessibilityNodeInfo.ACTION_PASTE) ?: false
        } catch (e: Exception) {
            Log.e(TAG, "Paste action failed", e)
            false
        }


        // Restore previous clipboard after a delay to ensure paste completes
        if (previousClip != null) {
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    clipboard.setPrimaryClip(previousClip)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not restore previous clipboard", e)
                }
            }, CLIPBOARD_RESTORE_DELAY_MS)
        }

        if (pasted) {
            Log.d(TAG, "Text inserted via clipboard paste")
        } else {
            Log.w(TAG, "Clipboard paste failed — text is on clipboard for manual paste")
        }

        return pasted
    }
}

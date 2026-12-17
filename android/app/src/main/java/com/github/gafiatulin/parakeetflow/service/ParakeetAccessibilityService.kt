package com.github.gafiatulin.parakeetflow.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.github.gafiatulin.parakeetflow.core.preferences.PreferencesDataStore
import com.github.gafiatulin.parakeetflow.insertion.enterStep
import com.github.gafiatulin.parakeetflow.model.ModelManager
import com.github.gafiatulin.parakeetflow.orchestrator.PipelineLog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Until setup is finished the bubble cannot show or transcribe, so nothing is loaded. */
internal fun loadsAtStart(
    enabled: Boolean,
    micGranted: Boolean,
    overlayGranted: Boolean,
    speechModelReady: Boolean
) = enabled && micGranted && overlayGranted && speechModelReady

@AndroidEntryPoint
class ParakeetAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ParakeetA11yService"
    }

    @Inject lateinit var serviceBridge: ServiceBridge
    @Inject lateinit var preferencesDataStore: PreferencesDataStore
    @Inject lateinit var modelManager: ModelManager
    @Inject lateinit var pipelineLog: PipelineLog

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceBridge.accessibilityService = this

        serviceInfo = serviceInfo.apply {
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            eventTypes = AccessibilityEvent.TYPE_VIEW_FOCUSED or
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            flags = flags or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            notificationTimeout = 100
            // Lets TextInserter type into the field without touching the clipboard.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                flags = flags or AccessibilityServiceInfo.FLAG_INPUT_METHOD_EDITOR
            }
        }

        Log.i(TAG, "Accessibility service connected")
        startListeningIfWanted()
    }

    /**
     * Android connects this service after a restart (once the phone is first unlocked) and
     * after an app update, so listening can start without the app being opened.
     */
    private fun startListeningIfWanted() = scope.launch {
        val wanted = loadsAtStart(
            enabled = preferencesDataStore.settings.first().loadAtStart,
            micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
            overlayGranted = Settings.canDrawOverlays(this@ParakeetAccessibilityService),
            speechModelReady = modelManager.isAsrModelReady(modelManager.selectedAsrModel.value)
        )
        pipelineLog.add("accessibility connected, load at start=$wanted")
        if (!wanted) return@launch
        // Not startForegroundService: if Android then refused the foreground notification,
        // the app would crash and take this accessibility service with it.
        runCatching {
            startService(
                Intent(this@ParakeetAccessibilityService, DictationService::class.java)
                    .setAction(DictationService.ACTION_START)
            )
        }.onFailure { pipelineLog.add("load at start refused ${it.javaClass.simpleName}") }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                checkForTextFieldFocus()
            }
        }
    }

    private fun checkForTextFieldFocus() {
        try {
            val root = rootInActiveWindow ?: run {
                Log.d(TAG, "No active window root")
                serviceBridge.updateTextFieldFocused(false)
                return
            }
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            val isTextField = focused != null && focused.isEditable
            val nodeId = if (isTextField) {
                "${focused.className}@${focused.windowId}:${focused.viewIdResourceName.orEmpty()}"
            } else ""
            Log.d(TAG, "Text field focused: $isTextField (node: $nodeId)")
            serviceBridge.updateTextFieldFocused(isTextField, nodeId)
        } catch (e: Exception) {
            Log.w(TAG, "Focus check failed", e)
        }
    }

    /**
     * Names the field that has the keyboard, so a delayed key press can tell the user moved to
     * another one. Null when no field is being typed into.
     */
    fun focusedFieldKey(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val method = inputMethod?.takeIf { it.currentInputStarted } ?: return null
        val editor = method.currentInputEditorInfo ?: return null
        return "${editor.packageName}:${editor.fieldId}:${editor.fieldName}"
    }

    /**
     * Presses Enter in the field that has the keyboard, or its Send action when [send] is set
     * (see [enterStep]). False when nothing could be pressed.
     */
    fun pressEnter(send: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val method = inputMethod?.takeIf { it.currentInputStarted } ?: return false
        val editor = method.currentInputEditorInfo ?: return false
        val connection = method.currentInputConnection ?: return false
        return try {
            val action = enterStep(editor.imeOptions, send)
            // The accessibility connection reports nothing back, so a press that raised no error counts.
            if (action != null) {
                connection.performEditorAction(action)
            } else {
                connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Enter press failed", e)
            false
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "Accessibility service interrupted")
    }

    override fun onDestroy() {
        scope.cancel()
        serviceBridge.accessibilityService = null
        serviceBridge.updateTextFieldFocused(false)
        Log.i(TAG, "Accessibility service destroyed")
        super.onDestroy()
    }
}

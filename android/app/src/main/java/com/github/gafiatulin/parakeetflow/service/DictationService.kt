package com.github.gafiatulin.parakeetflow.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationCompat
import com.github.gafiatulin.parakeetflow.MainActivity
import com.github.gafiatulin.parakeetflow.R
import com.github.gafiatulin.parakeetflow.bubble.BubbleOverlayManager
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import com.github.gafiatulin.parakeetflow.core.preferences.PreferencesDataStore
import com.github.gafiatulin.parakeetflow.orchestrator.DictationOrchestrator
import com.github.gafiatulin.parakeetflow.orchestrator.PipelineLog
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Reload and refresh only update a service that is already running. */
internal fun startsListening(action: String?, running: Boolean) =
    running || (action != DictationService.ACTION_RELOAD && action != DictationService.ACTION_REFRESH_BUBBLE)

/** A recording or the text it is turning into keeps the bubble, whatever else is on screen. */
internal fun pipelineActive(phase: AppPhase) =
    phase == AppPhase.RECORDING || phase == AppPhase.PAUSED ||
        phase == AppPhase.PROCESSING || phase == AppPhase.INSERTING

/**
 * SirSay's Fix dialog keeps the bubble away, since with the keyboard up the dialog's Save sits
 * where the bubble is and a tap meant for Save would start a recording.
 */
internal fun bubbleStepsAside(fixDialogOpen: Boolean, phase: AppPhase) =
    fixDialogOpen && !pipelineActive(phase)

@AndroidEntryPoint
class DictationService : Service() {

    companion object {
        private const val TAG = "DictationService"
        const val CHANNEL_ID = "dictation_channel"
        const val NOTIFICATION_ID = 1
        const val ACTION_START = "com.github.gafiatulin.parakeetflow.START"
        const val ACTION_STOP = "com.github.gafiatulin.parakeetflow.STOP"
        const val ACTION_TOGGLE_RECORDING = "com.github.gafiatulin.parakeetflow.TOGGLE"
        const val ACTION_RELOAD = "com.github.gafiatulin.parakeetflow.RELOAD"
        const val ACTION_REFRESH_BUBBLE = "com.github.gafiatulin.parakeetflow.REFRESH_BUBBLE"
    }

    @Inject lateinit var orchestrator: DictationOrchestrator
    @Inject lateinit var serviceBridge: ServiceBridge
    @Inject lateinit var bubbleOverlayManager: BubbleOverlayManager
    @Inject lateinit var preferencesDataStore: PreferencesDataStore
    @Inject lateinit var pipelineLog: PipelineLog

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var dismissedByUser = false
    private var lastFocusedNodeClass: String? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        observePhaseChanges()
        observeTextFieldFocus()
        observeRewritePreview()
        observeLiveWords()
        observeNotices()
        Log.i(TAG, "DictationService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Editing a setting while stopped must not switch listening on. Both actions arrive
        // through startService, so no foreground notification is owed for them.
        if (!startsListening(intent?.action, serviceBridge.running.value)) {
            serviceScope.cancel() // before the phase collector can post a notification
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // Always ensure foreground notification is up to satisfy the system
        try {
            startForegroundWithNotification()
        } catch (e: Exception) {
            // Android can refuse a microphone service started from the background. A crash
            // would also switch the accessibility service off, so give up on listening.
            Log.e(TAG, "Foreground start refused", e)
            pipelineLog.add("foreground start refused ${e.javaClass.simpleName}")
            serviceScope.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        serviceBridge.updateRunning(intent?.action != ACTION_STOP)

        when (intent?.action) {
            ACTION_START -> {
                Log.i(TAG, "Starting foreground service")
                initializeEngine()
                dismissedByUser = false
                if (serviceBridge.textFieldFocused.value) {
                    showBubble()
                }
            }
            ACTION_STOP -> {
                Log.i(TAG, "Stopping foreground service")
                orchestrator.cancelRecording()
                bubbleOverlayManager.dismiss()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_TOGGLE_RECORDING -> {
                Log.d(TAG, "Toggle bubble")
                dismissedByUser = false
                showBubble()
            }
            ACTION_RELOAD -> {
                Log.i(TAG, "Reloading engine with new settings")
                orchestrator.cancelRecording()
                initializeEngine(force = true)
            }
            ACTION_REFRESH_BUBBLE -> {
                // Re-show with the latest appearance settings without reloading ASR.
                if (bubbleOverlayManager.isShowing) {
                    bubbleOverlayManager.dismiss()
                    showBubble()
                }
            }
            else -> {
                Log.w(TAG, "Unknown action: ${intent?.action}")
            }
        }
        return START_NOT_STICKY
    }

    private fun initializeEngine(force: Boolean = false) {
        serviceScope.launch {
            val success = orchestrator.initializeEngine(force)
            if (!success) {
                Log.e(TAG, "ASR engine initialization failed -- transcription will attempt lazy init")
            }
        }
    }

    private fun showBubble() {
        if (bubbleOverlayManager.isShowing) {
            Log.d(TAG, "showBubble: already showing, skipping")
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Log.w(TAG, "showBubble: overlay permission not granted, skipping")
            return
        }
        if (stepsAside()) {
            Log.d(TAG, "showBubble: Fix dialog open, skipping")
            return
        }
        Log.d(TAG, "showBubble: showing bubble")

        serviceScope.launch {
            val settings = preferencesDataStore.settings.first()
            // The dialog can open while the settings are read.
            if (stepsAside()) return@launch
            bubbleOverlayManager.show(
                context = this@DictationService,
                initialPosition = settings.bubblePosition,
                bubbleSizeDp = settings.bubbleSizeDp,
                colors = settings.bubbleColors,
                bubbleOpacity = settings.bubbleOpacity,
                controlsBeside = settings.bubbleControlsBeside,
                hapticFeedback = settings.hapticFeedback,
                liveWordsOneLine = settings.liveWordsOneLine,
                onTap = { orchestrator.toggleRecording() },
                onHoldStart = { orchestrator.startRecording() },
                onHoldEnd = { orchestrator.stopRecordingAndProcess() },
                onDismiss = {
                    orchestrator.cancelRecording()
                    bubbleOverlayManager.dismiss()
                    dismissedByUser = true
                },
                onPositionChanged = { pos ->
                    serviceScope.launch {
                        preferencesDataStore.setBubblePosition(pos)
                    }
                },
                onCancel = { orchestrator.cancelRecording() },
                onPauseResume = {
                    if (serviceBridge.phase.value == AppPhase.PAUSED) {
                        orchestrator.resumeRecording()
                    } else {
                        orchestrator.pauseRecording()
                    }
                }
            )
        }
    }

    private fun stepsAside() = bubbleStepsAside(serviceBridge.fixDialogOpen.value, serviceBridge.phase.value)

    private fun hideIfSteppingAside() {
        if (bubbleOverlayManager.isShowing && stepsAside()) {
            Log.d(TAG, "Fix dialog open, hiding bubble")
            bubbleOverlayManager.dismiss()
        }
    }

    private fun observeTextFieldFocus() {
        serviceScope.launch {
            var wasOpen = false
            serviceBridge.fixDialogOpen.collect { open ->
                val closed = wasOpen && !open
                wasOpen = open
                if (open) {
                    hideIfSteppingAside()
                } else if (closed && serviceBridge.textFieldFocused.value && !dismissedByUser) {
                    // Back in a field (Save returns to the app the text came from): the focus
                    // event may have come while the dialog was still open.
                    showBubble()
                }
            }
        }
        serviceScope.launch {
            serviceBridge.textFieldFocusEvent.collect { nodeId ->
                Log.d(TAG, "Focus event: node=$nodeId, dismissed=$dismissedByUser, last=$lastFocusedNodeClass")
                if (dismissedByUser && nodeId == lastFocusedNodeClass) {
                    return@collect
                }
                dismissedByUser = false
                lastFocusedNodeClass = nodeId
                showBubble()
            }
        }
        serviceScope.launch {
            serviceBridge.textFieldFocused.collect { focused ->
                if (!focused && bubbleOverlayManager.isShowing) {
                    if (pipelineActive(serviceBridge.phase.value)) {
                        Log.d(TAG, "Focus lost but pipeline active, keeping bubble")
                        return@collect
                    }
                    val lingering = preferencesDataStore.settings.first().lingeringBubble
                    if (!lingering) {
                        Log.d(TAG, "No text field focused, hiding bubble")
                        bubbleOverlayManager.dismiss()
                    }
                }
            }
        }
    }

    private fun observeRewritePreview() {
        serviceScope.launch {
            serviceBridge.rewritePreview.collect { preview ->
                if (preview == null) {
                    bubbleOverlayManager.hideRewriteCard()
                } else {
                    bubbleOverlayManager.showRewriteCard(preview)
                }
            }
        }
    }

    private fun observeLiveWords() {
        serviceScope.launch {
            serviceBridge.liveWords.collect { bubbleOverlayManager.setLiveWords(it) }
        }
    }

    private fun observeNotices() {
        serviceScope.launch {
            serviceBridge.notices.collect { message ->
                // Without a bubble there is nothing to hang the card on.
                if (!bubbleOverlayManager.showNotice(message)) {
                    Toast.makeText(this@DictationService, message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun observePhaseChanges() {
        serviceScope.launch {
            serviceBridge.phase.collect { phase ->
                bubbleOverlayManager.updatePhase(phase)
                // A recording kept the bubble over the open Fix dialog; once it is done, it goes.
                hideIfSteppingAside()

                val text = when (phase) {
                    AppPhase.IDLE -> "SirSay ready"
                    AppPhase.RECORDING -> "Recording..."
                    AppPhase.PAUSED -> "Paused"
                    AppPhase.PROCESSING -> "Processing..."
                    AppPhase.INSERTING -> "Inserting text..."
                    AppPhase.ERROR -> "Error occurred"
                }
                val manager = getSystemService(NotificationManager::class.java)
                manager.notify(NOTIFICATION_ID, buildNotification(text))
            }
        }
    }

    private fun startForegroundWithNotification() {
        val notification = buildNotification("SirSay ready")
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasMicPermission) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(text: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DictationService::class.java).apply {
                action = ACTION_TOGGLE_RECORDING
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, DictationService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val historyIntent = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("navigate_to", "history")
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .addAction(
                android.R.drawable.ic_btn_speak_now,
                "Show",
                showIntent
            )
            .addAction(
                android.R.drawable.ic_menu_recent_history,
                "History",
                historyIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Stop",
                stopIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Dictation",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows when SirSay is active and listening"
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        Log.i(TAG, "DictationService destroyed")
        serviceBridge.updateRunning(false)
        bubbleOverlayManager.dismiss()
        serviceScope.cancel()
        orchestrator.release()
        super.onDestroy()
    }
}

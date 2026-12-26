package com.github.gafiatulin.parakeetflow.bubble

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.github.gafiatulin.parakeetflow.MainActivity
import com.github.gafiatulin.parakeetflow.core.glossary.learnedMessage
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import com.github.gafiatulin.parakeetflow.core.model.BubbleColors
import com.github.gafiatulin.parakeetflow.core.model.BubblePosition
import com.github.gafiatulin.parakeetflow.insertion.FixInPlace
import com.github.gafiatulin.parakeetflow.orchestrator.RewritePreview
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.hypot

@Singleton
class BubbleOverlayManager @Inject constructor(
    private val fixInPlace: FixInPlace
) {

    companion object {
        private const val TAG = "BubbleOverlay"
        private const val BUBBLE_PADDING_DP = 28  // room around the visible bubble for pulsation
        private const val DISMISS_DISTANCE_DP = 80  // closeable area radius (library default ~67dp)
        private const val CLOSE_BOTTOM_PADDING_DP = 80  // close icon bottom padding
        private const val EDGE_MARGIN_PX = 16
        private const val CARD_SHADOW_DP = 12
        private const val RESULT_LINGER_MS = 1800L
        // The Fix pill: long enough to reach Fix, or to read what was learned and take it back.
        private const val FIX_LINGER_MS = 3000L
        private const val LEARNED_LINGER_MS = 5000L
        // The send countdown is 1.5 s; the rest lets the card be seen going away after it.
        private const val SEND_LINGER_MS = 2200L
        private const val NOTICE_LINGER_MS = 3500L
        private const val NOTICE_SHRINK_DELAY_MS = 350L  // the card has morphed by then
        private const val BOTTOM_SAFE_MARGIN_DP = 64  // keep bubble above gesture nav area
        private const val CARD_GAP_DP = 12  // clears the pulsing bubble
        private const val BUBBLE_FADE_MS = 160L
        private const val INLINE_MIN_WIDTH_DP = 96  // the live words card beside a large bubble
    }

    private var windowManager: WindowManager? = null
    private var appContext: Context? = null
    private var density = 3f

    // Bubble window
    private var bubbleView: ComposeView? = null
    private var lifecycleOwner: BubbleLifecycleOwner? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    // Dismiss zone window
    private var dismissView: ComposeView? = null
    private var dismissLifecycleOwner: BubbleLifecycleOwner? = null

    // The dictation card: live words while recording, then the text being worked on
    private class CardWindow(
        val view: ComposeView,
        val owner: BubbleLifecycleOwner,
        val params: WindowManager.LayoutParams,
        var height: Int,
        val tallest: Int
    ) {
        val visibility = MutableTransitionState(false).apply { targetState = true }
        val growsUp = mutableStateOf(true)
        // In the bubble's row while the words are heard; above or below it once they are worked on.
        val inline = mutableStateOf(false)
    }

    private var card: CardWindow? = null

    // The Fix pill beside the bubble once a dictation's text is in.
    private class PillWindow(val view: ComposeView, val owner: BubbleLifecycleOwner) {
        val visibility = MutableTransitionState(false).apply { targetState = true }
    }

    private var pill: PillWindow? = null
    private val liveWords = mutableStateOf("")
    private var hasLiveWords = false
    // Starts from the setting and is switched by tapping the live line, for as long as the bubble is up.
    private val liveOneLine = mutableStateOf(true)
    private val cardPreview = mutableStateOf<RewritePreview?>(null)
    private var holdingPreview = false
    private var previewEnded = false
    private var bubbleHidden = false
    // Kept after the notice ends, so a leaving card does not blank out first.
    private val notice = mutableStateOf<String?>(null)
    private var holdingNotice = false
    private val endNotice = Runnable {
        holdingNotice = false
        syncCard()
    }

    // State
    val phase = mutableStateOf(AppPhase.IDLE)
    private val dismissProgress = mutableFloatStateOf(0f)
    private val onRightEdge = mutableStateOf(false)
    private var controlsBeside = true
    private var controlsInsetPx = 0
    private var hapticsEnabled = false

    private var screenWidth = 0
    private var screenHeight = 0
    private var bubbleSizePx = 0
    private var bubbleSizeDp = 0
    private lateinit var bubbleColors: BubbleColors
    private var dismissRadiusPx = 0

    // Current position (Gravity.TOP | Gravity.LEFT coordinates)
    private var currentX = 0
    private var currentY = 0
    private var minBubbleY = 0  // negative allows the visible bubble over the status bar

    // Dismiss target center (bottom center of screen)
    private var dismissCenterX = 0
    private var dismissCenterY = 0
    private var maxBubbleY = 0  // lowest Y the bubble can rest at (above gesture nav)

    private var wasInDismissZone = false
    private var snapAnim: SpringAnimation? = null

    private var onDismiss: (() -> Unit)? = null
    private var onPositionChanged: ((BubblePosition) -> Unit)? = null

    fun show(
        context: Context,
        initialPosition: BubblePosition,
        bubbleSizeDp: Int,
        colors: BubbleColors,
        bubbleOpacity: Float,
        controlsBeside: Boolean,
        hapticFeedback: Boolean,
        liveWordsOneLine: Boolean,
        onTap: () -> Unit,
        onHoldStart: () -> Unit,
        onHoldEnd: () -> Unit,
        onDismiss: () -> Unit,
        onPositionChanged: (BubblePosition) -> Unit,
        onCancel: () -> Unit,
        onPauseResume: () -> Unit
    ) {
        if (bubbleView != null) return

        this.onDismiss = onDismiss
        this.onPositionChanged = onPositionChanged
        this.appContext = context.applicationContext

        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val bounds = wm.maximumWindowMetrics.bounds
        screenWidth = bounds.width()
        screenHeight = bounds.height()
        density = context.resources.displayMetrics.density
        this.controlsBeside = controlsBeside
        this.hapticsEnabled = hapticFeedback
        this.bubbleSizeDp = bubbleSizeDp
        this.bubbleColors = colors
        this.liveOneLine.value = liveWordsOneLine
        controlsInsetPx = (BUBBLE_CONTROLS_INSET_DP * density).toInt()
        val containerDp = bubbleSizeDp + BUBBLE_PADDING_DP * 2
        bubbleSizePx = (containerDp * density).toInt()
        dismissRadiusPx = (DISMISS_DISTANCE_DP * density).toInt()

        // Dismiss target = bottom center, matching the dismiss circle position (200dp + 48dp half-icon from bottom)
        dismissCenterX = screenWidth / 2
        dismissCenterY = screenHeight - (248 * density).toInt()
        val controlsBelowDp = if (controlsBeside) 0 else BUBBLE_CONTROLS_BELOW_HEIGHT_DP
        maxBubbleY = screenHeight - ((BOTTOM_SAFE_MARGIN_DP + containerDp + controlsBelowDp) * density).toInt()

        // The visible bubble is centered in a larger container.
        // Offset default position so the visible circle sits at the screen edge.
        val containerPaddingPx = (BUBBLE_PADDING_DP * density).toInt()

        // Let the visible bubble reach the top edge, over the status bar.
        minBubbleY = -containerPaddingPx

        // Restore position or default to right edge, center
        if (initialPosition.x >= 0) {
            currentX = initialPosition.x.coerceIn(
                EDGE_MARGIN_PX - containerPaddingPx,
                screenWidth - bubbleSizePx - EDGE_MARGIN_PX + containerPaddingPx
            )
            currentY = initialPosition.y.coerceIn(minBubbleY, maxBubbleY)
        } else {
            currentX = screenWidth - bubbleSizePx - EDGE_MARGIN_PX + containerPaddingPx
            currentY = screenHeight / 2 - bubbleSizePx / 2
        }
        onRightEdge.value = currentX + bubbleSizePx / 2 >= screenWidth / 2

        // Use TOP|LEFT gravity for straightforward coordinate math
        val params = createOverlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = currentX
            y = currentY
        }
        layoutParams = params

        val owner = BubbleLifecycleOwner()
        lifecycleOwner = owner

        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                BubbleView(
                    phase = phase.value,
                    dismissProgress = dismissProgress.floatValue,
                    bubbleSizeDp = bubbleSizeDp,
                    colors = colors,
                    bubbleOpacity = bubbleOpacity,
                    controlsBeside = controlsBeside,
                    onRightEdge = onRightEdge.value,
                    onTap = onTap,
                    onHoldStart = onHoldStart,
                    onHoldEnd = onHoldEnd,
                    onDragStart = { onDragStarted(context) },
                    onDrag = { delta -> handleDrag(delta) },
                    onDragEnd = { handleDragEnd() },
                    onCancel = onCancel,
                    onPauseResume = onPauseResume
                )
            }
        }

        owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        bubbleView = view
        wm.addView(view, params)
        Log.d(TAG, "Bubble shown at ($currentX, $currentY)")
        // The bubble can be re-created in the middle of a recording.
        syncCard()
    }

    // -- Drag handling --

    private fun onDragStarted(context: Context) {
        // The pill would be left behind where the bubble was.
        hidePill()
        wasInDismissZone = false
        dismissProgress.floatValue = 0f
        snapAnim?.cancel()
        showDismissZone(context)
    }

    private fun handleDrag(delta: Offset) {
        // Always move the bubble with the finger — never reposition the window independently
        currentX = (currentX + delta.x.toInt()).coerceIn(0, screenWidth - bubbleSizePx)
        currentY = (currentY + delta.y.toInt()).coerceIn(minBubbleY, screenHeight - bubbleSizePx)
        // Keep the controls on the inward side while dragging across the midpoint.
        onRightEdge.value = currentX + bubbleSizePx / 2 >= screenWidth / 2
        updateBubblePosition()

        // Calculate distance from bubble center to dismiss target
        val bubbleCenterX = currentX + bubbleSizePx / 2
        val bubbleCenterY = currentY + bubbleSizePx / 2
        val dist = hypot(
            (bubbleCenterX - dismissCenterX).toDouble(),
            (bubbleCenterY - dismissCenterY).toDouble()
        )

        val progress = (1.0 - (dist / dismissRadiusPx)).coerceIn(0.0, 1.0).toFloat()
        dismissProgress.floatValue = progress

        // Below the top edge of the dismiss icon counts as in dismiss zone
        val dismissIconTopY = dismissCenterY - (48 * density).toInt()  // 96dp icon / 2
        val belowDismiss = bubbleCenterY > dismissIconTopY
        if (belowDismiss && progress < 0.3f) {
            dismissProgress.floatValue = 0.5f  // visual feedback when below dismiss area
        }
        val inDismissZone = progress > 0.3f || belowDismiss

        // Haptic tick on entering/leaving dismiss zone
        if (inDismissZone && !wasInDismissZone) {
            performHapticTick()
        } else if (!inDismissZone && wasInDismissZone) {
            performHapticTick()
        }
        wasInDismissZone = inDismissZone
    }

    private fun handleDragEnd() {
        val dismissIconTopY = dismissCenterY - (48 * density).toInt()
        val bubbleCenterY = currentY + bubbleSizePx / 2
        val belowDismiss = bubbleCenterY > dismissIconTopY
        val inDismissZone = dismissProgress.floatValue > 0.3f || belowDismiss
        dismissProgress.floatValue = 0f
        hideDismissZone()

        if (inDismissZone) {
            Log.d(TAG, "Bubble dismissed via drag")
            performHapticTick()
            onDismiss?.invoke()
            return
        }

        animateSnapToEdge()
        onPositionChanged?.invoke(BubblePosition(currentX, currentY))
    }

    private fun animateSnapToEdge() {
        snapAnim?.cancel()

        val bubbleCenterX = currentX + bubbleSizePx / 2
        val snapToRight = bubbleCenterX >= screenWidth / 2
        onRightEdge.value = snapToRight
        val targetX = restingX(snapToRight)

        // Clamp Y so bubble doesn't rest in gesture nav area
        currentY = currentY.coerceAtMost(maxBubbleY)
        updateBubblePosition()

        snapAnim = SpringAnimation(FloatValueHolder(currentX.toFloat())).apply {
            spring = SpringForce(targetX.toFloat()).apply {
                stiffness = SpringForce.STIFFNESS_LOW
                dampingRatio = SpringForce.DAMPING_RATIO_LOW_BOUNCY
            }
            addUpdateListener { _, value, _ ->
                currentX = value.toInt()
                updateBubblePosition()
            }
            addEndListener { _, _, _, _ ->
                snapAnim = null
                onPositionChanged?.invoke(BubblePosition(currentX, currentY))
            }
            start()
        }
    }

    /** The visible circle is centred in its container, so the container overhangs the edge. */
    private fun restingX(onRight: Boolean): Int {
        val containerPaddingPx = (BUBBLE_PADDING_DP * density).toInt()
        return if (onRight) {
            screenWidth - bubbleSizePx - EDGE_MARGIN_PX + containerPaddingPx
        } else {
            EDGE_MARGIN_PX - containerPaddingPx
        }
    }

    /** Puts a bubble that is still gliding straight onto its edge. */
    private fun finishSnap() {
        val running = snapAnim ?: return
        running.cancel()
        snapAnim = null
        currentX = restingX(onRightEdge.value)
        updateBubblePosition()
        onPositionChanged?.invoke(BubblePosition(currentX, currentY))
    }

    private fun updateBubblePosition() {
        val params = layoutParams ?: return
        val wm = windowManager ?: return
        val view = bubbleView ?: return

        // When controls sit to the left of the bubble (bubble on the right
        // edge), the overlay window grows leftward. Shift its origin so the
        // bubble itself stays where currentX/currentY say it is.
        val controlsVisible = phase.value == AppPhase.RECORDING || phase.value == AppPhase.PAUSED
        val offsetForControls = controlsBeside && controlsVisible && onRightEdge.value
        params.x = if (offsetForControls) currentX - controlsInsetPx else currentX
        params.y = currentY
        try {
            wm.updateViewLayout(view, params)
        } catch (_: Exception) {}
        positionCard()
    }

    // -- Dictation card --

    /** [words] is null when nothing may be shown, and empty before the first word. */
    fun setLiveWords(words: String?) {
        hasLiveWords = words != null
        // Kept on null, so a leaving card does not blank out first.
        if (words != null) liveWords.value = words
        syncCard()
    }

    /** The card the words were heard in carries on; the bubble steps aside while it works. */
    fun showRewriteCard(preview: RewritePreview) {
        cardPreview.value = preview
        holdingPreview = true
        previewEnded = false
        syncCard()
    }

    /** A finished rewrite stays readable for a moment; anything else leaves at once. */
    fun hideRewriteCard() {
        val preview = cardPreview.value ?: return
        previewEnded = true
        // The work is over, so the bubble is back even while the result is still up.
        syncCard()
        val view = card?.view
        if (preview.result.value == null || view == null) {
            closePreview(preview)
        } else if (preview.recordId.value != null && !preview.sending.value) {
            // The text is about to be in the field, so the card goes and only Fix stays, small.
            closePreview(preview)
            showFixPill(preview)
        } else {
            // Until the countdown is over: the card is where a send can be cancelled.
            val linger = if (preview.sending.value) SEND_LINGER_MS else RESULT_LINGER_MS
            view.postDelayed({ closePreview(preview) }, linger)
        }
    }

    private fun showFixPill(preview: RewritePreview) {
        pill?.let(::removePill)
        val recordId = preview.recordId.value ?: return
        val context = bubbleView?.context ?: return
        val wm = windowManager ?: return
        val shadow = (CARD_SHADOW_DP * density).toInt()
        val params = createOverlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            (PILL_DP * density).toInt() + shadow * 2
        ).apply { disableMoveAnimation() }
        placePill(params)
        val owner = BubbleLifecycleOwner()
        val view = ComposeView(context)
        val window = PillWindow(view, owner)
        val colors = bubbleColors
        val onRight = onRightEdge.value
        view.apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val learned = preview.learned.collectAsState().value
                Box(Modifier.padding(CARD_SHADOW_DP.dp)) {
                    FixPill(
                        visibility = window.visibility,
                        colors = colors,
                        onRight = onRight,
                        learned = learnedMessage(learned),
                        onUndoLearned = { preview.undoLearned() },
                        onFix = {
                            // Taken out of the field first, while that app still has the keyboard.
                            fixInPlace.begin(recordId, preview.typed)
                            // No Fix screen to put it back from, so it goes back now.
                            if (!openFix(recordId)) fixInPlace.finish(recordId, null)
                            hidePill()
                        }
                    )
                }
                val gone = window.visibility.isIdle && !window.visibility.currentState &&
                    !window.visibility.targetState
                LaunchedEffect(gone) {
                    if (gone) removePill(window)
                }
            }
        }
        owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        try {
            wm.addView(view, params)
        } catch (e: Exception) {
            // Fix stays reachable from History; the dictation itself must not fail over it.
            Log.w(TAG, "Cannot show the Fix pill", e)
            owner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            return
        }
        pill = window
        val linger = if (preview.learned.value.isNotEmpty()) LEARNED_LINGER_MS else FIX_LINGER_MS
        view.postDelayed({ if (pill === window) hidePill() }, linger)
    }

    /** Beside the bubble on its inward side, centred on the circle. */
    private fun placePill(params: WindowManager.LayoutParams) {
        val shadow = (CARD_SHADOW_DP * density).toInt()
        val circleTop = currentY + (BUBBLE_PADDING_DP * density).toInt()
        val circleLeft = currentX + (BUBBLE_PADDING_DP * density).toInt()
        val circleSize = (bubbleSizeDp * density).toInt()
        val gap = (CARD_GAP_DP * density).toInt()
        // Measured from the right edge when the bubble is on the right, so the pill can wrap its width.
        params.gravity = Gravity.TOP or if (onRightEdge.value) Gravity.RIGHT else Gravity.LEFT
        params.x = if (onRightEdge.value) {
            screenWidth - (circleLeft - gap) - shadow
        } else {
            circleLeft + circleSize + gap - shadow
        }
        params.y = CardPlacement.centredTop(circleTop, circleSize, (PILL_DP * density).toInt()) - shadow
    }

    private fun hidePill() {
        pill?.visibility?.targetState = false
    }

    private fun removePill(window: PillWindow) {
        if (pill !== window) return
        pill = null
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        try { windowManager?.removeView(window.view) } catch (_: Exception) {}
    }

    /** Says on the card why nothing was typed. False when there is no bubble to put it by. */
    fun showNotice(message: String): Boolean {
        val view = bubbleView ?: return false
        notice.value = message
        holdingNotice = true
        holdingPreview = false
        view.removeCallbacks(endNotice)
        view.postDelayed(endNotice, NOTICE_LINGER_MS)
        syncCard()
        return true
    }

    /** Opens the app on the dictation's History entry, ready to correct. */
    /** False when the app could not be opened. */
    private fun openFix(recordId: String): Boolean {
        val context = appContext ?: return false
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_FIX_RECORD, recordId)
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Cannot open the app to fix a dictation", e)
            false
        }
    }

    private fun closePreview(preview: RewritePreview) {
        if (cardPreview.value !== preview) return
        holdingPreview = false
        syncCard()
    }

    private fun syncCard() {
        val recording = phase.value == AppPhase.RECORDING || phase.value == AppPhase.PAUSED
        val context = bubbleView?.context ?: return
        if (recording && hasLiveWords) {
            cardPreview.value = null
            notice.value = null
            showCard(context, stopped = false)
        } else if (!recording && holdingNotice) {
            showCard(context, stopped = true)
        } else if (!recording && holdingPreview) {
            notice.value = null
            showCard(context, stopped = true)
        } else {
            // The content is left as it is, so the leaving card does not change on the way out.
            card?.visibility?.targetState = false
        }
        // The card has its own spinner, so a second one on the bubble only gets in the way.
        hideBubble(!recording && holdingPreview && !previewEnded && card != null)
    }

    private fun hideBubble(hide: Boolean) {
        val view = bubbleView ?: return
        if (bubbleHidden == hide) return
        bubbleHidden = hide
        view.animate().cancel()
        if (hide) {
            view.animate().alpha(0f).setDuration(BUBBLE_FADE_MS)
                .withEndAction { view.visibility = View.INVISIBLE }
        } else {
            view.visibility = View.VISIBLE
            view.animate().alpha(1f).setDuration(BUBBLE_FADE_MS)
        }
    }

    private fun showCard(context: Context, stopped: Boolean) {
        val fontScale = context.resources.configuration.fontScale
        val isNotice = notice.value != null
        val heightDp = if (isNotice) {
            noticeHeightDp(fontScale)
        } else {
            cardHeightDp(stopped, liveOneLine.value, fontScale)
        }
        val height = (heightDp * density).toInt()
        val tallest = (cardHeightDp(true, liveOneLine.value, fontScale) * density).toInt()
        val inline = liveOneLine.value && !stopped
        card?.let {
            it.visibility.targetState = true
            if (it.inline.value != inline) {
                it.inline.value = inline
                positionCard()
            }
            if (isNotice && height < it.height) {
                // Shrinking now would clip the card still morphing; never shrinking would leave
                // an invisible strip that swallows the tap meant to paste.
                it.view.postDelayed(
                    { if (card === it && holdingNotice) resizeCard(it, height) },
                    NOTICE_SHRINK_DELAY_MS
                )
            } else {
                resizeCard(it, height)
            }
            return
        }
        val wm = windowManager ?: return

        finishSnap()
        val shadow = (CARD_SHADOW_DP * density).toInt()
        // The width is set by placeCard.
        val params = createOverlayParams(0, height + shadow * 2)
            .apply {
                gravity = Gravity.TOP or Gravity.LEFT
                disableMoveAnimation()
            }

        val owner = BubbleLifecycleOwner()
        val view = ComposeView(context)
        val window = CardWindow(view, owner, params, height, tallest)
        window.inline.value = inline
        val colors = bubbleColors
        view.apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val preview = cardPreview.value
                val raw = preview?.words?.collectAsState()?.value
                val result = preview?.result?.collectAsState()?.value
                val sending = preview?.sending?.collectAsState()?.value == true
                Box(
                    Modifier.fillMaxSize().padding(CARD_SHADOW_DP.dp),
                    contentAlignment = when {
                        window.inline.value -> Alignment.Center
                        window.growsUp.value -> Alignment.BottomCenter
                        else -> Alignment.TopCenter
                    }
                ) {
                    DictationCard(
                        visibility = window.visibility,
                        content = CardContent.of(liveWords.value, preview?.heard, raw, result, notice.value),
                        colors = colors,
                        oneLine = liveOneLine.value,
                        onRight = onRightEdge.value,
                        growsUp = window.growsUp.value,
                        inline = window.inline.value,
                        onUseMine = { preview?.useMine?.complete(Unit) },
                        onClose = {
                            if (notice.value != null) endNotice.run() else preview?.let(::closePreview)
                        },
                        onCancel = { preview?.cancel() },
                        sending = sending,
                        onCancelSend = { preview?.cancelSend() },
                        onToggleLines = {
                            liveOneLine.value = !liveOneLine.value
                            syncCard()
                        },
                        onDragStart = { onDragStarted(context) },
                        onDrag = { delta -> handleDrag(delta) },
                        onDragEnd = { handleDragEnd() }
                    )
                }
                // The window stays until the exit animation has finished.
                val gone = window.visibility.isIdle && !window.visibility.currentState &&
                    !window.visibility.targetState
                // Checked again: the card can be asked back before this effect runs.
                LaunchedEffect(gone) {
                    if (gone && !window.visibility.targetState) removeCard(window)
                }
            }
        }

        owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        card = window
        placeCard(window)
        wm.addView(view, params)
    }

    private fun resizeCard(window: CardWindow, height: Int) {
        if (window.height == height) return
        window.height = height
        positionCard()
    }

    private fun placeCard(window: CardWindow) {
        val circleTop = currentY + (BUBBLE_PADDING_DP * density).toInt()
        val circleLeft = currentX + (BUBBLE_PADDING_DP * density).toInt()
        val circleSize = (bubbleSizeDp * density).toInt()
        val gap = (CARD_GAP_DP * density).toInt()
        val below = if (controlsBeside) 0 else (BUBBLE_CONTROLS_BELOW_HEIGHT_DP * density).toInt() +
            (BUBBLE_PADDING_DP * density).toInt()
        val top: Int
        val span: CardSpan
        if (window.inline.value) {
            top = CardPlacement.centredTop(circleTop, circleSize, window.height).coerceAtLeast(0)
            span = CardPlacement.beside(
                circleLeft = circleLeft,
                circleSize = circleSize,
                onRight = onRightEdge.value,
                // The controls are measured from the bubble's container, which reaches past the circle.
                controlsInset = if (controlsBeside) controlsInsetPx + (BUBBLE_PADDING_DP * density).toInt() else 0,
                gap = gap,
                screenWidth = screenWidth,
                edge = EDGE_MARGIN_PX,
                minWidth = (INLINE_MIN_WIDTH_DP * density).toInt()
            )
        } else {
            val placement = CardPlacement.around(
                circleTop = circleTop,
                circleBottom = circleTop + circleSize + below,
                height = window.height,
                tallest = window.tallest,
                gap = gap,
                minTop = EDGE_MARGIN_PX
            )
            window.growsUp.value = placement.growsUp
            top = placement.top
            span = CardPlacement.fullSpan(circleLeft, circleSize, onRightEdge.value, screenWidth, EDGE_MARGIN_PX)
        }
        val shadow = (CARD_SHADOW_DP * density).toInt()
        window.params.x = span.left - shadow
        window.params.width = span.width + shadow * 2
        window.params.y = top - shadow
        window.params.height = window.height + shadow * 2
    }

    private fun positionCard() {
        val window = card ?: return
        placeCard(window)
        try {
            windowManager?.updateViewLayout(window.view, window.params)
        } catch (_: Exception) {}
    }

    private fun removeCard(window: CardWindow) {
        if (card !== window) return
        card = null
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        try { windowManager?.removeView(window.view) } catch (_: Exception) {}
    }

    // -- Dismiss zone overlay --

    private fun showDismissZone(context: Context) {
        if (dismissView != null) return
        val wm = windowManager ?: return

        val owner = BubbleLifecycleOwner()
        dismissLifecycleOwner = owner

        // Use explicit full-screen size to cover status bar and nav bar
        val params = createOverlayParams(screenWidth, screenHeight).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            y = 0
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }

        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                DismissZoneView(progress = dismissProgress.floatValue)
            }
        }

        owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        dismissView = view
        wm.addView(view, params)
    }

    private fun hideDismissZone() {
        dismissLifecycleOwner?.let {
            it.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            it.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            it.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        dismissLifecycleOwner = null
        dismissView?.let {
            try { windowManager?.removeView(it) } catch (_: Exception) {}
        }
        dismissView = null
    }

    // -- Haptics --

    private fun performHapticTick() {
        if (!hapticsEnabled) return
        try {
            val ctx = appContext ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                )
            } else {
                @Suppress("DEPRECATION")
                val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createOneShot(10, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Haptic feedback failed", e)
        }
    }

    // -- Public API --

    fun updatePhase(newPhase: AppPhase) {
        // A new recording drops the previous result, even one that shows no live words.
        if (newPhase == AppPhase.RECORDING && phase.value != AppPhase.PAUSED) {
            holdingPreview = false
            hidePill()
            // The words stay, so a leaving notice does not turn into the dictation before it.
            holdingNotice = false
        }
        phase.value = newPhase
        // Re-apply the window offset now that controls may have appeared or vanished.
        updateBubblePosition()
        syncCard()
    }

    val isShowing: Boolean
        get() = bubbleView != null

    fun dismiss() {
        snapAnim?.cancel()
        snapAnim = null
        hideDismissZone()
        card?.let(::removeCard)
        pill?.let(::removePill)
        bubbleView?.removeCallbacks(endNotice)
        holdingNotice = false
        notice.value = null

        lifecycleOwner?.let {
            it.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            it.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            it.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        lifecycleOwner = null

        bubbleView?.let {
            try { windowManager?.removeView(it) } catch (e: Exception) {
                Log.e(TAG, "Error removing bubble view", e)
            }
        }
        bubbleView = null
        bubbleHidden = false
        layoutParams = null
        Log.d(TAG, "Bubble dismissed")
    }

    /**
     * The card window grows upwards when recording stops, which moves it. Android would
     * animate that move with the new content already drawn, so the card would dip first.
     */
    private fun WindowManager.LayoutParams.disableMoveAnimation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setCanPlayMoveAnimation(false)
        } else {
            // PRIVATE_FLAG_NO_MOVE_ANIMATION, which has no public form before Android 14.
            runCatching {
                val field = WindowManager.LayoutParams::class.java.getField("privateFlags")
                field.setInt(this, field.getInt(this) or 0x40)
            }.onFailure { Log.w(TAG, "Cannot turn off the move animation", it) }
        }
    }

    private fun createOverlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width, height,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    )
}

private class BubbleLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    init {
        savedStateRegistryController.performRestore(null)
    }

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    fun handleLifecycleEvent(event: Lifecycle.Event) {
        lifecycleRegistry.handleLifecycleEvent(event)
    }
}

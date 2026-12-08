package com.github.gafiatulin.parakeetflow.bubble

import android.content.Context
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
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
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import com.github.gafiatulin.parakeetflow.core.model.BubbleColors
import com.github.gafiatulin.parakeetflow.core.model.BubblePosition
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Singleton
import kotlin.math.hypot

@Singleton
class BubbleOverlayManager @Inject constructor() {

    companion object {
        private const val TAG = "BubbleOverlay"
        private const val BUBBLE_PADDING_DP = 28  // room around the visible bubble for pulsation
        private const val DISMISS_DISTANCE_DP = 80  // closeable area radius (library default ~67dp)
        private const val CLOSE_BOTTOM_PADDING_DP = 80  // close icon bottom padding
        private const val EDGE_MARGIN_PX = 16
        private const val CARD_CHROME_DP = 96  // paddings, status row and the gap above it
        private const val CARD_SHADOW_DP = 12
        private const val BUBBLE_RETURN_MS = 50L  // lets the bubble draw before the card goes
        private const val CARD_TEXT_LINES_DP = 144  // six lines of bodyLarge
        private const val BOTTOM_SAFE_MARGIN_DP = 64  // keep bubble above gesture nav area
        private const val LIVE_GAP_DP = 12  // clears the pulsing bubble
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

    // Card shown from the end of recording until the text is inserted
    private var card: CardWindow? = null
    private var leavingCard: CardWindow? = null

    private class CardWindow(val view: ComposeView, val owner: BubbleLifecycleOwner) {
        val visibility = MutableTransitionState(false).apply { targetState = true }
    }

    // Live words shown while recording
    private class LiveWindow(
        val view: ComposeView,
        val owner: BubbleLifecycleOwner,
        val params: WindowManager.LayoutParams,
        val panelHeight: Int
    ) {
        val visibility = MutableTransitionState(false).apply { targetState = true }
        val growsUp = mutableStateOf(true)
    }

    private var live: LiveWindow? = null
    private val liveWords = mutableStateOf("")
    private var hasLiveWords = false
    private var liveOneLine = false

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
        this.liveOneLine = liveWordsOneLine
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
        syncLivePanel()
    }

    // -- Drag handling --

    private fun onDragStarted(context: Context) {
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
        positionLivePanel()
    }

    // -- Live words --

    /** [words] is null when nothing may be shown, and empty before the first word. */
    fun setLiveWords(words: String?) {
        hasLiveWords = words != null
        // Kept on null, so a leaving panel does not blank out first.
        if (words != null) liveWords.value = words
        syncLivePanel()
    }

    private fun syncLivePanel() {
        val recording = phase.value == AppPhase.RECORDING || phase.value == AppPhase.PAUSED
        val context = bubbleView?.context
        if (recording && hasLiveWords && context != null) {
            showLivePanel(context)
        } else {
            live?.visibility?.targetState = false
        }
    }

    private fun showLivePanel(context: Context) {
        live?.let {
            it.visibility.targetState = true
            return
        }
        val wm = windowManager ?: return

        finishSnap()
        val shadow = (CARD_SHADOW_DP * density).toInt()
        val fontScale = context.resources.configuration.fontScale
        val panelHeight = (liveWordsHeightDp(liveOneLine, fontScale) * density).toInt()
        val circleLeft = currentX + (BUBBLE_PADDING_DP * density).toInt()
        val circleSize = (bubbleSizeDp * density).toInt()
        val edge = (if (onRightEdge.value) screenWidth - circleLeft - circleSize else circleLeft)
            .coerceAtLeast(EDGE_MARGIN_PX)
        val params = createOverlayParams(screenWidth - edge * 2 + shadow * 2, panelHeight + shadow * 2)
            .apply {
                gravity = Gravity.TOP or Gravity.LEFT
                x = edge - shadow
            }

        val owner = BubbleLifecycleOwner()
        val view = ComposeView(context)
        val window = LiveWindow(view, owner, params, panelHeight)
        val oneLine = liveOneLine
        view.apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                Box(
                    Modifier.fillMaxSize().padding(CARD_SHADOW_DP.dp),
                    contentAlignment = if (window.growsUp.value) Alignment.BottomCenter else Alignment.TopCenter
                ) {
                    LiveWordsPanel(window.visibility, liveWords.value, oneLine, window.growsUp.value, onRightEdge.value)
                }
                // The window stays until the exit animation has finished.
                val gone = window.visibility.isIdle && !window.visibility.currentState &&
                    !window.visibility.targetState
                LaunchedEffect(gone) { if (gone) removeLivePanel(window) }
            }
        }

        owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        live = window
        placeLivePanel(window)
        wm.addView(view, params)
    }

    private fun placeLivePanel(window: LiveWindow) {
        val circleTop = currentY + (BUBBLE_PADDING_DP * density).toInt()
        val below = if (controlsBeside) 0 else (BUBBLE_CONTROLS_BELOW_HEIGHT_DP * density).toInt() +
            (BUBBLE_PADDING_DP * density).toInt()
        val placement = LivePanelPlacement.around(
            circleTop = circleTop,
            circleBottom = circleTop + (bubbleSizeDp * density).toInt() + below,
            panelHeight = window.panelHeight,
            gap = (LIVE_GAP_DP * density).toInt(),
            minTop = EDGE_MARGIN_PX
        )
        window.growsUp.value = placement.growsUp
        window.params.y = placement.top - (CARD_SHADOW_DP * density).toInt()
    }

    private fun positionLivePanel() {
        val window = live ?: return
        placeLivePanel(window)
        try {
            windowManager?.updateViewLayout(window.view, window.params)
        } catch (_: Exception) {}
    }

    private fun removeLivePanel(window: LiveWindow) {
        if (live !== window) return
        live = null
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

    // -- Rewrite card --

    /** The bubble turns into the card; it comes back when the card has shrunk away. */
    fun showRewriteCard(context: Context, words: StateFlow<String?>, onUseMine: () -> Unit) {
        removeCards()
        val wm = windowManager ?: return
        if (bubbleView == null) return

        val owner = BubbleLifecycleOwner()

        finishSnap()
        val padding = (BUBBLE_PADDING_DP * density).toInt()
        val shadow = (CARD_SHADOW_DP * density).toInt()
        // Fixed at the tallest card: a window that resizes while the card grows lags and clips it.
        val textLinesDp = CARD_TEXT_LINES_DP * context.resources.configuration.fontScale
        val placement = CardPlacement.around(
            circleLeft = currentX + padding,
            circleTop = currentY + padding,
            circleSize = (bubbleSizeDp * density).toInt(),
            screenWidth = screenWidth,
            cardHeight = ((CARD_CHROME_DP + textLinesDp) * density).toInt(),
            margin = shadow,
            minEdge = EDGE_MARGIN_PX
        )
        val params = createOverlayParams(placement.width, placement.height).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = placement.x
            y = placement.y
        }
        val corner = when {
            placement.growsUp && placement.onRight -> Alignment.BottomEnd
            placement.growsUp -> Alignment.BottomStart
            placement.onRight -> Alignment.TopEnd
            else -> Alignment.TopStart
        }
        val sizeDp = bubbleSizeDp
        val colors = bubbleColors

        val view = ComposeView(context)
        val window = CardWindow(view, owner)
        view.apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                val text by words.collectAsState()
                Box(
                    Modifier.fillMaxSize().padding(CARD_SHADOW_DP.dp),
                    contentAlignment = corner
                ) {
                    RewriteCard(
                        window.visibility, text, sizeDp, colors,
                        placement.onRight, placement.growsUp, onUseMine
                    )
                }
                // Hidden only once the card is drawn over it, so nothing blinks.
                LaunchedEffect(Unit) {
                    withFrameNanos {}
                    withFrameNanos {}
                    if (card === window) bubbleView?.visibility = View.INVISIBLE
                }
                // The window stays until the exit animation has finished.
                val gone = window.visibility.isIdle && !window.visibility.currentState &&
                    !window.visibility.targetState
                LaunchedEffect(gone) {
                    if (gone) {
                        bubbleView?.visibility = View.VISIBLE
                        view.postDelayed({ removeCard(window) }, BUBBLE_RETURN_MS)
                    }
                }
            }
        }

        owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        card = window
        wm.addView(view, params)
    }

    fun hideRewriteCard() {
        val window = card ?: return
        card = null
        leavingCard = window
        window.visibility.targetState = false
    }

    private fun removeCards() {
        card?.let(::removeCard)
        leavingCard?.let(::removeCard)
    }

    private fun removeCard(window: CardWindow) {
        if (card === window) card = null else if (leavingCard === window) leavingCard = null else return
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        window.owner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        try { windowManager?.removeView(window.view) } catch (_: Exception) {}
        if (card == null) bubbleView?.visibility = View.VISIBLE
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
        phase.value = newPhase
        // Re-apply the window offset now that controls may have appeared or vanished.
        updateBubblePosition()
        syncLivePanel()
    }

    val isShowing: Boolean
        get() = bubbleView != null

    fun dismiss() {
        snapAnim?.cancel()
        snapAnim = null
        hideDismissZone()
        removeCards()
        live?.let(::removeLivePanel)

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
        layoutParams = null
        Log.d(TAG, "Bubble dismissed")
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

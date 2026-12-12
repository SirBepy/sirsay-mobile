package com.github.gafiatulin.parakeetflow.bubble

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.github.gafiatulin.parakeetflow.core.model.AppPhase
import com.github.gafiatulin.parakeetflow.core.model.BubbleColors
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val LONG_PRESS_MS = 300L
private const val TAP_SLOP_PX = 30f
private const val PRESSURE_THRESHOLD = 0.3f
private const val BUBBLE_PADDING_DP = 28

// Control geometry is shared with BubbleOverlayManager so it can offset the
// overlay window by exactly the cluster width when controls sit left of the bubble.
internal const val BUBBLE_CONTROL_BUTTON_DP = 44
internal const val BUBBLE_CONTROL_GAP_DP = 12
internal const val BUBBLE_CONTROLS_BUBBLE_GAP_DP = 8
internal const val BUBBLE_CONTROLS_CLUSTER_DP = BUBBLE_CONTROL_BUTTON_DP * 2 + BUBBLE_CONTROL_GAP_DP
internal const val BUBBLE_CONTROLS_INSET_DP = BUBBLE_CONTROLS_CLUSTER_DP + BUBBLE_CONTROLS_BUBBLE_GAP_DP
internal const val BUBBLE_CONTROLS_BELOW_HEIGHT_DP = BUBBLE_CONTROL_BUTTON_DP + BUBBLE_CONTROLS_BUBBLE_GAP_DP

@Composable
fun BubbleView(
    phase: AppPhase,
    dismissProgress: Float,
    bubbleSizeDp: Int,
    colors: BubbleColors,
    bubbleOpacity: Float,
    controlsBeside: Boolean,
    onRightEdge: Boolean,
    onTap: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onCancel: () -> Unit,
    onPauseResume: () -> Unit
) {
    val showControls = phase == AppPhase.RECORDING || phase == AppPhase.PAUSED

    val bubble = @Composable {
        DictationBubble(
            phase = phase,
            dismissProgress = dismissProgress,
            bubbleSizeDp = bubbleSizeDp,
            colors = colors,
            bubbleOpacity = bubbleOpacity,
            onTap = onTap,
            onHoldStart = onHoldStart,
            onHoldEnd = onHoldEnd,
            onDragStart = onDragStart,
            onDrag = onDrag,
            onDragEnd = onDragEnd
        )
    }
    val controls = @Composable {
        BubbleControls(phase = phase, onCancel = onCancel, onPauseResume = onPauseResume)
    }

    val gap = Arrangement.spacedBy(BUBBLE_CONTROLS_BUBBLE_GAP_DP.dp)
    when {
        !showControls -> bubble()
        // Controls below the bubble
        !controlsBeside -> Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = gap
        ) {
            bubble()
            controls()
        }
        // Controls beside the bubble, on the inward side (toward screen center)
        onRightEdge -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = gap
        ) {
            controls()
            bubble()
        }
        else -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = gap
        ) {
            bubble()
            controls()
        }
    }
}

/** Idle and inserting share the user's colour; only the busy states stand out. */
internal fun bubbleColorFor(phase: AppPhase, colors: BubbleColors, error: Color): Color = when (phase) {
    AppPhase.RECORDING -> Color(colors.recording)
    AppPhase.PAUSED -> Color(0xFF757575)
    AppPhase.PROCESSING -> Color(colors.transcribing)
    AppPhase.ERROR -> error
    AppPhase.IDLE, AppPhase.INSERTING -> Color(colors.idle)
}

/** A waiting bubble shows a plain mic: a crossed-out one reads as muted. */
internal fun bubbleIconFor(phase: AppPhase): ImageVector = when (phase) {
    AppPhase.PAUSED -> Icons.Default.Pause
    AppPhase.PROCESSING -> Icons.Default.Sync
    AppPhase.ERROR -> Icons.Default.MicOff
    AppPhase.IDLE, AppPhase.RECORDING, AppPhase.INSERTING -> Icons.Default.Mic
}

/** Only a recording pulses; every other phase must leave the UI thread asleep between events. */
internal fun bubblePulses(phase: AppPhase): Boolean = phase == AppPhase.RECORDING

/** [pulseWeight] 0 is a bubble at rest, 1 a fully pulsing one; a bubble near the dismiss target shrinks. */
internal fun bubbleScale(
    pulseRaw: Float,
    pulseMin: Float,
    pulseMax: Float,
    pulseWeight: Float,
    dismissProgress: Float
): Float = (1f + (pulseMin + pulseRaw * (pulseMax - pulseMin) - 1f) * pulseWeight) * (1f - dismissProgress * 0.2f)

internal fun quantizedScale(scale: Float): Float = (scale * 100f).roundToInt() / 100f

/** The look of the circle, shared with the preview in Settings. */
internal fun Modifier.bubbleFace(color: Color, opacity: Float): Modifier =
    alpha(opacity)
        .shadow(4.dp, CircleShape)
        .background(color, CircleShape)

internal fun bubbleIconSize(bubbleSizeDp: Int) = (bubbleSizeDp * 30 / 64).dp

@Composable
private fun DictationBubble(
    phase: AppPhase,
    dismissProgress: Float,
    bubbleSizeDp: Int,
    colors: BubbleColors,
    bubbleOpacity: Float,
    onTap: () -> Unit,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = bubbleColorFor(phase, colors, MaterialTheme.colorScheme.error),
        label = "bubbleColor"
    )

    // Track hold mode for larger pulsation when finger covers bubble
    var isHoldMode by remember { mutableStateOf(false) }

    // Pulsate while recording: hold mode pulses 1.4x–1.7x, tap mode pulses 1.0x–1.15x
    val pulseMin by animateFloatAsState(
        targetValue = if (isHoldMode) 1.4f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pulseMin"
    )
    val pulseMax by animateFloatAsState(
        targetValue = if (isHoldMode) 1.7f else 1.15f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pulseMax"
    )
    // Eases the pulse in and out when the phase changes.
    val pulseWeight by animateFloatAsState(
        targetValue = if (bubblePulses(phase)) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pulseWeight"
    )
    // Shrink slightly when magnetized to dismiss target
    val dismissAnim by animateFloatAsState(
        targetValue = dismissProgress,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dismissScale"
    )
    // The infinite transition only exists while pulsing: an unread one still wakes the UI every
    // frame, which kept an idle bubble at about 9% of a CPU core. Its value is read only inside
    // graphicsLayer below, so each frame moves the layer without recomposing the bubble.
    val pulseRaw: State<Float> = if (bubblePulses(phase) || pulseWeight > 0.01f) {
        rememberInfiniteTransition(label = "pulse").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (isHoldMode) 500 else 800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulseRaw"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    // Whole percent steps: the pulse is a background cue, and a smooth one redrew the overlay
    // about 77 times a second, which was a quarter of a CPU core in the render thread. Only a
    // changed step reaches the layer, so the frames in between are not drawn.
    val scale by remember(pulseRaw) {
        derivedStateOf {
            quantizedScale(bubbleScale(pulseRaw.value, pulseMin, pulseMax, pulseWeight, dismissAnim))
        }
    }

    val visibleSize = bubbleSizeDp.dp
    // Keep a fixed padding around the visible bubble for the pulsation.
    val containerSize = (bubbleSizeDp + BUBBLE_PADDING_DP * 2).dp
    val iconSize = bubbleIconSize(bubbleSizeDp)

    Box(
        modifier = Modifier.size(containerSize),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(visibleSize)
                .graphicsLayer {
                    val s = scale
                    scaleX = s
                    scaleY = s
                }
                .bubbleFace(bgColor, bubbleOpacity)
                .pointerInput(Unit) {
                    coroutineScope {
                        awaitPointerEventScope {
                            while (true) {
                                // Wait for finger down
                                val down = awaitPointerEvent()
                                if (down.type != PointerEventType.Press) continue
                                val downId = down.changes.firstOrNull()?.id ?: continue
                                val downPressure = down.changes.first().pressure

                                var isDragging = false
                                var isHolding = false
                                var released = false
                                var totalDrag = Offset.Zero

                                // Launch a timer for long press detection
                                val longPressJob = launch {
                                    delay(LONG_PRESS_MS)
                                    if (!isDragging && !released && downPressure >= PRESSURE_THRESHOLD) {
                                        isHolding = true
                                        isHoldMode = true
                                        onHoldStart()
                                    }
                                }

                                // Track movement until release
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == downId }

                                    if (change == null || !change.pressed) {
                                        // Finger lifted
                                        released = true
                                        longPressJob.cancel()

                                        when {
                                            isDragging -> onDragEnd()
                                            isHolding -> {
                                                isHoldMode = false
                                                onHoldEnd()
                                            }
                                            else -> onTap()
                                        }
                                        // Consume remaining changes
                                        event.changes.forEach { it.consume() }
                                        break
                                    }

                                    val delta = change.position - (change.previousPosition)
                                    totalDrag += delta

                                    if (!isDragging && !isHolding) {
                                        // Check if moved beyond tap slop → start drag
                                        if (abs(totalDrag.x) > TAP_SLOP_PX || abs(totalDrag.y) > TAP_SLOP_PX) {
                                            longPressJob.cancel()
                                            isDragging = true
                                            onDragStart()
                                        }
                                    }

                                    if (isDragging) {
                                        onDrag(delta)
                                    }

                                    change.consume()
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            // Transcription and cleanup can take several seconds; a spinning ring
            // tells the user the text is still on its way.
            if (phase == AppPhase.PROCESSING) {
                CircularProgressIndicator(
                    modifier = Modifier.size(visibleSize - 8.dp),
                    color = Color.White,
                    strokeWidth = 3.dp
                )
            }
            Icon(
                imageVector = bubbleIconFor(phase),
                contentDescription = "Dictation",
                tint = Color.White,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun BubbleControls(
    phase: AppPhase,
    onCancel: () -> Unit,
    onPauseResume: () -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(BUBBLE_CONTROL_GAP_DP.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BubbleControlButton(
            icon = Icons.Default.Close,
            contentDescription = "Cancel",
            onClick = onCancel
        )
        BubbleControlButton(
            icon = if (phase == AppPhase.PAUSED) Icons.Default.PlayArrow else Icons.Default.Pause,
            contentDescription = if (phase == AppPhase.PAUSED) "Resume" else "Pause",
            onClick = onPauseResume
        )
    }
}

@Composable
private fun BubbleControlButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(BUBBLE_CONTROL_BUTTON_DP.dp)
            .shadow(4.dp, CircleShape)
            // The fill shows on a light screen and the ring on a dark one.
            .background(Color(0xFF2B2B33).copy(alpha = 0.92f), CircleShape)
            .border(1.5.dp, Color.White.copy(alpha = 0.7f), CircleShape)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * Dismiss zone overlay matching the system PiP dismiss target:
 * full dark scrim + light circle with dark X at bottom center.
 */
@Composable
fun DismissZoneView(progress: Float) {
    val alpha by animateFloatAsState(
        targetValue = (progress * 2.5f).coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "dismissAlpha"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(alpha)
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.5f to Color.Black.copy(alpha = 0.25f),
                    1f to Color.Black.copy(alpha = 0.75f)
                )
            )
    ) {
        // Dismiss circle: matches system PiP style with Material You dynamic color
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 200.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.size(96.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                shadowElevation = 6.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Dismiss",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }
    }
}

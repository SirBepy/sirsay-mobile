package com.github.gafiatulin.parakeetflow.bubble

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.github.gafiatulin.parakeetflow.core.model.BubbleColors
import com.github.gafiatulin.parakeetflow.ui.theme.ParakeetFlowTheme
import kotlinx.coroutines.delay

private const val ENTER_MS = 240
private const val EXIT_MS = 160
private const val MORPH_MS = 320
private const val FADE_MS = 160
private const val NEWEST_ALPHA = 0.6f // the last word heard may still change
private const val LIVE_LINES = 4
private const val RESULT_LINES = 6
private const val NOTICE_LINES = 3
private const val LINE_DP = 24 // line height of bodyLarge
private const val PADDING_DP = 14
private const val STATUS_DP = 60 // status row and the gap above it
private const val SLOW_NOTE_DP = 52 // two lines of bodyMedium and the gap above them
private const val SLOW_AFTER_MS = 10_000L
private const val REVEAL_TICK_MS = 40L
internal const val PILL_DP = 48 // one touch target high
private val OnLight = Color(0xFF2B1D00)

/** Text colour that stays readable on any card colour the user picks. */
internal fun onColor(background: Color): Color =
    if (background.luminance() > 0.4f) OnLight else Color.White

enum class CardStage { LISTENING, TRANSCRIBING, REWRITING, DONE, NOTICE }

/** What the card shows: one card carries a dictation from the first word to the result. */
data class CardContent(val stage: CardStage, val words: String) {
    companion object {
        /**
         * [heard] is null while recording and holds the live words once recording stopped;
         * [raw] is the full transcript waiting for its rewrite, [result] the text about to be typed and
         * [notice] says why a dictation was not typed.
         */
        fun of(
            live: String,
            heard: String?,
            raw: String?,
            result: String?,
            notice: String? = null
        ): CardContent = when {
            notice != null -> CardContent(CardStage.NOTICE, notice)
            heard == null -> CardContent(CardStage.LISTENING, live)
            result != null -> CardContent(CardStage.DONE, result)
            raw != null -> CardContent(CardStage.REWRITING, raw)
            else -> CardContent(CardStage.TRANSCRIBING, heard)
        }
    }
}

/** The tallest the card gets in a stage, which is the size of its window. */
internal fun cardHeightDp(stopped: Boolean, oneLine: Boolean, fontScale: Float): Float {
    val lines = when {
        stopped -> RESULT_LINES
        oneLine -> 1
        else -> LIVE_LINES
    }
    val status = if (stopped) STATUS_DP + SLOW_NOTE_DP * fontScale else 0f
    return lines * LINE_DP * fontScale + PADDING_DP * 2 + status
}

internal fun noticeHeightDp(fontScale: Float): Float = NOTICE_LINES * LINE_DP * fontScale + PADDING_DP * 2

/**
 * Dark while listening, then the transcribing and words colours while the text is worked on.
 * [onRight] and [growsUp] pick the side it appears from, the one the bubble is on.
 */
@Composable
fun DictationCard(
    visibility: MutableTransitionState<Boolean>,
    content: CardContent,
    colors: BubbleColors,
    oneLine: Boolean,
    onRight: Boolean,
    growsUp: Boolean,
    onUseMine: () -> Unit,
    onClose: () -> Unit,
    onCancel: () -> Unit = {},
    // A spoken "press send" is about to be pressed; any tap on the card stops it.
    sending: Boolean = false,
    onCancelSend: () -> Unit = {},
    onToggleLines: () -> Unit = {},
    onDragStart: () -> Unit = {},
    onDrag: (Offset) -> Unit = {},
    onDragEnd: () -> Unit = {},
    // In the bubble's row, so it grows out of the bubble sideways, not up or down.
    inline: Boolean = false
) {
    ParakeetFlowTheme(darkTheme = true) {
        val stage = content.stage
        val working = stage == CardStage.TRANSCRIBING || stage == CardStage.REWRITING
        // Counted from stop, across both working stages.
        var slow by remember { mutableStateOf(false) }
        LaunchedEffect(working) {
            slow = false
            if (working) {
                delay(SLOW_AFTER_MS)
                slow = true
            }
        }
        val background by animateColorAsState(
            targetValue = when (stage) {
                CardStage.LISTENING, CardStage.NOTICE -> MaterialTheme.colorScheme.surfaceContainerHighest
                CardStage.TRANSCRIBING -> Color(colors.transcribing)
                CardStage.REWRITING, CardStage.DONE -> Color(colors.words)
            },
            animationSpec = tween(MORPH_MS),
            label = "background"
        )
        val foreground by animateColorAsState(
            targetValue = when (stage) {
                CardStage.LISTENING, CardStage.NOTICE -> MaterialTheme.colorScheme.onSurface
                CardStage.TRANSCRIBING -> onColor(Color(colors.transcribing))
                CardStage.REWRITING, CardStage.DONE -> onColor(Color(colors.words))
            },
            animationSpec = tween(MORPH_MS),
            label = "foreground"
        )

        val origin = TransformOrigin(
            if (onRight) 1f else 0f,
            if (inline) 0.5f else if (growsUp) 1f else 0f
        )
        AnimatedVisibility(
            visibleState = visibility,
            enter = fadeIn(tween(ENTER_MS)) +
                scaleIn(tween(ENTER_MS, easing = FastOutSlowInEasing), 0.92f, origin),
            exit = fadeOut(tween(EXIT_MS)) + scaleOut(tween(EXIT_MS), 0.92f, origin)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = background,
                contentColor = foreground,
                shadowElevation = 6.dp
            ) {
                Column(
                    Modifier
                        // The finished text is only there to be read, so a tap clears it.
                        .clickable(
                            enabled = stage == CardStage.DONE || stage == CardStage.NOTICE,
                            onClick = if (sending) onCancelSend else onClose
                        )
                        // The live words are tapped to switch between one line and several, and
                        // dragged to move the bubble they belong to.
                        .liveLineGestures(stage == CardStage.LISTENING, onToggleLines, onDragStart, onDrag, onDragEnd)
                        .animateContentSize(tween(MORPH_MS))
                        .padding(horizontal = 16.dp, vertical = PADDING_DP.dp)
                ) {
                    val maxLines = when {
                        stage != CardStage.LISTENING -> RESULT_LINES
                        oneLine -> 1
                        else -> LIVE_LINES
                    }
                    if (stage == CardStage.NOTICE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(content.words, style = MaterialTheme.typography.bodyLarge, color = foreground)
                        }
                    } else if (content.words.isNotBlank()) {
                        LatestWords(
                            content.words,
                            maxLines,
                            unsure = stage == CardStage.LISTENING,
                            color = foreground
                        )
                    } else if (stage == CardStage.LISTENING) {
                        Text(
                            "Listening...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(
                        visible = stage == CardStage.DONE && sending,
                        enter = fadeIn(tween(MORPH_MS)) + expandVertically(tween(MORPH_MS)),
                        exit = fadeOut(tween(FADE_MS)) + shrinkVertically(tween(MORPH_MS))
                    ) {
                        SendingRow(onCancelSend, foreground, background)
                    }
                    AnimatedVisibility(
                        visible = working && slow,
                        enter = fadeIn(tween(MORPH_MS)) + expandVertically(tween(MORPH_MS)),
                        exit = fadeOut(tween(FADE_MS)) + shrinkVertically(tween(MORPH_MS))
                    ) {
                        Text(
                            "This is taking a while. It is still being worked on.",
                            color = foreground,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                    AnimatedVisibility(
                        visible = working,
                        enter = fadeIn(tween(MORPH_MS)) + expandVertically(tween(MORPH_MS)),
                        exit = fadeOut(tween(FADE_MS)) + shrinkVertically(tween(MORPH_MS))
                    ) {
                        StatusRow(
                            rewriting = stage != CardStage.TRANSCRIBING,
                            foreground = foreground,
                            background = background,
                            onUseMine = onUseMine,
                            cancellable = slow,
                            onCancel = onCancel,
                            modifier = Modifier.padding(top = if (content.words.isBlank()) 0.dp else 12.dp)
                        )
                    }
                }
            }
        }
    }
}

/** A tap (finger lifted without moving past the touch slop) toggles the lines; moving past it drags. */
private fun Modifier.liveLineGestures(
    enabled: Boolean,
    onTap: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit
): Modifier = if (!enabled) this else pointerInput(onTap, onDragStart, onDrag, onDragEnd) {
    val slop = viewConfiguration.touchSlop
    awaitPointerEventScope {
        while (true) {
            val down = awaitFirstDown(requireUnconsumed = false)
            var total = Offset.Zero
            var dragging = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change == null || !change.pressed) {
                    if (dragging) onDragEnd() else onTap()
                    break
                }
                val delta = change.position - change.previousPosition
                total += delta
                if (!dragging && total.getDistance() > slop) {
                    dragging = true
                    onDragStart()
                }
                if (dragging) onDrag(delta)
                change.consume()
            }
        }
    }
}

/** Under the finished text while a spoken "press send" can still be stopped. */
@Composable
private fun SendingRow(onCancelSend: () -> Unit, foreground: Color, background: Color) {
    Row(
        // The button's height, so the row does not grow when it appears.
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Sending...", color = foreground, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.weight(1f))
        Button(
            onClick = onCancelSend,
            colors = ButtonDefaults.buttonColors(containerColor = foreground, contentColor = background)
        ) { Text("Cancel send") }
    }
}

/**
 * Once the text is in the field: a small pill beside the bubble with Fix, and what a spoken
 * spelling taught with its Undo. It covers little of the app and leaves on its own.
 */
@Composable
fun FixPill(
    visibility: MutableTransitionState<Boolean>,
    colors: BubbleColors,
    onRight: Boolean,
    learned: String?,
    onUndoLearned: () -> Unit,
    onFix: () -> Unit
) {
    ParakeetFlowTheme(darkTheme = true) {
        val background = Color(colors.words)
        val foreground = onColor(background)
        // Grows out of the bubble, which is on its outer side.
        val origin = TransformOrigin(if (onRight) 1f else 0f, 0.5f)
        AnimatedVisibility(
            visibleState = visibility,
            enter = fadeIn(tween(ENTER_MS)) +
                scaleIn(tween(ENTER_MS, easing = FastOutSlowInEasing), 0.92f, origin),
            exit = fadeOut(tween(EXIT_MS)) + scaleOut(tween(EXIT_MS), 0.92f, origin)
        ) {
            Surface(
                modifier = Modifier.height(PILL_DP.dp),
                shape = RoundedCornerShape(50),
                color = background,
                contentColor = foreground,
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.animateContentSize(tween(MORPH_MS)).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val buttons = ButtonDefaults.textButtonColors(contentColor = foreground)
                    if (learned != null) {
                        Text(
                            learned,
                            color = foreground,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp).widthIn(max = 140.dp)
                        )
                        TextButton(onClick = onUndoLearned, colors = buttons) { Text("Undo") }
                    }
                    TextButton(onClick = onFix, colors = buttons) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Fix")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusRow(
    rewriting: Boolean,
    foreground: Color,
    background: Color,
    onUseMine: () -> Unit,
    cancellable: Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        // The button's height, so the row does not grow when it appears.
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(Modifier.size(16.dp), color = foreground, strokeWidth = 2.dp)
            AnimatedContent(
                targetState = if (rewriting) "Rewriting..." else "Transcribing...",
                transitionSpec = { fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS)) },
                label = "status"
            ) { Text(it, color = foreground, style = MaterialTheme.typography.bodyMedium) }
        }
        // Cancel is last, so "Use mine" appearing never lands under a finger aimed at it.
        Row(verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                visible = rewriting,
                enter = fadeIn(tween(MORPH_MS)) + scaleIn(tween(MORPH_MS), initialScale = 0.92f)
            ) {
                Button(
                    onClick = onUseMine,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = foreground,
                        contentColor = background
                    )
                ) { Text("Use mine") }
            }
            AnimatedVisibility(
                visible = cancellable,
                enter = fadeIn(tween(MORPH_MS)) + scaleIn(tween(MORPH_MS), initialScale = 0.92f)
            ) {
                TextButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.textButtonColors(contentColor = foreground)
                ) { Text("Cancel") }
            }
        }
    }
}

/** The newest [maxLines] lines of [words]; new letters are written in one after the other. */
@Composable
private fun LatestWords(words: String, maxLines: Int, unsure: Boolean, color: Color) {
    val tokens = remember(words) { revealUnits(words) }
    val reveal = remember { WordReveal() }
    val resolver = LocalContext.current.contentResolver
    remember(words) {
        // Animations off in the system settings: show the words at once.
        val animate = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        reveal.update(
            tokens,
            SystemClock.uptimeMillis(),
            animate,
            stagger = if (unsure) WordReveal.STAGGER_MS else 0L
        )
    }
    // Only ticks while letters are being written in; nothing runs once the line is settled.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(words) {
        while (!reveal.isDone(SystemClock.uptimeMillis())) {
            // About 25 steps a second: every step lays out the whole line again, and a letter fading
            // in reads the same at this rate as at the screen's 60 or 120.
            delay(REVEAL_TICK_MS)
            tick++
        }
    }

    val now = SystemClock.uptimeMillis().also { tick }
    val text = buildAnnotatedString {
        // A letter still waiting is left out, not drawn invisible: invisible letters at the end
        // would push every visible one off the start of a one-line card. Settled letters share
        // one span, so a tick does not build a span per letter.
        val runs = revealRuns(
            tokens,
            alphaOf = { reveal.alpha(it, now) },
            hideWaiting = unsure,
            dimFrom = if (unsure) tokens.lastIndexOf(" ") + 1 else Int.MAX_VALUE,
            dimTo = NEWEST_ALPHA
        )
        for (run in runs) {
            withStyle(SpanStyle(color = color.copy(alpha = color.alpha * run.alpha))) { append(run.text) }
        }
    }

    if (maxLines == 1) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.StartEllipsis
        )
    } else {
        val scroll = rememberScrollState()
        LaunchedEffect(Unit) {
            snapshotFlow { scroll.maxValue }.collect { scroll.animateScrollTo(it) }
        }
        // Whole lines only, so the oldest one is never half cut off.
        val lineHeight = with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() }
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = lineHeight * maxLines)
                .verticalScroll(scroll, enabled = false)
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

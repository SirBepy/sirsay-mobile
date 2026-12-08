package com.github.gafiatulin.parakeetflow.bubble

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.github.gafiatulin.parakeetflow.ui.theme.ParakeetFlowTheme

private const val ENTER_MS = 240
private const val EXIT_MS = 160
private const val WORD_FADE_MS = 200
private const val NEWEST_ALPHA = 0.6f // the last word may still change
private const val LINES = 4
private const val LINE_DP = 24 // line height of bodyLarge
private const val PADDING_DP = 14

/** The tallest the panel gets, which is the size of its window. */
internal fun liveWordsHeightDp(oneLine: Boolean, fontScale: Float): Float =
    (if (oneLine) 1 else LINES) * LINE_DP * fontScale + PADDING_DP * 2

/** The words heard so far, newest at the end; [words] is empty before the first one. */
@Composable
fun LiveWordsPanel(
    visibility: MutableTransitionState<Boolean>,
    words: String,
    oneLine: Boolean,
    growsUp: Boolean,
    onRight: Boolean
) {
    ParakeetFlowTheme(darkTheme = true) {
        // Grows out of, and back into, the side the bubble is on.
        val origin = TransformOrigin(if (onRight) 1f else 0f, if (growsUp) 1f else 0f)
        AnimatedVisibility(
            visibleState = visibility,
            enter = fadeIn(tween(ENTER_MS)) +
                scaleIn(tween(ENTER_MS, easing = FastOutSlowInEasing), 0.92f, origin),
            exit = fadeOut(tween(EXIT_MS)) + scaleOut(tween(EXIT_MS), 0.92f, origin)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp
            ) {
                Box(Modifier.padding(horizontal = 16.dp, vertical = PADDING_DP.dp)) {
                    if (words.isBlank()) {
                        Text(
                            "Listening...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LatestWords(words, oneLine)
                    }
                }
            }
        }
    }
}

@Composable
private fun LatestWords(words: String, oneLine: Boolean) {
    val tokens = remember(words) { words.trim().split(Regex("\\s+")) }
    val previous = remember { arrayOf(emptyList<String>()) }
    // Only words that changed fade in; the ones already read stay put.
    val unchanged = remember(words) {
        tokens.zip(previous[0]).takeWhile { (now, before) -> now == before }.size
            .also { previous[0] = tokens }
    }
    val fade = remember(words) { Animatable(0f) }
    LaunchedEffect(words) { fade.animateTo(1f, tween(WORD_FADE_MS)) }

    val color = MaterialTheme.colorScheme.onSurface
    val text = buildAnnotatedString {
        tokens.forEachIndexed { index, token ->
            var alpha = if (index < unchanged) 1f else fade.value
            if (index == tokens.lastIndex) alpha *= NEWEST_ALPHA
            if (index > 0) append(' ')
            withStyle(SpanStyle(color = color.copy(alpha = alpha))) { append(token) }
        }
    }

    if (oneLine) {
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
                .animateContentSize(tween(ENTER_MS))
                .heightIn(max = lineHeight * LINES)
                .verticalScroll(scroll, enabled = false)
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

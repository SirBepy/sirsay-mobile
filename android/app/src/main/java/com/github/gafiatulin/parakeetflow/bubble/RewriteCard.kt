package com.github.gafiatulin.parakeetflow.bubble

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.util.lerp
import com.github.gafiatulin.parakeetflow.core.model.BubbleColors
import com.github.gafiatulin.parakeetflow.ui.theme.ParakeetFlowTheme

private const val MORPH_MS = 320
private const val FADE_MS = 160
private const val WORD_FADE_MS = 200
private const val WORD_STAGGER_MS = 40
private const val MAX_STAGGER_MS = 600
private val OnLight = Color(0xFF2B1D00)

/** Text colour that stays readable on any card colour the user picks. */
internal fun onColor(background: Color): Color =
    if (background.luminance() > 0.4f) OnLight else Color.White

/**
 * The bubble grown into a card. It starts in the transcribing colour, takes the words colour when
 * [words] arrive and shrinks back to the idle bubble once [visibility] targets false.
 * [onRight] and [growsUp] pick the corner that stays on the bubble.
 */
@Composable
fun RewriteCard(
    visibility: MutableTransitionState<Boolean>,
    words: String?,
    bubbleSizeDp: Int,
    colors: BubbleColors,
    onRight: Boolean,
    growsUp: Boolean,
    onUseMine: () -> Unit
) {
    ParakeetFlowTheme(darkTheme = true) {
        val transition = rememberTransition(visibility, label = "card")
        val open by transition.animateFloat(
            transitionSpec = { tween(MORPH_MS, easing = FastOutSlowInEasing) },
            label = "open"
        ) { if (it) 1f else 0f }

        val leaving = !visibility.targetState
        val cardColor = Color(if (words == null) colors.transcribing else colors.words)
        val background by animateColorAsState(
            targetValue = if (leaving) Color(colors.idle) else cardColor,
            animationSpec = tween(MORPH_MS),
            label = "background"
        )
        val foreground by animateColorAsState(
            targetValue = if (leaving) Color.White else onColor(cardColor),
            animationSpec = tween(MORPH_MS),
            label = "foreground"
        )

        val circle = bubbleSizeDp.dp
        val shape = RoundedCornerShape(lerp(circle / 2, 24.dp, open))
        val corner = when {
            growsUp && onRight -> Alignment.BottomEnd
            growsUp -> Alignment.BottomStart
            onRight -> Alignment.TopEnd
            else -> Alignment.TopStart
        }

        Box(
            Modifier
                .shadow(6.dp, shape)
                .clip(shape)
                .background(background)
                .layout { measurable, constraints ->
                    // The content is laid out at full size and uncovered as the circle grows.
                    val full = measurable.measure(Constraints.fixedWidth(constraints.maxWidth))
                    val start = circle.roundToPx()
                    val width = lerp(start, full.width, open)
                    val height = lerp(start, full.height, open)
                    layout(width, height) {
                        full.place(
                            if (onRight) width - full.width else 0,
                            if (growsUp) height - full.height else 0
                        )
                    }
                }
        ) {
            Column(
                Modifier
                    .alpha(((open - 0.5f) * 2f).coerceIn(0f, 1f))
                    .heightIn(min = circle)
                    .animateContentSize(tween(MORPH_MS))
                    .padding(16.dp)
            ) {
                if (words != null) {
                    AppearingWords(words, foreground, Modifier.padding(bottom = 12.dp))
                }
                Row(
                    // The button's height, so the row does not grow when it appears.
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp), color = foreground, strokeWidth = 2.dp
                        )
                        AnimatedContent(
                            targetState = if (words == null) "Transcribing..." else "Rewriting...",
                            transitionSpec = { fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS)) },
                            label = "status"
                        ) { Text(it, color = foreground, style = MaterialTheme.typography.bodyMedium) }
                    }
                    AnimatedVisibility(
                        visible = words != null,
                        enter = fadeIn(tween(MORPH_MS)) + scaleIn(tween(MORPH_MS), initialScale = 0.92f)
                    ) {
                        Button(
                            onClick = onUseMine,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = onColor(cardColor),
                                contentColor = cardColor
                            )
                        ) { Text("Use mine") }
                    }
                }
            }
            // The bubble's icon, on the corner it grows from.
            Box(Modifier.matchParentSize(), contentAlignment = corner) {
                Box(
                    Modifier.size(circle).alpha((1f - open * 2f).coerceIn(0f, 1f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (leaving) Icons.Default.MicOff else Icons.Default.Sync,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size((bubbleSizeDp * 30 / 64).dp)
                    )
                }
            }
        }
    }
}

/** Fades the words in one after another; they are all laid out from the first frame. */
@Composable
private fun AppearingWords(text: String, color: Color, modifier: Modifier = Modifier) {
    val tokens = remember(text) { text.trim().split(Regex("\\s+")) }
    val stagger = minOf(WORD_STAGGER_MS, MAX_STAGGER_MS / tokens.size.coerceAtLeast(1))
    val totalMs = stagger * (tokens.size - 1) + WORD_FADE_MS
    val elapsed = remember(text) { Animatable(0f) }
    LaunchedEffect(text) {
        elapsed.animateTo(totalMs.toFloat(), tween(totalMs, easing = LinearEasing))
    }
    Text(
        text = buildAnnotatedString {
            tokens.forEachIndexed { index, token ->
                val alpha = ((elapsed.value - index * stagger) / WORD_FADE_MS).coerceIn(0f, 1f)
                if (index > 0) append(' ')
                withStyle(SpanStyle(color = color.copy(alpha = alpha))) { append(token) }
            }
        },
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 6,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
}

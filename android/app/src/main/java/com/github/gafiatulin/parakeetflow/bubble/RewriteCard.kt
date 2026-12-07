package com.github.gafiatulin.parakeetflow.bubble

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.github.gafiatulin.parakeetflow.ui.theme.ParakeetFlowTheme
import com.github.gafiatulin.parakeetflow.ui.theme.SirIndigo

private const val ENTER_MS = 220
private const val EXIT_MS = 160
private const val WORD_FADE_MS = 200
private const val WORD_STAGGER_MS = 40
private const val MAX_STAGGER_MS = 600

/** [words] is null while transcribing. The card leaves once [visibility] targets false. */
@Composable
fun RewriteCard(
    visibility: MutableTransitionState<Boolean>,
    words: String?,
    onUseMine: () -> Unit
) {
    ParakeetFlowTheme(darkTheme = true) {
        AnimatedVisibility(
            visibleState = visibility,
            enter = fadeIn(tween(ENTER_MS)) + scaleIn(tween(ENTER_MS), initialScale = 0.92f),
            exit = fadeOut(tween(EXIT_MS)) + scaleOut(tween(EXIT_MS), targetScale = 0.95f)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 8.dp,
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(Modifier.animateContentSize(tween(ENTER_MS)).padding(16.dp)) {
                    if (words != null) {
                        AppearingWords(words, Modifier.padding(bottom = 12.dp))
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
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            AnimatedContent(
                                targetState = if (words == null) "Transcribing..." else "Rewriting...",
                                transitionSpec = { fadeIn(tween(EXIT_MS)) togetherWith fadeOut(tween(EXIT_MS)) },
                                label = "status"
                            ) { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                        AnimatedVisibility(
                            visible = words != null,
                            enter = fadeIn(tween(ENTER_MS)) + scaleIn(tween(ENTER_MS), initialScale = 0.92f)
                        ) {
                            Button(
                                onClick = onUseMine,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SirIndigo,
                                    contentColor = Color.White
                                )
                            ) { Text("Use mine") }
                        }
                    }
                }
            }
        }
    }
}

/** Fades the words in one after another; they are all laid out from the first frame. */
@Composable
private fun AppearingWords(text: String, modifier: Modifier = Modifier) {
    val tokens = remember(text) { text.trim().split(Regex("\\s+")) }
    val stagger = minOf(WORD_STAGGER_MS, MAX_STAGGER_MS / tokens.size.coerceAtLeast(1))
    val totalMs = stagger * (tokens.size - 1) + WORD_FADE_MS
    val elapsed = remember(text) { Animatable(0f) }
    LaunchedEffect(text) {
        elapsed.animateTo(totalMs.toFloat(), tween(totalMs, easing = LinearEasing))
    }
    val color = MaterialTheme.colorScheme.onSurface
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

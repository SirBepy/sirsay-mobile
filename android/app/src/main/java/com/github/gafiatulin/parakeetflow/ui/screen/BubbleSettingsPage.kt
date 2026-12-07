package com.github.gafiatulin.parakeetflow.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.github.gafiatulin.parakeetflow.bubble.bubbleFace
import com.github.gafiatulin.parakeetflow.bubble.bubbleIconSize
import com.github.gafiatulin.parakeetflow.service.DictationService
import com.github.gafiatulin.parakeetflow.viewmodel.SettingsViewModel

private const val MIN_SIZE_DP = 48
private const val MAX_SIZE_DP = 96

@Composable
fun BubbleSettingsPage(onBack: () -> Unit, settingsViewModel: SettingsViewModel) {
    val context = LocalContext.current
    val settings by settingsViewModel.settings.collectAsState()
    fun refreshBubble() = context.sendToDictationService(DictationService.ACTION_REFRESH_BUBBLE)

    // Held here so the preview follows the finger before the value is saved.
    var sizeSlider by remember(settings.bubbleSizeDp) {
        mutableFloatStateOf(settings.bubbleSizeDp.toFloat())
    }
    var opacitySlider by remember(settings.bubbleOpacity) {
        mutableFloatStateOf(settings.bubbleOpacity)
    }

    SettingsPage(
        group = SettingsGroup.BUBBLE,
        onBack = onBack,
        header = { BubblePreview(sizeSlider.toInt(), Color(settings.bubbleColor), opacitySlider) }
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text("Bubble size: ${sizeSlider.toInt()} dp", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = sizeSlider,
                onValueChange = { sizeSlider = it },
                onValueChangeFinished = {
                    settingsViewModel.setBubbleSizeDp(sizeSlider.toInt())
                    refreshBubble()
                },
                valueRange = MIN_SIZE_DP.toFloat()..MAX_SIZE_DP.toFloat()
            )
        }

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text("Bubble opacity: ${(opacitySlider * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = opacitySlider,
                onValueChange = { opacitySlider = it },
                onValueChangeFinished = {
                    settingsViewModel.setBubbleOpacity(opacitySlider)
                    refreshBubble()
                },
                valueRange = 0.3f..1f
            )
        }

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text("Bubble color", style = MaterialTheme.typography.bodyMedium)
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BUBBLE_COLOR_PRESETS.forEach { argb ->
                    val selected = settings.bubbleColor == argb
                    val ringWidth by animateDpAsState(
                        if (selected) 3.dp else 1.dp, tween(150), label = "ringWidth"
                    )
                    val ringColor by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.outlineVariant,
                        tween(150), label = "ringColor"
                    )
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(argb), CircleShape)
                            .border(ringWidth, ringColor, CircleShape)
                            .clickable {
                                settingsViewModel.setBubbleColor(argb)
                                refreshBubble()
                            }
                    )
                }
            }
        }

        SwitchItem(
            title = "Lingering Bubble",
            description = "Keep bubble visible when no text field is focused",
            checked = settings.lingeringBubble,
            onCheckedChange = { settingsViewModel.setLingeringBubble(it) }
        )
        SwitchItem(
            title = "Controls beside bubble",
            description = "Show pause/cancel left or right of the bubble by edge, instead of below",
            checked = settings.bubbleControlsBeside,
            onCheckedChange = {
                settingsViewModel.setBubbleControlsBeside(it)
                refreshBubble()
            }
        )
    }
}

/** The idle bubble at the size it floats at. Fixed height, so the sliders never move. */
@Composable
private fun BubblePreview(sizeDp: Int, color: Color, opacity: Float) {
    val shownColor by animateColorAsState(color, tween(150), label = "previewColor")
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Box(
            modifier = Modifier.height((MAX_SIZE_DP + 32).dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier.size(sizeDp.dp).bubbleFace(shownColor, opacity),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.MicOff,
                    contentDescription = "Bubble preview",
                    tint = Color.White,
                    modifier = Modifier.size(bubbleIconSize(sizeDp))
                )
            }
        }
    }
}

/** Preset idle-bubble colors (packed ARGB), offered as swatches. */
private val BUBBLE_COLOR_PRESETS = listOf(
    0xFF4F46E5.toInt(), // indigo (default)
    0xFF4CAF50.toInt(), // green
    0xFF2196F3.toInt(), // blue
    0xFF9C27B0.toInt(), // purple
    0xFFF44336.toInt(), // red
    0xFFFF9800.toInt(), // orange
    0xFF009688.toInt(), // teal
    0xFF607D8B.toInt(), // blue gray
    0xFF000000.toInt()  // black
)

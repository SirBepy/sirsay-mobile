package com.github.gafiatulin.parakeetflow.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.github.gafiatulin.parakeetflow.bubble.CardContent
import com.github.gafiatulin.parakeetflow.bubble.CardStage
import com.github.gafiatulin.parakeetflow.bubble.DictationCard
import com.github.gafiatulin.parakeetflow.bubble.bubbleFace
import com.github.gafiatulin.parakeetflow.bubble.bubbleIconSize
import com.github.gafiatulin.parakeetflow.core.model.BubbleColors
import com.github.gafiatulin.parakeetflow.service.DictationService
import com.github.gafiatulin.parakeetflow.viewmodel.SettingsViewModel

private const val MIN_SIZE_DP = 48
private const val MAX_SIZE_DP = 96
private const val STAGE_DP = 208
private const val SAMPLE_WORDS = "Um, can you check if the shop still has the green mesh?"

/** The moments of a dictation that have their own colour. */
private enum class Moment(val label: String, val isBubble: Boolean) {
    WAITING("1. Waiting", true),
    RECORDING("2. Recording", true),
    TRANSCRIBING("3. Transcribing", false),
    WORDS("4. Your words, cleaning up", false)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LookScreen(onBack: () -> Unit, settingsViewModel: SettingsViewModel) {
    val context = LocalContext.current
    val settings by settingsViewModel.settings.collectAsState()
    var moment by rememberSaveable { mutableStateOf(Moment.WAITING) }
    fun refreshBubble() = context.sendToDictationService(DictationService.ACTION_REFRESH_BUBBLE)

    // Held here so the preview follows the finger before the value is saved.
    var sizeSlider by remember(settings.bubbleSizeDp) {
        mutableFloatStateOf(settings.bubbleSizeDp.toFloat())
    }
    var opacitySlider by remember(settings.bubbleOpacity) {
        mutableFloatStateOf(settings.bubbleOpacity)
    }

    val selectedColor = when (moment) {
        Moment.WAITING -> settings.bubbleColor
        Moment.RECORDING -> settings.recordingColor
        Moment.TRANSCRIBING -> settings.transcribingColor
        Moment.WORDS -> settings.wordsColor
    }
    fun setColor(argb: Int) {
        when (moment) {
            Moment.WAITING -> settingsViewModel.setBubbleColor(argb)
            Moment.RECORDING -> settingsViewModel.setRecordingColor(argb)
            Moment.TRANSCRIBING -> settingsViewModel.setTranscribingColor(argb)
            Moment.WORDS -> settingsViewModel.setWordsColor(argb)
        }
        refreshBubble()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("Look") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Outside the scroll, so the preview stays in view while editing.
            MomentPreview(moment, settings.bubbleColors, sizeSlider.toInt(), opacitySlider)

            Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                MomentPicker(moment) { moment = it }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BUBBLE_COLOR_PRESETS.forEach { argb ->
                        Swatch(argb, selected = selectedColor == argb) { setColor(argb) }
                    }
                }

                // Size and opacity belong to the round bubble, not to the card.
                AnimatedVisibility(visible = moment.isBubble) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                        Text("Size: ${sizeSlider.toInt()} dp", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = sizeSlider,
                            onValueChange = { sizeSlider = it },
                            onValueChangeFinished = {
                                settingsViewModel.setBubbleSizeDp(sizeSlider.toInt())
                                refreshBubble()
                            },
                            valueRange = MIN_SIZE_DP.toFloat()..MAX_SIZE_DP.toFloat()
                        )
                        Text("Opacity: ${(opacitySlider * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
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
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                SwitchItem(
                    title = "Stay on screen after typing",
                    description = "The bubble stays when you leave a text box",
                    checked = settings.lingeringBubble,
                    onCheckedChange = { settingsViewModel.setLingeringBubble(it) }
                )
                StayDemo(Color(settings.bubbleColor), settings.lingeringBubble)

                SwitchItem(
                    title = "Live words on one line",
                    description = "While recording, show only the latest line instead of up to four",
                    checked = settings.liveWordsOneLine,
                    onCheckedChange = {
                        settingsViewModel.setLiveWordsOneLine(it)
                        refreshBubble()
                    }
                )

                SwitchItem(
                    title = "Controls beside bubble",
                    description = "Show pause and cancel next to the bubble instead of below it",
                    checked = settings.bubbleControlsBeside,
                    onCheckedChange = {
                        settingsViewModel.setBubbleControlsBeside(it)
                        refreshBubble()
                    }
                )
            }
        }
    }
}

@Composable
private fun MomentPicker(moment: Moment, onPick: (Moment) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("Which moment") },
        trailingContent = {
            Box {
                OutlinedButton(onClick = { open = true }) {
                    Text(moment.label)
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    Moment.entries.forEach {
                        DropdownMenuItem(
                            text = { Text(it.label) },
                            onClick = {
                                open = false
                                onPick(it)
                            }
                        )
                    }
                }
            }
        }
    )
}

/** The chosen moment at the size it appears on screen, using the real card for the card moments. */
@Composable
private fun MomentPreview(moment: Moment, colors: BubbleColors, sizeDp: Int, opacity: Float) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        AnimatedContent(
            targetState = moment,
            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
            modifier = Modifier.height(STAGE_DP.dp),
            label = "moment"
        ) { shown ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (shown.isBubble) {
                    val color by animateColorAsState(
                        Color(if (shown == Moment.RECORDING) colors.recording else colors.idle),
                        tween(150), label = "previewColor"
                    )
                    Box(
                        modifier = Modifier.size(sizeDp.dp).bubbleFace(color, opacity),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (shown == Moment.RECORDING) Icons.Default.Mic else Icons.Default.MicOff,
                            contentDescription = "Bubble preview",
                            tint = Color.White,
                            modifier = Modifier.size(bubbleIconSize(sizeDp))
                        )
                    }
                } else {
                    val visibility = remember { MutableTransitionState(false).apply { targetState = true } }
                    Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        DictationCard(
                            visibility = visibility,
                            content = if (shown == Moment.WORDS) {
                                CardContent(CardStage.REWRITING, SAMPLE_WORDS)
                            } else {
                                CardContent(CardStage.TRANSCRIBING, "")
                            },
                            colors = colors,
                            oneLine = false,
                            onRight = true,
                            growsUp = false,
                            onUseMine = {},
                            onClose = {}
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Swatch(argb: Int, selected: Boolean, onClick: () -> Unit) {
    val ringWidth by animateDpAsState(if (selected) 3.dp else 1.dp, tween(150), label = "ringWidth")
    val ringColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
        tween(150), label = "ringColor"
    )
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(Color(argb), CircleShape)
            .border(ringWidth, ringColor, CircleShape)
            .clickable(onClick = onClick)
    )
}

/** Two looping miniatures: a text box loses focus, and the bubble leaves or stays. */
@Composable
private fun StayDemo(bubble: Color, stays: Boolean) {
    val loop = rememberInfiniteTransition(label = "stay")
    val focused by loop.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            keyframes {
                durationMillis = 3600
                1f at 0
                1f at 1600
                0f at 1850
                0f at 3350
                1f at 3600
            },
            RepeatMode.Restart
        ),
        label = "focus"
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Miniature("Off: it leaves", !stays, focused, focused, bubble, Modifier.weight(1f))
        Miniature("On: it stays", stays, focused, 1f, bubble, Modifier.weight(1f))
    }
}

@Composable
private fun Miniature(
    caption: String,
    chosen: Boolean,
    focus: Float,
    bubbleAlpha: Float,
    bubble: Color,
    modifier: Modifier
) {
    val border by animateColorAsState(
        if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent,
        tween(150), label = "chosen"
    )
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(104.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                .border(2.dp, border, RoundedCornerShape(12.dp))
                .padding(12.dp)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .border(
                        2.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.2f + 0.8f * focus),
                        RoundedCornerShape(8.dp)
                    )
            )
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(32.dp)
                    .alpha(bubbleAlpha)
                    .background(bubble, CircleShape)
            )
        }
        Text(caption, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Preset colors (packed ARGB), offered as swatches for every moment. */
private val BUBBLE_COLOR_PRESETS = listOf(
    0xFF4F46E5.toInt(), // indigo
    0xFFF44336.toInt(), // red
    0xFFFFC107.toInt(), // amber
    0xFF4CAF50.toInt(), // green
    0xFF2196F3.toInt(), // blue
    0xFF9C27B0.toInt(), // purple
    0xFFFF9800.toInt(), // orange
    0xFF009688.toInt(), // teal
    0xFF607D8B.toInt(), // blue gray
    0xFF000000.toInt()  // black
)

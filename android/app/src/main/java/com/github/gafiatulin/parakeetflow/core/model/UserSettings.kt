package com.github.gafiatulin.parakeetflow.core.model

data class UserSettings(
    val llmEnabled: Boolean = true,
    val fillerFilterEnabled: Boolean = true,
    val allowEmDashes: Boolean = false,
    val hapticFeedback: Boolean = false,
    val audioFeedback: Boolean = false,
    val bubblePosition: BubblePosition = BubblePosition(x = -1, y = -1),
    val autoCapitalize: Boolean = true,
    val autoPunctuation: Boolean = true,
    val llmGpu: Boolean = true,
    // Start listening, and load the models, when the phone starts or the app is updated.
    val loadAtStart: Boolean = true,
    val lingeringBubble: Boolean = false,
    val hfToken: String = "",
    // Bubble appearance
    val bubbleSizeDp: Int = 64,
    val bubbleColor: Int = DEFAULT_BUBBLE_COLOR,
    val bubbleOpacity: Float = 1f,
    val recordingColor: Int = DEFAULT_RECORDING_COLOR,
    val transcribingColor: Int = DEFAULT_TRANSCRIBING_COLOR,
    val wordsColor: Int = DEFAULT_BUBBLE_COLOR,
    // While recording, show pause/cancel beside the bubble on the inward side
    // instead of below it.
    val bubbleControlsBeside: Boolean = true,
    // The words shown while recording: one line, or a card of up to four.
    val liveWordsOneLine: Boolean = true,
    // Spoken commands. Both key presses are off until chosen: a stray one sends a message.
    val spokenLineBreaks: Boolean = true,
    val pressEnterEnabled: Boolean = false,
    val pressSendEnabled: Boolean = false,
    // Cloud cleanup: off until the user chooses it. The API key is never part of the settings
    // (see CloudKeyStore).
    val cloudCleanupEnabled: Boolean = false,
    val cloudProvider: CloudProvider = CloudProvider.ANTHROPIC,
    val cloudBaseUrl: String = CloudProvider.DEFAULT_OPENAI_URL,
    val cloudModel: String = CloudProvider.DEFAULT_ANTHROPIC_MODEL,
    // Transcript export
    val mdExportEnabled: Boolean = false,
    val exportFolderUri: String = "",
    val mdContentMode: MdContentMode = MdContentMode.FINAL,
    val mdFrontmatter: Boolean = true,
    val audioExportEnabled: Boolean = false,
    val audioFolderUri: String = ""
) {
    val bubbleColors: BubbleColors
        get() = BubbleColors(bubbleColor, recordingColor, transcribingColor, wordsColor)

    val cloudConfig: CloudConfig
        get() = CloudConfig(cloudCleanupEnabled, cloudProvider, cloudBaseUrl, cloudModel)
}

/** One packed ARGB colour per moment of a dictation. */
data class BubbleColors(val idle: Int, val recording: Int, val transcribing: Int, val words: Int)

/** Which text a saved Markdown transcript should contain. */
enum class MdContentMode {
    FINAL,
    RAW,
    FULL
}

/** Default idle bubble color (SirIndigo, 0xFF4F46E5) as a packed ARGB int. */
const val DEFAULT_BUBBLE_COLOR: Int = 0xFF4F46E5.toInt()
const val DEFAULT_RECORDING_COLOR: Int = 0xFFF44336.toInt()
const val DEFAULT_TRANSCRIBING_COLOR: Int = 0xFFFFC107.toInt()

data class BubblePosition(val x: Int, val y: Int)

package com.github.gafiatulin.parakeetflow.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.github.gafiatulin.parakeetflow.core.model.BubblePosition
import com.github.gafiatulin.parakeetflow.core.model.CloudProvider
import com.github.gafiatulin.parakeetflow.core.model.DEFAULT_BUBBLE_COLOR
import com.github.gafiatulin.parakeetflow.core.model.DEFAULT_RECORDING_COLOR
import com.github.gafiatulin.parakeetflow.core.model.DEFAULT_TRANSCRIBING_COLOR
import com.github.gafiatulin.parakeetflow.core.model.MdContentMode
import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class PreferencesDataStore @Inject constructor(
    @param:ApplicationContext private val context: Context
) {
    private object Keys {
        val LLM_ENABLED = booleanPreferencesKey("llm_enabled")
        val FILLER_FILTER_ENABLED = booleanPreferencesKey("filler_filter_enabled")
        val ALLOW_EM_DASHES = booleanPreferencesKey("allow_em_dashes")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val AUDIO_FEEDBACK = booleanPreferencesKey("audio_feedback")
        val BUBBLE_POSITION_X = intPreferencesKey("bubble_position_x")
        val BUBBLE_POSITION_Y = intPreferencesKey("bubble_position_y")
        val AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize")
        val AUTO_PUNCTUATION = booleanPreferencesKey("auto_punctuation")
        val LLM_GPU = booleanPreferencesKey("llm_gpu")
        val LINGERING_BUBBLE = booleanPreferencesKey("lingering_bubble")
        val HF_TOKEN = stringPreferencesKey("hf_token")
        val BUBBLE_SIZE_DP = intPreferencesKey("bubble_size_dp")
        val BUBBLE_COLOR = intPreferencesKey("bubble_color")
        val BUBBLE_OPACITY = floatPreferencesKey("bubble_opacity")
        val RECORDING_COLOR = intPreferencesKey("recording_color")
        val TRANSCRIBING_COLOR = intPreferencesKey("transcribing_color")
        val WORDS_COLOR = intPreferencesKey("words_color")
        // Only read once, to move the old Words tab into the glossary file.
        val CUSTOM_WORDS = stringPreferencesKey("custom_words")
        val BUBBLE_CONTROLS_BESIDE = booleanPreferencesKey("bubble_controls_beside")
        val LIVE_WORDS_ONE_LINE = booleanPreferencesKey("live_words_one_line")
        val SPOKEN_LINE_BREAKS = booleanPreferencesKey("spoken_line_breaks")
        val PRESS_ENTER_ENABLED = booleanPreferencesKey("press_enter_enabled")
        val PRESS_SEND_ENABLED = booleanPreferencesKey("press_send_enabled")
        val MD_EXPORT_ENABLED = booleanPreferencesKey("md_export_enabled")
        val EXPORT_FOLDER_URI = stringPreferencesKey("export_folder_uri")
        val MD_CONTENT_MODE = stringPreferencesKey("md_content_mode")
        val MD_FRONTMATTER = booleanPreferencesKey("md_frontmatter")
        val AUDIO_EXPORT_ENABLED = booleanPreferencesKey("audio_export_enabled")
        val AUDIO_FOLDER_URI = stringPreferencesKey("audio_folder_uri")
        val LOAD_AT_START = booleanPreferencesKey("load_at_start")
        // The cloud API key is deliberately not here: it lives in CloudKeyStore, encrypted.
        val CLOUD_ENABLED = booleanPreferencesKey("cloud_cleanup_enabled")
        val CLOUD_PROVIDER = stringPreferencesKey("cloud_cleanup_provider")
        val CLOUD_BASE_URL = stringPreferencesKey("cloud_cleanup_base_url")
        val CLOUD_MODEL = stringPreferencesKey("cloud_cleanup_model")
    }

    val settings: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        UserSettings(
            llmEnabled = prefs[Keys.LLM_ENABLED] ?: true,
            fillerFilterEnabled = prefs[Keys.FILLER_FILTER_ENABLED] ?: true,
            allowEmDashes = prefs[Keys.ALLOW_EM_DASHES] ?: false,
            hapticFeedback = prefs[Keys.HAPTIC_FEEDBACK] ?: false,
            audioFeedback = prefs[Keys.AUDIO_FEEDBACK] ?: false,
            bubblePosition = BubblePosition(
                x = prefs[Keys.BUBBLE_POSITION_X] ?: -1,
                y = prefs[Keys.BUBBLE_POSITION_Y] ?: -1
            ),
            autoCapitalize = prefs[Keys.AUTO_CAPITALIZE] ?: true,
            autoPunctuation = prefs[Keys.AUTO_PUNCTUATION] ?: true,
            llmGpu = prefs[Keys.LLM_GPU] ?: true,
            loadAtStart = prefs[Keys.LOAD_AT_START] ?: true,
            lingeringBubble = prefs[Keys.LINGERING_BUBBLE] ?: false,
            hfToken = prefs[Keys.HF_TOKEN] ?: "",
            bubbleSizeDp = prefs[Keys.BUBBLE_SIZE_DP] ?: 64,
            bubbleColor = prefs[Keys.BUBBLE_COLOR] ?: DEFAULT_BUBBLE_COLOR,
            bubbleOpacity = prefs[Keys.BUBBLE_OPACITY] ?: 1f,
            recordingColor = prefs[Keys.RECORDING_COLOR] ?: DEFAULT_RECORDING_COLOR,
            transcribingColor = prefs[Keys.TRANSCRIBING_COLOR] ?: DEFAULT_TRANSCRIBING_COLOR,
            wordsColor = prefs[Keys.WORDS_COLOR] ?: DEFAULT_BUBBLE_COLOR,
            bubbleControlsBeside = prefs[Keys.BUBBLE_CONTROLS_BESIDE] ?: true,
            // One default, shared with UserSettings, so a user who never chose gets the same as a fresh object.
            liveWordsOneLine = prefs[Keys.LIVE_WORDS_ONE_LINE] ?: UserSettings().liveWordsOneLine,
            spokenLineBreaks = prefs[Keys.SPOKEN_LINE_BREAKS] ?: UserSettings().spokenLineBreaks,
            pressEnterEnabled = prefs[Keys.PRESS_ENTER_ENABLED] ?: UserSettings().pressEnterEnabled,
            pressSendEnabled = prefs[Keys.PRESS_SEND_ENABLED] ?: UserSettings().pressSendEnabled,
            cloudCleanupEnabled = prefs[Keys.CLOUD_ENABLED] ?: UserSettings().cloudCleanupEnabled,
            cloudProvider = CloudProvider.fromName(prefs[Keys.CLOUD_PROVIDER]),
            cloudBaseUrl = prefs[Keys.CLOUD_BASE_URL] ?: UserSettings().cloudBaseUrl,
            cloudModel = prefs[Keys.CLOUD_MODEL] ?: UserSettings().cloudModel,
            mdExportEnabled = prefs[Keys.MD_EXPORT_ENABLED] ?: false,
            exportFolderUri = prefs[Keys.EXPORT_FOLDER_URI] ?: "",
            mdContentMode = prefs[Keys.MD_CONTENT_MODE]
                ?.let { runCatching { MdContentMode.valueOf(it) }.getOrNull() }
                ?: MdContentMode.FINAL,
            mdFrontmatter = prefs[Keys.MD_FRONTMATTER] ?: true,
            audioExportEnabled = prefs[Keys.AUDIO_EXPORT_ENABLED] ?: false,
            audioFolderUri = prefs[Keys.AUDIO_FOLDER_URI] ?: ""
        )
    }

    suspend fun setLlmEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LLM_ENABLED] = enabled }
    }

    suspend fun setFillerFilterEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.FILLER_FILTER_ENABLED] = enabled }
    }

    suspend fun setAllowEmDashes(allowed: Boolean) {
        context.dataStore.edit { it[Keys.ALLOW_EM_DASHES] = allowed }
    }

    suspend fun setHapticFeedback(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HAPTIC_FEEDBACK] = enabled }
    }

    suspend fun setAudioFeedback(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUDIO_FEEDBACK] = enabled }
    }

    suspend fun setBubblePosition(position: BubblePosition) {
        context.dataStore.edit {
            it[Keys.BUBBLE_POSITION_X] = position.x
            it[Keys.BUBBLE_POSITION_Y] = position.y
        }
    }

    suspend fun setAutoCapitalize(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_CAPITALIZE] = enabled }
    }

    suspend fun setAutoPunctuation(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PUNCTUATION] = enabled }
    }

    suspend fun setLoadAtStart(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LOAD_AT_START] = enabled }
    }

    suspend fun setLlmGpu(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LLM_GPU] = enabled }
    }

    suspend fun setLingeringBubble(enabled: Boolean) {
        context.dataStore.edit { it[Keys.LINGERING_BUBBLE] = enabled }
    }

    suspend fun setHfToken(token: String) {
        context.dataStore.edit { it[Keys.HF_TOKEN] = token }
    }

    suspend fun setBubbleSizeDp(size: Int) {
        context.dataStore.edit { it[Keys.BUBBLE_SIZE_DP] = size }
    }

    suspend fun setBubbleColor(color: Int) {
        context.dataStore.edit { it[Keys.BUBBLE_COLOR] = color }
    }

    suspend fun setRecordingColor(color: Int) {
        context.dataStore.edit { it[Keys.RECORDING_COLOR] = color }
    }

    suspend fun setTranscribingColor(color: Int) {
        context.dataStore.edit { it[Keys.TRANSCRIBING_COLOR] = color }
    }

    suspend fun setWordsColor(color: Int) {
        context.dataStore.edit { it[Keys.WORDS_COLOR] = color }
    }

    /** The rules the old Words tab kept here; they move into the glossary file (GlossaryStore). */
    suspend fun legacyCustomWords(): String? = context.dataStore.data.first()[Keys.CUSTOM_WORDS]

    suspend fun clearLegacyCustomWords() {
        context.dataStore.edit { it.remove(Keys.CUSTOM_WORDS) }
    }

    suspend fun setBubbleOpacity(opacity: Float) {
        context.dataStore.edit { it[Keys.BUBBLE_OPACITY] = opacity }
    }

    suspend fun setBubbleControlsBeside(beside: Boolean) {
        context.dataStore.edit { it[Keys.BUBBLE_CONTROLS_BESIDE] = beside }
    }

    suspend fun setLiveWordsOneLine(oneLine: Boolean) {
        context.dataStore.edit { it[Keys.LIVE_WORDS_ONE_LINE] = oneLine }
    }

    suspend fun setSpokenLineBreaks(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SPOKEN_LINE_BREAKS] = enabled }
    }

    suspend fun setPressEnterEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PRESS_ENTER_ENABLED] = enabled }
    }

    suspend fun setPressSendEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.PRESS_SEND_ENABLED] = enabled }
    }

    suspend fun setCloudCleanupEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CLOUD_ENABLED] = enabled }
    }

    /** Saves where the cloud cleanup goes, in one write so the settings never show half of it. */
    suspend fun setCloudTarget(provider: CloudProvider, baseUrl: String, model: String) {
        context.dataStore.edit {
            it[Keys.CLOUD_PROVIDER] = provider.name
            it[Keys.CLOUD_BASE_URL] = baseUrl.trim()
            it[Keys.CLOUD_MODEL] = model.trim()
        }
    }

    suspend fun setMdExportEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MD_EXPORT_ENABLED] = enabled }
    }

    suspend fun setExportFolderUri(uri: String) {
        context.dataStore.edit { it[Keys.EXPORT_FOLDER_URI] = uri }
    }

    suspend fun setMdContentMode(mode: MdContentMode) {
        context.dataStore.edit { it[Keys.MD_CONTENT_MODE] = mode.name }
    }

    suspend fun setMdFrontmatter(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MD_FRONTMATTER] = enabled }
    }

    suspend fun setAudioExportEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUDIO_EXPORT_ENABLED] = enabled }
    }

    suspend fun setAudioFolderUri(uri: String) {
        context.dataStore.edit { it[Keys.AUDIO_FOLDER_URI] = uri }
    }
}

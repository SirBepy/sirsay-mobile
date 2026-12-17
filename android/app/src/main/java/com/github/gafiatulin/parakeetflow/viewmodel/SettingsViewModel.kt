package com.github.gafiatulin.parakeetflow.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.gafiatulin.parakeetflow.core.model.MdContentMode
import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import com.github.gafiatulin.parakeetflow.core.preferences.PreferencesDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesDataStore: PreferencesDataStore
) : ViewModel() {

    val settings: StateFlow<UserSettings> = preferencesDataStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    fun setLoadAtStart(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setLoadAtStart(enabled) }
    }

    fun setLlmEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setLlmEnabled(enabled) }
    }

    fun setFillerFilterEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setFillerFilterEnabled(enabled) }
    }

    fun setLiveWordsOneLine(oneLine: Boolean) {
        viewModelScope.launch { preferencesDataStore.setLiveWordsOneLine(oneLine) }
    }

    fun setAllowEmDashes(allowed: Boolean) {
        viewModelScope.launch { preferencesDataStore.setAllowEmDashes(allowed) }
    }

    fun setHapticFeedback(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setHapticFeedback(enabled) }
    }

    fun setAudioFeedback(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setAudioFeedback(enabled) }
    }

    fun setLlmGpu(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setLlmGpu(enabled) }
    }

    fun setLingeringBubble(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setLingeringBubble(enabled) }
    }

    fun setHfToken(token: String) {
        viewModelScope.launch { preferencesDataStore.setHfToken(token) }
    }

    fun setBubbleSizeDp(size: Int) {
        viewModelScope.launch { preferencesDataStore.setBubbleSizeDp(size) }
    }

    fun setBubbleColor(color: Int) {
        viewModelScope.launch { preferencesDataStore.setBubbleColor(color) }
    }

    fun setRecordingColor(color: Int) {
        viewModelScope.launch { preferencesDataStore.setRecordingColor(color) }
    }

    fun setTranscribingColor(color: Int) {
        viewModelScope.launch { preferencesDataStore.setTranscribingColor(color) }
    }

    fun setWordsColor(color: Int) {
        viewModelScope.launch { preferencesDataStore.setWordsColor(color) }
    }

    fun setBubbleOpacity(opacity: Float) {
        viewModelScope.launch { preferencesDataStore.setBubbleOpacity(opacity) }
    }

    fun setBubbleControlsBeside(beside: Boolean) {
        viewModelScope.launch { preferencesDataStore.setBubbleControlsBeside(beside) }
    }

    fun setSpokenLineBreaks(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setSpokenLineBreaks(enabled) }
    }

    fun setPressEnterEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setPressEnterEnabled(enabled) }
    }

    fun setPressSendEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setPressSendEnabled(enabled) }
    }

    fun setMdExportEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setMdExportEnabled(enabled) }
    }

    fun setExportFolderUri(uri: String) {
        viewModelScope.launch { preferencesDataStore.setExportFolderUri(uri) }
    }

    fun setMdContentMode(mode: MdContentMode) {
        viewModelScope.launch { preferencesDataStore.setMdContentMode(mode) }
    }

    fun setMdFrontmatter(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setMdFrontmatter(enabled) }
    }

    fun setAudioExportEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setAudioExportEnabled(enabled) }
    }

    fun setAudioFolderUri(uri: String) {
        viewModelScope.launch { preferencesDataStore.setAudioFolderUri(uri) }
    }
}

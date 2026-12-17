package com.github.gafiatulin.parakeetflow.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.gafiatulin.parakeetflow.core.model.CloudProvider
import com.github.gafiatulin.parakeetflow.core.model.MdContentMode
import com.github.gafiatulin.parakeetflow.core.model.UserSettings
import com.github.gafiatulin.parakeetflow.core.preferences.PreferencesDataStore
import com.github.gafiatulin.parakeetflow.llm.cloud.CleanupRouter
import com.github.gafiatulin.parakeetflow.llm.cloud.CloudKeyStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class CloudSaveResult { SAVED, SAVED_TURNED_OFF, BAD_KEY, FAILED }

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesDataStore: PreferencesDataStore,
    private val cloudKeyStore: CloudKeyStore,
    private val cleanupRouter: CleanupRouter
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

    /** Whether a cloud key is saved. The key itself is never exposed to the screen. */
    private val _hasCloudKey = MutableStateFlow(false)
    val hasCloudKey: StateFlow<Boolean> = _hasCloudKey

    private val _cloudTestResult = MutableStateFlow<String?>(null)
    val cloudTestResult: StateFlow<String?> = _cloudTestResult

    private val _cloudTesting = MutableStateFlow(false)
    val cloudTesting: StateFlow<Boolean> = _cloudTesting

    init {
        viewModelScope.launch { _hasCloudKey.value = cloudKeyStore.has() }
    }

    fun setCloudCleanupEnabled(enabled: Boolean) {
        viewModelScope.launch { preferencesDataStore.setCloudCleanupEnabled(enabled) }
    }

    /** Saves the target, and the key when [newKey] is not blank. */
    suspend fun saveCloud(provider: CloudProvider, baseUrl: String, model: String, newKey: String): CloudSaveResult {
        _cloudTestResult.value = null
        if (newKey.isNotBlank()) {
            if (!CloudKeyStore.isUsableKey(newKey.trim())) return CloudSaveResult.BAD_KEY
            if (!cloudKeyStore.save(newKey)) return CloudSaveResult.FAILED
        }
        val before = preferencesDataStore.settings.first().cloudConfig
        preferencesDataStore.setCloudTarget(provider, baseUrl, model)
        _hasCloudKey.value = cloudKeyStore.has()
        // The saved key must not follow a new address the user has not agreed to send text to.
        val after = preferencesDataStore.settings.first().cloudConfig
        if (newKey.isBlank() && before.enabled && before.endpoint != after.endpoint) {
            preferencesDataStore.setCloudCleanupEnabled(false)
            return CloudSaveResult.SAVED_TURNED_OFF
        }
        return CloudSaveResult.SAVED
    }

    fun removeCloudKey() {
        viewModelScope.launch {
            cloudKeyStore.clear()
            // Without a key the cloud could not run, so leave it visibly off.
            preferencesDataStore.setCloudCleanupEnabled(false)
            _hasCloudKey.value = false
            _cloudTestResult.value = null
        }
    }

    fun testCloud() {
        if (_cloudTesting.value) return
        viewModelScope.launch {
            _cloudTesting.value = true
            _cloudTestResult.value = null
            try {
                _cloudTestResult.value = cleanupRouter.test()
            } finally {
                _cloudTesting.value = false
            }
        }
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

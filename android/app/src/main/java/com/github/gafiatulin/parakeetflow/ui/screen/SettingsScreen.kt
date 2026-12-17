package com.github.gafiatulin.parakeetflow.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.github.gafiatulin.parakeetflow.BuildConfig
import com.github.gafiatulin.parakeetflow.core.model.ModelStatus
import com.github.gafiatulin.parakeetflow.viewmodel.AppViewModel
import com.github.gafiatulin.parakeetflow.viewmodel.SettingsViewModel

/** The settings groups, each on its own page. */
enum class SettingsGroup(val title: String, val route: String, val icon: ImageVector) {
    LOOK("Look", "settings/look", Icons.Default.Palette),
    MODELS("Models", "settings/models", Icons.Default.Memory),
    PROCESSING("Processing", "settings/processing", Icons.Default.AutoFixHigh),
    CLOUD("Cloud cleanup (your own API key)", "settings/cloud", Icons.Default.Cloud),
    VOICE("Spoken commands", "settings/voice", Icons.Default.RecordVoiceOver),
    EXPORT("Transcript export", "settings/export", Icons.Default.Description),
    FEEDBACK("Feedback", "settings/feedback", Icons.Default.Vibration),
    PERMISSIONS("Permissions", "permissions", Icons.Default.Security),
    ABOUT("About", "settings/about", Icons.Default.Info)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateToGroup: (SettingsGroup) -> Unit,
    appViewModel: AppViewModel,
    settingsViewModel: SettingsViewModel
) {
    val settings by settingsViewModel.settings.collectAsState()
    val asrStatus by appViewModel.asrStatus.collectAsState()
    val llmStatus by appViewModel.llmStatus.collectAsState()

    Scaffold(
        // Same tone as the list rows, which would otherwise show as bands.
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { TopAppBar(title = { Text("Settings") }) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            SettingsGroup.entries.forEach { group ->
                val summary = when (group) {
                    SettingsGroup.LOOK -> "Bubble colours, size and behaviour"
                    SettingsGroup.MODELS ->
                        "Speech: ${statusLabel(asrStatus)}, cleanup: ${statusLabel(llmStatus)}"
                    SettingsGroup.PROCESSING -> {
                        val cleanup = settings.llmEnabled && llmStatus is ModelStatus.Ready
                        "AI cleanup ${onOff(cleanup)}, filler filter ${onOff(settings.fillerFilterEnabled)}"
                    }
                    SettingsGroup.CLOUD ->
                        if (settings.cloudCleanupEnabled) "On: dictated text is sent to ${settings.cloudProvider.label}"
                        else "Off: nothing leaves the phone"
                    SettingsGroup.VOICE ->
                        "Press enter ${onOff(settings.pressEnterEnabled)}, press send ${onOff(settings.pressSendEnabled)}, snippets"
                    SettingsGroup.EXPORT ->
                        if (settings.mdExportEnabled) "Markdown to ${folderLabel(settings.exportFolderUri)}"
                        else "Off"
                    SettingsGroup.FEEDBACK ->
                        "Haptic ${onOff(settings.hapticFeedback)}, audio ${onOff(settings.audioFeedback)}"
                    SettingsGroup.PERMISSIONS -> "Microphone, overlay, accessibility"
                    SettingsGroup.ABOUT -> "Version ${BuildConfig.VERSION_NAME}"
                }
                ListItem(
                    modifier = Modifier.clickable { onNavigateToGroup(group) },
                    leadingContent = {
                        Icon(group.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    headlineContent = { Text(group.title) },
                    supportingContent = { Text(summary) },
                    trailingContent = {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                    }
                )
            }
        }
    }
}

private fun onOff(enabled: Boolean) = if (enabled) "on" else "off"

private fun statusLabel(status: ModelStatus) = when (status) {
    is ModelStatus.Ready -> "ready"
    is ModelStatus.Downloading -> "${(status.progress * 100).toInt()}%"
    is ModelStatus.NotDownloaded -> "not downloaded"
    is ModelStatus.Error -> "error"
}

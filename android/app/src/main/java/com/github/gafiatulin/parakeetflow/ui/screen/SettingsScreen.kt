package com.github.gafiatulin.parakeetflow.ui.screen

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.gafiatulin.parakeetflow.BuildConfig
import com.github.gafiatulin.parakeetflow.core.model.ModelStatus
import com.github.gafiatulin.parakeetflow.service.DictationService
import com.github.gafiatulin.parakeetflow.viewmodel.AppViewModel
import com.github.gafiatulin.parakeetflow.viewmodel.SettingsViewModel

/** The settings groups, each on its own page. */
enum class SettingsGroup(val title: String, val route: String, val icon: ImageVector) {
    MODELS("Models", "settings/models", Icons.Default.Memory),
    PROCESSING("Processing", "settings/processing", Icons.Default.AutoFixHigh),
    BUBBLE("Bubble", "settings/bubble", Icons.Default.Mic),
    EXPORT("Transcript export", "settings/export", Icons.Default.Description),
    FEEDBACK("Feedback", "settings/feedback", Icons.Default.Vibration),
    ABOUT("About", "settings/about", Icons.Default.Info)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateToHistory: () -> Unit,
    onNavigateToPermissions: () -> Unit,
    onNavigateToGroup: (SettingsGroup) -> Unit,
    appViewModel: AppViewModel,
    settingsViewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val settings by settingsViewModel.settings.collectAsState()
    val asrStatus by appViewModel.asrStatus.collectAsState()
    val llmStatus by appViewModel.llmStatus.collectAsState()

    // Re-check permissions on resume (returning from system settings)
    var refreshKey by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshKey++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val hasMic = remember(refreshKey) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val hasOverlay = remember(refreshKey) { Settings.canDrawOverlays(context) }
    val hasNotif = remember(refreshKey) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        else true
    }
    val missingPermissions = remember(refreshKey) {
        buildList {
            if (!hasMic) add("Microphone")
            if (!hasOverlay) add("Overlay")
            if (!hasNotif) add("Notifications")
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshKey++
        if (granted) {
            val intent = Intent(context, DictationService::class.java).apply {
                action = DictationService.ACTION_START
            }
            context.startForegroundService(intent)
        } else {
            Toast.makeText(context, "Microphone permission required", Toast.LENGTH_SHORT).show()
        }
    }

    fun startService() {
        if (!hasMic) {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (!hasOverlay) {
            Toast.makeText(context, "Overlay permission required", Toast.LENGTH_SHORT).show()
            onNavigateToPermissions()
            return
        }
        val intent = Intent(context, DictationService::class.java).apply {
            action = DictationService.ACTION_START
        }
        context.startForegroundService(intent)
    }

    Scaffold(
        // Same tone as the list rows, which would otherwise show as bands.
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("SirSay") },
                actions = {
                    IconButton(onClick = onNavigateToHistory) {
                        Icon(Icons.Default.History, contentDescription = "History")
                    }
                    IconButton(onClick = onNavigateToPermissions) {
                        Icon(Icons.Default.Security, contentDescription = "Permissions")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            // Permissions banner
            if (missingPermissions.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Missing: ${missingPermissions.joinToString(", ")}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        FilledTonalButton(onClick = onNavigateToPermissions) { Text("Fix") }
                    }
                }
            }

            // Service control
            Card(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Dictation Service", style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    val asrReady = asrStatus is ModelStatus.Ready
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { startService() },
                            enabled = asrReady
                        ) { Text("Start") }
                        OutlinedButton(onClick = {
                            val intent = Intent(context, DictationService::class.java).apply {
                                action = DictationService.ACTION_STOP
                            }
                            context.startService(intent)
                        }) { Text("Stop") }
                    }
                }
            }

            SettingsGroup.entries.forEach { group ->
                val summary = when (group) {
                    SettingsGroup.MODELS ->
                        "Speech: ${statusLabel(asrStatus)}, cleanup: ${statusLabel(llmStatus)}"
                    SettingsGroup.PROCESSING -> {
                        val cleanup = settings.llmEnabled && llmStatus is ModelStatus.Ready
                        "AI cleanup ${onOff(cleanup)}, filler filter ${onOff(settings.fillerFilterEnabled)}"
                    }
                    SettingsGroup.BUBBLE ->
                        "${settings.bubbleSizeDp} dp, ${(settings.bubbleOpacity * 100).toInt()}% opacity"
                    SettingsGroup.EXPORT ->
                        if (settings.mdExportEnabled) "Markdown to ${folderLabel(settings.exportFolderUri)}"
                        else "Off"
                    SettingsGroup.FEEDBACK ->
                        "Haptic ${onOff(settings.hapticFeedback)}, audio ${onOff(settings.audioFeedback)}"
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

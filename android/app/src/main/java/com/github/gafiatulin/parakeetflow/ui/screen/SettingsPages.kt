package com.github.gafiatulin.parakeetflow.ui.screen

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.gafiatulin.parakeetflow.BuildConfig
import com.github.gafiatulin.parakeetflow.core.model.AsrModel
import com.github.gafiatulin.parakeetflow.core.model.CloudProvider
import com.github.gafiatulin.parakeetflow.core.model.MdContentMode
import com.github.gafiatulin.parakeetflow.core.model.ModelStatus
import com.github.gafiatulin.parakeetflow.core.util.VoiceCommands
import com.github.gafiatulin.parakeetflow.service.DictationService
import com.github.gafiatulin.parakeetflow.ui.component.ModelStatusCard
import com.github.gafiatulin.parakeetflow.update.UpdateChecker
import com.github.gafiatulin.parakeetflow.viewmodel.AppViewModel
import com.github.gafiatulin.parakeetflow.viewmodel.CloudSaveResult
import com.github.gafiatulin.parakeetflow.viewmodel.SettingsViewModel
import com.github.gafiatulin.parakeetflow.viewmodel.SnippetsViewModel
import kotlinx.coroutines.launch

/** Top bar with back, plus a scrolling body. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsPage(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Scaffold(
        // Same tone as the list rows, which would otherwise show as bands.
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
            content = content
        )
    }
}

internal fun Context.sendToDictationService(action: String) {
    startService(Intent(this, DictationService::class.java).setAction(action))
}

@Composable
internal fun SwitchItem(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = description?.let { { Text(it) } },
        trailingContent = {
            Switch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsSettingsPage(
    onBack: () -> Unit,
    appViewModel: AppViewModel,
    settingsViewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val settings by settingsViewModel.settings.collectAsState()
    val asrStatus by appViewModel.asrStatus.collectAsState()
    val llmStatus by appViewModel.llmStatus.collectAsState()
    val selectedAsrModel by appViewModel.selectedAsrModel.collectAsState()
    var deletingSpeech by remember { mutableStateOf(false) }
    var deletingCleanup by remember { mutableStateOf(false) }

    if (deletingSpeech) {
        ConfirmModelDelete(
            title = "Delete the speech model?",
            text = "Dictation needs it. You would have to download it again " +
                "(${selectedAsrModel.sizeLabel}).",
            onDismiss = { deletingSpeech = false },
            onDelete = { appViewModel.deleteAsrModel() }
        )
    }
    if (deletingCleanup) {
        ConfirmModelDelete(
            title = "Delete the cleanup model?",
            text = "Cleanup needs it. You would have to download it again (~2.6 GB).",
            onDismiss = { deletingCleanup = false },
            onDelete = { appViewModel.deleteLlmModel() }
        )
    }

    SettingsPage(SettingsGroup.MODELS.title, onBack) {
        SwitchItem(
            title = "Load at phone start",
            description = "The bubble is ready after a restart or app update",
            checked = settings.loadAtStart,
            onCheckedChange = { settingsViewModel.setLoadAtStart(it) }
        )
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Speech Recognition", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${selectedAsrModel.description} (${selectedAsrModel.sizeLabel})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AsrModel.entries.forEachIndexed { index, model ->
                        SegmentedButton(
                            selected = selectedAsrModel == model,
                            onClick = {
                                appViewModel.selectAsrModel(model)
                                context.sendToDictationService(DictationService.ACTION_RELOAD)
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = AsrModel.entries.size
                            )
                        ) {
                            Text(
                                model.displayName.removePrefix("Parakeet TDT 0.6B ").removeSuffix(" Small"),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                when (val status = asrStatus) {
                    is ModelStatus.NotDownloaded -> {
                        Button(onClick = { appViewModel.downloadAsrModel() }) { Text("Download") }
                    }
                    is ModelStatus.Downloading -> {
                        LinearProgressIndicator(
                            progress = { status.progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${(status.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.bodySmall
                            )
                            TextButton(onClick = { appViewModel.cancelAsrDownload() }) { Text("Cancel") }
                        }
                    }
                    is ModelStatus.Ready -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("✓ Ready", color = MaterialTheme.colorScheme.primary)
                            TextButton(onClick = { deletingSpeech = true }) {
                                Text("Delete", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    is ModelStatus.Error -> {
                        Text("Error: ${status.message}", color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = { appViewModel.downloadAsrModel() }) { Text("Retry") }
                    }
                }
            }
        }

        ModelStatusCard(
            title = "Gemma 4 E2B",
            description = "Text cleanup model (~2.6 GB)",
            status = llmStatus,
            onDownload = { appViewModel.downloadLlmModel() },
            onCancel = { appViewModel.cancelLlmDownload() },
            onDelete = { deletingCleanup = true }
        )
    }
}

@Composable
private fun ConfirmModelDelete(
    title: String,
    text: String,
    onDismiss: () -> Unit,
    onDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onDelete()
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep") } }
    )
}

@Composable
fun ProcessingSettingsPage(
    onBack: () -> Unit,
    appViewModel: AppViewModel,
    settingsViewModel: SettingsViewModel
) {
    val context = LocalContext.current
    val settings by settingsViewModel.settings.collectAsState()
    val llmStatus by appViewModel.llmStatus.collectAsState()
    val llmReady = llmStatus is ModelStatus.Ready
    fun reload() = context.sendToDictationService(DictationService.ACTION_RELOAD)

    SettingsPage(SettingsGroup.PROCESSING.title, onBack) {
        SwitchItem(
            title = "AI cleanup",
            description = if (llmReady) "Clean up grammar and punctuation"
            else "Download the cleanup model first",
            checked = settings.llmEnabled && llmReady,
            enabled = llmReady,
            onCheckedChange = {
                settingsViewModel.setLlmEnabled(it)
                reload()
            }
        )
        SwitchItem(
            title = "Cleanup on GPU",
            description = "Faster but uses more battery",
            checked = settings.llmGpu,
            enabled = settings.llmEnabled && llmReady,
            onCheckedChange = {
                settingsViewModel.setLlmGpu(it)
                reload()
            }
        )
        SwitchItem(
            title = "Filler Word Filter",
            description = "Remove um, uh, er, etc.",
            checked = settings.fillerFilterEnabled,
            onCheckedChange = {
                settingsViewModel.setFillerFilterEnabled(it)
                reload()
            }
        )
        SwitchItem(
            title = "Allow em dashes",
            description = "When off, they become commas or hyphens",
            checked = settings.allowEmDashes,
            onCheckedChange = { settingsViewModel.setAllowEmDashes(it) }
        )
    }
}

/**
 * The opt-in cloud cleanup. Everything on this page says the same thing plainly: the dictated TEXT
 * goes to the chosen service, the audio never does, and the key is kept encrypted on this phone.
 */
@Composable
fun CloudSettingsPage(onBack: () -> Unit, settingsViewModel: SettingsViewModel) {
    val settings by settingsViewModel.settings.collectAsState()
    val hasKey by settingsViewModel.hasCloudKey.collectAsState()
    val testResult by settingsViewModel.cloudTestResult.collectAsState()
    val testing by settingsViewModel.cloudTesting.collectAsState()
    val scope = rememberCoroutineScope()

    // Edited here and written by Save, so a half-typed address is never used.
    var provider by remember(settings.cloudProvider) { mutableStateOf(settings.cloudProvider) }
    var baseUrl by remember(settings.cloudBaseUrl) { mutableStateOf(settings.cloudBaseUrl) }
    var model by remember(settings.cloudModel) { mutableStateOf(settings.cloudModel) }
    var newKey by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var confirmOn by remember { mutableStateOf(false) }

    val saved = settings.cloudConfig
    val ready = hasKey && saved.isComplete

    if (confirmOn) {
        AlertDialog(
            onDismissRequest = { confirmOn = false },
            title = { Text("Send dictated text to the cloud?") },
            text = {
                Text(
                    "The words you dictate (text only, never audio) will be sent to ${saved.provider.label} " +
                        "(${saved.endpoint?.substringAfter("://")?.substringBefore('/') ?: "no address"}) " +
                        "to be cleaned up. Their privacy terms apply to that text. Text typed into password " +
                        "fields is never sent. If the service is slow or fails, SirSay cleans the text on " +
                        "the phone instead."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmOn = false
                    settingsViewModel.setCloudCleanupEnabled(true)
                }) { Text("Turn on") }
            },
            dismissButton = { TextButton(onClick = { confirmOn = false }) { Text("Keep it off") } }
        )
    }

    SettingsPage(SettingsGroup.CLOUD.title, onBack) {
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("What leaves your phone", style = MaterialTheme.typography.titleSmall)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Only when this is on, the text you dictate is sent to the service you choose, with " +
                        "your own API key, to clean it up. Your voice and audio never leave the phone. " +
                        "The key is encrypted on this phone and is not in backups or History.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        SwitchItem(
            title = "Cloud cleanup",
            description = if (ready) "Used when AI cleanup is on. The local model is the fallback"
            else "Save a key, a model and a valid address first",
            checked = settings.cloudCleanupEnabled && ready,
            enabled = ready,
            onCheckedChange = { if (it) confirmOn = true else settingsViewModel.setCloudCleanupEnabled(false) }
        )

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Service", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                CloudProvider.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = provider == option,
                        onClick = {
                            provider = option
                            if (option == CloudProvider.ANTHROPIC && model.isBlank()) {
                                model = CloudProvider.DEFAULT_ANTHROPIC_MODEL
                            }
                            // A Claude model name means nothing to another service.
                            if (option == CloudProvider.OPENAI_COMPATIBLE && model.startsWith("claude")) model = ""
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = CloudProvider.entries.size)
                    ) { Text(option.label, maxLines = 1, softWrap = false) }
                }
            }
            if (provider == CloudProvider.OPENAI_COMPATIBLE) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL (https)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("Model name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = newKey,
                onValueChange = { newKey = it },
                label = { Text(if (hasKey) "Replace the saved key" else "API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false
                ),
                supportingText = {
                    Text(if (hasKey) "A key is saved. It is never shown again." else "Not saved yet")
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = {
                    scope.launch {
                        val result = settingsViewModel.saveCloud(provider, baseUrl, model, newKey)
                        message = when (result) {
                            CloudSaveResult.SAVED -> "Saved"
                            CloudSaveResult.SAVED_TURNED_OFF ->
                                "Saved. The address changed, so cloud cleanup is off. Enter the key again and turn it on"
                            CloudSaveResult.BAD_KEY -> "That key has spaces or odd characters"
                            CloudSaveResult.FAILED -> "Could not store the key on this phone"
                        }
                        if (result == CloudSaveResult.SAVED || result == CloudSaveResult.SAVED_TURNED_OFF) newKey = ""
                    }
                }) { Text("Save") }
                OutlinedButton(
                    onClick = { settingsViewModel.testCloud() },
                    enabled = ready && !testing
                ) { Text(if (testing) "Testing..." else "Test") }
                if (hasKey) {
                    TextButton(onClick = { settingsViewModel.removeCloudKey() }) {
                        Text("Remove key", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            (testResult ?: message)?.let {
                Spacer(modifier = Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Test sends one short made-up sentence, not anything you dictated.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

/** What the end of a dictation can do: line breaks, Enter, Send, and the snippets. */
@Composable
fun VoiceSettingsPage(
    onBack: () -> Unit,
    onOpenSnippets: () -> Unit,
    settingsViewModel: SettingsViewModel,
    snippetsViewModel: SnippetsViewModel = hiltViewModel()
) {
    val settings by settingsViewModel.settings.collectAsState()
    val snippetCount = snippetsViewModel.snippets.collectAsState().value.snippets.size

    SettingsPage(SettingsGroup.VOICE.title, onBack) {
        SwitchItem(
            title = "New line and new paragraph",
            description = "Saying one as its own sentence starts a line, or a blank line",
            checked = settings.spokenLineBreaks,
            onCheckedChange = { settingsViewModel.setSpokenLineBreaks(it) }
        )
        SwitchItem(
            title = "Say \"${VoiceCommands.ENTER_PHRASE}\" to press Enter",
            description = "Only as the very last words. Enter is pressed after the text is in",
            checked = settings.pressEnterEnabled,
            onCheckedChange = { settingsViewModel.setPressEnterEnabled(it) }
        )
        SwitchItem(
            title = "Say \"${VoiceCommands.SEND_PHRASE}\" to send",
            description = "Only as the very last words, never inside a sentence. It waits 1.5 seconds " +
                "with a Cancel on the card, then presses Send, or Enter if the field has no Send",
            checked = settings.pressSendEnabled,
            onCheckedChange = { settingsViewModel.setPressSendEnabled(it) }
        )
        ListItem(
            modifier = Modifier.clickable(onClick = onOpenSnippets),
            headlineContent = { Text("Snippets") },
            supportingContent = {
                Text(if (snippetCount == 0) "None yet" else "$snippetCount saved")
            },
            trailingContent = {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSettingsPage(onBack: () -> Unit, settingsViewModel: SettingsViewModel) {
    val context = LocalContext.current
    val settings by settingsViewModel.settings.collectAsState()

    fun persistFolder(uri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    val exportFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            persistFolder(it)
            settingsViewModel.setExportFolderUri(it.toString())
        }
    }
    val audioFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            persistFolder(it)
            settingsViewModel.setAudioFolderUri(it.toString())
        }
    }

    SettingsPage(SettingsGroup.EXPORT.title, onBack) {
        SwitchItem(
            title = "Save transcripts as Markdown",
            description = "Write a .md file to a folder you choose",
            checked = settings.mdExportEnabled,
            onCheckedChange = { settingsViewModel.setMdExportEnabled(it) }
        )

        ListItem(
            headlineContent = { Text("Export folder") },
            supportingContent = { Text(folderLabel(settings.exportFolderUri)) },
            trailingContent = {
                OutlinedButton(onClick = { exportFolderLauncher.launch(null) }) {
                    Text("Choose")
                }
            }
        )

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Markdown content", style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val modes = MdContentMode.entries
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = settings.mdContentMode == mode,
                        onClick = { settingsViewModel.setMdContentMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size)
                    ) {
                        Text(
                            when (mode) {
                                MdContentMode.FINAL -> "Final"
                                MdContentMode.RAW -> "Raw ASR"
                                MdContentMode.FULL -> "Full"
                            }
                        )
                    }
                }
            }
        }

        SwitchItem(
            title = "Include metadata header",
            description = "YAML frontmatter with date, app, duration, and timings",
            checked = settings.mdFrontmatter,
            onCheckedChange = { settingsViewModel.setMdFrontmatter(it) }
        )

        SwitchItem(
            title = "Also save audio (WAV)",
            description = "Store the raw recording alongside the transcript",
            checked = settings.audioExportEnabled,
            onCheckedChange = { settingsViewModel.setAudioExportEnabled(it) }
        )

        AnimatedVisibility(visible = settings.audioExportEnabled) {
            ListItem(
                headlineContent = { Text("Audio folder") },
                supportingContent = {
                    Text(
                        if (settings.audioFolderUri.isBlank()) "Same as export folder"
                        else folderLabel(settings.audioFolderUri)
                    )
                },
                trailingContent = {
                    OutlinedButton(onClick = { audioFolderLauncher.launch(null) }) {
                        Text("Choose")
                    }
                }
            )
        }
    }
}

@Composable
fun FeedbackSettingsPage(onBack: () -> Unit, settingsViewModel: SettingsViewModel) {
    val settings by settingsViewModel.settings.collectAsState()

    SettingsPage(SettingsGroup.FEEDBACK.title, onBack) {
        SwitchItem(
            title = "Haptic Feedback",
            description = null,
            checked = settings.hapticFeedback,
            onCheckedChange = { settingsViewModel.setHapticFeedback(it) }
        )
        SwitchItem(
            title = "Audio Feedback",
            description = null,
            checked = settings.audioFeedback,
            onCheckedChange = { settingsViewModel.setAudioFeedback(it) }
        )
    }
}

@Composable
fun AboutSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var updateAvailable by remember { mutableStateOf<UpdateChecker.AvailableUpdate?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var upToDate by remember { mutableStateOf(false) }

    SettingsPage(SettingsGroup.ABOUT.title, onBack) {
        ListItem(
            headlineContent = { Text("Version") },
            supportingContent = { Text(BuildConfig.VERSION_NAME) }
        )
        ListItem(
            headlineContent = { Text("Check for updates") },
            supportingContent = {
                Text(if (upToDate) "No newer release found" else "Uses the latest GitHub release")
            },
            trailingContent = {
                Button(onClick = {
                    upToDate = false
                    scope.launch {
                        UpdateChecker.check(BuildConfig.VERSION_NAME)
                            .onSuccess {
                                updateAvailable = it
                                upToDate = it == null
                            }
                            .onFailure { updateError = it.message ?: "Update check failed" }
                    }
                }) {
                    Text("Check")
                }
            }
        )
    }

    updateAvailable?.let { update ->
        AlertDialog(
            onDismissRequest = { updateAvailable = null },
            title = { Text("Update available") },
            text = { Text("SirSay ${update.version} is available. You have ${BuildConfig.VERSION_NAME}.") },
            confirmButton = {
                TextButton(onClick = {
                    updateAvailable = null
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.url)))
                }) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { updateAvailable = null }) { Text("Later") }
            }
        )
    }

    updateError?.let { message ->
        AlertDialog(
            onDismissRequest = { updateError = null },
            title = { Text("Couldn't check for updates") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { updateError = null }) { Text("OK") }
            }
        )
    }
}

/** Human-readable label for a persisted SAF tree URI. */
internal fun folderLabel(uriString: String): String {
    if (uriString.isBlank()) return "No folder selected"
    val lastSegment = Uri.parse(uriString).lastPathSegment ?: return "Selected folder"
    val decoded = Uri.decode(lastSegment)
    return decoded.substringAfter(':', decoded)
}

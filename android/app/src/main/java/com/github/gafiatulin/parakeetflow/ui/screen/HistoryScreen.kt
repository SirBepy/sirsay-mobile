package com.github.gafiatulin.parakeetflow.ui.screen

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.gafiatulin.parakeetflow.core.glossary.learnedMessage
import com.github.gafiatulin.parakeetflow.core.model.ModelStatus
import com.github.gafiatulin.parakeetflow.core.model.TranscriptionRecord
import com.github.gafiatulin.parakeetflow.core.util.TodayStats
import com.github.gafiatulin.parakeetflow.core.util.todayStats
import com.github.gafiatulin.parakeetflow.service.DictationService
import com.github.gafiatulin.parakeetflow.ui.component.PipelineStageRow
import com.github.gafiatulin.parakeetflow.ui.theme.SirIndigo
import com.github.gafiatulin.parakeetflow.ui.theme.SirIndigoDark
import com.github.gafiatulin.parakeetflow.viewmodel.AppViewModel
import com.github.gafiatulin.parakeetflow.viewmodel.HistoryViewModel
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.launch

/** The first tab: whether dictation is on, today's totals and past dictations. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onNavigateToPermissions: () -> Unit,
    onNavigateToModels: () -> Unit,
    appViewModel: AppViewModel,
    // A dictation to open for correcting, from the card's Fix button.
    fixRecordId: String? = null,
    onFixShown: () -> Unit = {},
    viewModel: HistoryViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val records by viewModel.records.collectAsState()
    val asrStatus by appViewModel.asrStatus.collectAsState()
    val running by appViewModel.serviceRunning.collectAsState()
    val dateFormat = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
    var confirmClear by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<TranscriptionRecord?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val takenOut by viewModel.takenOut.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // The record may not be loaded yet when Fix is tapped, so this waits for it.
    LaunchedEffect(fixRecordId, records) {
        if (fixRecordId != null && records.any { it.id == fixRecordId }) {
            editingId = fixRecordId
            onFixShown()
        }
    }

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
    val missingPermissions = buildList {
        if (!hasMic) add("Microphone")
        if (!hasOverlay) add("Overlay")
        if (!hasNotif) add("Notifications")
    }

    fun start() {
        context.startForegroundService(
            Intent(context, DictationService::class.java).setAction(DictationService.ACTION_START)
        )
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshKey++
        if (granted) start()
        else Toast.makeText(context, "Microphone permission required", Toast.LENGTH_SHORT).show()
    }

    fun toggleService() {
        when {
            running -> context.sendToDictationService(DictationService.ACTION_STOP)
            asrStatus !is ModelStatus.Ready -> {
                Toast.makeText(context, "Download the speech model first", Toast.LENGTH_SHORT).show()
                onNavigateToModels()
            }
            !hasMic -> micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            !hasOverlay -> {
                Toast.makeText(context, "Overlay permission required", Toast.LENGTH_SHORT).show()
                onNavigateToPermissions()
            }
            else -> start()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("SirSay") },
                actions = {
                    FilterChip(
                        selected = running,
                        onClick = { toggleService() },
                        label = { Text(if (running) "Listening ready" else "Start listening") },
                        modifier = Modifier.animateContentSize(tween(200))
                    )
                    if (records.isNotEmpty()) {
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(Icons.Default.DeleteSweep, "Clear history")
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (missingPermissions.isNotEmpty()) {
                item { PermissionsBanner(missingPermissions, onNavigateToPermissions) }
            }
            item { TodayCard(todayStats(records)) }
            if (records.isEmpty()) {
                item {
                    Text(
                        "Your dictations show up here.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(32.dp)
                    )
                }
            }
            items(records, key = { it.id }) { record ->
                RecordCard(
                    record,
                    dateFormat.format(Date(record.timestampMillis)),
                    onDelete = { deleting = record },
                    onEdit = { editingId = record.id },
                    modifier = Modifier.animateItem()
                )
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear history?") },
            text = { Text("All saved dictations are deleted from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    viewModel.clearHistory()
                }) { Text("Clear", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Keep") }
            }
        )
    }

    records.firstOrNull { it.id == editingId }?.let { record ->
        // Only while SirSay is on screen: a dialog left open behind another app must not keep
        // the bubble away from that app's fields.
        DisposableEffect(lifecycleOwner) {
            val lifecycle = lifecycleOwner.lifecycle
            val observer = LifecycleEventObserver { _, _ ->
                viewModel.setFixDialogOpen(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                viewModel.setFixDialogOpen(false)
            }
        }
        // SirSay steps aside, so the app the text came from is back and it is typed there again.
        fun backToField() {
            context.findActivity()?.moveTaskToBack(true)
        }
        EditDialog(
            record = record,
            inField = takenOut == record.id,
            onDismiss = {
                editingId = null
                if (viewModel.finishFix(record.id, null)) backToField()
            },
            onSave = { text ->
                editingId = null
                if (viewModel.finishFix(record.id, text)) backToField()
                viewModel.edit(record, text) { learned ->
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(
                            message = learnedMessage(learned).orEmpty(),
                            actionLabel = "Undo",
                            duration = SnackbarDuration.Long
                        )
                        if (result == SnackbarResult.ActionPerformed) viewModel.undoLearned(learned)
                    }
                }
            }
        )
    }

    deleting?.let { record ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this dictation?") },
            text = { Text(record.cleanedText, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    viewModel.delete(record.id)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Keep") }
            }
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * The text of a dictation, to correct. Spellings that changed are added to Words. [inField] says
 * the card's Fix took it out of the field it was dictated into, where saving puts it back.
 */
@Composable
private fun EditDialog(
    record: TranscriptionRecord,
    inField: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var text by rememberSaveable(record.id) { mutableStateOf(record.cleanedText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Fix this dictation") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                supportingText = {
                    Text(
                        if (inField) {
                            "Save puts it back where you dictated it. Words you correct are added to Words."
                        } else {
                            "Words you correct are added to Words, so they come out right next time."
                        }
                    )
                },
                minLines = 3,
                maxLines = 8,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank() && text.trim() != record.cleanedText,
                onClick = { onSave(text) }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PermissionsBanner(missing: List<String>, onFix: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(
                "Missing: ${missing.joinToString(", ")}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(onClick = onFix) { Text("Fix") }
        }
    }
}

@Composable
private fun TodayCard(stats: TodayStats) {
    val words by animateIntAsState(stats.words, tween(300), label = "words")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(SirIndigo, SirIndigoDark)))
            .padding(20.dp)
    ) {
        Text("Today", style = MaterialTheme.typography.labelLarge, color = Color.White)
        Text(
            "$words ${if (stats.words == 1) "word" else "words"}",
            style = MaterialTheme.typography.displaySmall,
            color = Color.White
        )
        Text(
            "${stats.dictations} ${if (stats.dictations == 1) "dictation" else "dictations"}",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White
        )
    }
}

/** Shows the inserted text; a tap opens the raw and filtered stages, the timings and delete. */
@Composable
private fun RecordCard(
    record: TranscriptionRecord,
    time: String,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var expanded by rememberSaveable(record.id) { mutableStateOf(false) }
    Card(
        onClick = { expanded = !expanded },
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Column(modifier = Modifier.animateContentSize(tween(250)).padding(start = 16.dp, top = 14.dp, bottom = 4.dp)) {
            if (expanded) {
                Column(modifier = Modifier.padding(end = 16.dp)) {
                    record.editedFrom?.let { PipelineStageRow(label = "Before your fix", text = it) }
                    PipelineStageRow(label = "Raw", text = record.rawText)
                    if (record.filteredText != record.rawText) {
                        PipelineStageRow(label = "Filtered", text = record.filteredText)
                    }
                    if (record.cleanedText != record.filteredText) {
                        PipelineStageRow(label = "Cleaned", text = record.cleanedText)
                    }
                    if (record.totalMillis > 0) {
                        Text(
                            performanceSummary(record),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            } else {
                Text(
                    record.cleanedText,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(end = 16.dp)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${record.appContext} · $time" + if (record.cloudCleaned) " · Cleaned in the cloud" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.9f),
                    exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.9f)
                ) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, "Delete", modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, "Fix", modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { copy(context, record.cleanedText) }) {
                    Icon(Icons.Default.ContentCopy, "Copy", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("Dictation", text))
    // Android 13 and later confirm a copy themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
}

private fun performanceSummary(record: TranscriptionRecord): String {
    val parts = mutableListOf("${record.asrMillis} ms ASR")
    if (record.llmMillis > 0) parts += "${record.llmMillis} ms cleanup"
    parts += "${record.totalMillis} ms total"
    if (record.asrMillis > 0) {
        val rtf = record.durationMillis.toDouble() / record.asrMillis.toDouble()
        parts += String.format(Locale.US, "%.1fx RTF", rtf)
    }
    return parts.joinToString(" · ")
}

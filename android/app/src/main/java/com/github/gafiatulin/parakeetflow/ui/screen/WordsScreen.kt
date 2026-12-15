package com.github.gafiatulin.parakeetflow.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.gafiatulin.parakeetflow.core.glossary.EntryError
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryEntry
import com.github.gafiatulin.parakeetflow.core.glossary.GlossarySource
import com.github.gafiatulin.parakeetflow.core.glossary.heardOf
import com.github.gafiatulin.parakeetflow.core.util.CustomWords
import com.github.gafiatulin.parakeetflow.ui.theme.SirIndigo
import com.github.gafiatulin.parakeetflow.viewmodel.GlossaryViewModel

/** The user's words: the glossary, with what was learned from fixes marked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordsScreen(viewModel: GlossaryViewModel = hiltViewModel()) {
    val glossary by viewModel.glossary.collectAsState()
    val entries = glossary.entries
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { TopAppBar(title = { Text("Words") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                containerColor = SirIndigo,
                contentColor = Color.White,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add word") }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            // Keeps the last row clear of the button.
            contentPadding = PaddingValues(bottom = 88.dp)
        ) {
            item {
                Text(
                    "Names and terms SirSay should spell your way. When you fix a dictation in History, " +
                        "the words you changed are added here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            // Newest first, so a word just learned is the first thing seen.
            itemsIndexed(entries.asReversed(), key = { _, entry -> entry.write.lowercase() }) { _, entry ->
                WordRow(entry, Modifier.animateItem().clickable { editing = entry.write }) {
                    IconButton(onClick = { viewModel.delete(entry.write) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove ${entry.write}")
                    }
                }
            }
            item {
                WordRow(CustomWords.BUILT_IN, Modifier.animateItem()) {
                    Icon(Icons.Default.Lock, contentDescription = "Built in", modifier = Modifier.padding(12.dp))
                }
            }
        }
    }

    if (adding) {
        WordDialog(
            initial = null,
            onDismiss = { adding = false },
            onSave = { entry, failed ->
                viewModel.save(null, entry) { error ->
                    if (error == null) adding = false else failed(error)
                }
            }
        )
    }
    entries.firstOrNull { it.write == editing }?.let { initial ->
        WordDialog(
            initial = initial,
            onDismiss = { editing = null },
            onSave = { entry, failed ->
                viewModel.save(initial.write, entry) { error ->
                    if (error == null) editing = null else failed(error)
                }
            }
        )
    }
}

@Composable
private fun WordRow(entry: GlossaryEntry, modifier: Modifier, trailing: @Composable () -> Unit) {
    ListItem(
        modifier = modifier,
        headlineContent = { Text(entry.write) },
        supportingContent = {
            Text(
                if (entry.heard.isEmpty()) "Only helps the cleanup spell it"
                else "When it hears: ${entry.heard.joinToString(", ")}"
            )
        },
        leadingContent = if (entry.source == GlossarySource.LEARNED) {
            { Icon(Icons.Default.AutoAwesome, contentDescription = "Learned from a fix", tint = SirIndigo) }
        } else null,
        trailingContent = trailing
    )
}

private fun errorText(error: EntryError) = when (error) {
    EntryError.EMPTY -> "Write the word first."
    EntryError.TOO_LONG -> "That is too long."
    EntryError.DUPLICATE -> "That word is already here."
    EntryError.NOT_FOUND -> "That word is gone."
}

@Composable
private fun WordDialog(
    initial: GlossaryEntry?,
    onDismiss: () -> Unit,
    onSave: (GlossaryEntry, failed: (EntryError) -> Unit) -> Unit
) {
    var write by rememberSaveable { mutableStateOf(initial?.write.orEmpty()) }
    var heard by rememberSaveable { mutableStateOf(initial?.heard.orEmpty().joinToString(", ")) }
    var error by remember { mutableStateOf<EntryError?>(null) }
    val options = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add word" else "Edit word") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = write,
                    onValueChange = { write = it; error = null },
                    label = { Text("Write it as") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(errorText(it)) } },
                    keyboardOptions = options.copy(imeAction = ImeAction.Next)
                )
                OutlinedTextField(
                    value = heard,
                    onValueChange = { heard = it },
                    label = { Text("When it hears") },
                    supportingText = { Text("Check History for what it wrote. Separate several with commas. Can stay empty.") },
                    singleLine = true,
                    keyboardOptions = options
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = write.isNotBlank(),
                // Saved by hand, so it is no longer something SirSay learned and might drop.
                onClick = { onSave(GlossaryEntry(write, heardOf(heard), GlossarySource.MANUAL)) { error = it } }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

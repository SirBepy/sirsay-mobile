package com.github.gafiatulin.parakeetflow.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.github.gafiatulin.parakeetflow.core.snippets.Snippet
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetError
import com.github.gafiatulin.parakeetflow.ui.theme.SirIndigo
import com.github.gafiatulin.parakeetflow.viewmodel.SnippetsViewModel

/** The user's snippets: a phrase to say, and the text it types instead. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnippetsScreen(onBack: () -> Unit, viewModel: SnippetsViewModel = hiltViewModel()) {
    val snippets by viewModel.snippets.collectAsState()
    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("Snippets") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { adding = true },
                containerColor = SirIndigo,
                contentColor = Color.White,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Add snippet") }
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
                    "Say the phrase and the text types in its place. The phrase counts as whole words in " +
                        "any case, after the cleanup: \"sig\" does not match inside \"signal\". " +
                        "There are none until you add them.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            items(snippets.snippets.asReversed(), key = { it.trigger.lowercase() }) { snippet ->
                ListItem(
                    modifier = Modifier.clickable { editing = snippet.trigger },
                    headlineContent = { Text(snippet.trigger) },
                    supportingContent = {
                        Text(snippet.expansion, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    trailingContent = {
                        IconButton(onClick = { viewModel.delete(snippet.trigger) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove ${snippet.trigger}")
                        }
                    }
                )
            }
        }
    }

    if (adding) {
        SnippetDialog(
            initial = null,
            onDismiss = { adding = false },
            onSave = { snippet, failed ->
                viewModel.save(null, snippet) { error -> if (error == null) adding = false else failed(error) }
            }
        )
    }
    snippets.snippets.firstOrNull { it.trigger == editing }?.let { initial ->
        SnippetDialog(
            initial = initial,
            onDismiss = { editing = null },
            onSave = { snippet, failed ->
                viewModel.save(initial.trigger, snippet) { error -> if (error == null) editing = null else failed(error) }
            }
        )
    }
}

private fun errorText(error: SnippetError) = when (error) {
    SnippetError.EMPTY_TRIGGER -> "Write the phrase to say first."
    SnippetError.EMPTY_EXPANSION -> "Write the text it should type."
    SnippetError.TOO_LONG -> "That is too long."
    SnippetError.DUPLICATE -> "There is already a snippet for that phrase."
    SnippetError.NOT_FOUND -> "That snippet is gone."
}

@Composable
private fun SnippetDialog(
    initial: Snippet?,
    onDismiss: () -> Unit,
    onSave: (Snippet, failed: (SnippetError) -> Unit) -> Unit
) {
    var trigger by rememberSaveable { mutableStateOf(initial?.trigger.orEmpty()) }
    var expansion by rememberSaveable { mutableStateOf(initial?.expansion.orEmpty()) }
    var error by remember { mutableStateOf<SnippetError?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add snippet" else "Edit snippet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = trigger,
                    onValueChange = { trigger = it; error = null },
                    label = { Text("When I say") },
                    singleLine = true,
                    isError = error == SnippetError.EMPTY_TRIGGER || error == SnippetError.DUPLICATE,
                    supportingText = error?.let { { Text(errorText(it)) } },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next
                    )
                )
                OutlinedTextField(
                    value = expansion,
                    onValueChange = { expansion = it; error = null },
                    label = { Text("Type this") },
                    minLines = 3,
                    maxLines = 8,
                    isError = error == SnippetError.EMPTY_EXPANSION
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = trigger.isNotBlank() && expansion.isNotBlank(),
                onClick = { onSave(Snippet(trigger, expansion)) { error = it } }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

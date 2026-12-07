package com.github.gafiatulin.parakeetflow.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.github.gafiatulin.parakeetflow.core.util.CustomWords
import com.github.gafiatulin.parakeetflow.core.util.WordRule
import com.github.gafiatulin.parakeetflow.ui.theme.SirIndigo
import com.github.gafiatulin.parakeetflow.viewmodel.SettingsViewModel

/** Index of the rule being added, as opposed to one being edited. */
private const val NEW_RULE = -1

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordsScreen(settingsViewModel: SettingsViewModel) {
    val settings by settingsViewModel.settings.collectAsState()
    val rules = settings.customWords
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { TopAppBar(title = { Text("Words") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = NEW_RULE },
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
                    "Names and terms SirSay should spell your way.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
            itemsIndexed(rules) { index, rule ->
                WordRow(rule, Modifier.animateItem().clickable { editing = index }) {
                    IconButton(onClick = { settingsViewModel.setCustomWords(rules.filterIndexed { i, _ -> i != index }) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove ${rule.write}")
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

    editing?.let { index ->
        WordDialog(
            initial = rules.getOrNull(index),
            onDismiss = { editing = null },
            onSave = { rule ->
                settingsViewModel.setCustomWords(
                    if (index in rules.indices) rules.toMutableList().also { it[index] = rule }
                    else rules + rule
                )
                editing = null
            }
        )
    }
}

@Composable
private fun WordRow(rule: WordRule, modifier: Modifier, trailing: @Composable () -> Unit) {
    ListItem(
        modifier = modifier,
        headlineContent = { Text(rule.write) },
        supportingContent = { Text("When it hears: ${rule.heard}") },
        trailingContent = trailing
    )
}

@Composable
private fun WordDialog(initial: WordRule?, onDismiss: () -> Unit, onSave: (WordRule) -> Unit) {
    var write by rememberSaveable { mutableStateOf(initial?.write.orEmpty()) }
    var heard by rememberSaveable { mutableStateOf(initial?.heard.orEmpty()) }
    val options = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add word" else "Edit word") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = write,
                    onValueChange = { write = it },
                    label = { Text("Write it as") },
                    singleLine = true,
                    keyboardOptions = options.copy(imeAction = ImeAction.Next)
                )
                OutlinedTextField(
                    value = heard,
                    onValueChange = { heard = it },
                    label = { Text("When it hears") },
                    supportingText = { Text("Check History for what it wrote. Separate several with commas.") },
                    singleLine = true,
                    keyboardOptions = options
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = write.isNotBlank() && heard.any { it.isLetterOrDigit() },
                onClick = { onSave(WordRule(heard.trim(), write.trim())) }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

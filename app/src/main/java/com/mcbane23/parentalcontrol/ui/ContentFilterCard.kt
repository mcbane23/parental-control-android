package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.data.ContentFilter
import com.mcbane23.parentalcontrol.data.ContentSettings

/**
 * The content filter of one child phone: words and pictures, each with its own switch, and
 * the way to the word list. It only reports; nothing is blocked.
 */
@Composable
fun ContentFilterCard(
    childName: String,
    settings: ContentSettings,
    canManage: Boolean,
    busy: Boolean,
    onChange: (ContentSettings) -> Unit,
    onEditWords: () -> Unit,
) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(Icons.Filled.Search, "Content filter")
            Text(
                "Tells you when something worrying shows up on $childName's phone. It does not block " +
                    "anything. Everything is checked on that phone itself: only the alert is sent, " +
                    "with a blurred picture for the picture check.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FilterSwitch(
                title = "Words",
                body = "Text on screen, typed text and notifications, compared with " +
                    "${wordCount(settings)}. You see the word and the text around it.",
                checked = settings.words,
                enabled = canManage && !busy,
                onChange = { onChange(settings.copy(words = it)) },
            )
            if (canManage) {
                TextButton(onClick = onEditWords, enabled = !busy) { Text("Edit words") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FilterSwitch(
                title = "Pictures",
                body = "Looks at the screen every few seconds for pictures that seem to be adult " +
                    "content. You get a blurred picture of the screen with the alert. Needs Android " +
                    "11 or newer on the child's phone. It can be wrong now and then, in both directions.",
                checked = settings.images,
                enabled = canManage && !busy,
                onChange = { onChange(settings.copy(images = it)) },
            )
            if (!canManage) {
                Text(
                    "A parent with full control changes these.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun wordCount(settings: ContentSettings): String {
    val count = settings.wordList.size
    val words = if (count == 1) "1 word" else "$count words"
    return if (settings.customWords == null) "the suggested list of $words" else "your list of $words"
}

@Composable
private fun FilterSwitch(title: String, body: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

/**
 * Edits the word list. Nothing is saved until Save, so a slip can be undone with Cancel.
 * A list equal to the suggested one is saved as "suggested", so it keeps up with app updates.
 */
@Composable
fun ContentWordsDialog(
    settings: ContentSettings,
    onSave: (List<String>?) -> Unit,
    onDismiss: () -> Unit,
) {
    var words by remember { mutableStateOf(settings.wordList) }
    var typed by remember { mutableStateOf("") }
    val add = {
        words = ContentFilter.withWord(words, typed)
        typed = ""
    }
    val canAdd = ContentFilter.cleanWord(typed) != null && words.none { it.equals(typed.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Words to look for") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Write words without accents; Cyrillic and accented text on the phone is matched too. " +
                        "A word matches whole words: \"seks\" finds \"seks\", not \"seksi\". End it with * " +
                        "to match longer words as well: \"porn*\" finds \"porno\". Several words match " +
                        "in that order.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it.take(ContentFilter.MAX_WORD) },
                        placeholder = { Text("Add a word") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (canAdd) add() }),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = add, enabled = canAdd) {
                        Icon(Icons.Filled.Add, contentDescription = "Add the word")
                    }
                }
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    // Newest first, so a word just added is in sight.
                    items(words.asReversed(), key = { it }) { word ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                word,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(start = 4.dp),
                            )
                            IconButton(onClick = { words = words - word }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove $word")
                            }
                        }
                    }
                }
                if (words != ContentFilter.DEFAULT_WORDS) {
                    TextButton(onClick = { words = ContentFilter.DEFAULT_WORDS }) { Text("Use the suggested list") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(words.takeIf { it != ContentFilter.DEFAULT_WORDS }) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

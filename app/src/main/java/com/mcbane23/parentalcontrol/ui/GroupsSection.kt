package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppGroups
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.AppUsage
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.RuleEngine

const val DEFAULT_GROUP_NAME = "Default group"
const val ALWAYS_GROUP_NAME = "Always allowed"

/** The name to show for a group key as [RuleEngine.groupOf] returns it. */
fun groupName(group: String?, rules: ChildRules): String = when (group) {
    null -> DEFAULT_GROUP_NAME
    AppGroups.ALWAYS -> ALWAYS_GROUP_NAME
    else -> rules.groups.firstOrNull { it.id == group }?.name ?: DEFAULT_GROUP_NAME
}

/** Adds a group, or with [group] set changes or deletes it. */
@Composable
fun GroupDialog(
    group: AppGroup?,
    onDismiss: () -> Unit,
    onSave: (name: String, limitMinutes: Int) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(group?.name.orEmpty()) }
    var text by remember { mutableStateOf(group?.limitMinutes?.toString().orEmpty()) }
    val minutes = text.toIntOrNull()?.takeIf { it in 1..1440 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (group == null) "New group" else "Edit group") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(AppGroups.MAX_NAME_LENGTH) },
                    label = { Text("Name") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { new -> text = new.filter(Char::isDigit).take(4) },
                    label = { Text("Shared minutes per day") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (group != null) {
                    Text(
                        "Deleting the group moves its apps back to the default group.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (minutes != null) onSave(name.trim(), minutes) },
                enabled = minutes != null && name.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (group != null) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** Picks the group of one app and, if wanted, a limit of its own inside that group. */
@Composable
fun AppRuleDialog(
    app: AppUsage,
    rule: AppRule,
    rules: ChildRules,
    onDismiss: () -> Unit,
    onSave: (blocked: Boolean, group: String?, limitMinutes: Int?) -> Unit,
) {
    var blocked by remember { mutableStateOf(rule.blocked) }
    var group by remember { mutableStateOf(RuleEngine.groupOf(app.packageName, rules)) }
    var text by remember { mutableStateOf(rule.limitMinutes?.toString().orEmpty()) }
    val minutes = text.toIntOrNull()?.takeIf { it in 1..1440 }
    val options = buildList<Pair<String?, String>> {
        add(null to (rules.dailyLimitMinutes?.let { formatMinutes(it) } ?: "no limit"))
        rules.groups.forEach { add(it.id to formatMinutes(it.limitMinutes)) }
        add(AppGroups.ALWAYS to "no shared limit")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(app.label) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = blocked, role = Role.Switch, onValueChange = { blocked = it })
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Block this app", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "It cannot be opened at all.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = blocked, onCheckedChange = null)
                }
                HorizontalDivider(Modifier.padding(bottom = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Text("Group", style = MaterialTheme.typography.labelLarge)
                options.forEach { (id, limit) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = group == id, role = Role.RadioButton, onClick = { group = id })
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = group == id, onClick = null, modifier = Modifier.padding(8.dp))
                        Column {
                            Text(groupName(id, rules), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                limit,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { new -> text = new.filter(Char::isDigit).take(4) },
                    label = { Text("Own limit, minutes per day") },
                    supportingText = { Text("Optional. Leave empty to use only the group's limit.") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(blocked, group, minutes) },
                enabled = text.isEmpty() || minutes != null,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

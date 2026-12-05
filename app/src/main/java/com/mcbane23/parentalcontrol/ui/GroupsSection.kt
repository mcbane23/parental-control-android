package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
        dismissButton = {
            Row {
                // Same button as on a group's limit: saves at once, with the app's own limit gone.
                if (rule.limitMinutes != null) {
                    TextButton(onClick = { onSave(blocked, group, null) }) { Text("Remove limit") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/**
 * Ticks the apps that belong to one group, all in one go. Apps of another group can be
 * ticked to move them here; an app that is unticked goes back to the default group.
 *
 * @param group as [RuleEngine.groupOf] returns it
 * @param onSave package name to its new group, only for the apps that change
 */
@Composable
fun GroupAppsDialog(
    group: String?,
    rules: ChildRules,
    apps: List<AppUsage>,
    onDismiss: () -> Unit,
    onSave: (Map<String, String?>) -> Unit,
) {
    val sorted = remember(apps) { apps.sortedBy { it.label.lowercase() } }
    val packages = remember(apps) { apps.map { it.packageName } }
    var selected by remember {
        mutableStateOf<Set<String>>(packages.filter { RuleEngine.groupOf(it, rules) == group }.toSet())
    }
    var query by remember { mutableStateOf("") }
    val shown = sorted.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
    val changes = AppGroups.membershipChanges(group, selected, packages, rules)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Apps in ${groupName(group, rules)}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search apps") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (group == null) {
                        "Tick apps to bring them back to this group."
                    } else {
                        "Tick the apps for this group. Unticked apps go back to the default group."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.packageName }) { app ->
                        val current = RuleEngine.groupOf(app.packageName, rules)
                        val checked = app.packageName in selected
                        // An app of the default group has no other group to go back to.
                        val fixed = group == null && current == null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(
                                    value = checked,
                                    enabled = !fixed,
                                    role = Role.Checkbox,
                                    onValueChange = { on ->
                                        selected = if (on) selected + app.packageName else selected - app.packageName
                                    },
                                )
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null, enabled = !fixed, modifier = Modifier.padding(8.dp))
                            Column {
                                Text(app.label, style = MaterialTheme.typography.bodyLarge)
                                if (current != group) {
                                    Text(
                                        "Now in ${groupName(current, rules)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(changes) }, enabled = changes.isNotEmpty()) {
                Text(if (changes.isEmpty()) "Save" else "Save (${changes.size})")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

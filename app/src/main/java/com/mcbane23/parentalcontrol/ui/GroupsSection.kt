package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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

/**
 * The groups of apps on one child phone, each with the time its apps used today against
 * the limit they share: the default group, the groups a parent added, and "always allowed".
 */
@Composable
fun GroupsSection(
    rules: ChildRules,
    apps: List<AppUsage>,
    canManage: Boolean,
    onEditDefault: () -> Unit,
    onEditGroup: (AppGroup) -> Unit,
    onAddGroup: () -> Unit,
) {
    val packages = apps.map { it.packageName }
    val used = RuleEngine.groupUsage(rules, apps.associate { it.packageName to it.usedTodayMs }, packages)
    val counts = packages.groupingBy { RuleEngine.groupOf(it, rules) }.eachCount()

    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardHeader(Icons.AutoMirrored.Filled.List, "App groups")
            Text(
                "Apps in a group share one daily limit. Each group has its own time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GroupRow(
                name = DEFAULT_GROUP_NAME,
                appCount = counts[null] ?: 0,
                usedMs = used[null] ?: 0L,
                limitMinutes = rules.dailyLimitMinutes,
                onEdit = if (canManage) onEditDefault else null,
            )
            rules.groups.forEach { group ->
                HorizontalDivider()
                GroupRow(
                    name = group.name,
                    appCount = counts[group.id] ?: 0,
                    usedMs = used[group.id] ?: 0L,
                    limitMinutes = group.limitMinutes,
                    onEdit = if (canManage) ({ onEditGroup(group) }) else null,
                )
            }
            HorizontalDivider()
            GroupRow(
                name = ALWAYS_GROUP_NAME,
                appCount = counts[AppGroups.ALWAYS] ?: 0,
                usedMs = used[AppGroups.ALWAYS] ?: 0L,
                limitMinutes = null,
                onEdit = null,
            )
            if (canManage) {
                if (rules.groups.size < AppGroups.MAX_GROUPS) {
                    OutlinedButton(onClick = onAddGroup, shape = MaterialTheme.shapes.small) { Text("Add group") }
                }
                Text(
                    "To move an app to another group, tap Edit next to it in the list below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GroupRow(
    name: String,
    appCount: Int,
    usedMs: Long,
    limitMinutes: Int?,
    onEdit: (() -> Unit)?,
) {
    val count = if (appCount == 1) "1 app" else "$appCount apps"
    val time = if (limitMinutes != null) {
        "${formatDuration(usedMs)} of ${formatMinutes(limitMinutes)}"
    } else {
        "${formatDuration(usedMs)}, no limit"
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(
                "$count. $time",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (limitMinutes != null) UsageBar(usedMs / (limitMinutes * 60_000f), Modifier.padding(top = 2.dp))
        }
        if (onEdit != null) TextButton(onClick = onEdit) { Text("Edit") }
    }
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
    onSave: (group: String?, limitMinutes: Int?) -> Unit,
) {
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
                onClick = { onSave(group, minutes) },
                enabled = text.isEmpty() || minutes != null,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

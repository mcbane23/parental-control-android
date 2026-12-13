package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppGroups
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.AppUsage
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.ExtraTime
import com.mcbane23.parentalcontrol.data.RuleEngine
import com.mcbane23.parentalcontrol.data.WeekLimit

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
    /** The limit's [WeekLimit.minutes] is never null: a group always has a limit. */
    onSave: (name: String, limit: WeekLimit) -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember { mutableStateOf(group?.name.orEmpty()) }
    val limit = rememberWeekLimitState(group?.weekLimit ?: WeekLimit(60), fallback = 60, allowNoLimit = false)
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete && group != null) {
        ConfirmDialog(
            title = "Delete the group ${group.name}?",
            text = "Its apps go back to the $DEFAULT_GROUP_NAME and count against that limit from now on.",
            confirm = "Delete group",
            onConfirm = {
                confirmDelete = false
                onDelete()
            },
            onDismiss = { confirmDelete = false },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (group == null) "New group" else "Edit group") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(AppGroups.MAX_NAME_LENGTH) },
                    label = { Text("Name") },
                    singleLine = true,
                )
                Text("Shared time per day", style = MaterialTheme.typography.labelLarge)
                WeekLimitEditor(limit)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim(), limit.result()) },
                enabled = name.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (group != null) TextButton(onClick = { confirmDelete = true }) { Text("Delete") }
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
    /** Extra minutes on the app's own limit for today, [ExtraTime.UNLIMITED], or null. */
    extraToday: Int? = null,
    /** Opens the extra time for today on the app's own limit, which is passed in. */
    onExtraToday: ((limitMinutes: Int) -> Unit)? = null,
    onDismiss: () -> Unit,
    /** The app's own limit with its days, or null for none. */
    onSave: (blocked: Boolean, group: String?, limit: WeekLimit?) -> Unit,
) {
    var blocked by remember { mutableStateOf(rule.blocked) }
    var group by remember { mutableStateOf(RuleEngine.groupOf(app.packageName, rules)) }
    var ownLimit by remember { mutableStateOf(rule.limitMinutes != null) }
    val limit = rememberWeekLimitState(rule.weekLimit, fallback = 30, allowNoLimit = true)
    val options = buildList<Pair<String?, String>> {
        add(null to WeekSummary.of(rules.defaultLimit))
        rules.groups.forEach { add(it.id to WeekSummary.of(it.weekLimit)) }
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
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = ownLimit, role = Role.Switch, onValueChange = { ownLimit = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Own limit", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "A limit for this app alone, inside its group's time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = ownLimit, onCheckedChange = null)
                }
                if (ownLimit) WeekLimitEditor(limit, modifier = Modifier.padding(top = 8.dp))
                // Only for the limit as it is saved: a new limit has to be saved first.
                val savedLimit = rule.limitMinutes
                if (onExtraToday != null && savedLimit != null && !rule.blocked) {
                    if (extraToday != null) {
                        Text(
                            "${extraLabel(extraToday)} for today only.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    TextButton(onClick = { onExtraToday(savedLimit) }) {
                        Text(if (extraToday == null) "Extra time today" else "Change extra time")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(blocked, group, limit.result().takeIf { ownLimit && it.minutes != null }) }) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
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
                            AppIcon(app.packageName, app.label, size = 28.dp, modifier = Modifier.padding(end = 10.dp))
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

/** "+30 min" or "No limit" for extra time given for one day. */
fun extraLabel(extra: Int): String =
    if (extra == ExtraTime.UNLIMITED) "No limit" else "+${formatMinutes(extra)}"

/** The choices of extra time: minutes, then the whole limit lifted for the day. */
private val EXTRA_CHOICES = listOf(15, 30, 60, 120, ExtraTime.UNLIMITED)

/**
 * Extra time on one limit for today only. The limit itself is not changed, so from tomorrow
 * the usual one applies again without anybody having to remember it.
 *
 * @param current extra minutes already given today, [ExtraTime.UNLIMITED], or null
 * @param onSave the extra time for today, or null to take it away
 */
@Composable
fun ExtraTimeDialog(
    name: String,
    limitMinutes: Int,
    current: Int?,
    onDismiss: () -> Unit,
    onSave: (Int?) -> Unit,
) {
    var choice by remember { mutableStateOf(current ?: EXTRA_CHOICES[1]) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Extra time today") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "$name: ${formatMinutes(limitMinutes)} today. The extra time is for today only; " +
                        "from tomorrow the usual limit applies again.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                (EXTRA_CHOICES + listOfNotNull(current?.takeIf { it !in EXTRA_CHOICES })).forEach { minutes ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = choice == minutes, role = Role.RadioButton, onClick = { choice = minutes })
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == minutes, onClick = null, modifier = Modifier.padding(8.dp))
                        Column {
                            Text(
                                if (minutes == ExtraTime.UNLIMITED) "No limit today" else extraLabel(minutes),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                if (minutes == ExtraTime.UNLIMITED) {
                                    "Can be used all day"
                                } else {
                                    "${formatMinutes(limitMinutes + minutes)} today"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(choice) }, enabled = choice != current) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null) }) { Text("Take back") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** One limit that extra time can be given on, as [ExtraPickDialog] lists them. */
data class ExtraTarget(val key: String, val name: String, val limitMinutes: Int, val usedMs: Long, val extra: Int?)

/**
 * Every limit of a child that extra time can be given on today: the Default group, the other
 * groups, and apps with a limit of their own. [rules] as saved, without today's extra time.
 */
fun extraTargets(rules: ChildRules, apps: List<AppUsage>, today: String): List<ExtraTarget> {
    val usage = apps.associate { it.packageName to it.usedTodayMs }
    val used = RuleEngine.groupUsage(rules, usage, apps.map { it.packageName })
    fun extra(key: String) = rules.extraToday?.on(today, key)
    return buildList {
        rules.dailyLimitMinutes?.let { limit ->
            val key = ExtraTime.groupKey(null)
            add(ExtraTarget(key, DEFAULT_GROUP_NAME, limit, used[null] ?: 0L, extra(key)))
        }
        rules.groups.forEach { group ->
            val key = ExtraTime.groupKey(group.id)
            add(ExtraTarget(key, group.name, group.limitMinutes, used[group.id] ?: 0L, extra(key)))
        }
        apps.sortedBy { it.label.lowercase() }.forEach { app ->
            val rule = rules.apps[app.packageName] ?: return@forEach
            val limit = rule.limitMinutes ?: return@forEach
            if (rule.blocked) return@forEach
            val key = ExtraTime.appKey(app.packageName)
            add(ExtraTarget(key, app.label, limit, app.usedTodayMs, extra(key)))
        }
    }
}

/**
 * Which limit gets extra time today. With only one limit there is nothing to choose, so it
 * goes straight on to the amount.
 *
 * @param loaded false while the child's rules are still being read
 */
@Composable
fun ExtraPickDialog(
    childName: String,
    targets: List<ExtraTarget>,
    loaded: Boolean,
    onPick: (ExtraTarget) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(targets.size, loaded) {
        if (loaded && targets.size == 1) onPick(targets.single())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Extra time for $childName") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when {
                    !loaded -> Text("Loading…")
                    targets.isEmpty() -> Text(
                        "$childName has no time limit, so there is nothing to add to. Limits are set on the Apps tab.",
                    )
                    else -> {
                        Text(
                            "Which limit gets more time? It is for today only.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        targets.forEach { target ->
                            val limit = ExtraTime.extend(target.limitMinutes, target.extra)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(onClickLabel = "Give extra time on ${target.name}") { onPick(target) }
                                    .padding(vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(target.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    listOfNotNull(
                                        if (limit == null) {
                                            "${formatDuration(target.usedMs)} today, no limit today"
                                        } else {
                                            "${formatDuration(target.usedMs)} of ${formatMinutes(limit)} today"
                                        },
                                        target.extra?.let { "${extraLabel(it)} given" },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (limit != null) UsageBar(target.usedMs / (limit * 60_000f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

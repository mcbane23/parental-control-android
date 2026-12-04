package com.mcbane23.parentalcontrol.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.ChildTab
import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppGroups
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.AppUsage
import com.mcbane23.parentalcontrol.data.ChildLocation
import com.mcbane23.parentalcontrol.data.ChildNotification
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.DayUsage
import com.mcbane23.parentalcontrol.data.DeviceCheck
import com.mcbane23.parentalcontrol.data.DeviceHealth
import com.mcbane23.parentalcontrol.data.DeviceStatus
import com.mcbane23.parentalcontrol.data.Member
import com.mcbane23.parentalcontrol.data.Members
import com.mcbane23.parentalcontrol.data.NotificationApps
import com.mcbane23.parentalcontrol.data.NotificationLog
import com.mcbane23.parentalcontrol.data.NotificationSettings
import com.mcbane23.parentalcontrol.data.PushSettings
import com.mcbane23.parentalcontrol.data.RuleEngine
import com.mcbane23.parentalcontrol.data.Zone
import com.mcbane23.parentalcontrol.data.Zones
import java.util.UUID

/** Alerts on the overview before the rest is left to the Device tab. */
private const val OVERVIEW_ALERTS = 3

/** The dialog that is open, if any. */
private sealed interface Editing {
    data object DefaultLimit : Editing
    /** [group] is null while adding a new one. */
    data class Group(val group: AppGroup?) : Editing
    data class App(val app: AppUsage) : Editing
    /** Ticking the apps of one group; [group] as [RuleEngine.groupOf] returns it. */
    data class GroupApps(val group: String?) : Editing
    data object Name : Editing
    /** The switches for the notifications of each app. */
    data object AppSwitches : Editing
    data class Notification(val item: ChildNotification) : Editing
}

/**
 * One child phone, for a parent, on five tabs: an overview to look at, the apps with their
 * groups and limits, the notifications the phone received, the map with its zones, and the
 * things that are set once for the device.
 */
@Composable
fun ChildDetailScreen(
    child: Member,
    tab: ChildTab,
    onSelectTab: (ChildTab) -> Unit,
    canManage: Boolean,
    status: DeviceStatus?,
    apps: List<AppUsage>,
    /** False when the phone's last report is from an earlier day, so today's times are all zero. */
    reportedToday: Boolean,
    /** Usage per day, oldest first. */
    history: List<DayUsage>,
    /** Today's date as yyyy-MM-dd. */
    today: String,
    rules: ChildRules,
    location: ChildLocation?,
    busy: Boolean,
    onRefreshLocation: () -> Unit,
    alerts: List<Alert>,
    onSetRequireMobileData: (Boolean) -> Unit,
    onSetParentPin: (String?) -> Unit,
    onSetDailyLimit: (Int?) -> Unit,
    /** Package name, whether it is blocked, group as in [AppRule.group], and the app's own limit in minutes. */
    onSetAppRule: (String, Boolean, String?, Int?) -> Unit,
    /** Package name to its new group, for several apps at once. */
    onSetAppGroups: (Map<String, String?>) -> Unit,
    onSaveGroup: (AppGroup) -> Unit,
    onDeleteGroup: (String) -> Unit,
    zones: List<Zone>,
    /** With a zone's id to change that zone, with an empty text for a new one, with null for all on the map. */
    onOpenZones: (String?) -> Unit,
    /** What arrived on the child phone, newest first, and the apps switched off for it. */
    notifications: List<ChildNotification>,
    notificationSettings: NotificationSettings,
    /** Package name, and true to switch its notifications off. */
    onSetNotificationsMuted: (String, Boolean) -> Unit,
    /** This phone's own notification switches, for "Notify this phone". */
    push: PushSettings,
    demo: Boolean,
    onSetPush: (PushSettings) -> Unit,
    /** The new name for this child phone. */
    onRename: (String) -> Unit,
    onBack: () -> Unit,
) {
    var editing by remember { mutableStateOf<Editing?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var notificationFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val shownNotifications = NotificationLog.visible(notifications, notificationSettings.muted)
    // Back undoes one thing at a time: a search or a filter on the tab first, then the tab
    // itself for the overview, and only from the overview does it leave the child.
    val filtering = notificationFilter?.let { wanted -> shownNotifications.any { it.packageName == wanted } } == true
    val goBack: () -> Unit = {
        when {
            tab == ChildTab.APPS && query.isNotEmpty() -> query = ""
            tab == ChildTab.NOTIFICATIONS && filtering -> notificationFilter = null
            tab != ChildTab.OVERVIEW -> onSelectTab(ChildTab.OVERVIEW)
            else -> onBack()
        }
    }
    BackHandler(onBack = goBack)
    val notificationApps = NotificationApps.list(
        notifications,
        notificationSettings.muted,
        apps.associate { it.packageName to it.label },
    )
    val here = location?.let { Zones.at(zones, it.latitude, it.longitude) }

    AdaptivePanes(
        header = {
            AppHeader(
                title = child.name,
                subtitle = status?.takeIf { it.lastSeenMillis > 0 }
                    ?.let { "Last report ${relativeTime(it.lastSeenMillis, System.currentTimeMillis())}" },
                // The arrow does what the back button does.
                onBack = goBack,
                trailing = {
                    if (canManage) {
                        IconButton(onClick = { editing = Editing.Name }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Change name")
                        }
                    }
                },
            )
        },
        paneKey = tab,
        footer = { ChildTabs(tab, onSelectTab) },
        first = {
            when (tab) {
                ChildTab.OVERVIEW -> {
                    item { StatusCard(status) }
                    item { TodayCard(status, rules, apps, reportedToday, onOpenApps = { onSelectTab(ChildTab.APPS) }) }
                    item { HistoryCard(history, today) }
                }
                ChildTab.APPS -> {
                    if (apps.isEmpty()) {
                        item {
                            EmptyState(
                                icon = Icons.Filled.Menu,
                                title = "No apps yet",
                                body = "The app list appears after the child's phone has finished setup.",
                            )
                        }
                    } else {
                        item { SearchField(query, onChange = { query = it }) }
                    }
                    groupSection(
                        group = null,
                        limitMinutes = rules.dailyLimitMinutes,
                        rules = rules,
                        apps = apps,
                        query = query,
                        canManage = canManage,
                        onEditGroup = { editing = Editing.DefaultLimit },
                        onPickApps = { editing = Editing.GroupApps(null) },
                        onEditApp = { editing = Editing.App(it) },
                    )
                }
                ChildTab.NOTIFICATIONS -> notificationControls(
                    childName = child.name,
                    accessOn = status?.notificationAccess != false,
                    apps = notificationApps,
                    canManage = canManage,
                    push = push,
                    demo = demo,
                    busy = busy,
                    onSetPush = onSetPush,
                    onChooseApps = { editing = Editing.AppSwitches },
                )
                ChildTab.LOCATION -> {
                    item { LocationCard(child.name, location, canManage, busy, onRefreshLocation, zones) }
                }
                ChildTab.DEVICE -> {
                    item { NameCard(child.name, onEdit = if (canManage) ({ editing = Editing.Name }) else null) }
                    item { ProtectionCard(rules, canManage, busy, onSetRequireMobileData, onSetParentPin) }
                    item { PermissionsCard(status) }
                }
            }
        },
        second = {
            when (tab) {
                ChildTab.OVERVIEW -> {
                    item { WhereCard(location, here, onOpen = { onSelectTab(ChildTab.LOCATION) }) }
                    item {
                        AlertsCard(alerts, title = "Latest alerts", max = OVERVIEW_ALERTS) {
                            if (alerts.size > OVERVIEW_ALERTS) {
                                TextButton(onClick = { onSelectTab(ChildTab.DEVICE) }) { Text("See all") }
                            }
                        }
                    }
                }
                ChildTab.APPS -> {
                    rules.groups.forEach { group ->
                        groupSection(
                            group = group.id,
                            limitMinutes = group.limitMinutes,
                            rules = rules,
                            apps = apps,
                            query = query,
                            canManage = canManage,
                            onEditGroup = { editing = Editing.Group(group) },
                            onPickApps = { editing = Editing.GroupApps(group.id) },
                            onEditApp = { editing = Editing.App(it) },
                        )
                    }
                    groupSection(
                        group = AppGroups.ALWAYS,
                        limitMinutes = null,
                        rules = rules,
                        apps = apps,
                        query = query,
                        canManage = canManage,
                        onEditGroup = null,
                        onPickApps = { editing = Editing.GroupApps(AppGroups.ALWAYS) },
                        onEditApp = { editing = Editing.App(it) },
                    )
                    if (query.isNotBlank() && apps.none { matches(it, query) }) {
                        item {
                            Text(
                                "No app matches \"${query.trim()}\".",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(4.dp),
                            )
                        }
                    }
                    if (canManage && query.isBlank() && rules.groups.size < AppGroups.MAX_GROUPS) {
                        item {
                            OutlinedButton(
                                onClick = { editing = Editing.Group(null) },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Add group")
                            }
                        }
                    }
                }
                ChildTab.NOTIFICATIONS -> notificationList(
                    notifications = shownNotifications,
                    filter = notificationFilter,
                    onFilter = { notificationFilter = it },
                    onOpen = { editing = Editing.Notification(it) },
                )
                ChildTab.LOCATION -> {
                    item {
                        SectionHeader("Zones") {
                            if (zones.isNotEmpty()) {
                                TextButton(onClick = { onOpenZones(null) }) { Text("All on the map") }
                            }
                        }
                    }
                    if (zones.isEmpty()) {
                        item {
                            Text(
                                if (canManage) {
                                    "Add a zone such as home or school. You are notified when ${child.name} arrives there or leaves."
                                } else {
                                    "No zones yet. A parent with full control can add them."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                    items(zones, key = { "zone:${it.id}" }) { zone ->
                        ZoneRow(zone, isHere = zone.id == here?.id, onClick = if (canManage) ({ onOpenZones(zone.id) }) else null)
                    }
                    if (canManage && zones.size < Zones.MAX_ZONES) {
                        item {
                            OutlinedButton(
                                onClick = { onOpenZones("") },
                                enabled = !busy,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Add zone")
                            }
                        }
                    }
                }
                ChildTab.DEVICE -> {
                    item { AlertsCard(alerts, title = "Alert history") }
                }
            }
        },
    )

    when (val target = editing) {
        null -> Unit
        Editing.Name -> NameDialog(
            current = child.name,
            onDismiss = { editing = null },
            onSave = { name ->
                onRename(name)
                editing = null
            },
        )
        Editing.AppSwitches -> NotificationAppsDialog(
            apps = notificationApps,
            busy = busy,
            onSetMuted = onSetNotificationsMuted,
            onDismiss = { editing = null },
        )
        is Editing.Notification -> NotificationDialog(
            item = target.item,
            onMute = if (canManage) {
                {
                    onSetNotificationsMuted(target.item.packageName, true)
                    editing = null
                }
            } else {
                null
            },
            onDismiss = { editing = null },
        )
        Editing.DefaultLimit -> LimitDialog(
            title = "$DEFAULT_GROUP_NAME limit",
            current = rules.dailyLimitMinutes,
            onDismiss = { editing = null },
            onSet = { minutes ->
                onSetDailyLimit(minutes)
                editing = null
            },
        )
        is Editing.Group -> GroupDialog(
            group = target.group,
            onDismiss = { editing = null },
            onSave = { name, minutes ->
                val id = target.group?.id ?: UUID.randomUUID().toString().take(8)
                onSaveGroup(AppGroup(id, name, minutes))
                // A new group is empty: go straight on to choosing its apps.
                editing = if (target.group == null && apps.isNotEmpty()) Editing.GroupApps(id) else null
            },
            onDelete = {
                target.group?.let { onDeleteGroup(it.id) }
                editing = null
            },
        )
        is Editing.GroupApps -> GroupAppsDialog(
            group = target.group,
            rules = rules,
            apps = apps,
            onDismiss = { editing = null },
            onSave = { changes ->
                onSetAppGroups(changes)
                editing = null
            },
        )
        is Editing.App -> AppRuleDialog(
            app = target.app,
            rule = rules.apps[target.app.packageName] ?: AppRule(),
            rules = rules,
            onDismiss = { editing = null },
            onSave = { blocked, group, minutes ->
                onSetAppRule(target.app.packageName, blocked, group, minutes)
                editing = null
            },
        )
    }
}

/** The five tabs at the bottom of a child's screen. */
@Composable
private fun ChildTabs(selected: ChildTab, onSelect: (ChildTab) -> Unit) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            // The screen around it already keeps clear of the system bars.
            windowInsets = WindowInsets(0, 0, 0, 0),
        ) {
            ChildTab.entries.forEach { tab ->
                val (icon, label) = tab.look()
                NavigationBarItem(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    icon = { Icon(icon, contentDescription = null) },
                    label = { Text(label, maxLines = 1) },
                )
            }
        }
    }
}

private fun ChildTab.look(): Pair<ImageVector, String> = when (this) {
    ChildTab.OVERVIEW -> Icons.Filled.Home to "Overview"
    ChildTab.APPS -> Icons.Filled.Menu to "Apps"
    // Short, so that five labels fit next to each other on a narrow phone.
    ChildTab.NOTIFICATIONS -> Icons.Filled.Notifications to "Notifs"
    ChildTab.LOCATION -> Icons.Filled.LocationOn to "Location"
    ChildTab.DEVICE -> Icons.Filled.Settings to "Device"
}

private fun matches(app: AppUsage, query: String): Boolean =
    query.isBlank() || app.label.contains(query.trim(), ignoreCase = true)

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = { onChange(it.take(40)) },
        placeholder = { Text("Search apps") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = "Clear the search")
                }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * One group with the time its apps used today against the limit they share, and under it
 * the apps that are in it. While searching, a group with no matching app is left out.
 *
 * @param group as [RuleEngine.groupOf] returns it
 * @param onEditGroup null for a group that cannot be changed
 */
private fun LazyListScope.groupSection(
    group: String?,
    limitMinutes: Int?,
    rules: ChildRules,
    apps: List<AppUsage>,
    query: String,
    canManage: Boolean,
    onEditGroup: (() -> Unit)?,
    onPickApps: () -> Unit,
    onEditApp: (AppUsage) -> Unit,
) {
    val members = apps.filter { RuleEngine.groupOf(it.packageName, rules) == group }
    val shown = members.filter { matches(it, query) }
    if (query.isNotBlank() && shown.isEmpty()) return
    if (apps.isEmpty() && group == AppGroups.ALWAYS) return
    val usedMs = members.sumOf { it.usedTodayMs }
    item(key = "group:$group") {
        GroupHeader(
            name = groupName(group, rules),
            appCount = members.size,
            usedMs = usedMs,
            limitMinutes = limitMinutes,
            always = group == AppGroups.ALWAYS,
            onEdit = onEditGroup.takeIf { canManage },
            onPickApps = onPickApps.takeIf { canManage && apps.isNotEmpty() },
        )
    }
    if (members.isEmpty()) {
        item(key = "empty:$group") {
            Text(
                if (canManage) "No apps here yet. Tap Apps to choose them." else "No apps in this group.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
    items(shown, key = { "app:${it.packageName}" }) { app ->
        AppRow(
            app = app,
            rule = rules.apps[app.packageName] ?: AppRule(),
            onEdit = if (canManage) ({ onEditApp(app) }) else null,
        )
    }
}

@Composable
private fun GroupHeader(
    name: String,
    appCount: Int,
    usedMs: Long,
    limitMinutes: Int?,
    always: Boolean,
    onEdit: (() -> Unit)?,
    onPickApps: (() -> Unit)?,
) {
    val count = if (appCount == 1) "1 app" else "$appCount apps"
    val time = when {
        limitMinutes != null -> "${formatDuration(usedMs)} of ${formatMinutes(limitMinutes)} today"
        always -> "never counted or locked by a shared limit"
        else -> "${formatDuration(usedMs)} today, no limit"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(
                "$count · $time",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (limitMinutes != null) UsageBar(usedMs / (limitMinutes * 60_000f), Modifier.padding(top = 2.dp))
        }
        if (onPickApps != null) TextButton(onClick = onPickApps) { Text("Apps") }
        if (onEdit != null) {
            TextButton(onClick = onEdit) { Text(if (limitMinutes == null) "Set limit" else "Edit") }
        }
    }
}

/** One app. A tap opens everything that can be set for it: block, group and its own limit. */
@Composable
private fun AppRow(app: AppUsage, rule: AppRule, onEdit: (() -> Unit)?) {
    val used = if (app.usedTodayMs > 0) "${formatDuration(app.usedTodayMs)} today" else "Not used today"
    val limit = rule.limitMinutes
    AppCard(onClick = onEdit) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Avatar(app.label, size = 36.dp, tone = if (rule.blocked) Tone.Attention else Tone.Accent)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(used, limit?.takeIf { !rule.blocked }?.let { "own limit ${formatMinutes(it)}" })
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (limit != null && !rule.blocked) {
                    UsageBar(app.usedTodayMs / (limit * 60_000f), Modifier.padding(top = 4.dp))
                }
            }
            if (rule.blocked) StatusChip("Blocked", Tone.Attention)
            if (onEdit != null) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusCard(status: DeviceStatus?) {
    val problem = when {
        status == null -> "No data yet. Open the app on the child's phone and finish its setup."
        else -> DeviceHealth.failed(status).firstOrNull()?.problem
    }
    AppCard(
        containerColor = if (problem != null) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (problem != null) {
                Icon(
                    Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            } else {
                IconBubble(Icons.Filled.CheckCircle, tone = Tone.Good, size = 36.dp)
            }
            Text(
                problem ?: "Rules and protection are working",
                style = if (problem != null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** Today's time in all apps, and how far each group is into its shared limit. */
@Composable
private fun TodayCard(
    status: DeviceStatus?,
    rules: ChildRules,
    apps: List<AppUsage>,
    reportedToday: Boolean,
    onOpenApps: () -> Unit,
) {
    val packages = apps.map { it.packageName }
    val used = RuleEngine.groupUsage(rules, apps.associate { it.packageName to it.usedTodayMs }, packages)
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardHeader(Icons.Filled.DateRange, "Today") {
                TextButton(onClick = onOpenApps) { Text("Apps and limits") }
            }
            Column {
                Text(formatDuration(status?.usedTodayMs ?: 0L), style = MaterialTheme.typography.headlineSmall)
                Text(
                    if (reportedToday) "in all apps together" else "The phone has not reported yet today.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GroupTime(DEFAULT_GROUP_NAME, used[null] ?: 0L, rules.dailyLimitMinutes)
            rules.groups.forEach { group -> GroupTime(group.name, used[group.id] ?: 0L, group.limitMinutes) }
        }
    }
}

@Composable
private fun GroupTime(name: String, usedMs: Long, limitMinutes: Int?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                if (limitMinutes != null) {
                    "${formatDuration(usedMs)} of ${formatMinutes(limitMinutes)}"
                } else {
                    "${formatDuration(usedMs)}, no limit"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (limitMinutes != null) UsageBar(usedMs / (limitMinutes * 60_000f))
    }
}

/** Where the phone was last seen, in a line. A tap goes to the map. */
@Composable
private fun WhereCard(location: ChildLocation?, here: Zone?, onOpen: () -> Unit) {
    AppCard(onClick = onOpen) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBubble(Icons.Filled.LocationOn, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        location == null -> "No position yet"
                        here != null -> "At ${here.name}"
                        else -> "Not in a zone"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    if (location == null) {
                        "Open the map to ask the phone for one."
                    } else {
                        "Updated ${relativeTime(location.timeMillis, System.currentTimeMillis())}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ZoneRow(zone: Zone, isHere: Boolean, onClick: (() -> Unit)?) {
    AppCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBubble(Icons.Filled.Place, size = 36.dp)
            Column(Modifier.weight(1f)) {
                Text(zone.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${zone.radiusMeters} m around the centre",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isHere) StatusChip("Here now", Tone.Good)
            if (onClick != null) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The name this child phone goes by, with the way to change it. */
@Composable
private fun NameCard(name: String, onEdit: (() -> Unit)?) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(Icons.Filled.Person, "Name") {
                if (onEdit != null) TextButton(onClick = onEdit) { Text("Change") }
            }
            Text(name.ifBlank { "No name yet" }, style = MaterialTheme.typography.bodyLarge)
            Text(
                "Shown on the home screen and in notifications. Use the child's name, " +
                    "or add the device when there are several, such as \"Mia's tablet\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NameDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current.take(Members.MAX_NAME_LENGTH)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change name") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(Members.MAX_NAME_LENGTH) },
                label = { Text("Child's or device's name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = Members.cleanName(name).isNotEmpty()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Everything the child phone needs switched on, one line each, as it last reported. */
@Composable
private fun PermissionsCard(status: DeviceStatus?) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(Icons.Filled.Lock, "On the child's phone")
            if (status == null) {
                Text(
                    "No data yet. Open the app on the child's phone and finish its setup.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                DeviceCheck.entries.forEach { check ->
                    val on = DeviceHealth.passes(check, status)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(check.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        StatusChip(if (on) "On" else "Off", if (on) Tone.Good else Tone.Attention)
                    }
                }
                // Not needed for the rules or the protection, so it is not one of the checks.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Notification access", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    StatusChip(
                        if (status.notificationAccess) "On" else "Off",
                        if (status.notificationAccess) Tone.Good else Tone.Neutral,
                    )
                }
                Text(
                    "These are switched on from the child's phone, by opening Parental Control there.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LimitDialog(
    title: String,
    current: Int?,
    onDismiss: () -> Unit,
    onSet: (Int?) -> Unit,
) {
    var text by remember { mutableStateOf(current?.toString().orEmpty()) }
    val minutes = text.toIntOrNull()?.takeIf { it in 1..1440 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { new -> text = new.filter(Char::isDigit).take(4) },
                label = { Text("Minutes per day") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSet(minutes) }, enabled = minutes != null) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSet(null) }) { Text("Remove limit") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

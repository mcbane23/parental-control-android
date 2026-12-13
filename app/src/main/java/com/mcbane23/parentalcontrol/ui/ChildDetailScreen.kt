package com.mcbane23.parentalcontrol.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.ChildTab
import com.mcbane23.parentalcontrol.live.LiveKind
import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppGroups
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.AppUsage
import com.mcbane23.parentalcontrol.data.ChildLocation
import com.mcbane23.parentalcontrol.data.ChildNotification
import com.mcbane23.parentalcontrol.data.ContentSettings
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.DayUsage
import com.mcbane23.parentalcontrol.data.DeviceCheck
import com.mcbane23.parentalcontrol.data.DeviceHealth
import com.mcbane23.parentalcontrol.data.DeviceStatus
import com.mcbane23.parentalcontrol.data.ExtraTime
import com.mcbane23.parentalcontrol.data.Member
import com.mcbane23.parentalcontrol.data.Members
import com.mcbane23.parentalcontrol.data.NotificationApps
import com.mcbane23.parentalcontrol.data.NotificationLog
import com.mcbane23.parentalcontrol.data.NotificationSettings
import com.mcbane23.parentalcontrol.data.PushSettings
import com.mcbane23.parentalcontrol.data.RuleEngine
import com.mcbane23.parentalcontrol.data.WeekLimit
import com.mcbane23.parentalcontrol.data.Zone
import com.mcbane23.parentalcontrol.data.Zones
import java.util.UUID

/** Alerts on the Today tab before the rest is left to the Activity tab. */
private const val OVERVIEW_ALERTS = 3

/** The dialog that is open, if any. */
private sealed interface Editing {
    data object DefaultLimit : Editing
    /** [group] is null while adding a new one. */
    data class Group(val group: AppGroup?) : Editing
    data class App(val app: AppUsage) : Editing
    /** Ticking the apps of one group; [group] as [RuleEngine.groupOf] returns it. */
    data class GroupApps(val group: String?) : Editing
    /** Extra time for today on one limit; [key] as [ExtraTime.groupKey] or [ExtraTime.appKey]. */
    data class Extra(val key: String, val name: String, val limitMinutes: Int) : Editing
    /** Choosing which limit gets extra time today, before [Extra]. */
    data object ExtraPick : Editing
    data object Name : Editing
    /** The switches for the notifications of each app. */
    data object AppSwitches : Editing
    data object ContentWords : Editing
    data class Notification(val item: ChildNotification) : Editing
}

/** What the Activity tab lists: everything in one line of time, or one kind only. */
private enum class ActivityKind(val label: String) { ALL("All"), NOTIFICATIONS("Notifications"), ALERTS("Alerts") }

/**
 * One child phone, for a parent, on four tabs: today at a glance, the apps with their groups
 * and limits, the map with its zones, and what happened on the phone (notifications and
 * alerts). What is set once for the device, the activity settings among them, opens from
 * the phone button at the top.
 */
@Composable
fun ChildDetailScreen(
    child: Member,
    /** Every child phone of the family, for switching to another one from the header. */
    children: List<Member>,
    onSwitchChild: (Member) -> Unit,
    tab: ChildTab,
    onSelectTab: (ChildTab) -> Unit,
    canManage: Boolean,
    status: DeviceStatus?,
    /** False until the child's report has been read, while nothing may be called missing yet. */
    loaded: Boolean,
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
    onSetDailyLimit: (WeekLimit?) -> Unit,
    /** Package name, whether it is blocked, group as in [AppRule.group], and the app's own limit in minutes. */
    onSetAppRule: (String, Boolean, String?, WeekLimit?) -> Unit,
    /** Package name to its new group, for several apps at once. */
    onSetAppGroups: (Map<String, String?>) -> Unit,
    onSaveGroup: (AppGroup) -> Unit,
    onDeleteGroup: (String) -> Unit,
    /** Extra minutes for today only on one limit, [ExtraTime.UNLIMITED], or null to take them away. */
    onSetExtraTime: (key: String, minutes: Int?) -> Unit,
    zones: List<Zone>,
    /** With a zone's id to change that zone, with an empty text for a new one, with null for all on the map. */
    onOpenZones: (String?) -> Unit,
    /** What arrived on the child phone, newest first, and the apps switched off for it. */
    notifications: List<ChildNotification>,
    notificationSettings: NotificationSettings,
    /** Package name, and true to switch its notifications off. */
    onSetNotificationsMuted: (String, Boolean) -> Unit,
    /** What the content filter on the child phone looks for. */
    contentSettings: ContentSettings,
    onSetContentSettings: (ContentSettings) -> Unit,
    /** This phone's own notification switches, for "Notify this phone". */
    push: PushSettings,
    demo: Boolean,
    onSetPush: (PushSettings) -> Unit,
    /** The new name for this child phone. */
    onRename: (String) -> Unit,
    /** For a live screenshot or listening. Null in the demo, where nothing is sent. */
    liveTarget: LiveTarget?,
    /** Open the extra time for today at once, as asked from the home screen. */
    askExtra: Boolean = false,
    /** [askExtra] has been followed and should not be followed again. */
    onExtraAsked: () -> Unit = {},
    onBack: () -> Unit,
) {
    var editing by remember { mutableStateOf<Editing?>(if (askExtra && canManage) Editing.ExtraPick else null) }
    LaunchedEffect(askExtra) { if (askExtra) onExtraAsked() }
    var live by remember { mutableStateOf<LiveKind?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var notificationFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var activityKind by rememberSaveable { mutableStateOf(ActivityKind.ALL) }
    // The phone's settings are no tab: they close back to the tab they were opened from.
    var deviceFrom by rememberSaveable { mutableStateOf(ChildTab.OVERVIEW) }
    val openDevice: () -> Unit = {
        deviceFrom = tab.takeIf { it != ChildTab.DEVICE } ?: deviceFrom
        onSelectTab(ChildTab.DEVICE)
    }
    val shownNotifications = NotificationLog.visible(notifications, notificationSettings.muted)
    // Back undoes one thing at a time: a search or a filter on the tab first, then the tab
    // itself for Today, and only from Today does it leave the child.
    val filtering = notificationFilter?.let { wanted -> shownNotifications.any { it.packageName == wanted } } == true
    val goBack: () -> Unit = {
        when {
            tab == ChildTab.APPS && query.isNotEmpty() -> query = ""
            tab == ChildTab.NOTIFICATIONS && activityKind == ActivityKind.NOTIFICATIONS && filtering -> notificationFilter = null
            tab == ChildTab.NOTIFICATIONS && activityKind != ActivityKind.ALL -> activityKind = ActivityKind.ALL
            tab == ChildTab.DEVICE -> onSelectTab(deviceFrom)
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
    // The limits as set for today's day of the week, without extra time; [rules] as saved.
    val weekdayRules = remember(rules, today) { RuleEngine.forWeekday(rules, today) }

    // The live viewer covers the whole child screen while it is open.
    Box(Modifier.fillMaxSize()) {
        AdaptivePanes(
            header = {
                ChildHeader(
                    child = child,
                    children = children,
                    onSwitchChild = onSwitchChild,
                    lastSeenMillis = status?.lastSeenMillis ?: 0L,
                    deviceOpen = tab == ChildTab.DEVICE,
                    // The arrow does what the back button does.
                    onBack = goBack,
                    onOpenDevice = { if (tab == ChildTab.DEVICE) onSelectTab(deviceFrom) else openDevice() },
                )
            },
            // The kind is part of the key so a change of filter starts the list from the top.
            paneKey = tab to activityKind,
            footer = { ChildTabs(tab, onSelectTab) },
            first = {
                when (tab) {
                    ChildTab.OVERVIEW -> {
                        // Only said when something is wrong: the calm case needs no card.
                        if (loaded && (status == null || DeviceHealth.failed(status).isNotEmpty())) {
                            item { StatusCard(status) }
                        }
                        item {
                            TodayCard(
                                status,
                                RuleEngine.forDay(rules, today),
                                apps,
                                reportedToday,
                                onOpenApps = { onSelectTab(ChildTab.APPS) },
                                onExtraTime = if (canManage && extraTargets(weekdayRules, apps, today).isNotEmpty()) {
                                    { editing = Editing.ExtraPick }
                                } else {
                                    null
                                },
                            )
                        }
                        item { LiveCard(child.name, status, canManage, onStart = { live = it }) }
                        item { HistoryCard(history, today) }
                    }
                    ChildTab.APPS -> {
                        if (apps.isEmpty()) {
                            if (loaded) item {
                                EmptyState(
                                    icon = AppIcons.Apps,
                                    title = "No apps yet",
                                    body = "The app list appears after the child's phone has finished setup.",
                                )
                            }
                        } else {
                            item { SearchField(query, onChange = { query = it }) }
                        }
                        groupSection(
                            group = null,
                            limitMinutes = weekdayRules.dailyLimitMinutes,
                            week = rules.defaultLimit,
                            rules = rules,
                            apps = apps,
                            query = query,
                            canManage = canManage,
                            onEditGroup = { editing = Editing.DefaultLimit },
                            onPickApps = { editing = Editing.GroupApps(null) },
                            onEditApp = { editing = Editing.App(it) },
                            today = today,
                            onExtend = {
                                weekdayRules.dailyLimitMinutes?.let { limit ->
                                    editing = Editing.Extra(ExtraTime.groupKey(null), DEFAULT_GROUP_NAME, limit)
                                }
                            },
                        )
                    }
                    ChildTab.NOTIFICATIONS -> {
                        item(key = "activity:kinds") {
                            ActivityKinds(activityKind, onSelect = { activityKind = it })
                        }
                        if (loaded) when (activityKind) {
                            ActivityKind.ALL -> activityTimeline(
                                notifications = shownNotifications,
                                alerts = alerts,
                                onOpen = { editing = Editing.Notification(it) },
                            )
                            ActivityKind.NOTIFICATIONS -> notificationList(
                                notifications = shownNotifications,
                                filter = notificationFilter,
                                onFilter = { notificationFilter = it },
                                onOpen = { editing = Editing.Notification(it) },
                            )
                            ActivityKind.ALERTS -> item(key = "activity:alerts") { AlertsCard(alerts, title = "Alerts") }
                        }
                    }
                    ChildTab.LOCATION -> {
                        item { LocationCard(child.name, location, canManage, busy, onRefreshLocation, zones) }
                    }
                    ChildTab.DEVICE -> {
                        item { SectionHeader("Device settings") }
                        item { NameCard(child.name, onEdit = if (canManage) ({ editing = Editing.Name }) else null) }
                        item { ProtectionCard(rules, canManage, busy, onSetRequireMobileData, onSetParentPin) }
                        item { PermissionsCard(status, loaded) }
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
                                    TextButton(
                                        onClick = {
                                            activityKind = ActivityKind.ALERTS
                                            onSelectTab(ChildTab.NOTIFICATIONS)
                                        },
                                    ) { Text("See all") }
                                }
                            }
                        }
                    }
                    ChildTab.APPS -> {
                        rules.groups.forEach { group ->
                            val todayLimit = weekdayRules.groups.firstOrNull { it.id == group.id }?.limitMinutes ?: group.limitMinutes
                            groupSection(
                                group = group.id,
                                limitMinutes = todayLimit,
                                week = group.weekLimit,
                                rules = rules,
                                apps = apps,
                                query = query,
                                canManage = canManage,
                                onEditGroup = { editing = Editing.Group(group) },
                                onPickApps = { editing = Editing.GroupApps(group.id) },
                                onEditApp = { editing = Editing.App(it) },
                                today = today,
                                onExtend = {
                                    editing = Editing.Extra(ExtraTime.groupKey(group.id), group.name, todayLimit)
                                },
                            )
                        }
                        groupSection(
                            group = AppGroups.ALWAYS,
                            limitMinutes = null,
                            week = null,
                            rules = rules,
                            apps = apps,
                            query = query,
                            canManage = canManage,
                            onEditGroup = null,
                            onPickApps = { editing = Editing.GroupApps(AppGroups.ALWAYS) },
                            onEditApp = { editing = Editing.App(it) },
                            today = today,
                            onExtend = {},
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
                                    shape = PillShape,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Add group")
                                }
                            }
                        }
                    }
                    ChildTab.NOTIFICATIONS -> Unit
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
                                    shape = PillShape,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Add zone")
                                }
                            }
                        }
                    }
                    // What decides which notifications arrive and what the content filter looks for.
                    // It lives here, not under the Activity list, so no one has to scroll past it.
                    ChildTab.DEVICE -> {
                        item(key = "activity:settings") { SectionHeader("Activity settings") }
                        notificationControls(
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
                        item(key = "activity:content") {
                            ContentFilterCard(
                                childName = child.name,
                                settings = contentSettings,
                                canManage = canManage,
                                busy = busy,
                                onChange = onSetContentSettings,
                                onEditWords = { editing = Editing.ContentWords },
                            )
                        }
                    }
                }
            },
        )
        live?.let { kind ->
            LiveViewer(kind, liveTarget, demo, child.name, onDismiss = { live = null })
        }
    }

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
        Editing.ContentWords -> ContentWordsDialog(
            settings = contentSettings,
            onSave = { list ->
                onSetContentSettings(contentSettings.copy(customWords = list))
                editing = null
            },
            onDismiss = { editing = null },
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
            current = rules.defaultLimit.takeIf { it.minutes != null },
            onDismiss = { editing = null },
            onSet = { limit ->
                onSetDailyLimit(limit)
                editing = null
            },
        )
        is Editing.Group -> GroupDialog(
            group = target.group,
            onDismiss = { editing = null },
            onSave = { name, limit ->
                val id = target.group?.id ?: UUID.randomUUID().toString().take(8)
                onSaveGroup(AppGroup(id, name, limit.minutes ?: 60, limit.byDay))
                // A new group is empty: go straight on to choosing its apps.
                editing = if (target.group == null && apps.isNotEmpty()) Editing.GroupApps(id) else null
            },
            onDelete = {
                target.group?.let { onDeleteGroup(it.id) }
                editing = null
            },
        )
        Editing.ExtraPick -> ExtraPickDialog(
            childName = child.name,
            targets = extraTargets(weekdayRules, apps, today),
            loaded = loaded,
            onPick = { target -> editing = Editing.Extra(target.key, target.name, target.limitMinutes) },
            onDismiss = { editing = null },
        )
        is Editing.Extra -> ExtraTimeDialog(
            name = target.name,
            limitMinutes = target.limitMinutes,
            current = rules.extraToday?.on(today, target.key),
            onDismiss = { editing = null },
            onSave = { minutes ->
                onSetExtraTime(target.key, minutes)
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
            extraToday = rules.extraToday?.on(today, ExtraTime.appKey(target.app.packageName)),
            // Extra time goes on the app's limit as it is today, if it has one today.
            onExtraToday = weekdayRules.apps[target.app.packageName]?.limitMinutes?.let { limit ->
                { _: Int -> editing = Editing.Extra(ExtraTime.appKey(target.app.packageName), target.app.label, limit) }
            },
            onDismiss = { editing = null },
            onSave = { blocked, group, limit ->
                onSetAppRule(target.app.packageName, blocked, group, limit)
                editing = null
            },
        )
    }
}

/** The tabs of a child's screen, in the order they are shown. The device settings are not one of them. */
private val BottomTabs = listOf(ChildTab.OVERVIEW, ChildTab.APPS, ChildTab.LOCATION, ChildTab.NOTIFICATIONS)

@Composable
private fun ChildTabs(selected: ChildTab, onSelect: (ChildTab) -> Unit) {
    PillTabs(
        tabs = BottomTabs.map { tab -> tab.look().let { (icon, label) -> PillTab(icon, label) } },
        selected = BottomTabs.indexOf(selected),
        onSelect = { onSelect(BottomTabs[it]) },
    )
}

private fun ChildTab.look(): Pair<ImageVector, String> = when (this) {
    ChildTab.OVERVIEW -> Icons.Filled.Home to "Today"
    ChildTab.APPS -> AppIcons.Apps to "Apps"
    ChildTab.NOTIFICATIONS -> Icons.Filled.Notifications to "Activity"
    ChildTab.LOCATION -> Icons.Filled.LocationOn to "Location"
    ChildTab.DEVICE -> AppIcons.Smartphone to "Device"
}

/**
 * The top of a child's screen: back, the child's name as the way to another child's phone,
 * and the phone button for what is set once on this device.
 */
@Composable
private fun ChildHeader(
    child: Member,
    children: List<Member>,
    onSwitchChild: (Member) -> Unit,
    lastSeenMillis: Long,
    deviceOpen: Boolean,
    onBack: () -> Unit,
    onOpenDevice: () -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    val others = children.size > 1
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
        Box(Modifier.weight(1f)) {
            Surface(
                onClick = { choosing = true },
                enabled = others,
                shape = PillShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier.padding(start = 4.dp, end = if (others) 8.dp else 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Avatar(child.name, size = 36.dp, shape = CircleShape)
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(child.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (lastSeenMillis > 0) {
                            Text(
                                "Seen ${relativeTime(lastSeenMillis, System.currentTimeMillis())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (others) Icon(Icons.Filled.ArrowDropDown, contentDescription = "Switch to another child")
                }
            }
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                children.forEach { other ->
                    DropdownMenuItem(
                        text = { Text(other.name) },
                        leadingIcon = { Avatar(other.name, size = 32.dp, shape = CircleShape) },
                        trailingIcon = {
                            if (other.uid == child.uid) Icon(Icons.Filled.Check, contentDescription = "Shown now")
                        },
                        onClick = {
                            choosing = false
                            onSwitchChild(other)
                        },
                    )
                }
            }
        }
        // A phone, not a gear: the gear on the home screen is the parent's own settings.
        RoundIconButton(
            AppIcons.Smartphone,
            if (deviceOpen) "Close phone settings" else "${child.name}'s phone settings",
            onClick = onOpenDevice,
            selected = deviceOpen,
        )
    }
}

/** The three kinds of the Activity tab as a row of chips. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityKinds(selected: ActivityKind, onSelect: (ActivityKind) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ActivityKind.entries.forEach { kind ->
            FilterChip(
                selected = kind == selected,
                onClick = { onSelect(kind) },
                label = { Text(kind.label) },
                shape = PillShape,
            )
        }
        // No settings button here: the activity settings are with the phone's settings, behind
        // the phone button at the top, so there is one way in and back returns to this tab.
    }
}

/** Longest list the Activity tab shows at once. */
private const val TIMELINE_MAX = 200

/**
 * Notifications and alerts in one list, newest first.
 *
 * @param notifications already without the apps that are switched off
 */
private fun LazyListScope.activityTimeline(
    notifications: List<ChildNotification>,
    alerts: List<Alert>,
    onOpen: (ChildNotification) -> Unit,
) {
    val entries = buildList<Pair<Long, Any>> {
        notifications.forEach { add(it.timeMillis to it) }
        alerts.forEach { add(it.timeMillis to it) }
    }.sortedByDescending { it.first }.take(TIMELINE_MAX)
    if (entries.isEmpty()) {
        item(key = "activity:empty") {
            EmptyState(
                icon = Icons.Filled.Notifications,
                title = "Nothing yet",
                body = "Notifications that arrive on the child's phone, zone arrivals, protection changes, " +
                    "PIN use and flagged content show up here, newest first.",
            )
        }
        return
    }
    // Two entries can share a time, so the place in the list is part of the key.
    items(entries.size, key = { index -> "activity:$index:${entries[index].first}" }) { index ->
        when (val entry = entries[index].second) {
            is ChildNotification -> NotificationRow(entry, onClick = { onOpen(entry) })
            is Alert -> AppCard {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconBubble(Icons.Filled.Warning, tone = Tone.Attention, size = 36.dp)
                    AlertRow(entry, modifier = Modifier.weight(1f))
                }
            }
        }
    }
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
        shape = PillShape,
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
    /** The limit as set for today's day of the week, before extra time. */
    limitMinutes: Int?,
    /** The limit with its days of the week, null for a group without one. */
    week: WeekLimit?,
    rules: ChildRules,
    apps: List<AppUsage>,
    query: String,
    canManage: Boolean,
    onEditGroup: (() -> Unit)?,
    onPickApps: () -> Unit,
    onEditApp: (AppUsage) -> Unit,
    /** Today's date as yyyy-MM-dd, for the extra time given for today only. */
    today: String,
    onExtend: () -> Unit,
) {
    val members = apps.filter { RuleEngine.groupOf(it.packageName, rules) == group }
    val shown = members.filter { matches(it, query) }
    if (query.isNotBlank() && shown.isEmpty()) return
    if (apps.isEmpty() && group == AppGroups.ALWAYS) return
    val usedMs = members.sumOf { it.usedTodayMs }
    // The whole group is one card: its header, then its apps as rows, most used first.
    item(key = "group:$group") {
        AppCard {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 8.dp)) {
                GroupHeader(
                    name = groupName(group, rules),
                    appCount = members.size,
                    usedMs = usedMs,
                    limitMinutes = limitMinutes,
                    week = week?.takeIf { it.varies },
                    always = group == AppGroups.ALWAYS,
                    extraToday = rules.extraToday?.on(today, ExtraTime.groupKey(group)),
                    onExtend = onExtend.takeIf { canManage && limitMinutes != null },
                    onEdit = onEditGroup.takeIf { canManage },
                    hasLimit = week?.minutes != null,
                    onPickApps = onPickApps.takeIf { canManage && apps.isNotEmpty() },
                )
                if (members.isEmpty()) {
                    Text(
                        if (canManage) "No apps here yet. Tap Choose apps to add some." else "No apps in this group.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 8.dp),
                    )
                }
                // Apps not used today and without a rule of their own wait behind one line,
                // unless a search is looking for them.
                val (active, idle) = shown.partition { app ->
                    val rule = rules.apps[app.packageName]
                    app.usedTodayMs > 0 || rule?.blocked == true || rule?.limitMinutes != null
                }
                var showIdle by rememberSaveable(group) { mutableStateOf(false) }
                val visible = if (query.isNotBlank() || showIdle) active + idle else active
                visible.forEach { app ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    AppRow(
                        app = app,
                        rule = rules.apps[app.packageName] ?: AppRule(),
                        weekday = WeekLimit.weekday(today),
                        extraToday = rules.extraToday?.on(today, ExtraTime.appKey(app.packageName)),
                        onEdit = if (canManage) ({ onEditApp(app) }) else null,
                    )
                }
                if (idle.isNotEmpty() && query.isBlank()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (idle.size == 1) "1 app not used today" else "${idle.size} apps not used today",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showIdle = !showIdle }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (showIdle) "Hide" else "Show")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupHeader(
    name: String,
    appCount: Int,
    usedMs: Long,
    limitMinutes: Int?,
    /** The limit by day of the week, only when it is not the same every day. */
    week: WeekLimit?,
    always: Boolean,
    /** Extra minutes given for today, [ExtraTime.UNLIMITED], or null. */
    extraToday: Int?,
    onExtend: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onPickApps: (() -> Unit)?,
    /** Whether a limit is set on any day, which decides between "Set" and "Change". */
    hasLimit: Boolean,
) {
    val count = if (appCount == 1) "1 app" else "$appCount apps"
    // What applies today; the stored limit stays as it is for tomorrow.
    val todayLimit = limitMinutes?.let { ExtraTime.extend(it, extraToday) }
    val time = when {
        limitMinutes != null && todayLimit == null -> "${formatDuration(usedMs)} today"
        todayLimit != null -> "${formatDuration(usedMs)} of ${formatMinutes(todayLimit)} today"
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
            if (todayLimit != null) UsageBar(usedMs / (todayLimit * 60_000f), Modifier.padding(top = 2.dp))
            if (week != null) {
                Text(
                    WeekSummary.of(week),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (limitMinutes != null && extraToday != null) {
                Text(
                    "${extraLabel(extraToday)} for today only. From tomorrow the usual limit again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            // The actions sit on a line of their own under the group, so each can say in full
            // what it does instead of squeezing beside the name.
            if (onExtend != null || onPickApps != null || onEdit != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val compact = PaddingValues(horizontal = 0.dp, vertical = 12.dp)
                    if (onExtend != null) {
                        TextButton(onClick = onExtend, contentPadding = compact) {
                            Text(if (extraToday == null) "Extra time today" else "Change extra time")
                        }
                    }
                    if (onPickApps != null) {
                        TextButton(onClick = onPickApps, contentPadding = compact) { Text("Choose apps") }
                    }
                    if (onEdit != null) {
                        TextButton(onClick = onEdit, contentPadding = compact) {
                            Text(
                                when {
                                    !hasLimit && !always -> "Set limit"
                                    name == DEFAULT_GROUP_NAME -> "Change limit"
                                    else -> "Edit group"
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One app. A tap opens everything that can be set for it: block, group and its own limit. */
@Composable
private fun AppRow(app: AppUsage, rule: AppRule, weekday: Int?, extraToday: Int?, onEdit: (() -> Unit)?) {
    val used = if (app.usedTodayMs > 0) "${formatDuration(app.usedTodayMs)} today" else "Not used today"
    // The app's own limit as set for today's day of the week.
    val dayLimit = if (weekday == null) rule.limitMinutes else rule.weekLimit.on(weekday)
    val limit = dayLimit?.let { ExtraTime.extend(it, extraToday) }
    val varies = rule.limitMinutes != null && rule.weekLimit.varies
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.small)
            .then(if (onEdit != null) Modifier.clickable(onClick = onEdit) else Modifier)
            .padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(app.packageName, app.label, size = 36.dp, blocked = rule.blocked)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(app.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    used,
                    limit?.takeIf { !rule.blocked }?.let { "own limit ${formatMinutes(it)}" + if (varies) " today" else "" },
                    "no own limit today".takeIf { !rule.blocked && varies && dayLimit == null },
                    extraToday?.takeIf { !rule.blocked && dayLimit != null }?.let { "${extraLabel(it)} today" },
                )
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

/**
 * Today's time, and how far each group is into its shared limit. With a Default limit the
 * ring, the big number and the line under it all speak of the Default group, so the ring's
 * share always matches the number beside it; the time in all apps follows below.
 */
@Composable
private fun TodayCard(
    status: DeviceStatus?,
    rules: ChildRules,
    apps: List<AppUsage>,
    reportedToday: Boolean,
    onOpenApps: () -> Unit,
    /** Opens the extra time for today; null when there is no limit or no right to change it. */
    onExtraTime: (() -> Unit)?,
) {
    val packages = apps.map { it.packageName }
    val used = RuleEngine.groupUsage(rules, apps.associate { it.packageName to it.usedTodayMs }, packages)
    val defaultUsed = used[null] ?: 0L
    val totalUsed = status?.usedTodayMs ?: 0L
    val limit = rules.dailyLimitMinutes
    AppCard {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val left = limit?.let { (it * 60_000L - defaultUsed).coerceAtLeast(0L) }
                if (limit != null && left != null) {
                    UsageRing(defaultUsed / (limit * 60_000f), size = 104.dp, label = if (left > 0) formatDurationCompact(left) else "0 min")
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        if (limit != null) "Left today, $DEFAULT_GROUP_NAME" else "Screen time today",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        when {
                            limit == null -> formatDuration(totalUsed)
                            left == 0L -> "Time is up"
                            else -> "${formatDuration(left ?: 0L)} of ${formatMinutes(limit)}"
                        },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        when {
                            !reportedToday -> "The phone has not reported yet today."
                            limit == null -> "in all apps together"
                            else -> "${formatDuration(totalUsed)} in all apps"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // The Default group is the ring above; the other groups follow, each with its own time.
            if (rules.groups.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                rules.groups.forEach { group -> GroupTime(group.name, used[group.id] ?: 0L, group.limitMinutes) }
            }
            // The most common thing to do here, a child asking for a little more, is one tap away.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onExtraTime != null) {
                    FilledTonalButton(onClick = onExtraTime, shape = PillShape) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Extra time")
                    }
                }
                TextButton(onClick = onOpenApps, modifier = Modifier.heightIn(min = 48.dp)) { Text("Apps and limits") }
            }
        }
    }
}

@Composable
private fun GroupTime(name: String, usedMs: Long, limitMinutes: Int?) {
    // A group whose limit was lifted for today has one that cannot run out.
    val limit = limitMinutes?.takeIf { it < ExtraTime.MAX_DAY_MINUTES }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val left = limit?.let { (it * 60_000L - usedMs).coerceAtLeast(0L) }
            Text(
                when {
                    limitMinutes != null && limit == null -> "${formatDuration(usedMs)}, no limit today"
                    limit == null -> "${formatDuration(usedMs)}, no limit"
                    left == 0L -> "Time is up (${formatMinutes(limit)})"
                    else -> "${formatDuration(left ?: 0L)} left of ${formatMinutes(limit)}"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (limit != null) UsageBar(usedMs / (limit * 60_000f))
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
                    zoneDetail(zone),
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
private fun PermissionsCard(status: DeviceStatus?, loaded: Boolean) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(Icons.Filled.Lock, "On the child's phone")
            if (status == null) {
                Text(
                    if (loaded) "No data yet. Open the app on the child's phone and finish its setup." else "Loading…",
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Microphone", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    StatusChip(
                        if (status.microphoneAccess) "On" else "Off",
                        if (status.microphoneAccess) Tone.Good else Tone.Neutral,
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

/** The default group's limit, the same every day or by day of the week. */
@Composable
private fun LimitDialog(
    title: String,
    /** The limit as saved, or null when there is none. */
    current: WeekLimit?,
    onDismiss: () -> Unit,
    /** The new limit, or null to remove it. */
    onSet: (WeekLimit?) -> Unit,
) {
    val limit = rememberWeekLimitState(current ?: WeekLimit(120), fallback = 120, allowNoLimit = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) { WeekLimitEditor(limit) }
        },
        confirmButton = {
            TextButton(onClick = { onSet(limit.result().takeIf { it.minutes != null }) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSet(null) }) { Text("Remove limit") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

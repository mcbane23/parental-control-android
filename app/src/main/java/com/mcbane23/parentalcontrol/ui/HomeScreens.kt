package com.mcbane23.parentalcontrol.ui

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.ChildSummary
import com.mcbane23.parentalcontrol.data.DeviceHealth
import com.mcbane23.parentalcontrol.data.Family
import com.mcbane23.parentalcontrol.data.Member
import com.mcbane23.parentalcontrol.data.PairingCode
import com.mcbane23.parentalcontrol.data.PairingCodes
import com.mcbane23.parentalcontrol.data.PushSettings
import com.mcbane23.parentalcontrol.data.Role
import com.mcbane23.parentalcontrol.data.RuleEngine

/** Alerts shown on the home screen before "Show more" is tapped, and after. */
private const val ALERTS_SHORT = 4
private const val ALERTS_LONG = 20

/**
 * The parent's home screen: the children, each with a line about its phone, and what their
 * phones reported lately. Everything that is set once lives behind the gear, in the settings.
 */
@Composable
fun ParentHomeScreen(
    family: Family,
    myUid: String,
    members: List<Member>,
    /** What each child phone last reported, by the child's uid. */
    summaries: Map<String, ChildSummary>,
    busy: Boolean,
    /** Showing the made-up demo family. */
    demo: Boolean,
    onDemo: () -> Unit,
    onAddChild: () -> Unit,
    onOpenChild: (Member) -> Unit,
    /** Opens the child with the extra time for today ready to give. */
    onExtraTime: (Member) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val me = members.firstOrNull { it.uid == myUid }
    val canManage = family.ownerUid == myUid || me?.fullControl == true
    val children = members.filter { it.role == Role.CHILD }
    val parents = members.filter { it.role == Role.PARENT }
    val alerts = children
        .flatMap { child -> summaries[child.uid]?.alerts.orEmpty().map { child to it } }
        .sortedByDescending { it.second.timeMillis }
    var allAlerts by rememberSaveable { mutableStateOf(false) }

    AdaptivePanes(
        header = {
            AppHeader(
                title = family.name,
                subtitle = "${count(children.size, "child", "children")}, ${count(parents.size, "parent", "parents")}",
                trailing = {
                    RoundIconButton(Icons.Filled.Settings, "Settings", onClick = onOpenSettings)
                },
            )
        },
        first = {
            item { SectionHeader("Children") }
            if (children.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Filled.Face,
                        title = "No child phones are paired yet",
                        body = if (canManage) {
                            "Tap \"Add child's phone\", then scan the code the app shows on that phone."
                        } else {
                            "A parent with full control can add one."
                        },
                    )
                }
                if (!demo) {
                    item {
                        TextButton(onClick = onDemo, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text("See it with a demo child")
                        }
                    }
                }
            }
            items(children, key = { it.uid }) { child ->
                ChildCard(
                    child,
                    summaries[child.uid],
                    onClick = { onOpenChild(child) },
                    onExtraTime = if (canManage) ({ onExtraTime(child) }) else null,
                )
            }
            if (canManage) {
                item {
                    Button(
                        onClick = onAddChild,
                        enabled = !busy,
                        shape = PillShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Add child's phone")
                    }
                }
            }
        },
        second = {
            if (children.isNotEmpty()) {
                item {
                    SectionHeader("Recent alerts") {
                        if (alerts.size > ALERTS_SHORT) {
                            TextButton(onClick = { allAlerts = !allAlerts }) {
                                Text(if (allAlerts) "Show less" else "Show more")
                            }
                        }
                    }
                }
                item {
                    AppCard {
                        if (alerts.isEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                IconBubble(Icons.Filled.Notifications, tone = Tone.Neutral, size = 36.dp)
                                Text(
                                    "Nothing to report. Zone arrivals, protection changes, PIN use and flagged content show up here.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        alerts.take(if (allAlerts) ALERTS_LONG else ALERTS_SHORT).forEachIndexed { index, (child, alert) ->
                            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            AlertRow(
                                alert = alert,
                                childName = child.name,
                                modifier = Modifier
                                    .clickable {
                                        if (alert.type == AlertType.TIME_REQUEST && canManage) onExtraTime(child) else onOpenChild(child)
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        },
    )
}

/**
 * One child on the home screen: how much of the Default group's time is left, where the
 * phone is, and a mark only when something needs a look.
 */
@Composable
private fun ChildCard(child: Member, summary: ChildSummary?, onClick: () -> Unit, onExtraTime: (() -> Unit)?) {
    val now = System.currentTimeMillis()
    val status = summary?.status
    val failed = status?.let(DeviceHealth::failed).orEmpty()
    val silent = status != null && DeviceHealth.silent(status, now)
    val where = summary?.zone?.let { "At ${it.name}" }
        ?: if (summary?.location != null) "Not in a zone" else "No position yet"
    val line = when {
        status == null -> "Waiting for the phone to finish setup"
        failed.isNotEmpty() -> failed.first().short
        silent -> "Last report ${relativeTime(status.lastSeenMillis, now)}"
        status.lastSeenMillis > 0 -> "$where, ${relativeTime(status.lastSeenMillis, now)}"
        else -> where
    }
    val rules = summary?.rules
    // Only where there is a limit to add to.
    val hasLimit = rules != null && (
        rules.dailyLimitMinutes != null || rules.groups.isNotEmpty() ||
            rules.apps.values.any { it.limitMinutes != null && !it.blocked }
        )
    AppCard(onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(
                    child.name,
                    size = 48.dp,
                    shape = CircleShape,
                    tone = if (failed.isNotEmpty()) Tone.Attention else Tone.Accent,
                )
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            child.name,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        // The phone's own report is the freshest; older app versions only send
                        // it with the position.
                        val battery = status?.batteryPercent ?: summary?.location?.batteryPercent
                        if (battery != null) BatteryBadge(battery, charging = status?.charging == true)
                    }
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (failed.isNotEmpty()) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // Nothing when all is well, so a mark always means: have a look.
                when {
                    status == null -> StatusChip("Setup", Tone.Neutral)
                    failed.isNotEmpty() -> StatusChip("Check", Tone.Attention)
                    silent -> StatusChip("Offline", Tone.Neutral)
                    onExtraTime != null && hasLimit -> FilledTonalButton(onClick = onExtraTime, shape = PillShape) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Time")
                    }
                }
            }
            if (status != null) TimeLeftLine(summary)
        }
    }
}

/** A small battery drawn to its level, the percentage, and a bolt while charging. */
@Composable
private fun BatteryBadge(percent: Int, charging: Boolean) {
    val low = percent <= LOW_BATTERY_PERCENT && !charging
    val color = if (low) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
    val label = if (charging) "Battery $percent%, charging" else "Battery $percent%"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = label },
    ) {
        Canvas(Modifier.size(width = 20.dp, height = 11.dp)) {
            val stroke = 1.5.dp.toPx()
            val tip = 2.dp.toPx()
            val body = Size(size.width - tip, size.height)
            drawRoundRect(
                color,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(body.width - stroke, body.height - stroke),
                cornerRadius = CornerRadius(2.5.dp.toPx()),
                style = Stroke(stroke),
            )
            drawRoundRect(
                color,
                topLeft = Offset(body.width, size.height * 0.3f),
                size = Size(tip, size.height * 0.4f),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
            val inset = stroke + 1.dp.toPx()
            val full = body.width - 2 * inset
            drawRoundRect(
                color,
                topLeft = Offset(inset, inset),
                size = Size(full * percent.coerceIn(0, 100) / 100f, body.height - 2 * inset),
                cornerRadius = CornerRadius(1.dp.toPx()),
            )
        }
        Text("$percent%", style = MaterialTheme.typography.labelLarge, color = color)
        if (charging) Icon(AppIcons.Bolt, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
    }
}

/** At or below this, the battery on a child's card is shown in red. */
private const val LOW_BATTERY_PERCENT = 15

/**
 * The Default group's time left, as on the child's own phone, with the time in all apps
 * under it. Without a Default limit, the time in all apps is the big number.
 */
@Composable
private fun TimeLeftLine(summary: ChildSummary) {
    val status = summary.status ?: return
    val rules = summary.rules
    val limit = rules?.dailyLimitMinutes
    if (rules == null || limit == null) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(formatDuration(status.usedTodayMs), style = MaterialTheme.typography.headlineMedium)
            Text(
                "today, no limit",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        return
    }
    val apps = summary.usage.apps
    val used = RuleEngine.groupUsage(rules, apps.associate { it.packageName to it.usedTodayMs }, apps.map { it.packageName })[null] ?: 0L
    val left = (limit * 60_000L - used).coerceAtLeast(0L)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (left > 0) "${formatDuration(left)} left" else "Time is up",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                "of ${formatMinutes(limit)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        UsageBar(used / (limit * 60_000f))
        Text(
            "${formatDuration(status.usedTodayMs)} in all apps today",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One alert with its age. With [childName] it also says whose phone it came from. */
@Composable
fun AlertRow(alert: Alert, modifier: Modifier = Modifier, childName: String? = null) {
    Column(modifier.fillMaxWidth()) {
        Text(describeAlert(alert), style = MaterialTheme.typography.bodyMedium)
        Text(
            listOfNotNull(childName, relativeTime(alert.timeMillis, System.currentTimeMillis())).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlaggedPictureButton(alert)
    }
}

/** "5 minutes ago", "Yesterday". */
fun relativeTime(millis: Long, nowMillis: Long): String =
    DateUtils.getRelativeTimeSpanString(millis, nowMillis, DateUtils.MINUTE_IN_MILLIS).toString()

/**
 * What a parent sets once and rarely touches again: notifications on this phone, the other
 * parents and what they may do, and signing out.
 */
@Composable
fun ParentSettingsScreen(
    family: Family,
    myUid: String,
    members: List<Member>,
    busy: Boolean,
    demo: Boolean,
    /** This phone's push notifications, and the parent changing them. */
    push: PushSettings,
    onSetPush: (PushSettings) -> Unit,
    onInviteParent: () -> Unit,
    onSetFullControl: (Member, Boolean) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (confirmDelete) {
        DeleteAccountDialog(
            text = DeleteAccount.text(
                familyName = family.name,
                owner = family.ownerUid == myUid,
                children = members.count { it.role == Role.CHILD },
                otherParents = members.count { it.role == Role.PARENT && it.uid != myUid },
            ),
            onConfirm = {
                confirmDelete = false
                onDeleteAccount()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    val me = members.firstOrNull { it.uid == myUid }
    val iAmOwner = family.ownerUid == myUid
    val canManage = iAmOwner || me?.fullControl == true
    val parents = members.filter { it.role == Role.PARENT }

    AdaptivePanes(
        header = { AppHeader(title = "Settings", subtitle = family.name, onBack = onBack) },
        first = {
            item { SectionHeader("This phone") }
            item { NotificationsCard(settings = push, demo = demo, busy = busy, onChange = onSetPush) }
            item { ThemeCard() }
        },
        second = {
            item { SectionHeader("Parents") }
            item {
                AppCard {
                    parents.forEachIndexed { index, parent ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Avatar(parent.name, size = 36.dp, shape = CircleShape)
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (parent.uid == myUid) "${parent.name} (you)" else parent.name,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    when {
                                        parent.owner -> "Main parent"
                                        parent.fullControl -> "Full control"
                                        else -> "Can view only"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (iAmOwner && !parent.owner) {
                                Switch(
                                    checked = parent.fullControl,
                                    onCheckedChange = { onSetFullControl(parent, it) },
                                    enabled = !busy,
                                )
                            }
                        }
                    }
                }
            }
            if (canManage) {
                item {
                    OutlinedButton(
                        onClick = onInviteParent,
                        enabled = !busy,
                        shape = PillShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Invite another parent")
                    }
                }
            }
            item { SectionHeader("Account") }
            item {
                AppCard {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppVersion(Modifier.weight(1f))
                        TextButton(onClick = onSignOut, enabled = !busy) {
                            Icon(
                                Icons.AutoMirrored.Filled.ExitToApp,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (demo) "Exit demo" else "Sign out")
                        }
                    }
                }
            }
            // The demo has no account behind it.
            if (!demo) {
                item {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        DeleteAccountButton(enabled = !busy, onClick = { confirmDelete = true })
                    }
                }
            }
        },
    )
}

/**
 * Where a parent adds a child's phone: they name the child, then scan the QR code that the
 * app shows on that phone, or type the code under it.
 */
@Composable
fun AddChildScreen(
    busy: Boolean,
    onPair: (code: String, childName: String) -> Unit,
    /** Shows a short message, for what the scanner has to say. */
    onMessage: (String) -> Unit,
    onDone: () -> Unit,
) {
    BackHandler(onBack = onDone)
    val context = LocalContext.current
    var childName by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        AppHeader(title = "Add child's phone", onBack = onDone)
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "Open the app on your child's phone and choose \"This is my child's phone\". " +
                        "It shows a QR code with a code under it.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                OutlinedTextField(
                    value = childName,
                    onValueChange = { childName = it },
                    label = { Text("Child's name") },
                    singleLine = true,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        scanPairingCode(
                            context,
                            onCode = { scanned ->
                                code = scanned
                                if (childName.isNotBlank()) {
                                    onPair(scanned, childName)
                                } else {
                                    onMessage("Code scanned. Type the child's name, then tap Pair.")
                                }
                            },
                            onError = onMessage,
                        )
                    },
                    enabled = !busy,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Scan the QR code") }
                AppCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Or type the code", style = MaterialTheme.typography.titleMedium)
                        CodeField(code = code, onChange = { code = it })
                        OutlinedButton(
                            onClick = { onPair(code, childName) },
                            enabled = !busy && PairingCodes.isWellFormed(code) && childName.isNotBlank(),
                            shape = PillShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Pair") }
                    }
                }
                Text(
                    "A code works once. The child's phone moves on by itself when it is paired.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The code that invites another parent to the family, on a screen of its own. */
@Composable
fun PairingCodeScreen(
    pairingCode: PairingCode,
    demo: Boolean,
    onDone: () -> Unit,
) {
    BackHandler(onBack = onDone)
    Column(Modifier.fillMaxSize()) {
        AppHeader(title = "Invite a parent", onBack = onDone)
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .widthIn(max = 480.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "The other parent signs in with Google, then types this code under \"Join one with an invite code\".",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        pairingCode.code,
                        style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 4.sp),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    )
                }
                Text(
                    if (demo) {
                        "This is a sample code from the demo. It does not invite anyone."
                    } else {
                        "The code works once and expires in ${PairingCodes.VALID_MINUTES} minutes."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onDone, shape = PillShape, modifier = Modifier.fillMaxWidth()) {
                    Text("Done")
                }
            }
        }
    }
}

/** "1 child", "2 children". */
private fun count(n: Int, one: String, many: String): String = "$n ${if (n == 1) one else many}"

/** Light, dark, or whatever the phone itself is set to. Kept on this phone only. */
@Composable
private fun ThemeCard() {
    val context = LocalContext.current
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Theme", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    val on = ThemeSettings.mode == mode
                    Surface(
                        onClick = { ThemeSettings.set(context, mode) },
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = PillShape,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(mode.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

package com.mcbane23.parentalcontrol.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.data.ChildNotification
import com.mcbane23.parentalcontrol.data.NotificationApp
import com.mcbane23.parentalcontrol.data.PushSettings

/**
 * The top of a child's Notifs tab: whether the child phone passes notifications on at all,
 * whether this phone is told at once, and the way to the per-app switches.
 *
 * @param accessOn false when the child phone reported that notification access is off there
 * @param apps every app that can be switched, see [com.mcbane23.parentalcontrol.data.NotificationApps]
 */
fun LazyListScope.notificationControls(
    childName: String,
    accessOn: Boolean,
    apps: List<NotificationApp>,
    canManage: Boolean,
    push: PushSettings,
    demo: Boolean,
    busy: Boolean,
    onSetPush: (PushSettings) -> Unit,
    onChooseApps: () -> Unit,
) {
    if (!accessOn) {
        item(key = "notifications:access") {
            AppCard(containerColor = MaterialTheme.colorScheme.errorContainer) {
                Text(
                    "Notification access is off on $childName's phone, so nothing new arrives here. " +
                        "Open Parental Control on that phone and do the step \"Notifications\".",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
    item(key = "notifications:push") { NotifyThisPhoneCard(push, demo, busy, onSetPush) }
    item(key = "notifications:apps") {
        val off = apps.filter { it.muted }
        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CardHeader(Icons.Filled.Notifications, "Apps") {
                    if (canManage) TextButton(onClick = onChooseApps) { Text("Choose") }
                }
                Text(
                    when {
                        off.isEmpty() -> "Notifications from every app are shown."
                        off.size <= 3 -> "Switched off: ${off.joinToString(", ") { it.label }}."
                        else -> "Switched off: ${off.take(3).joinToString(", ") { it.label }} and ${off.size - 3} more."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    if (canManage) {
                        "Switch off the apps you are not interested in. Their notifications are then " +
                            "not sent from the child's phone at all, and not shown on yours." +
                            if (off.isEmpty()) "" else " Tap Choose to switch an app back on: switched off apps are at the top."
                    } else {
                        "A parent with full control chooses the apps."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The notifications themselves, newest first, with a row of apps to narrow them down.
 *
 * @param notifications already without the apps that are switched off
 * @param filter the package name of the only app to show, or null for all
 */
@OptIn(ExperimentalMaterial3Api::class)
fun LazyListScope.notificationList(
    notifications: List<ChildNotification>,
    filter: String?,
    onFilter: (String?) -> Unit,
    onOpen: (ChildNotification) -> Unit,
) {
    if (notifications.isEmpty()) {
        item(key = "notifications:empty") {
            EmptyState(
                icon = Icons.Filled.Notifications,
                title = "No notifications yet",
                body = "What arrives on the child's phone shows up here a few seconds later: " +
                    "the app, the title and the text. The latest 200 are kept.",
            )
        }
        return
    }
    // In the order the apps first appear, so the app that wrote last comes first.
    val senders = notifications.distinctBy { it.packageName }
    val active = filter?.takeIf { wanted -> senders.any { it.packageName == wanted } }
    if (senders.size > 1) {
        item(key = "notifications:filter") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected = active == null, onClick = { onFilter(null) }, label = { Text("All") })
                }
                items(senders, key = { it.packageName }) { sender ->
                    FilterChip(
                        selected = active == sender.packageName,
                        onClick = { onFilter(if (active == sender.packageName) null else sender.packageName) },
                        label = { Text(sender.appLabel, maxLines = 1) },
                    )
                }
            }
        }
    }
    val shown = if (active == null) notifications else notifications.filter { it.packageName == active }
    // Two notifications can share an app and a time, so the place in the list is part of the key.
    items(shown.size, key = { index -> "notification:$index:${shown[index].packageName}:${shown[index].timeMillis}" }) { index ->
        NotificationRow(shown[index], onClick = { onOpen(shown[index]) })
    }
}

/** One notification as a card. Also a line of the Activity tab's mixed list. */
@Composable
fun NotificationRow(item: ChildNotification, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(item.packageName, item.appLabel, size = 36.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "${item.appLabel} · ${relativeTime(item.timeMillis, System.currentTimeMillis())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.title.isNotEmpty()) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (item.text.isNotEmpty()) {
                    Text(item.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** One notification in full, with the way to switch its app off. */
@Composable
fun NotificationDialog(item: ChildNotification, onMute: (() -> Unit)?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val time = DateUtils.formatDateTime(
        context,
        item.timeMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(item.appLabel) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (item.title.isNotEmpty()) Text(item.title, style = MaterialTheme.typography.titleMedium)
                if (item.text.isNotEmpty()) Text(item.text, style = MaterialTheme.typography.bodyLarge)
                Text(time, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            if (onMute != null) TextButton(onClick = onMute) { Text("Switch off ${item.appLabel}") }
        },
    )
}

/** Every app with a switch. Each switch is saved as it is flipped. */
@Composable
fun NotificationAppsDialog(
    apps: List<NotificationApp>,
    busy: Boolean,
    onSetMuted: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Notifications by app") },
        text = {
            if (apps.isEmpty()) {
                Text("The apps appear after the child's phone has finished setup.")
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(apps, key = { it.packageName }) { app ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(app.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        app.muted -> "Switched off"
                                        app.count == 1 -> "1 notification"
                                        app.count > 1 -> "${app.count} notifications"
                                        else -> "Nothing received yet"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = !app.muted,
                                onCheckedChange = { on -> onSetMuted(app.packageName, !on) },
                                enabled = !busy,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

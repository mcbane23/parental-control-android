package com.mcbane23.parentalcontrol.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mcbane23.parentalcontrol.data.PushSettings

/**
 * A parent's own switches for push notifications on this phone. Every parent has them,
 * with or without full control, because they change nothing for the rest of the family.
 */
@Composable
fun NotificationsCard(
    settings: PushSettings,
    /** In the demo nothing is asked of Android and nothing is registered. */
    demo: Boolean,
    busy: Boolean,
    onChange: (PushSettings) -> Unit,
) {
    val context = LocalContext.current
    val changer = rememberPushChanger(demo, onChange)
    val allowed = changer.allowed
    val refused = changer.refused
    val change = changer.change

    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(Icons.Filled.Notifications, "Notifications") {
                StatusChip(if (settings.enabled) "On" else "Off", if (settings.enabled) Tone.Good else Tone.Neutral)
            }
            SwitchRow(
                title = "Alerts from the children's phones",
                body = "When a phone enters or leaves a zone, is cut off from mobile data, when its " +
                    "protection is switched off and when the parent PIN is tried or used.",
                checked = settings.alerts,
                enabled = !busy,
                onChange = { change(settings.copy(alerts = it)) },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                title = "Phone not reachable",
                body = "When nothing was heard from a child's phone for an hour. A phone that is " +
                    "switched off, without signal or asleep overnight can cause this too.",
                checked = settings.unreachable,
                enabled = !busy,
                onChange = { change(settings.copy(unreachable = it)) },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SwitchRow(
                title = "Notifications the children receive",
                body = "Every notification that arrives on a child's phone is shown on this phone " +
                    "too, except from the apps you switched off on the child's Notifs tab.",
                checked = settings.childNotifications,
                enabled = !busy,
                onChange = { change(settings.copy(childNotifications = it)) },
            )
            if (settings.enabled) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    "This phone watches for alerts itself, so Parental Control keeps a small " +
                        "notification in the status bar. If alerts arrive late, set the app's " +
                        "battery use to Unrestricted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!demo) {
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                        .setData(Uri.fromParts("package", context.packageName, null)),
                                )
                            }
                        },
                    ) { Text("Open app settings") }
                }
            }
            if (!allowed && (settings.enabled || refused)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NotAllowedNote()
            }
        }
    }
}

/** What changes the switches, after asking Android for its notification permission where needed. */
private class PushChanger(
    /** Whether Android lets the app show notifications on this phone. */
    val allowed: Boolean,
    /** The person was asked and said no, or cannot be asked again. */
    val refused: Boolean,
    val change: (PushSettings) -> Unit,
)

@Composable
private fun rememberPushChanger(demo: Boolean, onChange: (PushSettings) -> Unit): PushChanger {
    val context = LocalContext.current
    // Re-read Android's notification setting when coming back, for example from Settings.
    var checks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        checks++
        onPauseOrDispose { }
    }
    val allowed = remember(checks) { demo || NotificationManagerCompat.from(context).areNotificationsEnabled() }

    /** The choice that waits for Android's answer to the permission question. */
    var pending by remember { mutableStateOf<PushSettings?>(null) }
    var refused by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val wanted = pending
        pending = null
        refused = !granted
        checks++
        if (granted && wanted != null) onChange(wanted)
    }

    fun change(wanted: PushSettings) {
        val canAsk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        when {
            !wanted.enabled || allowed -> onChange(wanted)
            canAsk -> {
                pending = wanted
                askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            else -> refused = true
        }
    }

    return PushChanger(allowed, refused) { change(it) }
}

@Composable
private fun NotAllowedNote() {
    val context = LocalContext.current
    Text(
        "Android does not let Parental Control show notifications on this phone. " +
            "Allow them in the settings, then switch them on here.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
    OutlinedButton(
        onClick = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                )
            }
        },
        shape = MaterialTheme.shapes.small,
    ) { Text("Open notification settings") }
}

/**
 * The same switch as "Notifications the children receive" in the settings, on the child's
 * Notifs tab, where a parent decides from day to day whether to be told at once.
 */
@Composable
fun NotifyThisPhoneCard(settings: PushSettings, demo: Boolean, busy: Boolean, onChange: (PushSettings) -> Unit) {
    val changer = rememberPushChanger(demo, onChange)
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SwitchRow(
                title = "Notify this phone",
                body = "Show a notification on this phone whenever one arrives on a child's phone. " +
                    "It counts for all your children. Apps you switched off stay quiet.",
                checked = settings.childNotifications,
                enabled = !busy,
                onChange = { changer.change(settings.copy(childNotifications = it)) },
            )
            if (!changer.allowed && (settings.childNotifications || changer.refused)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NotAllowedNote()
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

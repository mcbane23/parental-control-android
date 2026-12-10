package com.mcbane23.parentalcontrol.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mcbane23.parentalcontrol.child.AdminReceiver
import com.mcbane23.parentalcontrol.child.GuardState
import com.mcbane23.parentalcontrol.child.LocationPermissions
import com.mcbane23.parentalcontrol.child.LocationService
import com.mcbane23.parentalcontrol.child.UsageTracker
import com.mcbane23.parentalcontrol.data.AppUsage
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.DeviceStatus
import com.mcbane23.parentalcontrol.data.Family
import com.mcbane23.parentalcontrol.data.RuleEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ChildHomeScreen(
    family: Family,
    rules: ChildRules,
    onReport: (DeviceStatus, List<AppUsage>) -> Unit,
) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf<UsageTracker.Snapshot?>(null) }

    // Re-read permissions and usage every time the screen comes back, for example
    // after returning from Settings.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    // Android answers permission requests through these; bumping the counter re-reads the state.
    val askLocation = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { resumes++ }
    val askBackground = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { resumes++ }
    val askMicrophone = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { resumes++ }
    // Android closes its "activate device admin" screen at once when it is started as a new
    // task, so this one is launched from the activity itself.
    val askAdmin = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { resumes++ }

    // Android does not let an app switch Location on by itself. This shows the system's own
    // "turn on location" dialog, which takes one tap; where it cannot be shown, the settings open.
    val askSwitchOn = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { resumes++ }
    fun askToSwitchLocationOn() {
        val wanted = LocationSettingsRequest.Builder()
            .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 60_000L).build())
            .setAlwaysShow(true)
            .build()
        runCatching {
            LocationServices.getSettingsClient(context).checkLocationSettings(wanted)
                .addOnSuccessListener { resumes++ }
                .addOnFailureListener { error ->
                    val shown = (error as? ResolvableApiException)?.let { resolvable ->
                        runCatching {
                            askSwitchOn.launch(IntentSenderRequest.Builder(resolvable.resolution).build())
                        }.isSuccess
                    } ?: false
                    if (!shown) context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
        }.onFailure { context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
    }
    // Asked once by itself when the app is opened; after that only from the button.
    var askedToSwitchOn by rememberSaveable { mutableStateOf(false) }
    val locationIsOff = snapshot?.status?.let { it.locationAccess && !it.locationOn } == true
    LaunchedEffect(locationIsOff) {
        if (locationIsOff && !askedToSwitchOn) {
            askedToSwitchOn = true
            askToSwitchLocationOn()
        }
    }

    LaunchedEffect(resumes) {
        LocationService.start(context)
        val fresh = withContext(Dispatchers.Default) { UsageTracker.snapshot(context) }
        snapshot = fresh
        onReport(fresh.status, fresh.apps)
    }

    val status = snapshot?.status
    Column(Modifier.fillMaxSize()) {
    AppHeader(title = family.name, subtitle = "This phone is managed by your family")
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
    Column(
        modifier = Modifier
            .widthIn(max = 600.dp)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val setupDone = status == null ||
            (status.usageAccess && status.accessibility && status.locationAccess && status.deviceAdmin)
        if (status != null && !setupDone) {
            val done = listOf(status.usageAccess, status.accessibility, status.locationAccess, status.deviceAdmin)
                .count { it }
            AppCard(containerColor = MaterialTheme.colorScheme.errorContainer) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Finish setup", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "A parent should do these steps. All of them are needed for the rules, location and protection to work.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    UsageBar(done / 4f)
                    Text("$done of 4 steps done", style = MaterialTheme.typography.labelMedium)
                    // Every step by its name, done or not, so the list does not shrink to
                    // "2.", "4." as steps are finished, and a step can be found by the name
                    // the parent's phone uses for it.
                    SetupStep("Usage access", status.usageAccess)
                    SetupStep("Accessibility", status.accessibility)
                    SetupStep("Location", status.locationAccess)
                    SetupStep("Uninstall protection", status.deviceAdmin)
                    SetupStep("Notifications (optional)", status.notificationAccess)
                    SetupStep("Microphone (optional)", status.microphoneAccess)
                }
            }
        }
        if (status != null && !status.usageAccess) {
            SetupCard(
                icon = Icons.Filled.DateRange,
                title = "Usage access",
                body = "Lets the app count how long each app is used. Find Parental Control in the list and switch it on.",
                button = "Open usage access",
                onClick = { context.open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            )
        }
        if (status != null && !status.accessibility) {
            SetupCard(
                icon = Icons.Filled.Settings,
                title = "Accessibility",
                body = "Lets the app see which app is open, so it can block it. Under Installed apps, " +
                    "choose Parental Control and switch it on.\n\n" +
                    "If Android says the setting is restricted: open App info below, tap the three dots " +
                    "at the top right, choose \"Allow restricted settings\", then try again.",
                button = "Open accessibility",
                onClick = { context.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                secondButton = "App info",
                onSecondClick = { context.openAppInfo() },
            )
        }

        if (status != null && !status.locationAccess) {
            if (!LocationPermissions.hasForeground(context)) {
                SetupCard(
                    icon = Icons.Filled.LocationOn,
                    title = "Location",
                    body = "Lets parents see where this phone is. Choose \"While using the app\" and " +
                        "\"Precise\", and allow notifications so the sharing notice can be shown.",
                    button = "Allow location",
                    onClick = {
                        val permissions = buildList {
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        askLocation.launch(permissions.toTypedArray())
                    },
                    secondButton = "App info",
                    onSecondClick = { context.openAppInfo() },
                )
            } else {
                SetupCard(
                    icon = Icons.Filled.LocationOn,
                    title = "Location, all the time",
                    body = "Choose \"Allow all the time\", so location keeps working when the app is closed " +
                        "and after the phone restarts. If nothing opens, use App info, then Permissions, then Location.",
                    button = "Allow all the time",
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    },
                    secondButton = "App info",
                    onSecondClick = { context.openAppInfo() },
                )
            }
        }

        if (status != null && status.locationAccess && !status.locationOn) {
            SetupCard(
                icon = Icons.Filled.LocationOn,
                title = "Location is switched off",
                body = "Location is switched off in this phone's settings, so its position cannot be " +
                    "shared. The app cannot switch it on by itself: tap the button and confirm. " +
                    "If there is a Location accuracy setting, switch that on too.",
                button = "Switch on location",
                onClick = { askToSwitchLocationOn() },
                secondButton = "Location settings",
                onSecondClick = { context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
            )
        }

        if (status != null && !status.deviceAdmin) {
            SetupCard(
                icon = Icons.Filled.Lock,
                title = "Uninstall protection",
                body = "Stops the app from being uninstalled from this phone. Tap Activate on the next screen. " +
                    "If the parent PIN is asked for first, enter it and carry on.\n\n" +
                    "If nothing opens: tap Device admin apps, choose Parental Control and switch it on. " +
                    "The rules and location work without this step too.",
                button = "Switch on protection",
                onClick = {
                    runCatching { askAdmin.launch(AdminReceiver.activationIntent(context)) }
                        .onFailure { context.openDeviceAdminApps() }
                },
                secondButton = "Device admin apps",
                onSecondClick = { context.openDeviceAdminApps() },
            )
        }

        if (status != null && !status.notificationAccess) {
            SetupCard(
                icon = Icons.Filled.Notifications,
                title = "Notifications (optional)",
                body = "Lets parents read the notifications that arrive on this phone: the app, the title " +
                    "and the text. Choose Parental Control in the list and allow it. " +
                    "If the parent PIN is asked for first, enter it and carry on.\n\n" +
                    "If Android says the setting is restricted: open App info below, tap the three dots " +
                    "at the top right, choose \"Allow restricted settings\", then try again. " +
                    "The rules, location and protection work without this step.",
                button = "Open notification access",
                onClick = {
                    if (!context.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) {
                        context.open(Intent(Settings.ACTION_SETTINGS))
                    }
                },
                secondButton = "App info",
                onSecondClick = { context.openAppInfo() },
            )
        }

        if (status != null && !status.microphoneAccess) {
            SetupCard(
                icon = Icons.Filled.Phone,
                title = "Microphone (optional)",
                body = "Lets a parent listen live through this phone's microphone. Choose \"While using the app\". " +
                    "Android shows its microphone sign at the top of the screen whenever a parent listens. " +
                    "The rules, location and protection work without this step.",
                button = "Allow microphone",
                onClick = { askMicrophone.launch(Manifest.permission.RECORD_AUDIO) },
                secondButton = "App info",
                onSecondClick = { context.openAppInfo() },
            )
        }

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CardHeader(Icons.Filled.DateRange, "Today")
                // Each group of apps has its own time. The ring is for the default group.
                val groupUsed = RuleEngine.groupUsage(
                    rules,
                    snapshot?.usageMs.orEmpty(),
                    snapshot?.apps.orEmpty().map { it.packageName },
                )
                val used = groupUsed[null] ?: 0L
                val limit = rules.dailyLimitMinutes
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (limit != null) UsageRing(used / (limit * 60_000f))
                    Column(Modifier.weight(1f)) {
                        if (limit == null) {
                            Text("${formatDuration(used)} used.", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "No daily limit is set.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val left = (limit * 60_000L - used).coerceAtLeast(0L)
                            Text(
                                if (left > 0) "${formatDuration(left)} left." else "Time is up for today.",
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                "${formatDuration(used)} used of ${formatMinutes(limit)}.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                rules.groups.forEach { group ->
                    val groupMs = groupUsed[group.id] ?: 0L
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(group.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            val groupLeft = (group.limitMinutes * 60_000L - groupMs).coerceAtLeast(0L)
                            Text(
                                if (groupLeft > 0) "${formatDuration(groupLeft)} left" else "Time is up",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        UsageBar(groupMs / (group.limitMinutes * 60_000f))
                    }
                }
            }
        }

        val limited = rules.apps.filterValues { it.blocked || it.limitMinutes != null }
        if (limited.isNotEmpty()) {
            AppCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardHeader(Icons.Filled.Menu, "App rules")
                    val labels = snapshot?.apps.orEmpty().associate { it.packageName to it.label }
                    limited.forEach { (pkg, rule) ->
                        val name = labels[pkg] ?: pkg
                        val limit = rule.limitMinutes
                        val used = snapshot?.usageMs?.get(pkg) ?: 0L
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                when {
                                    rule.blocked -> StatusChip("Blocked", Tone.Attention)
                                    limit != null -> Text(
                                        "${formatDuration(used)} of ${formatMinutes(limit)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (!rule.blocked && limit != null) UsageBar(used / (limit * 60_000f))
                        }
                    }
                }
            }
        }

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CardHeader(Icons.Filled.Lock, "Protection")
                Text(
                    if (rules.requireMobileData) {
                        "Mobile data must stay on. Away from Wi-Fi, apps are locked while mobile data is " +
                            "switched off or flight mode is on."
                    } else {
                        "Mobile data may be switched off."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    if (rules.pinSet) {
                        "Removing or switching off this app needs the parent PIN."
                    } else {
                        "No parent PIN yet. A parent sets it from their own phone."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    if (status?.microphoneAccess == true) {
                        "Your parents can take a screenshot of this phone and listen through its microphone " +
                            "while they are connected. Android shows its microphone sign while they listen."
                    } else {
                        "Your parents can take a screenshot of this phone while they are connected."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (status?.notificationAccess == true) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        "Your parents can read the notifications that arrive on this phone: the app, " +
                            "the title and the text.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        // The guard's last decision helps a parent find out why an app was or was not locked,
        // but it is technical, so it stays hidden until the version line is tapped.
        var showCheck by rememberSaveable { mutableStateOf(false) }
        AppVersion(
            Modifier
                .clickable(onClickLabel = "Show the last check") { showCheck = !showCheck }
                .padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
        )
        if (showCheck && GuardState.lastCheck.isNotEmpty()) {
            Text(
                "Last check: ${GuardState.lastCheck}",
                modifier = Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    }
    }
}

/** One step of the setup with a tick when it is done. */
@Composable
private fun SetupStep(name: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            if (done) Icons.Filled.CheckCircle else Icons.Filled.AddCircle,
            contentDescription = if (done) "Done" else "Still to do",
            tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Text(name, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SetupCard(
    icon: ImageVector,
    title: String,
    body: String,
    button: String,
    onClick: () -> Unit,
    secondButton: String? = null,
    onSecondClick: () -> Unit = {},
) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(icon, title)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onClick, shape = PillShape) { Text(button) }
                if (secondButton != null) TextButton(onClick = onSecondClick) { Text(secondButton) }
            }
        }
    }
}

private fun Context.openAppInfo() {
    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
}

/** The system's list of device admin apps, or the security settings where it is found. */
private fun Context.openDeviceAdminApps() {
    val list = Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.DeviceAdminSettings"))
    if (!open(list) && !open(Intent(Settings.ACTION_SECURITY_SETTINGS))) open(Intent(Settings.ACTION_SETTINGS))
}

private fun Context.open(intent: Intent): Boolean =
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

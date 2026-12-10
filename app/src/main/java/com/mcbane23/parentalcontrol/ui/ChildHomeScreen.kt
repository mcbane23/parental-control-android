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
    AppHeader(title = family.name, subtitle = tr("This phone is managed by your family", "Ovim telefonom upravlja tvoja porodica"))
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
                    Text(tr("Finish setup", "Završi podešavanje"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("A parent should do these steps. All of them are needed for the rules, location and protection to work.", "Ove korake treba da uradi roditelj. Svi su potrebni da bi pravila, lokacija i zaštita radili."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    UsageBar(done / 4f)
                    Text(tr("$done of 4 steps done", "Urađeno $done od 4 koraka"), style = MaterialTheme.typography.labelMedium)
                    // Every step by its name, done or not, so the list does not shrink to
                    // "2.", "4." as steps are finished, and a step can be found by the name
                    // the parent's phone uses for it.
                    SetupStep(tr("Usage access", "Pristup korišćenju"), status.usageAccess)
                    SetupStep(tr("Accessibility", "Pristupačnost"), status.accessibility)
                    SetupStep(tr("Location", "Lokacija"), status.locationAccess)
                    SetupStep(tr("Uninstall protection", "Zaštita od deinstalacije"), status.deviceAdmin)
                    SetupStep(tr("Notifications (optional)", "Obaveštenja (nije obavezno)"), status.notificationAccess)
                    SetupStep(tr("Microphone (optional)", "Mikrofon (nije obavezno)"), status.microphoneAccess)
                }
            }
        }
        if (status != null && !status.usageAccess) {
            SetupCard(
                icon = Icons.Filled.DateRange,
                title = tr("Usage access", "Pristup korišćenju"),
                body = tr("Lets the app count how long each app is used. Find Parental Control in the list and switch it on.", "Omogućava aplikaciji da broji koliko se svaka aplikacija koristi. Pronađi Parental Control na listi i uključi je."),
                button = tr("Open usage access", "Otvori pristup korišćenju"),
                onClick = { context.open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
            )
        }
        if (status != null && !status.accessibility) {
            SetupCard(
                icon = Icons.Filled.Settings,
                title = tr("Accessibility", "Pristupačnost"),
                body = tr(
                    "Lets the app see which app is open, so it can block it. Under Installed apps, choose Parental Control and switch it on.\n\nIf Android says the setting is restricted: open App info below, tap the three dots at the top right, choose \"Allow restricted settings\", then try again.",
                    "Omogućava aplikaciji da vidi koja je aplikacija otvorena, da bi mogla da je blokira. Pod „Instalirane aplikacije“ izaberi Parental Control i uključi je.\n\nAko Android kaže da je podešavanje ograničeno: otvori Informacije o aplikaciji ispod, dodirni tri tačke gore desno, izaberi „Dozvoli ograničena podešavanja“, pa pokušaj ponovo.",
                ),
                button = tr("Open accessibility", "Otvori pristupačnost"),
                onClick = { context.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                secondButton = tr("App info", "Informacije o aplikaciji"),
                onSecondClick = { context.openAppInfo() },
            )
        }

        if (status != null && !status.locationAccess) {
            if (!LocationPermissions.hasForeground(context)) {
                SetupCard(
                    icon = Icons.Filled.LocationOn,
                    title = tr("Location", "Lokacija"),
                    body = tr(
                        "Lets parents see where this phone is. Choose \"While using the app\" and \"Precise\", and allow notifications so the sharing notice can be shown.",
                        "Omogućava roditeljima da vide gde je ovaj telefon. Izaberi „Dok se aplikacija koristi“ i „Precizno“, i dozvoli obaveštenja da bi se prikazalo obaveštenje o deljenju.",
                    ),
                    button = tr("Allow location", "Dozvoli lokaciju"),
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
                    secondButton = tr("App info", "Informacije o aplikaciji"),
                    onSecondClick = { context.openAppInfo() },
                )
            } else {
                SetupCard(
                    icon = Icons.Filled.LocationOn,
                    title = tr("Location, all the time", "Lokacija, sve vreme"),
                    body = tr(
                        "Choose \"Allow all the time\", so location keeps working when the app is closed and after the phone restarts. If nothing opens, use App info, then Permissions, then Location.",
                        "Izaberi „Uvek dozvoli“, da bi lokacija radila i kada je aplikacija zatvorena i posle ponovnog pokretanja telefona. Ako se ništa ne otvori, idi na Informacije o aplikaciji, pa Dozvole, pa Lokacija.",
                    ),
                    button = tr("Allow all the time", "Dozvoli sve vreme"),
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    },
                    secondButton = tr("App info", "Informacije o aplikaciji"),
                    onSecondClick = { context.openAppInfo() },
                )
            }
        }

        if (status != null && status.locationAccess && !status.locationOn) {
            SetupCard(
                icon = Icons.Filled.LocationOn,
                title = tr("Location is switched off", "Lokacija je isključena"),
                body = tr(
                    "Location is switched off in this phone's settings, so its position cannot be shared. The app cannot switch it on by itself: tap the button and confirm. If there is a Location accuracy setting, switch that on too.",
                    "Lokacija je isključena u podešavanjima telefona, pa njegov položaj ne može da se deli. Aplikacija ne može sama da je uključi: dodirni dugme i potvrdi. Ako postoji podešavanje „Preciznost lokacije“, uključi i njega.",
                ),
                button = tr("Switch on location", "Uključi lokaciju"),
                onClick = { askToSwitchLocationOn() },
                secondButton = tr("Location settings", "Podešavanja lokacije"),
                onSecondClick = { context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
            )
        }

        if (status != null && !status.deviceAdmin) {
            SetupCard(
                icon = Icons.Filled.Lock,
                title = tr("Uninstall protection", "Zaštita od deinstalacije"),
                body = tr(
                    "Stops the app from being uninstalled from this phone. Tap Activate on the next screen. If the parent PIN is asked for first, enter it and carry on.\n\nIf nothing opens: tap Device admin apps, choose Parental Control and switch it on. The rules and location work without this step too.",
                    "Sprečava da se aplikacija deinstalira sa ovog telefona. Na sledećem ekranu dodirni Aktiviraj. Ako se prvo traži roditeljski PIN, unesi ga i nastavi.\n\nAko se ništa ne otvori: dodirni Aplikacije administratora uređaja, izaberi Parental Control i uključi je. Pravila i lokacija rade i bez ovog koraka.",
                ),
                button = tr("Switch on protection", "Uključi zaštitu"),
                onClick = {
                    runCatching { askAdmin.launch(AdminReceiver.activationIntent(context)) }
                        .onFailure { context.openDeviceAdminApps() }
                },
                secondButton = tr("Device admin apps", "Aplikacije administratora uređaja"),
                onSecondClick = { context.openDeviceAdminApps() },
            )
        }

        if (status != null && !status.notificationAccess) {
            SetupCard(
                icon = Icons.Filled.Notifications,
                title = tr("Notifications (optional)", "Obaveštenja (nije obavezno)"),
                body = tr(
                    "Lets parents read the notifications that arrive on this phone: the app, the title and the text. Choose Parental Control in the list and allow it. If the parent PIN is asked for first, enter it and carry on.\n\nIf Android says the setting is restricted: open App info below, tap the three dots at the top right, choose \"Allow restricted settings\", then try again. The rules, location and protection work without this step.",
                    "Omogućava roditeljima da čitaju obaveštenja koja stižu na ovaj telefon: aplikaciju, naslov i tekst. Izaberi Parental Control na listi i dozvoli. Ako se prvo traži roditeljski PIN, unesi ga i nastavi.\n\nAko Android kaže da je podešavanje ograničeno: otvori Informacije o aplikaciji ispod, dodirni tri tačke gore desno, izaberi „Dozvoli ograničena podešavanja“, pa pokušaj ponovo. Pravila, lokacija i zaštita rade i bez ovog koraka.",
                ),
                button = tr("Open notification access", "Otvori pristup obaveštenjima"),
                onClick = {
                    if (!context.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) {
                        context.open(Intent(Settings.ACTION_SETTINGS))
                    }
                },
                secondButton = tr("App info", "Informacije o aplikaciji"),
                onSecondClick = { context.openAppInfo() },
            )
        }

        if (status != null && !status.microphoneAccess) {
            SetupCard(
                icon = Icons.Filled.Phone,
                title = tr("Microphone (optional)", "Mikrofon (nije obavezno)"),
                body = tr(
                    "Lets a parent listen live through this phone's microphone. Choose \"While using the app\". Android shows its microphone sign at the top of the screen whenever a parent listens. The rules, location and protection work without this step.",
                    "Omogućava roditelju da uživo sluša preko mikrofona ovog telefona. Izaberi „Dok se aplikacija koristi“. Android prikazuje znak mikrofona na vrhu ekrana kad god roditelj sluša. Pravila, lokacija i zaštita rade i bez ovog koraka.",
                ),
                button = tr("Allow microphone", "Dozvoli mikrofon"),
                onClick = { askMicrophone.launch(Manifest.permission.RECORD_AUDIO) },
                secondButton = tr("App info", "Informacije o aplikaciji"),
                onSecondClick = { context.openAppInfo() },
            )
        }

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CardHeader(Icons.Filled.DateRange, tr("Today", "Danas"))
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
                            Text(tr("${formatDuration(used)} used.", "Iskorišćeno ${formatDurationChild(used)}."), style = MaterialTheme.typography.titleLarge)
                            Text(
                                tr("No daily limit is set.", "Dnevno ograničenje nije podešeno."),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            val left = (limit * 60_000L - used).coerceAtLeast(0L)
                            Text(
                                if (left > 0) tr("${formatDuration(left)} left.", "Preostalo ${formatDurationChild(left)}.") else tr("Time is up for today.", "Vreme za danas je isteklo."),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                tr("${formatDuration(used)} used of ${formatMinutes(limit)}.", "Iskorišćeno ${formatDurationChild(used)} od ${formatMinutesChild(limit)}."),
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
                                if (groupLeft > 0) tr("${formatDuration(groupLeft)} left", "Preostalo ${formatDurationChild(groupLeft)}") else tr("Time is up", "Vreme je isteklo"),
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
                    CardHeader(Icons.Filled.Menu, tr("App rules", "Pravila za aplikacije"))
                    val labels = snapshot?.apps.orEmpty().associate { it.packageName to it.label }
                    limited.forEach { (pkg, rule) ->
                        val name = labels[pkg] ?: pkg
                        val limit = rule.limitMinutes
                        val used = snapshot?.usageMs?.get(pkg) ?: 0L
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                when {
                                    rule.blocked -> StatusChip(tr("Blocked", "Blokirano"), Tone.Attention)
                                    limit != null -> Text(
                                        tr("${formatDuration(used)} of ${formatMinutes(limit)}", "${formatDurationChild(used)} od ${formatMinutesChild(limit)}"),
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
                CardHeader(Icons.Filled.Lock, tr("Protection", "Zaštita"))
                Text(
                    if (rules.requireMobileData) {
                        tr(
                            "Mobile data must stay on. Away from Wi-Fi, apps are locked while mobile data is switched off or flight mode is on.",
                            "Mobilni podaci moraju da ostanu uključeni. Van Wi-Fi mreže aplikacije su zaključane dok su mobilni podaci isključeni ili je uključen režim rada u avionu.",
                        )
                    } else {
                        tr("Mobile data may be switched off.", "Mobilni podaci smeju da se isključe.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    if (rules.pinSet) {
                        tr("Removing or switching off this app needs the parent PIN.", "Za uklanjanje ili isključivanje ove aplikacije potreban je roditeljski PIN.")
                    } else {
                        tr("No parent PIN yet. A parent sets it from their own phone.", "Roditeljski PIN još nije podešen. Roditelj ga podešava sa svog telefona.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    if (status?.microphoneAccess == true) {
                        tr(
                            "Your parents can take a screenshot of this phone and listen through its microphone while they are connected. Android shows its microphone sign while they listen.",
                            "Roditelji mogu da naprave snimak ekrana ovog telefona i da slušaju preko mikrofona dok su povezani. Android prikazuje znak mikrofona dok slušaju.",
                        )
                    } else {
                        tr("Your parents can take a screenshot of this phone while they are connected.", "Roditelji mogu da naprave snimak ekrana ovog telefona dok su povezani.")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (status?.notificationAccess == true) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        tr(
                            "Your parents can read the notifications that arrive on this phone: the app, the title and the text.",
                            "Roditelji mogu da čitaju obaveštenja koja stižu na ovaj telefon: aplikaciju, naslov i tekst.",
                        ),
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
                .clickable(onClickLabel = tr("Show the last check", "Prikaži poslednju proveru")) { showCheck = !showCheck }
                .padding(start = 4.dp, top = 8.dp, bottom = 8.dp),
        )
        if (showCheck && GuardState.lastCheck.isNotEmpty()) {
            Text(
                tr("Last check: ", "Poslednja provera: ") + GuardState.lastCheck,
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
            contentDescription = if (done) tr("Done", "Urađeno") else tr("Still to do", "Još nije urađeno"),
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

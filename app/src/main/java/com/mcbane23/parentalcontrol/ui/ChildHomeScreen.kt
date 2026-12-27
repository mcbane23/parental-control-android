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
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.filled.Face
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.mcbane23.parentalcontrol.child.Alerts
import com.mcbane23.parentalcontrol.data.ExtraTime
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
    val askPhoneState = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { resumes++ }
    val phoneStateGranted = remember(resumes) {
        androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }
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

    // The four steps the rules, location and protection cannot work without, in the order
    // they are done. The location step asks twice: first for the permission, then for
    // "all the time".
    val required: List<SetupStepInfo> = if (status == null) emptyList() else listOf(
        SetupStepInfo(
            done = status.usageAccess,
            icon = Icons.Filled.DateRange,
            title = tr("Usage access", "Pristup korišćenju"),
            body = tr(
                "Lets the app count how long each app is used. In the list, choose Parental Control and switch it on.",
                "Treba da bi aplikacija brojala koliko se svaka aplikacija koristi. Na listi izaberi Parental Control i uključi je.",
            ),
            button = tr("Open usage access", "Otvori pristup korišćenju"),
            onClick = { context.open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) },
        ),
        SetupStepInfo(
            done = status.accessibility,
            icon = Icons.Filled.Settings,
            title = tr("Accessibility", "Pristupačnost"),
            body = tr(
                "Lets the app see which app is open, so it can lock it. Under Installed apps, choose Parental Control and switch it on.",
                "Treba da bi aplikacija videla šta je otvoreno i mogla da ga zaključa. Pod „Instalirane aplikacije“ izaberi Parental Control i uključi je.",
            ),
            button = tr("Open accessibility", "Otvori pristupačnost"),
            onClick = { context.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            help = tr(
                "If Android says the setting is restricted: open App info, tap the three dots at the top right, choose \"Allow restricted settings\", then try again.",
                "Ako Android kaže da je podešavanje ograničeno: otvori Informacije o aplikaciji, dodirni tri tačke gore desno, izaberi „Dozvoli ograničena podešavanja“, pa pokušaj ponovo.",
            ),
            helpButton = tr("App info", "Informacije o aplikaciji"),
            onHelp = { context.openAppInfo() },
        ),
        if (!LocationPermissions.hasForeground(context)) {
            SetupStepInfo(
                done = status.locationAccess,
                icon = Icons.Filled.LocationOn,
                title = tr("Location", "Lokacija"),
                body = tr(
                    "Lets parents see where this phone is. Choose \"While using the app\" and \"Precise\", and allow notifications.",
                    "Treba da bi roditelji videli gde je telefon. Izaberi „Dok se aplikacija koristi“ i „Precizno“, i dozvoli obaveštenja.",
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
                help = tr(
                    "If nothing opens, use App info, then Permissions, then Location.",
                    "Ako se ništa ne otvori, idi na Informacije o aplikaciji, pa Dozvole, pa Lokacija.",
                ),
                helpButton = tr("App info", "Informacije o aplikaciji"),
                onHelp = { context.openAppInfo() },
            )
        } else {
            SetupStepInfo(
                done = status.locationAccess,
                icon = Icons.Filled.LocationOn,
                title = tr("Location, all the time", "Lokacija, sve vreme"),
                body = tr(
                    "Choose \"Allow all the time\", so location keeps working when the app is closed and after a restart.",
                    "Izaberi „Uvek dozvoli“, da bi lokacija radila i kada je aplikacija zatvorena i posle ponovnog pokretanja.",
                ),
                button = tr("Allow all the time", "Dozvoli sve vreme"),
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    }
                },
                help = tr(
                    "If nothing opens, use App info, then Permissions, then Location, and choose \"Allow all the time\".",
                    "Ako se ništa ne otvori, idi na Informacije o aplikaciji, pa Dozvole, pa Lokacija, i izaberi „Uvek dozvoli“.",
                ),
                helpButton = tr("App info", "Informacije o aplikaciji"),
                onHelp = { context.openAppInfo() },
            )
        },
        SetupStepInfo(
            done = status.deviceAdmin,
            icon = Icons.Filled.Lock,
            title = tr("Uninstall protection", "Zaštita od deinstalacije"),
            body = tr(
                "Stops the app from being uninstalled. Tap Activate on the next screen. If the parent PIN is asked for first, enter it.",
                "Sprečava da se aplikacija deinstalira. Na sledećem ekranu dodirni Aktiviraj. Ako se prvo traži roditeljski PIN, unesi ga.",
            ),
            button = tr("Switch on protection", "Uključi zaštitu"),
            onClick = {
                runCatching { askAdmin.launch(AdminReceiver.activationIntent(context)) }
                    .onFailure { context.openDeviceAdminApps() }
            },
            help = tr(
                "If nothing opens: tap Device admin apps, choose Parental Control and switch it on.",
                "Ako se ništa ne otvori: dodirni Aplikacije administratora uređaja, izaberi Parental Control i uključi je.",
            ),
            helpButton = tr("Device admin apps", "Aplikacije administratora uređaja"),
            onHelp = { context.openDeviceAdminApps() },
        ),
    )
    // Optional steps: offered at the bottom of the home screen, folded away.
    // Tablets without a SIM (Wi-Fi only) have no phone calls, so the calls step is left out.
    val hasTelephony = remember {
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)
    }
    val optional: List<SetupStepInfo> = if (status == null) emptyList() else listOfNotNull(
        SetupStepInfo(
            done = status.notificationAccess,
            icon = Icons.Filled.Notifications,
            title = tr("Notifications", "Obaveštenja"),
            body = tr(
                "Lets parents read the notifications that arrive on this phone: the app, the title and the text. Choose Parental Control in the list and allow it. If the parent PIN is asked for first, enter it.",
                "Omogućava roditeljima da čitaju obaveštenja koja stižu na ovaj telefon: aplikaciju, naslov i tekst. Izaberi Parental Control na listi i dozvoli. Ako se prvo traži roditeljski PIN, unesi ga.",
            ),
            button = tr("Open notification access", "Otvori pristup obaveštenjima"),
            onClick = {
                if (!context.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) {
                    context.open(Intent(Settings.ACTION_SETTINGS))
                }
            },
            help = tr(
                "If Android says the setting is restricted: open App info, tap the three dots at the top right, choose \"Allow restricted settings\", then try again.",
                "Ako Android kaže da je podešavanje ograničeno: otvori Informacije o aplikaciji, dodirni tri tačke gore desno, izaberi „Dozvoli ograničena podešavanja“, pa pokušaj ponovo.",
            ),
            helpButton = tr("App info", "Informacije o aplikaciji"),
            onHelp = { context.openAppInfo() },
        ),
        SetupStepInfo(
            done = status.microphoneAccess,
            icon = Icons.Filled.Phone,
            title = tr("Microphone", "Mikrofon"),
            body = tr(
                "Lets a parent listen live through this phone's microphone. Choose \"While using the app\". Android shows its microphone sign whenever a parent listens.",
                "Omogućava roditelju da uživo sluša preko mikrofona ovog telefona. Izaberi „Dok se aplikacija koristi“. Android prikazuje znak mikrofona kad god roditelj sluša.",
            ),
            button = tr("Allow microphone", "Dozvoli mikrofon"),
            onClick = { askMicrophone.launch(Manifest.permission.RECORD_AUDIO) },
            helpButton = tr("App info", "Informacije o aplikaciji"),
            onHelp = { context.openAppInfo() },
        ),
        if (!hasTelephony) null else SetupStepInfo(
            done = phoneStateGranted,
            icon = Icons.Filled.Phone,
            title = tr("Incoming calls", "Dolazni pozivi"),
            body = tr(
                "Lets parents see when this phone is ringing, also on vibrate or silent. Needs notification access too. Choose \"Allow\".",
                "Omogućava roditeljima da vide kada ovaj telefon zvoni, i kada je na vibraciji ili nečujno. Potreban je i pristup obaveštenjima. Izaberi „Dozvoli“.",
            ),
            button = tr("Allow calls", "Dozvoli pozive"),
            onClick = { askPhoneState.launch(Manifest.permission.READ_PHONE_STATE) },
            helpButton = tr("App info", "Informacije o aplikaciji"),
            onHelp = { context.openAppInfo() },
        ),
    )
    val nextStep = required.indexOfFirst { !it.done }

    Column(Modifier.fillMaxSize()) {
    AppHeader(
        title = if (nextStep >= 0) tr("Setup", "Podešavanje") else family.name,
        subtitle = if (nextStep >= 0) {
            tr("Step ${nextStep + 1} of ${required.size}", "Korak ${nextStep + 1} od ${required.size}")
        } else {
            tr("This phone is managed by your family", "Ovim telefonom upravlja tvoja porodica")
        },
    )
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
    if (nextStep >= 0) {
        // One step at a time. Coming back from Settings re-reads the permissions, so a step
        // that was done moves the screen on to the next one by itself.
        SetupWizard(required, nextStep)
    } else {
    Column(
        modifier = Modifier
            .widthIn(max = 600.dp)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (status != null && status.locationAccess && !status.locationOn) {
            SetupCard(
                icon = Icons.Filled.LocationOn,
                title = tr("Location is switched off", "Lokacija je isključena"),
                body = tr(
                    "Location is switched off in this phone's settings, so its position cannot be shared. The app cannot switch it on by itself: tap the button and confirm.",
                    "Lokacija je isključena u podešavanjima telefona, pa njegov položaj ne može da se deli. Aplikacija ne može sama da je uključi: dodirni dugme i potvrdi.",
                ),
                button = tr("Switch on location", "Uključi lokaciju"),
                onClick = { askToSwitchLocationOn() },
                secondButton = tr("Location settings", "Podešavanja lokacije"),
                onSecondClick = { context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
            )
        }

        // Each group of apps has its own time. The big number is for the default group.
        val groupUsed = RuleEngine.groupUsage(
            rules,
            snapshot?.usageMs.orEmpty(),
            snapshot?.apps.orEmpty().map { it.packageName },
        )
        val canAsk = rules.dailyLimitMinutes != null || rules.groups.isNotEmpty() ||
            rules.apps.values.any { it.limitMinutes != null && !it.blocked }
        TimeHero(
            usedMs = groupUsed[null] ?: 0L,
            limitMinutes = rules.dailyLimitMinutes,
            onAsk = if (canAsk) ({ Alerts.askForTime(context, "", null) }) else null,
        )

        if (rules.groups.isNotEmpty()) {
            rules.groups.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { group ->
                        GroupTile(group.name, groupUsed[group.id] ?: 0L, group.limitMinutes, Modifier.weight(1f))
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }

        val limited = rules.apps.filterValues { it.blocked || it.limitMinutes != null }
        if (limited.isNotEmpty()) {
            AppCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardHeader(Icons.Filled.Menu, tr("App rules", "Pravila za aplikacije"))
                    val labels = snapshot?.apps.orEmpty().associate { it.packageName to it.label }
                    limited.entries.sortedBy { (labels[it.key] ?: it.key).lowercase() }.forEach { (pkg, rule) ->
                        val name = labels[pkg] ?: pkg
                        val limit = rule.limitMinutes
                        val used = snapshot?.usageMs?.get(pkg) ?: 0L
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                when {
                                    rule.blocked -> StatusChip(tr("Blocked", "Blokirano"), Tone.Attention)
                                    limit != null -> {
                                        val left = (limit * 60_000L - used).coerceAtLeast(0L)
                                        Text(
                                            if (left > 0) tr("${formatDuration(left)} left", "Ostalo ${formatDurationChild(left)}") else tr("Time is up", "Vreme je isteklo"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (!rule.blocked && limit != null) UsageBar(used / (limit * 60_000f))
                        }
                    }
                }
            }
        }

        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CardHeader(Icons.Filled.Lock, tr("Protection", "Zaštita"), tone = Tone.Good)
                ProtectionLine(
                    Icons.Filled.Phone,
                    if (rules.requireMobileData) {
                        tr("Mobile data must stay on. Away from Wi-Fi, apps lock without it.", "Mobilni podaci moraju da ostanu uključeni. Van Wi-Fi mreže bez njih se aplikacije zaključavaju.")
                    } else {
                        tr("Mobile data may be switched off.", "Mobilni podaci smeju da se isključe.")
                    },
                )
                ProtectionLine(
                    Icons.Filled.Lock,
                    if (rules.pinSet) {
                        tr("The parent PIN guards this app.", "Roditeljski PIN čuva ovu aplikaciju.")
                    } else {
                        tr("No parent PIN yet.", "Roditeljski PIN još nije podešen.")
                    },
                )
                ProtectionLine(
                    Icons.Filled.Face,
                    if (status?.microphoneAccess == true) {
                        tr("Parents can see a screenshot and listen while connected.", "Roditelji mogu da vide snimak ekrana i da slušaju dok su povezani.")
                    } else {
                        tr("Parents can see a screenshot while connected.", "Roditelji mogu da vide snimak ekrana dok su povezani.")
                    },
                )
                if (status?.notificationAccess == true) {
                    ProtectionLine(
                        Icons.Filled.Notifications,
                        tr("Parents can read this phone's notifications.", "Roditelji mogu da čitaju obaveštenja sa ovog telefona."),
                    )
                }
            }
        }

        val missing = optional.filter { !it.done }
        if (missing.isNotEmpty()) {
            var showOptional by rememberSaveable { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    optionalCount(missing.size),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showOptional = !showOptional }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (showOptional) tr("Hide", "Sakrij") else tr("Show", "Prikaži"))
                }
            }
            if (showOptional) {
                missing.forEach { step ->
                    SetupCard(
                        icon = step.icon,
                        title = step.title,
                        body = step.body + (step.help?.let { "\n\n$it" } ?: ""),
                        button = step.button,
                        onClick = step.onClick,
                        secondButton = step.helpButton,
                        onSecondClick = step.onHelp,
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
}

/** One setup step: what it is for, the button that does it, and help for when it does not work. */
private class SetupStepInfo(
    val done: Boolean,
    val icon: ImageVector,
    val title: String,
    val body: String,
    val button: String,
    val onClick: () -> Unit,
    val help: String? = null,
    val helpButton: String? = null,
    val onHelp: () -> Unit = {},
)

/** "2 optional steps" in the child's language; Serbian counts 1, 2–4 and 5+ differently. */
private fun optionalCount(n: Int): String {
    if (!ChildLang.serbian) return if (n == 1) "1 optional step left" else "$n optional steps left"
    return when {
        n % 10 == 1 && n % 100 != 11 -> "$n neobavezan korak"
        n % 10 in 2..4 && n % 100 !in 12..14 -> "$n neobavezna koraka"
        else -> "$n neobaveznih koraka"
    }
}

/**
 * The setup on a newly paired phone, one step per screen: a bar of the steps, what this
 * step is for, one big button, and the longer help behind a link.
 */
@Composable
private fun SetupWizard(steps: List<SetupStepInfo>, current: Int) {
    val step = steps[current]
    var showHelp by rememberSaveable(current) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .widthIn(max = 520.dp)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            steps.forEach {
                Box(
                    Modifier
                        .weight(1f)
                        .height(6.dp)
                        .clip(PillShape)
                        .background(
                            if (it.done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        ),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        IconBubble(step.icon, size = 96.dp)
        Text(step.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(
            step.body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = step.onClick,
            shape = PillShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(step.button, style = MaterialTheme.typography.titleMedium) }
        if (step.help != null || step.helpButton != null) {
            TextButton(onClick = { showHelp = !showHelp }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (showHelp) tr("Hide help", "Sakrij pomoć") else tr("Not working? See what to do", "Ne radi? Pogledaj šta da uradiš"))
            }
            if (showHelp) {
                AppCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (step.help != null) Text(step.help, style = MaterialTheme.typography.bodyMedium)
                        if (step.helpButton != null) {
                            OutlinedButton(onClick = step.onHelp, shape = PillShape) { Text(step.helpButton) }
                        }
                    }
                }
            }
        }
        Text(
            tr(
                "A parent should do these steps. Optional ones come after, on the home screen.",
                "Ove korake treba da uradi roditelj. Neobavezni dolaze posle, na početnom ekranu.",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The first thing the child sees: how much time is left today, large, on the brand colour,
 * with a bar that empties and a button to ask for more.
 *
 * @param onAsk sends the parents a request; false when one went out a few minutes ago
 */
@Composable
private fun TimeHero(usedMs: Long, limitMinutes: Int?, onAsk: (() -> Boolean)?) {
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primary,
        contentColor = onPrimary,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (limitMinutes == null) {
                Text(tr("Used today", "Danas iskorišćeno"), style = MaterialTheme.typography.titleSmall)
                Text(formatDurationChild(usedMs), style = MaterialTheme.typography.displayMedium)
                Text(
                    tr("No daily limit is set.", "Dnevno ograničenje nije podešeno."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = onPrimary.copy(alpha = 0.85f),
                )
            } else {
                val limitMs = limitMinutes * 60_000L
                val left = (limitMs - usedMs).coerceAtLeast(0L)
                Text(
                    if (left > 0) tr("Time left today", "Danas ti je ostalo") else tr("Time is up for today", "Vreme za danas je isteklo"),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (left > 0) formatDurationChild(left) else "0 min",
                    style = MaterialTheme.typography.displayMedium,
                )
                LinearProgressIndicator(
                    progress = { (left / limitMs.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(PillShape),
                    color = onPrimary,
                    trackColor = onPrimary.copy(alpha = 0.28f),
                    strokeCap = StrokeCap.Butt,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Text(
                    tr("${formatDuration(usedMs)} used of ${formatMinutes(limitMinutes)}", "Iskorišćeno ${formatDurationChild(usedMs)} od ${formatMinutesChild(limitMinutes)}"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = onPrimary.copy(alpha = 0.85f),
                )
            }
            if (onAsk != null) {
                // Null until asked; then whether it went out or was asked shortly before.
                var sent by remember { mutableStateOf<Boolean?>(null) }
                when (sent) {
                    null -> Button(
                        onClick = { sent = onAsk() },
                        shape = PillShape,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = onPrimary,
                            contentColor = MaterialTheme.colorScheme.primary,
                        ),
                    ) { Text(tr("Ask for more time", "Zamoli za još vremena")) }
                    else -> Text(
                        if (sent == true) {
                            tr("Your parents got your request.", "Roditelji su dobili tvoju molbu.")
                        } else {
                            tr("You already asked a few minutes ago.", "Molba je već poslata pre nekoliko minuta.")
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
        }
    }
}

/** One group of apps on the child's home: its name and the time left in it. */
@Composable
private fun GroupTile(name: String, usedMs: Long, limitMinutes: Int, modifier: Modifier = Modifier) {
    // A group whose limit was lifted for today gets a limit that cannot run out.
    val unlimited = limitMinutes >= ExtraTime.MAX_DAY_MINUTES
    val left = (limitMinutes * 60_000L - usedMs).coerceAtLeast(0L)
    AppCard(modifier) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when {
                    unlimited -> tr("No limit today", "Danas bez ograničenja")
                    left > 0 -> tr("${formatDuration(left)} left", "Ostalo ${formatDurationChild(left)}")
                    else -> tr("Time is up", "Vreme je isteklo")
                },
                style = MaterialTheme.typography.titleMedium,
            )
            if (!unlimited) UsageBar(usedMs / (limitMinutes * 60_000f))
        }
    }
}

/** One short line of the protection card, with its icon. */
@Composable
private fun ProtectionLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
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

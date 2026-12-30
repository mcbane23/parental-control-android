package com.mcbane23.parentalcontrol.child

import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Rect
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.mcbane23.parentalcontrol.R
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.BlockReason
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.ConnectionState
import com.mcbane23.parentalcontrol.data.DataLock
import com.mcbane23.parentalcontrol.data.DataSwitchGuard
import com.mcbane23.parentalcontrol.data.DeviceRepository
import com.mcbane23.parentalcontrol.data.FamilyRepository
import com.mcbane23.parentalcontrol.data.Role
import com.mcbane23.parentalcontrol.data.RuleEngine
import com.mcbane23.parentalcontrol.data.SettingsGuard
import com.mcbane23.parentalcontrol.live.LiveSignal
import com.mcbane23.parentalcontrol.ui.BlockMessage
import com.mcbane23.parentalcontrol.ui.DEFAULT_GROUP_NAME
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Runs on the child phone for as long as the accessibility permission is granted.
 *
 * It sees which app comes to the front, checks it against the parent's rules and covers
 * it with [BlockOverlay] when it is not allowed. It also reports usage to the family,
 * locks apps while mobile data is switched off away from Wi-Fi, and covers the settings
 * screens that could remove or switch off this app with a PIN pad for the parent PIN.
 * While mobile data is on, it also covers the switches that would turn it off (see
 * [DataSwitchGuard] and [SwitchShields]).
 * On a parent's phone it does nothing.
 */
class GuardAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var familyId: String? = null
    private var childUid: String? = null
    private var devices: DeviceRepository? = null

    /** What listens to the family while this phone belongs to one. */
    private var familyJob: Job? = null

    private var rules = ChildRules()
    private var rulesLoaded = false
    private var rulesAt = 0L
    private var apps: Map<String, String> = emptyMap()
    private var exempt: Set<String> = emptySet()

    /** Packages whose screens say nothing about which app is in use: home screens and the system's own. */
    private var neutral: Set<String> = SYSTEM_UI_PACKAGES
    private var usage: Map<String, Long> = emptyMap()
    private var usageReadAt = 0L
    private var lastReportAt = 0L
    /** The date of the last report, as yyyy-MM-dd. Null until this service has reported once. */
    private var lastReportDay: String? = null
    private var lastEventPackage: String? = null
    private var lastEventClass: String? = null

    /** True while apps are locked because the phone was cut off from mobile data. */
    private var dataLocked = false

    private var otherAppLabels: Set<String> = emptySet()
    private var guardJob: Job? = null
    private var lastPinPromptAt = 0L
    private val pinOverlay = PinOverlay(this, onCancel = ::pinCancelled)
    private var pinPageMisses = 0

    private val shields = SwitchShields(this, onTap = ::shieldTapped)
    private var shieldScanJob: Job? = null
    private var shieldPollJob: Job? = null
    private var connection: ConnectionState? = null
    private var connectionReadAt = 0L

    private val overlay = BlockOverlay(
        this,
        onOk = ::blockAcknowledged,
        onOpenNetwork = ::openNetworkSettings,
        onAskForTime = { Alerts.askForTime(this, it.app, it.group) },
    )

    private val content = ScreenContentWatcher(
        service = this,
        scope = scope,
        skip = { pkg -> pkg in neutral || pkg in exempt || pkg in GUARDED_PACKAGES || pkg == packageName },
        labelOf = { pkg -> apps[pkg] ?: pkg },
        covered = { overlay.showing || pinOverlay.showing },
        active = { familyId != null && screenOn() },
    )
    private var recheckJob: Job? = null
    private var lastHomeAt = 0L

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = connectionChanged()
        override fun onLost(network: Network) = connectionChanged()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = connectionChanged()
    }

    /** Fires when a system-wide setting changes, such as the mobile data or flight mode switch. */
    private val settingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = connectionChanged()
    }

    /**
     * An app was installed, removed or updated. Tell the parents at once, so a new app is in
     * their list right away and can get a limit, and start counting it here straight away.
     * Several broadcasts come for one install, so they are gathered into one report.
     */
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (familyId == null) return
            packageReport?.cancel()
            packageReport = scope.launch {
                delay(PACKAGE_SETTLE_MS)
                runCatching {
                    refreshApps()
                    report()
                }
            }
        }
    }
    private var packageReport: Job? = null

    override fun onServiceConnected() {
        LocationService.start(this)
        runCatching {
            getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkCallback)
        }
        runCatching {
            contentResolver.registerContentObserver(Settings.Global.CONTENT_URI, true, settingsObserver)
        }
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            // System broadcasts only; nothing else can send these.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(packageReceiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(packageReceiver, filter)
            }
        }
        scope.launch {
            while (isActive) {
                runCatching { tick() }
                delay(TICK_MS)
            }
        }
        content.start()
        // A much quicker look at the app in front, in case Android did not announce it.
        scope.launch {
            while (isActive) {
                delay(WATCH_MS)
                if (familyId == null || !screenOn()) continue
                runCatching {
                    refreshUsage(maxAgeMs = EVENT_USAGE_MAX_AGE_MS)
                    checkFront()
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val changed = event.packageName?.toString()
        // The quick settings or a settings screen changed, or another window came up.
        if (familyId != null && (shields.showing || (changed != null && watchesSwitches(changed)) ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
        ) {
            requestSwitchScan()
        }
        // The content filter hears about every change on screen; the rest only about new windows.
        if (changed != null && familyId != null) runCatching { content.onChange(changed) }
        // The phone app's screen names whoever is calling, for the notifications sent to parents.
        if (changed != null && familyId != null && changed in CallScreen.dialerPackages(this)) {
            runCatching { noteCallScreen(changed) }
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = changed ?: return
        lastEventPackage = pkg
        lastEventClass = event.className?.toString()
        // While the PIN pad is up, another app coming to the front means the screen it covered is gone.
        if (pkg in GUARDED_PACKAGES || (pinOverlay.showing && pkg != packageName && pkg !in SYSTEM_UI_PACKAGES)) {
            watchSettings()
        }
        // Decide at once from the usage already known, so a blocked app is covered before it
        // can be used. Then look again with fresh numbers, at whatever is in front by then.
        runCatching { enforce(pkg) }
        scope.launch {
            runCatching {
                refreshUsage(maxAgeMs = EVENT_USAGE_MAX_AGE_MS)
                checkFront()
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        // The service was switched off in Settings: from here on nothing is enforced.
        if (familyId != null) Alerts.log(this, AlertType.GUARD_OFF)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback) }
        runCatching { contentResolver.unregisterContentObserver(settingsObserver) }
        runCatching { unregisterReceiver(packageReceiver) }
        overlay.hide()
        pinOverlay.hide()
        shields.clear()
        content.stop()
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun tick() {
        if (familyId == null) connect()
        if (familyId == null) return
        updateDataLock()
        if (!screenOn()) {
            // Nothing changes while the screen is off, except the date: after midnight, tell
            // the parents once that the new day has started with nothing used. That the phone
            // is still there is said by Heartbeat, which also works while the phone sleeps.
            if (lastReportDay != null && lastReportDay != UsageTracker.today()) report()
            return
        }
        refreshUsage(maxAgeMs = 0)
        // The PIN unlock can run out while a protected settings screen is still open.
        guardSettings()
        // Limits can run out while an app stays open, so check the app in front on every tick.
        checkFront()
        if (System.currentTimeMillis() - lastReportAt >= REPORT_MS) report()
    }

    /** The whole screen as it is now, as a normal bitmap. Android 11 and newer. */
    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun screenshot(): Bitmap = suspendCancellableCoroutine { cont ->
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val copy = runCatching {
                        val hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                        val software = hardware?.copy(Bitmap.Config.ARGB_8888, false)
                        hardware?.recycle()
                        software
                    }.getOrNull()
                    buffer.close()
                    if (copy != null) cont.resume(copy) else cont.resumeWithException(ScreenshotFailed(-1))
                }

                override fun onFailure(errorCode: Int) {
                    cont.resumeWithException(ScreenshotFailed(errorCode))
                }
            },
        )
    }

    private fun screenOn(): Boolean = getSystemService(PowerManager::class.java).isInteractive

    /** Finds out which family this phone belongs to and starts listening for rule changes. */
    private suspend fun connect() {
        if (FirebaseApp.getApps(this).isEmpty()) return
        val auth = FirebaseAuth.getInstance()
        val db = FirebaseFirestore.getInstance()
        val profile = FamilyRepository(auth, db).loadProfile() ?: return
        if (profile.role != Role.CHILD) return
        val repo = DeviceRepository(db)
        devices = repo
        childUid = profile.uid
        familyId = profile.familyId
        Alerts.remember(this, profile.familyId, profile.uid)
        Heartbeat.schedule(this)
        refreshApps()
        familyJob?.cancel()
        familyJob = scope.launch {
            // A parent asking for a screenshot or to listen in.
            LiveResponder(
                context = this@GuardAccessibilityService,
                scope = this,
                signal = LiveSignal(db),
                familyId = profile.familyId,
                childUid = profile.uid,
                capture = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) screenshot() else throw ScreenshotFailed(-2)
                },
            ).start()
            launch {
                // A listener that fails is closed for good, and the rules would silently stay as
                // they were at that moment. Keep the last known rules and listen again.
                while (isActive) {
                    runCatching {
                        repo.rules(profile.familyId, profile.uid).collect {
                            rules = it
                            rulesLoaded = true
                            rulesAt = System.currentTimeMillis()
                            GuardState.pinSalt = it.pinSalt
                            GuardState.pinHash = it.pinHash
                            GuardState.pinLength = it.pinLength
                            runCatching { updateDataLock() }
                            runCatching { checkFront() }
                        }
                    }.onFailure { if (it is CancellationException) throw it }
                    delay(RULES_RETRY_MS)
                }
            }
            launch {
                // What the content filter looks for. Like the rules: listen again after a failure.
                while (isActive) {
                    runCatching {
                        repo.contentSettings(profile.familyId, profile.uid).collect {
                            ContentGuard.update(this@GuardAccessibilityService, it)
                        }
                    }.onFailure { if (it is CancellationException) throw it }
                    delay(RULES_RETRY_MS)
                }
            }
            launch {
                // The family was deleted: the server says so, or the app's own screen noticed
                // first and has already signed this phone out.
                val families = FamilyRepository(auth, db)
                var removed = false
                while (isActive && !removed) {
                    removed = auth.currentUser == null || runCatching {
                        families.removedFromFamily(profile.uid).first()
                        true
                    }.getOrElse {
                        if (it is CancellationException) throw it
                        false
                    }
                    if (!removed) delay(RULES_RETRY_MS)
                }
                // Not from inside familyJob, which release() cancels.
                scope.launch { release(families) }
            }
        }
    }

    /**
     * The family this phone belonged to no longer exists, so nobody can change its rules or
     * type its PIN any more. Lets the phone go: no limits, no locked settings, no uninstall
     * protection, no location sharing, and no sign-in left behind.
     */
    private suspend fun release(families: FamilyRepository) {
        familyJob?.cancel()
        familyJob = null
        familyId = null
        childUid = null
        devices = null
        rules = ChildRules()
        rulesLoaded = false
        rulesAt = 0L
        dataLocked = false
        GuardState.pinSalt = null
        GuardState.pinHash = null
        GuardState.pinLength = null
        overlay.hide()
        pinOverlay.hide()
        shields.clear()
        // Before the protection goes, or switching it off would be recorded as an alert.
        Alerts.forget(this)
        NotificationStore.forget(this)
        ContentGuard.forget(this)
        runCatching {
            getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(AdminReceiver.component(this))
        }
        runCatching { stopService(Intent(this, LocationService::class.java)) }
        families.dropChildSignIn()
    }

    private suspend fun refreshApps() = withContext(Dispatchers.Default) {
        val context = this@GuardAccessibilityService
        val launchable = UsageTracker.launchableApps(context)
        apps = launchable
        exempt = UsageTracker.exemptPackages(context)
        neutral = UsageTracker.homePackages(context) + SYSTEM_UI_PACKAGES + packageName
        otherAppLabels = launchable
            .filterKeys { it != packageName && it !in GUARDED_PACKAGES }
            .values.toSet()
    }

    private suspend fun refreshUsage(maxAgeMs: Long) {
        val now = System.currentTimeMillis()
        if (now - usageReadAt < maxAgeMs) return
        usage = withContext(Dispatchers.Default) { UsageTracker.usageToday(this@GuardAccessibilityService) }
        usageReadAt = now
    }

    // ---- Blocking apps ----

    /** Why [pkg] may not be used right now, or null if it may. */
    private fun blockReason(pkg: String): BlockReason? {
        if (pkg !in apps || pkg in exempt) return null
        if (dataLocked) return BlockReason.MOBILE_DATA_OFF
        return RuleEngine.check(pkg, dayRules(), usage, apps.keys - exempt)
    }

    /** The rules as they apply today, with any extra time a parent gave for today only. */
    private fun dayRules(): ChildRules = RuleEngine.forDay(rules, UsageTracker.today())

    /** Covers [pkg] with the block screen if it is not allowed, and takes the screen away if it is. */
    private fun enforce(pkg: String) {
        if (familyId == null) return
        // The home screen coming up after a block, or our own screens, must not clear the message.
        if (pkg in neutral) return
        // Dialogs, keyboards and other pieces of the system are not apps the child opened.
        if (pkg !in apps && pkg !in exempt) {
            noteCheck(pkg, "not in the app list, so no limit applies")
            return
        }
        val reason = blockReason(pkg)
        if (reason == null) {
            noteCheck(pkg, if (pkg in exempt) "always usable (system or phone app)" else "allowed")
            overlay.hide()
            return
        }
        noteCheck(pkg, "locked, ${reason.name}")
        // Cover the app first and only then send it away: the message is there at once, and
        // the app cannot be used even if Android is slow or unwilling to close it.
        val label = apps[pkg] ?: pkg
        val groupName = groupNameFor(pkg, reason)
        val limit = limitFor(pkg, reason)
        val covered = overlay.show(reason, BlockMessage.of(reason, label, groupName, limit))
        pressHome()
        if (!covered) startActivity(BlockedActivity.intent(this, label, reason, groupName, limit))
        recheckSoon(AFTER_BLOCK_DELAYS_MS)
    }

    /**
     * Keeps the latest decision and the numbers behind it for the child screen, so that a
     * limit that does not seem to work can be told apart from one this phone never received.
     */
    private fun noteCheck(pkg: String, outcome: String) {
        val rules = dayRules()
        val counted = apps.keys - exempt
        val usedMs = RuleEngine.groupUsage(rules, usage, counted)[RuleEngine.groupOf(pkg, rules)] ?: 0L
        GuardState.lastCheck = GuardCheck.describe(
            app = apps[pkg] ?: pkg,
            outcome = outcome,
            group = RuleEngine.groupOf(pkg, rules),
            groupUsedMs = usedMs,
            rules = rules,
            rulesAt = rulesAt,
            countedApps = counted.size,
        )
    }

    /** The group named on the block screen: the one whose shared time ran out. */
    private fun groupNameFor(pkg: String, reason: BlockReason): String? = when (reason) {
        BlockReason.GROUP_LIMIT -> rules.groups.firstOrNull { it.id == RuleEngine.groupOf(pkg, rules) }?.name
        // With no other groups there is just "screen time", and nothing to tell apart.
        BlockReason.DAILY_LIMIT -> DEFAULT_GROUP_NAME.takeIf { rules.groups.isNotEmpty() }
        else -> null
    }

    private fun limitFor(pkg: String, reason: BlockReason): Int? = limitFor(pkg, reason, dayRules())

    private fun limitFor(pkg: String, reason: BlockReason, rules: ChildRules): Int? = when (reason) {
        BlockReason.APP_LIMIT -> rules.apps[pkg]?.limitMinutes
        BlockReason.GROUP_LIMIT -> rules.groups.firstOrNull { it.id == RuleEngine.groupOf(pkg, rules) }?.limitMinutes
        BlockReason.DAILY_LIMIT -> rules.dailyLimitMinutes
        else -> null
    }

    private fun pressHome() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHomeAt < HOME_GAP_MS) return
        lastHomeAt = now
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    /** The apps on screen right now, the one in use first. Split screen shows more than one. */
    private fun frontApps(): List<String> {
        val appWindows = runCatching { windows }.getOrDefault(emptyList())
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .sortedByDescending { it.isActive || it.isFocused }
        val found = appWindows.mapNotNull { it.root?.packageName?.toString() }.distinct()
        if (found.isNotEmpty()) return found
        return listOfNotNull(rootInActiveWindow?.packageName?.toString() ?: lastEventPackage)
    }

    /**
     * Checks what is really on screen, whatever Android has or has not announced. This is
     * what catches an app that came back after being sent away, or that slipped in while
     * several screens changed at once.
     */
    private fun checkFront() {
        val front = frontApps()
        enforce(front.firstOrNull { blockReason(it) != null } ?: front.firstOrNull() ?: return)
    }

    private fun recheckSoon(delaysMs: List<Long>) {
        recheckJob?.cancel()
        recheckJob = scope.launch {
            for (wait in delaysMs) {
                delay(wait)
                runCatching { checkFront() }
            }
        }
    }

    /** OK on the block screen: go to the home screen, and make sure the app really went away. */
    private fun blockAcknowledged() {
        lastHomeAt = 0L
        pressHome()
        recheckSoon(AFTER_OK_DELAYS_MS)
    }

    private fun openNetworkSettings() {
        runCatching { startActivity(BlockedActivity.networkSettingsIntent(this)) }
    }

    // ---- Mobile data lock ----

    private fun connectionChanged() {
        connectionReadAt = 0L
        // Called from system threads. Wait a moment so the new state has settled.
        scope.launch {
            delay(SETTLE_MS)
            runCatching { updateDataLock() }
        }
    }

    private fun shouldLockNow(): Boolean =
        rulesLoaded && DataLock.shouldLock(rules.requireMobileData, Connectivity.read(this))

    private suspend fun updateDataLock() {
        if (familyId == null) return
        var locked = shouldLockNow()
        if (locked && !dataLocked) {
            // Moving between two Wi-Fi networks looks like being cut off for a moment.
            delay(CONFIRM_MS)
            locked = shouldLockNow()
        }
        if (locked == dataLocked) return
        dataLocked = locked
        Alerts.log(this, if (locked) AlertType.DATA_OFF else AlertType.DATA_ON)
        // Connected again: the lock screen has nothing left to say.
        if (!locked && overlay.reason == BlockReason.MOBILE_DATA_OFF) overlay.hide()
        if (locked && screenOn()) {
            startActivity(BlockedActivity.intent(this, "", BlockReason.MOBILE_DATA_OFF))
        }
    }

    // ---- Protected settings screens ----

    /** A settings screen fills in over a few moments, so look at it more than once. */
    private fun watchSettings() {
        guardJob?.cancel()
        guardJob = scope.launch {
            for (wait in GUARD_CHECK_DELAYS_MS) {
                delay(wait)
                if (runCatching { guardSettings() }.getOrDefault(false)) break
            }
        }
    }

    /**
     * Covers a screen about this app with the PIN pad, and takes the pad away again once
     * that screen is gone. Returns true if such a screen is open and locked.
     */
    private fun guardSettings(): Boolean {
        if (familyId == null || !GuardState.armed || GuardState.isUnlocked()) {
            pinOverlay.hide()
            return false
        }
        // One of our own screens is in front, such as the PIN screen used when the pad cannot be drawn.
        if (!pinOverlay.showing && rootInActiveWindow?.packageName?.toString() == packageName) return false
        if (protectedPageOpen()) {
            pinPageMisses = 0
            askForPin(AlertType.SETTINGS_BLOCKED)
            return true
        }
        val switches = if (dataSwitchesGuarded()) scanSwitches() else SwitchScan.NONE
        if (switches.page) {
            pinPageMisses = 0
            askForPin(AlertType.DATA_SWITCH_BLOCKED)
            return true
        }
        // The pad was asked for from a shielded button, which is still there underneath.
        if (pinOverlay.showing && switches.shields.isNotEmpty()) {
            pinPageMisses = 0
            return false
        }
        // A screen can read as empty for a moment while it changes, so one look is not enough.
        if (pinOverlay.showing && ++pinPageMisses >= PIN_PAGE_MISSES) pinOverlay.hide()
        return false
    }

    private fun protectedPageOpen(): Boolean {
        val ownLabel = getString(R.string.app_name)
        val roots = runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList())
            .ifEmpty { listOfNotNull(rootInActiveWindow) }
        for (root in roots) {
            val pkg = root.packageName?.toString() ?: continue
            if (pkg !in GUARDED_PACKAGES) continue
            // The "Allow Parental Control to ...?" question during setup is not a way out.
            if (pkg in PERMISSION_PACKAGES && lastEventClass?.contains("GrantPermissions") == true) continue
            if (SettingsGuard.isProtectedPage(visibleTexts(root), ownLabel, otherAppLabels)) return true
        }
        return false
    }

    private fun noteCallScreen(pkg: String) {
        val roots = runCatching { windows.mapNotNull { it.root } }.getOrDefault(emptyList())
            .ifEmpty { listOfNotNull(rootInActiveWindow) }
        val root = roots.firstOrNull { it.packageName?.toString() == pkg } ?: return
        CallScreen.update(visibleTexts(root))
    }

    private fun visibleTexts(root: AccessibilityNodeInfo): List<String> {
        val texts = ArrayList<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var seen = 0
        while (queue.isNotEmpty() && seen < MAX_NODES) {
            val node = queue.removeFirst()
            seen++
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let(texts::add)
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(texts::add)
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let(queue::add)
            }
        }
        return texts
    }

    /**
     * Asks for the parent PIN right on top of the protected screen. With the right PIN the
     * pad goes away and the screen underneath is there to use, exactly where it was opened.
     */
    private fun askForPin(alert: AlertType) {
        if (pinOverlay.showing) return
        Alerts.log(this, alert, minGapMs = SETTINGS_ALERT_GAP_MS)
        pinPageMisses = 0
        if (pinOverlay.show()) return
        // Android refused the window: fall back to the PIN screen of the app.
        val now = SystemClock.elapsedRealtime()
        if (now - lastPinPromptAt < PIN_PROMPT_GAP_MS) return
        lastPinPromptAt = now
        // Leave the screen first, so nothing on it can be tapped while the PIN screen opens.
        performGlobalAction(GLOBAL_ACTION_BACK)
        startActivity(PinActivity.intent(this))
    }

    // ---- Mobile data and flight mode switches ----

    private data class SwitchScan(val shields: List<Rect>, val page: Boolean) {
        companion object {
            val NONE = SwitchScan(emptyList(), false)
        }
    }

    /** Apps whose screens can hold the mobile data or flight mode switches. */
    private fun watchesSwitches(pkg: String): Boolean =
        pkg in SYSTEM_UI_PACKAGES || DataSwitchGuard.isNetworkSettingsPackage(pkg)

    /**
     * Whether those switches are guarded right now: a parent PIN exists and has not just
     * been typed, the parent wants mobile data kept on, and it is on. Once it is off the
     * switches are free, so the child can turn it back on.
     */
    private fun dataSwitchesGuarded(): Boolean {
        if (familyId == null || !rulesLoaded || !GuardState.armed || GuardState.isUnlocked() || !screenOn()) return false
        val now = SystemClock.elapsedRealtime()
        val state = connection.takeIf { now - connectionReadAt < CONNECTION_MAX_AGE_MS }
            ?: Connectivity.read(this).also {
                connection = it
                connectionReadAt = now
            }
        return DataSwitchGuard.shouldGuard(rules.requireMobileData, state)
    }

    /** Looks again soon; the quick settings send many changes while they are pulled down. */
    private fun requestSwitchScan() {
        if (shieldScanJob?.isActive == true) return
        shieldScanJob = scope.launch {
            delay(SHIELD_SCAN_DELAY_MS)
            runCatching { updateShields() }
        }
    }

    private fun updateShields() {
        val scan = if (dataSwitchesGuarded()) scanSwitches() else SwitchScan.NONE
        shields.update(scan.shields)
        if (scan.page) askForPin(AlertType.DATA_SWITCH_BLOCKED)
        if (shields.showing && shieldPollJob?.isActive != true) {
            // Android does not always say when the shade closes: keep looking while shields are up.
            shieldPollJob = scope.launch {
                while (isActive && shields.showing) {
                    delay(SHIELD_POLL_MS)
                    runCatching { updateShields() }
                }
            }
        }
    }

    /** Finds the switches on screen, and whether a whole page of mobile network settings is open. */
    private fun scanSwitches(): SwitchScan {
        val screen = Rect()
        val found = ArrayList<Rect>()
        var page = false
        val windowList = runCatching { windows }.getOrDefault(emptyList())
        for (window in windowList) {
            val root = window.root ?: continue
            val pkg = root.packageName?.toString() ?: continue
            if (pkg == packageName || !watchesSwitches(pkg)) continue
            val inSystemUi = pkg in SYSTEM_UI_PACKAGES
            window.getBoundsInScreen(screen)
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var seen = 0
            while (queue.isNotEmpty() && seen < MAX_NODES) {
                val node = queue.removeFirst()
                seen++
                if (node.isVisibleToUser) {
                    val texts = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                    if (!inSystemUi && texts.any(DataSwitchGuard::isPageMarker)) page = true
                    val hit = texts.any { if (inSystemUi) DataSwitchGuard.isTile(it) else DataSwitchGuard.isRow(it) }
                    if (hit) shieldFor(node, screen, fullWidth = !inSystemUi)?.let(found::add)
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
            }
        }
        return SwitchScan(found.distinct(), page)
    }

    /**
     * The area to cover for a label: the button it belongs to. A Settings row is covered
     * across the whole window, since its switch can sit apart from the label.
     */
    private fun shieldFor(node: AccessibilityNodeInfo, window: Rect, fullWidth: Boolean): Rect? {
        val own = Rect().also(node::getBoundsInScreen)
        val maxHeight = resources.displayMetrics.heightPixels * MAX_SHIELD_SHARE
        var target: AccessibilityNodeInfo? = node
        var steps = 0
        while (target != null && !target.isClickable && !target.isCheckable && steps < MAX_ANCESTORS) {
            target = target.parent
            steps++
        }
        val rect = Rect()
        if (target != null && (target.isClickable || target.isCheckable)) target.getBoundsInScreen(rect) else rect.set(own)
        if (rect.height() > maxHeight) rect.set(own)
        if (fullWidth) {
            rect.left = window.left
            rect.right = window.right
        }
        if (!rect.intersect(window) || rect.width() <= 0 || rect.height() <= 0) return null
        return rect
    }

    /** A shielded button was tapped: only the parent PIN lets it through. */
    private fun shieldTapped() {
        if (!dataSwitchesGuarded()) {
            shields.clear()
            return
        }
        askForPin(AlertType.DATA_SWITCH_BLOCKED)
    }

    /** Cancel on the PIN pad: the protected screen must not stay open underneath. */
    private fun pinCancelled() {
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private suspend fun report() {
        val family = familyId ?: return
        val uid = childUid ?: return
        refreshApps()
        val snapshot = withContext(Dispatchers.Default) { UsageTracker.snapshot(this@GuardAccessibilityService) }
        devices?.report(family, uid, snapshot.status, snapshot.apps)
        lastReportAt = System.currentTimeMillis()
        val today = snapshot.status.day
        if (lastReportDay != today) {
            // The first report of a day, or since this service started: the day before is over.
            lastReportDay = today
            runCatching {
                val ended = withContext(Dispatchers.Default) { UsageTracker.yesterday(this@GuardAccessibilityService) }
                // No time at all can also mean Android no longer has that day; keep what is stored.
                if (ended.totalMs > 0) devices?.closeDay(family, uid, ended, today)
            }
        }
        // The icons of apps the parents have not got yet, so their phone can show them.
        devices?.let { repo ->
            runCatching {
                AppIconReport.sendMissing(this@GuardAccessibilityService, repo, family, uid, snapshot.apps.map { it.packageName })
            }
        }
    }

    private companion object {
        const val TICK_MS = 30_000L
        const val REPORT_MS = 120_000L
        const val PACKAGE_SETTLE_MS = 3_000L
        const val RULES_RETRY_MS = 10_000L
        const val EVENT_USAGE_MAX_AGE_MS = 15_000L

        const val WATCH_MS = 2_000L
        const val HOME_GAP_MS = 400L
        /** After a block: is the app really gone? Opening it again and again can outrun one check. */
        val AFTER_BLOCK_DELAYS_MS = listOf(300L, 500L, 800L, 1_500L)
        /** After OK the app needs a moment to leave; looking too early would only show the message again. */
        val AFTER_OK_DELAYS_MS = listOf(800L, 1_000L, 1_500L)

        val SYSTEM_UI_PACKAGES = setOf("android", "com.android.systemui")

        const val SETTLE_MS = 500L
        const val CONFIRM_MS = 4_000L

        val GUARD_CHECK_DELAYS_MS = listOf(0L, 150L, 250L, 500L, 800L)
        const val MAX_NODES = 600
        const val PIN_PROMPT_GAP_MS = 1_500L
        const val PIN_PAGE_MISSES = 2
        const val SETTINGS_ALERT_GAP_MS = 10 * 60_000L

        const val SHIELD_SCAN_DELAY_MS = 60L
        const val SHIELD_POLL_MS = 300L
        const val CONNECTION_MAX_AGE_MS = 1_000L
        const val MAX_ANCESTORS = 5
        /** A "button" taller than this share of the screen is a whole list, not one row or tile. */
        const val MAX_SHIELD_SHARE = 0.3f

        val PERMISSION_PACKAGES = setOf(
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
        )

        /** System apps whose screens can uninstall, stop or switch off this app. */
        val GUARDED_PACKAGES = PERMISSION_PACKAGES + setOf(
            "com.android.settings",
            // Samsung keeps its accessibility settings and device care in separate apps.
            "com.samsung.accessibility",
            "com.samsung.android.lool",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
        )
    }
}

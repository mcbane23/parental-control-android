package com.mcbane23.parentalcontrol

import android.app.Activity
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AppGroup
import com.mcbane23.parentalcontrol.data.AppRule
import com.mcbane23.parentalcontrol.data.ExtraTime
import com.mcbane23.parentalcontrol.data.AppUsage
import com.mcbane23.parentalcontrol.data.ChildLocation
import com.mcbane23.parentalcontrol.data.ChildNotification
import com.mcbane23.parentalcontrol.data.ChildRules
import com.mcbane23.parentalcontrol.data.ContentSettings
import com.mcbane23.parentalcontrol.data.ChildSummary
import com.mcbane23.parentalcontrol.data.DayUsage
import com.mcbane23.parentalcontrol.data.Demo
import com.mcbane23.parentalcontrol.data.DemoChild
import com.mcbane23.parentalcontrol.data.DeviceRepository
import com.mcbane23.parentalcontrol.data.DeviceStatus
import com.mcbane23.parentalcontrol.data.Family
import com.mcbane23.parentalcontrol.data.FamilyRepository
import com.mcbane23.parentalcontrol.data.GoogleSignIn
import com.mcbane23.parentalcontrol.data.Member
import com.mcbane23.parentalcontrol.data.Members
import com.mcbane23.parentalcontrol.data.NotificationSettings
import com.mcbane23.parentalcontrol.data.PairingCode
import com.mcbane23.parentalcontrol.data.PairingCodes
import com.mcbane23.parentalcontrol.data.PushRepository
import com.mcbane23.parentalcontrol.data.PushSettings
import com.mcbane23.parentalcontrol.data.Role
import com.mcbane23.parentalcontrol.data.UsageReport
import com.mcbane23.parentalcontrol.data.UserProfile
import com.mcbane23.parentalcontrol.data.WeekLimit
import com.mcbane23.parentalcontrol.data.Zone
import com.mcbane23.parentalcontrol.data.Zones
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.UUID

sealed interface Screen {
    data object Loading : Screen
    /** google-services.json has not been added to the build yet. */
    data object FirebaseMissing : Screen
    data object Welcome : Screen
    /** Signed in with Google but not in a family yet. */
    data object ParentSetup : Screen
    data object ChildPairing : Screen
    /** The children of the family, each with a line about its phone. */
    data class ParentHome(val family: Family, val myUid: String) : Screen
    /** What a parent sets once: notifications on this phone, the other parents, signing out. */
    data class ParentSettings(val family: Family, val myUid: String) : Screen
    /** A parent looking at one child phone, on one of its tabs. */
    data class ChildDetail(
        val family: Family,
        val myUid: String,
        val child: Member,
        val tab: ChildTab = ChildTab.OVERVIEW,
        /** Counts the notifications that led here, so each one starts with a fresh screen. */
        val visit: Int = 0,
        /** Opens the extra time for today at once, as asked from the home screen or by the child. */
        val askExtra: Boolean = false,
    ) : Screen
    /**
     * A parent looking at, or drawing, the zones of one child phone on a map.
     *
     * @param start the id of the zone to open for editing, empty for a new zone, null for the list
     */
    data class ChildZones(val family: Family, val myUid: String, val child: Member, val start: String? = null) : Screen
    data class ChildHome(val family: Family, val myUid: String) : Screen
}

/**
 * The parts of a child's screen. Four are tabs at the bottom: OVERVIEW ("Today"), APPS, LOCATION
 * and NOTIFICATIONS ("Activity"). DEVICE is what is set once and opens from the gear at the top.
 */
enum class ChildTab { OVERVIEW, APPS, NOTIFICATIONS, LOCATION, DEVICE }

data class UiState(
    val screen: Screen = Screen.Loading,
    val busy: Boolean = false,
    val error: String? = null,
    /** Showing the made-up family from [Demo]. Nothing is read from or written to Firebase. */
    val demo: Boolean = false,
    val members: List<Member> = emptyList(),
    /** On a parent's phone: the code that invites another parent, while it is shown. */
    val pairingCode: PairingCode? = null,
    /** On a parent's phone: the screen for scanning or typing a child phone's code is open. */
    val addingChild: Boolean = false,
    /** On a phone waiting to be paired as a child's: the code it shows, once it has one. */
    val childCode: PairingCode? = null,
    /** Getting that code failed, and the screen offers to try again. */
    val childCodeFailed: Boolean = false,
    /** On a parent's phone: what each child phone last reported, by the child's uid. */
    val summaries: Map<String, ChildSummary> = emptyMap(),
    /** On a parent's phone: the push notifications chosen for this phone. */
    val push: PushSettings = PushSettings(),
    /** On a parent's phone: the child being looked at. On a child's phone: this phone. */
    val childStatus: DeviceStatus? = null,
    /**
     * On a parent's phone: the child's report has been read at least once, so a missing
     * [childStatus] really means the phone has not reported yet and is not just loading.
     */
    val childLoaded: Boolean = false,
    /** The app list as last reported, and the day it belongs to. See [UsageHistory.appsOn]. */
    val childUsage: UsageReport = UsageReport(),
    /** The icons of the child's apps, by package name, as its phone sent them. */
    val childIcons: Map<String, android.graphics.Bitmap> = emptyMap(),
    /** Usage per day, oldest first. */
    val childHistory: List<DayUsage> = emptyList(),
    val childRules: ChildRules = ChildRules(),
    val childLocation: ChildLocation? = null,
    val childAlerts: List<Alert> = emptyList(),
    val childZones: List<Zone> = emptyList(),
    /** What arrived on the child phone, newest first, and the apps switched off for it. */
    val childNotifications: List<ChildNotification> = emptyList(),
    val childNotificationSettings: NotificationSettings = NotificationSettings(),
    /** What the content filter on the child phone looks for. */
    val childContentSettings: ContentSettings = ContentSettings(),
)

class AppViewModel(
    private val repo: FamilyRepository?,
    private val devices: DeviceRepository?,
    private val push: PushRepository?,
) : ViewModel() {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var membersJob: Job? = null
    private var childJob: Job? = null
    private var summariesJob: Job? = null
    private var removalJob: Job? = null
    private var pairingJob: Job? = null
    private var summaryUids: Set<String> = emptySet()

    /** The made-up children while the demo runs, including the changes made to them so far. */
    private var demoChildren: List<DemoChild> = emptyList()

    /** The child and tab a tapped notification asked for, until the family is loaded. */
    /** A child's uid, the tab, and whether to offer extra time, from a tapped notification. */
    private var pendingOpen: Triple<String, ChildTab, Boolean>? = null

    init {
        if (repo == null) {
            _state.value = UiState(screen = Screen.FirebaseMissing)
        } else {
            launchAction { routeForCurrentUser() }
        }
    }

    val suggestedName: String get() = repo?.accountName.orEmpty()

    fun signInAsParent(activity: Activity) = launchAction {
        val repo = requireRepo()
        try {
            repo.signInWithGoogle(GoogleSignIn.requestCredential(activity))
        } catch (e: GetCredentialCancellationException) {
            return@launchAction // The person closed the account picker.
        }
        routeForCurrentUser()
    }

    /**
     * On a child's phone: shows a code for a parent to scan or type, replaces it with a new
     * one before it expires, and moves on to the child screens as soon as a parent has
     * added this phone to their family.
     */
    fun startChildPairing() {
        pairingJob?.cancel()
        _state.update { it.copy(screen = Screen.ChildPairing, error = null, childCode = null, childCodeFailed = false) }
        pairingJob = viewModelScope.launch {
            try {
                val repo = requireRepo()
                repo.signInChildDevice()
                val uid = checkNotNull(repo.currentUid) { "Not signed in" }
                coroutineScope {
                    val codes = launch {
                        while (true) {
                            val code = repo.createPairingRequest()
                            _state.update { it.copy(childCode = code) }
                            // A minute early, so the code on screen never is one that just ran out.
                            delay((PairingCodes.VALID_MINUTES - 1) * 60_000)
                        }
                    }
                    repo.joinedFamily(uid).first()
                    codes.cancel()
                }
                val profile = checkNotNull(repo.loadProfile()) { "This phone was paired, but its family could not be loaded." }
                _state.update { it.copy(childCode = null) }
                showHome(profile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = if (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    "This phone could not get a pairing code: the app's Firestore rules are older than this version. See docs/firebase-setup.md."
                } else {
                    e.message ?: "Something went wrong."
                }
                _state.update { it.copy(childCode = null, childCodeFailed = true, error = message) }
            }
        }
    }

    /** Back from the pairing screen: the code is taken back and the phone forgets its sign-in. */
    fun cancelChildPairing() {
        pairingJob?.cancel()
        pairingJob = null
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val repo = requireRepo()
            runCatching { withTimeoutOrNull(SIGN_OUT_WAIT_MS) { repo.deletePairingRequests() } }
            runCatching { withTimeoutOrNull(SIGN_OUT_WAIT_MS) { repo.dropChildSignIn() } }
            repo.signOut()
            _state.value = UiState(screen = Screen.Welcome)
        }
    }

    /** For things the screens find out themselves, such as a QR code that is not ours. */
    fun showMessage(message: String) {
        _state.update { it.copy(error = message) }
    }

    /**
     * Opens the parent screens with a made-up family, so they can be explored without a
     * paired child phone. Works signed in or not, and leaves the real account untouched.
     */
    fun startDemo() {
        stopWatchingMembers()
        stopWatchingChild()
        demoChildren = Demo.children(System.currentTimeMillis(), LocalDate.now().toString())
        _state.value = UiState(
            screen = Screen.ParentHome(Demo.family, Demo.PARENT_UID),
            demo = true,
            members = demoChildren.map { it.member } + Demo.parents,
            summaries = Demo.summaries(demoChildren),
            push = Demo.push,
        )
    }

    /** Leaves the demo and goes back to wherever this phone really is: signed in or not. */
    fun exitDemo() {
        if (!_state.value.demo) return
        demoChildren = emptyList()
        if (repo == null) {
            _state.value = UiState(screen = Screen.FirebaseMissing)
            return
        }
        _state.value = UiState(screen = Screen.Loading)
        launchAction { routeForCurrentUser() }
    }

    fun backToWelcome() {
        if (_state.value.demo) return exitDemo()
        stopWatchingMembers()
        stopWatchingChild()
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            // While still signed in: this phone stops getting the family's notifications.
            // Not worth waiting long for, an unused token is dropped by the server anyway.
            runCatching { withTimeoutOrNull(SIGN_OUT_WAIT_MS) { push?.forget() } }
            requireRepo().signOut()
            _state.value = UiState(screen = Screen.Welcome)
        }
    }

    /**
     * Deletes the signed-in parent's account. The main parent's family goes with it, for
     * everyone; another parent only leaves the family. Asks for the Google account again
     * first: Firebase insists on a fresh sign-in, and a phone left unlocked on this screen
     * should not be enough to delete a family.
     */
    fun deleteAccount(activity: Activity) = launchAction {
        if (_state.value.demo) return@launchAction
        val repo = requireRepo()
        val parent = parentOnScreen()
        if (parent == null && _state.value.screen != Screen.ParentSetup) return@launchAction

        val credential = try {
            GoogleSignIn.requestCredential(activity)
        } catch (e: GetCredentialCancellationException) {
            return@launchAction
        }
        try {
            repo.confirmSignIn(credential)
        } catch (e: FirebaseAuthException) {
            error("Choose the Google account you are signed in with in this app.")
        }

        if (parent != null) {
            val (family, myUid) = parent
            stopWatchingMembers()
            stopWatchingChild()
            try {
                if (family.ownerUid == myUid) repo.deleteFamily(family.id) else repo.leaveFamily(family.id)
            } catch (e: Exception) {
                watchMembers(family.id)
                if (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    error("Nothing was deleted: the app's Firestore rules are older than this version. See docs/firebase-setup.md.")
                }
                throw e
            }
            // Its entry on the server is already gone; this stops the watch on this phone.
            runCatching { withTimeoutOrNull(SIGN_OUT_WAIT_MS) { push?.forget() } }
        }

        val signInDeleted = runCatching { repo.deleteSignIn() }.isSuccess
        repo.signOut()
        _state.value = UiState(
            screen = Screen.Welcome,
            error = if (signInDeleted) {
                "Your account and its data were deleted."
            } else {
                "Your data was deleted, but not the sign-in itself. Sign in and delete the account once more."
            },
        )
    }

    /** Switches this phone's push notifications. The screen asks Android for permission first. */
    fun setPushSettings(settings: PushSettings) = launchAction {
        if (_state.value.demo) {
            _state.update { it.copy(push = settings) }
            return@launchAction
        }
        // Also from a child's screen, where the switch for the child's notifications is.
        val (family, myUid) = parentOnScreen()
            ?: (_state.value.screen as? Screen.ChildDetail)?.let { it.family to it.myUid }
            ?: return@launchAction
        checkNotNull(push) { "Firebase is not set up." }.save(family.id, myUid, settings)
        _state.update { it.copy(push = settings) }
    }

    fun openSettings() {
        val home = _state.value.screen as? Screen.ParentHome ?: return
        _state.update { it.copy(screen = Screen.ParentSettings(home.family, home.myUid)) }
    }

    fun closeSettings() {
        val settings = _state.value.screen as? Screen.ParentSettings ?: return
        _state.update { it.copy(screen = Screen.ParentHome(settings.family, settings.myUid), pairingCode = null, addingChild = false) }
    }

    fun selectChildTab(tab: ChildTab) {
        val detail = _state.value.screen as? Screen.ChildDetail ?: return
        _state.update { it.copy(screen = detail.copy(tab = tab)) }
    }

    fun openChild(child: Member, askExtra: Boolean = false) {
        val home = _state.value.screen as? Screen.ParentHome ?: return
        _state.update { it.copy(screen = Screen.ChildDetail(home.family, home.myUid, child, askExtra = askExtra)) }
        if (_state.value.demo) {
            demoChildren.firstOrNull { it.member.uid == child.uid }?.let(::showDemoChild)
            return
        }
        watchChild(home.family.id, child.uid, withReports = true)
    }

    /** The extra time asked for on opening a child has been shown; it is not shown again. */
    fun extraAsked() {
        val detail = _state.value.screen as? Screen.ChildDetail ?: return
        if (detail.askExtra) _state.update { it.copy(screen = detail.copy(askExtra = false)) }
    }

    /**
     * A notification about a child was tapped: opens that child's screen on [tab], from
     * wherever the app is. Right after the app starts the family is not loaded yet, so the
     * wish is kept and followed as soon as it is.
     */
    fun openFromNotification(childUid: String, tab: ChildTab, askExtra: Boolean = false) {
        pendingOpen = Triple(childUid, tab, askExtra)
        // The notification is about the real family, so the made-up one gives way.
        if (_state.value.demo) exitDemo() else openPending()
    }

    private fun openPending() {
        val (childUid, tab, askExtra) = pendingOpen ?: return
        val state = _state.value
        val screen = state.screen
        val (family, myUid) = when (screen) {
            Screen.Loading -> return
            is Screen.ParentHome -> screen.family to screen.myUid
            is Screen.ParentSettings -> screen.family to screen.myUid
            is Screen.ChildDetail -> screen.family to screen.myUid
            is Screen.ChildZones -> screen.family to screen.myUid
            // Signed out, or a child's phone: nothing to open.
            else -> { pendingOpen = null; return }
        }
        if (state.demo) { pendingOpen = null; return }
        // A family always has its parent, so an empty list means it is still loading.
        if (state.members.isEmpty()) return
        pendingOpen = null
        val child = state.members.firstOrNull { it.uid == childUid && it.role == Role.CHILD } ?: return
        if (screen is Screen.ChildDetail && screen.child.uid == childUid) {
            _state.update { it.copy(screen = screen.copy(child = child, tab = tab, visit = screen.visit + 1, askExtra = askExtra)) }
            return
        }
        stopWatchingChild()
        _state.update {
            it.copy(
                screen = Screen.ChildDetail(family, myUid, child, tab, visit = 1, askExtra = askExtra),
                pairingCode = null,
                addingChild = false,
            )
        }
        watchChild(family.id, childUid, withReports = true)
    }

    /** From one child's screen straight to another child's, on the same tab. */
    fun switchChild(child: Member) {
        val detail = _state.value.screen as? Screen.ChildDetail ?: return
        if (detail.child.uid == child.uid) return
        stopWatchingChild()
        _state.update { it.copy(screen = detail.copy(child = child)) }
        if (_state.value.demo) {
            demoChildren.firstOrNull { it.member.uid == child.uid }?.let(::showDemoChild)
            return
        }
        watchChild(detail.family.id, child.uid, withReports = true)
    }

    fun closeChild() {
        val detail = _state.value.screen as? Screen.ChildDetail ?: return
        // The child's data stays until the next child is opened: the screen is still fading
        // out, and emptied it would flash "No data yet" and other empty messages.
        stopWatchingChild(clear = false)
        _state.update { it.copy(screen = Screen.ParentHome(detail.family, detail.myUid)) }
    }

    /** Opens the zones map: on [start] for one zone, on a new zone when it is empty, or on the list. */
    fun openZones(start: String? = null) {
        val detail = _state.value.screen as? Screen.ChildDetail ?: return
        _state.update { it.copy(screen = Screen.ChildZones(detail.family, detail.myUid, detail.child, start)) }
    }

    fun closeZones() {
        val zones = _state.value.screen as? Screen.ChildZones ?: return
        _state.update { it.copy(screen = Screen.ChildDetail(zones.family, zones.myUid, zones.child, ChildTab.LOCATION)) }
    }

    /**
     * Adds a zone, or changes the one with the same id. A shared zone is written on every
     * child phone of the family; one that stopped being shared stays only on this phone.
     */
    fun saveZone(zone: Zone) = launchAction {
        val (family, child) = childOnScreen() ?: return@launchAction
        val saved = if (zone.id.isEmpty()) zone.copy(id = UUID.randomUUID().toString()) else zone
        val all = allZones(family, child.uid)
        val updated = Zones.upsert(all[child.uid].orEmpty(), saved)
        check(updated.size <= Zones.MAX_ZONES) { "A phone can have up to ${Zones.MAX_ZONES} zones." }
        val spread = Zones.spread(all, child.uid, saved)
        writeZones(family, spread.changes)
        if (spread.full.isNotEmpty()) {
            val names = spread.full.map { uid -> childName(uid) }
            _state.update {
                it.copy(error = "\"${saved.name}\" was not added on ${names.joinToString(" and ")}: a phone can have up to ${Zones.MAX_ZONES} zones.")
            }
        }
    }

    /** Deletes a zone; a shared one goes from every child phone. */
    fun deleteZone(zoneId: String) = launchAction {
        val (family, child) = childOnScreen() ?: return@launchAction
        writeZones(family, Zones.removal(allZones(family, child.uid), child.uid, zoneId))
    }

    /** The zones of every child phone of the family, as they are now, by uid. */
    private suspend fun allZones(family: Family, onUid: String): Map<String, List<Zone>> {
        if (_state.value.demo) return demoChildren.associate { it.member.uid to it.zones }
        val devices = requireDevices()
        val uids = (listOf(onUid) + _state.value.members.filter { it.role == Role.CHILD }.map { it.uid }).distinct()
        return uids.associateWith { uid ->
            if (uid == onUid) _state.value.childZones else devices.zones(family.id, uid).first()
        }
    }

    private suspend fun writeZones(family: Family, changes: Map<String, List<Zone>>) {
        if (_state.value.demo) {
            demoChildren = demoChildren.map { c -> changes[c.member.uid]?.let { c.copy(zones = it) } ?: c }
            childOnScreen()?.let { (_, child) -> demoChildren.firstOrNull { it.member.uid == child.uid }?.let(::showDemoChild) }
            _state.update { it.copy(summaries = Demo.summaries(demoChildren)) }
            return
        }
        val devices = requireDevices()
        for ((uid, zones) in changes) devices.setZones(family.id, uid, zones)
    }

    private fun childName(uid: String): String =
        _state.value.members.firstOrNull { it.uid == uid }?.name?.ifBlank { null } ?: "another phone"

    /** Sets the default group's limit, the same every day or by day of the week; null removes it. */
    fun setDailyLimit(limit: WeekLimit?) = launchAction {
        if (updateDemoChild { it.copy(rules = Demo.withDailyLimit(it.rules, limit)) }) return@launchAction
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        requireDevices().setDailyLimit(detail.family.id, detail.child.uid, limit)
    }

    /** Sets everything the app dialog edits: the block, the app's group and its own limit. */
    fun setAppRule(packageName: String, blocked: Boolean, group: String?, limit: WeekLimit?) = launchAction {
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        val own = limit?.takeIf { it.minutes != null }
        val rule = AppRule(blocked = blocked, limitMinutes = own?.minutes, group = group, limitByDay = own?.byDay.orEmpty())
        if (updateDemoChild { it.copy(rules = Demo.withAppRule(it.rules, packageName, rule)) }) return@launchAction
        requireDevices().setAppRule(detail.family.id, detail.child.uid, packageName, rule)
    }

    /**
     * Gives extra time for [day] only, or takes it away with null minutes. [key] as
     * [ExtraTime.groupKey] or [ExtraTime.appKey]; [ExtraTime.UNLIMITED] lifts the limit that day.
     */
    fun setExtraTime(day: String, key: String, minutes: Int?) = launchAction {
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        if (updateDemoChild { it.copy(rules = it.rules.copy(extraToday = ExtraTime.with(it.rules.extraToday, day, key, minutes))) }) {
            return@launchAction
        }
        val extra = ExtraTime.with(_state.value.childRules.extraToday, day, key, minutes)
        requireDevices().setExtraTime(detail.family.id, detail.child.uid, extra)
    }

    /** Moves several apps to other groups at once, as package name to new group. */
    fun setAppGroups(groups: Map<String, String?>) = launchAction {
        if (groups.isEmpty()) return@launchAction
        if (updateDemoChild { it.copy(rules = Demo.withAppGroups(it.rules, groups)) }) return@launchAction
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        requireDevices().setAppGroups(detail.family.id, detail.child.uid, groups)
    }

    fun saveGroup(group: AppGroup) = launchAction {
        if (updateDemoChild { it.copy(rules = Demo.withGroup(it.rules, group)) }) return@launchAction
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        requireDevices().saveGroup(detail.family.id, detail.child.uid, group)
    }

    /** Removes a group. Its apps go back to the default group. */
    fun deleteGroup(groupId: String) = launchAction {
        if (updateDemoChild { it.copy(rules = Demo.withoutGroup(it.rules, groupId)) }) return@launchAction
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        val members = _state.value.childRules.apps.filterValues { it.group == groupId }.keys
        requireDevices().deleteGroup(detail.family.id, detail.child.uid, groupId, members)
    }

    /** Switches the notifications of one app on the child phone off, or on again. */
    fun setNotificationsMuted(packageName: String, muted: Boolean) = launchAction {
        if (updateDemoChild { it.copy(mutedNotifications = Demo.withMuted(it.mutedNotifications, packageName, muted)) }) {
            return@launchAction
        }
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        requireDevices().setNotificationsMuted(detail.family.id, detail.child.uid, packageName, muted)
    }

    /** Saves the content filter's switches and word list for the child phone on screen. */
    fun setContentSettings(settings: ContentSettings) = launchAction {
        if (updateDemoChild { it.copy(content = settings) }) return@launchAction
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        requireDevices().setContentSettings(detail.family.id, detail.child.uid, settings)
    }

    fun setRequireMobileData(required: Boolean) = launchAction {
        if (updateDemoChild { it.copy(rules = it.rules.copy(requireMobileData = required)) }) return@launchAction
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        requireDevices().setRequireMobileData(detail.family.id, detail.child.uid, required)
    }

    /** Sets the PIN a parent types on the child phone, or removes it with null. */
    fun setParentPin(pin: String?) = launchAction {
        if (updateDemoChild { it.copy(rules = Demo.withPin(it.rules, set = pin != null)) }) return@launchAction
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        val devices = requireDevices()
        // Hashing the PIN takes a moment; keep it off the main thread.
        withContext(Dispatchers.Default) { devices.setPin(detail.family.id, detail.child.uid, pin) }
    }

    fun refreshLocation() = launchAction {
        val now = System.currentTimeMillis()
        if (updateDemoChild { it.copy(location = Demo.refreshed(it.location, now)) }) return@launchAction
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        requireDevices().requestLocation(detail.family.id, detail.child.uid)
    }

    /** Called by the child screen with what it just read from Android. */
    fun reportOwnDevice(status: DeviceStatus, apps: List<AppUsage>) {
        val home = _state.value.screen as? Screen.ChildHome ?: return
        _state.update { it.copy(childStatus = status) }
        runCatching { requireDevices().report(home.family.id, home.myUid, status, apps) }
    }

    fun createFamily(familyName: String, parentName: String) = launchAction {
        val profile = requireRepo().createFamily(familyName.trim(), parentName.trim())
        showHome(profile)
    }

    fun joinAsParent(code: String, parentName: String) = launchAction {
        val profile = requireRepo().joinWithCode(code, parentName.trim(), Role.PARENT)
        showHome(profile)
    }

    /** Opens the screen where a parent scans or types the code a child's phone shows. */
    fun startAddChild() {
        if (parentOnScreen() == null) return
        _state.update { it.copy(addingChild = true) }
    }

    fun closeAddChild() {
        _state.update { it.copy(addingChild = false) }
    }

    /** Adds the child phone that is showing [code] to the family, under [childName]. */
    fun addChildPhone(code: String, childName: String) = launchAction {
        val (family, _) = parentOnScreen() ?: return@launchAction
        val name = childName.trim()
        if (_state.value.demo) {
            _state.update { it.copy(addingChild = false, error = "This is the demo, so no phone was paired.") }
            return@launchAction
        }
        val uid = requireRepo().pairChildDevice(family.id, code, name)
        // The zones shared with every child phone go on this one too. The pairing already
        // worked, so a failure here only leaves them to be added by hand.
        runCatching {
            val devices = requireDevices()
            val others = _state.value.members.filter { it.role == Role.CHILD && it.uid != uid }
            val shared = Zones.sharedOf(others.map { devices.zones(family.id, it.uid).first() })
            if (shared.isNotEmpty()) devices.setZones(family.id, uid, shared)
        }
        _state.update { it.copy(addingChild = false, error = "$name's phone is paired. Finish the setup on that phone.") }
    }

    /** Makes the code that invites another parent to the family. */
    fun createPairingCode(role: Role) = launchAction {
        val (family, _) = parentOnScreen() ?: return@launchAction
        if (_state.value.demo) {
            // A sample code that was never stored anywhere, so it cannot be used to join.
            val expires = System.currentTimeMillis() + PairingCodes.VALID_MINUTES * 60_000
            _state.update { it.copy(pairingCode = PairingCode(PairingCodes.generate(), role, expires)) }
            return@launchAction
        }
        val code = requireRepo().createPairingCode(family, role)
        _state.update { it.copy(pairingCode = code) }
    }

    fun dismissPairingCode() {
        _state.update { it.copy(pairingCode = null) }
    }

    fun setFullControl(member: Member, fullControl: Boolean) = launchAction {
        val (family, _) = parentOnScreen() ?: return@launchAction
        if (_state.value.demo) {
            _state.update { state ->
                state.copy(members = state.members.map { if (it.uid == member.uid) it.copy(fullControl = fullControl) else it })
            }
            return@launchAction
        }
        requireRepo().setFullControl(family.id, member.uid, fullControl)
    }

    /** Gives the child phone on screen another name, everywhere it is shown. */
    /** The blurred picture that came with a content image alert of the child on screen, if still kept. */
    suspend fun flaggedPicture(alert: Alert): ByteArray? {
        val id = alert.image ?: return null
        if (_state.value.demo) return null
        val (family, child) = childOnScreen() ?: return null
        return requireDevices().flaggedPicture(family.id, child.uid, id, alert.timeMillis)
    }

    fun renameChild(name: String) = launchAction {
        val detail = _state.value.screen as? Screen.ChildDetail ?: return@launchAction
        val clean = Members.cleanName(name)
        if (clean.isEmpty() || clean == detail.child.name) return@launchAction
        val uid = detail.child.uid
        if (_state.value.demo) {
            demoChildren = demoChildren.map { if (it.member.uid == uid) it.copy(member = it.member.copy(name = clean)) else it }
            _state.update { state ->
                state.copy(members = state.members.map { if (it.uid == uid) it.copy(name = clean) else it })
            }
        } else {
            requireRepo().renameMember(detail.family.id, uid, clean)
        }
        // The screen keeps its own copy of the child, so the new name goes there too.
        _state.update { state ->
            val screen = state.screen
            if (screen is Screen.ChildDetail && screen.child.uid == uid) {
                state.copy(screen = screen.copy(child = screen.child.copy(name = clean)))
            } else {
                state
            }
        }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    private suspend fun routeForCurrentUser() {
        val repo = requireRepo()
        if (repo.currentUid == null) {
            _state.update { it.copy(screen = Screen.Welcome) }
            return
        }
        val profile = repo.loadProfile()
        when {
            profile != null -> showHome(profile)
            repo.isAnonymous -> startChildPairing()
            else -> _state.update { it.copy(screen = Screen.ParentSetup) }
        }
    }

    private suspend fun showHome(profile: UserProfile) {
        val repo = requireRepo()
        val family = repo.loadFamily(profile.familyId)
            ?: error("This account's family no longer exists.")
        when (profile.role) {
            Role.PARENT -> {
                val pushSettings = push?.settings(profile.uid) ?: PushSettings()
                _state.update { it.copy(screen = Screen.ParentHome(family, profile.uid), push = pushSettings) }
                watchMembers(family.id)
                if (pushSettings.enabled) {
                    // Makes sure the watch for alerts runs again, for example after the app was stopped.
                    viewModelScope.launch { runCatching { push?.save(family.id, profile.uid, pushSettings) } }
                }
            }
            Role.CHILD -> {
                _state.update { it.copy(screen = Screen.ChildHome(family, profile.uid)) }
                watchChild(family.id, profile.uid, withReports = false)
                watchRemoval(profile.uid)
            }
        }
    }

    private fun watchMembers(familyId: String) {
        stopWatchingMembers()
        membersJob = viewModelScope.launch {
            requireRepo().members(familyId)
                .catch { e -> _state.update { it.copy(error = e.message) } }
                .collect { members ->
                    _state.update { it.copy(members = members) }
                    openPending()
                    watchSummaries(familyId, members.filter { it.role == Role.CHILD }.map { it.uid }.toSet())
                }
        }
    }

    private fun stopWatchingMembers() {
        membersJob?.cancel()
        membersJob = null
        summariesJob?.cancel()
        summariesJob = null
        summaryUids = emptySet()
    }

    /**
     * Follows what every child phone reports, for the cards and alerts on the home screen.
     * Started again only when a child joins or leaves the family.
     */
    private fun watchSummaries(familyId: String, uids: Set<String>) {
        if (uids == summaryUids && summariesJob != null) return
        summariesJob?.cancel()
        summaryUids = uids
        val devices = devices ?: return
        _state.update { state -> state.copy(summaries = state.summaries.filterKeys { it in uids }) }
        summariesJob = viewModelScope.launch {
            for (uid in uids) {
                launch {
                    combine(
                        combine(devices.status(familyId, uid), devices.location(familyId, uid)) { status, location -> status to location },
                        devices.zones(familyId, uid),
                        devices.alerts(familyId, uid),
                        devices.usage(familyId, uid),
                        devices.rules(familyId, uid),
                    ) { (status, location), zones, alerts, usage, rules ->
                        ChildSummary(status, location, zones, alerts, usage, rules)
                    }
                        // Without it the home screen only shows less; the child's own screen reports errors.
                        .catch { }
                        .collect { summary -> _state.update { it.copy(summaries = it.summaries + (uid to summary)) } }
                }
            }
        }
    }

    /** Follows one child phone's rules and, for parents, what that phone reports. */
    private fun watchChild(familyId: String, childUid: String, withReports: Boolean) {
        stopWatchingChild()
        val devices = requireDevices()
        childJob = viewModelScope.launch {
            launch {
                devices.rules(familyId, childUid)
                    .catch { e -> _state.update { it.copy(error = e.message) } }
                    .collect { rules -> _state.update { it.copy(childRules = rules) } }
            }
            if (withReports) {
                launch {
                    devices.status(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { status -> _state.update { it.copy(childStatus = status, childLoaded = true) } }
                }
                launch {
                    devices.location(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { location -> _state.update { it.copy(childLocation = location) } }
                }
                launch {
                    devices.alerts(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { alerts -> _state.update { it.copy(childAlerts = alerts) } }
                }
                launch {
                    devices.zones(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { zones -> _state.update { it.copy(childZones = zones) } }
                }
                launch {
                    devices.notifications(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { list -> _state.update { it.copy(childNotifications = list) } }
                }
                launch {
                    devices.notificationSettings(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { settings -> _state.update { it.copy(childNotificationSettings = settings) } }
                }
                launch {
                    devices.contentSettings(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { settings -> _state.update { it.copy(childContentSettings = settings) } }
                }
                launch {
                    devices.usage(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { usage -> _state.update { it.copy(childUsage = usage) } }
                }
                launch {
                    // Older child phones send no icons; letters stand in for them.
                    devices.icons(familyId, childUid)
                        .catch { }
                        .collect { icons -> _state.update { it.copy(childIcons = icons) } }
                }
                launch {
                    devices.history(familyId, childUid)
                        .catch { e -> _state.update { it.copy(error = e.message) } }
                        .collect { history -> _state.update { it.copy(childHistory = history) } }
                }
            }
        }
    }

    /**
     * On a child phone: goes back to the first screen once the family has been deleted. The
     * accessibility service lifts the limits and the protection, see its release().
     */
    private fun watchRemoval(uid: String) {
        removalJob?.cancel()
        removalJob = viewModelScope.launch {
            val repo = requireRepo()
            runCatching { repo.removedFromFamily(uid).first() }.onFailure { return@launch }
            stopWatchingChild()
            runCatching { repo.dropChildSignIn() }
            _state.value = UiState(
                screen = Screen.Welcome,
                error = "This phone's family was deleted, so it is no longer supervised.",
            )
        }
    }

    private fun stopWatchingChild(clear: Boolean = true) {
        removalJob?.cancel()
        removalJob = null
        childJob?.cancel()
        childJob = null
        if (!clear) return
        _state.update { it.copy(childStatus = null, childLoaded = false, childUsage = UsageReport(), childIcons = emptyMap(), childHistory = emptyList(), childRules = ChildRules(), childLocation = null, childAlerts = emptyList(), childZones = emptyList(), childNotifications = emptyList(), childNotificationSettings = NotificationSettings(), childContentSettings = ContentSettings()) }
    }

    /**
     * In the demo, applies [change] to the child on screen and keeps it for the rest of the
     * demo. Returns false outside the demo, where the caller goes on to Firebase.
     */
    private fun updateDemoChild(change: (DemoChild) -> DemoChild): Boolean {
        if (!_state.value.demo) return false
        val (_, child) = childOnScreen() ?: return true
        demoChildren = demoChildren.map { if (it.member.uid == child.uid) change(it) else it }
        demoChildren.firstOrNull { it.member.uid == child.uid }?.let(::showDemoChild)
        _state.update { it.copy(summaries = Demo.summaries(demoChildren)) }
        return true
    }

    /** The family and own uid of a parent on the home screen or in the settings. */
    private fun parentOnScreen(): Pair<Family, String>? = when (val screen = _state.value.screen) {
        is Screen.ParentHome -> screen.family to screen.myUid
        is Screen.ParentSettings -> screen.family to screen.myUid
        else -> null
    }

    /** The child a parent is looking at, on the detail screen or on its zones. */
    private fun childOnScreen(): Pair<Family, Member>? = when (val screen = _state.value.screen) {
        is Screen.ChildDetail -> screen.family to screen.child
        is Screen.ChildZones -> screen.family to screen.child
        else -> null
    }

    private fun showDemoChild(child: DemoChild) {
        _state.update {
            it.copy(
                childStatus = child.status,
                childLoaded = true,
                childUsage = UsageReport(child.status.day, child.apps),
                childHistory = child.history,
                childRules = child.rules,
                childLocation = child.location,
                childAlerts = child.alerts,
                childZones = child.zones,
                childNotifications = child.notifications,
                childNotificationSettings = NotificationSettings(child.mutedNotifications),
                childContentSettings = child.content,
            )
        }
    }

    private companion object {
        const val SIGN_OUT_WAIT_MS = 3_000L
    }

    private fun requireDevices(): DeviceRepository = checkNotNull(devices) { "Firebase is not set up." }

    private fun requireRepo(): FamilyRepository = checkNotNull(repo) { "Firebase is not set up." }

    /** Runs [block] with the busy flag set, and turns any failure into an on-screen message. */
    private fun launchAction(block: suspend () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true, error = null) }
            try {
                block()
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: "Something went wrong.") }
                if (_state.value.screen == Screen.Loading) {
                    _state.update { it.copy(screen = Screen.Welcome) }
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }
}

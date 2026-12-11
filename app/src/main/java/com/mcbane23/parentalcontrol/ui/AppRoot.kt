package com.mcbane23.parentalcontrol.ui

import android.app.Activity
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcbane23.parentalcontrol.AppViewModel
import com.mcbane23.parentalcontrol.Screen
import com.mcbane23.parentalcontrol.data.Role
import com.mcbane23.parentalcontrol.data.RuleEngine
import com.mcbane23.parentalcontrol.data.UsageHistory

/** How soon the second back has to follow the first one to close the app. A short toast stays about this long. */
private const val EXIT_BACK_WINDOW_MS = 2_000L

@Composable
fun AppRoot(viewModel: AppViewModel, activity: Activity) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val icons = remember(state.childIcons) { state.childIcons.mapValues { it.value.asImageBitmap() } }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            viewModel.clearError()
        }
    }

    // On the screens with nothing behind them, the first back only says how to leave and the
    // second one closes the app. Screens further in have their own handlers, which are set up
    // later and so are asked first.
    val root = when (state.screen) {
        is Screen.ParentHome -> !state.addingChild
        is Screen.ChildHome, Screen.Welcome, Screen.ParentSetup, Screen.Loading, Screen.FirebaseMissing -> true
        else -> false
    }
    var lastBackMillis by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = root) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastBackMillis < EXIT_BACK_WINDOW_MS) {
            activity.finish()
        } else {
            lastBackMillis = now
            Toast.makeText(activity, "Press back again to exit", Toast.LENGTH_SHORT).show()
        }
    }

    AppTheme {
        // Every screen draws its own ground behind the status bar, so the icons there only
        // depend on the theme.
        val dark = isAppInDarkTheme()
        val today = rememberToday()
        val view = LocalView.current
        SideEffect {
            WindowCompat.getInsetsController(activity.window, view).isAppearanceLightStatusBars = !dark
        }
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = { if (state.demo) DemoBar(onExit = viewModel::exitDemo) },
            // Each screen handles the top edge itself: a header fills it, other screens pad it.
            contentWindowInsets = WindowInsets.systemBars.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                // Screens fade into each other. The key is the kind of screen, so fresh data
                // on the same screen does not replay the fade.
                AnimatedContent(
                    targetState = state.screen,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    contentKey = { it::class },
                    label = "screen",
                ) { screen ->
                when (screen) {
                    Screen.Loading -> Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    Screen.FirebaseMissing -> FirebaseMissingScreen()
                    Screen.Welcome -> WelcomeScreen(
                        busy = state.busy,
                        onParent = { viewModel.signInAsParent(activity) },
                        onChild = viewModel::startChildPairing,
                        onDemo = viewModel::startDemo,
                    )
                    Screen.ParentSetup -> ParentSetupScreen(
                        busy = state.busy,
                        suggestedName = viewModel.suggestedName,
                        onCreateFamily = viewModel::createFamily,
                        onJoinFamily = viewModel::joinAsParent,
                        onDemo = viewModel::startDemo,
                        onDeleteAccount = { viewModel.deleteAccount(activity) },
                        onBack = viewModel::backToWelcome,
                    )
                    Screen.ChildPairing -> ChildPairingScreen(
                        code = state.childCode,
                        failed = state.childCodeFailed,
                        busy = state.busy,
                        onRetry = viewModel::startChildPairing,
                        onBack = viewModel::cancelChildPairing,
                    )
                    is Screen.ParentHome -> {
                        if (state.addingChild) {
                            AddChildScreen(
                                busy = state.busy,
                                onPair = viewModel::addChildPhone,
                                onMessage = viewModel::showMessage,
                                onDone = viewModel::closeAddChild,
                            )
                        } else {
                            ParentHomeScreen(
                                family = screen.family,
                                myUid = screen.myUid,
                                members = state.members,
                                summaries = state.summaries.mapValues { (_, summary) ->
                                    summary.copy(
                                        status = summary.status?.let { UsageHistory.statusOn(it, today) },
                                        usage = summary.usage.copy(apps = UsageHistory.appsOn(summary.usage, today)),
                                        rules = summary.rules?.let { RuleEngine.forDay(it, today) },
                                    )
                                },
                                busy = state.busy,
                                demo = state.demo,
                                onDemo = viewModel::startDemo,
                                onAddChild = viewModel::startAddChild,
                                onOpenChild = { viewModel.openChild(it) },
                                onExtraTime = { viewModel.openChild(it, askExtra = true) },
                                onOpenSettings = viewModel::openSettings,
                            )
                        }
                    }
                    is Screen.ParentSettings -> {
                        val code = state.pairingCode
                        if (code != null) {
                            PairingCodeScreen(code, demo = state.demo, onDone = viewModel::dismissPairingCode)
                        } else {
                            ParentSettingsScreen(
                                family = screen.family,
                                myUid = screen.myUid,
                                members = state.members,
                                busy = state.busy,
                                demo = state.demo,
                                push = state.push,
                                onSetPush = viewModel::setPushSettings,
                                onInviteParent = { viewModel.createPairingCode(Role.PARENT) },
                                onSetFullControl = viewModel::setFullControl,
                                onSignOut = viewModel::backToWelcome,
                                onDeleteAccount = { viewModel.deleteAccount(activity) },
                                onBack = viewModel::closeSettings,
                            )
                        }
                    }
                    // Another child starts with a fresh screen: no search or filter carried over.
                    // So does the same child when a tapped notification leads here.
                    is Screen.ChildDetail -> key(screen.child.uid, screen.visit) { CompositionLocalProvider(LocalPictureLoader provides viewModel::flaggedPicture, LocalAppIcons provides icons) { ChildDetailScreen(
                        child = screen.child,
                        children = state.members.filter { it.role == Role.CHILD },
                        onSwitchChild = viewModel::switchChild,
                        tab = screen.tab,
                        onSelectTab = viewModel::selectChildTab,
                        canManage = screen.family.ownerUid == screen.myUid ||
                            state.members.firstOrNull { it.uid == screen.myUid }?.fullControl == true,
                        // A report from an earlier day says nothing about today's time.
                        status = state.childStatus?.let { UsageHistory.statusOn(it, today) },
                        loaded = state.childLoaded,
                        apps = UsageHistory.appsOn(state.childUsage, today),
                        reportedToday = state.childStatus?.let { UsageHistory.isCurrent(it.day, today) } != false,
                        history = state.childHistory,
                        today = today,
                        rules = state.childRules,
                        location = state.childLocation,
                        busy = state.busy,
                        onRefreshLocation = viewModel::refreshLocation,
                        alerts = state.childAlerts,
                        onSetRequireMobileData = viewModel::setRequireMobileData,
                        onSetParentPin = viewModel::setParentPin,
                        onSetDailyLimit = viewModel::setDailyLimit,
                        onSetAppRule = viewModel::setAppRule,
                        onSetAppGroups = viewModel::setAppGroups,
                        onSaveGroup = viewModel::saveGroup,
                        onDeleteGroup = viewModel::deleteGroup,
                        onSetExtraTime = { key, minutes -> viewModel.setExtraTime(today, key, minutes) },
                        zones = state.childZones,
                        onOpenZones = viewModel::openZones,
                        notifications = state.childNotifications,
                        notificationSettings = state.childNotificationSettings,
                        onSetNotificationsMuted = viewModel::setNotificationsMuted,
                        contentSettings = state.childContentSettings,
                        onSetContentSettings = viewModel::setContentSettings,
                        push = state.push,
                        demo = state.demo,
                        onSetPush = viewModel::setPushSettings,
                        onRename = viewModel::renameChild,
                        liveTarget = if (state.demo) null else LiveTarget(
                            familyId = screen.family.id,
                            myUid = screen.myUid,
                            childUid = screen.child.uid,
                        ),
                        askExtra = screen.askExtra,
                        onExtraAsked = viewModel::extraAsked,
                        onBack = viewModel::closeChild,
                    ) } }
                    is Screen.ChildZones -> ZonesScreen(
                        child = screen.child,
                        canManage = screen.family.ownerUid == screen.myUid ||
                            state.members.firstOrNull { it.uid == screen.myUid }?.fullControl == true,
                        zones = state.childZones,
                        location = state.childLocation,
                        busy = state.busy,
                        otherChildren = state.members
                            .filter { it.role == Role.CHILD && it.uid != screen.child.uid }
                            .map { it.name },
                        useMyPosition = !state.demo,
                        start = screen.start,
                        onSave = viewModel::saveZone,
                        onDelete = viewModel::deleteZone,
                        onBack = viewModel::closeZones,
                    )
                    is Screen.ChildHome -> ChildHomeScreen(
                        family = screen.family,
                        // Extra time a parent gave for today counts here as it does in the guard.
                        rules = RuleEngine.forDay(state.childRules, today),
                        onReport = viewModel::reportOwnDevice,
                    )
                }
                }
                if (state.busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter))
                }
            }
        }
    }
}

/**
 * Stays at the bottom of every screen while the demo runs, so it is always clear that the
 * data is made up and there is always a way out.
 */
@Composable
private fun DemoBar(onExit: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.navigationBarsPadding().padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Demo with sample data. Nothing is saved.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onExit,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary),
            ) { Text("Exit demo") }
        }
    }
}

package com.mcbane23.parentalcontrol

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.mcbane23.parentalcontrol.data.DeviceRepository
import com.mcbane23.parentalcontrol.data.FamilyRepository
import com.mcbane23.parentalcontrol.data.PushRepository
import com.mcbane23.parentalcontrol.push.PushNotifications
import com.mcbane23.parentalcontrol.ui.AppRoot

class MainActivity : ComponentActivity() {

    private val viewModel: AppViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                // Firebase only starts when google-services.json was part of the build.
                val firebaseReady = FirebaseApp.getApps(applicationContext).isNotEmpty()
                if (!firebaseReady) return AppViewModel(null, null, null) as T
                val db = FirebaseFirestore.getInstance()
                return AppViewModel(
                    FamilyRepository(FirebaseAuth.getInstance(), db),
                    DeviceRepository(db),
                    PushRepository(applicationContext, db, FirebaseMessaging.getInstance()),
                ) as T
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Android shows pushed alerts on this channel while the app is closed, so it has to exist.
        PushNotifications.ensureChannel(this)
        // Not after Android rebuilt the screen: the notification was already followed then.
        if (savedInstanceState == null) openFromNotification(intent)
        setContent {
            AppRoot(viewModel = viewModel, activity = this)
        }
    }

    /** The app was already open when one of its notifications was tapped. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFromNotification(intent)
    }

    /** A notification about a child leads to that child's screen. Any other start changes nothing. */
    private fun openFromNotification(intent: Intent?) {
        if (intent == null || (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        val childUid = intent.getStringExtra(PushNotifications.EXTRA_CHILD_UID) ?: return
        val tab = intent.getStringExtra(PushNotifications.EXTRA_CHILD_TAB)
            ?.let { name -> ChildTab.entries.firstOrNull { it.name == name } }
            ?: ChildTab.NOTIFICATIONS
        viewModel.openFromNotification(childUid, tab, intent.getBooleanExtra(PushNotifications.EXTRA_ASK_EXTRA, false))
    }
}

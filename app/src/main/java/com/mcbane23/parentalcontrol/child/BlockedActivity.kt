package com.mcbane23.parentalcontrol.child

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import com.mcbane23.parentalcontrol.data.BlockReason
import com.mcbane23.parentalcontrol.data.DataLock
import com.mcbane23.parentalcontrol.ui.BlockMessage
import com.mcbane23.parentalcontrol.ui.BlockedScreen
import kotlinx.coroutines.delay

/** Full-screen message shown over an app the rules do not allow right now. */
class BlockedActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val reason = runCatching { BlockReason.valueOf(intent.getStringExtra(EXTRA_REASON).orEmpty()) }
            .getOrDefault(BlockReason.BLOCKED)
        val message = BlockMessage.of(
            reason = reason,
            appLabel = intent.getStringExtra(EXTRA_LABEL).orEmpty(),
            groupName = intent.getStringExtra(EXTRA_GROUP),
            limitMinutes = intent.getIntExtra(EXTRA_LIMIT, 0).takeIf { it > 0 },
        )

        setContent {
            BackHandler { goHome() }
            if (reason == BlockReason.MOBILE_DATA_OFF) {
                // Close by itself as soon as the phone is connected again.
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(1_000)
                        if (!DataLock.shouldLock(true, Connectivity.read(this@BlockedActivity))) {
                            finish()
                            break
                        }
                    }
                }
            }
            BlockedScreen(
                message = message,
                onOk = ::goHome,
                onOpenNetwork = if (reason == BlockReason.MOBILE_DATA_OFF) ::openNetworkSettings else null,
                onAskForTime = { Alerts.askForTime(this, it.app, it.group) },
            )
        }
    }

    private fun openNetworkSettings() {
        runCatching { startActivity(networkSettingsIntent(this)) }
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        finish()
    }

    companion object {
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_REASON = "reason"
        private const val EXTRA_GROUP = "group"
        private const val EXTRA_LIMIT = "limit"

        fun intent(
            context: Context,
            appLabel: String,
            reason: BlockReason,
            groupName: String? = null,
            limitMinutes: Int? = null,
        ): Intent =
            Intent(context, BlockedActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_LABEL, appLabel)
                .putExtra(EXTRA_REASON, reason.name)
                .putExtra(EXTRA_GROUP, groupName)
                .putExtra(EXTRA_LIMIT, limitMinutes ?: 0)

        /** The quick panel with the Wi-Fi and mobile data switches, or the full settings page. */
        fun networkSettingsIntent(context: Context): Intent {
            val full = Intent(Settings.ACTION_WIRELESS_SETTINGS)
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                    .takeIf { it.resolveActivity(context.packageManager) != null } ?: full
            } else {
                full
            }
            return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}

package com.mcbane23.parentalcontrol.child

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

/**
 * The parent PIN pad as a screen of its own. Normally the pad is drawn right over the
 * protected settings screen, see [PinOverlay]; this is only used if Android refuses that.
 * The right PIN opens the protected screens for a few minutes; anything else leads back to
 * the home screen.
 */
class PinActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (!GuardState.armed) {
            finish()
            return
        }
        setContent {
            BackHandler { goHome() }
            PinPrompt(onUnlocked = ::finish, onCancel = ::goHome, dimmed = false)
        }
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
        fun intent(context: Context): Intent =
            Intent(context, PinActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

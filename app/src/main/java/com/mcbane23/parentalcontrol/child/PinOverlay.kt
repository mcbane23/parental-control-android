package com.mcbane23.parentalcontrol.child

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * The parent PIN pad, drawn by the accessibility service in a window of its own right on
 * top of a protected settings screen.
 *
 * The screen underneath stays where it is and cannot be touched while the pad is up. The
 * right PIN takes the pad away and leaves that screen open, so whatever was asked for can
 * go ahead without finding the way back to it. Use from the main thread only.
 */
class PinOverlay(
    private val service: AccessibilityService,
    /** Cancel or the back key. The pad is already gone. */
    private val onCancel: () -> Unit,
) {
    private var view: View? = null
    private var owner: OverlayOwner? = null

    val showing: Boolean get() = view != null

    /** Shows the pad, or leaves it alone if it is already up. False if Android refused the window. */
    fun show(): Boolean {
        if (view != null) return true

        val owner = OverlayOwner()
        val frame = object : FrameLayout(service) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) cancel()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        val content = ComposeView(service).apply {
            setContent { PinPrompt(onUnlocked = { this@PinOverlay.hide() }, onCancel = { this@PinOverlay.cancel() }, dimmed = true) }
        }
        for (v in listOf(frame, content)) {
            v.setViewTreeLifecycleOwner(owner)
            v.setViewTreeSavedStateRegistryOwner(owner)
        }
        frame.addView(content, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Focusable on purpose: the back key, a keyboard or a gamepad must reach the pad
            // and not the buttons of the settings screen underneath.
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        owner.start()
        val added = runCatching {
            service.getSystemService(WindowManager::class.java).addView(frame, params)
        }.isSuccess
        if (!added) {
            owner.stop()
            return false
        }
        this.view = frame
        this.owner = owner
        return true
    }

    fun hide() {
        val view = view ?: return
        this.view = null
        runCatching { service.getSystemService(WindowManager::class.java).removeViewImmediate(view) }
        owner?.stop()
        owner = null
    }

    private fun cancel() {
        if (view == null) return
        hide()
        onCancel()
    }
}

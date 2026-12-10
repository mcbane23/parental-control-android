package com.mcbane23.parentalcontrol.child

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.mcbane23.parentalcontrol.data.BlockReason
import com.mcbane23.parentalcontrol.ui.BlockMessage
import com.mcbane23.parentalcontrol.ui.BlockedScreen

/**
 * The "time is up" screen, drawn by the accessibility service in a window of its own on top
 * of everything else.
 *
 * Unlike an activity it is on the screen the moment it is asked for, Android never delays
 * or drops it, and the app underneath cannot be touched while it is there. Use from the
 * main thread only.
 */
class BlockOverlay(
    private val service: AccessibilityService,
    /** The child tapped OK. The overlay is already gone. */
    private val onOk: () -> Unit,
    /** The child asked for the network settings. The overlay is already gone. */
    private val onOpenNetwork: () -> Unit,
    /** The child asked for more time; false when that was already asked shortly before. */
    private val onAskForTime: (BlockMessage) -> Boolean,
) {
    private var view: ComposeView? = null
    private var owner: OverlayOwner? = null
    private var message by mutableStateOf(BlockMessage("", ""))
    private var networkButton by mutableStateOf(false)

    /** Why the overlay is up, or null while it is not showing. */
    var reason: BlockReason? = null
        private set

    val showing: Boolean get() = view != null

    /** Shows the message, or swaps the text if the overlay is already up. False if Android refused the window. */
    fun show(reason: BlockReason, message: BlockMessage): Boolean {
        this.message = message
        this.networkButton = reason == BlockReason.MOBILE_DATA_OFF
        this.reason = reason
        if (view != null) return true

        val owner = OverlayOwner()
        val view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                BlockedScreen(
                    message = this@BlockOverlay.message,
                    onOk = { hide(); onOk() },
                    onOpenNetwork = if (networkButton) ({ hide(); onOpenNetwork() }) else null,
                    onAskForTime = onAskForTime,
                )
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Not focusable, so the keyboard and the back key are left alone; touches still land here.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        owner.start()
        val added = runCatching {
            service.getSystemService(WindowManager::class.java).addView(view, params)
        }.isSuccess
        if (!added) {
            owner.stop()
            this.reason = null
            return false
        }
        this.view = view
        this.owner = owner
        return true
    }

    fun hide() {
        val view = view ?: return
        this.view = null
        reason = null
        runCatching { service.getSystemService(WindowManager::class.java).removeViewImmediate(view) }
        owner?.stop()
        owner = null
    }
}

/** Compose needs a lifecycle to run in; outside an activity it has to be supplied by hand. */
internal class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry

    fun start() {
        controller.performRestore(null)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun stop() {
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
    }
}

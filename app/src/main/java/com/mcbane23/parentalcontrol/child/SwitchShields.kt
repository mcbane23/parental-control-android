package com.mcbane23.parentalcontrol.child

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Small windows of the accessibility service laid over single buttons on screen: the Mobile
 * data and Flight mode buttons of the quick settings, and their rows in Settings. A tap on
 * one does not reach the button underneath but calls [onTap], which asks for the parent
 * PIN. Everything around them, Wi-Fi included, stays usable. Use from the main thread only.
 */
class SwitchShields(
    private val service: AccessibilityService,
    private val onTap: () -> Unit,
) {
    private val views = ArrayList<Pair<View, Rect>>()

    val showing: Boolean get() = views.isNotEmpty()

    /** Covers exactly [rects], reusing the windows already there, as the shade or a list moves. */
    fun update(rects: List<Rect>) {
        val wm = service.getSystemService(WindowManager::class.java)
        while (views.size > rects.size) {
            val (view, _) = views.removeAt(views.lastIndex)
            runCatching { wm.removeViewImmediate(view) }
        }
        rects.forEachIndexed { i, rect ->
            if (i < views.size) {
                val (view, old) = views[i]
                if (old != rect) {
                    runCatching { wm.updateViewLayout(view, params(rect)) }
                    views[i] = view to Rect(rect)
                }
            } else {
                val view = shieldView()
                if (runCatching { wm.addView(view, params(rect)) }.isSuccess) views.add(view to Rect(rect))
            }
        }
    }

    fun clear() = update(emptyList())

    private fun params(rect: Rect) = WindowManager.LayoutParams(
        rect.width(),
        rect.height(),
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        // Not focusable: touches outside the shield go on to whatever is underneath.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = rect.left
        y = rect.top
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
    }

    private fun shieldView(): View {
        val dp = service.resources.displayMetrics.density
        return FrameLayout(service).apply {
            background = GradientDrawable().apply {
                setColor(0x8C2A2140.toInt())
                cornerRadius = 14 * dp
            }
            addView(
                TextView(service).apply {
                    text = "🔒"
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    gravity = Gravity.CENTER
                },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT),
            )
            contentDescription = "Locked"
            isClickable = true
            setOnClickListener { onTap() }
        }
    }
}

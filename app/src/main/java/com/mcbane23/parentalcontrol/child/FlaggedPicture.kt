package com.mcbane23.parentalcontrol.child

import android.graphics.Bitmap
import com.mcbane23.parentalcontrol.data.FlaggedPictures
import java.io.ByteArrayOutputStream

/** Turns the screen that was flagged into the small JPEG that goes with the alert. */
object FlaggedPicture {
    /**
     * A blurred picture is first shrunk to this width: people, objects and the layout of the
     * screen stay recognisable, while small details and text go. 18 was so soft that nothing
     * could be made out.
     */
    private const val BLUR_WIDTH = 60

    fun jpeg(screen: Bitmap, blur: Boolean): ByteArray? = runCatching {
        val width = FlaggedPictures.WIDTH.coerceAtMost(screen.width)
        val height = (screen.height.toLong() * width / screen.width).toInt().coerceAtLeast(1)
        val picture = if (blur) {
            // Down to a few pixels and back up in steps, so the result is soft rather than blocky.
            val tiny = scaled(screen, BLUR_WIDTH)
            val mid = scaled(tiny, BLUR_WIDTH * 3).also { tiny.recycle() }
            Bitmap.createScaledBitmap(mid, width, height, true).also { if (it !== mid) mid.recycle() }
        } else {
            Bitmap.createScaledBitmap(screen, width, height, true)
        }
        try {
            ByteArrayOutputStream().use { out ->
                picture.compress(Bitmap.CompressFormat.JPEG, FlaggedPictures.QUALITY, out)
                out.toByteArray()
            }
        } finally {
            if (picture !== screen) picture.recycle()
        }
    }.getOrNull()

    private fun scaled(source: Bitmap, width: Int): Bitmap {
        val height = (source.height.toLong() * width / source.width).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true)
    }
}

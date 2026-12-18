package com.mcbane23.parentalcontrol.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The few icons the app needs that the core icon set lacks, drawn from Material's own paths
 * (Apache 2.0) so the large extended icon library is not needed.
 */
object AppIcons {
    /** A grid of squares: the apps on a phone. */
    val Apps: ImageVector by lazy {
        icon(
            "Apps",
            "M4,8h4V4H4v4zM10,20h4v-4h-4v4zM4,20h4v-4H4v4zM4,14h4v-4H4v4zM10,14h4v-4h-4v4zM16,4v4h4V4h-4zM10,8h4V4h-4v4zM16,14h4v-4h-4v4zM16,20h4v-4h-4v4z",
        )
    }

    /** A phone: the settings of one child's phone, as opposed to the parent's own gear. */
    val Smartphone: ImageVector by lazy {
        icon(
            "Smartphone",
            "M17,1.01L7,1c-1.1,0 -2,0.9 -2,2v18c0,1.1 0.9,2 2,2h10c1.1,0 2,-0.9 2,-2V3c0,-1.1 -0.9,-1.99 -2,-1.99zM17,19H7V5h10v14z",
        )
    }

    /** A lightning bolt: a phone that is charging. */
    val Bolt: ImageVector by lazy { icon("Bolt", "M7,2v11h3v9l7,-12h-4l4,-8z") }

    /** A minus sign, beside the plus of [androidx.compose.material.icons.filled.Add]. */
    val Remove: ImageVector by lazy { icon("Remove", "M19,13H5v-2h14v2z") }

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black)).build()
}

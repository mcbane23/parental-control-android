package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The icons of the child on screen, by package name. Empty where the phone sent none. */
val LocalAppIcons = compositionLocalOf<Map<String, ImageBitmap>> { emptyMap() }

/**
 * An app's own icon as the child phone sent it, or its first letter in a rounded square
 * when there is none yet. A blocked app's icon is drawn faded.
 */
@Composable
fun AppIcon(
    packageName: String,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    blocked: Boolean = false,
) {
    val icon = LocalAppIcons.current[packageName]
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = modifier.size(size).alpha(if (blocked) 0.45f else 1f),
        )
    } else {
        Avatar(label, modifier, size = size, tone = if (blocked) Tone.Attention else Tone.Accent)
    }
}

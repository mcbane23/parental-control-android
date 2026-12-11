package com.mcbane23.parentalcontrol.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.FlaggedPictures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads the blurred picture of a content image alert. Provided on a child's screen, where
 * the family and the child are known; elsewhere there is no way to the picture.
 */
val LocalPictureLoader = staticCompositionLocalOf<(suspend (Alert) -> ByteArray?)?> { null }

/** "Show picture" under an alert that came with one. */
@Composable
fun FlaggedPictureButton(alert: Alert) {
    val loader = LocalPictureLoader.current ?: return
    if (alert.image == null) return
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("Show blurred picture") }
    if (open) FlaggedPictureDialog(alert, loader, onDismiss = { open = false })
}

@Composable
private fun FlaggedPictureDialog(alert: Alert, loader: suspend (Alert) -> ByteArray?, onDismiss: () -> Unit) {
    var loaded by remember { mutableStateOf(false) }
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(alert) {
        val bytes = runCatching { loader(alert) }.getOrNull()
        picture = bytes?.let {
            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
        loaded = true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Picture from ${alert.app ?: "an app"}") },
        text = {
            Column {
                val shown = picture
                when {
                    !loaded -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    shown != null -> Image(
                        bitmap = shown,
                        contentDescription = "Blurred picture of the screen",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                    )
                    else -> Text(
                        "This picture is no longer kept. Only the latest ${FlaggedPictures.SLOTS} are, " +
                            "or it has not arrived from the child's phone yet.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    "The picture is blurred on purpose: enough to see what kind of screen it was, " +
                        "without showing explicit details.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

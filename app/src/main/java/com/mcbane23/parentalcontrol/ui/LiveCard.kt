package com.mcbane23.parentalcontrol.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.firebase.firestore.FirebaseFirestore
import com.mcbane23.parentalcontrol.data.Demo
import com.mcbane23.parentalcontrol.data.DeviceStatus
import com.mcbane23.parentalcontrol.live.LiveCall
import com.mcbane23.parentalcontrol.live.LiveKind
import com.mcbane23.parentalcontrol.live.LiveSignal
import com.mcbane23.parentalcontrol.live.LiveState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Who and what a live session is for. */
data class LiveTarget(val familyId: String, val myUid: String, val childUid: String)

/** On a child's Today tab: take a screenshot of the phone, or listen through its microphone. */
@Composable
fun LiveCard(childName: String, status: DeviceStatus?, canManage: Boolean, onStart: (LiveKind) -> Unit) {
    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CardHeader(LiveIcons.Screen, "Live")
            Text(
                "See $childName's screen as it is now, or listen to what is around the phone. " +
                    "Both phones need to be online. Nothing is stored except a screenshot you save yourself.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!canManage) {
                Text(
                    "Only a parent with full control can do this.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onStart(LiveKind.SCREENSHOT) }, shape = PillShape, modifier = Modifier.weight(1f)) {
                        Icon(LiveIcons.Screen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Screenshot")
                    }
                    OutlinedButton(onClick = { onStart(LiveKind.LISTEN) }, shape = PillShape, modifier = Modifier.weight(1f)) {
                        Icon(LiveIcons.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Listen")
                    }
                }
                if (status != null && !status.microphoneAccess) {
                    Text(
                        "To listen, the microphone must first be allowed on $childName's phone: open " +
                            "Parental Control there and do step 6.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * The whole screen while a screenshot arrives or while listening. Closing it ends the
 * session on both phones. In the demo nothing is sent: a made-up screen is shown.
 */
@Composable
fun LiveDialog(kind: LiveKind, target: LiveTarget?, demo: Boolean, childName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<LiveState>(LiveState.Working(LiveState.Step.ASKING)) }
    var attempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(attempt) {
        state = LiveState.Working(LiveState.Step.ASKING)
        if (demo || target == null) {
            delay(1_200)
            state = when (kind) {
                LiveKind.SCREENSHOT -> LiveState.Picture(
                    withContext(Dispatchers.Default) { Demo.screenshot(childName) },
                    System.currentTimeMillis(),
                )
                LiveKind.LISTEN -> LiveState.Listening(System.currentTimeMillis(), demo = true)
            }
            return@LaunchedEffect
        }
        LiveCall(
            context = context.applicationContext,
            signal = LiveSignal(FirebaseFirestore.getInstance()),
            familyId = target.familyId,
            childUid = target.childUid,
            myUid = target.myUid,
            kind = kind,
        ).connect { state = it }
    }

    // The screen stays on while listening, so the sound does not stop with it.
    val view = LocalView.current
    val listening = state is LiveState.Listening
    DisposableEffect(listening) {
        view.keepScreenOn = listening
        onDispose { view.keepScreenOn = false }
    }

    Dialog(
        onDismissRequest = onDismiss,
        // The dialog draws behind the status and navigation bars and pads itself by their
        // insets, so the buttons at the bottom are never hidden under the navigation bar.
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (kind == LiveKind.SCREENSHOT) "$childName's screen" else "Listening to $childName's phone",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.fillMaxWidth(),
                )
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                    when (val s = state) {
                        is LiveState.Working -> Working(s.step, childName)
                        is LiveState.Picture -> Image(
                            bitmap = s.bitmap.asImageBitmap(),
                            contentDescription = "Screenshot of $childName's phone",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        is LiveState.Listening -> Listening(s)
                        is LiveState.Failed -> Message(failureText(s, childName, kind))
                    }
                }
                val s = state
                if (s is LiveState.Picture) {
                    Text(
                        "Taken at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(s.takenAtMillis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (s is LiveState.Picture && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !demo) {
                        TextButton(onClick = { saveToGallery(context, s.bitmap, childName) }) { Text("Save") }
                    }
                    if (s is LiveState.Picture || s is LiveState.Failed) {
                        OutlinedButton(onClick = { attempt++ }, shape = PillShape) {
                            Text(if (s is LiveState.Picture) "Take another" else "Try again")
                        }
                    }
                    Button(onClick = onDismiss, shape = PillShape) {
                        Text(if (s is LiveState.Listening) "Stop" else "Close")
                    }
                }
            }
        }
    }
}

@Composable
private fun Working(step: LiveState.Step, childName: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator()
        Text(
            when (step) {
                LiveState.Step.ASKING -> "Asking $childName's phone…"
                LiveState.Step.CONNECTING -> "Connecting directly to the phone…"
                LiveState.Step.RECEIVING -> "Receiving the screenshot…"
            },
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Listening(state: LiveState.Listening) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.sinceMillis) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val seconds = ((now - state.sinceMillis) / 1_000).coerceAtLeast(0)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        IconBubble(LiveIcons.Mic, size = 96.dp)
        Text("%d:%02d".format(seconds / 60, seconds % 60), style = MaterialTheme.typography.displaySmall)
        Text(
            if (state.demo) {
                "This is the demo, so there is no sound."
            } else {
                "The sound plays through the loudspeaker. Listening stops by itself after 30 minutes."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Message(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
}

private fun failureText(state: LiveState.Failed, childName: String, kind: LiveKind): String = when (state.reason) {
    LiveState.Reason.NO_ANSWER ->
        "$childName's phone did not answer. It has to be switched on and online. If it was asleep, try again in a minute."
    LiveState.Reason.NO_DIRECT_CONNECTION ->
        "The two phones could not connect directly. Some mobile networks do not allow it. " +
            "It usually works when at least one of the phones is on Wi-Fi."
    LiveState.Reason.LOST ->
        if (kind == LiveKind.LISTEN) "The connection to $childName's phone was lost." else
            "The connection to $childName's phone was lost before the screenshot arrived."
    LiveState.Reason.SCREEN_OFF ->
        "The screen of $childName's phone is off, so there is nothing to see. Try again while the phone is in use."
    LiveState.Reason.TOO_OLD ->
        "$childName's phone has Android 10 or older, which cannot take screenshots this way."
    LiveState.Reason.NO_MIC ->
        "The microphone is not allowed on $childName's phone. Open Parental Control there and do step 6."
    LiveState.Reason.SCREENSHOT_FAILED ->
        "$childName's phone could not take the screenshot. Try again in a moment. (${state.detail.orEmpty()})"
    LiveState.Reason.TIME_UP ->
        "Listening stopped after 30 minutes. Start again to keep listening."
    LiveState.Reason.OTHER ->
        "Something went wrong. Try again. (${state.detail.orEmpty()})"
}

/** Saves into Pictures/Parental Control. Android 10 and newer need no permission for this. */
private fun saveToGallery(context: Context, bitmap: Bitmap, childName: String) {
    val saved = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) error("too old")
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${childName.filter { it.isLetterOrDigit() }}-${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Parental Control")
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("no uri")
        resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } ?: error("no stream")
    }.isSuccess
    Toast.makeText(context, if (saved) "Saved to Pictures" else "Could not save the screenshot", Toast.LENGTH_SHORT).show()
}

/** The two icons this needs, which the core icon set does not have. */
object LiveIcons {
    val Mic: ImageVector by lazy {
        icon(
            "Live.Mic",
            "M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z" +
                "M17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28" +
                "c3.28,-0.48 6,-3.3 6,-6.72h-1.7z",
        )
    }
    val Screen: ImageVector by lazy {
        icon(
            "Live.Screen",
            "M17,1.01L7,1c-1.1,0 -2,0.9 -2,2v18c0,1.1 0.9,2 2,2h10c1.1,0 2,-0.9 2,-2V3c0,-1.1 -0.9,-1.99 -2,-1.99z" +
                "M17,19H7V5h10v14z",
        )
    }

    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black))
            .build()
}

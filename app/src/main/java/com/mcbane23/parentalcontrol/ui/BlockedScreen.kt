package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.data.BlockReason

/** The words on the screen that covers an app the rules do not allow right now. */
data class BlockMessage(
    val title: String,
    val body: String,
    /** A limit ran out, so the child may ask a parent for more time. */
    val canAsk: Boolean = false,
    /** What ran out, for the request: the app's name and its group, if worth naming. */
    val app: String = "",
    val group: String? = null,
) {
    companion object {
        /**
         * @param appLabel the app's name, empty when the lock is not about one app
         * @param groupName the group whose shared time ran out, null when that is not worth naming
         * @param limitMinutes the limit that was reached, if the reason is a limit
         */
        fun of(
            reason: BlockReason,
            appLabel: String,
            groupName: String?,
            limitMinutes: Int?,
            serbian: Boolean = ChildLang.serbian,
        ): BlockMessage {
            if (serbian) return serbian(reason, appLabel, groupName, limitMinutes)
            val app = appLabel.ifBlank { "this app" }
            val limit = limitMinutes?.let(::formatMinutes)
            val timeUp = if (appLabel.isBlank()) "Time is up" else "Time is up for $appLabel"
            val message = when (reason) {
                BlockReason.BLOCKED -> BlockMessage(
                    if (appLabel.isBlank()) "This app is blocked" else "$appLabel is blocked",
                    "A parent has blocked this app.",
                )
                BlockReason.APP_LIMIT -> BlockMessage(
                    timeUp,
                    (if (limit != null) "Today's $limit for $app has been used up." else "Today's time for $app has been used up.") +
                        " It can be used again tomorrow.",
                )
                BlockReason.GROUP_LIMIT, BlockReason.DAILY_LIMIT -> {
                    val shared = if (limit != null) "Today's $limit" else "Today's time"
                    val body = when {
                        groupName != null ->
                            "${app.replaceFirstChar { it.uppercase() }} is in the group \"$groupName\". " +
                                "$shared shared by the apps in that group has been used up."
                        reason == BlockReason.DAILY_LIMIT ->
                            (if (limit != null) "Today's $limit of screen time" else "Today's screen time") +
                                " has been used up."
                        else -> "$shared shared by this app and the others in its group has been used up."
                    }
                    BlockMessage(
                        timeUp,
                        body + if (reason == BlockReason.DAILY_LIMIT) " Phone calls still work." else " It can be used again tomorrow.",
                    )
                }
                BlockReason.MOBILE_DATA_OFF -> BlockMessage(
                    "Mobile data is off",
                    "Apps are locked until this phone is connected again. Switch Mobile data on and Flight " +
                        "mode off, or connect to Wi-Fi: use the button below, or tap OK and swipe down from " +
                        "the top of the screen. Phone calls still work.",
                )
            }
            return withRequest(message, reason, appLabel, groupName)
        }

        /** The same messages in Serbian, Latin script. */
        private fun serbian(reason: BlockReason, appLabel: String, group: String?, limitMinutes: Int?): BlockMessage {
            // The group the parent never named is called by its Serbian name; the request keeps the original.
            val groupName = if (group == DEFAULT_GROUP_NAME) "Osnovna grupa" else group
            val app = appLabel.ifBlank { "ova aplikacija" }
            val limit = limitMinutes?.let { formatMinutesChild(it, serbian = true) }
            val timeUp = if (appLabel.isBlank()) "Vreme je isteklo" else "Vreme je isteklo za $appLabel"
            val message = when (reason) {
                BlockReason.BLOCKED -> BlockMessage(
                    if (appLabel.isBlank()) "Ova aplikacija je blokirana" else "$appLabel je blokirana",
                    "Roditelj je blokirao ovu aplikaciju.",
                )
                BlockReason.APP_LIMIT -> BlockMessage(
                    timeUp,
                    (if (limit != null) "Današnje vreme od $limit za $app je potrošeno." else "Današnje vreme za $app je potrošeno.") +
                        " Ponovo može da se koristi sutra.",
                )
                BlockReason.GROUP_LIMIT, BlockReason.DAILY_LIMIT -> {
                    val shared = if (limit != null) "Današnje zajedničko vreme od $limit" else "Današnje zajedničko vreme"
                    val body = when {
                        groupName != null ->
                            "${app.replaceFirstChar { it.uppercase() }} je u grupi „$groupName“. " +
                                "$shared za aplikacije u toj grupi je potrošeno."
                        reason == BlockReason.DAILY_LIMIT ->
                            (if (limit != null) "Današnje vreme na ekranu od $limit" else "Današnje vreme na ekranu") +
                                " je potrošeno."
                        else -> "$shared ove aplikacije i ostalih iz njene grupe je potrošeno."
                    }
                    BlockMessage(
                        timeUp,
                        body + if (reason == BlockReason.DAILY_LIMIT) " Pozivi i dalje rade." else " Ponovo može da se koristi sutra.",
                    )
                }
                BlockReason.MOBILE_DATA_OFF -> BlockMessage(
                    "Mobilni podaci su isključeni",
                    "Aplikacije su zaključane dok se telefon ponovo ne poveže. Uključi mobilne podatke i " +
                        "isključi režim rada u avionu, ili se poveži na Wi-Fi: koristi dugme ispod, ili dodirni " +
                        "OK i povuci nadole sa vrha ekrana. Pozivi i dalje rade.",
                )
            }
            return withRequest(message, reason, appLabel, group)
        }

        private fun withRequest(message: BlockMessage, reason: BlockReason, appLabel: String, groupName: String?): BlockMessage {
            val limited = reason == BlockReason.APP_LIMIT || reason == BlockReason.GROUP_LIMIT ||
                reason == BlockReason.DAILY_LIMIT
            return if (limited) message.copy(canAsk = true, app = appLabel, group = groupName) else message
        }
    }
}

/** Full-screen message over a blocked app. Shown in an overlay window and in [com.mcbane23.parentalcontrol.child.BlockedActivity]. */
@Composable
fun BlockedScreen(
    message: BlockMessage,
    onOk: () -> Unit,
    /** Set to offer a button that opens the network settings; used when mobile data is off. */
    onOpenNetwork: (() -> Unit)? = null,
    /**
     * Sends the parents a request for more time; false when one was sent a few minutes ago.
     * Offered only when [BlockMessage.canAsk].
     */
    onAskForTime: ((BlockMessage) -> Boolean)? = null,
) {
    AppTheme {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 480.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    IconBubble(Icons.Filled.Lock, tone = Tone.Attention, size = 72.dp)
                    Text(message.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text(
                        message.body,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val wide = Modifier.fillMaxWidth()
                    val shape = PillShape
                    if (onOpenNetwork != null) {
                        Button(onClick = onOpenNetwork, modifier = wide, shape = shape) {
                            Text(tr("Open network settings", "Otvori podešavanja mreže"))
                        }
                        OutlinedButton(onClick = onOk, modifier = wide, shape = shape) { Text("OK") }
                    } else if (onAskForTime != null && message.canAsk) {
                        // Null until asked; then whether it went out or was asked shortly before.
                        var sent by remember(message) { mutableStateOf<Boolean?>(null) }
                        when (sent) {
                            null -> Button(onClick = { sent = onAskForTime(message) }, modifier = wide, shape = shape) {
                                Text(tr("Ask for more time", "Zamoli za još vremena"))
                            }
                            else -> Text(
                                if (sent == true) {
                                    tr(
                                        "Your parents got your request. If they give you more time, you can open the app again.",
                                        "Roditelji su dobili tvoju molbu. Ako ti daju još vremena, možeš ponovo da otvoriš aplikaciju.",
                                    )
                                } else {
                                    tr(
                                        "You already asked a few minutes ago. Your parents have the request.",
                                        "Molba je već poslata pre nekoliko minuta. Roditelji je imaju.",
                                    )
                                },
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        OutlinedButton(onClick = onOk, modifier = wide, shape = shape) { Text("OK") }
                    } else {
                        Button(onClick = onOk, modifier = wide, shape = shape) { Text("OK") }
                    }
                }
            }
        }
    }
}

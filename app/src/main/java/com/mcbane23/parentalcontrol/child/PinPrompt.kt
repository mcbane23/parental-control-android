package com.mcbane23.parentalcontrol.child

import com.mcbane23.parentalcontrol.ui.tr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.ParentPin
import com.mcbane23.parentalcontrol.ui.PinPad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Asks for the parent PIN wherever it is needed on the child phone. The PIN is checked the
 * moment its last digit is typed, with no OK button. The right one unlocks the protected
 * screens for a few minutes and calls [onUnlocked]; whoever shows this then lets the
 * person carry on with what they were doing.
 *
 * @param dimmed true when shown in a window over another app, see [PinPad]
 */
@Composable
fun PinPrompt(onUnlocked: () -> Unit, onCancel: () -> Unit, dimmed: Boolean) {
    val context = LocalContext.current.applicationContext
    val pinLength = remember { GuardState.pinLength }
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var waitSeconds by remember { mutableIntStateOf(GuardState.lockoutSeconds()) }

    LaunchedEffect(waitSeconds > 0) {
        while (waitSeconds > 0) {
            delay(1_000)
            waitSeconds = GuardState.lockoutSeconds()
        }
    }

    LaunchedEffect(pin) {
        if (!ParentPin.shouldCheck(pin.length, pinLength)) return@LaunchedEffect
        val salt = GuardState.pinSalt
        val hash = GuardState.pinHash
        if (salt == null || hash == null) {
            // The parent removed the PIN meanwhile: nothing is protected any more.
            onUnlocked()
            return@LaunchedEffect
        }
        val entered = pin
        // With no known length more digits may follow, so the keys stay live while we look.
        val final = ParentPin.isFinal(entered.length, pinLength)
        if (final) checking = true
        val ok = try {
            withContext(Dispatchers.Default) { ParentPin.matches(entered, salt, hash) }
        } finally {
            checking = false
        }
        if (ok) {
            GuardState.unlock()
            Alerts.log(context, AlertType.PIN_USED)
            onUnlocked()
        } else if (final) {
            pin = ""
            message = tr("Wrong PIN.", "Pogrešan PIN.")
            if (GuardState.wrongAttempt()) {
                Alerts.log(context, AlertType.PIN_WRONG)
                waitSeconds = GuardState.lockoutSeconds()
            }
        }
    }

    PinPad(
        entered = pin.length,
        length = ParentPin.knownLength(pinLength),
        note = if (waitSeconds > 0) tr("Too many wrong PINs. Try again in $waitSeconds s.", "Previše pogrešnih PIN-ova. Pokušaj ponovo za $waitSeconds s.") else message,
        enabled = waitSeconds == 0 && !checking,
        dimmed = dimmed,
        onDigit = { digit ->
            if (pin.length < ParentPin.entryLength(pinLength)) {
                pin += digit
                message = null
            }
        },
        onDelete = { pin = pin.dropLast(1) },
        onCancel = onCancel,
    )
}

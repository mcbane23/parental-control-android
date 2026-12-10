package com.mcbane23.parentalcontrol.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mcbane23.parentalcontrol.data.PairingCode
import com.mcbane23.parentalcontrol.data.PairingCodes

/** A centred, scrolling column that stays at a readable width on tablets. */
@Composable
private fun ScreenColumn(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { content() }
    }
}

/** The icon, title and one line of explanation that open a setup screen. */
@Composable
private fun ScreenIntro(icon: ImageVector, title: String, body: String?, tone: Tone = Tone.Accent) {
    IconBubble(icon, tone = tone, size = 72.dp)
    Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    if (body != null) {
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun FirebaseMissingScreen() {
    ScreenColumn {
        ScreenIntro(
            icon = Icons.Filled.Warning,
            title = "Firebase is not set up",
            body = "This build has no google-services.json file. Follow docs/firebase-setup.md, " +
                "put the file in the app folder and build again.",
            tone = Tone.Attention,
        )
    }
}

@Composable
fun WelcomeScreen(busy: Boolean, onParent: () -> Unit, onChild: () -> Unit, onDemo: () -> Unit) {
    ScreenColumn {
        ScreenIntro(Icons.Filled.Lock, "Parental Control", "Who uses this phone?")
        Spacer(Modifier.height(8.dp))
        ChoiceCard(
            icon = Icons.Filled.Person,
            title = "I'm a parent",
            body = "Sign in with Google to manage your family.",
            enabled = !busy,
            onClick = onParent,
        )
        ChoiceCard(
            icon = Icons.Filled.Face,
            title = "This is my child's phone",
            body = "It will show a code for a parent's phone to scan.",
            enabled = !busy,
            onClick = onChild,
        )
        TextButton(onClick = onDemo, enabled = !busy) { Text("Try the parent demo") }
        AppVersion()
    }
}

/** One of the big choices on the welcome screen. */
@Composable
private fun ChoiceCard(icon: ImageVector, title: String, body: String, enabled: Boolean, onClick: () -> Unit) {
    AppCard(onClick = onClick, enabled = enabled) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconBubble(icon, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ParentSetupScreen(
    busy: Boolean,
    suggestedName: String,
    onCreateFamily: (familyName: String, parentName: String) -> Unit,
    onJoinFamily: (code: String, parentName: String) -> Unit,
    onDemo: () -> Unit,
    onDeleteAccount: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (confirmDelete) {
        DeleteAccountDialog(
            text = DeleteAccount.TEXT_NO_FAMILY,
            onConfirm = {
                confirmDelete = false
                onDeleteAccount()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    var parentName by rememberSaveable { mutableStateOf(suggestedName) }
    var familyName by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }

    ScreenColumn {
        ScreenIntro(Icons.Filled.Person, "Set up your family", null)
        OutlinedTextField(
            value = parentName,
            onValueChange = { parentName = it },
            label = { Text("Your name") },
            singleLine = true,
            shape = PillShape,
            modifier = Modifier.fillMaxWidth(),
        )
        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Start a new family", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = familyName,
                    onValueChange = { familyName = it },
                    label = { Text("Family name") },
                    singleLine = true,
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { onCreateFamily(familyName, parentName) },
                    enabled = !busy && familyName.isNotBlank() && parentName.isNotBlank(),
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Create family") }
            }
        }
        AppCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Or join one with an invite code", style = MaterialTheme.typography.titleMedium)
                CodeField(code = code, onChange = { code = it })
                OutlinedButton(
                    onClick = { onJoinFamily(code, parentName) },
                    enabled = !busy && PairingCodes.isWellFormed(code) && parentName.isNotBlank(),
                    shape = PillShape,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Join family") }
            }
        }
        TextButton(onClick = onDemo, enabled = !busy) { Text("Try the parent demo first") }
        TextButton(onClick = onBack, enabled = !busy) { Text("Sign out") }
        DeleteAccountButton(enabled = !busy, onClick = { confirmDelete = true })
    }
}

/**
 * A child's phone waiting to be paired. It shows its code, as a QR code and as text, for a
 * parent to scan or type on their own phone, and moves on by itself once that is done.
 *
 * @param code the code to show, or null while it is being fetched
 * @param failed fetching the code did not work
 */
@Composable
fun ChildPairingScreen(
    code: PairingCode?,
    failed: Boolean,
    busy: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    // While the phone is busy pairing, back does nothing rather than leaving the app.
    BackHandler { if (!busy) onBack() }
    ScreenColumn {
        ScreenIntro(
            icon = Icons.Filled.Phone,
            title = tr("Pair this phone", "Poveži ovaj telefon"),
            body = tr(
                "On a parent's phone, tap \"Add child's phone\". Then scan this QR code with it, or type the code below.",
                "Na telefonu roditelja dodirni \"Add child's phone\". Zatim njime skeniraj ovaj QR kod ili ukucaj kod ispod.",
            ),
        )
        when {
            code != null -> {
                QrCode(PairingCodes.qrText(code.code), Modifier.widthIn(max = 240.dp).fillMaxWidth())
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        code.code,
                        style = MaterialTheme.typography.displaySmall.copy(letterSpacing = 4.sp),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    )
                }
                Text(
                    tr(
                        "The code works once and is replaced by a new one every ${PairingCodes.VALID_MINUTES - 1} minutes. " +
                            "This screen moves on by itself when the phone is paired.",
                        "Kod važi jednom i menja se novim na svakih ${PairingCodes.VALID_MINUTES - 1} minuta. " +
                            "Ovaj ekran sam ide dalje kada se telefon poveže.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            failed -> Button(
                onClick = onRetry,
                enabled = !busy,
                shape = PillShape,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(tr("Try again", "Pokušaj ponovo")) }
            else -> {
                CircularProgressIndicator()
                Text(
                    tr("Getting a code. This needs an internet connection.", "Preuzimam kod. Za ovo je potreban internet."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        TextButton(onClick = onBack, enabled = !busy) { Text(tr("Back", "Nazad")) }
    }
}

@Composable
fun CodeField(code: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = code,
        onValueChange = { onChange(PairingCodes.normalize(it).take(PairingCodes.LENGTH)) },
        label = { Text("Code") },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleLarge.copy(letterSpacing = 4.sp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        shape = PillShape,
        modifier = Modifier.fillMaxWidth(),
    )
}

package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Dims whatever the PIN pad is drawn over: the app's dark ground, nearly opaque. */
private val Scrim = Color(0xE60F1419)

private val KeyWidth = 72.dp

/**
 * The parent PIN pad: a small card with its own number keys, so no keyboard has to open.
 * It only draws and reports taps; checking the PIN is up to the caller.
 *
 * @param entered how many digits have been typed
 * @param length how many digits the PIN has, or null when that is not known
 * @param note a line in the error colour, such as "Wrong PIN."
 * @param dimmed true when drawn in a window over another app's screen, false to fill a screen of our own
 */
@Composable
fun PinPad(
    entered: Int,
    length: Int?,
    note: String?,
    enabled: Boolean,
    dimmed: Boolean,
    onDigit: (Char) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    AppTheme {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(if (dimmed) Scrim else MaterialTheme.colorScheme.surface)
                .safeDrawingPadding()
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            // A phone held sideways, or a handheld console: put the keys beside the text.
            val wide = maxHeight < 520.dp && maxWidth > maxHeight
            val keyHeight = if (wide) 48.dp else 56.dp
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = if (dimmed) 8.dp else 0.dp,
            ) {
                val info: @Composable () -> Unit = {
                    Column(
                        modifier = Modifier.widthIn(max = 232.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IconBubble(Icons.Filled.Lock, size = 48.dp)
                        Text(tr("Parent PIN", "Roditeljski PIN"), style = MaterialTheme.typography.titleLarge)
                        Text(
                            tr("Enter the parent PIN to continue.", "Unesi roditeljski PIN za nastavak."),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Dots(entered, length)
                        // Always takes its line, so the keys do not jump when a note appears.
                        Text(
                            note.orEmpty(),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            minLines = if (wide) 2 else 1,
                        )
                        if (wide) TextButton(onClick = onCancel) { Text(tr("Cancel", "Otkaži")) }
                    }
                }
                val scroll = Modifier.verticalScroll(rememberScrollState()).padding(24.dp)
                if (wide) {
                    Row(
                        modifier = scroll,
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        info()
                        Keys(enabled, keyHeight, onDigit, onDelete)
                    }
                } else {
                    Column(
                        modifier = scroll,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        info()
                        Keys(enabled, keyHeight, onDigit, onDelete)
                        TextButton(onClick = onCancel) { Text(tr("Cancel", "Otkaži")) }
                    }
                }
            }
        }
    }
}

/** One dot per digit: filled for those typed, hollow for those still to come. */
@Composable
private fun Dots(entered: Int, length: Int?) {
    val total = length ?: maxOf(entered, 4)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(total) { index ->
            val dot = if (index < entered) {
                Modifier.background(MaterialTheme.colorScheme.primary, CircleShape)
            } else {
                Modifier.border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
            }
            Box(Modifier.size(14.dp).then(dot))
        }
    }
}

@Composable
private fun Keys(enabled: Boolean, keyHeight: Dp, onDigit: (Char) -> Unit, onDelete: () -> Unit) {
    val gap = Arrangement.spacedBy(8.dp)
    Column(verticalArrangement = gap) {
        for (row in listOf("123", "456", "789")) {
            Row(horizontalArrangement = gap) {
                for (digit in row) Key(digit.toString(), keyHeight, enabled) { onDigit(digit) }
            }
        }
        Row(horizontalArrangement = gap) {
            Spacer(Modifier.size(KeyWidth, keyHeight))
            Key("0", keyHeight, enabled) { onDigit('0') }
            Key("⌫", keyHeight, enabled, description = tr("Delete", "Obriši"), onClick = onDelete)
        }
    }
}

@Composable
private fun Key(label: String, height: Dp, enabled: Boolean, description: String? = null, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = PillShape,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier
            .size(KeyWidth, height)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
    ) {
        Text(label, style = MaterialTheme.typography.headlineSmall)
    }
}

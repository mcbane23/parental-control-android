package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** The arithmetic behind [LimitPicker], kept apart so it can be tested. */
object LimitSteps {
    const val STEP = 15
    const val MIN = 15
    const val MAX = 24 * 60

    /** The limits offered with one tap. */
    val PRESETS = listOf(30, 60, 90, 120, 180)

    /** The next whole quarter hour above [minutes], at most a whole day. */
    fun up(minutes: Int): Int = ((minutes / STEP + 1) * STEP).coerceIn(MIN, MAX)

    /** The next whole quarter hour below [minutes], at least a quarter of an hour. */
    fun down(minutes: Int): Int {
        val lower = if (minutes % STEP == 0) minutes - STEP else minutes / STEP * STEP
        return lower.coerceIn(MIN, MAX)
    }
}

/**
 * A daily limit picked without typing: the usual limits as chips, and minus and plus in
 * quarter hours for anything else. An odd limit saved earlier, such as 50 minutes, stays
 * as it is until it is changed.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LimitPicker(minutes: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RoundIconButton(AppIcons.Remove, "15 minutes less", onClick = { onChange(LimitSteps.down(minutes)) })
            Text(
                formatMinutes(minutes),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            RoundIconButton(Icons.Filled.Add, "15 minutes more", onClick = { onChange(LimitSteps.up(minutes)) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LimitSteps.PRESETS.forEach { preset ->
                FilterChip(
                    selected = minutes == preset,
                    onClick = { onChange(preset) },
                    label = { Text(formatMinutes(preset)) },
                )
            }
        }
    }
}

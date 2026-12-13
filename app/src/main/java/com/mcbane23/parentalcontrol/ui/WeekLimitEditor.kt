package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.data.WeekLimit

/** Short day names, Monday first, as [WeekLimit] numbers them from 1. */
val DAY_NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

private val WEEKDAYS = (1..5).toSet()
private val WEEKEND = setOf(6, 7)

/**
 * A limit in a few words: "2 h every day", or the days grouped by limit, such as
 * "Mon–Fri 1 h · Sat–Sun 3 h". Runs of days next to each other are joined with a dash.
 */
object WeekSummary {
    fun of(limit: WeekLimit, none: String = "no limit"): String {
        val week = limit.week()
        if (week.distinct().size == 1) return week[0]?.let { "${formatMinutes(it)} every day" } ?: none
        // The limits in the order their first day comes in the week.
        return week.distinct().joinToString(" · ") { value ->
            val days = WeekLimit.DAYS.filter { week[it - 1] == value }
            "${dayRanges(days)} ${value?.let(::formatMinutes) ?: none}"
        }
    }

    /** "Mon–Fri", "Sat, Sun" is "Sat–Sun", "Mon, Wed". Days are 1 = Monday to 7 = Sunday. */
    fun dayRanges(days: List<Int>): String {
        val runs = mutableListOf<IntRange>()
        for (day in days.sorted()) {
            val last = runs.lastOrNull()
            if (last != null && last.last + 1 == day) runs[runs.size - 1] = last.first..day else runs += day..day
        }
        return runs.joinToString(", ") { run ->
            if (run.first == run.last) DAY_NAMES[run.first - 1] else "${DAY_NAMES[run.first - 1]}–${DAY_NAMES[run.last - 1]}"
        }
    }
}

/**
 * What [WeekLimitEditor] is editing: one limit for every day, or seven of them.
 *
 * @param fallback the limit offered where there was none yet
 * @param allowNoLimit whether a single day can be left without a limit
 */
@Stable
class WeekLimitState(initial: WeekLimit, private val fallback: Int, val allowNoLimit: Boolean) {
    var perDay by mutableStateOf(initial.varies)
        private set
    var same by mutableStateOf(initial.minutes ?: fallback)
    var week by mutableStateOf(
        if (initial.minutes == null) List(7) { fallback } else initial.week().map { it ?: if (allowNoLimit) null else fallback },
    )
        private set

    /** The days the picker changes, 1 = Monday. The weekend to start with, the usual reason for this. */
    var selected by mutableStateOf(WEEKEND)

    fun usePerDay(on: Boolean) {
        if (on == perDay) return
        if (on) {
            week = List(7) { same }
        } else {
            same = WeekLimit.of(week).minutes ?: fallback
        }
        perDay = on
    }

    /** Sets the limit of every selected day; null for none. */
    fun setSelected(minutes: Int?) {
        week = week.mapIndexed { i, old -> if (i + 1 in selected) minutes else old }
    }

    fun toggle(day: Int) {
        selected = if (day in selected) selected - day else selected + day
    }

    fun result(): WeekLimit = if (perDay) WeekLimit.of(week) else WeekLimit(same)
}

@Composable
fun rememberWeekLimitState(initial: WeekLimit, fallback: Int, allowNoLimit: Boolean): WeekLimitState =
    remember { WeekLimitState(initial, fallback, allowNoLimit) }

/**
 * A daily limit that is either the same every day or set day by day, for instance longer at
 * the weekend. Days are ticked and the picker below sets all ticked days at once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeekLimitEditor(state: WeekLimitState, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !state.perDay, onClick = { state.usePerDay(false) }, label = { Text("Same every day") })
            FilterChip(selected = state.perDay, onClick = { state.usePerDay(true) }, label = { Text("By day") })
        }
        if (!state.perDay) {
            LimitPicker(state.same, onChange = { state.same = it })
            return@Column
        }
        Column {
            WeekLimit.DAYS.forEach { day ->
                val value = state.week[day - 1]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .toggleable(value = day in state.selected, role = Role.Checkbox, onValueChange = { state.toggle(day) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = day in state.selected, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp))
                    Text(DAY_NAMES[day - 1], style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(
                        value?.let(::formatMinutes) ?: "No limit",
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (day in state.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = state.selected == WEEKDAYS, onClick = { state.selected = WEEKDAYS }, label = { Text("Mon–Fri") })
            FilterChip(selected = state.selected == WEEKEND, onClick = { state.selected = WEEKEND }, label = { Text("Sat–Sun") })
            FilterChip(
                selected = state.selected.size == 7,
                onClick = { state.selected = WeekLimit.DAYS.toSet() },
                label = { Text("All days") },
            )
        }
        if (state.selected.isEmpty()) {
            Text(
                "Tick the days to change.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        val first = state.week[state.selected.min() - 1]
        Text(
            "Limit for ${WeekSummary.dayRanges(state.selected.toList())}",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 4.dp),
        )
        LimitPicker(first ?: 60, onChange = { state.setSelected(it) })
        if (state.allowNoLimit) {
            FilterChip(selected = first == null, onClick = { state.setSelected(null) }, label = { Text("No limit") })
        }
    }
}

package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mcbane23.parentalcontrol.data.DayUsage
import com.mcbane23.parentalcontrol.data.UsageHistory
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val LONG_DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.ENGLISH)

/** A week's tallest bar stands for at least this much, so a few minutes do not fill the chart. */
private const val MIN_SCALE_MS = 60 * 60_000L

/** Today's date as yyyy-MM-dd, kept up to date while the screen stays open over midnight. */
@Composable
fun rememberToday(): String {
    var today by remember { mutableStateOf(LocalDate.now().toString()) }
    LaunchedEffect(Unit) {
        while (true) {
            today = LocalDate.now().toString()
            delay(20_000)
        }
    }
    return today
}

/**
 * Time in all apps for each day of a week, with arrows to go back through the weeks that
 * are kept. A tap on a day lists the apps used on it.
 */
@Composable
fun HistoryCard(history: List<DayUsage>, today: String) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    // Null follows the last day of the page, which on the first page is today.
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val days = UsageHistory.page(history, today, page)
    val shown = days.firstOrNull { it.day == picked } ?: days.last()
    val scale = maxOf(days.maxOf { it.totalMs }, MIN_SCALE_MS)

    AppCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CardHeader(Icons.Filled.DateRange, "History") {
                IconButton(
                    onClick = { page += 1; picked = null },
                    enabled = page < UsageHistory.PAGES - 1,
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Earlier week") }
                IconButton(
                    onClick = { page -= 1; picked = null },
                    enabled = page > 0,
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Later week") }
            }
            Text(
                "${SHORT_DATE.format(LocalDate.parse(days.first().day))} to ${SHORT_DATE.format(LocalDate.parse(days.last().day))}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().height(132.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                days.forEach { day ->
                    DayBar(
                        day = day,
                        fraction = day.totalMs.toFloat() / scale,
                        selected = day.day == shown.day,
                        onClick = { picked = day.day },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            HorizontalDivider()
            DayDetails(shown, today)
            if (history.isEmpty()) {
                Text(
                    "No days recorded yet. Each day is added as the child's phone reports it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DayBar(day: DayUsage, fraction: Float, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val date = LocalDate.parse(day.day)
    val color = MaterialTheme.colorScheme.primary
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClickLabel = "Show ${LONG_DATE.format(date)}", onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
            // A used day always shows a sliver, however short it was.
            val height = if (day.totalMs > 0) fraction.coerceIn(0.03f, 1f) else 0f
            Box(
                Modifier
                    .fillMaxWidth(0.6f)
                    .fillMaxHeight(height)
                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp, bottomStart = 2.dp, bottomEnd = 2.dp))
                    .background(if (selected) color else color.copy(alpha = 0.35f)),
            )
        }
        val labelColor = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        val weight = if (selected) FontWeight.Bold else null
        Text(WEEKDAY.format(date), style = MaterialTheme.typography.labelSmall, color = labelColor, fontWeight = weight, maxLines = 1)
        Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.labelSmall, color = labelColor, fontWeight = weight)
    }
}

/** The total of one day and the apps used on it for a minute or more. */
@Composable
private fun DayDetails(day: DayUsage, today: String) {
    val apps = day.apps.filter { it.usedTodayMs >= 60_000 }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (day.day == today) "Today" else LONG_DATE.format(LocalDate.parse(day.day)),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (day.totalMs >= 60_000) formatDuration(day.totalMs) else "Not used",
                style = MaterialTheme.typography.titleSmall,
            )
        }
        apps.forEach { app ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.packageName, app.label, size = 24.dp, modifier = Modifier.padding(end = 10.dp))
                Text(
                    app.label,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatDuration(app.usedTodayMs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

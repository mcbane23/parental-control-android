package com.mcbane23.parentalcontrol.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Card
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The mood of a small coloured element: fine, brand blue, needs a look, or plain. */
enum class Tone { Good, Accent, Attention, Neutral }

@Composable
private fun Tone.container(): Color = when (this) {
    Tone.Good -> MaterialTheme.colorScheme.tertiaryContainer
    Tone.Accent -> MaterialTheme.colorScheme.primaryContainer
    Tone.Attention -> MaterialTheme.colorScheme.errorContainer
    Tone.Neutral -> MaterialTheme.colorScheme.surfaceVariant
}

@Composable
private fun Tone.content(): Color = when (this) {
    Tone.Good -> MaterialTheme.colorScheme.onTertiaryContainer
    Tone.Accent -> MaterialTheme.colorScheme.onPrimaryContainer
    Tone.Attention -> MaterialTheme.colorScheme.onErrorContainer
    Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** An icon on a round tinted background. */
@Composable
fun IconBubble(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tone: Tone = Tone.Accent,
    size: Dp = 40.dp,
) {
    Box(
        modifier = modifier.size(size).background(tone.container(), MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tone.content(), modifier = Modifier.size(size * 0.55f))
    }
}

/**
 * A person's or app's first letter on a tinted background. People are drawn in a circle
 * ([CircleShape]), apps in the default rounded square, so the two never look alike.
 */
@Composable
fun Avatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    shape: Shape = MaterialTheme.shapes.small,
    tone: Tone = Tone.Accent,
) {
    Box(
        modifier = modifier.size(size).background(tone.container(), shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().firstOrNull()?.uppercase() ?: "?",
            color = tone.content(),
            style = if (size >= 44.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
        )
    }
}

/** A short status word in a pill. */
@Composable
fun StatusChip(text: String, tone: Tone, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, color = tone.container(), contentColor = tone.content(), shape = CircleShape) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** The small heading above a group of cards, with an optional action at the end of the line. */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier = modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        trailing()
    }
}

/** The icon and title that open a card, with an optional element at the end of the row. */
@Composable
fun CardHeader(
    icon: ImageVector,
    title: String,
    tone: Tone = Tone.Accent,
    trailing: @Composable () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconBubble(icon, tone = tone, size = 36.dp)
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        trailing()
    }
}

/** What a list shows while it has nothing in it. */
@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier) {
    AppCard(modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            IconBubble(icon, tone = Tone.Neutral, size = 48.dp)
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                body,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** A ring that fills as time is used up, and turns red when the limit is reached. */
@Composable
fun UsageRing(
    fraction: Float,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    /** What the middle says; the share used, as a percentage, when not given. */
    label: String? = null,
) {
    val shown = fraction.coerceIn(0f, 1f)
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { shown },
            modifier = Modifier.fillMaxSize(),
            color = if (shown >= 1f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            strokeWidth = RING_STROKE,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round,
        )
        val text = label ?: "${(shown * 100).toInt()}%"
        val base = if (size >= 96.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge
        // The text stays on one line inside the stroke: a long time, a large font setting or
        // another language makes it smaller rather than spill over the ring.
        val room = with(LocalDensity.current) { (size - RING_STROKE * 2 - 16.dp).roundToPx() }
        val measurer = rememberTextMeasurer()
        val style = remember(text, base, room, measurer) { fittingStyle(measurer, text, base, room) }
        Text(text, style = style, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
    }
}

private val RING_STROKE = 10.dp

/** [base] made smaller, step by step, until [text] is at most [maxWidth] pixels wide on one line. */
private fun fittingStyle(measurer: TextMeasurer, text: String, base: TextStyle, maxWidth: Int): TextStyle {
    var style = base
    var size = base.fontSize.value
    while (size > 9f && measurer.measure(text, style, maxLines = 1, softWrap = false).size.width > maxWidth) {
        size -= 1f
        style = style.copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp)
    }
    return style
}

/** A thin bar for the same purpose as [UsageRing]. */
@Composable
fun UsageBar(fraction: Float, modifier: Modifier = Modifier) {
    val shown = fraction.coerceIn(0f, 1f)
    LinearProgressIndicator(
        progress = { shown },
        modifier = modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
        color = if (shown >= 1f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.surfaceVariant,
        strokeCap = StrokeCap.Butt,
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** A white (or dark) round card without an outline. Pass [onClick] to make the whole card a button. */
@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(containerColor = containerColor)
    val shape = MaterialTheme.shapes.large
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            enabled = enabled,
            shape = shape,
            colors = colors,
            content = content,
        )
    } else {
        Card(modifier = modifier.fillMaxWidth(), shape = shape, colors = colors, content = content)
    }
}

/** A round button with one icon, on the card colour so it stands out from the ground. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
) {
    Surface(
        onClick = onClick,
        // 48dp: the smallest touch target Android recommends.
        modifier = modifier.size(48.dp),
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * The title at the top of a screen, straight on the ground colour. It keeps clear of the
 * status bar itself, so the screen below must not add status bar padding of its own.
 */
@Composable
fun AppHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onBack != null) {
            RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onClick = onBack)
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = if (onBack != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

/** One entry of [PillTabs]. */
data class PillTab(val icon: ImageVector, val label: String)

/**
 * The tabs at the bottom of a screen, as one floating pill. Every tab shows its icon with
 * its name under it, so none has to be guessed from the icon; the chosen one is filled.
 *
 * @param selected the index of the chosen tab, or -1 when the screen shows none of them
 */
@Composable
fun PillTabs(tabs: List<PillTab>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier.padding(6.dp).height(56.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tabs.forEachIndexed { index, tab ->
                    val on = index == selected
                    Surface(
                        onClick = { onSelect(index) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        shape = CircleShape,
                        color = if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            // The label below names the tab, so the icon needs no description of its own.
                            Icon(tab.icon, contentDescription = null, modifier = Modifier.size(22.dp))
                            Text(
                                tab.label,
                                modifier = Modifier.padding(top = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** From this width a screen shows two columns. It covers the Galaxy Tab in both orientations. */
private val TwoPaneMinWidth = 720.dp

/**
 * A screen made of a fixed header and two groups of scrolling items. Phones show the groups
 * in one column; tablets and wide windows show them side by side.
 *
 * @param footer stays at the bottom, below the scrolling items: the place for tabs
 * @param paneKey when this changes the lists start again from the top, as on another tab
 */
@Composable
fun AdaptivePanes(
    header: @Composable () -> Unit,
    first: LazyListScope.() -> Unit,
    second: LazyListScope.() -> Unit,
    footer: @Composable () -> Unit = {},
    paneKey: Any? = null,
) {
    val gap = Arrangement.spacedBy(12.dp)
    val edges = PaddingValues(top = 12.dp, bottom = 24.dp)
    Column(Modifier.fillMaxSize()) {
        header()
        key(paneKey) {
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                if (maxWidth >= TwoPaneMinWidth) {
                    Row(
                        modifier = Modifier.widthIn(max = 1100.dp).fillMaxSize().padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = gap,
                            contentPadding = edges,
                            content = first,
                        )
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            verticalArrangement = gap,
                            contentPadding = edges,
                            content = second,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.widthIn(max = 600.dp).fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = gap,
                        contentPadding = edges,
                    ) {
                        first()
                        second()
                    }
                }
            }
        }
        footer()
    }
}

/**
 * Asks before something is removed that cannot be brought back with one tap. [title] names
 * exactly what goes, such as "Delete the zone School?", and [confirm] repeats the action.
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirm, color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

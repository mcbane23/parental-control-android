package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.ui.formatDuration
import com.mcbane23.parentalcontrol.ui.formatDurationChild
import com.mcbane23.parentalcontrol.ui.formatDurationCompact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    private fun min(m: Long) = m * 60_000L

    @Test
    fun compactTimesStayShortForTheRing() {
        assertEquals("<1 min", formatDurationCompact(30_000L))
        assertEquals("45 min", formatDurationCompact(min(45)))
        assertEquals("2 h", formatDurationCompact(min(120)))
        assertEquals("1h 20m", formatDurationCompact(min(80)))
        listOf(0L, 30_000L, min(9), min(59), min(61), min(599), min(1439)).forEach {
            assertTrue(formatDurationCompact(it).length <= 7)
        }
    }

    @Test
    fun underAMinuteIsShortInBothLanguages() {
        assertEquals("Under 1 min", formatDuration(30_000L))
        assertEquals("Manje od 1 min", formatDurationChild(30_000L, serbian = true))
        assertEquals("1 h 20 min", formatDuration(min(80)))
    }
}

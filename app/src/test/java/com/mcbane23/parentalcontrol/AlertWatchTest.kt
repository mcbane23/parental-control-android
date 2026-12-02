package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AlertMessages
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.AlertWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertWatchTest {
    private val hour = 3_600_000L

    @Test
    fun onlyAlertsNewerThanTheLastShownAreFresh() {
        // Newest first, as the repository delivers them.
        val alerts = listOf(
            Alert(AlertType.DATA_ON, 3000),
            Alert(AlertType.DATA_OFF, 2000),
            Alert(AlertType.PIN_WRONG, 1000),
        )
        assertEquals(listOf(alerts[1], alerts[0]), AlertWatch.fresh(alerts, 1000))
        assertTrue(AlertWatch.fresh(alerts, 3000).isEmpty())
        assertTrue(AlertWatch.fresh(emptyList(), 0).isEmpty())
    }

    @Test
    fun aLongBacklogIsCutToTheLatest() {
        val alerts = (1..20L).map { Alert(AlertType.SETTINGS_BLOCKED, it) }
        val fresh = AlertWatch.fresh(alerts, 0)
        assertEquals(AlertWatch.MAX_AT_ONCE, fresh.size)
        assertEquals(20L, fresh.last().timeMillis)
    }

    @Test
    fun silenceIsReportedOncePerSilence() {
        val now = 100 * hour
        val lastSeen = now - 2 * hour
        assertTrue(AlertWatch.isNewSilence(lastSeen, now, notifiedForMillis = 0))
        assertFalse(AlertWatch.isNewSilence(lastSeen, now, notifiedForMillis = lastSeen))
        // Heard from recently, or never heard from at all.
        assertFalse(AlertWatch.isNewSilence(now - 10 * 60_000, now, 0))
        assertFalse(AlertWatch.isNewSilence(0, now, 0))
        // It reported again and then went quiet a second time.
        assertTrue(AlertWatch.isNewSilence(now - 90 * 60_000, now, notifiedForMillis = lastSeen))
    }

    @Test
    fun aFreshAlertHasNoAgeAndALateOneSaysHowOld() {
        val now = 10_000_000L
        val fresh = AlertMessages.alert(AlertType.DATA_OFF, "Leo", now - 60_000, now)
        assertEquals("Leo: mobile data was cut off", fresh.title)
        assertFalse(fresh.body.contains("ago"))
        val late = AlertMessages.alert(AlertType.DATA_OFF, "Leo", now - 2 * hour, now)
        assertTrue(late.body.endsWith("This happened 2 hours ago."))
    }

    @Test
    fun everyAlertTypeHasItsOwnTextAndAMissingNameStillReads() {
        val titles = AlertType.entries.map { AlertMessages.alert(it, "", 0, 0).title }
        assertEquals(titles.size, titles.toSet().size)
        assertTrue(titles.all { it.startsWith("Child phone: ") })
        assertTrue(AlertMessages.unreachable("Mia", hour).body.contains("1 hour ago"))
    }

    @Test
    fun agesAreRoundedToMinutesHoursAndDays() {
        assertEquals("25 minutes ago", AlertMessages.ago(25 * 60_000))
        assertEquals("1 hour ago", AlertMessages.ago(hour))
        assertEquals("5 hours ago", AlertMessages.ago(5 * hour))
        assertEquals("1 day ago", AlertMessages.ago(24 * hour))
        assertEquals("3 days ago", AlertMessages.ago(72 * hour))
    }
}

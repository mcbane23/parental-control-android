package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.ChildNotification
import com.mcbane23.parentalcontrol.data.NotificationApps
import com.mcbane23.parentalcontrol.data.NotificationLog
import com.mcbane23.parentalcontrol.data.PushSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationLogTest {
    private fun note(pkg: String, title: String, text: String, at: Long) =
        ChildNotification(pkg, pkg.substringAfterLast('.'), title, text, at)

    @Test
    fun textIsOneLineAndCutToLength() {
        assertEquals("Hello there", NotificationLog.clean("  Hello\n\n there ", 80))
        assertEquals("", NotificationLog.clean(null, 80))
        val long = NotificationLog.clean("x".repeat(500), NotificationLog.MAX_TEXT)
        assertEquals(NotificationLog.MAX_TEXT, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun switchedOffAppsAndEmptyNotificationsAreNotKept() {
        val list = listOf(note("a.chat", "Emma", "Hi", 1000))
        assertSame(list, NotificationLog.add(list, note("b.game", "Reward", "Come back", 2000), muted = setOf("b.game")))
        assertSame(list, NotificationLog.add(list, note("b.game", "", "", 2000), muted = emptySet()))
        assertEquals(2, NotificationLog.add(list, note("b.game", "Reward", "", 2000), muted = emptySet()).size)
    }

    @Test
    fun theSameWordsFromTheSameAppCountOnceForAWhile() {
        val first = note("a.chat", "Emma", "Hi", 1000)
        val list = listOf(first)
        assertSame(list, NotificationLog.add(list, first.copy(timeMillis = 5000), emptySet()))
        // Another text, another app, or the same words much later are new.
        assertEquals(2, NotificationLog.add(list, first.copy(text = "Hi again", timeMillis = 5000), emptySet()).size)
        assertEquals(2, NotificationLog.add(list, first.copy(packageName = "b.chat", timeMillis = 5000), emptySet()).size)
        assertEquals(2, NotificationLog.add(list, first.copy(timeMillis = 1000 + NotificationLog.REPEAT_MS), emptySet()).size)
    }

    @Test
    fun onlyTheLatestAreKept() {
        var list = emptyList<ChildNotification>()
        for (i in 1..NotificationLog.MAX + 10L) list = NotificationLog.add(list, note("a.chat", "n$i", "", i), emptySet())
        assertEquals(NotificationLog.MAX, list.size)
        assertEquals("n11", list.first().title)
        assertEquals("n${NotificationLog.MAX + 10}", list.last().title)
    }

    @Test
    fun switchingAnAppOffHidesWhatItSent() {
        val list = listOf(note("a.chat", "Emma", "Hi", 1), note("b.game", "Reward", "", 2))
        assertSame(list, NotificationLog.visible(list, emptySet()))
        assertEquals(listOf(list[0]), NotificationLog.visible(list, setOf("b.game")))
    }

    @Test
    fun aParentIsToldOnlyAboutWhatIsNewAndNotAboutABacklog() {
        // Newest first, as the repository delivers them.
        val list = (20 downTo 1L).map { note("a.chat", "n$it", "", it * 1000) }
        assertTrue(NotificationLog.fresh(list, 20_000).isEmpty())
        assertEquals(listOf("n19", "n20"), NotificationLog.fresh(list, 18_000).map { it.title })
        val backlog = NotificationLog.fresh(list, 0)
        assertEquals(NotificationLog.MAX_AT_ONCE, backlog.size)
        assertEquals("n20", backlog.last().title)
    }

    @Test
    fun theParentsNotificationNamesChildAndApp() {
        val item = ChildNotification("com.whatsapp", "WhatsApp", "Emma", "Hi", 0)
        assertEquals("Mia · WhatsApp", NotificationLog.parentText("Mia", item).title)
        assertEquals("Emma: Hi", NotificationLog.parentText("Mia", item).body)
        assertEquals("Hi", NotificationLog.parentText("Mia", item.copy(title = "")).body)
        assertEquals("Emma", NotificationLog.parentText("Mia", item.copy(text = "")).body)
        assertEquals("Child phone · com.whatsapp", NotificationLog.parentText("", item.copy(appLabel = "")).title)
    }

    @Test
    fun appListHasSwitchedOffAppsFirstThenSenders() {
        val list = listOf(
            note("a.chat", "Emma", "Hi", 3),
            note("a.chat", "Emma", "There?", 2),
            ChildNotification("c.hidden", "Hidden", "x", "", 1),
        )
        val apps = NotificationApps.list(list, muted = setOf("d.gone", "b.game"), installed = mapOf("b.game" to "Game", "a.chat" to "Chat", "e.maps" to "Maps"))
        assertEquals(listOf("d.gone", "b.game", "a.chat", "c.hidden", "e.maps"), apps.map { it.packageName })
        assertEquals(listOf(0, 0, 2, 1, 0), apps.map { it.count })
        assertEquals(setOf("d.gone", "b.game"), apps.filter { it.muted }.map { it.packageName }.toSet())
        // The name the phone gave with the notification wins, a package without a name shows as itself.
        assertEquals("chat", apps[2].label)
        assertEquals("d.gone", apps[0].label)
    }

    @Test
    fun theSwitchForChildNotificationsCountsAsNotificationsOn() {
        assertFalse(PushSettings().enabled)
        assertTrue(PushSettings(childNotifications = true).enabled)
    }

    @Test
    fun aRingingPhoneCountsButACallInProgressDoesNot() {
        fun call(category: String? = "call", type: Int = 0, dialer: Boolean = false, ongoing: Boolean = true, timer: Boolean = false) =
            NotificationLog.isIncomingCall(category, type, dialer, ongoing, timer)
        assertTrue(call(type = 1, timer = true))
        assertTrue(call(type = 3))
        assertFalse(call(type = 2))
        // Without call style: a call notification, or the phone app's ongoing one, with no timer.
        assertTrue(call())
        assertFalse(call(timer = true))
        assertTrue(call(category = null, dialer = true))
        assertFalse(call(category = null, dialer = true, timer = true))
        assertFalse(call(category = null, dialer = false))
        assertFalse(call(category = "msg", dialer = false))
    }

    @Test
    fun theCallerIsReadFromTheInCallScreenWithoutItsLabels() {
        assertEquals(
            "Mama · 064 123 4567",
            NotificationLog.callerFromScreen(listOf("Dolazni poziv", "SIM 1", "Mama", "064 123 4567", "Odbij", "Odgovori", "Poruka")),
        )
        assertEquals("Simona", NotificationLog.callerFromScreen(listOf("Incoming call", "Simona", "Decline", "Answer")))
        assertEquals(null, NotificationLog.callerFromScreen(listOf("Incoming call", "12:45", "Answer", "Decline")))
        assertEquals(null, NotificationLog.callerFromScreen(emptyList()))
    }

    @Test
    fun anIncomingCallScreenOffersToAnswerAndToDecline() {
        assertTrue(NotificationLog.isIncomingCallScreen(listOf("Mama", "Dolazni poziv", "Odgovori", "Odbij")))
        assertTrue(NotificationLog.isIncomingCallScreen(listOf("Incoming call", "Mama", "Answer", "Decline")))
        // A call in progress or the call log is not a ring.
        assertFalse(NotificationLog.isIncomingCallScreen(listOf("Mama", "00:42", "End call", "Mute")))
        assertFalse(NotificationLog.isIncomingCallScreen(listOf("Recents", "Mama", "Incoming call", "Dolazni poziv")))
    }

    @Test
    fun theSameNotificationPutUpAgainIsNotNew() {
        val warning = NotificationLog.Shown("Large mobile data use", "You used 2 GB", 0, 0)
        assertFalse(NotificationLog.isRepost(null, warning))
        assertTrue(NotificationLog.isRepost(warning, warning.copy()))
        assertFalse(NotificationLog.isRepost(warning, warning.copy(text = "You used 3 GB")))
        assertFalse(NotificationLog.isNewMessage(warning, warning))
    }

    @Test
    fun aSecondChatMessageWithTheSameWordsIsKept() {
        val first = NotificationLog.Shown("Emma", "ok", 1, 1000)
        val second = first.copy(messages = 2, lastMessageAt = 5000)
        assertFalse(NotificationLog.isRepost(first, second))
        assertTrue(NotificationLog.isNewMessage(first, second))
        assertTrue(NotificationLog.isNewMessage(null, first))
        val list = listOf(note("a.chat", "Emma", "ok", 1000))
        assertEquals(1, NotificationLog.add(list, note("a.chat", "Emma", "ok", 5000), emptySet()).size)
        assertEquals(2, NotificationLog.add(list, note("a.chat", "Emma", "ok", 5000), emptySet(), newMessage = true).size)
    }
}

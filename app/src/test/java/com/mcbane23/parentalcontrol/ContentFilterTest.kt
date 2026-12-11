package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AlertLog
import com.mcbane23.parentalcontrol.data.AlertMessages
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.ContentFilter
import com.mcbane23.parentalcontrol.data.ContentThrottle
import com.mcbane23.parentalcontrol.data.ImageVerdict
import com.mcbane23.parentalcontrol.data.WordMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentFilterTest {

    @Test
    fun textIsMadePlainLatinWithoutAccents() {
        assertEquals("ubicu se", ContentFilter.normalize("Ubiću se!!"))
        assertEquals("ubicu se", ContentFilter.normalize("УБИЋУ СЕ"))
        assertEquals("djavo dzak sum", ContentFilter.normalize("Đavo џак шум"))
        assertEquals("sex porn", ContentFilter.normalize("s3x p0rn"))
        // Plain numbers stay numbers.
        assertEquals("100 2024", ContentFilter.normalize("100 2024"))
    }

    @Test
    fun wordsMatchWholeWordsAndStarsMatchLongerOnes() {
        val matcher = WordMatcher(listOf("seks", "porn*", "kill myself"))
        assertNotNull(matcher.find("Gledaj SEKS video"))
        assertNull(matcher.find("seksi haljina"))
        assertEquals("porn*", matcher.find("najbolji pornići")?.word)
        assertNull(matcher.find("sporno pitanje"))
        assertNotNull(matcher.find("I want to kill   myself"))
        assertNull(matcher.find("kill the dragon myself"))
        assertNull(matcher.find(""))
    }

    @Test
    fun theSuggestedListCatchesSerbianInEitherAlphabetAndLeavesCommonWordsAlone() {
        val matcher = WordMatcher(ContentFilter.DEFAULT_WORDS)
        assertNotNull(matcher.find("Ubiću se ako ovo ne prođe"))
        assertNotNull(matcher.find("Најбоља кладионица у граду"))
        assertNotNull(matcher.find("Gde da nabavim kokain"))
        assertNull(matcher.find("Idem u drogeriju po šampon"))
        assertNull(matcher.find("Heroina ove priče je hrabra"))
        assertNull(matcher.find("Seksi haljina na popustu"))
        assertNull(matcher.find("Domaći iz matematike za sutra"))
    }

    @Test
    fun theExcerptShowsTheTextAroundTheWord() {
        val long = "a ".repeat(200) + "ovde je kokain na prodaju " + "b ".repeat(200)
        val match = WordMatcher(listOf("kokain")).find(long)
        assertNotNull(match)
        assertTrue(match!!.excerpt.contains("kokain"))
        assertTrue(match.excerpt.length <= ContentFilter.MAX_EXCERPT + 2)
        assertEquals("short text with kokain", WordMatcher(listOf("kokain")).find("short text\nwith kokain")?.excerpt)
    }

    @Test
    fun wordsTypedByAParentAreCleanedUp() {
        assertEquals("kocka*", ContentFilter.cleanWord("  Kocka* "))
        assertNull(ContentFilter.cleanWord("ab"))
        assertNull(ContentFilter.cleanWord("**"))
        val list = ContentFilter.withWord(listOf("kocka*"), "KOCKA*")
        assertEquals(listOf("kocka*"), list)
        assertEquals(listOf("kocka*", "tiktok izazov"), ContentFilter.withWord(list, "TikTok   izazov"))
    }

    @Test
    fun onlyPornAndHentaiCountAndOneUnsureLookIsNotEnough() {
        val swimwear = floatArrayOf(0.01f, 0.01f, 0.2f, 0.08f, 0.7f)
        assertEquals(0.09f, ImageVerdict.score(swimwear), 0.001f)
        val porn = floatArrayOf(0f, 0.05f, 0.03f, 0.9f, 0.02f)
        assertTrue(ImageVerdict.flag(ImageVerdict.score(porn), null))
        assertFalse(ImageVerdict.flag(0.7f, null))
        assertFalse(ImageVerdict.flag(0.7f, 0.2f))
        assertTrue(ImageVerdict.flag(0.7f, 0.65f))
    }

    @Test
    fun theSameThingIsReportedOnceInAWhileAndNotTooOften() {
        val throttle = ContentThrottle(repeatMs = 1_000, perHour = 3)
        assertTrue(throttle.allow("a", 0))
        assertFalse(throttle.allow("a", 500))
        assertTrue(throttle.allow("b", 500))
        assertTrue(throttle.allow("a", 1_500))
        // Three in this hour already.
        assertFalse(throttle.allow("c", 2_000))
        assertTrue(throttle.allow("c", 3_600_001))
    }

    @Test
    fun contentAlertsKeepTheirDetailsOnThePhone() {
        val word = Alert(AlertType.CONTENT_WORD, 5, app = "Chrome", word = "porn*", excerpt = "free | porn; videos")
        val image = Alert(AlertType.CONTENT_IMAGE, 6, app = "Telegram", score = 91, image = "flagged-2")
        val back = AlertLog.decode(AlertLog.encode(listOf(word, image, Alert(AlertType.PIN_USED, 7))))
        assertEquals(word.copy(excerpt = "free porn videos"), back[0])
        assertEquals(image, back[1])
        assertEquals(Alert(AlertType.PIN_USED, 7), back[2])
    }

    @Test
    fun contentAlertsReadWell() {
        val word = AlertMessages.alert(
            Alert(AlertType.CONTENT_WORD, 0, app = "Chrome", word = "porn*", excerpt = "free porn videos"),
            "Mia",
            0,
        )
        assertEquals("Mia: flagged word in Chrome", word.title)
        assertEquals("\"porn\" appeared in Chrome: “free porn videos”.", word.body)
        val image = AlertMessages.alert(Alert(AlertType.CONTENT_IMAGE, 0, app = "Telegram", score = 93), "Mia", 0)
        assertEquals("Mia: possible adult image in Telegram", image.title)
        assertTrue(image.body.contains("93% sure"))
    }

    @Test
    fun picturesTakeTurnsInAFewSlots() {
        assertEquals("flagged-0", com.mcbane23.parentalcontrol.data.FlaggedPictures.slotId(0))
        assertEquals("flagged-4", com.mcbane23.parentalcontrol.data.FlaggedPictures.slotId(4))
        assertEquals("flagged-0", com.mcbane23.parentalcontrol.data.FlaggedPictures.slotId(5))
    }
}

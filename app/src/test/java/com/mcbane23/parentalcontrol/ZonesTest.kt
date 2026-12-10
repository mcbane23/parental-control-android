package com.mcbane23.parentalcontrol

import com.mcbane23.parentalcontrol.data.Alert
import com.mcbane23.parentalcontrol.data.AlertLog
import com.mcbane23.parentalcontrol.data.AlertMessages
import com.mcbane23.parentalcontrol.data.AlertType
import com.mcbane23.parentalcontrol.data.Demo
import com.mcbane23.parentalcontrol.data.Zone
import com.mcbane23.parentalcontrol.data.ZoneState
import com.mcbane23.parentalcontrol.data.ZoneTracker
import com.mcbane23.parentalcontrol.data.Zones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZonesTest {
    private val home = Zone("z1", "Home", 44.8000, 20.4600, 150)

    /** A point this many metres north of the centre of [home]. */
    private fun north(meters: Double) = home.latitude + meters / 111_195.0

    private fun step(states: Map<String, ZoneState>, metersAway: Double, accuracy: Float? = 15f) =
        ZoneTracker.update(listOf(home), states, north(metersAway), home.longitude, accuracy)

    @Test
    fun aPositionIsInTheNearestZoneThatContainsIt() {
        val yard = Zone("z2", "Yard", north(100.0), home.longitude, 100)
        assertEquals(home, Zones.at(listOf(home, yard), north(20.0), home.longitude))
        assertEquals(yard, Zones.at(listOf(home, yard), north(90.0), home.longitude))
        assertEquals(null, Zones.at(listOf(home, yard), north(500.0), home.longitude))
        assertEquals(null, Zones.at(emptyList(), home.latitude, home.longitude))
    }

    @Test
    fun distanceIsCloseToTheRealOne() {
        assertEquals(0.0, Zones.distanceMeters(44.8, 20.46, 44.8, 20.46), 0.001)
        assertEquals(500.0, Zones.distanceMeters(home.latitude, home.longitude, north(500.0), home.longitude), 1.0)
        // Belgrade to Novi Sad is about 70 km.
        assertEquals(70_000.0, Zones.distanceMeters(44.8125, 20.4612, 45.2671, 19.8335), 2_000.0)
    }

    @Test
    fun theFirstPositionSetsTheStateWithoutAnAlert() {
        val inside = step(emptyMap(), 20.0)
        assertTrue(inside.events.isEmpty())
        assertEquals(ZoneState(inside = true), inside.states[home.shapeKey])
        val outside = step(emptyMap(), 900.0)
        assertTrue(outside.events.isEmpty())
        assertEquals(ZoneState(inside = false), outside.states[home.shapeKey])
    }

    @Test
    fun leavingNeedsTwoPositionsInARow() {
        var update = step(emptyMap(), 20.0)
        update = step(update.states, 400.0)
        assertTrue(update.events.isEmpty())
        assertTrue(update.needsConfirmation)
        update = step(update.states, 420.0)
        assertEquals(1, update.events.size)
        assertFalse(update.events[0].entered)
        assertFalse(update.needsConfirmation)

        update = step(update.states, 30.0)
        assertTrue(update.events.isEmpty())
        update = step(update.states, 10.0)
        assertTrue(update.events.single().entered)
    }

    @Test
    fun oneJumpOutAndBackRaisesNothing() {
        var update = step(emptyMap(), 20.0)
        update = step(update.states, 600.0)
        update = step(update.states, 25.0)
        assertTrue(update.events.isEmpty())
        assertEquals(ZoneState(inside = true), update.states[home.shapeKey])
        // The count starts again, so a later single jump does not complete the old one.
        update = step(update.states, 600.0)
        assertTrue(update.events.isEmpty())
    }

    @Test
    fun theEdgeAndVaguePositionsChangeNothing() {
        var update = step(emptyMap(), 20.0)
        // Just outside the circle, but within the margin.
        repeat(3) { update = step(update.states, 170.0) }
        assertTrue(update.events.isEmpty())
        // 300 m away but only known to 400 m: could still be inside.
        repeat(3) { update = step(update.states, 300.0, accuracy = 400f) }
        assertTrue(update.events.isEmpty())

        var outside = step(emptyMap(), 900.0)
        // "At the centre", give or take a kilometre, is not an arrival.
        repeat(3) { outside = step(outside.states, 0.0, accuracy = 1000f) }
        assertTrue(outside.events.isEmpty())
        assertEquals(ZoneState(inside = false), outside.states[home.shapeKey])
    }

    @Test
    fun aMovedOrRemovedZoneStartsOver() {
        val inside = step(emptyMap(), 20.0)
        val moved = home.copy(latitude = north(2000.0))
        var update = ZoneTracker.update(listOf(moved), inside.states, home.latitude, home.longitude, 15f)
        update = ZoneTracker.update(listOf(moved), update.states, home.latitude, home.longitude, 15f)
        assertTrue(update.events.isEmpty())
        assertEquals(setOf(moved.shapeKey), update.states.keys)
        assertTrue(ZoneTracker.update(emptyList(), update.states, 0.0, 0.0, null).states.isEmpty())
    }

    @Test
    fun statesSurviveBeingStored() {
        val states = mapOf(home.shapeKey to ZoneState(true, 1), "z2@1.0,-2.5,300" to ZoneState(false))
        assertEquals(states, ZoneTracker.decode(ZoneTracker.encode(states)))
        assertTrue(ZoneTracker.decode("").isEmpty())
        assertTrue(ZoneTracker.decode("broken;|1|0").isEmpty())
    }

    @Test
    fun zoneAlertsKeepTheirZoneName() {
        val list = listOf(Alert(AlertType.ZONE_EXIT, 5, "Grandma; and | co"), Alert(AlertType.PIN_USED, 7))
        val back = AlertLog.decode(AlertLog.encode(list))
        assertEquals("Grandma and co", back[0].zone)
        assertEquals(Alert(AlertType.PIN_USED, 7), back[1])

        val text = AlertMessages.alert(AlertType.ZONE_ENTER, "Mia", 0, 0, "School")
        assertEquals("Mia: arrived at School", text.title)
        assertEquals("Mia: left a zone", AlertMessages.alert(AlertType.ZONE_EXIT, "Mia", 0, 0).title)
    }

    @Test
    fun demoZonesCanBeAddedChangedAndAreValid() {
        val zones = Demo.children(1_800_000_000_000L, "2027-01-15").first().zones
        assertTrue(zones.isNotEmpty())
        assertTrue(zones.all { it.radiusMeters in Zones.MIN_RADIUS..Zones.MAX_RADIUS && it.name.isNotBlank() })
        val added = Demo.withZone(zones, Zone("", "Pool", 51.5, -0.17, 100))
        assertEquals(zones.size + 1, added.size)
        assertEquals(added.size, added.map { it.id }.toSet().size)
        val renamed = Demo.withZone(added, added.last().copy(name = "Swimming"))
        assertEquals(added.size, renamed.size)
        assertEquals("Swimming", renamed.last().name)
    }

    @Test
    fun aSharedZoneGoesOnEveryPhoneAndUnsharingKeepsItOnlyHere() {
        val school = Zone("s", "School", 51.5, -0.17, 200)
        val all = mapOf("a" to listOf(school), "b" to emptyList(), "c" to emptyList<Zone>())
        val home = Zone("h", "Home", 51.51, -0.17, 150, shared = true)
        val spread = Zones.spread(all, "a", home)
        assertEquals(listOf(school, home), spread.changes["a"])
        assertEquals(listOf(home), spread.changes["b"])
        assertEquals(listOf(home), spread.changes["c"])
        assertTrue(spread.full.isEmpty())

        val after = all.mapValues { (uid, zones) -> spread.changes[uid] ?: zones }
        val moved = home.copy(radiusMeters = 300)
        assertEquals(listOf(moved), Zones.spread(after, "b", moved).changes["c"])

        val unshared = Zones.spread(after, "b", home.copy(shared = false))
        assertEquals(listOf(home.copy(shared = false)), unshared.changes["b"])
        assertEquals(listOf(school), unshared.changes["a"])
        assertEquals(emptyList<Zone>(), unshared.changes["c"])
    }

    @Test
    fun aFullPhoneIsSkippedAndNamed() {
        val many = (1..Zones.MAX_ZONES).map { Zone("z$it", "Z$it", 51.5, -0.17, 100) }
        val home = Zone("h", "Home", 51.51, -0.17, 150, shared = true)
        val spread = Zones.spread(mapOf("a" to emptyList(), "b" to many), "a", home)
        assertEquals(listOf("b"), spread.full)
        assertEquals(null, spread.changes["b"])
    }

    @Test
    fun deletingASharedZoneRemovesItEverywhereButAPlainOneOnlyHere() {
        val home = Zone("h", "Home", 51.51, -0.17, 150, shared = true)
        val school = Zone("s", "School", 51.5, -0.17, 200)
        val all = mapOf("a" to listOf(home, school), "b" to listOf(home))
        assertEquals(mapOf("a" to listOf(school), "b" to emptyList<Zone>()), Zones.removal(all, "a", "h"))
        assertEquals(mapOf("a" to listOf(home)), Zones.removal(all, "a", "s"))
        assertEquals(listOf(home), Zones.sharedOf(all.values))
    }
}

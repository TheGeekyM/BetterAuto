package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.NavRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

/** The route strip: marks placed by distance, close ones grouped, traffic cut to what is ahead. Invented places. */
class RouteStripLayoutTest {
    private fun mark(alongM: Double, kind: StripMarkKind = StripMarkKind.CAMERA) = StripMark(kind, alongM, "")

    @Test
    fun positionsFromTheCarToTheDestination() {
        assertEquals(0f, RouteStripLayout.position(1000.0, 1000.0, 11_000.0)!!, 1e-6f)
        assertEquals(0.5f, RouteStripLayout.position(6000.0, 1000.0, 11_000.0)!!, 1e-6f)
        assertEquals(1f, RouteStripLayout.position(11_000.0, 1000.0, 11_000.0)!!, 1e-6f)
        // Behind the car, or past the end: not on the strip
        assertNull(RouteStripLayout.position(500.0, 1000.0, 11_000.0))
        assertNull(RouteStripLayout.position(12_000.0, 1000.0, 11_000.0))
    }

    @Test
    fun closeMarksAreOneGroup() {
        // On a 400 px strip over 10 km a 40 px target is 1 km
        val groups = RouteStripLayout.groups(listOf(mark(2000.0), mark(2500.0), mark(6000.0, StripMarkKind.FUEL)), 0.0, 10_000.0, 400f, 40f)
        assertEquals(2, groups.size)
        assertEquals(2, groups[0].marks.size)
        assertEquals(0.225f, groups[0].position, 1e-6f)
        assertEquals(StripMarkKind.FUEL, groups[1].kind)
    }

    @Test
    fun aGroupShowsItsMostImportantKind() {
        val g = RouteStripLayout.groups(listOf(mark(2000.0), mark(2100.0, StripMarkKind.MOSQUE), mark(2200.0, StripMarkKind.STOP)), 0.0, 10_000.0, 400f, 40f)
        assertEquals(1, g.size)
        assertEquals(StripMarkKind.STOP, g[0].kind)
    }

    @Test
    fun marksPassedLeaveTheStrip() {
        val g = RouteStripLayout.groups(listOf(mark(2000.0), mark(8000.0)), 5000.0, 10_000.0, 400f, 40f)
        assertEquals(1, g.size)
        assertEquals(0.6f, g[0].position, 1e-6f)
    }

    @Test
    fun trafficCutToWhatIsAhead() {
        val spans = RouteStripLayout.traffic(listOf(AlongSpan(0.0, 3000.0, jam = true), AlongSpan(4000.0, 6000.0, jam = false)), 2000.0, 12_000.0)
        assertEquals(2, spans.size)
        assertEquals(0f, spans[0].from, 1e-6f)
        assertEquals(0.1f, spans[0].to, 1e-6f)
        assertEquals(0.2f, spans[1].from, 1e-6f)
    }

    @Test
    fun placesOnTheWayOnly() {
        // A straight route north, 0.02 degrees (about 2.2 km)
        val route = NavRoute(doubleArrayOf(30.0, 31.0, 30.01, 31.0, 30.02, 31.0), emptyList(), 2224.0, 200.0)
        val near = Destination("Near", null, 30.01, 31.001) // ~100 m off
        val far = Destination("Far", null, 30.01, 31.02) // ~2 km off
        val marks = RouteStripLayout.onRoute(listOf(far, near), route, StripMarkKind.FUEL)
        assertEquals(listOf("Near"), marks.map { it.name })
        assertEquals(1112.0, marks[0].alongM, 5.0)
        assertEquals("Near", RouteStripLayout.nextAhead(marks, 500.0)?.name)
        assertNull(RouteStripLayout.nextAhead(marks, 1500.0))
    }

    @Test
    fun aPrayerNearBeforeAndJustAfter() {
        val now = ZonedDateTime.parse("2026-01-10T12:00:00Z")
        assertTrue(prayerNear(now, now.plusMinutes(30), now.minusHours(3)))
        assertFalse(prayerNear(now, now.plusMinutes(90), now.minusHours(3)))
        assertTrue(prayerNear(now, now.plusHours(3), now.minusMinutes(10)))
        assertFalse(prayerNear(now, null, null))
    }
}

class RouteStripCamerasTest {
    @Test
    fun camerasOnTheRouteOnly() {
        val route = NavRoute(doubleArrayOf(30.0, 31.0, 30.02, 31.0), emptyList(), 2224.0, 200.0)
        val marks = RouteStripLayout.cameras(route, listOf(30.01 to 31.0001, 30.01 to 31.01, 35.0 to 31.0))
        assertEquals(1, marks.size)
        assertEquals(StripMarkKind.CAMERA, marks[0].kind)
        assertEquals(1112.0, marks[0].alongM, 5.0)
    }
}

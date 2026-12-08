package com.simoneluconi.betterauto.map.roads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

/**
 * Roads stacked or side by side, as on Cairo's flyovers (6th October Bridge over the streets it crosses, the Ring Road
 * beside its service roads): the road network, not the GPS's few metres, decides which one the car is on.
 */
class StackedRoadsTest {
    private val lat0 = 30.05
    private val lon0 = 31.24
    private val mLat = 111_195.0
    private val mLon = 111_195.0 * cos(Math.toRadians(lat0))

    private fun lat(north: Double) = lat0 + north / mLat
    private fun lon(east: Double) = lon0 + east / mLon

    private fun junction(id: String, east: Double, north: Double) = Junction(id, lat(north), lon(east))

    /** A straight road from (e1, n1) to (e2, n2), in metres from the origin. */
    private fun road(
        id: String, roadClass: String, e1: Double, n1: Double, e2: Double, n2: Double,
        junctions: List<Junction>, level: Int = 0, link: Boolean = false,
    ) = RoadSegment(
        id, null, emptyList(), roadClass, doubleArrayOf(lat(n1), lon(e1), lat(n2), lon(e2)), emptyList(),
        junctions = junctions,
        levels = if (level != 0) listOf(LevelRule(level)) else emptyList(),
        flags = if (level > 0) listOf(FlagRule(setOf(RoadSegment.BRIDGE))) else emptyList(),
        subclass = if (link) "link" else null,
    )

    // The flyover, 1.2 km east at level 1, joined to the rest only at its ends
    private val flyover = road("bridge", "trunk", 0.0, 0.0, 1200.0, 0.0, listOf(junction("b0", 0.0, 0.0), junction("b1", 1200.0, 0.0)), level = 1)
    // The service road beside and under its edge, 12 m to the south, with its own junctions
    private val service = road(
        "service", "service", 0.0, -12.0, 1200.0, -12.0,
        listOf(junction("s0", 0.0, -12.0), junction("s-cross", 600.0, -12.0), junction("s1", 1200.0, -12.0)),
    )
    // A street crossing under the flyover, joined to the service road only
    private val cross = road("cross", "primary", 600.0, -300.0, 600.0, 300.0, listOf(junction("c0", 600.0, -300.0), junction("s-cross", 600.0, -12.0)))

    private fun driveAlongFlyover(matcher: RoadMatcher, events: MutableList<String> = ArrayList()): List<String?> {
        val rnd = Random(11)
        val seen = ArrayList<String?>()
        // On the flyover from its ramp, then along it at 70 km/h with the GPS pulled 10 m toward the service road
        for (i in 0..3) seen += matcher.match(listOf(flyover, service, cross), lat(0.0), lon(5.0 + i * 20), 90f, 4f, 19.5f)?.segment?.id
        for (i in 4..58) {
            val east = 5.0 + i * 20
            val north = -10.0 + rnd.nextGaussian() * 2.5
            seen += matcher.match(listOf(flyover, service, cross), lat(north), lon(east), 90f + rnd.nextGaussian().toFloat() * 3, 8f, 19.5f)?.segment?.id
            matcher.event?.let { events += it }
        }
        return seen
    }

    @Test
    fun aFlyoverDoesNotFlipToTheServiceRoadUnderIt() {
        val events = ArrayList<String>()
        val seen = driveAlongFlyover(RoadMatcher(), events)
        assertTrue("flipped: $seen", seen.all { it == "bridge" })
        // The log says once why, without a place
        assertEquals(1, events.size)
        assertTrue(events[0], events[0].startsWith("Map: kept the trunk road at level 1: a service road") && events[0].contains("another level"))
    }

    @Test
    fun aWrongFirstGuessMidFlyoverIsPutRight() {
        // Matching starts mid-flyover (a map just opened) with two fixes pulled onto the service road, then clean ones
        val matcher = RoadMatcher()
        val roads = listOf(flyover, service, cross)
        for (i in 0..1) matcher.match(roads, lat(-12.0), lon(100.0 + i * 20), 90f, 8f, 19.5f)
        val seen = (2..31).map { i -> matcher.match(roads, lat(0.0), lon(100.0 + i * 20), 90f, 5f, 19.5f)?.segment?.id }
        assertEquals("bridge", seen.last())
        // And held there afterwards
        assertTrue(seen.takeLast(25).all { it == "bridge" })
    }

    @Test
    fun aWrongRoadSettledByMistakeIsLeftInTheEnd() {
        // Five bad fixes settle the service road; clean ones on the flyover then win after a while, not at once
        val matcher = RoadMatcher()
        val roads = listOf(flyover, service, cross)
        for (i in 0..4) matcher.match(roads, lat(-12.0), lon(100.0 + i * 15), 90f, 8f, 19.5f)
        val seen = (5..50).map { i -> matcher.match(roads, lat(0.0), lon(100.0 + i * 15), 90f, 5f, 19.5f)?.segment?.id }
        assertEquals("bridge", seen.last())
    }

    @Test
    fun withoutJunctionDataTheSameDriveWouldFlip() {
        // The same track on roads with no network data (the matcher as it was): the GPS alone takes the car off
        // the flyover, which is what the junctions prevent
        fun strip(r: RoadSegment) = RoadSegment(r.id, r.name, r.refs, r.roadClass, r.points, r.limits)
        val matcher = RoadMatcher()
        val rnd = Random(11)
        val roads = listOf(strip(flyover), strip(service), strip(cross))
        val seen = ArrayList<String?>()
        for (i in 0..3) seen += matcher.match(roads, lat(0.0), lon(5.0 + i * 20), 90f, 4f, null)?.segment?.id
        for (i in 4..58) {
            val north = -10.0 + rnd.nextGaussian() * 2.5
            seen += matcher.match(roads, lat(north), lon(5.0 + i * 20), 90f + rnd.nextGaussian().toFloat() * 3, 8f, null)?.segment?.id
        }
        assertTrue(seen.any { it == "service" })
    }

    @Test
    fun theRampOffTheExpresswayIsTaken() {
        // An elevated motorway with a ramp leaving it at a junction 600 m along, 7 degrees to the right
        val motorway = road(
            "motorway", "motorway", 0.0, 0.0, 1500.0, 0.0,
            listOf(junction("m0", 0.0, 0.0), junction("exit", 600.0, 0.0), junction("m1", 1500.0, 0.0)), level = 1,
        )
        val angle = Math.toRadians(7.0)
        val rampEnd = 600.0 + 400 * cos(angle) to -400 * sin(angle)
        val ramp = road("ramp", "motorway", 600.0, 0.0, rampEnd.first, rampEnd.second, listOf(junction("exit", 600.0, 0.0), junction("r1", rampEnd.first, rampEnd.second)), link = true)
        val service = road("service", "service", 0.0, -8.0, 1500.0, -8.0, listOf(junction("x0", 0.0, -8.0), junction("x1", 1500.0, -8.0)))
        val roads = listOf(motorway, ramp, service)
        val matcher = RoadMatcher()
        val rnd = Random(5)
        // Along the motorway to the junction
        for (i in 0..29) {
            val m = matcher.match(roads, lat(rnd.nextGaussian() * 2), lon(i * 20.0), 90f, 5f, 22f)
            assertEquals("motorway", m?.segment?.id)
        }
        // Then down the ramp: every second 20 m further along it
        val on = ArrayList<String?>()
        var switchedAt = -1.0
        for (i in 1..18) {
            val d = i * 20.0
            val east = 600.0 + d * cos(angle)
            val north = -d * sin(angle) + rnd.nextGaussian() * 2
            val m = matcher.match(roads, lat(north), lon(east), (90 + 7 + rnd.nextGaussian() * 2).toFloat(), 5f, 18f)
            on += m?.segment?.id
            if (switchedAt < 0 && m?.segment?.id == "ramp") {
                switchedAt = d
                assertNotNull(matcher.reason)
                assertTrue(matcher.reason!!.contains("junction"))
            }
        }
        assertTrue("never took the ramp: $on", switchedAt > 0)
        assertTrue("took the ramp only after $switchedAt m", switchedAt <= 160.0)
        // And stays on it
        assertTrue(on.dropWhile { it != "ramp" }.all { it == "ramp" })
    }

    @Test
    fun aMissingJunctionDoesNotKeepTheCarOnTheWrongRoadForever() {
        // The data misses where the car left: a parallel road 30 m away, the GPS clearly on it for good
        val main = road("main", "primary", 0.0, 0.0, 1000.0, 0.0, listOf(junction("a", 0.0, 0.0), junction("b", 1000.0, 0.0)))
        val other = road("other", "primary", 0.0, -30.0, 1000.0, -30.0, listOf(junction("c", 0.0, -30.0), junction("d", 1000.0, -30.0)))
        val matcher = RoadMatcher()
        for (i in 0..5) assertEquals("main", matcher.match(listOf(main, other), lat(0.0), lon(10.0 + i * 15), 90f, 5f, 15f)?.segment?.id)
        val seen = (6..20).map { i -> matcher.match(listOf(main, other), lat(-30.0), lon(10.0 + i * 15), 90f, 5f, 15f)?.segment?.id }
        assertEquals("other", seen.last())
    }

    @Test
    fun theOtherCarriagewayOfAOneWayPairIsNotTaken() {
        // A dual carriageway (26th July corridor): two one-way roads 12 m apart, the car going east on the southern one
        val east = RoadSegment("east", null, emptyList(), "primary", doubleArrayOf(lat(-6.0), lon(0.0), lat(-6.0), lon(1000.0)), emptyList(), oneWay = TravelDirection.FORWARD)
        val west = RoadSegment("west", null, emptyList(), "primary", doubleArrayOf(lat(6.0), lon(1000.0), lat(6.0), lon(0.0)), emptyList(), oneWay = TravelDirection.FORWARD)
        // The GPS a little nearer the westbound one
        val m = RoadMatcher().match(listOf(east, west), lat(2.0), lon(500.0), 90f, 5f, 14f)
        assertEquals("east", m?.segment?.id)
    }

    @Test
    fun aTunnelPredictionGoesOnAtTheJunctionOntoTheRoadAhead() {
        // A road ending at a junction where it goes on straight east, with a side street to the north
        val a = road("a", "primary", 0.0, 0.0, 300.0, 0.0, listOf(junction("j0", 0.0, 0.0), junction("j", 300.0, 0.0)))
        val b = road("b", "primary", 300.0, 0.0, 800.0, 0.0, listOf(junction("j", 300.0, 0.0), junction("j2", 800.0, 0.0)))
        val side = road("side", "residential", 300.0, 0.0, 300.0, 400.0, listOf(junction("j", 300.0, 0.0), junction("j3", 300.0, 400.0)))
        val p = RoadPath.advance(listOf(a, b, side), a, lat(0.0), lon(200.0), 90.0, 250.0)!!
        assertEquals(lat(0.0), p.latitude, 1e-6)
        assertEquals(lon(450.0), p.longitude, 2e-5)
        assertEquals(90.0, p.bearing, 1.0)
        // The car already turning left (a gyroscope says so): the side street
        val q = RoadPath.advance(listOf(a, b, side), a, lat(0.0), lon(280.0), 30.0, 120.0)!!
        assertEquals(lon(300.0), q.longitude, 2e-5)
        assertEquals(lat(100.0), q.latitude, 2e-5)
    }
}

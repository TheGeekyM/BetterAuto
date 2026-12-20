package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.map.cameras.SpeedCamera
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.nav.TrafficSegment
import com.simoneluconi.betterauto.map.nav.TrafficSpeed
import com.simoneluconi.betterauto.map.nav.TrafficStretch
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the map draws along the route: its GeoJSON, the traffic, the flow's arrowheads, the camera's look ahead, the cameras. */
class RouteDrawingTest {
    private val north = NavRoute(doubleArrayOf(30.0, 31.0, 30.01, 31.0, 30.02, 31.0), emptyList(), 2224.0, 200.0)

    @Test
    fun lineIsLongitudeFirst() {
        val feature = JSONObject(lineGeoJson(doubleArrayOf(30.0, 31.0, 30.5, 31.5)))
        val first = feature.getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals(31.0, first.getDouble(0), 0.0)
        assertEquals(30.0, first.getDouble(1), 0.0)
    }

    @Test
    fun trafficKeepsItsLevel() {
        val route = NavRoute(
            north.points, emptyList(), 2224.0, 200.0,
            traffic = listOf(TrafficStretch(doubleArrayOf(30.0, 31.0, 30.01, 31.0), jam = true), TrafficStretch(doubleArrayOf(30.01, 31.0, 30.02, 31.0), jam = false)),
        )
        val pieces = trafficPieces(route)
        assertEquals(listOf(TrafficLevel.JAM, TrafficLevel.SLOW), pieces.map { it.level })
        val features = JSONObject(trafficGeoJson(pieces)).getJSONArray("features")
        assertEquals("jam", features.getJSONObject(0).getJSONObject("properties").getString("level"))
        assertEquals("slow", features.getJSONObject(1).getJSONObject("properties").getString("level"))
    }

    @Test
    fun segmentsAheadOnlyAndNormalLeftBlue() {
        val route = NavRoute(
            north.points, emptyList(), 2224.0, 200.0,
            trafficSegments = listOf(
                TrafficSegment(0.0, 500.0, TrafficSpeed.JAM),
                TrafficSegment(500.0, 1500.0, TrafficSpeed.NORMAL),
                TrafficSegment(1500.0, 2224.0, TrafficSpeed.SLOW),
            ),
        )
        // From the start: the jam and the slow stretch, the normal one drawn by the route itself
        assertEquals(listOf(TrafficLevel.JAM, TrafficLevel.SLOW), trafficPieces(route).map { it.level })
        // Past the jam it is gone; a stretch the car is in starts where the car is
        val ahead = trafficPieces(route, alongM = 1800.0)
        assertEquals(listOf(TrafficLevel.SLOW), ahead.map { it.level })
        assertEquals(30.0 + 1800.0 / 111_195.0, ahead[0].points[0], 1e-4)
    }

    @Test
    fun aStretchOfOnePointIsLeftOut() {
        val features = JSONObject(trafficGeoJson(listOf(TrafficPiece(doubleArrayOf(30.0, 31.0), TrafficLevel.JAM)))).getJSONArray("features")
        assertEquals(0, features.length())
    }

    @Test
    fun flowChevronsPointAlongTheRoute() {
        // Going north: tips every 100 m from 50 m on, each arm 5 m behind its tip and 5 m to one side
        val arrows = JSONObject(flowChevrons(north, 0.0, 300.0, 100.0, 50.0, 5.0)).getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(3, arrows.length())
        val arrow = arrows.getJSONArray(0)
        val tip = arrow.getJSONArray(1)
        assertEquals(31.0, tip.getDouble(0), 1e-9)
        assertEquals(30.0 + 50.0 / 111_320.0, tip.getDouble(1), 1e-5)
        for (k in listOf(0, 2)) {
            val end = arrow.getJSONArray(k)
            assertEquals(-5.0, (end.getDouble(1) - tip.getDouble(1)) * 111_320.0, 0.05)
            assertEquals(5.0, Math.abs(end.getDouble(0) - tip.getDouble(0)) * 111_320.0 * Math.cos(Math.toRadians(30.0)), 0.05)
        }
        // Nothing past the route's end, nothing on an empty stretch
        assertEquals(0, JSONObject(flowChevrons(north, 5_000.0, 6_000.0, 100.0, 0.0, 5.0)).getJSONObject("geometry").getJSONArray("coordinates").length())
    }

    @Test
    fun headingUpLooksAheadAtTheTop() {
        val padding = lookAheadPadding(1000, 600, 0.35, headingUp = true, bearing = 90f)
        assertEquals(listOf(0.0, 210.0, 0.0, 0.0), padding.toList())
    }

    @Test
    fun northUpLooksTheWayTheCarGoes() {
        // Going east: the car moves left, the room on the right
        val east = lookAheadPadding(1000, 600, 0.25, headingUp = false, bearing = 92f)
        assertEquals(0.0, east[0], 1e-6)
        assertEquals(250.0, east[2], 1e-6)
        assertEquals(0.0, east[1], 1e-6)
        // Going south-west: room at the bottom and on the left
        val southWest = lookAheadPadding(1000, 600, 0.25, headingUp = false, bearing = 225f)
        assertTrue(southWest[0] > 0 && southWest[3] > 0 && southWest[1] == 0.0 && southWest[2] == 0.0)
        // Not moving yet: the car in the middle
        assertEquals(listOf(0.0, 0.0, 0.0, 0.0), lookAheadPadding(1000, 600, 0.25, headingUp = false, bearing = null).toList())
    }

    @Test
    fun bearingSectorsWrapAround() {
        assertEquals(0, bearingSector(359f))
        assertEquals(0, bearingSector(10f))
        assertEquals(2, bearingSector(95f))
        assertEquals(null, bearingSector(null))
    }

    @Test
    fun camerasOnlyAlongTheRouteAhead() {
        val onRoute = SpeedCamera(1, 30.015, 31.0002, 80, null)
        val beside = SpeedCamera(2, 30.015, 31.01, 80, null)
        val behind = SpeedCamera(3, 30.001, 31.0, 80, null)
        val shown = camerasToShow(listOf(onRoute, beside, behind), north, alongM = 900.0)
        assertEquals(listOf(1L), shown.map { it.id })
        // Without a route, every camera near the car
        assertEquals(3, camerasToShow(listOf(onRoute, beside, behind), null, 0.0).size)
    }

    @Test
    fun destinationMarkerDropsThenRingPulses() {
        val point = JSONObject(pointGeoJson(30.0, 31.0)).getJSONArray("features").getJSONObject(0)
        assertEquals(31.0, point.getJSONObject("geometry").getJSONArray("coordinates").getDouble(0), 0.0)
        // Falls from above, lands, hops once, then stays on the spot
        assertTrue(markerDrop(0) > markerDrop(MARKER_DROP_MS / 2))
        assertTrue(markerDrop(MARKER_DROP_MS * 85 / 100) > 0f)
        assertEquals(0f, markerDrop(MARKER_DROP_MS), 0f)
        assertEquals(0f, markerDrop(60_000), 0f)
        // The ring grows and fades, then starts again
        val (r0, a0) = markerPulse(0)
        val (r1, a1) = markerPulse(MARKER_PULSE_MS - 1)
        assertTrue(r1 > r0 && a1 < a0)
        assertEquals(markerPulse(0), markerPulse(MARKER_PULSE_MS))
    }

    @Test
    fun alternativeLabelSitsWhereItLeavesTheRoute() {
        // Both start and end together; the other one bulges east in the middle
        val main = doubleArrayOf(30.0, 31.0, 30.01, 31.0, 30.02, 31.0)
        val alt = doubleArrayOf(30.0, 31.0, 30.01, 31.02, 30.02, 31.0)
        assertEquals(30.01 to 31.02, divergencePoint(alt, main, step = 1))
    }
}

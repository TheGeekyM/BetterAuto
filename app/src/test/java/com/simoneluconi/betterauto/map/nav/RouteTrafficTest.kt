package com.simoneluconi.betterauto.map.nav

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTrafficTest {
    // North 111 m, then east 157 m and 79 m: the route's whole line is the two steps' lines joined
    private val steps = """"legs":[{"steps":[
          {"staticDuration":"20s","polyline":{"encodedPolyline":"_atqG_y|u@gE?"},
           "navigationInstruction":{"maneuver":"DEPART","instructions":"Head north"}},
          {"staticDuration":"40s","polyline":{"encodedPolyline":"ggtqG_y|u@?oK?gE"},
           "navigationInstruction":{"maneuver":"TURN_RIGHT","instructions":"Turn right onto Corso Italia"}}
        ]LEG}]"""

    private fun answer(routeAdvisory: String, legAdvisory: String = "") = """
        {"routes":[{"distanceMeters":348,"duration":"90s","polyline":{"encodedPolyline":"_atqG_y|u@gE??oK?gE"},
          $routeAdvisory
          ${steps.replace("LEG", legAdvisory)}}]}
    """.trimIndent()

    // The first interval has no start index: proto3's JSON leaves a zero out
    private val intervals = """[{"endPolylinePointIndex":1,"speed":"NORMAL"},
        {"startPolylinePointIndex":1,"endPolylinePointIndex":2,"speed":"SLOW"},
        {"startPolylinePointIndex":2,"endPolylinePointIndex":3,"speed":"TRAFFIC_JAM"}]"""

    @Test
    fun speedReadingIntervalsBecomeStretchesInMetres() {
        val route = GoogleRoutes.parse(answer(""""travelAdvisory":{"speedReadingIntervals":$intervals},"""))!!
        val segments = route.trafficSegments
        assertEquals(listOf(TrafficSpeed.NORMAL, TrafficSpeed.SLOW, TrafficSpeed.JAM), segments.map { it.speed })
        val c = route.cumulative
        // Google's points are ours here: the ends fall on our points
        assertEquals(0.0, segments[0].fromM, 0.5)
        assertEquals(c[1], segments[0].toM, 0.5)
        assertEquals(c[1], segments[1].fromM, 0.5)
        assertEquals(c[2], segments[1].toM, 0.5)
        assertEquals(c[3], segments[2].toM, 0.5)
        assertEquals(TrafficSpeed.SLOW, RouteTraffic.at(route, c[1] + 10))
        assertNull(RouteTraffic.at(route, c[3] + 10))
        // The old stretches for the map stay: slow and jammed only
        assertEquals(listOf(false, true), route.traffic.map { it.jam })
        // Kept through the stop names put on the maneuvers
        assertEquals(3, route.withManeuvers(route.maneuvers).trafficSegments.size)
    }

    @Test
    fun legIntervalsWhenTheRouteHasNone() {
        val leg = ""","travelAdvisory":{"speedReadingIntervals":[{"startPolylinePointIndex":1,"endPolylinePointIndex":3,"speed":"TRAFFIC_JAM"}]},
            "polyline":{"encodedPolyline":"_atqG_y|u@gE??oK?gE"}"""
        val route = GoogleRoutes.parse(answer("", leg))!!
        assertEquals(1, route.trafficSegments.size)
        val jam = route.trafficSegments[0]
        assertEquals(TrafficSpeed.JAM, jam.speed)
        assertEquals(route.cumulative[1], jam.fromM, 0.5)
        assertEquals(route.cumulative[3], jam.toM, 0.5)
    }

    @Test
    fun noIntervalsNoStretches() {
        assertTrue(GoogleRoutes.parse(answer(""))!!.trafficSegments.isEmpty())
    }

    @Test
    fun geoJsonLinesAreLongitudeLatitude() {
        val route = GoogleRoutes.parse(answer(""""travelAdvisory":{"speedReadingIntervals":$intervals},"""))!!
        val features = JSONObject(RouteTraffic.geoJson(route)).getJSONArray("features")
        assertEquals(3, features.length())
        val first = features.getJSONObject(0)
        assertEquals("NORMAL", first.getJSONObject("properties").getString("speed"))
        val start = first.getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals(9.0, start.getDouble(0), 1e-6)
        assertEquals(45.0, start.getDouble(1), 1e-6)
        // From the second point on, the first stretch is behind
        assertEquals(2, JSONObject(RouteTraffic.geoJson(route, route.cumulative[1] + 1)).getJSONArray("features").length())
    }
}

package com.simoneluconi.betterauto.map.cameras

import com.simoneluconi.betterauto.map.GeoBox
import com.simoneluconi.betterauto.map.nav.Maneuver
import com.simoneluconi.betterauto.map.nav.ManeuverKind
import com.simoneluconi.betterauto.map.nav.NavRoute
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedCameraTest {
    // Overpass's answer to the query: tagged nodes, an enforcement relation, then its members bare ("out skel")
    private val answer = """
        {"version":0.6,"generator":"Overpass API","elements":[
          {"type":"node","id":1,"lat":30.0,"lon":31.0,"tags":{"highway":"speed_camera","maxspeed":"80"}},
          {"type":"node","id":2,"lat":30.1,"lon":31.1,"tags":{"highway":"speed_camera","direction":"W"}},
          {"type":"node","id":3,"lat":30.2,"lon":31.2,"tags":{"highway":"speed_camera","maxspeed":"EG:urban"}},
          {"type":"relation","id":9,"members":[{"type":"node","ref":10,"role":"device"},{"type":"node","ref":11,"role":"from"}],
           "tags":{"type":"enforcement","enforcement":"maxspeed","maxspeed":"50"}},
          {"type":"node","id":1,"lat":30.0,"lon":31.0},
          {"type":"node","id":10,"lat":30.3,"lon":31.3},
          {"type":"node","id":11,"lat":30.299,"lon":31.3}
        ]}
    """.trimIndent()

    @Test
    fun readsNodesAndEnforcementRelations() {
        val cameras = Overpass.parse(answer)!!.associateBy { it.id }
        assertEquals(4, cameras.size)
        assertEquals(80, cameras[1L]!!.maxspeedKmh)
        // The bare copy of node 1 does not hide its tags
        assertEquals(30.0, cameras[1L]!!.latitude, 0.0)
        assertEquals(270f, cameras[2L]!!.directionDeg!!, 0f)
        assertNull(cameras[3L]!!.maxspeedKmh)
        // The relation's device, with its limit, facing the way from its "from" member (north)
        val device = cameras[10L]!!
        assertEquals(50, device.maxspeedKmh)
        assertEquals(0f, device.directionDeg!!, 1f)
    }

    @Test
    fun errorsAreNoAnswer() {
        assertNull(Overpass.parse("<html>Too many requests</html>"))
        assertNull(Overpass.parse("""{"elements":[],"remark":"runtime error: Query timed out"}"""))
        assertEquals(0, Overpass.parse("""{"elements":[]}""")!!.size)
    }

    @Test
    fun limitsAndDirections() {
        assertEquals(60, Overpass.maxspeedOf("60"))
        assertEquals(90, Overpass.maxspeedOf("90 km/h"))
        assertEquals(80, Overpass.maxspeedOf("50 mph"))
        assertNull(Overpass.maxspeedOf("none"))
        assertNull(Overpass.maxspeedOf(""))
        assertEquals(185f, Overpass.directionOf("185")!!, 0f)
        assertEquals(22.5f, Overpass.directionOf("nne")!!, 0f)
        assertNull(Overpass.directionOf("forward"))
    }

    @Test
    fun oneQueryForEveryBox() {
        val q = Overpass.query(listOf(GeoBox(22.0, 24.7, 31.7, 36.9)), 90)
        assertTrue(q.startsWith("[out:json][timeout:90];"))
        assertTrue(q.contains("node[\"highway\"=\"speed_camera\"](22.0,24.7,31.7,36.9);"))
        assertTrue(q.endsWith("out body;>;out skel qt;"))
        // Both offline areas lie inside Egypt: the one box
        assertEquals(1, CameraStore.boxes().size)
    }

    @Test
    fun geoJsonPointsAreLongitudeLatitude() {
        val json = JSONObject(Overpass.geoJson(listOf(SpeedCamera(7, 30.0, 31.5, 60, null))))
        val feature = json.getJSONArray("features").getJSONObject(0)
        val point = feature.getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(31.5, point.getDouble(0), 0.0)
        assertEquals(30.0, point.getDouble(1), 0.0)
        assertEquals(60, feature.getJSONObject("properties").getInt("maxspeed"))
        assertFalse(feature.getJSONObject("properties").has("direction"))
    }

    // A road north from 30.0,31.0: 0.001 degrees of latitude is 111 m
    private val north = NavRoute(
        doubleArrayOf(30.0, 31.0, 30.003, 31.0, 30.006, 31.0, 30.01, 31.0),
        listOf(Maneuver(ManeuverKind.STRAIGHT, "", null, "", "", 0), Maneuver(ManeuverKind.ARRIVE, "", null, "", "", 3)),
        1110.0, 60.0,
    )

    private fun camera(id: Long, lat: Double, lon: Double, direction: Float? = null) = SpeedCamera(id, lat, lon, 80, direction)

    @Test
    fun onTheRouteAhead() {
        val cameras = listOf(
            // 333 m ahead, 10 m beside the road
            camera(1, 30.003, 31.0001),
            // Behind the car
            camera(2, 29.999, 31.0),
            // 100 m beside the road: another road
            camera(3, 30.002, 31.00104),
        )
        val (found, metres) = CameraGeometry.onRoute(north, 0.0, 30.0, 31.0, cameras)!!
        assertEquals(1L, found.id)
        assertEquals(333.0, metres, 3.0)
        // Further than 500 m along: not yet
        assertNull(CameraGeometry.onRoute(north, 0.0, 30.0, 31.0, listOf(camera(4, 30.0055, 31.0))))
        // Watching the traffic going south: not ours
        assertNull(CameraGeometry.onRoute(north, 0.0, 30.0, 31.0, listOf(camera(5, 30.003, 31.0, direction = 180f))))
        // Passed it
        assertNull(CameraGeometry.onRoute(north, 400.0, 30.0036, 31.0, cameras.take(1)))
    }

    @Test
    fun straightAheadWithoutARoute() {
        val ahead = camera(1, 30.004, 31.0001)
        val (found, metres) = CameraGeometry.byHeading(30.0, 31.0, 0f, listOf(ahead))!!
        assertEquals(1L, found.id)
        assertEquals(444.0, metres, 3.0)
        // Heading east, it is off to the left
        assertNull(CameraGeometry.byHeading(30.0, 31.0, 90f, listOf(ahead)))
        // Heading south, it is behind
        assertNull(CameraGeometry.byHeading(30.0, 31.0, 180f, listOf(ahead)))
        // The nearer of two
        assertEquals(2L, CameraGeometry.byHeading(30.0, 31.0, 0f, listOf(ahead, camera(2, 30.002, 31.0)))!!.first.id)
    }

    @Test
    fun aFewDegreesOffStillAhead() {
        val ahead = camera(1, 30.004, 31.0)
        // The GPS course 4 degrees off: 31 m aside at 444 m, within the widening allowance
        assertEquals(1L, CameraGeometry.byHeading(30.0, 31.0, 4f, listOf(ahead))!!.first.id)
        // 10 degrees off: another road
        assertNull(CameraGeometry.byHeading(30.0, 31.0, 10f, listOf(ahead)))
    }

    @Test
    fun alongTheRoadAhead() {
        // The road bends east after 222 m: the camera on it, 70 m east of the bend, is off the heading's line
        val road = doubleArrayOf(30.0, 31.0, 30.002, 31.0, 30.002, 31.003)
        val bend = camera(1, 30.002, 31.00073)
        assertNull(CameraGeometry.byHeading(30.0, 31.0, 0f, listOf(bend)))
        val (found, metres) = CameraGeometry.onLine(road, listOf(bend))!!
        assertEquals(1L, found.id)
        assertEquals(292.0, metres, 4.0)
    }

    @Test
    fun spokenDistance() {
        assertEquals(500, CameraWatch.rounded(480.0))
        assertEquals(250, CameraWatch.rounded(240.0))
        assertEquals(50, CameraWatch.rounded(10.0))
    }

    @Test
    fun refreshWeeklyOnWifi() {
        val day = 24 * 3_600_000L
        val long = Long.MAX_VALUE / 2
        assertTrue(CameraRefresh.due(null, unmetered = false, sinceTriedMs = long))
        assertFalse(CameraRefresh.due(3 * day, unmetered = true, sinceTriedMs = long))
        assertFalse(CameraRefresh.due(8 * day, unmetered = false, sinceTriedMs = long))
        assertTrue(CameraRefresh.due(8 * day, unmetered = true, sinceTriedMs = long))
        assertTrue(CameraRefresh.due(30 * day, unmetered = false, sinceTriedMs = long))
        // Just tried: not again
        assertFalse(CameraRefresh.due(null, unmetered = true, sinceTriedMs = 60_000L))
    }
}

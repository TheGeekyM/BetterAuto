package com.simoneluconi.betterauto.map.hazards

import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HazardTest {
    /** About 11 m per 0.0001° of latitude: a car going north 20 m every second. */
    private fun north(t: Long, m: Double, road: String? = "r1") = TrackPoint(t, 30.0 + m / 111_195.0, 31.0, 0f, road)

    @Test
    fun trackGivesThePositionSecondsBefore() {
        val track = TrackBuffer()
        for (s in 0..10) track.add(north(s * 1_000L, s * 20.0))
        // 2.5 s before the newest (10 s, 200 m): 150 m
        val p = track.at(7_500)!!
        assertEquals(150.0, distanceM(30.0, 31.0, p.latitude, p.longitude), 0.5)
        assertEquals(0f, p.bearing!!, 0f)
        assertEquals("r1", p.roadId)
        // Before the oldest kept: the oldest; after the newest: the newest
        assertEquals(0L, track.at(-5_000)!!.at)
        assertEquals(10_000L, track.at(20_000)!!.at)
    }

    @Test
    fun trackKeepsOnlyTheLastSecondsAndGoesForward() {
        val track = TrackBuffer(keepMs = 5_000)
        for (s in 0..20) track.add(north(s * 1_000L, s * 20.0))
        // Out of order: ignored
        track.add(north(3_000, 0.0))
        assertEquals(20_000L, track.newest!!.at)
        assertEquals(15_000L, track.at(0)!!.at)
        assertNull(TrackBuffer().at(0))
    }

    private fun hazard(id: Long, m: Double, heading: Float?, kind: HazardKind = HazardKind.BUMP, at: Long = 0) =
        RoadHazard(id, 30.0 + m / 111_195.0, 31.0, kind, heading, null, at)

    @Test
    fun aReportNearOneKnownTheSameWayMerges() {
        val (one, merged) = HazardRules.add(listOf(hazard(1, 0.0, 0f)), hazard(2, 20.0, 10f, HazardKind.POTHOLE, at = 5))
        assertTrue(merged)
        assertEquals(1, one.size)
        val h = one.single()
        assertEquals(1L, h.id)
        assertEquals(2, h.count)
        // The latest kind, the place between the two reports
        assertEquals(HazardKind.POTHOLE, h.kind)
        assertEquals(10.0, distanceM(30.0, 31.0, h.latitude, h.longitude), 0.5)
        assertEquals(5L, h.at)
    }

    @Test
    fun farAwayOrTheOtherWayIsANewOne() {
        // 30 m away
        assertFalse(HazardRules.add(listOf(hazard(1, 0.0, 0f)), hazard(2, 30.0, 0f)).second)
        // Same place, the other carriageway
        val (two, merged) = HazardRules.add(listOf(hazard(1, 0.0, 0f)), hazard(2, 5.0, 180f))
        assertFalse(merged)
        assertEquals(2, two.size)
        // No heading known: it counts both ways
        assertTrue(HazardRules.add(listOf(hazard(1, 0.0, null)), hazard(2, 5.0, 180f)).second)
    }

    @Test
    fun removalOnlyRightAfterTheWarning() {
        assertEquals(listOf(2L), HazardRules.remove(listOf(hazard(1, 0.0, 0f), hazard(2, 100.0, 0f)), 1).map { it.id })
        assertTrue(HazardRules.goneInTime(100_000, 108_000))
        // Begun while it was still being said
        assertTrue(HazardRules.goneInTime(100_000, 98_000))
        assertFalse(HazardRules.goneInTime(100_000, 111_000))
        assertFalse(HazardRules.goneInTime(null, 100_000))
    }

    @Test
    fun warnedAboutSixSecondsAhead() {
        assertEquals(100.0, HazardRules.warnDistance(5f), 0.0)
        assertEquals(6 * 30.0, HazardRules.warnDistance(30f), 0.001)
        assertEquals(300.0, HazardRules.warnDistance(60f), 0.0)
        assertEquals(100.0, HazardRules.warnDistance(null), 0.0)
    }

    @Test
    fun jsonRoundTrip() {
        val list = listOf(hazard(1, 0.0, 12.5f, HazardKind.POTHOLE, at = 123).copy(roadId = "abc", count = 3), hazard(2, 50.0, null))
        assertEquals(list, HazardJson.decode(HazardJson.encode(list)))
        assertEquals(emptyList<RoadHazard>(), HazardJson.decode("not json"))
    }

    // A straight road north from (30, 31), 1 km
    private val road = NavRoute(doubleArrayOf(30.0, 31.0, 30.0 + 1_000 / 111_195.0, 31.0), emptyList(), 1_000.0, 60.0)

    @Test
    fun hazardAheadOnTheRouteTheWayItWasReported() {
        val hazards = listOf(hazard(1, 200.0, 0f), hazard(2, 120.0, 180f))
        val found = HazardGeometry.ahead(hazards, 30.0, 31.0, 0f, road, 0.0, null, 250.0)!!
        // The one the other way is not ours
        assertEquals(1L, found.first.id)
        assertEquals(200.0, found.second, 1.0)
        // Beyond the warning distance: not yet
        assertNull(HazardGeometry.ahead(hazards, 30.0, 31.0, 0f, road, 0.0, null, 150.0))
        // Behind the car
        assertNull(HazardGeometry.ahead(listOf(hazard(3, 50.0, 0f)), 30.0 + 100 / 111_195.0, 31.0, 0f, road, 100.0, null, 300.0))
    }

    @Test
    fun hazardAheadAlongTheRoadOrTheHeading() {
        val line = doubleArrayOf(30.0, 31.0, 30.0 + 300 / 111_195.0, 31.0)
        assertEquals(1L, HazardGeometry.ahead(listOf(hazard(1, 150.0, 0f)), 30.0, 31.0, 0f, null, 0.0, line, 300.0)!!.first.id)
        // 50 m to the side of the road: another street
        val aside = RoadHazard(2, 30.0 + 150 / 111_195.0, 31.0 + 50 / 96_300.0, HazardKind.BUMP, 0f, null, 0)
        assertNull(HazardGeometry.ahead(listOf(aside), 30.0, 31.0, 0f, null, 0.0, line, 300.0))
        // No road known: by the heading; heading the other way, nothing
        assertEquals(1L, HazardGeometry.ahead(listOf(hazard(1, 150.0, 0f)), 30.0, 31.0, 0f, null, 0.0, null, 300.0)!!.first.id)
        assertNull(HazardGeometry.ahead(listOf(hazard(1, 150.0, 0f)), 30.0, 31.0, 180f, null, 0.0, null, 300.0))
        // No heading and no route: nothing
        assertNull(HazardGeometry.ahead(listOf(hazard(1, 150.0, 0f)), 30.0, 31.0, null, null, 0.0, line, 300.0))
    }

    @Test
    fun hazardsAlongTheRouteForTheStrip() {
        val marks = HazardGeometry.alongRoute(road, listOf(hazard(1, 600.0, 0f), hazard(2, 300.0, null), hazard(3, 400.0, 180f)))
        assertEquals(listOf(2L, 1L), marks.map { it.first.id })
        assertEquals(300.0, marks.first().second, 1.0)
    }

    private val parser = CommandParser(listOf("Ahmed Ali"))

    @Test
    fun reportedByVoice() {
        listOf("مطب", "مطب هنا", "فيه مطب", "في مطب كبير", "bump", "speed bump here", "there's a bump", "c'è un dosso", "سجل مطب")
            .forEach { assertEquals(it, VoiceCommand.ReportHazard(HazardKind.BUMP), parser.parse(it)) }
        listOf("حفرة", "حفره", "فيه حفرة", "حفرة هنا", "pothole", "there is a pothole", "c'è una buca", "report a pothole")
            .forEach { assertEquals(it, VoiceCommand.ReportHazard(HazardKind.POTHOLE), parser.parse(it)) }
        listOf("مفيش", "مافيش", "اتصلح", "مفيش مطب", "it's fixed", "non c'è più")
            .forEach { assertEquals(it, VoiceCommand.HazardGone, parser.parse(it)) }
    }

    @Test
    fun otherSentencesStayWhatTheyWere() {
        // A dismissal, a place, a call
        assertEquals(VoiceCommand.Cancel, parser.parse("مفيش حاجة"))
        assertNotEquals(VoiceCommand.ReportHazard(HazardKind.POTHOLE), parser.parse("take me to pothole cafe"))
        assertTrue(parser.parse("وديني مطب الحرية") is VoiceCommand.Navigate)
        assertNotEquals(VoiceCommand.ReportHazard(HazardKind.BUMP), parser.parse("شغل اغنية مطب"))
    }

    @Test
    fun reportedThroughClaude() {
        val r = { input: Map<String, Any?> -> CloudTools.result("navigate", input) { _, _ -> null } }
        assertEquals(CloudResult.Command(VoiceCommand.ReportHazard(HazardKind.POTHOLE)), r(mapOf("road_hazard" to "pothole")))
        assertEquals(CloudResult.Command(VoiceCommand.HazardGone), r(mapOf("road_hazard" to "gone")))
        assertEquals(CloudResult.Command(VoiceCommand.Navigate("Cairo")), r(mapOf("place" to "Cairo")))
    }
}

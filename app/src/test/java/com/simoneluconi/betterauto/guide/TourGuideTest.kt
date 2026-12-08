package com.simoneluconi.betterauto.guide

import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TourGuideTest {
    @After
    fun reset() {
        GuideMoment.toldAt = 0L
    }

    private fun poi(key: String, lat: Double, lon: Double, score: Int = 5, name: String = key) =
        Poi(key, name, emptyMap(), doubleArrayOf(lat, lon), "castle", null, emptyMap(), score)

    // Geometry: the car at 30.0, 31.0 heading north; 0.009° of latitude ≈ 1 km
    @Test
    fun aheadOnTheRightAndLeft() {
        val right = GuideGeometry.byHeading(30.0, 31.0, 0f, poi("r", 30.009, 31.004))!!
        assertEquals(Side.RIGHT, right.side)
        assertTrue(right.distanceM in 1_000.0..1_200.0)
        assertEquals(Side.LEFT, GuideGeometry.byHeading(30.0, 31.0, 0f, poi("l", 30.009, 30.996))!!.side)
        assertEquals(Side.AHEAD, GuideGeometry.byHeading(30.0, 31.0, 0f, poi("a", 30.012, 31.0))!!.side)
        // Heading east, the same landmark to the north is on the left
        assertEquals(Side.LEFT, GuideGeometry.byHeading(30.0, 31.0, 90f, poi("n", 30.005, 31.001))!!.side)
    }

    @Test
    fun behindOrTooFarIsOutOfReach() {
        assertNull(GuideGeometry.byHeading(30.0, 31.0, 0f, poi("behind", 29.995, 31.0)))
        assertNull(GuideGeometry.byHeading(30.0, 31.0, 0f, poi("far", 30.02, 31.0)))
        // Just abeam: still beside the car
        assertEquals(Side.RIGHT, GuideGeometry.byHeading(30.0, 31.0, 0f, poi("abeam", 30.0, 31.005))!!.side)
        // Prepared from farther
        assertNotNull(GuideGeometry.byHeading(30.0, 31.0, 0f, poi("far", 30.02, 31.0), GuideGeometry.PREPARE_M))
    }

    @Test
    fun aLongLandmarkCountsWhereverItIsNearest() {
        // A bridge whose first segment is far away, another one ahead
        val bridge = Poi("Q1", "Bridge", emptyMap(), doubleArrayOf(30.1, 31.0, 30.008, 31.0), "bridge", "Q1", emptyMap(), 6)
        val ahead = GuideGeometry.byHeading(30.0, 31.0, 0f, bridge)!!
        assertTrue(ahead.distanceM < 1_000)
    }

    @Test
    fun alongTheRouteTheSideFollowsTheRoute() {
        // North for 2 km, then east: a landmark north-east of the bend is on the left once heading east
        val route = NavRoute(doubleArrayOf(30.0, 31.0, 30.018, 31.0, 30.018, 31.03), emptyList(), 0.0, 0.0)
        val nearBend = poi("p", 30.0125, 31.003)
        assertEquals(Side.RIGHT, GuideGeometry.onRoute(route, 1_000.0, 30.009, 31.0, nearBend)!!.side)
        val afterBend = poi("q", 30.021, 31.01)
        assertEquals(Side.LEFT, GuideGeometry.onRoute(route, 2_000.0, 30.018, 31.0, afterBend)!!.side)
        // Passed already
        assertNull(GuideGeometry.onRoute(route, 1_800.0, 30.0162, 31.0, poi("old", 30.002, 31.002)))
    }

    @Test
    fun pickPrefersTheNotableAndSkipsTheTold() {
        val minor = poi("minor", 30.004, 31.001, score = 3)
        val major = poi("major", 30.008, 31.002, score = 9)
        val where = { p: Poi -> GuideGeometry.byHeading(30.0, 31.0, 0f, p) }
        assertEquals("major", GuideGeometry.pick(listOf(minor, major), emptySet(), where)!!.poi.key)
        assertEquals("minor", GuideGeometry.pick(listOf(minor, major), setOf("major"), where)!!.poi.key)
    }

    @Test
    fun aWrittenStoryIsNotHeldBackAndOnlyOneWaits() {
        val written = poi("written", 30.004, 31.001, score = 4)
        val better = poi("better", 30.008, 31.002, score = 9)
        val where = { p: Poi -> GuideGeometry.byHeading(30.0, 31.0, 0f, p) }
        assertEquals("written", GuideGeometry.pickReady(listOf(written, better), emptySet(), setOf("written"), where)!!.poi.key)
        assertEquals("better", GuideGeometry.pickReady(listOf(written, better), emptySet(), emptySet(), where)!!.poi.key)
        assertTrue(GuideGeometry.mayPrepare(preparing = false, soon = true, call = false, waiting = false))
        assertFalse(GuideGeometry.mayPrepare(preparing = true, soon = true, call = false, waiting = false))
        assertFalse(GuideGeometry.mayPrepare(preparing = false, soon = false, call = false, waiting = false))
        assertFalse(GuideGeometry.mayPrepare(preparing = false, soon = true, call = true, waiting = false))
        assertFalse(GuideGeometry.mayPrepare(preparing = false, soon = true, call = false, waiting = true))
    }

    @Test
    fun cloudToolMapsToTheGuide() {
        val call = { _: String, _: String? -> null }
        assertEquals(
            com.simoneluconi.betterauto.voice.cloud.CloudResult.Command(VoiceCommand.TourGuide(GuideAction.MORE)),
            com.simoneluconi.betterauto.voice.cloud.CloudTools.result("navigate", mapOf("tour_guide" to "more"), call),
        )
        assertEquals(
            com.simoneluconi.betterauto.voice.cloud.CloudResult.Command(VoiceCommand.TourGuide(GuideAction.GO_THERE)),
            com.simoneluconi.betterauto.voice.cloud.CloudTools.result("navigate", mapOf("tour_guide" to "go_there"), call),
        )
        // A place still drives there
        assertEquals(
            com.simoneluconi.betterauto.voice.cloud.CloudResult.Command(VoiceCommand.Navigate("Giza")),
            com.simoneluconi.betterauto.voice.cloud.CloudTools.result("navigate", mapOf("place" to "Giza"), call),
        )
    }

    // Cadence and the busy rules
    @Test
    fun oneStoryEveryFourMinutesAndNeverWhenBusy() {
        val c = GuideCadence()
        assertTrue(c.mayTell(0, GuideBusy()))
        c.told(0)
        assertEquals("too soon", c.why(3 * 60_000L, GuideBusy()))
        assertTrue(c.mayTell(4 * 60_000L, GuideBusy()))
        assertEquals("call", c.why(10 * 60_000L, GuideBusy(call = true)))
        assertEquals("voice turn", c.why(10 * 60_000L, GuideBusy(voiceTurn = true)))
        assertEquals("navigation prompt", c.why(10 * 60_000L, GuideBusy(navPrompt = true)))
        assertEquals("message", c.why(10 * 60_000L, GuideBusy(reading = true)))
        assertEquals("maneuver", c.why(10 * 60_000L, GuideBusy(maneuverM = 450.0)))
        assertTrue(c.mayTell(10 * 60_000L, GuideBusy(maneuverM = 800.0)))
    }

    @Test
    fun longTripsOnly() {
        assertFalse(LongTrip.active(TourGuideMode.LONG_TRIPS, LongTrip.long(20_000.0, 5_000.0, 8_000.0), false))
        assertTrue(LongTrip.active(TourGuideMode.LONG_TRIPS, LongTrip.long(120_000.0, 5_000.0, 8_000.0), false))
        assertTrue(LongTrip.active(TourGuideMode.LONG_TRIPS, LongTrip.long(null, 51_000.0, null), false))
        assertTrue(LongTrip.active(TourGuideMode.LONG_TRIPS, LongTrip.long(null, 0.0, 45_000.0), false))
        assertTrue(LongTrip.active(TourGuideMode.ON, false, false))
        assertFalse(LongTrip.active(TourGuideMode.ON, true, offForTrip = true))
        assertFalse(LongTrip.active(TourGuideMode.OFF, true, false))
    }

    @Test
    fun fetchOncePerStretch() {
        assertTrue(FetchPlan.due(null, null, refused = false, routed = true, routedBefore = false))
        assertFalse(FetchPlan.due(5_000.0, 10 * 60_000L, refused = false, routed = true, routedBefore = true))
        assertTrue(FetchPlan.due(20_500.0, 10 * 60_000L, refused = false, routed = true, routedBefore = true))
        // Never within minutes of the last try, longer after a refusal
        assertFalse(FetchPlan.due(30_000.0, 60_000L, refused = false, routed = true, routedBefore = true))
        assertFalse(FetchPlan.due(null, 5 * 60_000L, refused = true, routed = true, routedBefore = false))
        // A route just set
        assertTrue(FetchPlan.due(1_000.0, 4 * 60_000L, refused = false, routed = true, routedBefore = false))
        assertTrue(FetchPlan.due(5_500.0, 4 * 60_000L, refused = false, routed = false, routedBefore = false))
    }

    @Test
    fun corridorSamplesTheRouteAhead() {
        // 10 km north in 100 m steps
        val points = DoubleArray(202) { i -> if (i % 2 == 0) 30.0 + (i / 2) * 0.0009 else 31.0 }
        val route = NavRoute(points, emptyList(), 0.0, 0.0)
        val line = FetchPlan.corridor(route, 2_000.0, aheadM = 5_000.0, stepM = 500.0)
        assertTrue(line[0] in 30.017..30.019)
        assertTrue(line.size / 2 in 10..13)
        assertTrue(line[line.size - 2] < 30.066)
    }

    // Overpass
    private val canned = """
        {"version":0.6,"elements":[
          {"type":"way","id":1,"center":{"lat":29.9792,"lon":31.1342},"tags":{"name":"Great Pyramid of Giza","name:ar":"الهرم الأكبر","name:en":"Great Pyramid of Giza","historic":"archaeological_site","wikidata":"Q37200","wikipedia":"en:Great Pyramid of Giza"}},
          {"type":"way","id":2,"center":{"lat":30.0480,"lon":31.2280},"tags":{"name":"كوبري 6 أكتوبر","highway":"primary","bridge":"yes","wikidata":"Q1046917"}},
          {"type":"way","id":3,"center":{"lat":30.0500,"lon":31.2400},"tags":{"name":"كوبري 6 أكتوبر","highway":"primary","bridge":"yes","wikidata":"Q1046917"}},
          {"type":"node","id":4,"lat":30.0300,"lon":31.2600,"tags":{"name":"Some plaque","historic":"memorial"}},
          {"type":"node","id":5,"lat":30.0310,"lon":31.2610,"tags":{"name":"Corner café","tourism":"attraction"}},
          {"type":"way","id":6,"center":{"lat":30.0450,"lon":31.2300},"tags":{"name":"Talaat Harb Street","highway":"secondary","wikidata":"Q123"}},
          {"type":"relation","id":7,"center":{"lat":30.0287,"lon":31.2599},"tags":{"name":"قلعة صلاح الدين","name:en":"Cairo Citadel","historic":"castle","tourism":"attraction","wikidata":"Q1050495","wikipedia":"ar:قلعة صلاح الدين الأيوبي"}},
          {"type":"node","id":8,"lat":30.0,"lon":31.0,"tags":{"name":"Zamalek","place":"suburb","wikidata":"Q2"}},
          {"type":"node","id":9,"lat":30.0459,"lon":31.2243,"tags":{"name":"برج القاهرة","name:en":"Cairo Tower","man_made":"tower","tourism":"attraction","wikidata":"Q1031413","wikipedia:en":"Cairo Tower"}},
          {"type":"node","id":10,"lat":30.0460,"lon":31.2244,"tags":{"name":"Cairo Tower","tourism":"viewpoint"}}
        ]}
    """.trimIndent()

    @Test
    fun overpassAnswerReadNotableOnly() {
        val list = GuideOverpass.parse(canned)!!
        val keys = list.map { it.key }.toSet()
        // The bridge's segments merged into one, by its Wikidata item; a street, a district, a plaque, a café out
        assertEquals(setOf("Q37200", "Q1046917", "Q1050495", "Q1031413"), keys)
        val bridge = list.first { it.key == "Q1046917" }
        assertEquals(4, bridge.points.size)
        assertEquals("bridge", bridge.kind)
        val citadel = list.first { it.key == "Q1050495" }
        assertEquals("Cairo Citadel", citadel.nameIn("en"))
        assertEquals("قلعة صلاح الدين", citadel.nameIn("ar"))
        assertEquals("قلعة صلاح الدين الأيوبي", citadel.wikipedia["ar"])
        assertEquals("Cairo Tower", list.first { it.key == "Q1031413" }.wikipedia["en"])
        // Best first
        assertTrue(list.first().score >= list.last().score)
    }

    @Test
    fun overpassErrorsAreNoAnswer() {
        assertNull(GuideOverpass.parse("<html>busy</html>"))
        assertNull(GuideOverpass.parse("""{"remark":"runtime error: Query timed out","elements":[]}"""))
        assertEquals(0, GuideOverpass.parse("""{"elements":[]}""")!!.size)
    }

    @Test
    fun notabilityFilter() {
        assertNull(GuideOverpass.notability(mapOf("historic" to "memorial", "name" to "x")))
        assertNull(GuideOverpass.notability(mapOf("tourism" to "attraction", "name" to "x")))
        assertNull(GuideOverpass.notability(mapOf("tourism" to "museum", "wikidata" to "Q1")))
        assertNull(GuideOverpass.notability(mapOf("highway" to "primary", "wikidata" to "Q1", "name" to "x")))
        assertNotNull(GuideOverpass.notability(mapOf("highway" to "primary", "bridge" to "yes", "wikidata" to "Q1", "name" to "x")))
        assertNotNull(GuideOverpass.notability(mapOf("tourism" to "museum", "historic" to "building", "name" to "x")))
        val wiki = GuideOverpass.notability(mapOf("amenity" to "place_of_worship", "wikidata" to "Q1", "wikipedia" to "ar:x", "name" to "x"))!!
        val bare = GuideOverpass.notability(mapOf("amenity" to "place_of_worship", "wikidata" to "Q1", "name" to "x"))!!
        assertTrue(wiki > bare)
    }

    @Test
    fun queryAsksForTheCorridorInBoxes() {
        // 12 km north: three pieces of about 5 km, each widened by the radius
        val line = DoubleArray(2 * 121) { i -> if (i % 2 == 0) 30.0 + (i / 2) * 0.0009 else 31.0 }
        val boxes = GuideOverpass.boxes(line, 2_000.0)
        assertEquals(3, boxes.size)
        assertTrue(boxes[0].south < 29.99 && boxes[0].west < 30.98 && boxes[0].east > 31.02)
        val q = GuideOverpass.query(boxes, 25)
        assertTrue(q.startsWith("[out:json][timeout:25];"))
        assertTrue(q.contains("[\"wikidata\"](${"%.5f".format(java.util.Locale.ROOT, boxes[0].south)},"))
        assertTrue(q.endsWith("out tags center qt;"))
        // A circle: one box
        assertEquals(1, GuideOverpass.boxes(doubleArrayOf(30.0, 31.0), 3_000.0).size)
        // Kept to the corridor
        assertTrue(GuideOverpass.near(poi("in", 30.005, 31.015), line, 2_000.0))
        assertFalse(GuideOverpass.near(poi("out", 30.005, 31.03), line, 2_000.0))
        assertTrue(GuideOverpass.near(poi("c", 30.01, 31.02), doubleArrayOf(30.0, 31.0), 3_000.0))
    }

    // The story
    @Test
    fun storyPromptCarriesThePlaceAndTheRules() {
        val citadel = GuideOverpass.parse(canned)!!.first { it.key == "Q1050495" }
        val system = StoryPrompt.system("Your personality: warm.", "ar", 28)
        assertTrue(system.contains("Egyptian Arabic"))
        assertTrue(system.contains("at most 28 words"))
        assertTrue(system.contains("Never invent dates"))
        assertTrue(system.contains("Your personality: warm."))
        val summary = WikiSummary("Cairo Citadel", "A medieval Islamic-era fortification built by Salah ad-Din.", "fortress in Cairo")
        val user = StoryPrompt.story(citadel, Side.LEFT, "ar", summary)
        assertTrue(user.contains("Place: قلعة صلاح الدين"))
        assertTrue(user.contains("Cairo Citadel"))
        assertTrue(user.contains("على شمالك"))
        assertTrue(user.contains("Salah ad-Din"))
        assertFalse(user.contains("31.2"))
        assertTrue(StoryPrompt.story(citadel, Side.RIGHT, "en", null).contains("search the web once"))
        val more = StoryPrompt.more(citadel, "en", summary, "It was built in the 12th century.")
        assertTrue(more.contains("You already said: \"It was built in the 12th century.\""))
        assertTrue(more.contains("different fact"))
    }

    @Test
    fun storyCleanedAndCapped() {
        assertEquals("Built by Saladin. It has a mosque.", StoryPrompt.clean("\"**Built** by Saladin. It has a mosque.\""))
        val long = (1..50).joinToString(" ") { "word$it" }
        val cut = StoryPrompt.clean(long, 35)!!
        assertEquals(35, StoryPrompt.wordCount(cut))
        // Whole sentences while they fit
        assertEquals("One two three.", StoryPrompt.clean("One two three. Four five six seven.", 5))
        assertNull(StoryPrompt.clean("  "))
        assertEquals("fortress in Cairo", StoryPrompt.caption(WikiSummary("t", "e", "fortress in Cairo"), "x"))
        assertEquals("It stands tall.", StoryPrompt.caption(null, "It stands tall. Second one."))
    }

    @Test
    fun wikipediaSummaryAndSitelink() {
        val s = WikiSummary.parse("""{"type":"standard","title":"Cairo Tower","description":"tower in Cairo","extract":"The Cairo Tower is a free-standing concrete tower."}""")!!
        assertEquals("tower in Cairo", s.description)
        assertNull(WikiSummary.parse("""{"type":"disambiguation","extract":"may refer to"}"""))
        assertEquals("برج القاهرة", WikiSummary.sitelink("""{"entities":{"Q1031413":{"sitelinks":{"arwiki":{"title":"برج القاهرة"}}}}}""", "Q1031413", "ar"))
        assertNull(WikiSummary.sitelink("""{"entities":{"Q1":{"sitelinks":{}}}}""", "Q1", "ar"))
    }

    // The driver's words
    @Test
    fun phrasesAnyTime() {
        val p = CommandParser(emptyList())
        assertEquals(VoiceCommand.TourGuide(GuideAction.ON), p.parse("شغّلي المرشد السياحي"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.ON), p.parse("tour guide on"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.OFF), p.parse("turn off the tour guide"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.QUIET), p.parse("كفاية مرشد"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.ON), p.parse("attiva la guida turistica"))
    }

    @Test
    fun followUpsOnlyRightAfterAStory() {
        val p = CommandParser(emptyList())
        // No story yet: the usual meanings
        assertEquals(VoiceCommand.Cancel, p.parse("اسكتي"))
        assertFalse(p.parse("وديني هناك") is VoiceCommand.TourGuide)
        assertNull(GuidePhrases.parse("tell me more", null))
        GuideMoment.toldAt = System.currentTimeMillis() - 20_000
        assertEquals(VoiceCommand.TourGuide(GuideAction.QUIET), p.parse("اسكتي"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.MORE), p.parse("قولي أكتر"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.MORE), p.parse("tell me more"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.GO_THERE), p.parse("وديني هناك"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.GO_THERE), p.parse("take me there"))
        // Only the start of another command: left to it
        assertFalse(p.parse("وديني") is VoiceCommand.TourGuide)
        assertNull(GuidePhrases.parse("tour guide", 1_000L))
        // Two minutes on: "اسكتي" dismisses again, "more" still follows the story
        GuideMoment.toldAt = System.currentTimeMillis() - 2 * 60_000
        assertEquals(VoiceCommand.Cancel, p.parse("اسكتي"))
        assertEquals(VoiceCommand.TourGuide(GuideAction.MORE), p.parse("قوليلي كمان"))
        GuideMoment.toldAt = System.currentTimeMillis() - 10 * 60_000
        assertNull(GuidePhrases.parse("قولي اكتر"))
    }
}

package com.simoneluconi.betterauto.carcare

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
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class DriveScoreTest {
    private val min = 60_000L
    private val cairo = ZoneId.of("Africa/Cairo")

    private fun at(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(cairo).toInstant().toEpochMilli()

    /** Feeds [kmh], one sample a second from [start]. */
    private fun DriveEvents.series(kmh: List<Double>, source: SpeedSource = SpeedSource.CAR, start: Long = 1_000_000L, accuracy: Double? = null) {
        kmh.forEachIndexed { i, v -> speed(start + i * 1_000L, v, source, accuracy) }
    }

    /** Steady, then braking at [ms2] for [seconds], then steady. */
    private fun braking(from: Double, ms2: Double, seconds: Int): List<Double> {
        val step = ms2 * 3.6
        return List(5) { from } + (1..seconds).map { (from - it * step).coerceAtLeast(0.0) } + List(5) { (from - seconds * step).coerceAtLeast(0.0) }
    }

    // --- harsh braking and acceleration ----------------------------------------------------------------------------

    @Test
    fun `a hard stop is one harsh brake, a gentle one none`() {
        val hard = DriveEvents().apply { series(braking(80.0, 4.5, 4)) }.stats()
        assertEquals(1, hard.harshBrakes)
        assertEquals(0, hard.harshAccels)
        assertEquals(0, DriveEvents().apply { series(braking(80.0, 2.0, 8)) }.stats().harshBrakes)
    }

    @Test
    fun `two stops apart are two brakes`() {
        val d = DriveEvents()
        d.series(braking(80.0, 4.0, 3) + List(5) { 80.0 } + braking(80.0, 4.0, 3))
        // The jump back to 80 between them is no car's: thrown away
        assertEquals(2, d.stats().harshBrakes)
    }

    @Test
    fun `a hard start is a harsh acceleration`() {
        val d = DriveEvents()
        d.series(listOf(0.0, 0.0, 10.0, 21.0, 32.0, 43.0, 50.0, 52.0, 53.0))
        assertEquals(1, d.stats().harshAccels)
        val gentle = DriveEvents().apply { series((0..12).map { it * 5.0 }) }
        assertEquals(0, gentle.stats().harshAccels)
    }

    @Test
    fun `a faster feed is measured over a whole second`() {
        // Ten samples a second, quantised to whole km/h: the steps between two of them must not look harsh
        val d = DriveEvents()
        (0 until 300).forEach { i -> d.speed(1_000_000L + i * 100L, Math.round(60.0 + i * 0.05).toDouble(), SpeedSource.CAR) }
        assertEquals(0, d.stats().harshAccels)
        assertEquals(0, d.stats().harshBrakes)
    }

    @Test
    fun `parking manoeuvres don't count`() {
        val d = DriveEvents()
        d.series(listOf(8.0, 8.0, 0.0, 0.0, 9.0, 0.0))
        assertEquals(0, d.stats().harshBrakes)
        assertEquals(0, d.stats().harshAccels)
    }

    @Test
    fun `a GPS jump is thrown away`() {
        // A tunnel's way out: 60, then 110 for a second, then 60 again
        val d = DriveEvents()
        d.series(List(5) { 60.0 } + 110.0 + List(5) { 60.0 }, SpeedSource.GPS)
        assertEquals(0, d.stats().harshBrakes)
        assertEquals(0, d.stats().harshAccels)
    }

    @Test
    fun `one odd GPS reading is no event, a consistent brake is`() {
        val odd = DriveEvents().apply { series(List(5) { 60.0 } + 46.0 + List(5) { 60.0 }, SpeedSource.GPS) }
        assertEquals(0, odd.stats().harshBrakes)
        assertEquals(0, odd.stats().harshAccels)
        val real = DriveEvents().apply { series(braking(70.0, 4.0, 4), SpeedSource.GPS) }
        assertEquals(1, real.stats().harshBrakes)
        // One second of it from the car is not enough either; two are
        assertEquals(0, DriveEvents().apply { series(List(5) { 60.0 } + 46.0 + List(5) { 46.0 }) }.stats().harshBrakes)
        assertEquals(1, DriveEvents().apply { series(List(5) { 60.0 } + 46.0 + List(5) { 32.0 }) }.stats().harshBrakes)
    }

    @Test
    fun `a late packet bunching two samples is no brake`() {
        // 1.7 m/s² in truth; the 74 arrived late, right before the 68
        val d = DriveEvents()
        listOf(0L to 80.0, 1_950L to 74.0, 2_000L to 68.0, 2_950L to 62.0, 3_950L to 56.0).forEach { (t, v) -> d.speed(1_000_000L + t, v, SpeedSource.CAR) }
        assertEquals(0, d.stats().harshBrakes)
    }

    @Test
    fun `the event is handed back once, for the log`() {
        val d = DriveEvents()
        val events = braking(80.0, 4.5, 4).mapIndexedNotNull { i, v -> d.speed(1_000_000L + i * 1_000L, v, SpeedSource.CAR) }
        assertEquals(1, events.size)
        assertEquals(DriveArea.BRAKING, events.single().area)
        assertEquals(-4.5, events.single().ms2, 1e-6)
    }

    @Test
    fun `a switch of source or a vague fix starts again`() {
        val d = DriveEvents()
        d.speed(1_000L, 80.0, SpeedSource.CAR)
        d.speed(2_000L, 80.0, SpeedSource.CAR)
        // The phone's GPS lags the car's speed: 80 → 50 across the switch is no brake
        d.speed(3_000L, 50.0, SpeedSource.GPS)
        d.speed(4_000L, 50.0, SpeedSource.GPS)
        assertEquals(0, d.stats().harshBrakes)
        val vague = DriveEvents()
        vague.series(braking(70.0, 4.0, 4), SpeedSource.GPS, accuracy = 40.0)
        assertEquals(0, vague.stats().harshBrakes)
    }

    @Test
    fun `a gap in the samples is no change`() {
        val d = DriveEvents()
        d.speed(1_000L, 80.0, SpeedSource.CAR)
        d.speed(2_000L, 80.0, SpeedSource.CAR)
        d.speed(12_000L, 20.0, SpeedSource.CAR)
        d.speed(13_000L, 20.0, SpeedSource.CAR)
        assertEquals(0, d.stats().harshBrakes)
        // A sample out of order or twice is skipped
        d.speed(12_500L, 80.0, SpeedSource.CAR)
        d.speed(13_000L, 80.0, SpeedSource.CAR)
        assertEquals(0, d.stats().harshAccels)
    }

    // --- time: speeding, idling ------------------------------------------------------------------------------------

    @Test
    fun `speeding counts held runs over the known limit`() {
        val d = DriveEvents()
        var t = 1_000L
        fun run(seconds: Int, kmh: Double?, limit: Double?, rpm: Int? = null) = repeat(seconds) { d.tick(t, kmh, limit, rpm); t += 1_000L }
        run(60, 70.0, 60.0) // 10 over for a minute
        run(60, 63.0, 60.0) // within the margin
        run(2, 80.0, 60.0) // a moment's overshoot: not counted
        run(60, 90.0, null) // no limit known
        run(30, 95.0, 60.0) // a peak of 35 over, half a minute
        val s = d.stats()
        assertEquals(90_000L, s.overMs, 2_000.0)
        assertEquals(152_000L, s.limitMs, 2_000.0)
        assertEquals(35.0, s.peakOverKmh, 1e-9)
        assertEquals(212_000L, s.movingMs, 2_000.0)
        // No rpm ever: idling not known
        assertNull(s.idleMs)
    }

    @Test
    fun `idling beyond two minutes per stop`() {
        val d = DriveEvents()
        var t = 1_000L
        fun run(seconds: Int, kmh: Double?, rpm: Int?) = repeat(seconds) { d.tick(t, kmh, null, rpm); t += 1_000L }
        run(60, 50.0, 2_000)
        run(90, 0.0, 800) // a red light: free
        run(30, 40.0, 1_800)
        run(5 * 60, 0.0, 800) // waiting: 3 minutes over
        run(30, 40.0, 1_800)
        run(5 * 60, 0.0, 0) // engine off (start-stop): not idling
        assertEquals(3 * min, d.stats().idleMs!!, 2_000.0)
        // The stop under way counts already
        run(4 * 60, 0.0, 800)
        assertEquals(5 * min, d.stats().idleMs!!, 3_000.0)
    }

    @Test
    fun `a long gap between ticks counts nothing`() {
        val d = DriveEvents()
        d.tick(1_000L, 50.0, 40.0, null)
        d.tick(61_000L, 50.0, 40.0, null)
        assertEquals(0L, d.stats().movingMs)
    }

    private fun assertEquals(expected: Long, actual: Long, delta: Double) = assertEquals(expected.toDouble(), actual.toDouble(), delta)

    // --- the score -------------------------------------------------------------------------------------------------

    @Test
    fun `nothing to fault is 100`() {
        assertEquals(100, DriveScore.of(DriveStats(movingMs = 30 * min, idleMs = 0L), 25.0, 30 * min).score)
    }

    @Test
    fun `brakes are per 10 km, so a long drive isn't punished for its length`() {
        val short = DriveScore.of(DriveStats(harshBrakes = 2), 10.0, 20 * min).score
        val long = DriveScore.of(DriveStats(harshBrakes = 20), 100.0, 120 * min).score
        assertEquals(short, long)
        assertEquals(84, short)
        // 12 km with 3 harsh brakes
        assertEquals(80, DriveScore.of(DriveStats(harshBrakes = 3), 12.0, 25 * min).score)
    }

    @Test
    fun `a short drive is measured as 5 km at least`() {
        // One brake in 1 km is not ten per 10 km
        assertEquals(84, DriveScore.of(DriveStats(harshBrakes = 1), 1.0, 3 * min).score)
    }

    @Test
    fun `each area is capped and the score clamped`() {
        val awful = DriveStats(harshBrakes = 50, harshAccels = 50, overMs = 60 * min, limitMs = 60 * min, peakOverKmh = 80.0, idleMs = 60 * min)
        val r = DriveScore.of(awful, 20.0, 60 * min)
        assertEquals(DriveScore.BRAKE_CAP, r.penalties.getValue(DriveArea.BRAKING), 1e-9)
        assertEquals(DriveScore.SPEED_CAP, r.penalties.getValue(DriveArea.SPEEDING), 1e-9)
        assertEquals(0, r.score)
        // A wrong road matched for a while can take at most the speeding cap
        assertEquals(65, DriveScore.of(DriveStats(overMs = 20 * min, limitMs = 20 * min, peakOverKmh = 60.0), 30.0, 30 * min).score)
    }

    @Test
    fun `speeding is a share of the time the limit was known, at least five minutes of it`() {
        // A tenth of the known time over: 6 points
        assertEquals(94, DriveScore.of(DriveStats(overMs = 3 * min, limitMs = 30 * min), 30.0, 40 * min).score)
        // Half a minute over in one known minute is not half the drive
        assertEquals(94, DriveScore.of(DriveStats(overMs = 30_000L, limitMs = min), 30.0, 40 * min).score)
    }

    @Test
    fun `idling is per hour of the drive, unknown is not counted`() {
        // 10 minutes in an hour: 15 points (the cap)
        assertEquals(85, DriveScore.of(DriveStats(idleMs = 10 * min), 30.0, 60 * min).score)
        assertEquals(93, DriveScore.of(DriveStats(idleMs = 5 * min), 30.0, 60 * min).score)
        assertEquals(100, DriveScore.of(DriveStats(idleMs = null), 30.0, 60 * min).score)
    }

    @Test
    fun `a joined drive sums its numbers and is scored again`() {
        val a = TripRecord(0, 10 * min, 5.0, null, null, drive = DriveStats(harshBrakes = 1, peakOverKmh = 12.0, idleMs = null, movingMs = 9 * min))
        val b = TripRecord(13 * min, 40 * min, 15.0, null, null, drive = DriveStats(harshBrakes = 1, peakOverKmh = 8.0, idleMs = 2 * min, movingMs = 25 * min))
        val j = TripLog.join(a, b)
        assertEquals(DriveStats(harshBrakes = 2, peakOverKmh = 12.0, idleMs = 2 * min, movingMs = 34 * min), j.drive)
        assertEquals(DriveScore.of(j.drive!!, 20.0, 40 * min).score, j.score)
        assertNull(TripLog.join(a.copy(drive = null), b.copy(drive = null)).drive)
    }

    @Test
    fun `a drive with no speed at all gets no score`() {
        val m = TripMeter(0L)
        m.odometer(1_000.0)
        m.odometer(1_010.0)
        assertNull(m.record(20 * min, 45.0, 15.75).score)
        m.events.tick(1_000L, 50.0, null, null)
        m.events.tick(2_000L, 50.0, null, null)
        assertEquals(100, m.record(20 * min, 45.0, 15.75).score)
    }

    // --- stored ----------------------------------------------------------------------------------------------------

    @Test
    fun `the score is kept with the trip, old trips still read`() {
        val list = listOf(
            TripRecord(1, 2, 3.5, null, null),
            TripRecord(5, 9, 10.0, 1.2, 18.9, "A", "B", DriveStats(2, 1, 60_000L, 600_000L, 14.5, null, 900_000L)),
            TripRecord(10, 20, 10.0, null, null, drive = DriveStats(idleMs = 180_000L)),
        )
        val json = CareStore.encodeTrips(list)
        assertTrue(json.contains("\"score\""))
        assertEquals(list, CareStore.decodeTrips(json))
        val old = CareStore.decodeTrips("""[{"start":1,"end":2,"km":3.5,"l":null,"cost":null,"from":null,"to":null}]""")
        assertNull(old.single().drive)
        assertNull(old.single().score)
    }

    // --- the week --------------------------------------------------------------------------------------------------

    private fun trip(start: Long, km: Double, drive: DriveStats?) = TripRecord(start, start + 30 * min, km, null, null, drive = drive)

    @Test
    fun `the week is weighted by distance, last week by the calendar`() {
        val now = at(2026, 11, 22, 18) // a Sunday; weeks start on Saturday in Egypt
        val trips = listOf(
            trip(at(2026, 11, 14, 9), 20.0, DriveStats(harshBrakes = 4)), // last week: 84
            trip(at(2026, 11, 20, 9), 10.0, DriveStats()), // last week: 100
            trip(at(2026, 11, 21, 9), 30.0, DriveStats()), // this week: 100
            trip(at(2026, 11, 22, 9), 10.0, DriveStats(harshBrakes = 2, harshAccels = 1)), // this week: 79
            trip(at(2026, 11, 22, 10), 50.0, null), // before the score existed: left out
        )
        val (week, before) = DriveScore.weeks(trips, now, cairo, DayOfWeek.SATURDAY)
        assertEquals(2, week.trips)
        assertEquals(40.0, week.km, 1e-9)
        assertEquals(95, week.score) // (30 × 100 + 10 × 79) / 40
        assertEquals(2, week.stats.harshBrakes)
        assertEquals(1, week.stats.harshAccels)
        assertEquals(89, before.score) // (20 × 84 + 10 × 100) / 30
        assertEquals(6, DriveScore.trend(week, before))
        assertNull(DriveScore.trend(week, DriveScore.week(emptyList(), 0L)))
        assertNull(DriveScore.week(emptyList(), 0L).score)
    }

    @Test
    fun `the week before a clock change is still a whole week`() {
        // Egypt's summer time ended on the last Thursday of October 2026: the week before is still from Saturday 0:00
        val now = at(2026, 11, 2, 12)
        val (_, before) = DriveScore.weeks(listOf(trip(at(2026, 10, 24, 0, 30), 10.0, DriveStats())), now, cairo, DayOfWeek.SATURDAY)
        assertEquals(1, before.trips)
    }

    // --- tips --------------------------------------------------------------------------------------------------------

    @Test
    fun `tips follow the weakest areas`() {
        assertEquals(listOf(DriveTip(null, 0)), DriveScore.tips(DriveScore.of(DriveStats(), 30.0, 30 * min)))
        assertEquals(listOf(DriveTip(null, 0)), DriveScore.tips(null))
        val brakes = DriveScore.of(DriveStats(harshBrakes = 4), 20.0, 30 * min)
        assertEquals(listOf(DriveTip(DriveArea.BRAKING, 0), DriveTip(DriveArea.BRAKING, 1)), DriveScore.tips(brakes))
        val both = DriveScore.of(DriveStats(harshBrakes = 1, overMs = 10 * min, limitMs = 30 * min), 20.0, 30 * min)
        assertEquals(listOf(DriveTip(DriveArea.SPEEDING, 0), DriveTip(DriveArea.BRAKING, 0)), DriveScore.tips(both))
        // Under three points is no weakness
        assertEquals(listOf(DriveTip(null, 0)), DriveScore.tips(DriveScore.of(DriveStats(harshAccels = 1), 20.0, 30 * min)))
    }

    @Test
    fun `the drive's line names the main issue, or none for a calm drive`() {
        assertNull(DriveScore.mainIssue(DriveScore.of(DriveStats(), 30.0, 30 * min)))
        assertEquals(DriveArea.BRAKING, DriveScore.mainIssue(DriveScore.of(DriveStats(harshBrakes = 3), 12.0, 25 * min)))
        // 92 with one brake in 20 km: still calm
        assertNull(DriveScore.mainIssue(DriveScore.of(DriveStats(harshBrakes = 1), 20.0, 30 * min)))
    }

    // --- said once, past 5 km --------------------------------------------------------------------------------------

    @Test
    fun `the summary is said once per drive past 5 km`() {
        val rule = ScoreSummaryRule()
        val short = trip(0L, 4.0, DriveStats())
        assertFalse(rule.due(short))
        assertFalse(rule.due(trip(0L, 30.0, null)))
        val drive = trip(0L, 12.0, DriveStats())
        assertTrue(rule.due(drive))
        rule.said(drive)
        // The same drive, a P a little further on (or the link dropped and joined back)
        assertFalse(rule.due(drive.copy(km = 14.0)))
        assertTrue(rule.due(drive.copy(km = 17.5)))
        // The next drive
        assertTrue(rule.due(trip(3_600_000L, 6.0, DriveStats())))
    }

    // --- voice -----------------------------------------------------------------------------------------------------

    private fun parse(text: String) = CommandParser(emptyList()).parse(text)

    @Test
    fun `the score asked by voice`() {
        assertEquals(VoiceCommand.DrivingScore, parse("سكوري كام الأسبوع ده؟"))
        assertEquals(VoiceCommand.DrivingScore, parse("سكور السواقة بتاعي كام"))
        assertEquals(VoiceCommand.DrivingScore, parse("سواقتي عاملة ازاي"))
        assertEquals(VoiceCommand.DrivingScore, parse("what's my driving score"))
        assertEquals(VoiceCommand.DrivingScore, parse("how am I driving"))
        assertEquals(VoiceCommand.DrivingScore, parse("qual è il mio punteggio di guida"))
        assertEquals(VoiceCommand.DrivingScore, parse("come sto guidando"))
    }

    @Test
    fun `other scores and log questions stay what they were`() {
        assertNotEquals(VoiceCommand.DrivingScore, parse("what's the score"))
        assertNotEquals(VoiceCommand.DrivingScore, parse("play driving music"))
        assertEquals(VoiceCommand.CarLog(LogPeriod.WEEK, fuel = false), parse("how far did I drive this week"))
        assertEquals(VoiceCommand.CarLog(LogPeriod.TODAY, fuel = false), parse("مشيت كام النهارده؟"))
        assertNull(CarLogQuery.parse(CommandParser.normalize("السكور كام في الماتش")))
    }

    @Test
    fun `the online assistant asks through the trips tool`() {
        fun r(vararg p: Pair<String, Any?>) = CloudTools.result("recent_trips", mapOf(*p)) { _, _ -> null }
        assertEquals(CloudResult.Command(VoiceCommand.DrivingScore), r("about" to "score"))
        assertEquals(CloudResult.Command(VoiceCommand.DrivingScore), r("about" to "score", "period" to "week"))
        assertEquals(CloudResult.Command(VoiceCommand.CarLog(LogPeriod.MONTH, true)), r("about" to "fuel"))
    }
}

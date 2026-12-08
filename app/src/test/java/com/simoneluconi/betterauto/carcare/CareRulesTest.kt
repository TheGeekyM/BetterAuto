package com.simoneluconi.betterauto.carcare

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudTools
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class CareRulesTest {
    private val day = 86_400_000L
    private val cairo = ZoneId.of("Africa/Cairo")

    private fun at(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(cairo).toInstant().toEpochMilli()

    // --- tyres --------------------------------------------------------------------------------------------------

    @Test
    fun `the head unit's answer becomes readings, by position`() {
        val reply = JSONObject(
            """{"id":3,"ok":true,"tires":[{"pos":"FR","kpa":170.0,"temp":25.0,"warning":false},
            {"pos":"FL","kpa":230.0,"warning":true},{"pos":"RR","kpa":0,"warning":false,"leak":true},{"pos":"XX","kpa":200}]}""",
        )
        val r = TireUnits.parse(reply)
        assertEquals(listOf(TirePos.FR, TirePos.FL, TirePos.RR), r.map { it.pos })
        assertEquals(1.7, r[0].bar!!, 1e-9)
        assertTrue(r[1].warning)
        assertNull(r[2].bar)
        assertTrue(r[2].leak)
        assertTrue(TireUnits.parse(JSONObject("""{"ok":false}""")).isEmpty())
        assertTrue(TireUnits.parse(null).isEmpty())
    }

    @Test
    fun `pressures alone need four wheels`() {
        assertEquals(4, TireUnits.fromPressures(listOf(2.3, 2.3, 2.2, 2.2)).size)
        assertTrue(TireUnits.fromPressures(listOf(2.3, 2.3)).isEmpty())
        assertTrue(TireUnits.fromPressures(null).isEmpty())
    }

    @Test
    fun `bar and psi`() {
        assertEquals(29.0, TireUnits.psi(2.0), 0.01)
        assertEquals(2.0, TireUnits.bar(29.0075), 0.001)
        // The threshold chips say both
        assertEquals(26, Math.round(TireUnits.psi(TireThreshold.BAR_1_8.bar)).toInt())
        assertEquals(35, Math.round(TireUnits.psi(TireThreshold.BAR_2_4.bar)).toInt())
    }

    @Test
    fun `a low tyre is said once per drive, even hovering at the threshold`() {
        val a = TireAlerts()
        a.update(0, listOf(TireReading(TirePos.FR, 1.95), TireReading(TirePos.FL, 2.3)), 2.0)
        assertEquals(listOf(TireProblem(TirePos.FR, TireIssue.LOW, 1.95)), a.due(0))
        a.said(a.due(0).single(), 0)
        a.update(120_000, listOf(TireReading(TirePos.FR, 2.0), TireReading(TirePos.FL, 2.3)), 2.0)
        assertTrue(a.problems.isEmpty())
        a.update(240_000, listOf(TireReading(TirePos.FR, 1.95), TireReading(TirePos.FL, 2.3)), 2.0)
        assertTrue(a.due(240_000).isEmpty())
        // Still on the chip
        assertEquals(1, a.problems.size)
    }

    @Test
    fun `a tyre left out of a reading keeps its state`() {
        val a = TireAlerts()
        a.update(0, listOf(TireReading(TirePos.RL, 1.7), TireReading(TirePos.RR, 2.3)), 2.0)
        a.update(120_000, listOf(TireReading(TirePos.RR, 2.3)), 2.0)
        assertEquals(TirePos.RL, a.problems.single().pos)
    }

    @Test
    fun `a line not heard is tried again`() {
        val a = TireAlerts()
        a.update(0, listOf(TireReading(TirePos.RL, 1.6)), 2.0)
        assertEquals(1, a.due(0).size)
        assertEquals(1, a.due(30_000).size)
    }

    @Test
    fun `the threshold decides`() {
        val a = TireAlerts()
        assertTrue(a.update(0, listOf(TireReading(TirePos.FL, 2.1)), 2.0).isEmpty())
        assertEquals(TireIssue.LOW, a.update(1, listOf(TireReading(TirePos.FL, 2.1)), 2.2).single().issue)
    }

    @Test
    fun `a fast leak is repeated every five minutes`() {
        val a = TireAlerts()
        a.update(0, listOf(TireReading(TirePos.FL, 2.2, warning = true, leak = true)), 2.0)
        val p = a.due(0).single()
        assertEquals(TireIssue.LEAK, p.issue)
        a.said(p, 0)
        assertTrue(a.due(4 * 60_000L).isEmpty())
        assertEquals(1, a.due(TireAlerts.LEAK_REPEAT_MS).size)
    }

    private fun four(fl: Double, fr: Double = 2.4, rl: Double = 2.4, rr: Double = 2.4) =
        listOf(TireReading(TirePos.FL, fl), TireReading(TirePos.FR, fr), TireReading(TirePos.RL, rl), TireReading(TirePos.RR, rr))

    @Test
    fun `one tyre falling fast is a leak`() {
        val a = TireAlerts()
        a.update(0, four(2.5), 2.0)
        a.update(120_000, four(2.35), 2.0)
        assertTrue(a.problems.isEmpty())
        a.update(240_000, four(2.15), 2.0)
        assertEquals(TireProblem(TirePos.FL, TireIssue.LEAK, 2.15), a.problems.single())
    }

    @Test
    fun `tyres cooling together, or slowly, are no leak`() {
        val a = TireAlerts()
        a.update(0, four(2.6, 2.6, 2.6, 2.6), 2.0)
        a.update(240_000, four(2.25, 2.25, 2.25, 2.25), 2.0)
        assertTrue(a.problems.isEmpty())
        val b = TireAlerts()
        // 0.4 bar over 40 minutes: never 0.3 within 10
        for (i in 0..20) b.update(i * 120_000L, four(2.6 - i * 0.02), 2.0)
        assertTrue(b.problems.isEmpty())
    }

    @Test
    fun `a warning with normal pressure, and worse news is said again`() {
        val a = TireAlerts()
        a.update(0, listOf(TireReading(TirePos.FL, 2.1, warning = true)), 2.0)
        val w = a.due(0).single()
        assertEquals(TireIssue.WARNING, w.issue)
        a.said(w, 0)
        assertTrue(a.due(1_000).isEmpty())
        a.update(2_000, listOf(TireReading(TirePos.FL, 1.9, warning = true)), 2.0)
        assertEquals(TireIssue.LOW, a.due(2_000).single().issue)
    }

    @Test
    fun `no data changes nothing`() {
        val a = TireAlerts()
        a.update(0, listOf(TireReading(TirePos.FL, 1.8)), 2.0)
        a.update(1, emptyList(), 2.0)
        assertEquals(1, a.problems.size)
        a.reset()
        assertTrue(a.problems.isEmpty())
    }

    // --- service --------------------------------------------------------------------------------------------------

    private val oil = ServiceItem(ServiceKind.OIL, true, 10_000, 180, 80_000.0, 0L)

    @Test
    fun `due by the odometer`() {
        assertEquals(ServiceDue.Ok, ServiceRules.due(oil, 85_000.0, 0))
        assertEquals(ServiceDue.Soon(km = 500), ServiceRules.due(oil, 89_500.0, 0))
        assertEquals(ServiceDue.Soon(km = 0), ServiceRules.due(oil, 90_000.0, 0))
        assertEquals(ServiceDue.Overdue(km = 200), ServiceRules.due(oil, 90_200.0, 0))
    }

    @Test
    fun `without the odometer, by the date`() {
        val done = at(2026, 5, 1)
        val item = oil.copy(lastAt = done)
        assertEquals(ServiceDue.Ok, ServiceRules.due(item, null, done + 100 * day))
        assertEquals(ServiceDue.Soon(days = 10), ServiceRules.due(item, null, done + 170 * day))
        assertEquals(ServiceDue.Overdue(days = 5), ServiceRules.due(item, null, done + 185 * day))
        assertEquals(ServiceDue.Unknown, ServiceRules.due(oil.copy(lastKm = null), null, 0))
        assertEquals(ServiceDue.Unknown, ServiceRules.due(oil.copy(lastKm = null), 90_000.0, 0))
    }

    @Test
    fun `done today, and once a day`() {
        val now = at(2026, 11, 22, 8)
        val d = ServiceRules.done(oil, 91_234.0, now)
        assertEquals(91_234.0, d.lastKm!!, 1e-9)
        assertEquals(now, d.lastAt)
        assertEquals(80_000.0, ServiceRules.done(oil, null, now).lastKm!!, 1e-9)
        val today = ServiceRules.epochDay(now, cairo)
        assertFalse(ServiceRules.remindToday(today, at(2026, 11, 22, 23), cairo))
        assertTrue(ServiceRules.remindToday(today, at(2026, 11, 23, 0, 5), cairo))
    }

    @Test
    fun `service items survive the store, new kinds come from the defaults`() {
        val items = listOf(oil, ServiceItem(ServiceKind.BRAKES, true, null, 365, null, 5L))
        val back = CareStore.decodeItems(CareStore.encodeItems(items))
        assertEquals(ServiceKind.entries, back.map { it.kind })
        assertEquals(oil, back[0])
        assertEquals(ServiceItem.Defaults[1], back[1])
        assertEquals(ServiceItem(ServiceKind.BRAKES, true, null, 365, null, 5L), back[2])
    }

    // --- trips ----------------------------------------------------------------------------------------------------

    @Test
    fun `distance from the odometer, else the GPS`() {
        val m = TripMeter(0)
        m.odometer(1_000.0)
        m.odometer(1_012.5)
        m.odometer(500.0) // another car's value: ignored
        assertEquals(12.5, m.km, 1e-9)
        // Standing with the odometer still: zero, however the phone's GPS wanders
        val still = TripMeter(0)
        still.odometer(1_000.0)
        still.fix(30.0, 31.0, 5.0, 0)
        still.fix(30.0005, 31.0, 5.0, 60_000)
        still.odometer(1_000.0)
        assertEquals(0.0, still.km, 1e-9)
        val g = TripMeter(0)
        g.fix(30.0, 31.0, 5.0, 0)
        g.fix(30.0, 31.00001, 5.0, 1_000) // under the GPS's wander
        g.fix(30.009, 31.0, 5.0, 60_000) // ~1 km north
        g.fix(30.5, 31.0, 5.0, 61_000) // 55 km in a second: a bad fix
        g.fix(30.018, 31.0, 300.0, 120_000) // vague
        assertEquals(1.0, g.km, 0.01)
    }

    @Test
    fun `fuel from what the tank lost, a refill in between`() {
        val m = TripMeter(0)
        listOf(40, 39, 40, 37, 36, 80, 79, 78).forEach(m::fuel)
        // 40 → 36 (4 %), refilled, 80 → 78 (2 %): 6 % of 45 l
        assertEquals(2.7, m.litres(45.0)!!, 1e-9)
        val c = TripMeter(0)
        c.odometer(100.0)
        c.odometer(150.0)
        c.consumption(7.0)
        assertEquals(3.5, c.litres(45.0)!!, 1e-9)
        assertNull(TripMeter(0).litres(45.0))
        // A dip in a bend is not fuel used
        val slosh = TripMeter(0)
        listOf(40, 37, 40).forEach(slosh::fuel)
        assertNull(slosh.litres(45.0))
        val r = m.record(3_600_000L, 45.0, 15.75)
        assertEquals(2.7 * 15.75, r.cost!!, 1e-9)
    }

    @Test
    fun `average speed over the whole trip`() {
        assertEquals(40.0, TripRecord(0, 30 * 60_000L, 20.0, null, null).averageKmh!!, 1e-9)
        assertNull(TripRecord(0, 30_000L, 0.1, null, null).averageKmh)
    }

    @Test
    fun `the log joins a dropped link, skips a car only switched on, keeps 500`() {
        val a = TripRecord(0, 10 * 60_000L, 5.0, 0.5, 7.0, "Nasr City", null)
        val b = TripRecord(13 * 60_000L, 40 * 60_000L, 15.0, null, null, null, "Maadi")
        val joined = TripLog.add(listOf(a), b).single()
        assertEquals(20.0, joined.km, 1e-9)
        assertEquals(0.5, joined.litres!!, 1e-9)
        assertEquals("Nasr City", joined.from)
        assertEquals("Maadi", joined.to)
        assertEquals(0L, joined.start)
        val later = b.copy(start = 2 * 60 * 60_000L, end = 3 * 60 * 60_000L)
        assertEquals(2, TripLog.add(listOf(a), later).size)
        assertEquals(1, TripLog.add(listOf(a), later.copy(km = 0.1)).size)
        val many = (0 until 500).map { TripRecord(it * day, it * day + 1_000, 1.0, null, null) }
        val more = TripLog.add(many, TripRecord(600 * day, 600 * day + 1_000, 1.0, null, null))
        assertEquals(500, more.size)
        assertEquals(600 * day, more.last().start)
    }

    @Test
    fun `trips survive the file`() {
        val list = listOf(TripRecord(1, 2, 3.5, null, null), TripRecord(5, 9, 10.0, 1.2, 18.9, "A", "B"))
        assertEquals(list, CareStore.decodeTrips(CareStore.encodeTrips(list)))
    }

    @Test
    fun `totals for today, the week and the month`() {
        val now = at(2026, 11, 22, 18) // a Sunday
        val trips = listOf(
            TripRecord(at(2026, 10, 31, 9), at(2026, 10, 31, 10), 50.0, 4.0, 63.0), // last month
            TripRecord(at(2026, 11, 3, 9), at(2026, 11, 3, 9, 30), 20.0, 1.5, 23.6),
            TripRecord(at(2026, 11, 21, 9), at(2026, 11, 21, 10), 40.0, null, null), // Saturday
            TripRecord(at(2026, 11, 22, 8), at(2026, 11, 22, 8, 30), 12.0, 1.0, 15.75),
        )
        val today = TripTotalsRules.totals(trips, LogPeriod.TODAY, now, cairo, DayOfWeek.SATURDAY)
        assertEquals(1, today.trips)
        assertEquals(12.0, today.km, 1e-9)
        assertEquals(0.5, today.hours, 1e-9)
        assertEquals(15.75, today.cost, 1e-9)
        // Egypt's week starts on Saturday, Italy's on Monday
        assertEquals(52.0, TripTotalsRules.totals(trips, LogPeriod.WEEK, now, cairo, DayOfWeek.SATURDAY).km, 1e-9)
        assertEquals(52.0, TripTotalsRules.totals(trips, LogPeriod.WEEK, now, cairo, DayOfWeek.MONDAY).km, 1e-9)
        assertEquals(12.0, TripTotalsRules.totals(trips, LogPeriod.WEEK, now, cairo, DayOfWeek.SUNDAY).km, 1e-9)
        val month = TripTotalsRules.totals(trips, LogPeriod.MONTH, now, cairo, DayOfWeek.SATURDAY)
        assertEquals(3, month.trips)
        assertEquals(72.0, month.km, 1e-9)
        assertEquals(2.5, month.litres, 1e-9)
        assertEquals(2, month.fuelTrips)
    }

    @Test
    fun `typed amounts`() {
        assertEquals(15.75, parseAmount(" 15,75 ")!!, 1e-9)
        assertNull(parseAmount("abc"))
        assertNull(parseAmount("-3"))
    }

    // --- voice ----------------------------------------------------------------------------------------------------

    private fun parse(text: String) = CommandParser(emptyList()).parse(text)

    @Test
    fun `asked by voice, offline`() {
        assertEquals(VoiceCommand.CarLog(LogPeriod.TODAY, fuel = false), parse("مشيت كام النهارده؟"))
        assertEquals(VoiceCommand.CarLog(LogPeriod.MONTH, fuel = true), parse("صرفت كام بنزين الشهر ده؟"))
        assertEquals(VoiceCommand.CarLog(LogPeriod.WEEK, fuel = false), parse("how far did I drive this week"))
        assertEquals(VoiceCommand.CarLog(LogPeriod.TODAY, fuel = false), parse("quanti km ho fatto oggi"))
        assertEquals(VoiceCommand.CarLog(LogPeriod.MONTH, fuel = true), parse("quanta benzina ho consumato questo mese"))
        assertEquals(VoiceCommand.CarLog(LogPeriod.MONTH, fuel = true), parse("how much fuel did I use"))
        assertEquals(VoiceCommand.CarLog(LogPeriod.WEEK, fuel = true), parse("استهلكت كام بنزين الاسبوع ده"))
    }

    @Test
    fun `other wishes stay what they were`() {
        assertEquals(VoiceCommand.Tires, parse("الكاوتش عامل ايه"))
        assertEquals(VoiceCommand.Trips, parse("المشاوير"))
        assertFalse(parse("وديني البنزينة") is VoiceCommand.CarLog)
        assertNull(CarLogQuery.parse(CommandParser.normalize("how much fuel is left")))
        assertNull(CarLogQuery.parse(CommandParser.normalize("كام كيلو للبيت")))
        assertNull(CarLogQuery.parse(CommandParser.normalize("how far is the drive to Alexandria")))
    }

    @Test
    fun `the online assistant's trips tool takes the log questions`() {
        fun r(vararg p: Pair<String, Any?>) = CloudTools.result("recent_trips", mapOf(*p)) { _, _ -> null }
        assertEquals(CloudResult.Command(VoiceCommand.Trips), r())
        assertEquals(CloudResult.Command(VoiceCommand.CarLog(LogPeriod.MONTH, true)), r("about" to "fuel"))
        assertEquals(CloudResult.Command(VoiceCommand.CarLog(LogPeriod.WEEK, false)), r("about" to "distance", "period" to "week"))
        assertEquals(CloudResult.Command(VoiceCommand.CarLog(LogPeriod.TODAY, false)), r("period" to "today"))
    }

    @Test
    fun weekKilometresDayByDay() {
        val zone = java.time.ZoneOffset.UTC
        // Tuesday 2026-12-08 noon; the week from Saturday 2026-12-05
        val now = java.time.LocalDateTime.of(2026, 12, 8, 12, 0).toInstant(zone).toEpochMilli()
        fun at(day: Int, hour: Int) = java.time.LocalDateTime.of(2026, 12, day, hour, 0).toInstant(zone).toEpochMilli()
        val trips = listOf(
            TripRecord(at(5, 9), at(5, 10), 3.0, null, null),
            TripRecord(at(5, 20), at(5, 21), 2.0, null, null),
            TripRecord(at(8, 8), at(8, 9), 1.5, null, null),
            TripRecord(at(4, 8), at(4, 9), 9.0, null, null), // last week
        )
        assertEquals(listOf(5.0, 0.0, 0.0, 1.5, 0.0, 0.0, 0.0), TripTotalsRules.byDay(trips, now, zone, java.time.DayOfWeek.SATURDAY))
    }
}

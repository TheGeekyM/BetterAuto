package com.simoneluconi.betterauto.history

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.EtaText
import com.simoneluconi.betterauto.voice.VoiceCommand
import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class VisitRulesTest {
    private val zone = ZoneId.of("Africa/Cairo")
    /** A Thursday. */
    private val day = LocalDate.of(2026, 11, 19)

    private fun at(h: Int, m: Int, s: Int = 0, date: LocalDate = day) = LocalDateTime.of(date, java.time.LocalTime.of(h, m, s)).atZone(zone).toInstant().toEpochMilli()

    private val home = 30.0444 to 31.2357
    private val work = 30.0700 to 31.2100
    private val gym = 30.0500 to 31.2600
    private val cafe = 30.0300 to 31.2200

    /** A day: from home at 9 (a dongle dropping the first session), work until 5, the gym, home at 8. */
    private fun dayLog(withCafe: Boolean): List<Visit> {
        var v = VisitLog.started(emptyList(), at(8, 58), home.first, home.second)
        // The dongle drops the first session within a minute: the same drive
        v = VisitLog.ended(v, at(8, 59), home.first + 0.0002, home.second)
        v = VisitLog.started(v, at(8, 59, 30), home.first, home.second)
        v = VisitLog.ended(v, at(9, 32), work.first, work.second, stillSince = at(9, 30), name = "Work")
        v = VisitLog.started(v, at(17, 0), work.first + 0.0003, work.second)
        v = VisitLog.ended(v, at(17, 25), gym.first, gym.second, name = "Gold's Gym")
        v = VisitLog.started(v, at(18, 30), gym.first, gym.second)
        // A short stop on the way is no visit
        v = VisitLog.stopped(v, at(18, 45), at(18, 48), 30.04, 31.24)
        if (withCafe) {
            // The car stood 20 minutes by a café, the session still up: from the GPS
            val stops = StopDetector()
            var stop: StopDetector.Stop? = null
            var t = at(19, 0)
            var i = 0
            while (t <= at(19, 20)) {
                stops.fix(cafe.first + (i % 3) * 0.0001, cafe.second, t)
                t += 30_000L
                i++
            }
            stop = stops.fix(cafe.first + 0.01, cafe.second, at(19, 21))
            assertNotNull(stop)
            v = VisitLog.stopped(v, stop!!.from, stop.to, stop.latitude, stop.longitude, road = "Corniche")
        }
        return VisitLog.ended(v, at(20, 1), home.first, home.second, stillSince = at(19, 58))
    }

    @Test
    fun visitsFromStopsAndDrives() {
        val v = dayLog(withCafe = true)
        assertEquals(5, v.size)
        // Home before the history began, left at the second session's start (the first was the same drive)
        assertEquals(Visit(VisitLog.round(home.first), VisitLog.round(home.second), null, at(8, 59, 30)), v[0])
        assertEquals(at(9, 30), v[1].arrive)
        assertEquals(at(17, 0), v[1].leave)
        assertEquals("Work", v[1].name)
        assertEquals("Gold's Gym", v[2].name)
        assertEquals(at(19, 0), v[3].arrive)
        assertEquals(at(19, 21), v[3].leave)
        assertEquals("Corniche", v[3].road)
        // Still at home
        assertEquals(at(19, 58), v[4].arrive)
        assertNull(v[4].leave)
        // Rounded to about 50 m: never the exact position
        assertTrue(v.all { Math.abs(it.latitude * 2000 - Math.round(it.latitude * 2000)) < 1e-6 })
    }

    @Test
    fun aQuickRestartIsNoVisit() {
        var v = VisitLog.ended(emptyList(), at(10, 0), cafe.first, cafe.second)
        v = VisitLog.started(v, at(10, 3), cafe.first, cafe.second)
        assertTrue(v.isEmpty())
        // A drive that starts far from where the last ended: the stay there has no known end
        v = VisitLog.ended(emptyList(), at(10, 0), cafe.first, cafe.second)
        v = VisitLog.started(v, at(12, 0), work.first, work.second)
        assertEquals(2, v.size)
        assertNull(v[0].leave)
        assertEquals(at(12, 0), v[1].leave)
    }

    @Test
    fun aLateFirstFixIsNotTheStart() {
        val evening = VisitLog.ended(emptyList(), at(20, 0), home.first, home.second)
        // The GPS came two minutes and 2 km down the road: home is still left at the session's start
        val v = VisitLog.started(evening, at(9, 0, date = day.plusDays(1)), work.first, work.second, fixAt = at(9, 2, date = day.plusDays(1)))
        assertEquals(1, v.size)
        assertEquals(at(9, 0, date = day.plusDays(1)), v[0].leave)
        // A link that dropped mid-drive, back 3 minutes later far on: still the same drive, no start place made up
        val drop = VisitLog.ended(emptyList(), at(10, 0), cafe.first, cafe.second)
        assertTrue(VisitLog.started(drop, at(10, 3), work.first, work.second).isEmpty())
    }

    @Test
    fun daysAcrossMidnight() {
        var v = dayLog(withCafe = false)
        // The next day: home until 9:10, a friend's until past midnight
        val next = day.plusDays(1)
        v = VisitLog.started(v, at(9, 10, date = next), home.first, home.second)
        v = VisitLog.ended(v, at(23, 30, date = next), cafe.first, cafe.second)
        v = VisitLog.started(v, at(0, 40, date = next.plusDays(1)), cafe.first, cafe.second)
        val now = at(12, 0, date = next.plusDays(1))
        val thursday = VisitDays.day(v, day, zone, now)
        val friday = VisitDays.day(v, next, zone, now)
        val saturday = VisitDays.day(v, next.plusDays(1), zone, now)
        // The night at home is the last stay of one day and the first of the next
        assertTrue(thursday.last().endsAfter)
        assertEquals(thursday.last().visit, friday.first().visit)
        assertTrue(friday.first().startsBefore)
        // The evening at the friend's, over midnight, in both
        assertEquals(friday.last().visit, saturday.first().visit)
        assertTrue(friday.last().endsAfter && saturday.first().startsBefore)
        assertEquals(1, saturday.size)
        // Home before the history began is not known the day before
        assertTrue(VisitDays.day(v, day.minusDays(1), zone, now).isEmpty())
    }

    @Test
    fun dayAsked() {
        val thursday = day
        assertEquals(thursday, VisitDays.date(thursday, 0, null))
        assertEquals(thursday.minusDays(1), VisitDays.date(thursday, 1, null))
        assertEquals(thursday.minusDays(3), VisitDays.date(thursday, null, DayOfWeek.MONDAY))
        // "On Thursday", asked on a Thursday: last week's
        assertEquals(thursday.minusDays(7), VisitDays.date(thursday, null, DayOfWeek.THURSDAY))
    }

    @Test
    fun retention() {
        val now = at(12, 0)
        val old = Visit(1.0, 1.0, now - 40 * VisitLog.DAY_MS, now - 40 * VisitLog.DAY_MS + 3_600_000)
        val recent = Visit(1.0, 1.0, now - 10 * VisitLog.DAY_MS, now - 10 * VisitLog.DAY_MS + 3_600_000)
        val yearAgo = Visit(2.0, 2.0, now - 200 * VisitLog.DAY_MS, now - 200 * VisitLog.DAY_MS + 3_600_000)
        // The car has stood there since long ago: the stay it is at now is kept
        val open = Visit(3.0, 3.0, now - 100 * VisitLog.DAY_MS, null)
        val list = listOf(yearAgo, old, recent, open)
        assertEquals(listOf(recent, open), VisitLog.prune(list, now, HistoryKeep.DAYS_30))
        assertEquals(listOf(old, recent, open), VisitLog.prune(list, now, HistoryKeep.DAYS_90))
        assertEquals(list, VisitLog.prune(list, now, HistoryKeep.DAYS_365))
        assertTrue(VisitLog.prune(list, now, HistoryKeep.OFF).isEmpty())
    }

    @Test
    fun homeFromTheNightsAndNames() {
        val v = dayLog(withCafe = true).let { VisitLog.started(it, at(9, 0, date = day.plusDays(1)), home.first, home.second) }
            .let { VisitLog.ended(it, at(21, 0, date = day.plusDays(1)), home.first, home.second) }
        val now = at(12, 0, date = day.plusDays(3))
        val guess = VisitDays.homeGuess(v, zone, now)
        assertNotNull(guess)
        assertEquals(PlaceLabel.Home, PlaceNames.pick(v[0], guess, emptyList()))
        assertEquals(PlaceLabel.Work, PlaceNames.pick(v[1], guess, emptyList()))
        assertEquals(PlaceLabel.Named("Gold's Gym"), PlaceNames.pick(v[2], guess, emptyList()))
        // No name: the nearest known place, else the geocoder's area, else the road
        assertEquals(PlaceLabel.Near("Corniche"), PlaceNames.pick(v[3], guess, emptyList()))
        assertTrue(PlaceNames.wantsArea(v[3], guess, emptyList()))
        assertEquals(PlaceLabel.Named("Cilantro"), PlaceNames.pick(v[3], guess, listOf(KnownPlace("Cilantro", cafe.first, cafe.second + 0.0005))))
        assertEquals(PlaceLabel.Area("Zamalek"), PlaceNames.pick(v[3].copy(area = "Zamalek"), guess, emptyList()))
        assertFalse(PlaceNames.wantsArea(v[2], guess, emptyList()))
    }

    // --- what is said, with the app's own strings ------------------------------------------------------------------

    private fun strings(dir: String): Map<String, String> {
        val file = listOf("src/main/res/$dir/strings.xml", "app/src/main/res/$dir/strings.xml").map(::File).first { it.exists() }
        return Regex("<string name=\"(history_[a-z_]+)\">(.*?)</string>").findAll(file.readText())
            .associate { it.groupValues[1] to it.groupValues[2].replace("\\'", "'").replace("\\\"", "\"") }
    }

    private fun summary(dir: String, stays: List<DayStay>, labels: Map<Visit, String>, dayWord: String, arabicDigits: Boolean, max: Int = 4): String? {
        val s = strings(dir)
        fun f(key: String, vararg args: Any) = String.format(Locale.ROOT, s.getValue(key), *args)
        val homeWord = s.getValue("history_home")
        val words = VisitSummary.Words(
            left = { p, t -> f("history_left", p, t) },
            stayed = { p -> f("history_stayed", p) },
            wentUntil = { p, t -> f("history_went_until", p, t) },
            wentFor = { p, d -> f("history_went_for", p, d) },
            went = { p -> f("history_went", p) },
            thenUntil = { p, t -> f("history_then_until", p, t) },
            thenFor = { p, d -> f("history_then_for", p, d) },
            then = { p -> f("history_then", p) },
            back = { p, t -> if (p == homeWord) f("history_back_home", t) else f("history_back", p, t) },
            endedAt = { p, t -> f("history_ended_at", p, t) },
            stillAt = { p, t -> f("history_still_at", p, t) },
            more = { n -> if (arabicDigits) "و${EtaText.digits("$n", true)} أماكن تانية" else "$n more places" },
            first = { p -> f("history_first", p) },
            separator = s.getValue("history_separator"),
            sentence = { d, b -> f("history_sentence", d, b) },
        )
        // Twelve-hour, as Egyptians say it: "9", "5"
        val time = { at: Long ->
            val t = Instant.ofEpochMilli(at + 150_000L).atZone(zone)
            val h = (t.hour + 11) % 12 + 1
            val m = t.minute / 5 * 5
            EtaText.digits(if (m == 0) "$h" else "$h:%02d".format(m), arabicDigits)
        }
        val length = { m: Int ->
            when (m) {
                60 -> s.getValue("history_hour")
                30 -> s.getValue("history_half_hour")
                else -> f("history_minutes", EtaText.digits("$m", arabicDigits))
            }
        }
        return VisitSummary.compose(dayWord, stays, { labels.getValue(it) }, time, length, words, max)
    }

    private fun labelsFor(v: List<Visit>, ar: Boolean): Map<Visit, String> {
        val names = if (ar) listOf("البيت", "الشغل", "النادي", "كافيه", "البيت") else listOf("home", "work", "the gym", "a café", "home")
        return v.mapIndexed { i, visit -> visit to names[if (i == v.lastIndex) 4 else i] }.toMap()
    }

    @Test
    fun spokenDayInArabic() {
        val v = dayLog(withCafe = false)
        val stays = VisitDays.day(v, day, zone, at(12, 0, date = day.plusDays(1)))
        assertEquals(
            "امبارح نزلت من البيت الساعة ٩، رحت الشغل لحد ٥، وبعدين النادي ساعة، ورجعت البيت ٨",
            summary("values-ar", stays, labelsFor(v, ar = true), "امبارح", arabicDigits = true),
        )
    }

    @Test
    fun spokenDayInEnglish() {
        val v = dayLog(withCafe = true)
        val stays = VisitDays.day(v, day, zone, at(12, 0, date = day.plusDays(1)))
        assertEquals(
            "Yesterday you left home at 9, went to work until 5, then the gym for an hour, then a café for 20 minutes, and came back home at 8.",
            summary("values", stays, labelsFor(v, ar = false), "Yesterday", arabicDigits = false),
        )
        // At most a few places said, the others counted
        assertEquals(
            "Yesterday you left home at 9, went to work until 5, 2 more places, and came back home at 8.",
            summary("values", stays, labelsFor(v, ar = false), "Yesterday", arabicDigits = false, max = 2),
        )
    }

    @Test
    fun spokenTodayStillOut() {
        // Today, at the café since 19:00: "and you have been at…"
        val v = dayLog(withCafe = false).dropLast(1).let { VisitLog.ended(it, at(19, 0), cafe.first, cafe.second) }
        val stays = VisitDays.day(v, day, zone, at(19, 30))
        val labels = v.mapIndexed { i, visit -> visit to listOf("home", "work", "the gym", "a café")[i] }.toMap()
        assertEquals(
            "Today you left home at 9, went to work until 5, then the gym for an hour, and you have been at a café since 7.",
            summary("values", stays, labels, "Today", arabicDigits = false),
        )
        // A day with nothing recorded
        assertNull(summary("values", VisitDays.day(v, day.plusDays(5), zone, at(19, 30)), labels, "Today", arabicDigits = false))
    }

    // --- asked by voice -------------------------------------------------------------------------------------------

    private val parser = CommandParser(listOf("Ahmed"))

    @Test
    fun whereDidIGo() {
        assertEquals(VoiceCommand.Visits(1), parser.parse("روحت فين امبارح؟"))
        assertEquals(VoiceCommand.Visits(0), parser.parse("روحت فين النهارده"))
        assertEquals(VoiceCommand.Visits(null, DayOfWeek.THURSDAY), parser.parse("كنت فين يوم الخميس"))
        assertEquals(VoiceCommand.Visits(2), parser.parse("أنا رحت فين أول إمبارح"))
        assertEquals(VoiceCommand.Visits(0), parser.parse("مشيت فين النهارده"))
        assertEquals(VoiceCommand.Visits(1), parser.parse("where did I go yesterday"))
        assertEquals(VoiceCommand.Visits(0), parser.parse("Where have I been today?"))
        assertEquals(VoiceCommand.Visits(null, DayOfWeek.MONDAY), parser.parse("where was I on Monday"))
        assertEquals(VoiceCommand.Visits(1), parser.parse("dove sono stato ieri"))
        assertEquals(VoiceCommand.Visits(null, DayOfWeek.FRIDAY), parser.parse("dove sono andata venerdì"))
    }

    @Test
    fun otherQuestionsStayWhatTheyWere() {
        assertFalse(parser.parse("روح البيت") is VoiceCommand.Visits)
        assertFalse(parser.parse("روّحني البيت") is VoiceCommand.Visits)
        assertNull(HistoryQuery.parse(CommandParser.normalize("أنا فين")))
        assertNull(HistoryQuery.parse(CommandParser.normalize("where is my car")))
        assertNull(HistoryQuery.parse(CommandParser.normalize("فين أقرب بنزينة")))
        assertEquals(VoiceCommand.CarLog(com.simoneluconi.betterauto.carcare.LogPeriod.TODAY, fuel = false), parser.parse("مشيت كام النهارده؟"))
    }

    @Test
    fun askedOnline() {
        fun r(vararg input: Pair<String, Any?>) = CloudTools.result("recent_trips", mapOf(*input)) { _, _ -> null }
        assertEquals(CloudResult.Command(VoiceCommand.Visits(1)), r("about" to "places", "day" to "yesterday"))
        assertEquals(CloudResult.Command(VoiceCommand.Visits(0)), r("about" to "places"))
        assertEquals(CloudResult.Command(VoiceCommand.Visits(null, DayOfWeek.THURSDAY)), r("about" to "places", "day" to "thursday"))
        assertEquals(CloudResult.Command(VoiceCommand.Trips), r())
    }

    @Test
    fun keptAsJson() {
        val v = dayLog(withCafe = true).let { it + it[0].copy(area = "Zamalek, Cairo") }
        assertEquals(v, VisitStore.decode(VisitStore.encode(v)))
    }
}

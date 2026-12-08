package com.simoneluconi.betterauto.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DrowsyRulesTest {
    private val min = 60_000L
    private val t0 = 1_700_000_000_000L
    private fun at(h: Int, m: Int = 0) = h * 60 + m

    @Test
    fun nightRunsFromAnHourAfterSunsetToSunriseOverMidnight() {
        // Cairo in winter: sunset 17:00, sunrise 06:30
        val sunrise = at(6, 30)
        val sunset = at(17)
        assertFalse(DrowsyWindow.night(at(17, 59), sunrise, sunset))
        assertTrue(DrowsyWindow.night(at(18), sunrise, sunset))
        assertTrue(DrowsyWindow.night(at(23, 59), sunrise, sunset))
        assertTrue(DrowsyWindow.night(at(0), sunrise, sunset))
        assertTrue(DrowsyWindow.night(at(6, 29), sunrise, sunset))
        assertFalse(DrowsyWindow.night(at(6, 30), sunrise, sunset))
        assertFalse(DrowsyWindow.night(at(12), sunrise, sunset))
    }

    @Test
    fun aLateSunsetPutsTheStartPastMidnight() {
        // Far north in summer: sunset 23:30, so the window opens at 00:30
        assertFalse(DrowsyWindow.night(at(23, 45), at(4), at(23, 30)))
        assertTrue(DrowsyWindow.night(at(0, 30), at(4), at(23, 30)))
        assertTrue(DrowsyWindow.night(at(3, 59), at(4), at(23, 30)))
        assertFalse(DrowsyWindow.night(at(4), at(4), at(23, 30)))
    }

    @Test
    fun withoutTheSunElevenToFive() {
        assertFalse(DrowsyWindow.night(at(22, 59), null, null))
        assertTrue(DrowsyWindow.night(at(23), null, null))
        assertTrue(DrowsyWindow.night(at(2), null, null))
        assertFalse(DrowsyWindow.night(at(5), null, null))
        // Only one of the two known: the fallback too
        assertTrue(DrowsyWindow.night(at(23, 30), at(6), null))
    }

    @Test
    fun aLongDriveIsRiskyByDay() {
        assertFalse(DrowsyWindow.risky(at(12), at(6), at(17), 89 * min))
        assertTrue(DrowsyWindow.risky(at(12), at(6), at(17), 90 * min))
        assertTrue(DrowsyWindow.risky(at(20), at(6), at(17), 0L))
    }

    @Test
    fun checksComeEveryFifteenToTwentyFiveMinutesAtSpeed() {
        repeat(50) { seed ->
            val s = DrowsySchedule(Random(seed))
            assertFalse(s.update(t0, risky = true, speedKmh = 90.0))
            val gap = s.nextAt - t0
            assertTrue(gap in 15 * min..25 * min)
            assertFalse(s.update(s.nextAt - 1, risky = true, speedKmh = 90.0))
            assertTrue(s.update(s.nextAt, risky = true, speedKmh = 90.0))
        }
    }

    @Test
    fun slowOrUnknownSpeedWaitsWithoutLosingTheCheck() {
        val s = DrowsySchedule(Random(1))
        s.update(t0, risky = true, speedKmh = 90.0)
        val due = s.nextAt
        assertFalse(s.update(due, risky = true, speedKmh = 40.0))
        assertFalse(s.update(due, risky = true, speedKmh = null))
        assertFalse(s.update(due, risky = true, speedKmh = 50.0))
        assertEquals(due, s.nextAt)
        assertTrue(s.update(due + min, risky = true, speedKmh = 51.0))
    }

    @Test
    fun outsideTheWindowNothingIsArmed() {
        val s = DrowsySchedule(Random(1))
        s.update(t0, risky = true, speedKmh = 90.0)
        assertFalse(s.update(t0 + 30 * min, risky = false, speedKmh = 90.0))
        assertEquals(0L, s.nextAt)
        // Back in the window: a fresh wait, not an old check due at once
        assertFalse(s.update(t0 + 31 * min, risky = true, speedKmh = 90.0))
        assertTrue(s.nextAt >= t0 + 31 * min + 15 * min)
    }

    @Test
    fun noAnswerBringsTheNextCheckToTenMinutes() {
        val s = DrowsySchedule(Random(1))
        s.done(t0, DrowsyOutcome.NO_ANSWER)
        assertEquals(t0 + 10 * min, s.nextAt)
        s.done(t0, DrowsyOutcome.AWAKE)
        assertTrue(s.nextAt - t0 in 15 * min..25 * min)
        s.done(t0, DrowsyOutcome.SKIPPED)
        assertTrue(s.nextAt - t0 in 15 * min..25 * min)
    }

    @Test
    fun anyWordsOrEnoughSpeechIsAnAnswer() {
        assertTrue(DrowsyAnswer.awake("كشري", 0L))
        assertTrue(DrowsyAnswer.awake(null, 400L))
        assertTrue(DrowsyAnswer.awake("", 1_200L))
        assertFalse(DrowsyAnswer.awake(null, 399L))
        assertFalse(DrowsyAnswer.awake("  ", 0L))
    }

    @Test
    fun theCheckAndTheRestReminderKeepFiveMinutesApart() {
        assertFalse(DrowsyPairing.tooSoon(t0, 0L))
        assertTrue(DrowsyPairing.tooSoon(t0 + 4 * min, t0))
        assertFalse(DrowsyPairing.tooSoon(t0 + 5 * min, t0))
    }

    @Test
    fun aRestStopAheadBeatsACloserOneBehind() {
        // Driving north from Cairo: a café 2 km behind, a station 5 km ahead
        val lat = 30.0
        val lon = 31.2
        assertTrue(RestStopPick.ahead(lat, lon, 0f, 30.045, 31.2))
        assertFalse(RestStopPick.ahead(lat, lon, 0f, 29.982, 31.2))
        assertTrue(RestStopPick.ahead(lat, lon, null, 29.982, 31.2))
        // Heading 350°, a place at bearing 10°: 20° off, ahead
        assertTrue(RestStopPick.ahead(lat, lon, 350f, 30.045, 31.21))
        val places = listOf(Triple("cafe", 2.0, false), Triple("station", 5.0, true), Triple("far", 40.0, true))
        assertEquals("station", RestStopPick.pick(places, 25.0))
        assertEquals("cafe", RestStopPick.pick(places.filter { it.first != "station" }, 25.0))
        assertNull(RestStopPick.pick(listOf(Triple("far", 40.0, true)), 25.0))
    }
}

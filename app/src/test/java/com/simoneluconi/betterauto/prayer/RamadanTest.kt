package com.simoneluconi.betterauto.prayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Ramadan by the Umm al-Qura calendar. On the JVM ICU's `IslamicCalendar` is a stub, so [UmmAlQura] falls back to
 * java.time's `HijrahDate` (the same official tables): the expected days come from the calendar itself, and are only
 * checked to be near the published dates (Ramadan 1447 ≈ 18 Feb – 19 Mar 2026, 1448 ≈ 8 Feb – 9 Mar 2027).
 */
class RamadanTest {
    /** The days of Ramadan between January and April of [year], with [offset]. */
    private fun ramadanDays(year: Int, offset: RamadanOffset): List<LocalDate> {
        var d = LocalDate.of(year, 1, 1)
        val days = ArrayList<LocalDate>()
        while (d.year == year && d.monthValue <= 4) {
            if (Ramadan.isRamadan(d, offset)) days += d
            d = d.plusDays(1)
        }
        return days
    }

    private fun assertNear(expected: LocalDate, actual: LocalDate, what: String) =
        assertTrue("$what: $actual, expected about $expected", abs(ChronoUnit.DAYS.between(expected, actual)) <= 1)

    @Test
    fun ramadan2026And2027() {
        for ((year, first, last) in listOf(
            Triple(2026, LocalDate.of(2026, 2, 18), LocalDate.of(2026, 3, 19)),
            Triple(2027, LocalDate.of(2027, 2, 8), LocalDate.of(2027, 3, 9)),
        )) {
            val days = ramadanDays(year, RamadanOffset.NONE)
            assertTrue("$year: ${days.size} days", days.size in 29..30)
            // One run of days, no gaps
            assertEquals(days.size.toLong() - 1, ChronoUnit.DAYS.between(days.first(), days.last()))
            assertNear(first, days.first(), "$year first day")
            assertNear(last, days.last(), "$year last day")
            // The calendar's own: the first day is 1 Ramadan, the day after the last is Eid
            assertEquals(HijriDay(UmmAlQura.of(days.first())!!.year, 9, 1), UmmAlQura.of(days.first()))
            assertTrue(Ramadan.isEidAlFitr(days.last().plusDays(1), RamadanOffset.NONE))
            assertTrue(!Ramadan.isEidAlFitr(days.last(), RamadanOffset.NONE))
            assertTrue(!Ramadan.isEidAlFitr(days.last().plusDays(2), RamadanOffset.NONE))
        }
    }

    @Test
    fun theOffsetMovesTheWholeMonthByADay() {
        for (year in listOf(2026, 2027)) {
            val none = ramadanDays(year, RamadanOffset.NONE)
            assertEquals(none.map { it.plusDays(1) }, ramadanDays(year, RamadanOffset.LATER))
            assertEquals(none.map { it.minusDays(1) }, ramadanDays(year, RamadanOffset.EARLIER))
            val eid = none.last().plusDays(1)
            assertTrue(Ramadan.isEidAlFitr(eid.plusDays(1), RamadanOffset.LATER))
            assertTrue(Ramadan.isEidAlFitr(eid.minusDays(1), RamadanOffset.EARLIER))
            assertTrue(!Ramadan.isEidAlFitr(eid, RamadanOffset.LATER))
        }
    }

    @Test
    fun aDayOutsideTheCalendarIsNoRamadan() {
        val nothing = HijriCalendar { null }
        assertTrue(!Ramadan.isRamadan(LocalDate.of(2026, 3, 1), RamadanOffset.NONE, nothing))
        assertTrue(!Ramadan.isEidAlFitr(LocalDate.of(2026, 3, 20), RamadanOffset.NONE, nothing))
    }
}

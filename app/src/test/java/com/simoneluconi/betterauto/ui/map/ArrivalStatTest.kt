package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.carcare.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ArrivalStatTest {
    private val zone = ZoneId.of("Africa/Cairo")
    private fun at(day: Int, hour: Int = 9) = ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun trip(day: Int, minutes: Int, to: String = "Work") = TripRecord(at(day), at(day) + minutes * 60_000L, 10.0, null, null, to = to)

    @Test
    fun fastestThenNthThenFirstTime() {
        val trips = listOf(trip(2, 40), trip(3, 35), trip(4, 20, to = "Gym"))
        // 30 min beats 35 and 40
        assertEquals(ArrivalStat.Stat.Fastest(30), ArrivalStat.of(trips, "Work", at(8), at(8) + 30 * 60_000L, zone))
        // 50 min does not: the third drive here
        assertEquals(ArrivalStat.Stat.Nth(3), ArrivalStat.of(trips, "Work", at(8), at(8) + 50 * 60_000L, zone))
        assertNull(ArrivalStat.of(trips, "Mall", at(8), at(8) + 10 * 60_000L, zone))
    }
}

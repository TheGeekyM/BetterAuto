package com.simoneluconi.betterauto.carcare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class FuelLogTest {
    private val zone = ZoneId.of("Africa/Cairo")
    private fun at(day: Int) = ZonedDateTime.of(2026, 12, day, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
    private fun trip(day: Int, km: Double) = TripRecord(at(day) + 3_600_000, at(day) + 7_200_000, km, null, null)

    @Test
    fun monthSpendAndCostPerKm() {
        val fills = listOf(FillUp(at(1), 600.0, 40.0), FillUp(at(10), 500.0, null), FillUp(at(20), 700.0, null))
        // 100 + 300 km between the first and the last fill-up; the trip after the last one does not count yet
        val trips = listOf(trip(3, 100.0), trip(15, 300.0), trip(22, 80.0))
        val s = FuelLogRules.summary(fills, trips, at(25), zone)
        assertEquals(1800.0, s.monthCost, 0.001)
        assertEquals(3, s.monthFills)
        assertEquals(1100.0 / 400.0, s.perKm!!, 0.0001)
    }

    @Test
    fun noCostPerKmBeforeTwoFillUps() {
        assertNull(FuelLogRules.summary(listOf(FillUp(at(1), 600.0, null)), listOf(trip(3, 200.0)), at(25), zone).perKm)
    }
}

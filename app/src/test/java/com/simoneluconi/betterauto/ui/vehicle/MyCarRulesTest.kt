package com.simoneluconi.betterauto.ui.vehicle

import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.carcare.DriveStats
import com.simoneluconi.betterauto.carcare.ServiceDue
import com.simoneluconi.betterauto.carcare.ServiceItem
import com.simoneluconi.betterauto.carcare.ServiceKind
import com.simoneluconi.betterauto.carcare.TripRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class MyCarRulesTest {
    private val zone = ZoneId.of("Africa/Cairo")
    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 11, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun listsOnlyWhileTheCarStands() {
        assertFalse(MyCarRules.showLists(CarMotion.MOVING))
        assertTrue(MyCarRules.showLists(CarMotion.STANDING))
        // No data from the car: treated as standing, like the settings
        assertTrue(MyCarRules.showLists(CarMotion.UNKNOWN))
    }

    @Test
    fun overdueBeforeSoonAndTheNearestFirst() {
        val odometer = 50_000.0
        val oilSoon = ServiceItem(ServiceKind.OIL, true, 10_000, null, 40_300.0, 1L) // 300 km left
        val rotationSoon = ServiceItem(ServiceKind.TYRE_ROTATION, true, 10_000, null, 40_100.0, 1L) // 100 km left
        val brakesOverdue = ServiceItem(ServiceKind.BRAKES, true, 20_000, null, 29_000.0, 1L) // 1000 km past
        val now = at(22, 12)
        assertEquals(ServiceKind.BRAKES, MyCarRules.nextService(listOf(oilSoon, rotationSoon, brakesOverdue), odometer, now)?.first)
        assertEquals(ServiceKind.TYRE_ROTATION, MyCarRules.nextService(listOf(oilSoon, rotationSoon), odometer, now)?.first)
        assertEquals(ServiceDue.Soon(km = 100), MyCarRules.nextService(listOf(oilSoon, rotationSoon), odometer, now)?.second)
        // A disabled item is never named
        assertEquals(ServiceKind.OIL, MyCarRules.nextService(listOf(oilSoon, rotationSoon.copy(enabled = false)), odometer, now)?.first)
    }

    @Test
    fun nothingDueIsNoNextService() {
        val ok = ServiceItem(ServiceKind.OIL, true, 10_000, null, 49_000.0, 1L)
        val neverDone = ServiceItem(ServiceKind.BRAKES, true, 20_000, 365, null, 0L)
        assertNull(MyCarRules.nextService(listOf(ok, neverDone), 50_000.0, at(22, 12)))
        assertNull(MyCarRules.nextService(emptyList(), null, at(22, 12)))
    }

    @Test
    fun theDefaultOilChangeNeverRecordedIsNotUpToDate() {
        val now = at(22, 12)
        // The default items: oil on, never recorded
        assertTrue(MyCarRules.nothingRecorded(ServiceItem.Defaults, 50_000.0, now))
        val recorded = ServiceItem(ServiceKind.OIL, true, 10_000, null, 49_000.0, 1L)
        assertFalse(MyCarRules.nothingRecorded(listOf(recorded), 50_000.0, now))
        // Nothing turned on is not "not recorded"
        assertFalse(MyCarRules.nothingRecorded(ServiceItem.Defaults.map { it.copy(enabled = false) }, 50_000.0, now))
    }

    @Test
    fun twoColumnsUnlessEveryCardStaysWide() {
        // The 1280x720 reference: about 1070 dp across, four cards in two rows
        assertEquals(2, MyCarRules.columns(4, 1070f))
        // A very wide screen: all in one row
        assertEquals(4, MyCarRules.columns(4, 1500f))
        assertEquals(2, MyCarRules.columns(2, 700f))
        assertEquals(2, MyCarRules.columns(3, 700f))
        assertEquals(1, MyCarRules.columns(1, 300f))
    }

    @Test
    fun todaysScoreCountsOnlyTodaysScoredDrives() {
        val calm = DriveStats(movingMs = 30 * 60_000L)
        val harsh = DriveStats(harshBrakes = 5, movingMs = 30 * 60_000L)
        val yesterday = TripRecord(at(21, 9), at(21, 10), 20.0, null, null, drive = harsh)
        val today = TripRecord(at(22, 9), at(22, 10), 20.0, null, null, drive = calm)
        val unscored = TripRecord(at(22, 11), at(22, 12), 20.0, null, null)
        val now = at(22, 18)
        assertEquals(100, MyCarRules.todayScore(listOf(yesterday, today, unscored), now, zone))
        assertNull(MyCarRules.todayScore(listOf(yesterday, unscored), now, zone))
    }

    @Test
    fun lastTripIsTheLatestToEnd() {
        val a = TripRecord(at(22, 8), at(22, 9), 5.0, null, null)
        val b = TripRecord(at(22, 10), at(22, 11), 7.0, null, null)
        assertEquals(b, MyCarRules.lastTrip(listOf(b, a)))
        assertNull(MyCarRules.lastTrip(emptyList()))
    }
}

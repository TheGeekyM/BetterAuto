package com.simoneluconi.betterauto.ui.vehicle

import org.junit.Assert.assertEquals
import org.junit.Test

class VehicleOverviewTest {
    @Test
    fun compassPointRoundsToEightWinds() {
        assertEquals("N", compassPoint(0.0))
        assertEquals("NE", compassPoint(42.0))
        assertEquals("E", compassPoint(90.0))
        assertEquals("N", compassPoint(350.0))
        assertEquals("NW", compassPoint(-45.0))
    }

    @Test
    fun parkedForGrowsFromMinutesToDays() {
        assertEquals("45m", parkedFor(45 * 60_000L))
        assertEquals("13h 08m", parkedFor((13 * 60 + 8) * 60_000L))
        assertEquals("3d 4h", parkedFor((3 * 24 + 4) * 3_600_000L))
    }
}

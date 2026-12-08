package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.map.roads.SpeedLimit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedReadoutTest {
    @Test
    fun theRoadsLimitElseACamerasElseAGuess() {
        assertEquals(SpeedLimit(80, mph = false), SpeedReadout.limit(SpeedLimit(80, mph = false), 60))
        assertEquals(SpeedLimit(60, mph = false), SpeedReadout.limit(null, 60))
        assertNull(SpeedReadout.limit(null, null))
        assertNull(SpeedReadout.limit(null, 0))
        // A guess gives way to a camera's stated limit, and stands only without one
        val guess = SpeedLimit(100, mph = false, guessed = true)
        assertEquals(SpeedLimit(60, mph = false), SpeedReadout.limit(guess, 60))
        assertEquals(guess, SpeedReadout.limit(guess, null))
        assertTrue(SpeedReadout.over(106.0, guess))
    }

    @Test
    fun oneRoadAlertTheNearer() {
        assertNull(RoadAlerts.pick(null, null))
        assertEquals(RoadAlerts.Shown.HAZARD, RoadAlerts.pick(120.0, null))
        assertEquals(RoadAlerts.Shown.CAMERA, RoadAlerts.pick(null, 400.0))
        assertEquals(RoadAlerts.Shown.HAZARD, RoadAlerts.pick(120.0, 400.0))
        assertEquals(RoadAlerts.Shown.CAMERA, RoadAlerts.pick(250.0, 90.0))
        assertEquals(RoadAlerts.Shown.HAZARD, RoadAlerts.pick(100.0, 100.0))
    }

    @Test
    fun redOverTheCamerasLimitAtAll() {
        assertTrue(RoadAlerts.overCamera(81.0, 80))
        assertFalse(RoadAlerts.overCamera(80.0, 80))
        assertFalse(RoadAlerts.overCamera(120.0, null))
        assertFalse(RoadAlerts.overCamera(null, 80))
    }

    @Test
    fun overOnlyBeyondTheMargin() {
        val limit = SpeedLimit(80, mph = false)
        assertFalse(SpeedReadout.over(85.0, limit))
        assertTrue(SpeedReadout.over(85.5, limit))
        assertFalse(SpeedReadout.over(null, limit))
        assertFalse(SpeedReadout.over(200.0, null))
        // A limit in mph compared in km/h
        assertTrue(SpeedReadout.over(110.0, SpeedLimit(60, mph = true)))
    }

    @Test
    fun theNumberInTheDriversUnits() {
        assertEquals(100, SpeedReadout.shown(99.6, imperial = false))
        assertEquals(62, SpeedReadout.shown(100.0, imperial = true))
        assertEquals(0, SpeedReadout.shown(-0.4, imperial = false))
    }
}

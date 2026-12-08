package com.simoneluconi.betterauto.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The car's arrow: driving, standing (with hysteresis), estimated, last known; the accuracy ring. */
class PuckRulesTest {
    /** Feeds speeds one second apart from [start]. */
    private fun drive(start: PuckMotion, vararg speeds: Float?, estimated: Boolean = false, lost: Boolean = false): PuckMotion =
        speeds.foldIndexed(start) { i, m, v -> PuckRules.next(m, v, estimated, lost, at = i * 1_000L) }

    private val moving = PuckMotion(PuckLook.MOVING, standing = false)

    @Test
    fun parkedAtTheStartIsTheDotAfterThreeSeconds() {
        assertEquals(PuckLook.MOVING, drive(PuckMotion(), 0f).look)
        assertEquals(PuckLook.STOPPED, drive(PuckMotion(), 0f, 0f, 0f, 0f).look)
    }

    @Test
    fun drivingShowsTheArrow() {
        assertEquals(PuckLook.MOVING, drive(PuckMotion(), 12f).look)
    }

    @Test
    fun aMomentSlowIsNotStanding() {
        // Two seconds at a crawl at a light: still the arrow
        assertEquals(PuckLook.MOVING, drive(moving, 0f, 0f, 0f).look)
    }

    @Test
    fun threeSecondsStillIsTheDot() {
        assertEquals(PuckLook.STOPPED, drive(moving, 0f, 0f, 0f, 0f).look)
    }

    @Test
    fun creepingNeitherStopsNorStartsTheTimer() {
        // Creeping at 3 km/h in a queue keeps the arrow, and the slow seconds before it don't count
        assertEquals(PuckLook.MOVING, drive(moving, 0f, 0f, 0.8f, 0f, 0f).look)
        // Standing, creeping doesn't bring the arrow back
        val stopped = drive(moving, 0f, 0f, 0f, 0f)
        assertEquals(PuckLook.STOPPED, PuckRules.next(stopped, 0.8f, false, false, 5_000).look)
    }

    @Test
    fun drivingOffBringsTheArrowBackAtOnce() {
        val stopped = drive(moving, 0f, 0f, 0f, 0f)
        assertEquals(PuckLook.MOVING, PuckRules.next(stopped, 2f, false, false, 5_000).look)
    }

    @Test
    fun noSpeedKeepsTheState() {
        assertEquals(PuckLook.MOVING, drive(moving, null, null, null, null, null).look)
        // A source that never gives a speed shows the arrow, never a dot for the whole drive
        assertEquals(PuckLook.MOVING, drive(PuckMotion(), null, null, null, null, null).look)
        val stopped = drive(moving, 0f, 0f, 0f, 0f)
        assertEquals(PuckLook.STOPPED, PuckRules.next(stopped, null, false, false, 5_000).look)
    }

    @Test
    fun estimatedAndLastKnownComeFirst() {
        assertEquals(PuckLook.ESTIMATED, drive(moving, 15f, estimated = true).look)
        assertEquals(PuckLook.ESTIMATED, drive(moving, 0f, 0f, 0f, 0f, estimated = true).look)
        assertEquals(PuckLook.LAST_KNOWN, drive(moving, 15f, estimated = true, lost = true).look)
        assertEquals(PuckLook.LAST_KNOWN, PuckRules.next(moving, null, false, true, null).look)
    }

    @Test
    fun outOfTheTunnelTheMotionCarriesOn() {
        // The car stood in the tunnel: the live position after it is the dot, not an arrow for a moment
        val inTunnel = drive(moving, 0f, 0f, 0f, 0f, estimated = true)
        assertEquals(PuckLook.STOPPED, PuckRules.next(inTunnel, 0f, false, false, 5_000).look)
    }

    @Test
    fun theRingShowsOnlyForAVagueLivePosition() {
        assertNull(PuckRules.ringM(PuckLook.MOVING, 8f, null))
        assertNull(PuckRules.ringM(PuckLook.MOVING, 15f, null))
        assertEquals(20, PuckRules.ringM(PuckLook.MOVING, 19.6f, null))
        assertEquals(30, PuckRules.ringM(PuckLook.STOPPED, 30f, null))
        assertNull(PuckRules.ringM(PuckLook.ESTIMATED, 40f, null))
        assertNull(PuckRules.ringM(PuckLook.LAST_KNOWN, 40f, 40))
        assertNull(PuckRules.ringM(PuckLook.MOVING, null, 20))
    }

    @Test
    fun theRingHasHysteresis() {
        // Shown, it stays down to 12 m; hidden, it waits for over 15 m
        assertEquals(14, PuckRules.ringM(PuckLook.MOVING, 13.5f, 16))
        assertEquals(12, PuckRules.ringM(PuckLook.MOVING, 12.2f, 14))
        assertNull(PuckRules.ringM(PuckLook.MOVING, 11.5f, 12))
        assertNull(PuckRules.ringM(PuckLook.MOVING, 13.5f, null))
    }
}

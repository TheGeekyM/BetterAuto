package com.simoneluconi.betterauto.ui.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UTurnArrowTest {
    @Test
    fun aUToTheLeftThatComesBack() {
        // Driving north up to the turn at 30.0, 31.0; the route comes back 12 m to the west (left)
        val before = doubleArrayOf(29.9996, 31.0, 30.0, 31.0)
        val west = 12.0 / (111_320.0 * Math.cos(Math.toRadians(30.0)))
        val after = doubleArrayOf(30.0, 31.0, 29.9997, 31.0 - west)
        val u = uTurnArrow(before, after)!!
        val n = u.size / 2
        // Ends south of the turn, west of where it started, heading south
        assertTrue(u[2 * n - 2] < 30.0)
        assertTrue(u[2 * n - 1] < u[1])
        assertTrue(u[2 * n - 2] < u[2 * n - 4])
        // The U is at least 18 m across (9 m each side), however narrow the road
        val acrossM = (u[1] - u[2 * n - 1]) * 111_320.0 * Math.cos(Math.toRadians(30.0))
        assertEquals(18.0, acrossM, 0.5)
    }
}

package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.map.nav.Maneuver
import com.simoneluconi.betterauto.map.nav.ManeuverKind
import com.simoneluconi.betterauto.map.nav.NavRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Which maneuvers get the junction close-up, and how it is drawn. Invented coordinates. */
class JunctionRulesTest {
    private fun m(kind: ManeuverKind, exit: Int? = null, stop: Int? = null) = Maneuver(kind, "", null, "", "", 1, roundaboutExit = exit, stop = stop)
    private val split = listOf(JunctionLane(listOf(ManeuverKind.STRAIGHT), take = false), JunctionLane(listOf(ManeuverKind.SLIGHT_RIGHT), take = true))
    private val allGood = listOf(JunctionLane(listOf(ManeuverKind.STRAIGHT), take = true), JunctionLane(listOf(ManeuverKind.STRAIGHT), take = true))

    @Test
    fun bigRoundaboutsOnly() {
        assertTrue(JunctionRules.wanted(m(ManeuverKind.ROUNDABOUT, exit = 3), 300.0, emptyList(), highway = false))
        assertFalse(JunctionRules.wanted(m(ManeuverKind.ROUNDABOUT, exit = 1), 300.0, emptyList(), highway = false))
    }

    @Test
    fun exitsAndForksOnMotorwaysOnly() {
        assertTrue(JunctionRules.wanted(m(ManeuverKind.SLIGHT_RIGHT), 350.0, emptyList(), highway = true))
        assertFalse(JunctionRules.wanted(m(ManeuverKind.SLIGHT_RIGHT), 350.0, emptyList(), highway = false))
        // A candidate until the roads are read
        assertTrue(JunctionRules.candidate(m(ManeuverKind.SLIGHT_LEFT), 350.0, emptyList()))
        assertTrue(JunctionRules.candidate(m(ManeuverKind.KEEP_LEFT), 350.0, emptyList()))
        assertTrue(JunctionRules.wanted(m(ManeuverKind.RAMP_RIGHT), 350.0, emptyList(), highway = true))
        assertFalse(JunctionRules.candidate(m(ManeuverKind.MERGE), 350.0, emptyList()))
    }

    @Test
    fun lanesThatSplitMakeAnyTurnOne() {
        assertTrue(JunctionRules.wanted(m(ManeuverKind.LEFT), 200.0, split, highway = false))
        assertFalse(JunctionRules.wanted(m(ManeuverKind.LEFT), 200.0, allGood, highway = false))
        assertFalse(JunctionRules.lanesSplit(listOf(JunctionLane(emptyList(), take = true))))
    }

    @Test
    fun onlyWithinReachAndNeverForArrivals() {
        assertFalse(JunctionRules.wanted(m(ManeuverKind.ROUNDABOUT, exit = 4), 450.0, emptyList(), highway = false))
        assertFalse(JunctionRules.wanted(m(ManeuverKind.ROUNDABOUT, exit = 4), -5.0, emptyList(), highway = false))
        assertFalse(JunctionRules.wanted(m(ManeuverKind.ARRIVE), 100.0, split, highway = true))
        assertFalse(JunctionRules.wanted(m(ManeuverKind.RIGHT, stop = 0), 100.0, split, highway = true))
        assertFalse(JunctionRules.wanted(null, 100.0, split, highway = true))
    }

    @Test
    fun theApproachPointsUp() {
        // Driving east, then a right turn south at the second point
        val route = NavRoute(doubleArrayOf(10.0, 20.0, 10.0, 20.002, 9.998, 20.002), emptyList(), 440.0, 40.0)
        val shape = JunctionRules.shape(route, Maneuver(ManeuverKind.RIGHT, "", null, "", "", 1), emptyList())
        // The way in comes from below the junction (x near 0, y below 0), the way out goes right (x > 0)
        assertTrue(abs(shape.approach[0]) < 1.0)
        assertTrue(shape.approach[1] < -50.0)
        val end = shape.ahead.size - 2
        assertTrue(shape.ahead[end] > 50.0)
        assertTrue(abs(shape.ahead[end + 1]) < 1.0)
    }

    @Test
    fun otherRoadsAreCutAroundTheJunction() {
        val runs = JunctionRules.clip(doubleArrayOf(-300.0, 0.0, -50.0, 0.0, 0.0, 0.0, 50.0, 0.0, 300.0, 0.0), 120.0)
        assertEquals(1, runs.size)
        assertEquals(6, runs[0].size)
    }

    @Test
    fun pointBeforeWalksBackAlongTheWayIn() {
        // Straight up the y axis to the junction: 100 m long
        val approach = doubleArrayOf(0.0, -100.0, 0.0, -40.0, 0.0, 0.0)
        assertEquals(0.0 to -30.0, JunctionRules.pointBefore(approach, 30.0))
        assertEquals(0.0 to -70.0, JunctionRules.pointBefore(approach, 70.0))
        // Farther back than drawn: its start
        assertEquals(0.0 to -100.0, JunctionRules.pointBefore(approach, 400.0))
    }
}

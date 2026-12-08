package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.map.nav.Maneuver
import com.simoneluconi.betterauto.map.nav.ManeuverKind
import com.simoneluconi.betterauto.map.nav.NavRoute
import org.junit.Assert.assertEquals
import org.junit.Test

class RoundaboutTurnTest {
    // North into the roundabout, a little way round it, out to the east or the west
    private fun route(outLon: Double) = NavRoute(
        doubleArrayOf(30.0, 31.0, 30.0009, 31.0, 30.00095, 31.00005, 30.0009, 31.0 + outLon * 0.0001, 30.0009, 31.0 + outLon * 0.0011),
        emptyList(), 300.0, 30.0,
    )
    private val m = Maneuver(ManeuverKind.ROUNDABOUT, "", null, "", "", beginIndex = 1, exitIndex = 3)

    @Test
    fun exitRightAndLeft() {
        assertEquals(90.0, roundaboutTurn(route(1.0), m)!!.toDouble(), 3.0)
        assertEquals(-90.0, roundaboutTurn(route(-1.0), m)!!.toDouble(), 3.0)
    }
}

package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.nav.NavState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The parking places offered at the arrival, and the moment the card comes. Invented places. */
class ParkingRankTest {
    private val lat = 30.0
    private val lon = 31.0
    private fun p(name: String, dLat: Double) = Destination(name, null, lat + dLat, lon)

    @Test
    fun nearestToTheDestinationFirst() {
        // 0.001 degrees of latitude is about 111 m
        val found = listOf(p("Far", 0.006), p("Close", 0.001), p("Mid", 0.003), p("Next", 0.002))
        assertEquals(listOf("Close", "Next", "Mid"), ParkingRank.rank(found, lat, lon).map { it.first.name })
        assertEquals(111.0, ParkingRank.rank(found, lat, lon)[0].second, 1.0)
    }

    @Test
    fun tooFarTheDestinationItselfAndTwiceTheSameLeftOut() {
        val found = listOf(p("Here", 0.0), p("A", 0.002), p("A again", 0.0021), p("Away", 0.02))
        assertEquals(listOf("A"), ParkingRank.rank(found, lat, lon).map { it.first.name })
    }

    @Test
    fun theCardComesOnTheLastLegOnly() {
        val route = NavRoute(doubleArrayOf(lat, lon, lat + 0.01, lon), emptyList(), 1100.0, 100.0)
        assertTrue(ParkingRank.arriving(NavState(route, null, 0.0, 250.0, 30.0)))
        assertFalse(ParkingRank.arriving(NavState(route, null, 0.0, 450.0, 30.0)))
        assertFalse(ParkingRank.arriving(NavState(route, null, 0.0, 250.0, 30.0, stop = p("Stop", 0.0))))
        assertFalse(ParkingRank.arriving(NavState(route, null, 0.0, 250.0, 30.0, rerouting = true)))
        assertFalse(ParkingRank.arriving(null))
    }
}

class ArrivalLatchTest {
    private val route = NavRoute(doubleArrayOf(30.0, 31.0, 30.01, 31.0), emptyList(), 1100.0, 100.0)
    private val arriving = NavState(route, null, 0.0, 250.0, 30.0)

    @Test
    fun onARouteToTheDestination() {
        assertTrue(ParkingRank.latches(arriving, Destination("End", null, 30.0101, 31.0)))
    }

    @Test
    fun notOnTheOldRouteRightAfterTheTripChanged() {
        // A car park picked from the card, or a new destination farther away: the old route's arrival is not theirs
        assertFalse(ParkingRank.latches(arriving, Destination("Car park", null, 30.013, 31.0)))
        assertFalse(ParkingRank.latches(arriving, Destination("Far", null, 30.2, 31.0)))
        assertFalse(ParkingRank.latches(null, Destination("End", null, 30.01, 31.0)))
    }
}

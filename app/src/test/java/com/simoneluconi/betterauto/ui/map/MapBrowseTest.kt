package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.assist.PlaceKind
import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.map.nav.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The map's browsing layer: when the search shows, and where the Home and Work chips go. */
class MapBrowseTest {
    @Test
    fun searchShowsOnlyWithNoTripAndTheCarNotMoving() {
        assertTrue(MapBrowse.shown(tripPlaces = 0, guiding = false, motion = CarMotion.STANDING))
        // No data from the car counts as standing, as for the settings
        assertTrue(MapBrowse.shown(tripPlaces = 0, guiding = false, motion = CarMotion.UNKNOWN))
        assertFalse(MapBrowse.shown(tripPlaces = 0, guiding = false, motion = CarMotion.MOVING))
        assertFalse(MapBrowse.shown(tripPlaces = 0, guiding = true, motion = CarMotion.STANDING))
        // A trip waiting for its route is not browsing either
        assertFalse(MapBrowse.shown(tripPlaces = 1, guiding = false, motion = CarMotion.STANDING))
    }

    private val office = Destination("Office", "Some street 1", 30.05, 31.24)
    private val gym = Destination("Gym", null, 30.10, 31.30)
    private val casa = Destination("Casa", null, 30.00, 31.20)

    @Test
    fun homeIsTheSmartHomesPlaceFirst() {
        val smart = Destination("Our house", null, 29.9, 31.1)
        assertEquals(smart, MapBrowse.saved(PlaceKind.HOME, listOf(casa, office), smart))
    }

    @Test
    fun otherwiseTheNewestRecentCalledSo() {
        assertEquals(casa, MapBrowse.saved(PlaceKind.HOME, listOf(gym, casa, office), null))
        assertEquals(office, MapBrowse.saved(PlaceKind.WORK, listOf(gym, casa, office), null))
    }

    @Test
    fun aRecentAtTheSmartHomesPlaceIsHomeNotWork() {
        val smart = Destination("Our house", null, 30.05, 31.24)
        // A recent where the smart home is counts as home, never as work
        assertNull(MapBrowse.saved(PlaceKind.WORK, listOf(Destination("Flat", null, 30.05, 31.24)), smart))
    }

    @Test
    fun theSavedPlaceComesFirst() {
        val smart = Destination("Our house", null, 29.9, 31.1)
        val saved = Destination("New flat", null, 30.2, 31.4)
        // Saved by the driver: above the smart home and the names of the recents
        assertEquals(saved, MapBrowse.saved(PlaceKind.HOME, listOf(casa, office), smart, stored = saved))
        assertEquals(saved, MapBrowse.saved(PlaceKind.WORK, listOf(casa, office), smart, stored = saved))
        // Only home saved: work is still the guess
        assertEquals(office, MapBrowse.saved(PlaceKind.WORK, listOf(casa, office), smart, stored = null))
    }

    @Test
    fun nothingKnownIsNull() {
        assertNull(MapBrowse.saved(PlaceKind.HOME, listOf(gym), null))
        assertNull(MapBrowse.saved(PlaceKind.WORK, emptyList(), null))
    }
}

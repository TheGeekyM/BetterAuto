package com.simoneluconi.betterauto.map.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class PinNameTest {
    @Test
    fun streetThenAreaThenCoordinates() {
        assertEquals("Tahrir St", PlaceSearch.pinName("Tahrir St", "Dokki", lat = 30.0, lon = 31.0))
        // A house number or a plus code is no name: the area
        assertEquals("Dokki", PlaceSearch.pinName("12", "2CXM+4R", "Dokki", lat = 30.0, lon = 31.0))
        assertEquals("30.04440, 31.23570", PlaceSearch.pinName(null, "", lat = 30.0444, lon = 31.2357))
    }
}

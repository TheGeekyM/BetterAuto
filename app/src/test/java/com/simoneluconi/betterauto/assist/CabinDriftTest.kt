package com.simoneluconi.betterauto.assist

import org.junit.Assert.assertEquals
import org.junit.Test

class CabinDriftTest {
    @Test
    fun onlyMinutesInARowFarFromTheTargetCount() {
        assertEquals(1, CabinDrift.next(0, 25.5, 22))
        assertEquals(2, CabinDrift.next(1, 18.0, 22))
        assertEquals(0, CabinDrift.next(4, 23.5, 22))
        assertEquals(0, CabinDrift.next(4, null, 22))
    }

    @Test
    fun smartIsMildInsideWhateverTheWeather() {
        assertEquals(22, SmartCabin.target(null))
        assertEquals(22, SmartCabin.target(25.0))
        assertEquals(24, SmartCabin.target(36.0))
        assertEquals(25, SmartCabin.target(44.0))
        assertEquals(23, SmartCabin.target(10.0))
        assertEquals(24, SmartCabin.target(-3.0))
    }
}

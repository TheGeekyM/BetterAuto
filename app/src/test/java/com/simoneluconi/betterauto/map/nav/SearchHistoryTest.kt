package com.simoneluconi.betterauto.map.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    @Test
    fun newestFirstOnceAndCapped() {
        for (i in 1..10) Destinations.addSearch("place $i")
        Destinations.addSearch("  PLACE 9 ")
        Destinations.addSearch(" ")
        val list = Destinations.searches.value
        assertEquals("PLACE 9", list.first())
        assertEquals(1, list.count { it.equals("place 9", ignoreCase = true) })
        assertEquals(8, list.size)
        assertEquals("place 10", list[1])
    }
}

package com.simoneluconi.betterauto.map.roads

import com.simoneluconi.betterauto.settings.UnknownLimit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LimitGuessTest {
    private fun road(roadClass: String?, limit: SpeedLimit? = null, link: Boolean = false) =
        RoadState("Road", emptyList(), limit, roadClass, link)

    @Test
    fun egyptianUrbanDefaultsByClass() {
        assertEquals(100, LimitGuess.byClass("motorway"))
        assertEquals(90, LimitGuess.byClass("trunk"))
        assertEquals(80, LimitGuess.byClass("primary"))
        assertEquals(60, LimitGuess.byClass("secondary"))
        assertEquals(50, LimitGuess.byClass("tertiary"))
        assertEquals(50, LimitGuess.byClass("residential"))
        assertEquals(50, LimitGuess.byClass("unclassified"))
        // No guess where a default would mislead
        assertNull(LimitGuess.byClass("service"))
        assertNull(LimitGuess.byClass("unknown"))
        assertNull(LimitGuess.byClass(null))
    }

    @Test
    fun aSlipRoadIsSlower() {
        assertEquals(60, LimitGuess.byClass("motorway", link = true))
        assertEquals(50, LimitGuess.byClass("tertiary", link = true))
    }

    @Test
    fun theStatedLimitAlwaysWins() {
        val stated = SpeedLimit(120, mph = false)
        assertEquals(stated, LimitGuess.limit(road("motorway", stated), UnknownLimit.GUESS, 90))
        assertEquals(stated, LimitGuess.limit(road("motorway", stated), UnknownLimit.FIXED, 90))
        assertEquals(stated, LimitGuess.limit(road("motorway", stated), UnknownLimit.OFF, 90))
    }

    @Test
    fun aGuessIsMarkedAsOne() {
        // The log's "on a motorway road, level 1, 0 limit rule(s)": 100, guessed
        assertEquals(SpeedLimit(100, mph = false, guessed = true), LimitGuess.limit(road("motorway"), UnknownLimit.GUESS, 90))
        assertEquals(SpeedLimit(90, mph = false, guessed = true), LimitGuess.limit(road("residential"), UnknownLimit.FIXED, 90))
        // The fixed value on any road, even one of a class with no default
        assertEquals(SpeedLimit(80, mph = false, guessed = true), LimitGuess.limit(road("service"), UnknownLimit.FIXED, 80))
    }

    @Test
    fun nothingWhenOffOrNoRoad() {
        assertNull(LimitGuess.limit(road("motorway"), UnknownLimit.OFF, 90))
        assertNull(LimitGuess.limit(road("service"), UnknownLimit.GUESS, 90))
        assertNull(LimitGuess.limit(null, UnknownLimit.GUESS, 90))
        assertNull(LimitGuess.limit(null, UnknownLimit.FIXED, 90))
    }
}

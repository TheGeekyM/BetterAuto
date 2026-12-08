package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.map.nav.FasterRoute.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FasterRouteTest {
    private val five = 5 * 60.0

    @Test
    fun sameRoadsAreAlwaysTakenQuietly() {
        assertEquals(Action.REFRESH, FasterRoute.decide(30.0, sameRoads = true, five, TrafficReroute.ASK))
        assertEquals(Action.REFRESH, FasterRoute.decide(-60.0, sameRoads = true, five, TrafficReroute.OFF))
    }

    @Test
    fun otherRoadsFromTheThresholdUp() {
        assertEquals(Action.KEEP, FasterRoute.decide(4 * 60.0, sameRoads = false, five, TrafficReroute.ASK))
        assertEquals(Action.ASK, FasterRoute.decide(7 * 60.0, sameRoads = false, five, TrafficReroute.ASK))
        assertEquals(Action.SWITCH, FasterRoute.decide(five, sameRoads = false, five, TrafficReroute.SWITCH))
        assertEquals(Action.KEEP, FasterRoute.decide(20 * 60.0, sameRoads = false, five, TrafficReroute.OFF))
    }

    @Test
    fun aRefusedSavingIsNotOfferedAgain() {
        val declined = 7 * 60.0
        assertEquals(Action.KEEP, FasterRoute.decide(8 * 60.0, sameRoads = false, five, TrafficReroute.ASK, declined))
        // A threshold more than what was turned down: worth asking again
        assertEquals(Action.ASK, FasterRoute.decide(12 * 60.0, sameRoads = false, five, TrafficReroute.ASK, declined))
    }

    @Test
    fun minutesSaid() {
        assertEquals(7, FasterRoute.minutes(7 * 60.0 + 40))
        assertEquals(1, FasterRoute.minutes(10.0))
    }

    @Test
    fun notAskedAgainTooSoon() {
        val gap = FasterRoute.MIN_ASK_GAP_MS
        assertEquals(Action.KEEP, FasterRoute.decide(20 * 60.0, sameRoads = false, five, TrafficReroute.ASK, sinceAskedMs = gap - 1))
        assertEquals(Action.ASK, FasterRoute.decide(20 * 60.0, sameRoads = false, five, TrafficReroute.ASK, sinceAskedMs = gap))
        // Taken without asking: no question to space out
        assertEquals(Action.SWITCH, FasterRoute.decide(20 * 60.0, sameRoads = false, five, TrafficReroute.SWITCH, sinceAskedMs = 0))
        // The same roads, fresher times: always
        assertEquals(Action.REFRESH, FasterRoute.decide(60.0, sameRoads = true, five, TrafficReroute.ASK, sinceAskedMs = 0))
    }

    @Test
    fun theAnswers() {
        for (yes in listOf("آه", "اه", "أيوه", "yes", "غيّر", "غير", "غيري", "ايوه غير", "switch", "yes please switch", "take it", "خد الأسرع", "cambia"))
            assertEquals(yes, true, FasterRoute.answer(yes))
        for (no in listOf("لا", "لأ", "no", "متغيرش", "لا متغيّرش", "خليك", "كمل على نفس الطريق", "don't switch", "don't change it", "keep going", "non cambiare"))
            assertEquals(no, false, FasterRoute.answer(no))
        assertNull(FasterRoute.answer(""))
        assertNull(FasterRoute.answer("شغلي أغنية لعمرو دياب"))
        // Someone talking in the car is no answer
        assertNull(FasterRoute.answer("we should change the plan for dinner tonight maybe"))
    }
}

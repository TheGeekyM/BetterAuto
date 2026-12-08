package com.simoneluconi.betterauto.voice

import com.simoneluconi.betterauto.voice.EtaFollowUp.Update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Keep them updated": when one more message goes to the person the arrival time was sent to. */
class EtaFollowUpTest {
    private val min = 60_000L
    private val t0 = 1_700_000_000_000L

    /** Sent at [t0] with [left] minutes to go. */
    private fun told(left: Double) = EtaFollowUp(t0 + (left * min).toLong(), left * 60)

    /** At [at] minutes after the send, [left] minutes to go. */
    private fun EtaFollowUp.at(at: Double, left: Double) = next(t0 + (at * min).toLong(), left * 60)

    @Test
    fun onTimeNothingIsSent() {
        val f = told(30.0)
        // The arrival stays at t0 + 30 min, give or take
        assertNull(f.at(5.0, 25.0))
        assertNull(f.at(10.0, 22.0)) // 2 minutes later than told
        assertNull(f.at(15.0, 11.0)) // 4 minutes earlier
        assertEquals(0, f.sent)
    }

    @Test
    fun aShiftOfFiveMinutesThatHolds() {
        val f = told(30.0)
        // Traffic: 6 minutes later than told, first seen now...
        assertNull(f.at(10.0, 26.0))
        // ...still so a minute on: one update
        assertEquals(Update.CHANGED, f.at(11.0, 25.0))
        // The new time is the one told: the same delay is not sent again
        assertNull(f.at(14.0, 22.0))
        assertNull(f.at(16.0, 20.0))
        assertEquals(1, f.sent)
    }

    @Test
    fun aShiftThatGoesAwayIsNotSent() {
        val f = told(30.0)
        assertNull(f.at(10.0, 27.0)) // 7 min late: a reroute's first guess
        assertNull(f.at(10.5, 20.0)) // back on time
        assertNull(f.at(11.5, 19.0))
        assertEquals(0, f.sent)
    }

    @Test
    fun earlierCountsToo() {
        val f = told(40.0)
        assertNull(f.at(5.0, 29.0)) // 6 minutes early
        assertEquals(Update.CHANGED, f.at(6.5, 27.5))
    }

    @Test
    fun threeMinutesBeforeTheArrival() {
        val f = told(25.0)
        assertNull(f.at(20.0, 5.0))
        assertEquals(Update.ALMOST, f.at(22.0, 3.0))
        // Once, and nothing after it
        assertNull(f.at(23.0, 2.0))
        assertTrue(f.done)
    }

    @Test
    fun noAlmostThereWhenTheFirstMessageWasAlreadyClose() {
        val f = told(5.0)
        assertNull(f.at(2.0, 3.0))
        assertNull(f.at(3.0, 2.0))
        assertEquals(0, f.sent)
        assertTrue(f.done)
    }

    @Test
    fun atMostTwoPerTrip() {
        val f = told(60.0)
        assertNull(f.at(10.0, 56.0))
        assertEquals(Update.CHANGED, f.at(11.0, 55.0)) // 6 late
        assertNull(f.at(20.0, 52.0))
        assertEquals(Update.CHANGED, f.at(21.0, 51.0)) // 6 later again
        assertTrue(f.done)
        // A third shift and the almost-there: nothing
        assertNull(f.at(30.0, 50.0))
        assertNull(f.at(31.0, 50.0))
        assertNull(f.at(78.0, 2.0))
        assertEquals(EtaFollowUp.MAX_UPDATES, f.sent)
    }

    @Test
    fun oneShiftThenAlmostThere() {
        val f = told(30.0)
        assertNull(f.at(10.0, 26.0))
        assertEquals(Update.CHANGED, f.at(11.0, 25.0))
        assertFalse(f.done)
        assertEquals(Update.ALMOST, f.at(33.0, 3.0))
        assertTrue(f.done)
    }

    @Test
    fun theCapIsForTheWholeTrip() {
        // The ETA sent again after one update: one more at most
        val f = EtaFollowUp(t0 + 30 * min, 30 * 60.0, sentBefore = 1)
        assertNull(f.at(10.0, 26.0))
        assertEquals(Update.CHANGED, f.at(11.0, 25.0))
        assertTrue(f.done)
        assertNull(f.at(33.0, 3.0))
    }
}

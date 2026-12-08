package com.simoneluconi.betterauto.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The phone's gyroscope in a holder: the car's turn about the vertical, whatever the phone's angle. */
class YawTrackerTest {
    // A phone upright in a holder, leaning back 30 degrees: "up" in the phone's axes
    private val up = doubleArrayOf(0.0, cos(Math.toRadians(30.0)), sin(Math.toRadians(30.0)))

    private fun feed(t: YawTracker, seconds: Double, clockwiseRadS: Double, wobbleRadS: Double = 0.0, startNs: Long = 0L): Long {
        var ns = startNs
        val step = 40_000_000L
        val n = (seconds * 1e9 / step).toInt()
        for (i in 0 until n) {
            ns += step
            t.onAccelerometer(up[0] * 9.81, up[1] * 9.81, up[2] * 9.81, ns)
            // Clockwise seen from above is negative about "up"; a wobble about the phone's x axis (level)
            val w = -clockwiseRadS
            val wobble = if (wobbleRadS == 0.0) 0.0 else wobbleRadS * sin(i * 0.7)
            t.onGyroscope(up[0] * w + wobble, up[1] * w, up[2] * w, ns)
        }
        return ns
    }

    @Test
    fun aTurnInAHolderIsMeasuredAboutTheVertical() {
        val t = YawTracker()
        var ns = feed(t, 4.0, 0.0)
        t.take()
        ns = feed(t, 5.0, Math.toRadians(18.0), startNs = ns)
        // 18 degrees a second to the right for 5 s
        assertEquals(90.0, t.take()!!, 2.0)
        feed(t, 2.0, Math.toRadians(-10.0), startNs = ns)
        assertEquals(-20.0, t.take()!!, 1.5)
    }

    @Test
    fun aBendWithItsSidewaysPullIsStillMeasured() {
        // A 5 s bend at 18 degrees a second, the car pressed sideways at 3 m/s2 (and braking at 2): the accelerometer
        // leans, the vertical must not
        val t = YawTracker()
        var ns = feed(t, 4.0, 0.0)
        t.take()
        val side = doubleArrayOf(1.0, 0.0, 0.0)
        val ahead = doubleArrayOf(0.0, -up[2], up[1])
        val w = -Math.toRadians(18.0)
        repeat(125) {
            ns += 40_000_000L
            t.onAccelerometer(up[0] * 9.81 + side[0] * 3 + ahead[0] * 2, up[1] * 9.81 + side[1] * 3 + ahead[1] * 2, up[2] * 9.81 + side[2] * 3 + ahead[2] * 2, ns)
            t.onGyroscope(up[0] * w, up[1] * w, up[2] * w, ns)
        }
        assertEquals(90.0, t.take()!!, 4.0)
    }

    @Test
    fun aPhoneInAHandSaysNothing() {
        val t = YawTracker()
        val ns = feed(t, 4.0, 0.0)
        t.take()
        feed(t, 3.0, Math.toRadians(10.0), wobbleRadS = 0.8, startNs = ns)
        assertNull(t.take())
    }

    @Test
    fun theBiasIsLearnedStanding() {
        val t = YawTracker()
        t.standing = true
        // A gyroscope reading 0.01 rad/s anticlockwise at rest
        var ns = 0L
        val step = 40_000_000L
        repeat(1000) {
            ns += step
            t.onAccelerometer(up[0] * 9.81, up[1] * 9.81, up[2] * 9.81, ns)
            t.onGyroscope(up[0] * 0.01, up[1] * 0.01, up[2] * 0.01, ns)
        }
        t.take()
        t.standing = false
        repeat(250) {
            ns += step
            t.onAccelerometer(up[0] * 9.81, up[1] * 9.81, up[2] * 9.81, ns)
            t.onGyroscope(up[0] * 0.01, up[1] * 0.01, up[2] * 0.01, ns)
        }
        assertEquals(0.0, t.take()!!, 0.2)
        assertEquals(1.0, sqrt(up[0] * up[0] + up[1] * up[1] + up[2] * up[2]), 1e-9)
    }
}

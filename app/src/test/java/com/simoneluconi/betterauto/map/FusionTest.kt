package com.simoneluconi.betterauto.map

import com.simoneluconi.betterauto.map.roads.RoadPath
import com.simoneluconi.betterauto.map.roads.RoadSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The fused position on synthetic tracks around Cairo (30.05 N): jitter, turns, a tunnel, the GPS back. */
class FusionTest {
    private val lat0 = 30.05
    private val lon0 = 31.24
    private val mLat = 111_195.0
    private val mLon = 111_195.0 * cos(Math.toRadians(lat0))

    private fun at(east: Double, north: Double) = (lat0 + north / mLat) to (lon0 + east / mLon)
    private fun metres(a: Pair<Double, Double>, lat: Double, lon: Double) = distanceM(a.first, a.second, lat, lon)

    @Test
    fun gpsJitterIsSmoothedOnAStraightRoad() {
        val f = Fusion()
        val rnd = Random(7)
        var rawSq = 0.0
        var fusedSq = 0.0
        var n = 0
        for (t in 0..120) {
            val truth = at(15.0 * t, 0.0)
            val (lat, lon) = at(15.0 * t + rnd.nextGaussian() * 5, rnd.nextGaussian() * 5)
            val e = f.update(lat, lon, 90f + rnd.nextGaussian().toFloat() * 2, 15f, 5f, t * 1000L)
            if (t >= 10) {
                rawSq += metres(truth, lat, lon).let { it * it }
                fusedSq += metres(truth, e.latitude, e.longitude).let { it * it }
                n++
            }
        }
        val raw = sqrt(rawSq / n)
        val fused = sqrt(fusedSq / n)
        assertTrue("fused $fused vs raw $raw", fused < raw * 0.75)
    }

    @Test
    fun standingStillTheCarDoesNotWander() {
        val f = Fusion()
        val rnd = Random(3)
        val truth = at(0.0, 0.0)
        var rawSq = 0.0
        var fusedSq = 0.0
        for (t in 0..90) {
            val (lat, lon) = at(rnd.nextGaussian() * 4, rnd.nextGaussian() * 4)
            val e = f.update(lat, lon, 45f, 0f, 6f, t * 1000L)
            if (t >= 10) {
                rawSq += metres(truth, lat, lon).let { it * it }
                fusedSq += metres(truth, e.latitude, e.longitude).let { it * it }
            }
        }
        assertTrue(sqrt(fusedSq) < sqrt(rawSq) * 0.5)
    }

    @Test
    fun aTurnIsFollowedClosely() {
        // A roundabout-sized circle (radius 60 m) at 12 m/s, exact fixes: the filter may lag only a little
        val f = Fusion()
        val r = 60.0
        val w = 12.0 / r
        var worst = 0.0
        for (t in 0..40) {
            val a = w * t
            val truth = at(r * sin(a), r * cos(a))
            val course = Math.toDegrees(a + PI / 2).toFloat() % 360
            val e = f.update(truth.first, truth.second, course, 12f, 4f, t * 1000L)
            if (t > 3) worst = maxOf(worst, metres(truth, e.latitude, e.longitude))
        }
        assertTrue("worst $worst m", worst < 4.0)
    }

    @Test
    fun throughATunnelTheCarFollowsTheRoad() {
        // A road bending by 90 degrees over 470 m (radius 300 m), as a polyline; the GPS drops at its start
        val radius = 300.0
        val pts = ArrayList<Double>()
        for (i in 0..30) {
            val a = PI / 2 * i / 30
            val (la, lo) = at(radius * sin(a), radius * cos(a) - radius)
            pts += la
            pts += lo
        }
        // A straight lead-in from the west
        val lead = doubleArrayOf(at(-400.0, 0.0).first, at(-400.0, 0.0).second) + pts.toDoubleArray()
        val road = RoadSegment("tunnel", null, emptyList(), "trunk", lead, emptyList())
        val ahead = RoadAhead { la, lo, b, m -> RoadPath.advance(listOf(road), road, la, lo, b, m)?.let { RoadStep(it.latitude, it.longitude, it.bearing) } }

        val f = Fusion()
        val v = 15.0
        // In on the lead-in, heading east, fixes every second
        for (t in 0..20) {
            val (la, lo) = at(-400.0 + v * t, 0.0)
            f.update(la, lo, 90f, v.toFloat(), 4f, t * 1000L)
        }
        // Then 25 s with no GPS: the car's speed only, nothing for the turns
        var e: Fusion.Estimate? = null
        for (t in 21..45) e = f.predict(t * 1000L, carSpeedMs = v, road = ahead)
        assertNotNull(e)
        assertTrue(f.predicting)
        // Truth: 675 m from the lead-in's start = 275 m along the bend
        val a = 275.0 / radius
        val truth = at(radius * sin(a), radius * cos(a) - radius)
        val off = metres(truth, e!!.latitude, e.longitude)
        assertTrue("off by $off m", off < 10.0)
        // Heading along the road, turned by the bend (about 52 degrees right of east)
        assertEquals(90.0 + Math.toDegrees(a), e.bearing!!.toDouble(), 6.0)

        // The GPS is back 12 m from the estimate: a glide, not a hop
        val back = at(radius * sin(a + v / radius), radius * cos(a + v / radius) - radius + 12)
        val first = f.update(back.first, back.second, e.bearing, v.toFloat(), 5f, 46_000L)
        val error = metres(back, first.latitude, first.longitude)
        assertTrue("first step leaves $error m to glide", error in 3.0..11.0)
        var later = first
        for (t in 47..50) {
            val p = at(radius * sin(a + v * (t - 45) / radius), radius * cos(a + v * (t - 45) / radius) - radius + 12)
            later = f.update(p.first, p.second, later.bearing, v.toFloat(), 5f, t * 1000L)
            if (t == 50) assertTrue(metres(p, later.latitude, later.longitude) < 3.0)
        }
    }

    @Test
    fun theEstimateStopsAfterAMinuteOr1500Metres() {
        val f = Fusion()
        f.update(lat0, lon0, 90f, 10f, 4f, 0L)
        f.update(at(10.0, 0.0).first, at(10.0, 0.0).second, 90f, 10f, 4f, 1_000L)
        for (t in 2..61) assertNotNull("at $t s", f.predict(t * 1000L, carSpeedMs = 10.0))
        assertTrue(f.exhausted(62_000L))
        assertNull(f.predict(62_000L, carSpeedMs = 10.0))

        val fast = Fusion()
        fast.update(lat0, lon0, 90f, 30f, 4f, 0L)
        fast.update(at(30.0, 0.0).first, at(30.0, 0.0).second, 90f, 30f, 4f, 1_000L)
        var t = 2
        while (fast.predict(t * 1000L, carSpeedMs = 30.0) != null) t++
        // 1.5 km at 30 m/s: 50 s of estimate (2..51), then it stands
        assertEquals(52, t)
        assertTrue(fast.gapMetres >= 1_500.0)
    }

    @Test
    fun withoutTheCarsSpeedOnlyAShortGap() {
        val f = Fusion()
        f.update(lat0, lon0, 90f, 10f, 4f, 0L)
        f.update(at(10.0, 0.0).first, at(10.0, 0.0).second, 90f, 10f, 4f, 1_000L)
        assertNotNull(f.predict(5_000L, carSpeedMs = null))
        assertNotNull(f.predict(11_000L, carSpeedMs = null))
        assertNull(f.predict(12_000L, carSpeedMs = null))
    }

    @Test
    fun aBigErrorWhenTheGpsComesBackIsAJump() {
        val f = Fusion()
        f.update(lat0, lon0, 90f, 10f, 4f, 0L)
        f.update(at(10.0, 0.0).first, at(10.0, 0.0).second, 90f, 10f, 4f, 1_000L)
        for (t in 2..20) f.predict(t * 1000L, carSpeedMs = 10.0)
        val fix = at(200.0, 80.0)
        val e = f.update(fix.first, fix.second, 90f, 10f, 5f, 21_000L)
        assertEquals(0.0, metres(fix, e.latitude, e.longitude), 0.01)
    }

    @Test
    fun oneWildFixIsLeftOutTwoAreTaken() {
        val f = Fusion()
        for (t in 0..10) f.update(at(10.0 * t, 0.0).first, at(10.0 * t, 0.0).second, 90f, 10f, 4f, t * 1000L)
        val wild = at(110.0, 150.0)
        val held = f.update(wild.first, wild.second, 90f, 10f, 4f, 11_000L)
        assertTrue(metres(at(110.0, 0.0), held.latitude, held.longitude) < 5.0)
        val again = at(120.0, 150.0)
        val taken = f.update(again.first, again.second, 90f, 10f, 4f, 12_000L)
        assertEquals(0.0, metres(again, taken.latitude, taken.longitude), 0.01)
    }

    @Test
    fun sampledTenTimesASecondTheCarMovesEvenly() {
        val f = Fusion()
        for (t in 0..10) f.update(at(15.0 * t, 0.0).first, at(15.0 * t, 0.0).second, 90f, 15f, 4f, t * 1000L)
        var last = f.sample(10_000L)!!
        for (ms in 10_100L..10_900L step 100L) {
            val s = f.sample(ms)!!
            val step = distanceM(last.latitude, last.longitude, s.latitude, s.longitude)
            assertEquals(1.5, step, 0.3)
            last = s
        }
        // The next fix lands where the samples were heading
        val next = f.update(at(165.0, 0.0).first, at(165.0, 0.0).second, 90f, 15f, 4f, 11_000L)
        assertTrue(distanceM(last.latitude, last.longitude, next.latitude, next.longitude) < 2.5)
    }

    @Test
    fun theSpeedometerScaleIsLearned() {
        val f = Fusion()
        // The car's speedometer 5 % high
        for (t in 0..200) f.update(at(20.0 * t, 0.0).first, at(20.0 * t, 0.0).second, 90f, 20f, 4f, t * 1000L, carSpeedMs = 21.0)
        assertEquals(20.0 / 21.0, f.speedScale, 0.005)
    }

    @Test
    fun aGyroscopeTurnsTheHeadingBetweenFixes() {
        val f = Fusion()
        f.update(lat0, lon0, 90f, 10f, 4f, 0L)
        f.update(at(10.0, 0.0).first, at(10.0, 0.0).second, 90f, 10f, 4f, 1_000L)
        // No GPS, no compass: the checked gyroscope says 30 degrees right
        val e = f.predict(2_000L, carSpeedMs = 10.0, turnDeg = 30.0)!!
        assertEquals(120.0, e.bearing!!.toDouble(), 0.1)
    }
}

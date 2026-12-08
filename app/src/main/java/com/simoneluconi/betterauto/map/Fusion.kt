package com.simoneluconi.betterauto.map

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Where [RoadAhead] put the car, and the road's way there (the way the car goes). */
internal data class RoadStep(val latitude: Double, val longitude: Double, val bearing: Double)

/** Moves a point [metres] on along the road the car is on (and the road it joins at the end), for a prediction through a gap. */
internal fun interface RoadAhead {
    fun advance(latitude: Double, longitude: Double, bearing: Double, metres: Double): RoadStep?
}

/**
 * The position the map draws, from every fix there is: a small Kalman filter on the position (the GPS weighed by its
 * accuracy against where the speed and heading say the car went), the heading from the GPS course blended with a
 * checked gyroscope's turn, and through a gap (a tunnel, under a flyover) the car carried on by its speed, along the
 * road it is on when there is one. The prediction is bounded ([MAX_GAP_MS], [MAX_GAP_M]); when the GPS comes back
 * a small error is glided away over a couple of seconds, a big one is a jump, as before.
 *
 * Pure: every time is passed in (milliseconds, any clock), so it can be fed from a recorded track.
 */
internal class Fusion {
    data class Estimate(val latitude: Double, val longitude: Double, val bearing: Float?, val speedMs: Float?)

    private var ready = false
    private var latitude = 0.0
    private var longitude = 0.0
    /** How far off the position may be: a variance, square metres, the same every way. */
    private var variance = 0.0
    private var heading: Double? = null
    private var speed = 0.0
    private var at = 0L

    /** What is still to glide away of the last correction, east and north metres; added to what is drawn. */
    private var offsetE = 0.0
    private var offsetN = 0.0

    private var lastGpsSpeed: Double? = null
    private var lastFixAt = 0L
    private var outlierHeld = false

    /** Moving on without a fix since the last one. */
    var predicting = false
        private set

    /** How far the prediction has carried the car since the last fix. */
    var gapMetres = 0.0
        private set

    /** The car's speed to the real one, learned against the GPS (a speedometer reads a few percent high). */
    var speedScale = 1.0
        private set

    /** What the last call did that the log should hear of (no position in it); null when nothing. */
    var event: String? = null
        private set

    /** Starts over at a position taken as it is (the first fix, one kept from before, one with no speed). */
    fun reset(latitude: Double, longitude: Double, bearing: Float?, speedMs: Float?, at: Long, accuracyM: Float? = null) {
        ready = true
        this.latitude = latitude
        this.longitude = longitude
        variance = measurementVariance(accuracyM)
        bearing?.let { heading = it.toDouble() }
        speed = speedMs?.toDouble() ?: 0.0
        lastGpsSpeed = speedMs?.toDouble()
        this.at = at
        lastFixAt = at
        offsetE = 0.0
        offsetN = 0.0
        predicting = false
        gapMetres = 0.0
        outlierHeld = false
    }

    /**
     * A fix from a GPS: [course] its heading (as [MapLocation.heading] keeps it), [turnDeg] the clockwise turn a checked
     * gyroscope saw since the last call, [carSpeedMs] the car's own speed, to learn its scale.
     */
    fun update(
        latitude: Double, longitude: Double, course: Float?, speedMs: Float?, accuracyM: Float?, at: Long,
        turnDeg: Double? = null, carSpeedMs: Double? = null,
    ): Estimate {
        event = null
        // The GPS's speed, else the car's (scaled): with neither nothing moves the estimate, so it is taken as it
        // comes; so is a fix after a long silence that was not predicted through
        val v = speedMs?.toDouble()?.coerceAtLeast(0.0) ?: carSpeedMs?.let { abs(it) * speedScale }
        if (!ready || v == null || (!predicting && at - this.at > RESYNC_MS)) {
            reset(latitude, longitude, course ?: heading?.toFloat(), v?.toFloat(), at, accuracyM)
            heading = course?.toDouble() ?: heading
            return output()
        }
        val dt = ((at - this.at) / 1000.0).coerceIn(0.0, MAX_STEP_S)
        if (speedMs != null) learnScale(v, carSpeedMs, accuracyM)

        // The heading first, so the step since the last fix goes along the mean of both
        val before = heading
        val turned = if (before != null && turnDeg != null && v >= MOVING_MS) norm(before + turnDeg) else before
        heading = when {
            course == null -> turned
            turned == null -> course.toDouble()
            v >= MOVING_MS -> blend(turned, course.toDouble(), courseGain(v, gyro = turnDeg != null))
            else -> turned
        }
        val mid = mean(before, heading)
        if (mid != null) move(mid, v * dt)
        variance += processNoise(v, dt)
        decay(dt)

        val r = measurementVariance(accuracyM)
        val (e, n) = offset(this.latitude, this.longitude, latitude, longitude)
        val d = sqrt(e * e + n * n)
        if (predicting) {
            predicting = false
            if (d >= BLEND_MAX_M) {
                event = "the GPS is back ${d.roundToInt()} m from the estimate, the car jumps there"
                take(latitude, longitude, accuracyM, at, v)
                return output()
            }
            val k = variance / (variance + r)
            correct(k * e, k * n, k)
            // Drawn where the estimate was, then glided to the fix: no hop sideways
            offsetE -= k * e * BLEND_FIRST
            offsetN -= k * n * BLEND_FIRST
            event = "the GPS is back ${d.roundToInt()} m from the estimate, glided"
        } else if (d > OUTLIER_M && d * d > OUTLIER_SIGMAS * OUTLIER_SIGMAS * (variance + r)) {
            if (!outlierHeld) {
                // One fix far from everything (a reflection off a building): left out once, taken if the next agrees
                outlierHeld = true
                event = "a fix ${d.roundToInt()} m off the track left out"
                this.at = at
                lastFixAt = at
                speed = v
                return output()
            }
            event = "fixes ${d.roundToInt()} m off the track twice, the car jumps there"
            take(latitude, longitude, accuracyM, at, v)
            return output()
        } else {
            outlierHeld = false
            val k = variance / (variance + r)
            correct(k * e, k * n, k)
        }
        this.at = at
        lastFixAt = at
        gapMetres = 0.0
        speed = v
        lastGpsSpeed = v
        return output()
    }

    /** No GPS, and it is gone for longer than the prediction may last: the position stands, labelled the last known. */
    fun exhausted(at: Long): Boolean = ready && (at - lastFixAt > MAX_GAP_MS || gapMetres >= MAX_GAP_M)

    /**
     * The car stands (its speed says so) during a gap: nothing moves, and the time standing doesn't count against the
     * estimate's bound (a queue in a tunnel is no drift).
     */
    fun stand(at: Long) {
        if (at > this.at) {
            decay((at - this.at) / 1000.0)
            lastFixAt += at - this.at
            this.at = at
        }
        speed = 0.0
    }

    /**
     * No GPS: the car carried on to [at] by [carSpeedMs] (negative in reverse; null when the car doesn't say, then the
     * last GPS speed, for a short gap only), turned by its [compassDeg] or a checked gyroscope's [turnDeg], along the
     * road when [road] knows it. Null when nothing can be predicted (no speed, or past the bounds).
     */
    fun predict(at: Long, carSpeedMs: Double?, turnDeg: Double? = null, compassDeg: Double? = null, road: RoadAhead? = null): Estimate? {
        event = null
        if (!ready || exhausted(at)) return null
        val v = carSpeedMs?.let { it * speedScale } ?: lastGpsSpeed?.takeIf { at - lastFixAt <= GPS_SPEED_GAP_MS } ?: return null
        val dt = ((at - this.at) / 1000.0).coerceIn(0.0, MAX_STEP_S)
        when {
            compassDeg != null -> heading = norm(compassDeg)
            turnDeg != null -> heading = heading?.let { norm(it + turnDeg) }
        }
        val metres = abs(v) * dt
        val h = heading
        if (h != null && metres > 0) {
            val way = if (v < 0) norm(h + 180) else h
            val step = road?.advance(latitude, longitude, way, metres)
            if (step != null) {
                latitude = step.latitude
                longitude = step.longitude
                // The road's way is the car's (a compass, when there is one, still says better)
                if (compassDeg == null) heading = if (v < 0) norm(step.bearing + 180) else step.bearing
            } else {
                move(way, metres)
            }
        }
        gapMetres += metres
        variance += processNoise(abs(v), dt) + (GAP_SPEED_SD * dt).let { it * it }
        decay(dt)
        if (!predicting) event = if (carSpeedMs != null) "car speed" else "last GPS speed"
        predicting = true
        speed = abs(v)
        this.at = at
        return output()
    }

    /**
     * Where the car is at [at], between two calls: moved on from the last estimate by its speed and heading, the glide
     * gone on. Changes nothing, so a renderer may ask as often as it draws. At most [SAMPLE_AHEAD_MS] ahead.
     */
    fun sample(at: Long): Estimate? {
        if (!ready) return null
        val dt = ((at - this.at).coerceIn(0L, SAMPLE_AHEAD_MS)) / 1000.0
        val h = heading
        var lat = latitude
        var lon = longitude
        if (h != null && speed >= STANDING_MS) {
            val (la, lo) = advance(lat, lon, h, speed * dt)
            lat = la
            lon = lo
        }
        val f = exp(-dt / BLEND_TAU_S)
        val (la, lo) = shift(lat, lon, offsetE * f, offsetN * f)
        return Estimate(la, lo, h?.toFloat(), speed.toFloat())
    }

    private fun output(): Estimate {
        val (lat, lon) = shift(latitude, longitude, offsetE, offsetN)
        return Estimate(lat, lon, heading?.toFloat(), speed.toFloat())
    }

    private fun take(latitude: Double, longitude: Double, accuracyM: Float?, at: Long, v: Double) {
        this.latitude = latitude
        this.longitude = longitude
        variance = measurementVariance(accuracyM)
        offsetE = 0.0
        offsetN = 0.0
        outlierHeld = false
        this.at = at
        lastFixAt = at
        gapMetres = 0.0
        speed = v
        lastGpsSpeed = v
    }

    private fun correct(e: Double, n: Double, k: Double) {
        val (lat, lon) = shift(latitude, longitude, e, n)
        latitude = lat
        longitude = lon
        variance *= (1 - k)
    }

    private fun move(bearing: Double, metres: Double) {
        if (metres == 0.0) return
        val (lat, lon) = advance(latitude, longitude, bearing, metres)
        latitude = lat
        longitude = lon
    }

    private fun decay(seconds: Double) {
        val f = exp(-seconds / BLEND_TAU_S)
        offsetE *= f
        offsetN *= f
    }

    /** The speedometer against the GPS, at a steady speed where both are good. */
    private fun learnScale(gpsMs: Double, carMs: Double?, accuracyM: Float?) {
        if (carMs == null || gpsMs < SCALE_MIN_MS || carMs < SCALE_MIN_MS || (accuracyM ?: 0f) > SCALE_ACCURACY_M) return
        val ratio = (gpsMs / carMs).coerceIn(SCALE_MIN, SCALE_MAX)
        speedScale += (ratio - speedScale) * SCALE_GAIN
    }

    companion object {
        /** Past these the prediction stops: the position stands as the last known one. */
        const val MAX_GAP_MS = 60_000L
        const val MAX_GAP_M = 1_500.0
        /** Without the car's speed, the last GPS speed carries the car only this long (under a bridge, not a tunnel). */
        const val GPS_SPEED_GAP_MS = 10_000L
        /** A correction smaller than this when the GPS comes back is glided away; a bigger one is a jump. */
        const val BLEND_MAX_M = 30.0
        /** How much of a correction is drawn at once; the rest fades over [BLEND_TAU_S]. */
        private const val BLEND_FIRST = 0.6
        private const val BLEND_TAU_S = 1.5
        private const val SAMPLE_AHEAD_MS = 2_000L
        /** A fix this far from the track, and well outside what both errors allow, is left out once. */
        private const val OUTLIER_M = 40.0
        private const val OUTLIER_SIGMAS = 4.0
        /** This long without a fix and without a prediction: start over from the next one. */
        private const val RESYNC_MS = 15_000L
        private const val MAX_STEP_S = 5.0
        /** Below this (about 5 km/h) the GPS course is noise. */
        private const val MOVING_MS = 1.5
        private const val STANDING_MS = 0.5

        /** Square metres a second the position may wander standing, and driving on top of the speed and heading errors. */
        private const val Q_STANDING = 0.3
        private const val Q_MOVING = 8.0
        private const val SPEED_SD = 0.5
        private const val HEADING_SD_RAD = 0.06
        /** Through a gap the speed is the car's (or an old one): less sure. */
        private const val GAP_SPEED_SD = 1.0
        /** A fix that says nothing of its accuracy: about a phone GPS's. */
        private const val DEFAULT_ACCURACY_M = 8.0
        private const val MIN_ACCURACY_M = 2.0

        private const val SCALE_MIN_MS = 8.0
        private const val SCALE_ACCURACY_M = 15f
        private const val SCALE_MIN = 0.9
        private const val SCALE_MAX = 1.1
        private const val SCALE_GAIN = 0.05

        private fun processNoise(v: Double, dt: Double): Double =
            if (v < STANDING_MS) Q_STANDING * dt
            else Q_MOVING * dt + (SPEED_SD * dt).let { it * it } + (v * HEADING_SD_RAD * dt).let { it * it }

        private fun measurementVariance(accuracyM: Float?): Double {
            val a = max(accuracyM?.toDouble() ?: DEFAULT_ACCURACY_M, MIN_ACCURACY_M)
            return a * a
        }

        /** How much of the GPS course is taken each fix: more at speed (it is steadier), less with a gyroscope turning the heading. */
        internal fun courseGain(speedMs: Double, gyro: Boolean): Double {
            val t = ((speedMs - MOVING_MS) / (10.0 - MOVING_MS)).coerceIn(0.0, 1.0)
            return if (gyro) 0.25 + 0.25 * t else 0.35 + 0.45 * t
        }

        private fun norm(deg: Double): Double = ((deg % 360) + 360) % 360

        /** [a] turned toward [b] by [k] of the way, the short way round. */
        private fun blend(a: Double, b: Double, k: Double): Double = norm(a + turnDeg(a.toFloat(), b.toFloat()) * k)

        private fun mean(a: Double?, b: Double?): Double? = when {
            a == null -> b
            b == null -> a
            else -> norm(a + turnDeg(a.toFloat(), b.toFloat()) / 2)
        }

        /** East and north metres from one point to another. */
        internal fun offset(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Pair<Double, Double> {
            val e = Math.toRadians(lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2)) * EARTH_M
            val n = Math.toRadians(lat2 - lat1) * EARTH_M
            return e to n
        }

        private fun shift(lat: Double, lon: Double, e: Double, n: Double): Pair<Double, Double> {
            if (e == 0.0 && n == 0.0) return lat to lon
            val metres = sqrt(e * e + n * n)
            val bearing = Math.toDegrees(atan2(e, n))
            return advance(lat, lon, bearing, metres)
        }

        private const val EARTH_M = 6_371_000.0
    }
}

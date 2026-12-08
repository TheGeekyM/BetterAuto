package com.simoneluconi.betterauto.map

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import kotlin.math.sqrt

/**
 * How the car turns, from the phone's own gyroscope: its rotation about the vertical, so it does not matter how the
 * phone sits in its holder. The vertical is the accelerometer's gravity, carried along by the gyroscope and pulled
 * to the accelerometer only slowly (braking or a bend pull it sideways for seconds). Only while the phone is steady:
 * turning about any other axis (held in a hand, picked up, tilted to a new angle) breaks the interval, and [take]
 * then says nothing. The gyroscope's bias is learned while the car stands. Pure: fed by [PhoneGyro].
 */
internal class YawTracker {
    private val gravity = DoubleArray(3)
    private var hasGravity = false
    private var lastAccelNs = 0L
    private var lastGyroNs = 0L
    /** How far the phone turned about level axes in the current window, degrees: a new angle in the holder. */
    private var tiltDeg = 0.0
    private var tiltFromNs = 0L
    private var reorientedAtNs = Long.MIN_VALUE / 2
    /** Smoothed rotation about the axes other than the vertical, rad/s. */
    private var wobble = 0.0
    private var bias = 0.0
    private var steadyNow = false

    /** Set by the caller while the car stands: then the vertical rate is the gyroscope's bias. */
    var standing = false

    private var sumDeg = 0.0
    private var samples = 0
    private var broken = false

    val steady: Boolean get() = steadyNow

    fun onAccelerometer(x: Double, y: Double, z: Double, tNs: Long) {
        val dt = if (lastAccelNs == 0L) 1.0 else ((tNs - lastAccelNs) / 1e9).coerceIn(0.0, 1.0)
        lastAccelNs = tNs
        if (!hasGravity) {
            gravity[0] = x; gravity[1] = y; gravity[2] = z
            hasGravity = true
        } else {
            // Slowly: the car's braking, its bends and the road's bumps are not the way down
            val a = dt / (GRAVITY_TAU_S + dt)
            gravity[0] += (x - gravity[0]) * a
            gravity[1] += (y - gravity[1]) * a
            gravity[2] += (z - gravity[2]) * a
        }
    }

    fun onGyroscope(x: Double, y: Double, z: Double, tNs: Long) {
        val dt = if (lastGyroNs == 0L) 0.0 else (tNs - lastGyroNs) / 1e9
        lastGyroNs = tNs
        if (!hasGravity || dt <= 0 || dt > MAX_DT_S) return
        // Gravity stays put in the world: in the phone's axes it turns against the phone's rotation
        val cx = y * gravity[2] - z * gravity[1]
        val cy = z * gravity[0] - x * gravity[2]
        val cz = x * gravity[1] - y * gravity[0]
        gravity[0] -= cx * dt
        gravity[1] -= cy * dt
        gravity[2] -= cz * dt
        val g = sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2])
        if (g < MIN_GRAVITY) return
        // Counter-clockwise seen from above is positive about "up" (what the accelerometer reads at rest)
        val up = (x * gravity[0] + y * gravity[1] + z * gravity[2]) / g
        val perp = sqrt((x * x + y * y + z * z - up * up).coerceAtLeast(0.0))
        wobble += (perp - wobble) * (dt / WOBBLE_TAU_S).coerceAtMost(1.0)
        tiltDeg += Math.toDegrees(perp) * dt
        if (tNs - tiltFromNs > TILT_WINDOW_NS) {
            if (tiltDeg > REORIENT_DEG) reorientedAtNs = tNs
            tiltDeg = 0.0
            tiltFromNs = tNs
        }
        if (tiltDeg > REORIENT_DEG) reorientedAtNs = tNs
        steadyNow = wobble < STEADY_RAD_S && tNs - reorientedAtNs > SETTLE_NS
        if (standing && steadyNow) bias += (up - bias) * (dt / BIAS_TAU_S).coerceAtMost(1.0)
        if (!steadyNow) broken = true
        // Clockwise degrees, as the compass turns
        sumDeg -= Math.toDegrees(up - bias) * dt
        samples++
    }

    /** Clockwise degrees turned since the last call, or null when the phone was not steady all along (or said nothing). */
    fun take(): Double? {
        val out = if (samples > 0 && !broken) sumDeg else null
        sumDeg = 0.0
        samples = 0
        broken = !steadyNow
        return out
    }

    private companion object {
        const val GRAVITY_TAU_S = 5.0
        const val WOBBLE_TAU_S = 1.0
        const val BIAS_TAU_S = 5.0
        /** Turning this fast about a level axis is a hand, not a holder on a road. */
        const val STEADY_RAD_S = 0.2
        /** Tilted this much about level axes within [TILT_WINDOW_NS]: a new angle in the holder (or a hand). */
        const val REORIENT_DEG = 10.0
        const val TILT_WINDOW_NS = 2_000_000_000L
        /** After a new angle in the holder, a moment to settle. */
        const val SETTLE_NS = 3_000_000_000L
        const val MAX_DT_S = 0.25
        const val MIN_GRAVITY = 5.0
    }
}

/** The phone's gyroscope and accelerometer for [YawTracker], heard only while the map's position is followed. */
internal object PhoneGyro : SensorEventListener {
    private val tracker = YawTracker()
    private var manager: SensorManager? = null
    private var thread: HandlerThread? = null

    /** False on a phone without a gyroscope. */
    @Volatile var available = false
        private set

    fun start(context: Context) {
        if (manager != null) return
        val sm = context.getSystemService(SensorManager::class.java) ?: return
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (gyro == null || accel == null) return
        val t = HandlerThread("BetterAuto gyro").also { it.start() }
        val handler = Handler(t.looper)
        sm.registerListener(this, gyro, SAMPLE_US, handler)
        sm.registerListener(this, accel, SAMPLE_US, handler)
        manager = sm
        thread = t
        available = true
    }

    fun stop() {
        manager?.unregisterListener(this)
        manager = null
        thread?.quitSafely()
        thread = null
        available = false
        synchronized(tracker) { tracker.take() }
    }

    /** See [YawTracker.take]. */
    fun take(): Double? = if (!available) null else synchronized(tracker) { tracker.take() }

    fun standing(value: Boolean) = synchronized(tracker) { tracker.standing = value }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        synchronized(tracker) {
            when (event.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> tracker.onGyroscope(v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), event.timestamp)
                Sensor.TYPE_ACCELEROMETER -> tracker.onAccelerometer(v[0].toDouble(), v[1].toDouble(), v[2].toDouble(), event.timestamp)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /** 25 a second: plenty for a car's turns. */
    private const val SAMPLE_US = 40_000
}

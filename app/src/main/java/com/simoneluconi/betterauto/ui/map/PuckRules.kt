package com.simoneluconi.betterauto.ui.map

import kotlin.math.roundToInt

/** What the car's arrow on the map shows. */
enum class PuckLook {
    /** A live position, driving: the arrow along the heading. */
    MOVING,

    /** A live position, standing for a few seconds: a dot with a small notch toward the heading. */
    STOPPED,

    /** No GPS (a tunnel): the position is worked out, the arrow dimmed with a slow pulse. */
    ESTIMATED,

    /** Only the last position known: a hollow grey arrow. */
    LAST_KNOWN,
}

/**
 * The arrow's state between positions: what it shows, whether the car counts as standing, and since when (the
 * position's [at], ms) it has been slow. Standing is what the speed says with some hysteresis, so a car creeping in a
 * queue doesn't flip between the arrow and the dot. Only a speed says it stands: a source without one (as
 * `MapLocation` reads it too) drives.
 */
data class PuckMotion(
    val look: PuckLook = PuckLook.MOVING,
    val standing: Boolean = false,
    val slowSince: Long? = null,
)

/** Pure rules for the car's arrow: its look from each position, and the accuracy ring. */
object PuckRules {
    /** Slower than this (m/s, under 2 km/h) for [STOP_AFTER_MS] the car stands. */
    const val STOP_BELOW_MS = 0.5f

    /** Faster than this (m/s, about 4 km/h) it drives again, at once. */
    const val MOVE_ABOVE_MS = 1.2f
    const val STOP_AFTER_MS = 3_000L

    /** The ring shows above this GPS accuracy (metres) and goes below [RING_OFF_M]. */
    const val RING_ON_M = 15f
    const val RING_OFF_M = 12f

    /** The ring's radius moves in steps of this (metres): the layer is touched only when it changes a step. */
    private const val RING_STEP_M = 2

    /**
     * The look after a position with [speedMs] (null: the source gave none, the car keeps its state) at [at] (ms, null
     * without a position). The last known one and an estimate say so first; a live position is the arrow or the dot.
     */
    fun next(prev: PuckMotion, speedMs: Float?, estimated: Boolean, lost: Boolean, at: Long?): PuckMotion {
        var standing = prev.standing
        var slowSince = prev.slowSince
        if (speedMs != null && at != null) {
            when {
                speedMs >= MOVE_ABOVE_MS -> {
                    standing = false
                    slowSince = null
                }
                speedMs < STOP_BELOW_MS -> {
                    val since = slowSince ?: at
                    slowSince = since
                    if (at - since >= STOP_AFTER_MS) standing = true
                }
                // Creeping: neither starts to stand nor drives off
                else -> slowSince = null
            }
        }
        val look = when {
            lost -> PuckLook.LAST_KNOWN
            estimated -> PuckLook.ESTIMATED
            standing -> PuckLook.STOPPED
            else -> PuckLook.MOVING
        }
        return PuckMotion(look, standing, slowSince)
    }

    /**
     * The accuracy ring's radius in metres (in steps), or null for none: only for a live position, on above
     * [RING_ON_M], off again below [RING_OFF_M] ([shownM]: the ring shown now).
     */
    fun ringM(look: PuckLook, accuracyM: Float?, shownM: Int?): Int? {
        if (look != PuckLook.MOVING && look != PuckLook.STOPPED || accuracyM == null) return null
        val on = if (shownM != null) accuracyM >= RING_OFF_M else accuracyM > RING_ON_M
        if (!on) return null
        return ((accuracyM / RING_STEP_M).roundToInt() * RING_STEP_M).coerceAtLeast(RING_OFF_M.roundToInt())
    }
}

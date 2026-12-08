package com.simoneluconi.betterauto.assist

/**
 * Pure decision for [AutoClimate]: given the cabin temperature at connect (and the outside one, when the car
 * shares it), whether the A/C is worth offering and the target to set. The target is weather-smart: on a
 * scorching or freezing day it is tempered a little, so cooling a 45 °C car does not blast an icy 18 °C and a
 * cold start does not aim too warm. Everything here is unit-free Celsius; the spoken line formats the unit.
 */
object AutoClimateRules {
    /** Cabin at or above this on connect: a cool-down is offered. */
    const val HOT_C = 28.0

    /** Cabin at or below this on connect: warming is offered. */
    const val COLD_C = 14.0

    enum class Action { NONE, COOL, WARM }

    data class Decision(val action: Action, val targetC: Int)

    fun decide(cabinC: Double?, outsideC: Double?): Decision = when {
        cabinC == null -> Decision(Action.NONE, 0)
        cabinC >= HOT_C -> Decision(Action.COOL, coolTarget(outsideC))
        cabinC <= COLD_C -> Decision(Action.WARM, warmTarget(outsideC))
        else -> Decision(Action.NONE, 0)
    }

    // A comfortable 22 °C, nudged up a touch when it is very hot outside so the cabin is not over-cooled.
    private fun coolTarget(outsideC: Double?): Int =
        (if (outsideC != null && outsideC >= 38.0) 23 else 22).coerceIn(18, 25)

    // A comfortable 23 °C, nudged up a touch when it is freezing outside.
    private fun warmTarget(outsideC: Double?): Int =
        (if (outsideC != null && outsideC <= 2.0) 24 else 23).coerceIn(20, 26)
}

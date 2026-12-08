package com.simoneluconi.betterauto.assist

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * The drowsy-driver check's rules ([DrowsyCheck]): when the risk is high, when the next check comes, what counts as
 * an answer. Pure (every clock passed in, wall-clock ms), so they are tested without a car.
 */

/**
 * The risk window: the night, from an hour after sunset to sunrise (23:00 to 05:00 when the sun's times are not
 * known), or a long stretch of driving ([LONG_DRIVE_MS], the same stretch as the rest reminder's).
 */
object DrowsyWindow {
    const val AFTER_SUNSET_MIN = 60
    const val FALLBACK_START_MIN = 23 * 60
    const val FALLBACK_END_MIN = 5 * 60
    const val LONG_DRIVE_MS = 90 * 60_000L

    /** Minutes of the day (0 to 1439); the night may run over midnight. */
    fun night(minuteOfDay: Int, sunriseMin: Int?, sunsetMin: Int?): Boolean {
        val known = sunriseMin != null && sunsetMin != null
        val start = if (known) (sunsetMin!! + AFTER_SUNSET_MIN) % DAY_MIN else FALLBACK_START_MIN
        val end = if (known) sunriseMin!! else FALLBACK_END_MIN
        return when {
            start == end -> false
            start < end -> minuteOfDay in start until end
            else -> minuteOfDay >= start || minuteOfDay < end
        }
    }

    /** [drivingMs]: the stretch driven so far, short stops included. */
    fun risky(minuteOfDay: Int, sunriseMin: Int?, sunsetMin: Int?, drivingMs: Long): Boolean =
        drivingMs >= LONG_DRIVE_MS || night(minuteOfDay, sunriseMin, sunsetMin)

    private const val DAY_MIN = 24 * 60
}

/** How a check went. */
enum class DrowsyOutcome {
    /** An answer to the first question. */
    AWAKE,
    /** An answer only after the louder second try. */
    AWAKE_SECOND,
    /** No answer twice: a rest was suggested, the next check comes sooner. */
    NO_ANSWER,
    /** Not a real check: cut short (a call, the driver's own turn, Cancel) or not said at all. */
    SKIPPED,
}

/**
 * When the next check comes: armed when the risk window opens, then every [EVERY_MS] give or take [JITTER_MS] (a
 * fixed beat would become noise), [RETRY_MS] after a check with no answer. Due only above [MIN_KMH]: in the city
 * traffic itself keeps the driver busy. A check due while something else talks waits ([DrowsyCheck]).
 */
class DrowsySchedule(private val random: Random = Random) {
    /** When the next check is due; 0: not armed (outside the window). */
    var nextAt = 0L
        private set

    /** True when a check is due now. [speedKmh]: null when not known. */
    fun update(now: Long, risky: Boolean, speedKmh: Double?): Boolean {
        if (!risky) {
            nextAt = 0L
            return false
        }
        if (nextAt == 0L) {
            nextAt = now + interval()
            return false
        }
        return now >= nextAt && (speedKmh ?: 0.0) > MIN_KMH
    }

    /** A check ended with [outcome] at [now]: the next one. */
    fun done(now: Long, outcome: DrowsyOutcome) {
        nextAt = now + if (outcome == DrowsyOutcome.NO_ANSWER) RETRY_MS else interval()
    }

    private fun interval(): Long = EVERY_MS + random.nextLong(-JITTER_MS, JITTER_MS + 1)

    companion object {
        const val EVERY_MS = 20 * 60_000L
        const val JITTER_MS = 5 * 60_000L
        const val RETRY_MS = 10 * 60_000L
        const val MIN_KMH = 50.0
    }
}

object DrowsyAnswer {
    /** Speech the microphone heard this long is an answer, even when no words came out of it (the road's noise). */
    const val MIN_SPEECH_MS = 400L

    /** Any real answer: words, or speech long enough. What was said does not matter (nor is it kept). */
    fun awake(words: String?, speechMs: Long): Boolean = !words.isNullOrBlank() || speechMs >= MIN_SPEECH_MS
}

/** The check and the rest reminder never talk within [GAP_MS] of each other. */
object DrowsyPairing {
    const val GAP_MS = 5 * 60_000L

    /** [otherAt]: when the other one last spoke (0: never). */
    fun tooSoon(now: Long, otherAt: Long): Boolean = otherAt > 0L && now - otherAt in 0 until GAP_MS
}

/** Which way a place lies from the car: a rest stop behind is not worth turning around for. */
object RestStopPick {
    /** [heading] in degrees from north, null when not known (then everything is ahead). */
    fun ahead(lat: Double, lon: Double, heading: Float?, placeLat: Double, placeLon: Double): Boolean {
        if (heading == null) return true
        val gap = abs(((bearing(lat, lon, placeLat, placeLon) - heading) % 360.0 + 540.0) % 360.0 - 180.0)
        return gap <= 90.0
    }

    /** The nearest of [places] (with their distance in km) ahead of the car, else the nearest at all, within [maxKm]. */
    fun <T> pick(places: List<Triple<T, Double, Boolean>>, maxKm: Double): T? {
        val near = places.filter { it.second <= maxKm }
        return (near.filter { it.third }.minByOrNull { it.second } ?: near.minByOrNull { it.second })?.first
    }

    internal fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }
}

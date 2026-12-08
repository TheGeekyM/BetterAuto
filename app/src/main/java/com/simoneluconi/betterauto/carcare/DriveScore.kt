package com.simoneluconi.betterauto.carcare

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The driving score: what a drive did (harsh braking and acceleration, time over the limit, idling), the score from it
 * and the week's. Pure (every clock is passed in, wall-clock ms), so it is tested with made-up speed series.
 *
 * Only from data we have: the speed (the car's, else the GPS's), the road's limit where the map data states it, the
 * engine's rpm. No cornering: nothing tells the sideways pull reliably. No phone accelerometer either: a phone in a
 * holder or a cup holder shakes with the road and turns with the car, and the speed's own change tells braking and
 * acceleration well enough once the samples are checked.
 */

/** What a drive did; [idleMs] null when the car never gave its rpm (idling not known, not zero). */
data class DriveStats(
    val harshBrakes: Int = 0,
    val harshAccels: Int = 0,
    /** Over the known limit by more than [DriveEvents.OVER_MARGIN_KMH], in runs of [DriveEvents.OVER_HOLD_MS] or more. */
    val overMs: Long = 0L,
    /** Moving on roads with a known limit: what [overMs] is a share of. */
    val limitMs: Long = 0L,
    /** The most over the limit, in a run held long enough (km/h). */
    val peakOverKmh: Double = 0.0,
    /** Standing with the engine on, beyond [DriveEvents.IDLE_FREE_MS] per stop. */
    val idleMs: Long? = null,
    val movingMs: Long = 0L,
) {
    /** Two parts of one drive (a link dropped and came back). */
    operator fun plus(o: DriveStats) = DriveStats(
        harshBrakes + o.harshBrakes,
        harshAccels + o.harshAccels,
        overMs + o.overMs,
        limitMs + o.limitMs,
        max(peakOverKmh, o.peakOverKmh),
        if (idleMs == null && o.idleMs == null) null else (idleMs ?: 0L) + (o.idleMs ?: 0L),
        movingMs + o.movingMs,
    )
}

/** Where the speed came from: the two are never mixed in one change (their offsets and delays differ). */
enum class SpeedSource { CAR, GPS }

/** A harsh brake or acceleration just counted: [ms2] the change (negative braking), at [kmh], for the log. */
data class HarshEvent(val area: DriveArea, val ms2: Double, val kmh: Double, val source: SpeedSource)

/**
 * Follows a drive. Two inputs:
 * - [speed]: every new speed sample, once (its own time). Braking and acceleration are the change of speed over a
 *   window of at least [WINDOW_MS], from samples of one source with no gap over [MAX_GAP_MS]; harsh when beyond
 *   [BRAKE_MS2] / [ACCEL_MS2] on [CONFIRM] windows in a row (one late packet bunching two samples, or one bad Doppler
 *   reading, must not make an event). A change no car can make (over [MAX_MS2]: a GPS jump, a tunnel's way out) is
 *   thrown away and the window starts again, as do a switch of source and a fix vaguer than [MAX_ACCURACY_M]. Below
 *   [MIN_KMH] nothing counts (parking). One event per stretch: it re-arms when the change drops back under the
 *   threshold.
 * - [tick]: about once a second, the time accounting: moving, over the limit, idling. A gap over [MAX_GAP_MS] counts
 *   nothing.
 */
class DriveEvents {
    private val window = ArrayDeque<Pair<Long, Double>>()
    private var source: SpeedSource? = null
    private var brakeRun = 0
    private var accelRun = 0
    private var brakeArmed = true
    private var accelArmed = true

    private var harshBrakes = 0
    private var harshAccels = 0
    private var lastTick = 0L
    private var movingMs = 0L
    private var limitMs = 0L
    private var overMs = 0L
    private var overRunMs = 0L
    private var overRunPeak = 0.0
    private var peakOver = 0.0
    private var rpmSeen = false
    private var idleMs = 0L
    private var stopMs = 0L

    /** A speed sample at [at], from [source]; [accuracyM]: the fix's, for the GPS. The event it completed, if any. */
    fun speed(at: Long, kmh: Double, source: SpeedSource, accuracyM: Double? = null): HarshEvent? {
        if (!kmh.isFinite() || kmh < 0) return null
        val last = window.lastOrNull()
        if (last != null && at <= last.first) return null
        if (source != this.source || (accuracyM ?: 0.0) > MAX_ACCURACY_M || (last != null && at - last.first > MAX_GAP_MS)) {
            restart(source)
            if ((accuracyM ?: 0.0) > MAX_ACCURACY_M) return null
        }
        window.addLast(at to kmh)
        // The newest sample at least a window back is the reference
        while (window.size > 2 && at - window[1].first >= WINDOW_MS) window.removeFirst()
        val ref = window.first()
        val dt = at - ref.first
        if (dt < WINDOW_MS) return null
        val a = (kmh - ref.second) / 3.6 / (dt / 1000.0)
        if (abs(a) > MAX_MS2) {
            // A jump, not a car: start again from this sample
            restart(source)
            window.addLast(at to kmh)
            return null
        }
        val counts = max(kmh, ref.second) >= MIN_KMH
        var event: HarshEvent? = null
        if (counts && a <= -BRAKE_MS2) {
            if (++brakeRun >= CONFIRM && brakeArmed) {
                harshBrakes++
                brakeArmed = false
                event = HarshEvent(DriveArea.BRAKING, a, kmh, source)
            }
        } else {
            brakeRun = 0
            brakeArmed = true
        }
        if (counts && a >= ACCEL_MS2) {
            if (++accelRun >= CONFIRM && accelArmed) {
                harshAccels++
                accelArmed = false
                event = HarshEvent(DriveArea.ACCELERATION, a, kmh, source)
            }
        } else {
            accelRun = 0
            accelArmed = true
        }
        return event
    }

    private fun restart(source: SpeedSource) {
        window.clear()
        this.source = source
        brakeRun = 0
        accelRun = 0
        brakeArmed = true
        accelArmed = true
    }

    /** The state now: [kmh] null when no speed is known, [limitKmh] where the road's is, [rpm] when the car gives it. */
    fun tick(at: Long, kmh: Double?, limitKmh: Double?, rpm: Int?) {
        val dt = (at - lastTick).takeIf { lastTick > 0L && it in 1..MAX_GAP_MS } ?: 0L
        lastTick = at
        if (rpm != null) rpmSeen = true
        val moving = kmh != null && kmh > MOVING_KMH
        if (moving) movingMs += dt
        // Over the limit: only runs held for a while count (a moment's overshoot, a wrong road matched)
        val over = if (moving && limitKmh != null && limitKmh > 0) kmh!! - limitKmh else null
        if (over != null) limitMs += dt
        if (over != null && over > OVER_MARGIN_KMH) {
            val before = overRunMs
            overRunMs += dt
            overRunPeak = max(overRunPeak, over)
            if (overRunMs >= OVER_HOLD_MS) {
                overMs += if (before < OVER_HOLD_MS) overRunMs else dt
                peakOver = max(peakOver, overRunPeak)
            }
        } else {
            overRunMs = 0L
            overRunPeak = 0.0
        }
        // Idling: standing still with the engine running; the first minutes of each stop are free (a red light)
        if (kmh != null && kmh <= STOPPED_KMH && rpm != null && rpm > 0) {
            stopMs += dt
        } else {
            endStop()
        }
    }

    private fun endStop() {
        idleMs += (stopMs - IDLE_FREE_MS).coerceAtLeast(0L)
        stopMs = 0L
    }

    /** So far, the stop under way included. */
    fun stats() = DriveStats(
        harshBrakes, harshAccels, overMs, limitMs, peakOver,
        if (rpmSeen) idleMs + (stopMs - IDLE_FREE_MS).coerceAtLeast(0L) else null,
        movingMs,
    )

    companion object {
        const val BRAKE_MS2 = 3.0
        const val ACCEL_MS2 = 2.7
        /** No car brakes or speeds up like this: the sample is wrong. */
        const val MAX_MS2 = 9.0
        const val WINDOW_MS = 1_000L
        const val MAX_GAP_MS = 3_000L
        /** Windows in a row: about two seconds of it at the car's one sample a second. */
        const val CONFIRM = 2
        const val MAX_ACCURACY_M = 20.0
        const val MIN_KMH = 10.0
        const val MOVING_KMH = 3.0
        const val STOPPED_KMH = 1.0
        const val OVER_MARGIN_KMH = 5.0
        const val OVER_HOLD_MS = 3_000L
        const val IDLE_FREE_MS = 2 * 60_000L
    }
}

/** The four things a score can lose points on, in the order the tips go when equal. */
enum class DriveArea { BRAKING, ACCELERATION, SPEEDING, IDLING }

/** A score and the points each area took. */
data class ScoreResult(val score: Int, val penalties: Map<DriveArea, Double>) {
    /** Areas that took at least [DriveScore.NOTABLE] points, worst first. */
    val weakest: List<DriveArea> get() = penalties.filter { it.value >= DriveScore.NOTABLE }.entries
        .sortedWith(compareByDescending<Map.Entry<DriveArea, Double>> { it.value }.thenBy { it.key.ordinal }).map { it.key }
}

/** One of the tips for an area ([index] 0 or 1), or the one for a calm week ([area] null). */
data class DriveTip(val area: DriveArea?, val index: Int)

/** The week's score (distance-weighted over its scored drives) and what went into it. */
data class WeekScore(
    val score: Int?,
    val trips: Int,
    val km: Double,
    val stats: DriveStats,
    /** The same areas as one long drive: the weakest picks the tips. */
    val result: ScoreResult?,
)

/**
 * The score of a drive, in one place. It starts at 100 and loses points per area, each normalised so a long drive is
 * not punished for its length and capped so one area (or one wrong road matched) cannot take everything:
 * - harsh braking: [BRAKE_POINTS] per brake per 10 km, at most [BRAKE_CAP];
 * - harsh acceleration: [ACCEL_POINTS] per 10 km, at most [ACCEL_CAP];
 * - speeding: [SPEED_POINTS] × the share of the limit-known time spent over it (the time at least [MIN_LIMIT_MS]),
 *   plus [PEAK_POINTS] per km/h of the peak beyond [PEAK_FREE_KMH] over, together at most [SPEED_CAP];
 * - idling: [IDLE_POINTS] per minute of idling per hour of the drive, at most [IDLE_CAP] (none when not known).
 * Distances count at least [MIN_KM], durations at least [MIN_HOURS]: one brake in a 1 km drive is not ten per 10 km.
 */
object DriveScore {
    const val BRAKE_POINTS = 8.0
    const val BRAKE_CAP = 40.0
    const val ACCEL_POINTS = 5.0
    const val ACCEL_CAP = 25.0
    const val SPEED_POINTS = 60.0
    const val PEAK_POINTS = 0.5
    const val PEAK_FREE_KMH = 20.0
    const val SPEED_CAP = 35.0
    const val IDLE_POINTS = 1.5
    const val IDLE_CAP = 15.0
    const val MIN_KM = 5.0
    const val MIN_HOURS = 0.25
    const val MIN_LIMIT_MS = 5 * 60_000L
    /** Fewer points than this lost in an area is no weakness. */
    const val NOTABLE = 3.0
    /** Said at the end of a drive only from this distance on. */
    const val SPOKEN_KM = 5.0
    /** A drive scoring this or more, with no weak area, is a calm one. */
    const val CALM = 85

    fun of(stats: DriveStats, km: Double, durationMs: Long): ScoreResult {
        val per10 = 10.0 / max(km, MIN_KM)
        val hours = max(durationMs / 3_600_000.0, MIN_HOURS)
        val share = stats.overMs.toDouble() / max(stats.limitMs, MIN_LIMIT_MS)
        val penalties = linkedMapOf(
            DriveArea.BRAKING to min(BRAKE_CAP, BRAKE_POINTS * stats.harshBrakes * per10),
            DriveArea.ACCELERATION to min(ACCEL_CAP, ACCEL_POINTS * stats.harshAccels * per10),
            DriveArea.SPEEDING to min(SPEED_CAP, SPEED_POINTS * share + PEAK_POINTS * (stats.peakOverKmh - PEAK_FREE_KMH).coerceAtLeast(0.0)),
            DriveArea.IDLING to (stats.idleMs?.let { min(IDLE_CAP, IDLE_POINTS * (it / 60_000.0) / hours) } ?: 0.0),
        )
        return ScoreResult((100 - penalties.values.sum()).roundToInt().coerceIn(0, 100), penalties)
    }

    fun of(trip: TripRecord): ScoreResult? = trip.drive?.let { of(it, trip.km, trip.durationMs) }

    /** The drives that started in [since, until) with a score: weighted by distance. */
    fun week(trips: List<TripRecord>, since: Long, until: Long = Long.MAX_VALUE): WeekScore {
        val scored = trips.filter { it.start in since until until && it.drive != null && it.km >= TripLog.MIN_KM }
        val km = scored.sumOf { it.km }
        if (scored.isEmpty() || km <= 0.0) return WeekScore(null, 0, 0.0, DriveStats(), null)
        val score = scored.sumOf { (of(it)?.score ?: 0) * it.km } / km
        val stats = scored.map { it.drive!! }.reduce { a, b -> a + b }
        return WeekScore(score.roundToInt(), scored.size, km, stats, of(stats, km, scored.sumOf { it.durationMs }))
    }

    /** This week and the one before, as the trip log's weeks start ([firstDay]). */
    fun weeks(trips: List<TripRecord>, now: Long, zone: ZoneId, firstDay: DayOfWeek): Pair<WeekScore, WeekScore> {
        val since = TripTotalsRules.since(LogPeriod.WEEK, now, zone, firstDay)
        // By the calendar, not 7 × 24 h: a clock change keeps the week whole
        val before = Instant.ofEpochMilli(since).atZone(zone).toLocalDate().minusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return week(trips, since) to week(trips, before, since)
    }

    /** Up from last week (+) or down (−); null without a scored week before. */
    fun trend(now: WeekScore, before: WeekScore): Int? {
        val a = now.score ?: return null
        val b = before.score ?: return null
        return a - b
    }

    /** One or two tips: one for each of the two weakest areas, both of the one when only one is weak; a calm week one. */
    fun tips(result: ScoreResult?): List<DriveTip> {
        val weak = result?.weakest.orEmpty()
        return when {
            weak.isEmpty() -> listOf(DriveTip(null, 0))
            weak.size == 1 -> listOf(DriveTip(weak[0], 0), DriveTip(weak[0], 1))
            else -> listOf(DriveTip(weak[0], 0), DriveTip(weak[1], 0))
        }
    }

    /** What the end-of-drive line should name: the weakest area, or null for a calm drive. */
    fun mainIssue(result: ScoreResult): DriveArea? = result.weakest.firstOrNull()?.takeIf { result.score < CALM || result.penalties.getValue(it) >= 2 * NOTABLE }
}

/**
 * When the end-of-drive line is said: at the arrival (guidance) or the gear put in P, once per drive (the drive as
 * joined in the log: a dropped link is the same drive), only past [DriveScore.SPOKEN_KM]; once said, again only after
 * as much again (a stop on the way, then on to the end).
 */
class ScoreSummaryRule {
    private var saidFor = Long.MIN_VALUE
    private var saidAtKm = 0.0

    fun due(trip: TripRecord): Boolean {
        if (trip.drive == null || trip.km <= DriveScore.SPOKEN_KM) return false
        return trip.start != saidFor || trip.km - saidAtKm >= DriveScore.SPOKEN_KM
    }

    fun said(trip: TripRecord) {
        saidFor = trip.start
        saidAtKm = trip.km
    }
}

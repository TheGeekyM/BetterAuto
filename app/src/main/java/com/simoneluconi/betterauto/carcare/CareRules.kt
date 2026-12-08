package com.simoneluconi.betterauto.carcare

import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToLong

/**
 * Car care: tyres, service reminders and the trip log. The rules behind them, pure (every clock is passed in, wall-clock
 * ms), so they are tested without a car.
 */

/** The wheels, in the order [com.simoneluconi.betterauto.car.VehicleField.TirePressures] lists them. */
enum class TirePos { FL, FR, RL, RR }

/** One tyre as the car reports it: pressure in bar (null: not sent), the car's own warning, a fast leak. */
data class TireReading(val pos: TirePos, val bar: Double?, val warning: Boolean = false, val leak: Boolean = false)

/** The pressure under which a tyre counts as low. */
enum class TireThreshold(val bar: Double) { BAR_1_8(1.8), BAR_2_0(2.0), BAR_2_2(2.2), BAR_2_4(2.4) }

object TireUnits {
    const val PSI_PER_BAR = 14.5037738

    fun psi(bar: Double): Double = bar * PSI_PER_BAR

    fun bar(psi: Double): Double = psi / PSI_PER_BAR

    /**
     * The head unit's answer to "tires" (Open Headunit on ECARX: `{"ok":true,"tires":[{"pos":"FL","kpa":230.0,
     * "temp":24.0,"warning":false}]}`), as readings; an optional `"leak"` flag marks a fast leak (today folded into
     * `warning` by the head unit). Empty when it said no or sent nothing usable.
     */
    fun parse(reply: JSONObject?): List<TireReading> {
        if (reply == null || !reply.optBoolean("ok")) return emptyList()
        val tires = reply.optJSONArray("tires") ?: return emptyList()
        return (0 until tires.length()).mapNotNull { i ->
            val t = tires.optJSONObject(i) ?: return@mapNotNull null
            val pos = TirePos.entries.firstOrNull { it.name == t.optString("pos") } ?: return@mapNotNull null
            val kpa = t.optDouble("kpa", Double.NaN)
            val bar = (kpa / 100.0).takeIf { it.isFinite() && it > 0.0 }
            TireReading(pos, bar, t.optBoolean("warning"), t.optBoolean("leak"))
        }
    }

    /** Pressures only (the Android Auto sensors, Exlap): no warnings. Four values, else nothing. */
    fun fromPressures(bar: List<Double>?): List<TireReading> {
        if (bar == null || bar.size != 4) return emptyList()
        return TirePos.entries.mapIndexedNotNull { i, pos -> bar[i].takeIf { it > 0.0 }?.let { TireReading(pos, it) } }
    }
}

/** What is wrong with a tyre, worst first. */
enum class TireIssue { LEAK, LOW, WARNING }

data class TireProblem(val pos: TirePos, val issue: TireIssue, val bar: Double?)

/**
 * Tyre alerts over a drive: each tyre that is low or warned about is said once per drive (a tyre hovering at the
 * threshold is not said at every crossing); worse news (low, then leaking) is said again, and a fast leak every
 * [LEAK_REPEAT_MS]. A fast leak is the car's flag, or a tyre that lost [LEAK_DROP_BAR] within [LEAK_WINDOW_MS] while
 * the others did not (tyres cooling down together at a stop lose pressure alike). [problems] is what the warning chip
 * shows. A reading updates only the tyres it has (a head unit leaves out a tyre it has no pressure for); with no
 * reading nothing changes: no data, nothing said.
 */
class TireAlerts {
    private val said = HashMap<TirePos, TireIssue>()
    private val leakSaidAt = HashMap<TirePos, Long>()
    private val history = HashMap<TirePos, ArrayDeque<Pair<Long, Double>>>()
    private val current = LinkedHashMap<TirePos, TireProblem?>()

    val problems: List<TireProblem> get() = current.values.filterNotNull().sortedBy { it.issue.ordinal }

    /** New readings at [now]; [thresholdBar]: under it a tyre is low. Returns [problems]. */
    fun update(now: Long, readings: List<TireReading>, thresholdBar: Double): List<TireProblem> {
        if (readings.isEmpty()) return problems
        val drops = readings.associate { r ->
            val bar = r.bar
            val list = history.getOrPut(r.pos) { ArrayDeque() }
            if (bar != null) list.addLast(now to bar)
            while (list.isNotEmpty() && now - list.first().first > LEAK_WINDOW_MS) list.removeFirst()
            r.pos to if (bar == null) 0.0 else (list.maxOf { it.second } - bar)
        }
        for (r in readings) {
            val bar = r.bar
            val drop = drops[r.pos] ?: 0.0
            val others = drops.filterKeys { it != r.pos }.values
            val alone = others.isEmpty() || drop - others.average() >= LEAK_DROP_BAR * 2 / 3
            val issue = when {
                r.leak || (drop >= LEAK_DROP_BAR && alone) -> TireIssue.LEAK
                bar != null && bar < thresholdBar -> TireIssue.LOW
                r.warning -> TireIssue.WARNING
                else -> null
            }
            current[r.pos] = issue?.let { TireProblem(r.pos, it, bar) }
        }
        return problems
    }

    /** What to say now: problems not said yet this drive (or worse than when said), leaks again after [LEAK_REPEAT_MS]. */
    fun due(now: Long): List<TireProblem> = problems.filter { p ->
        val before = said[p.pos]
        when {
            before == null || p.issue.ordinal < before.ordinal -> true
            p.issue == TireIssue.LEAK -> now - (leakSaidAt[p.pos] ?: 0L) >= LEAK_REPEAT_MS
            else -> false
        }
    }

    /** [problem] was heard (only then: a dropped line is tried again). */
    fun said(problem: TireProblem, now: Long) {
        val before = said[problem.pos]
        if (before == null || problem.issue.ordinal < before.ordinal) said[problem.pos] = problem.issue
        if (problem.issue == TireIssue.LEAK) leakSaidAt[problem.pos] = now
    }

    fun reset() {
        said.clear()
        leakSaidAt.clear()
        history.clear()
        current.clear()
    }

    companion object {
        const val LEAK_DROP_BAR = 0.3
        const val LEAK_WINDOW_MS = 10 * 60_000L
        const val LEAK_REPEAT_MS = 5 * 60_000L
    }
}

/** What needs doing now and then. */
enum class ServiceKind { OIL, TYRE_ROTATION, BRAKES }

/**
 * A service item: every [intervalKm] (null: by date only) and/or every [intervalDays], last done at [lastKm] on the
 * odometer and on [lastAt] (0: never recorded). Disabled items are kept with their values.
 */
data class ServiceItem(
    val kind: ServiceKind,
    val enabled: Boolean,
    val intervalKm: Int?,
    val intervalDays: Int?,
    val lastKm: Double?,
    val lastAt: Long,
) {
    companion object {
        val Defaults = listOf(
            ServiceItem(ServiceKind.OIL, true, 10_000, 180, null, 0L),
            ServiceItem(ServiceKind.TYRE_ROTATION, false, 10_000, 365, null, 0L),
            ServiceItem(ServiceKind.BRAKES, false, 20_000, 365, null, 0L),
        )
    }
}

/** How close an item is. [km]/[days]: left (soon) or past (overdue), whichever the rule went by. */
sealed interface ServiceDue {
    data object Ok : ServiceDue
    /** Not enough to tell (never done, or no interval). */
    data object Unknown : ServiceDue
    data class Soon(val km: Int? = null, val days: Int? = null) : ServiceDue
    data class Overdue(val km: Int? = null, val days: Int? = null) : ServiceDue
}

object ServiceRules {
    const val SOON_KM = 500
    const val SOON_DAYS = 14
    private const val DAY_MS = 86_400_000L

    /**
     * By the odometer when the car gives it and the item has a distance; otherwise (no odometer) by the date. Soon
     * within [SOON_KM] / [SOON_DAYS].
     */
    fun due(item: ServiceItem, odometerKm: Double?, now: Long): ServiceDue {
        val interval = item.intervalKm
        val last = item.lastKm
        if (odometerKm != null && interval != null && last != null) {
            val left = (last + interval - odometerKm).roundToLong().toInt()
            return when {
                left < 0 -> ServiceDue.Overdue(km = -left)
                left <= SOON_KM -> ServiceDue.Soon(km = left)
                else -> ServiceDue.Ok
            }
        }
        val days = item.intervalDays
        if (days == null || item.lastAt <= 0L) return ServiceDue.Unknown
        val leftDays = Math.floorDiv(item.lastAt + days * DAY_MS - now, DAY_MS).toInt()
        return when {
            leftDays < 0 -> ServiceDue.Overdue(days = -leftDays)
            leftDays <= SOON_DAYS -> ServiceDue.Soon(days = leftDays)
            else -> ServiceDue.Ok
        }
    }

    /** The reminder at the start of a drive: at most once a day ([lastDay]: the epoch day it was last said). */
    fun remindToday(lastDay: Long, now: Long, zone: ZoneId): Boolean = epochDay(now, zone) != lastDay

    fun epochDay(now: Long, zone: ZoneId): Long = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()

    /** Done now: the odometer (when known) and today's date. */
    fun done(item: ServiceItem, odometerKm: Double?, now: Long): ServiceItem = item.copy(lastKm = odometerKm ?: item.lastKm, lastAt = now)
}

/** One drive, as kept in the log: no coordinates, only the names the launcher already had. */
data class TripRecord(
    val start: Long,
    val end: Long,
    val km: Double,
    /** Fuel used, when the car's level or consumption told it. */
    val litres: Double?,
    /** In the fuel price's currency, when [litres] is known. */
    val cost: Double?,
    val from: String? = null,
    val to: String? = null,
    /** How it was driven, for the driving score; null for drives kept before it existed. */
    val drive: DriveStats? = null,
) {
    val durationMs: Long get() = (end - start).coerceAtLeast(0L)

    /** 0–100 ([DriveScore]); null without [drive]. */
    val score: Int? get() = DriveScore.of(this)?.score

    /** km/h over the whole trip, stops included. */
    val averageKmh: Double? get() = durationMs.takeIf { it >= 60_000L }?.let { km / (it / 3_600_000.0) }
}

/**
 * The drive being recorded: the distance from the odometer (else the GPS track), the fuel from the tank's level (only
 * what went down: a refill starts again from the new level) or else from the car's consumption. Fed during the session.
 */
class TripMeter(val start: Long) {
    private var firstOdo: Double? = null
    private var lastOdo: Double? = null
    private var gpsKm = 0.0
    private var lastFix: Triple<Double, Double, Long>? = null
    private var segmentStart: Int? = null
    private var lastFuel: Int? = null
    private var usedPercent = 0
    private var consumption: Double? = null
    var from: String? = null
    var to: String? = null
    /** Harsh braking and acceleration, speeding, idling: fed by the session alongside. */
    val events = DriveEvents()

    fun odometer(km: Double) {
        if (km <= 0.0) return
        // A reading that goes back or jumps is not the same car's odometer
        val last = lastOdo
        if (last != null && (km < last || km - last > MAX_TRIP_KM)) return
        if (firstOdo == null) firstOdo = km
        lastOdo = km
    }

    /** A GPS fix: only precise ones, and only moves larger than the GPS's own wander. */
    fun fix(latitude: Double, longitude: Double, accuracyM: Double?, at: Long) {
        if ((accuracyM ?: 0.0) > FIX_ACCURACY_M) return
        val last = lastFix
        if (last == null) {
            lastFix = Triple(latitude, longitude, at)
            return
        }
        val m = metres(last.first, last.second, latitude, longitude)
        if (m < FIX_MIN_STEP_M) return
        val hours = (at - last.third) / 3_600_000.0
        // A jump faster than any car: a bad fix, skipped
        if (hours > 0 && m / 1000.0 / hours > MAX_KMH) return
        gpsKm += m / 1000.0
        lastFix = Triple(latitude, longitude, at)
    }

    fun fuel(percent: Int) {
        val start = segmentStart
        val last = lastFuel
        if (start == null || last == null) {
            segmentStart = percent
            lastFuel = percent
            return
        }
        if (percent >= last + REFUEL_PERCENT) {
            // Refilled: what was used so far stays counted
            usedPercent += (start - last).coerceAtLeast(0)
            segmentStart = percent
        }
        // The latest reading, not the lowest: a dip of the level in a bend is not fuel used
        lastFuel = percent
    }

    fun consumption(litresPer100km: Double) {
        if (litresPer100km in 0.5..60.0) consumption = litresPer100km
    }

    val km: Double
        get() {
            val a = firstOdo
            val b = lastOdo
            // Once the car gave its odometer it decides, standing still included: a phone GPS wanders
            return if (a != null && b != null) (b - a).coerceAtLeast(0.0) else gpsKm
        }

    private val fuelPercentUsed: Double get() = (usedPercent + ((segmentStart ?: 0) - (lastFuel ?: 0)).coerceAtLeast(0)).toDouble()

    fun litres(tankLitres: Double): Double? {
        val percent = fuelPercentUsed
        if (percent > 0.0 && tankLitres > 0.0) return percent / 100.0 * tankLitres
        val l100 = consumption ?: return null
        return (km * l100 / 100.0).takeIf { km > 0.0 }
    }

    fun record(end: Long, tankLitres: Double, pricePerLitre: Double): TripRecord {
        val litres = litres(tankLitres)
        return TripRecord(start, end, km, litres, litres?.let { it * pricePerLitre }, from, to,
            // No speed at all, no score: a 100 out of nothing would flatter the week
            events.stats().takeIf { it.movingMs > 0 })
    }

    companion object {
        const val MAX_TRIP_KM = 2_000.0
        const val FIX_ACCURACY_M = 50.0
        const val FIX_MIN_STEP_M = 15.0
        const val MAX_KMH = 250.0
        const val REFUEL_PERCENT = 5

        fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = Math.sin(dLat / 2).let { it * it } +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2).let { it * it }
            return 2 * r * Math.asin(Math.sqrt(a.coerceIn(0.0, 1.0)))
        }
    }
}

/** The kept trips: the latest [MAX_TRIPS], a drive split by a dropped link joined back. */
object TripLog {
    const val MAX_TRIPS = 500
    /** A session after a shorter gap is the same drive (a wireless dongle drops the first session while it sets up). */
    const val JOIN_GAP_MS = 10 * 60_000L
    /** Shorter or nearer: the car was only switched on, not driven. */
    const val MIN_KM = 0.3

    fun worthKeeping(trip: TripRecord): Boolean = trip.km >= MIN_KM

    fun add(list: List<TripRecord>, trip: TripRecord): List<TripRecord> {
        val last = list.lastOrNull()
        val joined = if (last != null && trip.start >= last.end && trip.start - last.end <= JOIN_GAP_MS) {
            list.dropLast(1) + join(last, trip)
        } else {
            if (!worthKeeping(trip)) return list
            list + trip
        }
        return joined.takeLast(MAX_TRIPS)
    }

    fun join(a: TripRecord, b: TripRecord) = TripRecord(
        start = a.start,
        end = b.end,
        km = a.km + b.km,
        litres = sum(a.litres, b.litres),
        cost = sum(a.cost, b.cost),
        from = a.from ?: b.from,
        to = b.to ?: a.to,
        // The raw numbers summed, the score worked out again: two scores are never averaged
        drive = if (a.drive == null && b.drive == null) null else (a.drive ?: DriveStats()) + (b.drive ?: DriveStats()),
    )

    private fun sum(a: Double?, b: Double?) = if (a == null && b == null) null else (a ?: 0.0) + (b ?: 0.0)
}

enum class LogPeriod { TODAY, WEEK, MONTH }

/** Totals of the trips that started in a period; [litres]/[cost] over the trips that know them ([fuelTrips]). */
data class TripTotals(val trips: Int, val km: Double, val hours: Double, val litres: Double, val cost: Double, val fuelTrips: Int)

object TripTotalsRules {
    /** Where [period] starts, in [zone]; a week starts on [firstDay] (Saturday in Egypt, Monday in Italy). */
    fun since(period: LogPeriod, now: Long, zone: ZoneId, firstDay: DayOfWeek): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val day: LocalDate = when (period) {
            LogPeriod.TODAY -> today
            LogPeriod.WEEK -> today.with(TemporalAdjusters.previousOrSame(firstDay))
            LogPeriod.MONTH -> today.withDayOfMonth(1)
        }
        return day.atStartOfDay(zone).toInstant().toEpochMilli()
    }

    fun totals(trips: List<TripRecord>, since: Long, until: Long = Long.MAX_VALUE): TripTotals {
        val within = trips.filter { it.start in since until until }
        val fuel = within.filter { it.litres != null }
        return TripTotals(
            trips = within.size,
            km = within.sumOf { it.km },
            hours = within.sumOf { it.durationMs } / 3_600_000.0,
            litres = fuel.sumOf { it.litres ?: 0.0 },
            cost = fuel.sumOf { it.cost ?: 0.0 },
            fuelTrips = fuel.size,
        )
    }

    fun totals(trips: List<TripRecord>, period: LogPeriod, now: Long, zone: ZoneId, firstDay: DayOfWeek): TripTotals =
        totals(trips, since(period, now, zone, firstDay))

    /** This week's kilometres day by day, from [firstDay]: seven numbers, a drive on the day it started. */
    fun byDay(trips: List<TripRecord>, now: Long, zone: ZoneId, firstDay: DayOfWeek): List<Double> {
        val start = Instant.ofEpochMilli(since(LogPeriod.WEEK, now, zone, firstDay)).atZone(zone).toLocalDate()
        return (0L until 7L).map { i ->
            val day = start.plusDays(i)
            totals(trips, day.atStartOfDay(zone).toInstant().toEpochMilli(), day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()).km
        }
    }
}

/** Prices are typed with a comma or a point; nonsense is null. */
fun parseAmount(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }

/** A fill-up the driver typed in: what was paid, and the litres when given. */
data class FillUp(val at: Long, val cost: Double, val litres: Double?)

/** The fuel log's figures: pure, tested without Android. */
object FuelLogRules {
    data class Summary(val monthCost: Double, val monthFills: Int, val perKm: Double?)

    /**
     * This calendar month's spend, and the fuel cost per km: what was paid at every fill-up but the last, over the km
     * driven between the first and the last (each fill-up's fuel is what the next one replaces). Null before two
     * fill-ups [MIN_KM] apart.
     */
    // ponytail: assumes each fill-up fills the tank; partial fills average out over several
    fun summary(fills: List<FillUp>, trips: List<TripRecord>, now: Long, zone: java.time.ZoneId): Summary {
        val monthStart = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val month = fills.filter { it.at in monthStart..now }
        val sorted = fills.sortedBy { it.at }
        val perKm = if (sorted.size < 2) null else {
            val km = trips.filter { it.start >= sorted.first().at && it.end <= sorted.last().at }.sumOf { it.km }
            if (km < MIN_KM) null else sorted.dropLast(1).sumOf { it.cost } / km
        }
        return Summary(month.sumOf { it.cost }, month.size, perKm)
    }

    const val MIN_KM = 50.0
}

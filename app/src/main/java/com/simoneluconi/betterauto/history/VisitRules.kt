package com.simoneluconi.betterauto.history

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * A stay of the car at one place: where (rounded to about 50 m, [VisitLog.round]), from [arrive] to [leave]. Null
 * [arrive]: before the history knew (where the first drive started); null [leave]: still there when it is the last one,
 * else unknown (the next drive started far away). [name] is the destination or stop it was driven to, [road] the road
 * it stood on, [area] the phone's geocoder's name, looked up when the history was opened. On the phone only.
 */
data class Visit(
    val latitude: Double,
    val longitude: Double,
    val arrive: Long?,
    val leave: Long?,
    val name: String? = null,
    val road: String? = null,
    val area: String? = null,
)

/** How long the history is kept; [OFF] keeps nothing and deletes what there was. */
enum class HistoryKeep(val days: Int) { OFF(0), DAYS_30(30), DAYS_90(90), DAYS_365(365) }

/**
 * The visit log, pure: the car session's start closes the stay it leaves (or adds where it starts), a standstill of
 * [MIN_STAY_MS] or more during a drive is a visit, the session's end opens the stay it arrives at. A reconnection at
 * the same place within [MIN_STAY_MS] (a wireless dongle drops the first session) is the same drive.
 */
object VisitLog {
    /** A stop shorter than this is not a visit. */
    const val MIN_STAY_MS = 5 * 60_000L
    /** Two positions this close are the same place (a GPS in a garage, the car parked a street away). */
    const val SAME_PLACE_M = 150.0
    /** Beyond this, the drive starts somewhere the last one did not end: the stay there is unknown, not closed. */
    const val ELSEWHERE_M = 1_000.0
    /** A first position later than this after the start is not where the drive started. */
    const val START_FIX_MS = 60_000L
    /** About 50 m: what a place is told by, never more precise than that. */
    private const val GRID = 2_000.0

    fun round(degrees: Double): Double = Math.round(degrees * GRID) / GRID

    /**
     * A drive starts at [at], from [lat]/[lon] when the position is known; [fixAt] when that position came. A first fix
     * later than [START_FIX_MS] may be far down the road already: the drive then starts where the last one ended.
     */
    fun started(list: List<Visit>, at: Long, lat: Double?, lon: Double?, road: String? = null, fixAt: Long? = null): List<Visit> {
        if (lat != null && lon != null && fixAt != null && fixAt - at > START_FIX_MS) return started(list, at, null, null)
        val last = list.lastOrNull()
        if (last != null && last.leave == null && (last.arrive ?: Long.MIN_VALUE) <= at) {
            val d = if (lat != null && lon != null) metres(last.latitude, last.longitude, lat, lon) else 0.0
            val short = last.arrive != null && at - last.arrive < MIN_STAY_MS
            if (d <= ELSEWHERE_M) {
                // Back on the road within moments: no visit, the drive goes on
                return if (short) list.dropLast(1) else list.dropLast(1) + last.copy(leave = at)
            }
            // Moments after a drive ended far away: a link that dropped on the way, the same drive
            if (short) return list.dropLast(1)
            // Started far from where the last drive ended: how long the car stayed there is not known
            return list + origin(at, lat!!, lon!!, road)
        }
        // Nothing open (the first drive, or one lost before its end): where it starts, left now
        if (lat == null || lon == null) return list
        val prev = list.lastOrNull()
        if (prev != null && prev.leave != null && near(prev, lat, lon) && at - prev.leave < MIN_STAY_MS) return list
        return list + origin(at, lat, lon, road)
    }

    private fun origin(at: Long, lat: Double, lon: Double, road: String?) = Visit(round(lat), round(lon), null, at, road = road)

    /** A standstill during a drive, from [from] to [to]: a visit when long enough, joined to the one before at the same place. */
    fun stopped(list: List<Visit>, from: Long, to: Long, lat: Double, lon: Double, name: String? = null, road: String? = null): List<Visit> {
        if (to - from < MIN_STAY_MS) return list
        return append(list, Visit(round(lat), round(lon), from, to, name, road))
    }

    /**
     * A drive ends at [at] at [lat]/[lon]; [stillSince]: when the car stopped there, if it had been standing. The stay
     * stays open until the next drive.
     */
    fun ended(list: List<Visit>, at: Long, lat: Double, lon: Double, stillSince: Long? = null, name: String? = null, road: String? = null): List<Visit> {
        val arrive = stillSince?.takeIf { it <= at } ?: at
        // A drive ended twice (a lost end saved and the real one): the stay is already open
        list.lastOrNull()?.let { if (it.leave == null && near(it, lat, lon)) return list }
        return append(list, Visit(round(lat), round(lon), arrive, null, name, road))
    }

    /** [v] after the list; the same place moments after the last stay is that stay going on. */
    private fun append(list: List<Visit>, v: Visit): List<Visit> {
        val prev = list.lastOrNull()
        val start = v.arrive
        if (prev != null && prev.leave != null && start != null && near(prev, v.latitude, v.longitude) && start - prev.leave in 0 until MIN_STAY_MS) {
            return list.dropLast(1) + prev.copy(leave = v.leave, name = prev.name ?: v.name, road = prev.road ?: v.road)
        }
        return list + v
    }

    /** Older than [keep] out; the stay the car is at now always kept. */
    fun prune(list: List<Visit>, now: Long, keep: HistoryKeep): List<Visit> {
        if (keep == HistoryKeep.OFF) return emptyList()
        val from = now - keep.days * DAY_MS
        return list.filterIndexed { i, v -> (i == list.lastIndex && v.leave == null) || (v.leave ?: v.arrive ?: 0L) >= from }
    }

    fun near(v: Visit, lat: Double, lon: Double) = metres(v.latitude, v.longitude, lat, lon) <= SAME_PLACE_M

    fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val x = Math.toRadians(lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2))
        val y = Math.toRadians(lat2 - lat1)
        return sqrt(x * x + y * y) * 6_371_000.0
    }

    const val DAY_MS = 86_400_000L
}

/**
 * A standstill during a drive, from the GPS: the car within [radiusM] of where it stopped. A wandering GPS stays
 * inside; the first fix outside ends it ([fix] gives it back when it lasted [VisitLog.MIN_STAY_MS]). Pure.
 */
class StopDetector(private val radiusM: Double = 100.0) {
    class Stop(val latitude: Double, val longitude: Double, val from: Long, val to: Long)

    private var lat = 0.0
    private var lon = 0.0
    private var since: Long? = null
    private var lastAt = 0L

    fun fix(latitude: Double, longitude: Double, at: Long): Stop? {
        val start = since
        if (start != null && VisitLog.metres(lat, lon, latitude, longitude) <= radiusM) {
            lastAt = at
            return null
        }
        val stop = if (start != null && lastAt - start >= VisitLog.MIN_STAY_MS) Stop(lat, lon, start, at) else null
        lat = latitude
        lon = longitude
        since = at
        lastAt = at
        return stop
    }

    /** When the car stopped where it stands now (the first fix there). */
    val stillSince: Long? get() = since
}

/** One stay as a day shows it: [startsBefore] the day (or unknown), [endsAfter] it (or still there). */
data class DayStay(val visit: Visit, val from: Long?, val to: Long?, val startsBefore: Boolean, val endsAfter: Boolean, val open: Boolean)

object VisitDays {
    fun bounds(date: LocalDate, zone: ZoneId): LongRange {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return start until end
    }

    /** The stays that overlap [date]: one over midnight belongs to both days, the last of one and the first of the next. */
    fun day(list: List<Visit>, date: LocalDate, zone: ZoneId, now: Long): List<DayStay> {
        val day = bounds(date, zone)
        return list.mapIndexedNotNull { i, v ->
            val open = i == list.lastIndex && v.leave == null
            val from = v.arrive ?: v.leave ?: return@mapIndexedNotNull null
            val to = v.leave ?: if (open) maxOf(now, from) else from
            if (to < day.first || from > day.last) return@mapIndexedNotNull null
            DayStay(v, v.arrive, v.leave, v.arrive == null || v.arrive < day.first, open || (v.leave != null && v.leave > day.last), open)
        }
    }

    /** The day [daysAgo] before [today], or the last [weekday] before it (a week ago when today is that day). */
    fun date(today: LocalDate, daysAgo: Int?, weekday: DayOfWeek?): LocalDate {
        if (weekday != null) {
            val back = ((today.dayOfWeek.value - weekday.value) + 7) % 7
            return today.minusDays(if (back == 0) 7L else back.toLong())
        }
        return today.minusDays((daysAgo ?: 0).toLong())
    }

    /**
     * Where the car spends the night (03:00 on two nights at least, the most nights): home, when no smart home says
     * where it is.
     */
    fun homeGuess(list: List<Visit>, zone: ZoneId, now: Long): Pair<Double, Double>? {
        val groups = ArrayList<Pair<Visit, MutableSet<LocalDate>>>()
        list.forEachIndexed { i, v ->
            val from = v.arrive ?: return@forEachIndexed
            val to = v.leave ?: if (i == list.lastIndex) now else return@forEachIndexed
            val nights = HashSet<LocalDate>()
            var d = Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
            val last = Instant.ofEpochMilli(to).atZone(zone).toLocalDate()
            while (!d.isAfter(last)) {
                val night = d.atTime(NIGHT).atZone(zone).toInstant().toEpochMilli()
                if (night in from..to) nights += d
                d = d.plusDays(1)
            }
            if (nights.isEmpty()) return@forEachIndexed
            val g = groups.firstOrNull { VisitLog.near(it.first, v.latitude, v.longitude) }
            if (g != null) g.second += nights else groups += v to nights
        }
        return groups.filter { it.second.size >= 2 }.maxByOrNull { it.second.size }?.first?.let { it.latitude to it.longitude }
    }

    private val NIGHT = LocalTime.of(3, 0)
}

/** What a place is called in an answer: home, work, by its name, by the geocoder's area, near a road, or "a place". */
sealed interface PlaceLabel {
    data object Home : PlaceLabel
    data object Work : PlaceLabel
    data class Named(val name: String) : PlaceLabel
    data class Area(val name: String) : PlaceLabel
    data class Near(val road: String) : PlaceLabel
    data object Somewhere : PlaceLabel
}

/** A place the phone already has a name for: a destination, a stop, a trip set before. */
data class KnownPlace(val name: String, val latitude: Double, val longitude: Double)

object PlaceNames {
    private val WorkWords = setOf("work", "office", "lavoro", "ufficio", "شغل", "الشغل", "المكتب", "مكتب", "شغلي")
    private val HomeWords = setOf("home", "casa", "بيت", "البيت", "المنزل", "بيتي")

    /**
     * [home]: the smart home's place, else the night-time guess. Names the phone has come first (the stay's own
     * destination, then the nearest known place), then the geocoder's area, then the road.
     */
    fun pick(v: Visit, home: Pair<Double, Double>?, known: List<KnownPlace>): PlaceLabel {
        if (home != null && VisitLog.near(v, home.first, home.second)) return PlaceLabel.Home
        v.name?.let { return byName(it) }
        known.filter { VisitLog.near(v, it.latitude, it.longitude) }
            .minByOrNull { VisitLog.metres(v.latitude, v.longitude, it.latitude, it.longitude) }
            ?.let { return byName(it.name) }
        v.area?.takeIf { it.isNotBlank() }?.let { return PlaceLabel.Area(it) }
        v.road?.takeIf { it.isNotBlank() }?.let { return PlaceLabel.Near(it) }
        return PlaceLabel.Somewhere
    }

    private fun byName(name: String): PlaceLabel {
        val words = name.lowercase().split(' ', ',', '-', '.').filter { it.isNotBlank() }.toSet()
        return when {
            words.any { it in HomeWords } -> PlaceLabel.Home
            words.any { it in WorkWords } -> PlaceLabel.Work
            else -> PlaceLabel.Named(name)
        }
    }

    /** Whether the geocoder could tell more than the phone knows. */
    fun wantsArea(v: Visit, home: Pair<Double, Double>?, known: List<KnownPlace>): Boolean =
        v.area == null && pick(v, home, known).let { it is PlaceLabel.Near || it is PlaceLabel.Somewhere }
}

/**
 * The spoken day: "امبارح نزلت من البيت الساعة ٩، رحت الشغل لحد ٥، وبعدين النادي ساعة، ورجعت البيت ٨". At most
 * [MAX_SPOKEN] places after the start, the others counted ("and 2 more places"). Pure: the words come in [Words].
 */
object VisitSummary {
    const val MAX_SPOKEN = 4
    /** From this long, "until 5" instead of "for an hour". */
    const val UNTIL_FROM_MIN = 100

    /** The phrases, in the voice language, each taking the place and a time or a length already written. */
    class Words(
        val left: (String, String) -> String,
        val stayed: (String) -> String,
        val wentUntil: (String, String) -> String,
        val wentFor: (String, String) -> String,
        val went: (String) -> String,
        val thenUntil: (String, String) -> String,
        val thenFor: (String, String) -> String,
        val then: (String) -> String,
        val back: (String, String) -> String,
        val endedAt: (String, String) -> String,
        val stillAt: (String, String) -> String,
        val more: (Int) -> String,
        /** The first part when the day does not start with leaving: "you went to…" in English, as it is in Arabic. */
        val first: (String) -> String,
        val separator: String,
        val sentence: (String, String) -> String,
    )

    /** A stay's length as said: 5-minute steps under an hour, quarters above. */
    fun minutes(ms: Long): Int {
        val m = (ms / 60_000.0)
        return if (m < 57.5) (Math.round(m / 5) * 5).toInt().coerceAtLeast(5) else (Math.round(m / 15) * 15).toInt()
    }

    /**
     * [day] the day as said ("امبارح"), [stays] in order, [label] each place's name, [time] a moment as said, [length]
     * minutes as said; null with no stays.
     */
    fun compose(
        day: String,
        stays: List<DayStay>,
        label: (Visit) -> String,
        time: (Long) -> String,
        length: (Int) -> String,
        words: Words,
        maxSpoken: Int = MAX_SPOKEN,
    ): String? {
        if (stays.isEmpty()) return null
        val first = stays.first()
        if (stays.size == 1 && first.startsBefore && first.endsAfter) return words.sentence(day, words.stayed(label(first.visit)))
        val parts = ArrayList<String>()
        var rest = stays
        if (first.startsBefore && first.to != null) {
            parts += words.left(label(first.visit), time(first.to))
            rest = stays.drop(1)
        }
        val last = rest.lastOrNull()?.takeIf { it.endsAfter && it.from != null && rest.size + parts.size > 1 }
        val middle = if (last != null) rest.dropLast(1) else rest
        val spoken = middle.take((maxSpoken - if (last != null) 1 else 0).coerceAtLeast(1))
        spoken.forEachIndexed { i, s ->
            val name = label(s.visit)
            // "رحت الشغل", then "وبعدين النادي"
            val firstGo = i == 0
            val from = s.from
            val to = s.to
            parts += when {
                from == null || to == null -> if (firstGo) words.went(name) else words.then(name)
                minutes(to - from) >= UNTIL_FROM_MIN || s.endsAfter -> if (firstGo) words.wentUntil(name, time(to)) else words.thenUntil(name, time(to))
                else -> if (firstGo) words.wentFor(name, length(minutes(to - from))) else words.thenFor(name, length(minutes(to - from)))
            }
        }
        if (middle.size > spoken.size) parts += words.more(middle.size - spoken.size)
        if (last != null) {
            val name = label(last.visit)
            val at = time(last.from!!)
            val home = first.startsBefore && VisitLog.near(first.visit, last.visit.latitude, last.visit.longitude)
            parts += when {
                home -> words.back(name, at)
                last.open -> words.stillAt(name, at)
                else -> words.endedAt(name, at)
            }
        }
        if (!first.startsBefore || first.to == null) parts[0] = words.first(parts[0])
        return words.sentence(day, parts.joinToString(words.separator))
    }
}

package com.simoneluconi.betterauto.guide

import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.turnDeg
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/** The tour guide setting: off, on, or only on a long trip ([LongTrip]). */
enum class TourGuideMode { OFF, ON, LONG_TRIPS }

/** Where a landmark is seen from the car. */
enum class Side { AHEAD, RIGHT, LEFT }

/** A landmark in reach: how far as the crow flies, on which side, how far ahead along the way. */
data class PoiAhead(val poi: Poi, val distanceM: Double, val side: Side, val aheadM: Double)

/**
 * Which landmark is in reach of the car (pure): within [REACH_M] as the crow flies, not yet passed, and on which side.
 * Along the route when there is one ([onRoute]: the side from the route's own direction where the landmark comes
 * nearest, so a bend doesn't flip it), else by the heading ([byHeading]). Every part of a landmark counts (a long
 * bridge is near wherever the car meets it).
 */
object GuideGeometry {
    const val REACH_M = 1_500.0
    /** A landmark this far is prepared for (its story asked for), so it is ready when it comes in reach. */
    const val PREPARE_M = 3_000.0
    /** Within this many degrees of the heading it is ahead, not to a side. */
    private const val AHEAD_DEG = 15.0
    /** Up to this far behind the car's abeam it is still beside it. */
    private const val BESIDE_BACK_M = 100.0

    fun byHeading(latitude: Double, longitude: Double, bearing: Float, poi: Poi, reachM: Double = REACH_M): PoiAhead? {
        var best: PoiAhead? = null
        var i = 0
        while (i + 1 < poi.points.size) {
            val lat = poi.points[i]
            val lon = poi.points[i + 1]
            i += 2
            val d = distanceM(latitude, longitude, lat, lon)
            if (d > reachM) continue
            val rel = if (d < 1.0) 0.0 else turnDeg(bearing, bearingDeg(latitude, longitude, lat, lon))
            val ahead = d * cos(Math.toRadians(rel))
            if (ahead < -BESIDE_BACK_M) continue
            val side = when {
                abs(rel) <= AHEAD_DEG -> Side.AHEAD
                rel > 0 -> Side.RIGHT
                else -> Side.LEFT
            }
            if (best == null || d < best.distanceM) best = PoiAhead(poi, d, side, ahead)
        }
        return best
    }

    /**
     * The landmark seen from [route], the car [alongM] metres along it at [latitude], [longitude]: its nearest point to
     * the route ahead (from just behind the car to [reachM] on), the side from that stretch's direction.
     */
    fun onRoute(route: NavRoute, alongM: Double, latitude: Double, longitude: Double, poi: Poi, reachM: Double = REACH_M): PoiAhead? {
        if (route.size < 2) return null
        val c = route.cumulative
        var best: PoiAhead? = null
        var p = 0
        while (p + 1 < poi.points.size) {
            val lat = poi.points[p]
            val lon = poi.points[p + 1]
            p += 2
            val d = distanceM(latitude, longitude, lat, lon)
            if (d > reachM) continue
            val cosLat = cos(Math.toRadians(lat))
            var nearest = Double.MAX_VALUE
            var hit: PoiAhead? = null
            for (i in 0 until route.size - 1) {
                if (c[i + 1] < alongM - BESIDE_BACK_M) continue
                if (c[i] > alongM + reachM) break
                val ax = Math.toRadians(route.lon(i) - lon) * cosLat * R
                val ay = Math.toRadians(route.lat(i) - lat) * R
                val dx = Math.toRadians(route.lon(i + 1) - route.lon(i)) * cosLat * R
                val dy = Math.toRadians(route.lat(i + 1) - route.lat(i)) * R
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                val off = sqrt(px * px + py * py)
                if (off >= nearest) continue
                nearest = off
                val ahead = c[i] + t * (c[i + 1] - c[i]) - alongM
                // From the route point to the landmark, against the stretch's direction: + is to the right (y north, x east)
                val cross = dx * (-py) - dy * (-px)
                val side = when {
                    off < AHEAD_SIDE_M -> Side.AHEAD
                    cross < 0 -> Side.RIGHT
                    else -> Side.LEFT
                }
                hit = PoiAhead(poi, d, side, ahead)
            }
            val h = hit ?: continue
            if (h.aheadM < -BESIDE_BACK_M) continue
            if (best == null || d < best.distanceM) best = h
        }
        return best
    }

    /**
     * The landmark to tell about now among [pois] (each in reach as [where] says, or null), [told] left out: the most
     * notable, the nearest of equals.
     */
    fun pick(pois: Collection<Poi>, told: Set<String>, where: (Poi) -> PoiAhead?): PoiAhead? =
        pois.asSequence().filter { it.key !in told }.mapNotNull(where)
            .sortedWith(compareByDescending<PoiAhead> { it.poi.score }.thenBy { it.distanceM }).firstOrNull()

    /** As [pick], but a landmark whose story is [ready] comes first: one being written must not hold a written one back. */
    fun pickReady(pois: Collection<Poi>, told: Set<String>, ready: Set<String>, where: (Poi) -> PoiAhead?): PoiAhead? =
        pick(pois.filter { it.key in ready }, told, where) ?: pick(pois, told, where)

    /**
     * Whether another story may be asked for ahead of time (pure): none being written, the last story told long
     * enough ago ([soon]), no call (the driver may be on it for long), and no story already written for a landmark
     * still ahead ([waiting]): at most one story waits, so a dense city or a long call doesn't cost a call per place.
     */
    fun mayPrepare(preparing: Boolean, soon: Boolean, call: Boolean, waiting: Boolean): Boolean = !preparing && soon && !call && !waiting

    /** The point [metres] from [latitude], [longitude] towards [bearing] (flat earth: a few km at most). */
    fun pointAhead(latitude: Double, longitude: Double, bearing: Float, metres: Double): DoubleArray {
        val b = Math.toRadians(bearing.toDouble())
        val dLat = Math.toDegrees(metres * cos(b) / R)
        val dLon = Math.toDegrees(metres * kotlin.math.sin(b) / (R * cos(Math.toRadians(latitude))))
        return doubleArrayOf(latitude + dLat, longitude + dLon)
    }

    /** On the route itself (a bridge driven over, a landmark the road runs through): ahead. */
    private const val AHEAD_SIDE_M = 40.0
    private const val R = 6_371_000.0
}

/** What keeps the guide quiet now; all false / null: free. */
data class GuideBusy(
    val call: Boolean = false,
    val voiceTurn: Boolean = false,
    val navPrompt: Boolean = false,
    val reading: Boolean = false,
    /** Our own sound in the car (a message being read, another line of the assistant's). */
    val speaking: Boolean = false,
    /** Metres to the next maneuver of the guidance, null without one. */
    val maneuverM: Double? = null,
)

/**
 * When the guide may tell a story (pure): never over a call, a voice turn, a navigation prompt, a message being read
 * or another of our lines; not within [MANEUVER_M] of a turn (the driver needs the road); at most one every [GAP_MS]
 * (a story said, not one tried). [why] says what holds it, for the log.
 */
class GuideCadence(private val gapMs: Long = GAP_MS) {
    var lastToldAt: Long? = null
        private set

    fun why(now: Long, busy: GuideBusy): String? = when {
        busy.call -> "call"
        busy.voiceTurn -> "voice turn"
        busy.navPrompt -> "navigation prompt"
        busy.reading -> "message"
        busy.speaking -> "speaking"
        busy.maneuverM != null && busy.maneuverM < MANEUVER_M -> "maneuver"
        lastToldAt?.let { now - it < gapMs } == true -> "too soon"
        else -> null
    }

    fun mayTell(now: Long, busy: GuideBusy): Boolean = why(now, busy) == null

    fun told(now: Long) {
        lastToldAt = now
    }

    companion object {
        const val GAP_MS = 4 * 60_000L
        const val MANEUVER_M = 500.0
    }
}

/**
 * "Long trips only" (pure): a trip longer than [TRIP_M] (the route's length, or as far driven this session), or the
 * car more than [AWAY_M] from home (the home city: a recent place called home, else the prayer times' city).
 */
object LongTrip {
    const val TRIP_M = 50_000.0
    const val AWAY_M = 30_000.0

    fun long(routeM: Double?, drivenM: Double, fromHomeM: Double?): Boolean =
        (routeM ?: 0.0) > TRIP_M || drivenM > TRIP_M || (fromHomeM ?: 0.0) > AWAY_M

    /** Whether the guide works now. */
    fun active(mode: TourGuideMode, long: Boolean, offForTrip: Boolean): Boolean = when {
        offForTrip -> false
        mode == TourGuideMode.ON -> true
        mode == TourGuideMode.LONG_TRIPS -> long
        else -> false
    }
}

/**
 * When the landmarks ahead are asked for again (pure): with a route, once the car has driven [ROUTE_STEP_M] of the
 * [ROUTE_AHEAD_M] corridor asked for last; with none, a [FREE_RADIUS_M] circle ahead, asked again after
 * [FREE_STEP_M] driven. Never sooner than [MIN_GAP_MS] after the last try, [BACKOFF_MS] after Overpass refused
 * (busy, rate limit).
 */
object FetchPlan {
    const val ROUTE_AHEAD_M = 25_000.0
    const val ROUTE_STEP_M = 20_000.0
    const val ROUTE_RADIUS_M = 2_000
    const val FREE_RADIUS_M = 3_000
    /** The free circle's centre, ahead of the car along its heading. */
    const val FREE_AHEAD_M = 2_000.0
    const val FREE_STEP_M = 5_000.0
    const val MIN_GAP_MS = 3 * 60_000L
    const val BACKOFF_MS = 10 * 60_000L

    /**
     * [sinceM]: driven since the last query (null: none yet this trip); [sinceMs]: since the last try (null: none);
     * [refused]: the last try was refused; [routed]: a route is followed now, [routedBefore]: one was at the last query.
     */
    fun due(sinceM: Double?, sinceMs: Long?, refused: Boolean, routed: Boolean, routedBefore: Boolean): Boolean {
        if (sinceMs != null && sinceMs < if (refused) BACKOFF_MS else MIN_GAP_MS) return false
        if (sinceM == null) return true
        // A route just set: its corridor is worth asking for at once
        if (routed && !routedBefore) return true
        return sinceM >= if (routed) ROUTE_STEP_M else FREE_STEP_M
    }

    /** [route]'s points from [alongM] to [aheadM] further, one every [stepM] (latitude, longitude pairs). */
    fun corridor(route: NavRoute, alongM: Double, aheadM: Double = ROUTE_AHEAD_M, stepM: Double = 500.0): DoubleArray {
        val c = route.cumulative
        val out = ArrayList<Double>()
        var last = -1
        var next = alongM
        fun add(i: Int) {
            out += route.lat(i)
            out += route.lon(i)
            last = i
        }
        for (i in 0 until route.size) {
            // A stretch wholly behind the car
            if (i + 1 < route.size && c[i + 1] < alongM) continue
            if (c[i] > alongM + aheadM) {
                add(i)
                break
            }
            if (last < 0 || c[i] >= next) {
                add(i)
                next = c[i] + stepM
            }
        }
        // The route ends within the corridor: up to its end
        val end = route.size - 1
        if (last in 0 until end && c[end] <= alongM + aheadM) add(end)
        return out.toDoubleArray()
    }
}

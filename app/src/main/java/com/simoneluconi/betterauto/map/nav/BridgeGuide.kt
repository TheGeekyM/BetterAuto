package com.simoneluconi.betterauto.map.nav

import android.content.res.Resources
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.roads.RoadSegment
import com.simoneluconi.betterauto.map.roads.TravelDirection
import com.simoneluconi.betterauto.map.turnDeg
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/** The words for a fork on a bridge, in one language: [stay] on it, or [down] a ramp; [side] -1 left, 0 ahead, 1 right. */
interface BridgeWords {
    fun stay(side: Int): String
    fun down(side: Int): String
}

/**
 * Bridges and flyovers (Cairo's 6th October Bridge): at a fork up there the driver has to know whether the route keeps
 * to the bridge or goes down a ramp beside it, and a route service may give the fork as "straight on", or no step at
 * all while the road keeps its name. Pure, so it can be tested without Android:
 * - [byNames]: a keep onto a road named a bridge stays on it; a ramp off one goes down (no map data needed).
 * - [apply]: with the road data around a stretch of the route (Overture's levels, [RoadSegment.elevationAt]), the
 *   forks and ramps on it told as staying up or going down, and a fork the route has no step for, where a ramp or
 *   slip road leaves the bridge, added as "keep left/right to stay on the bridge".
 */
internal object BridgeGuide {
    /** A road named a bridge or flyover, in the languages the guidance speaks. */
    private val BridgeName = Regex("كوبر[يى]|كبر[يى]|جسر|\\bbridge\\b|\\bflyover\\b|\\bponte\\b|cavalcavia|viadotto", RegexOption.IGNORE_CASE)

    fun isBridgeName(name: String?): Boolean = name != null && BridgeName.containsMatchIn(name)

    /** The words from the app's strings ([res] in the voice language for the voice, the screen's for the card). */
    fun words(res: Resources): BridgeWords = object : BridgeWords {
        override fun stay(side: Int) = res.getString(
            when {
                side < 0 -> R.string.nav_bridge_stay_left
                side > 0 -> R.string.nav_bridge_stay_right
                else -> R.string.nav_bridge_stay
            },
        )

        override fun down(side: Int) = res.getString(if (side < 0) R.string.nav_bridge_down_left else R.string.nav_bridge_down_right)
    }

    /** The side a fork leads to: -1 left, 0 ahead, 1 right; null for a maneuver that is no fork. */
    fun side(kind: ManeuverKind): Int? = when (kind) {
        ManeuverKind.KEEP_LEFT, ManeuverKind.RAMP_LEFT, ManeuverKind.SLIGHT_LEFT -> -1
        ManeuverKind.KEEP_RIGHT, ManeuverKind.RAMP_RIGHT, ManeuverKind.SLIGHT_RIGHT -> 1
        ManeuverKind.KEEP_STRAIGHT -> 0
        else -> null
    }

    /** [m] said and shown as staying on the bridge or going down from it, with the arrow to match. */
    fun withMove(m: Maneuver, move: BridgeMove, words: BridgeWords): Maneuver {
        val side = side(m.kind) ?: return m
        if (move == BridgeMove.DOWN && side == 0) return m
        val kind = when (move) {
            BridgeMove.STAY -> if (side < 0) ManeuverKind.KEEP_LEFT else if (side > 0) ManeuverKind.KEEP_RIGHT else ManeuverKind.KEEP_STRAIGHT
            BridgeMove.DOWN -> if (side < 0) ManeuverKind.RAMP_LEFT else ManeuverKind.RAMP_RIGHT
        }
        val text = if (move == BridgeMove.STAY) words.stay(side) else words.down(side)
        return m.copy(kind = kind, bridge = move, instruction = text, spokenNow = text, spokenSoon = text.replaceFirstChar { it.lowercase() })
    }

    /**
     * By the names alone, on a road named a bridge (the one the step before led onto): a keep onto a road named a
     * bridge stays on it, a ramp onto one that is not goes down. Nothing else changes; a keep from the street onto a
     * bridge is no "stay".
     */
    fun byNames(route: NavRoute, words: BridgeWords): NavRoute {
        var changed = false
        val out = route.maneuvers.mapIndexed { i, m ->
            if (m.bridge != null) return@mapIndexed m
            // The road the car is on: the one the step before led onto
            val before = route.maneuvers.getOrNull(i - 1)
            val onBridge = before != null && isBridgeName(before.street ?: before.instruction)
            val move = when (m.kind) {
                ManeuverKind.KEEP_LEFT, ManeuverKind.KEEP_RIGHT, ManeuverKind.KEEP_STRAIGHT ->
                    BridgeMove.STAY.takeIf { onBridge && isBridgeName(m.street ?: m.instruction) }
                ManeuverKind.RAMP_LEFT, ManeuverKind.RAMP_RIGHT -> BridgeMove.DOWN.takeIf { onBridge && !isBridgeName(m.street) }
                else -> null
            } ?: return@mapIndexed m
            changed = true
            withMove(m, move, words)
        }
        return if (changed) route.withManeuvers(out) else route
    }

    /**
     * [route] with what [roads] say between [fromM] and [toM] along it: its forks and ramps there told as staying on a
     * bridge or going down from it, and the forks off a bridge it has no step for added ([forks]).
     */
    fun apply(route: NavRoute, fromM: Double, toM: Double, roads: List<RoadSegment>, words: BridgeWords): NavRoute {
        if (roads.isEmpty()) return route
        val c = route.cumulative
        var changed = false
        val kept = route.maneuvers.map { m ->
            // The levels win over a guess by the names (a keep onto a ramp that is still called the bridge)
            if (side(m.kind) == null || m.beginIndex !in 0 until route.size || c[m.beginIndex] !in fromM..toM) return@map m
            val move = classify(route, m, roads) ?: return@map m
            if (move == m.bridge) return@map m
            changed = true
            withMove(m, move, words)
        }
        val added = forks(route, fromM, toM, roads).map { f ->
            val text = words.stay(side(f.kind) ?: 0)
            Maneuver(f.kind, text, null, text, text.replaceFirstChar { it.lowercase() }, f.index, bridge = BridgeMove.STAY)
        }
        if (!changed && added.isEmpty()) return route
        // In the route's order; a step of the route's own first where two share a point
        return route.withManeuvers((kept + added).sortedWith(compareBy { it.beginIndex }))
    }

    /** A fork with no step of the route's: where it is (a point of the route) and which way to keep. */
    class Fork(val index: Int, val kind: ManeuverKind)

    /**
     * Whether the fork or ramp [m] keeps to a bridge or goes down from it: the route up on a bridge before it, then on
     * the ground within a ramp's length ([DOWN_SOON_M], or [DOWN_M] on a slip road), or still up on the same kind of
     * road (no slip road). Null when the roads don't say.
     */
    fun classify(route: NavRoute, m: Maneuver, roads: List<RoadSegment>): BridgeMove? {
        val at = route.cumulative[m.beginIndex]
        val end = route.cumulative.last()
        val before = roadAt(route, at - BEFORE_M, roads) ?: return null
        if (before.elevation < 1) return null
        val after = roadAt(route, at + AFTER_M, roads) ?: return null
        fun groundWithin(metres: Double) = DOWN_SAMPLES.filter { it <= metres && at + it < end }.any { roadAt(route, at + it, roads)?.elevation == 0 }
        return when {
            groundWithin(DOWN_SOON_M) -> BridgeMove.DOWN
            after.road.isLink && groundWithin(DOWN_M) -> BridgeMove.DOWN
            !after.road.isLink && after.elevation >= 1 -> BridgeMove.STAY
            else -> null
        }
    }

    /**
     * The forks off a bridge between [fromM] and [toM] the route has no step for: a junction of the road the route
     * runs on, up on a bridge before and after it (not a slip road), where a slip road, a road going down or another
     * flyover leaves on one side within [FORK_DEG] of the route's way. Keep to the other side; branches on both sides:
     * keep straight on.
     */
    fun forks(route: NavRoute, fromM: Double, toM: Double, roads: List<RoadSegment>): List<Fork> {
        val c = route.cumulative
        val steps = route.maneuvers.filter { it.beginIndex in 0 until route.size }.map { c[it.beginIndex] }
        val junctions = roads.flatMap { it.junctions }.distinctBy { it.id }
        val out = ArrayList<Pair<Double, Fork>>()
        for (j in junctions) {
            val (along, off) = locateOnRoute(route, j.latitude, j.longitude, fromM, toM) ?: continue
            if (off > ON_ROUTE_M || along < fromM || along > toM || along + AHEAD_M > c.last()) continue
            if (steps.any { abs(it - along) < NEAR_STEP_M }) continue
            if (out.any { abs(it.first - along) < NEAR_STEP_M }) continue
            // The route's own road there: one of the junction's that follows the line (the street under a flyover has
            // junctions of its own, and runs too close to the flyover for the nearest road to tell them apart)
            val here = roads.filter { it.junctions.any { k -> k.id == j.id } }
            val before = here.firstOrNull { follows(route, it, along - BEFORE_M) } ?: continue
            val after = here.firstOrNull { !it.isLink && follows(route, it, along + AFTER_M) } ?: continue
            if (elevationNear(before, route, along - BEFORE_M) < 1 || elevationNear(after, route, along + AFTER_M) < 1) continue
            val (outLat, outLon) = pointAlong(route, along + AHEAD_M)
            val way = bearingDeg(j.latitude, j.longitude, outLat, outLon)
            var left = false
            var right = false
            for (road in here) {
                if (road === before || road === after || road.roadClass !in Drivable) continue
                val at = locate(road, j.latitude, j.longitude) ?: continue
                if (at.distanceM > ON_ROUTE_M) continue
                for (dir in intArrayOf(1, -1)) {
                    if (road.oneWay == TravelDirection.FORWARD && dir < 0 || road.oneWay == TravelDirection.BACKWARD && dir > 0) continue
                    // A ramp parts from the bridge slowly: looked at as far along it as it goes, up to BRANCH_M
                    val room = if (dir > 0) road.lengthM - at.along else at.along
                    if (room < MIN_BRANCH_M) continue
                    val farAlong = at.along + dir * minOf(BRANCH_M, room)
                    val (pLat, pLon) = pointOn(road, farAlong)
                    // The route itself, ahead or behind
                    val near = locateOnRoute(route, pLat, pLon, along - 2 * BRANCH_M, along + 2 * BRANCH_M)
                    if (near != null && near.second < ON_ROUTE_M) continue
                    val turn = turnDeg(way, bearingDeg(j.latitude, j.longitude, pLat, pLon))
                    if (abs(turn) > FORK_DEG) continue
                    // A ramp, a road going down, or another flyover parting from this one; not the same road going on
                    val farElevation = road.elevationAt((farAlong / road.lengthM).coerceIn(0.0, 1.0))
                    if (!road.isLink && farElevation != 0 && road.name != null && road.name == after.name) continue
                    if (turn > 0) right = true else left = true
                }
            }
            val kind = when {
                left && right -> ManeuverKind.KEEP_STRAIGHT
                right -> ManeuverKind.KEEP_LEFT
                left -> ManeuverKind.KEEP_RIGHT
                else -> continue
            }
            out += along to Fork(indexAt(route, along), kind)
        }
        return out.sortedBy { it.first }.map { it.second }
    }

    /** Whether [road] runs along the route at [alongM] metres along it. */
    private fun follows(route: NavRoute, road: RoadSegment, alongM: Double): Boolean {
        val (lat, lon) = pointAlong(route, alongM)
        return (locate(road, lat, lon)?.distanceM ?: return false) <= ON_ROUTE_M
    }

    /** How high [road] runs where it passes the route's point [alongM] metres along; 0 when not known. */
    private fun elevationNear(road: RoadSegment, route: NavRoute, alongM: Double): Int {
        val (lat, lon) = pointAlong(route, alongM)
        val at = locate(road, lat, lon) ?: return 0
        return road.elevationAt((at.along / road.lengthM).coerceIn(0.0, 1.0)) ?: 0
    }

    /** The road the route runs on [alongM] metres along it, and how high it runs there. */
    class RoadHere(val road: RoadSegment, val elevation: Int)

    /**
     * The road under the route at [alongM]: among those within [ON_ROAD_M] going its way, the one that follows the
     * route's line best over [FOLLOW_M] either side (a flyover and the street under it part where its ramps do).
     * Null when none, or its height there isn't known.
     */
    fun roadAt(route: NavRoute, alongM: Double, roads: List<RoadSegment>): RoadHere? {
        val end = route.cumulative.last()
        val m = alongM.coerceIn(0.0, end)
        val (lat, lon) = pointAlong(route, m)
        val (aLat, aLon) = pointAlong(route, (m - 10).coerceAtLeast(0.0))
        val (bLat, bLon) = pointAlong(route, (m + 10).coerceAtMost(end))
        if (distanceM(aLat, aLon, bLat, bLon) < 1) return null
        val way = bearingDeg(aLat, aLon, bLat, bLon)
        val samples = FOLLOW_SAMPLES.map { pointAlong(route, (m + it).coerceIn(0.0, end)) }
        var best: Pair<RoadSegment, Double>? = null
        var bestScore = Double.MAX_VALUE
        for (road in roads) {
            if (road.roadClass !in Drivable) continue
            val at = locate(road, lat, lon) ?: continue
            if (at.distanceM > ON_ROAD_M) continue
            val diff = abs(turnDeg(way, at.bearing.toFloat()))
            if (minOf(diff, 180 - diff) > ALIGN_DEG) continue
            val score = samples.sumOf { (sLat, sLon) -> minOf(locate(road, sLat, sLon)?.distanceM ?: FAR_M, FAR_M) }
            if (score < bestScore) {
                bestScore = score
                best = road to at.along
            }
        }
        val (road, along) = best ?: return null
        val elevation = road.elevationAt((along / road.lengthM).coerceIn(0.0, 1.0)) ?: return null
        return RoadHere(road, elevation)
    }

    /** The point [alongM] metres along the route. */
    internal fun pointAlong(route: NavRoute, alongM: Double): Pair<Double, Double> {
        val c = route.cumulative
        val m = alongM.coerceIn(0.0, c.last())
        var i = java.util.Arrays.binarySearch(c, m)
        if (i < 0) i = -i - 2
        i = i.coerceIn(0, route.size - 2)
        val length = c[i + 1] - c[i]
        val t = if (length <= 0) 0.0 else ((m - c[i]) / length).coerceIn(0.0, 1.0)
        return (route.lat(i) + (route.lat(i + 1) - route.lat(i)) * t) to (route.lon(i) + (route.lon(i + 1) - route.lon(i)) * t)
    }

    /** The route's point nearest to [alongM] metres along it. */
    private fun indexAt(route: NavRoute, alongM: Double): Int {
        val c = route.cumulative
        var i = java.util.Arrays.binarySearch(c, alongM)
        if (i >= 0) return i
        i = -i - 1
        if (i >= c.size) return c.size - 1
        if (i == 0) return 0
        return if (c[i] - alongM < alongM - c[i - 1]) i else i - 1
    }

    /** Where a point falls on the route between [fromM] and [toM] (metres along it) and how far from it; null when the stretch is empty. */
    private fun locateOnRoute(route: NavRoute, lat: Double, lon: Double, fromM: Double, toM: Double): Pair<Double, Double>? {
        val c = route.cumulative
        val cosLat = cos(Math.toRadians(lat))
        var best: Pair<Double, Double>? = null
        for (i in 0 until route.size - 1) {
            if (c[i + 1] < fromM || c[i] > toM) continue
            val ax = Math.toRadians(route.lon(i) - lon) * cosLat * EARTH_M
            val ay = Math.toRadians(route.lat(i) - lat) * EARTH_M
            val dx = Math.toRadians(route.lon(i + 1) - route.lon(i)) * cosLat * EARTH_M
            val dy = Math.toRadians(route.lat(i + 1) - route.lat(i)) * EARTH_M
            val len2 = dx * dx + dy * dy
            if (len2 == 0.0) continue
            val t = ((-ax) * dx + (-ay) * dy).div(len2).coerceIn(0.0, 1.0)
            val d = sqrt((ax + t * dx) * (ax + t * dx) + (ay + t * dy) * (ay + t * dy))
            if (best == null || d < best.second) best = (c[i] + t * (c[i + 1] - c[i])) to d
        }
        return best
    }

    private class OnRoad(val along: Double, val distanceM: Double, val bearing: Double)

    /** The nearest point of [road] to a point: how far along it, how far from it, the line's bearing there. */
    private fun locate(road: RoadSegment, latitude: Double, longitude: Double): OnRoad? {
        val cosLat = cos(Math.toRadians(latitude))
        var best: OnRoad? = null
        var along = 0.0
        for (i in 0 until road.size - 1) {
            val ax = Math.toRadians(road.lon(i) - longitude) * cosLat * EARTH_M
            val ay = Math.toRadians(road.lat(i) - latitude) * EARTH_M
            val dx = Math.toRadians(road.lon(i + 1) - road.lon(i)) * cosLat * EARTH_M
            val dy = Math.toRadians(road.lat(i + 1) - road.lat(i)) * EARTH_M
            val len2 = dx * dx + dy * dy
            if (len2 == 0.0) continue
            val len = sqrt(len2)
            val t = ((-ax) * dx + (-ay) * dy).div(len2).coerceIn(0.0, 1.0)
            val d = sqrt((ax + t * dx) * (ax + t * dx) + (ay + t * dy) * (ay + t * dy))
            if (best == null || d < best.distanceM) best = OnRoad(along + t * len, d, (Math.toDegrees(atan2(dx, dy)) + 360) % 360)
            along += len
        }
        return best
    }

    /** The point [along] metres from the start of [road]. */
    private fun pointOn(road: RoadSegment, along: Double): Pair<Double, Double> {
        var left = along.coerceAtLeast(0.0)
        for (i in 0 until road.size - 1) {
            val len = RoadSegment.metresBetween(road.lat(i), road.lon(i), road.lat(i + 1), road.lon(i + 1))
            if (len == 0.0) continue
            if (left <= len) {
                val t = left / len
                return (road.lat(i) + (road.lat(i + 1) - road.lat(i)) * t) to (road.lon(i) + (road.lon(i + 1) - road.lon(i)) * t)
            }
            left -= len
        }
        return road.lat(road.size - 1) to road.lon(road.size - 1)
    }

    /** Classes a car takes (Overture's). */
    private val Drivable = setOf("motorway", "trunk", "primary", "secondary", "tertiary", "residential", "unclassified", "living_street", "unknown")

    /** Where the route is before a fork, and after it (past the few metres the two ways share). */
    private const val BEFORE_M = 40.0
    private const val AFTER_M = 60.0

    /** On the ground this soon after the fork: a ramp down, whatever the data calls it. */
    private const val DOWN_SOON_M = 200.0

    /** On a slip road, down within this much. */
    private const val DOWN_M = 400.0
    private val DOWN_SAMPLES = listOf(100.0, 150.0, 200.0, 300.0, 400.0)

    /** The route's way out of a junction, measured this far on. */
    private const val AHEAD_M = 40.0

    /** How far along a branch its way is measured; a shorter piece of road says nothing. */
    private const val BRANCH_M = 100.0
    private const val MIN_BRANCH_M = 30.0

    /** A branch within this of the route's way is a fork a driver can take by mistake. */
    private const val FORK_DEG = 60.0

    /** A junction this close to the route is on it. */
    private const val ON_ROUTE_M = 8.0

    /** A fork this close to a step of the route's is that step. */
    private const val NEAR_STEP_M = 150.0

    /** A road this close to the route, going its way, may be the one it runs on. */
    private const val ON_ROAD_M = 12.0
    private const val ALIGN_DEG = 35.0
    private val FOLLOW_SAMPLES = listOf(-50.0, -25.0, 0.0, 25.0, 50.0)
    private const val FAR_M = 40.0

    private const val EARTH_M = 6_371_000.0
}

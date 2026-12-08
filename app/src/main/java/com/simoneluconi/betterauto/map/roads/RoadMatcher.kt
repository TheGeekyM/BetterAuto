package com.simoneluconi.betterauto.map.roads

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Picks the road the car is on from the roads around it: the nearest one, weighed by how well its direction
 * agrees with the car's heading (a side street at a junction, or a parallel road, runs another way), and
 * sticking to the road it was on unless another is clearly better, so a junction doesn't flicker the name.
 *
 * Where roads are stacked (a flyover over the street it crosses, an expressway beside its service road) the GPS
 * can't tell which one the car is on, so the road network decides: a car leaves its road only at a junction it
 * has just passed (Overture's connectors: an elevated road meets the rest only at its ramps). A road not joined
 * to the current one through such a junction must be much better, for several fixes, or the current one must be
 * out of reach; one at another level, or a minor road at expressway speed, more still. Roads without junction data
 * are matched as before.
 */
class RoadMatcher {
    private var current: RoadSegment? = null
    private var currentElevation: Int? = null
    private var lastLat = Double.NaN
    private var lastLon = Double.NaN
    /** Metres the car has gone since the matcher started, to age [passed]. */
    private var travelled = 0.0
    /** Junctions the car came near, with [travelled] then. */
    private val passed = HashMap<String, Double>()
    private var challenger: String? = null
    private var challengerFixes = 0
    /** Fixes in a row a road has been clearly nearer than the current one, penalties aside: the slow way out of a wrong road. */
    private var nearerId: String? = null
    private var challengerNearer = 0
    /**
     * The current road is settled: entered through a junction just passed, or the nearest for a few fixes in a row.
     * Only then does the network hold the car on it; a first guess (mid-flyover at the start) can still be put right.
     */
    private var confirmed = false
    private var nearestRun = 0
    /** The road a "kept" line was logged for, once per stretch. */
    private var heldAgainst: String? = null

    /** Why the last [match] left the road before (null when it didn't, or there was none), for the log. Never where. */
    var reason: String? = null
        private set

    /** A line for the log when the last [match] kept the road against a nearer one; null otherwise. Never where. */
    var event: String? = null
        private set

    fun reset() {
        current = null
        currentElevation = null
        lastLat = Double.NaN
        lastLon = Double.NaN
        travelled = 0.0
        passed.clear()
        challenger = null
        challengerFixes = 0
        challengerNearer = 0
        nearerId = null
        confirmed = false
        nearestRun = 0
        heldAgainst = null
        event = null
        reason = null
    }

    fun match(
        roads: List<RoadSegment>, latitude: Double, longitude: Double, bearing: Float?, accuracyM: Float? = null, speedMs: Float? = null,
    ): RoadMatch? {
        event = null
        reason = null
        if (!lastLat.isNaN()) travelled += RoadSegment.metresBetween(lastLat, lastLon, latitude, longitude)
        lastLat = latitude
        lastLon = longitude
        val extra = accuracyM?.coerceAtMost(MAX_EXTRA_M.toFloat())?.toDouble() ?: 0.0
        val maxDistance = MAX_DISTANCE_M + extra
        val near = JUNCTION_NEAR_M + extra
        for (road in roads) for (j in road.junctions) {
            if (RoadSegment.metresBetween(latitude, longitude, j.latitude, j.longitude) <= near) passed[j.id] = travelled
        }
        passed.entries.removeAll { travelled - it.value > JUNCTION_MEMORY_M }

        val scored = ArrayList<Scored>()
        for (road in roads) {
            if (road.size < 2) continue
            val s = score(road, latitude, longitude, bearing) ?: continue
            if (s.match.distanceM > maxDistance) continue
            scored += s
        }
        // Off every road (a car park, a GPS gone wild): no road now, but the last one is kept for when it comes back
        if (scored.isEmpty()) return null

        val cur = current
        val reach = cur?.let { reachable(it, roads) }
        val fast = speedMs != null && speedMs >= FAST_MS
        val moving = bearing != null && (speedMs == null || speedMs >= MOVING_MS)
        val stayElevation = cur?.let { c -> scored.filter { it.match.segment.id == c.id }.minByOrNull { it.score } }
            ?.let { it.match.segment.elevationAt(it.match.fraction) } ?: currentElevation
        for (s in scored) {
            val road = s.match.segment
            var penalty = 0.0
            // Speed says something only one way: fast is an expressway, slow is anything (Cairo's traffic)
            if (fast && road.roadClass in MINOR) penalty += FAST_MINOR_M
            if (moving && road.oneWay != null && s.match.direction != null && road.oneWay != s.match.direction) penalty += WRONG_WAY_M
            if (confirmed && cur != null && road.id != cur.id && reach != null && road.junctions.isNotEmpty() && road.id !in reach) {
                s.unconnected = true
                penalty += UNCONNECTED_M
                val e = road.elevationAt(s.match.fraction)
                if (e != null && stayElevation != null && e != stayElevation) {
                    s.otherLevel = true
                    penalty += LEVEL_M
                }
            }
            s.total = s.score + penalty
        }
        val best = scored.minBy { it.total }
        val stay = cur?.let { c -> scored.filter { it.match.segment.id == c.id }.minByOrNull { it.total } }
        // Clearly nearer, penalties aside, for a long while: a junction must be missing from the data
        val nearest = scored.minBy { it.score }
        if (stay != null && nearest.match.segment.id != stay.match.segment.id && nearest.score <= stay.score - NEARER_M) {
            challengerNearer = if (nearerId == nearest.match.segment.id) challengerNearer + 1 else 1
            nearerId = nearest.match.segment.id
        } else {
            challengerNearer = 0
            nearerId = null
        }

        val chosen: Scored = when {
            stay == null -> {
                if (cur != null) reason = why("the last one out of reach", speedMs)
                best
            }
            challengerNearer >= LONG_EVIDENCE_FIXES -> {
                reason = why("not joined to the last one, but clearly nearer for $challengerNearer fixes", speedMs)
                nearest
            }
            best === stay -> {
                challenger = null
                stay
            }
            !best.unconnected && best.total <= stay.total - STICK_M -> {
                reason = why(
                    when {
                        reach == null || best.match.segment.junctions.isEmpty() -> "nearer, no junction data"
                        best.match.segment.id in reach -> "joined at a junction just passed"
                        else -> "nearer, the last one not settled yet"
                    },
                    speedMs,
                )
                best
            }
            best.unconnected -> {
                // Better even with the penalty, or the current road clearly left behind: only when it lasts
                val strong = best.total <= stay.total - STICK_M ||
                    (stay.match.distanceM >= ESCAPE_DISTANCE_M && best.score <= stay.score - ESCAPE_MARGIN_M)
                challengerFixes = if (strong) (if (challenger == best.match.segment.id) challengerFixes + 1 else 1) else 0
                challenger = if (strong) best.match.segment.id else null
                if (challengerFixes >= EVIDENCE_FIXES) {
                    reason = why("not joined to the last one, but nearer for $challengerFixes fixes", speedMs)
                    best
                } else {
                    stay
                }
            }
            else -> stay
        }
        // A nearer road kept off for not being joined: one line per stretch, the case of the flyover
        if (chosen === stay && nearest.unconnected && nearest.score < stay.score - STICK_M && heldAgainst != nearest.match.segment.id) {
            heldAgainst = nearest.match.segment.id
            event = "Map: kept the ${describe(stay)}: a ${describe(nearest)} ${(stay.score - nearest.score).roundToInt()} m nearer is not joined to it" +
                (if (nearest.otherLevel) " and runs at another level" else "") + speedBand(speedMs)
        }
        if (chosen.match.segment.id != cur?.id) {
            current = chosen.match.segment
            challenger = null
            challengerFixes = 0
            challengerNearer = 0
            nearerId = null
            heldAgainst = null
            // Through a junction just passed the new road is as sure as the last; a guess must prove itself
            confirmed = confirmed && cur != null && reach != null && chosen.match.segment.id in reach
            nearestRun = 0
        } else {
            current = chosen.match.segment
        }
        if (!confirmed) {
            nearestRun = if (scored.all { chosen.score <= it.score }) nearestRun + 1 else 0
            if (nearestRun >= CONFIRM_FIXES) confirmed = true
        }
        currentElevation = chosen.match.segment.elevationAt(chosen.match.fraction) ?: currentElevation
        return chosen.match
    }

    /**
     * The roads the car can have reached from [from] through the junctions it passed: [from] itself, those sharing a
     * passed junction with it, and so on a few roads deep (short links in an interchange). Null when [from] has no
     * junction data: then nothing is known about what joins it.
     */
    private fun reachable(from: RoadSegment, roads: List<RoadSegment>): Set<String>? {
        if (from.junctions.isEmpty()) return null
        val byJunction = HashMap<String, MutableList<RoadSegment>>()
        for (road in roads) for (j in road.junctions) if (j.id in passed) byJunction.getOrPut(j.id) { ArrayList() } += road
        val out = hashSetOf(from.id)
        var frontier = listOf(from)
        repeat(MAX_HOPS) {
            val next = ArrayList<RoadSegment>()
            for (road in frontier) for (j in road.junctions) {
                if (j.id !in passed) continue
                for (other in byJunction[j.id].orEmpty()) if (out.add(other.id)) next += other
            }
            if (next.isEmpty()) return out
            frontier = next
        }
        return out
    }

    private fun why(text: String, speedMs: Float?): String = text + speedBand(speedMs)

    private fun describe(s: Scored): String {
        val road = s.match.segment
        val level = when (val e = road.elevationAt(s.match.fraction)) {
            null, 0 -> ""
            else -> " at level $e"
        }
        return "${road.roadClass}${if (road.isLink) " link" else ""} road$level"
    }

    private fun speedBand(speedMs: Float?): String =
        speedMs?.let { ", at about ${((it * 3.6) / 10).roundToInt() * 10} km/h" } ?: ""

    private class Scored(val match: RoadMatch, val score: Double) {
        var total = score
        var unconnected = false
        var otherLevel = false
    }

    private fun score(road: RoadSegment, latitude: Double, longitude: Double, bearing: Float?): Scored? {
        val cosLat = cos(Math.toRadians(latitude))
        fun x(i: Int) = Math.toRadians(road.lon(i) - longitude) * cosLat * EARTH_RADIUS_M
        fun y(i: Int) = Math.toRadians(road.lat(i) - latitude) * EARTH_RADIUS_M

        var total = 0.0
        for (i in 0 until road.size - 1) total += hypot(x(i + 1) - x(i), y(i + 1) - y(i))
        if (total <= 0.0) return null

        var bestD = Double.MAX_VALUE
        var bestAlong = 0.0
        var bestEdgeBearing = 0.0
        var along = 0.0
        for (i in 0 until road.size - 1) {
            val ax = x(i)
            val ay = y(i)
            val dx = x(i + 1) - ax
            val dy = y(i + 1) - ay
            val len2 = dx * dx + dy * dy
            val len = sqrt(len2)
            if (len2 == 0.0) continue
            // The car is at the origin: the nearest point of this edge to it
            val t = ((-ax) * dx + (-ay) * dy).div(len2).coerceIn(0.0, 1.0)
            val d = hypot(ax + t * dx, ay + t * dy)
            if (d < bestD) {
                bestD = d
                bestAlong = along + t * len
                bestEdgeBearing = (Math.toDegrees(atan2(dx, dy)) + 360) % 360
            }
            along += len
        }
        var direction: TravelDirection? = null
        var penalty = 0.0
        if (bearing != null) {
            val diff = angleDiff(bearing.toDouble(), bestEdgeBearing)
            direction = if (diff <= 90) TravelDirection.FORWARD else TravelDirection.BACKWARD
            // How far the road's line is from the car's, either way along it
            penalty = minOf(diff, 180 - diff) / 90 * HEADING_WEIGHT_M
        }
        return Scored(RoadMatch(road, bestAlong / total, direction, bestD), bestD + penalty)
    }

    companion object {
        /** Farther than this from every road: not on any road the data knows (a car park, a field). */
        const val MAX_DISTANCE_M = 25.0
        private const val MAX_EXTRA_M = 25.0
        /** A road at right angles to the car counts as this much farther away. */
        private const val HEADING_WEIGHT_M = 25.0
        /** How much better another road must be to leave the current one. */
        private const val STICK_M = 8.0

        /** A junction this near the car (plus the GPS's error) counts as passed, for this many metres after. */
        private const val JUNCTION_NEAR_M = 30.0
        private const val JUNCTION_MEMORY_M = 250.0
        private const val MAX_HOPS = 3
        /** A road not joined to the current one through a junction just passed counts as this much farther. */
        private const val UNCONNECTED_M = 20.0
        /** ... and this much more at another level (the street under a flyover). */
        private const val LEVEL_M = 25.0
        /** Above this (60 km/h) a service road, a residential street are unlikely. */
        private const val FAST_MS = 16.7f
        private const val FAST_MINOR_M = 10.0
        /** A one-way road the wrong way: the other carriageway, most likely. */
        private const val WRONG_WAY_M = 15.0
        private const val MOVING_MS = 3f
        /** An unjoined road wins only after this many fixes in a row; or when the current road is this far and the other this much nearer. */
        private const val EVIDENCE_FIXES = 4
        /** ... or this much nearer, penalties aside, for this many fixes: the junction must be missing from the data. */
        private const val NEARER_M = 10.0
        private const val LONG_EVIDENCE_FIXES = 30
        /** The nearest this many fixes in a row: the road is settled. */
        private const val CONFIRM_FIXES = 3
        private const val ESCAPE_DISTANCE_M = 20.0
        private const val ESCAPE_MARGIN_M = 12.0
        private val MINOR = setOf("service", "residential", "living_street", "unclassified")
        private const val EARTH_RADIUS_M = 6_371_000.0

        private fun hypot(a: Double, b: Double) = sqrt(a * a + b * b)

        /** 0..180 degrees between two bearings. */
        fun angleDiff(a: Double, b: Double): Double {
            val d = abs((a - b) % 360)
            return if (d > 180) 360 - d else d
        }
    }
}

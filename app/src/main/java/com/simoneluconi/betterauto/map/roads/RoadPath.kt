package com.simoneluconi.betterauto.map.roads

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Moving along the road network, for a car with no GPS (a tunnel): on along the road's line, and at its end onto
 * the road it joins there (the same road's next piece first, then the one going the car's way). Pure.
 */
object RoadPath {
    /**
     * The point [metres] on from [latitude], [longitude] along [road], the way [bearing] points, with the road's way
     * there in [RoadPoint.bearing] ([RoadPoint.distanceM] is how far it went). Null when the point is not on [road].
     * Past the end of every road known, it goes straight on.
     */
    fun advance(roads: List<RoadSegment>, road: RoadSegment, latitude: Double, longitude: Double, bearing: Double, metres: Double): RoadPoint? {
        val start = locate(road, latitude, longitude) ?: return null
        if (start.distanceM > ON_ROAD_M) return null
        var seg = road
        var forward = RoadMatcher.angleDiff(bearing, start.bearing) <= 90
        var along = start.along
        // The car already turning off the road's line (a gyroscope or compass says so): the way it takes at the end
        val roadWay = if (forward) start.bearing else (start.bearing + 180) % 360
        var turn = signedTurn(roadWay, bearing).coerceIn(-MAX_TURN_DEG, MAX_TURN_DEG)
        var left = metres
        val visited = hashSetOf(seg)
        repeat(MAX_ROADS) {
            val length = seg.lengthM
            val room = if (forward) length - along else along
            if (left <= room) {
                val p = pointAt(seg, if (forward) along + left else along - left)
                return RoadPoint(p.latitude, p.longitude, metres, if (forward) p.bearing else (p.bearing + 180) % 360)
            }
            left -= room
            val endIndex = if (forward) seg.size - 1 else 0
            val endLat = seg.lat(endIndex)
            val endLon = seg.lon(endIndex)
            val endWay = pointAt(seg, if (forward) length else 0.0).bearing.let { if (forward) it else (it + 180) % 360 }
            val next = next(roads, seg, endLat, endLon, (endWay + turn + 360) % 360, visited)
            if (next == null) {
                val (lat, lon) = straight(endLat, endLon, endWay, left)
                return RoadPoint(lat, lon, metres, endWay)
            }
            turn = 0.0
            seg = next.road
            forward = next.forward
            along = next.along
            visited += seg
        }
        val p = pointAt(seg, along)
        return RoadPoint(p.latitude, p.longitude, metres - left, if (forward) p.bearing else (p.bearing + 180) % 360)
    }

    private class Next(val road: RoadSegment, val forward: Boolean, val along: Double)

    /** The road to carry on onto at [lat], [lon], the end of [from]: the way nearest [way], never back. */
    private fun next(roads: List<RoadSegment>, from: RoadSegment, lat: Double, lon: Double, way: Double, visited: Set<RoadSegment>): Next? {
        val joints = from.junctions.filter { RoadSegment.metresBetween(lat, lon, it.latitude, it.longitude) <= JOIN_M }.map { it.id }.toSet()
        var best: Next? = null
        var bestScore = Double.MAX_VALUE
        for (road in roads) {
            if (road in visited || road.size < 2) continue
            val joined = road.junctions.any { it.id in joints } ||
                RoadSegment.metresBetween(lat, lon, road.lat(0), road.lon(0)) <= TOUCH_M ||
                RoadSegment.metresBetween(lat, lon, road.lat(road.size - 1), road.lon(road.size - 1)) <= TOUCH_M
            if (!joined) continue
            val at = locate(road, lat, lon) ?: continue
            if (at.distanceM > JOIN_M) continue
            val length = road.lengthM
            for (forward in listOf(true, false)) {
                if (forward && at.along >= length - END_M) continue
                if (!forward && at.along <= END_M) continue
                if (road.oneWay != null && road.oneWay != (if (forward) TravelDirection.FORWARD else TravelDirection.BACKWARD)) continue
                val b = pointAt(road, (if (forward) at.along + END_M else at.along - END_M).coerceIn(0.0, length)).bearing
                val goes = if (forward) b else (b + 180) % 360
                val diff = RoadMatcher.angleDiff(way, goes)
                if (diff > MAX_TURN_AT_END_DEG) continue
                var score = diff
                // The same road on (its next piece, a tile further), then one of the same name and kind
                if (road.id == from.id) score -= 60
                if (road.name != null && road.name == from.name) score -= 15
                if (road.roadClass == from.roadClass) score -= 5
                if (score < bestScore) {
                    bestScore = score
                    best = Next(road, forward, at.along)
                }
            }
        }
        return best
    }

    private class Located(val along: Double, val distanceM: Double, val bearing: Double)

    /** The nearest point of [road] to a point: how far along it, how far from it, the line's bearing there. */
    private fun locate(road: RoadSegment, latitude: Double, longitude: Double): Located? {
        val cosLat = cos(Math.toRadians(latitude))
        var bestD = Double.MAX_VALUE
        var best: Located? = null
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
            val px = ax + t * dx
            val py = ay + t * dy
            val d = sqrt(px * px + py * py)
            if (d < bestD) {
                bestD = d
                best = Located(along + t * len, d, (Math.toDegrees(atan2(dx, dy)) + 360) % 360)
            }
            along += len
        }
        return best
    }

    /** The point [along] metres from the start of [road], with the line's bearing there (drawing order). */
    internal fun pointAt(road: RoadSegment, along: Double): RoadPoint {
        var left = along.coerceAtLeast(0.0)
        var lastBearing = 0.0
        for (i in 0 until road.size - 1) {
            val len = RoadSegment.metresBetween(road.lat(i), road.lon(i), road.lat(i + 1), road.lon(i + 1))
            if (len == 0.0) continue
            val cosLat = cos(Math.toRadians(road.lat(i)))
            lastBearing = (Math.toDegrees(atan2(Math.toRadians(road.lon(i + 1) - road.lon(i)) * cosLat, Math.toRadians(road.lat(i + 1) - road.lat(i)))) + 360) % 360
            if (left <= len) {
                val t = left / len
                return RoadPoint(road.lat(i) + (road.lat(i + 1) - road.lat(i)) * t, road.lon(i) + (road.lon(i + 1) - road.lon(i)) * t, 0.0, lastBearing)
            }
            left -= len
        }
        return RoadPoint(road.lat(road.size - 1), road.lon(road.size - 1), 0.0, lastBearing)
    }

    /** Clockwise turn from [from] to [to], -180..180. */
    private fun signedTurn(from: Double, to: Double): Double = ((to - from + 540.0) % 360.0) - 180.0

    private fun straight(lat: Double, lon: Double, bearing: Double, metres: Double): Pair<Double, Double> {
        val b = Math.toRadians(bearing)
        return (lat + Math.toDegrees(metres * cos(b) / EARTH_M)) to
            (lon + Math.toDegrees(metres * sin(b) / (EARTH_M * cos(Math.toRadians(lat)))))
    }

    /** Farther than this from the road, the car is not on it. */
    private const val ON_ROAD_M = 30.0
    /** A junction or another road's end this near a road's end joins them. */
    private const val JOIN_M = 15.0
    private const val TOUCH_M = 3.0
    private const val END_M = 1.0
    private const val MAX_TURN_DEG = 90.0
    /** Sharper than this at a road's end is a way back, not on. */
    private const val MAX_TURN_AT_END_DEG = 120.0
    private const val MAX_ROADS = 8
    private const val EARTH_M = 6_371_000.0
}

package com.simoneluconi.betterauto.ui.map

import com.simoneluconi.betterauto.map.cameras.SpeedCamera
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.nav.TrafficSpeed
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The pure part of what CarMap draws: the route's GeoJSON, its traffic, the flow along it and where the camera looks.
 * No MapLibre here, so it can be tested on the JVM.
 */

/** How the traffic flows along a stretch of the route. */
enum class TrafficLevel(val key: String) {
    /** Flowing freely: green, for a source that tells it apart from normal traffic (Google's doesn't: normal stays blue). */
    FREE("free"),
    SLOW("slow"),
    JAM("jam"),
}

/** A stretch of the route with its traffic (latitude, longitude pairs). */
class TrafficPiece(val points: DoubleArray, val level: TrafficLevel)

/**
 * The traffic along [route] still ahead of [alongM]: its stretches in metres ([NavRoute.trafficSegments]), the
 * normal ones left out (the route keeps its own blue there), cut where the car is; a route without them has only its
 * slow or jammed lines ([NavRoute.traffic]), drawn whole.
 */
internal fun trafficPieces(route: NavRoute, alongM: Double = 0.0): List<TrafficPiece> {
    if (route.trafficSegments.isEmpty()) {
        return route.traffic.map { TrafficPiece(it.points, if (it.jam) TrafficLevel.JAM else TrafficLevel.SLOW) }
    }
    return route.trafficSegments.mapNotNull { segment ->
        val level = when (segment.speed) {
            TrafficSpeed.NORMAL -> return@mapNotNull null
            TrafficSpeed.SLOW -> TrafficLevel.SLOW
            TrafficSpeed.JAM -> TrafficLevel.JAM
        }
        val from = maxOf(segment.fromM, alongM)
        if (segment.toM <= from) return@mapNotNull null
        TrafficPiece(route.slice(from, segment.toM), level)
    }
}

/** The traffic stretches as lines, each with its "level" for the layer's colors. */
internal fun trafficGeoJson(pieces: List<TrafficPiece>): String =
    featureCollection(pieces.filter { it.points.size >= 4 }.map { lineGeoJson(it.points, """{"level":"${it.level.key}"}""") })

internal fun featureCollection(features: List<String>) = """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""

/** A line through [points] (latitude, longitude pairs) as GeoJSON, which wants longitude first. */
internal fun lineGeoJson(points: DoubleArray, properties: String = "{}"): String = buildString(points.size * 12 + 96) {
    append("""{"type":"Feature","properties":""").append(properties).append(""","geometry":{"type":"LineString","coordinates":[""")
    for (i in 0 until points.size / 2) {
        if (i > 0) append(',')
        append('[').append(points[2 * i + 1]).append(',').append(points[2 * i]).append(']')
    }
    append("]}}")
}

internal const val EMPTY_FEATURES = """{"type":"FeatureCollection","features":[]}"""

/** One point as a GeoJSON collection, longitude first. */
internal fun pointGeoJson(lat: Double, lon: Double): String =
    featureCollection(listOf("""{"type":"Feature","geometry":{"type":"Point","coordinates":[$lon,$lat]}}"""))

/**
 * The destination marker dropping in, [t] ms after it appears: its height above the spot (px), a fall that speeds
 * up, then one small hop; 0 from [MARKER_DROP_MS] on.
 */
internal fun markerDrop(t: Long): Float {
    if (t >= MARKER_DROP_MS) return 0f
    val f = t.coerceAtLeast(0) / MARKER_DROP_MS.toFloat()
    if (f < 0.7f) {
        val k = f / 0.7f
        return MARKER_DROP_PX * (1 - k * k)
    }
    val k = (f - 0.7f) / 0.3f
    return MARKER_HOP_PX * 4 * k * (1 - k)
}

/** The ring on the ground under the marker, [t] ms in: its radius (px) and opacity, grown and faded once a period. */
internal fun markerPulse(t: Long): Pair<Float, Float> {
    val f = (t.coerceAtLeast(0) % MARKER_PULSE_MS) / MARKER_PULSE_MS.toFloat()
    return MARKER_RING_PX * (0.2f + 0.8f * f) to MARKER_RING_OPACITY * (1 - f)
}

/**
 * Where an other route's label goes ([alt], latitude and longitude pairs): its point farthest from the route taken
 * ([main]), where it clearly goes its own way, not on the road both share. Every [step]th point of either line.
 */
// ponytail: sampled O(n·m), a few hundred thousand steps for long routes, once per offer; a grid if it ever shows
internal fun divergencePoint(alt: DoubleArray, main: DoubleArray, step: Int = 8): Pair<Double, Double>? {
    if (alt.size < 2) return null
    val k = cos(Math.toRadians(alt[0]))
    var best = -1.0
    var at = 0
    for (i in 0 until alt.size / 2 step step) {
        var near = Double.MAX_VALUE
        for (j in 0 until main.size / 2 step step) {
            val dy = alt[2 * i] - main[2 * j]
            val dx = (alt[2 * i + 1] - main[2 * j + 1]) * k
            near = minOf(near, dx * dx + dy * dy)
        }
        if (near > best) {
            best = near
            at = i
        }
    }
    return alt[2 * at] to alt[2 * at + 1]
}

internal const val MARKER_DROP_MS = 650L
internal const val MARKER_PULSE_MS = 1_600L
/** About 20 steps a second: a smooth ring, paint properties only (no symbol placed again). */
internal const val MARKER_FRAME_MS = 50L
private const val MARKER_DROP_PX = 60f
private const val MARKER_HOP_PX = 8f
private const val MARKER_RING_PX = 30f
private const val MARKER_RING_OPACITY = 0.5f

/**
 * The flow along the route: arrowheads (">") that move forward, as map apps draw a route (the driver asked; dashes
 * before). Each is a small open "V" of line, its tip on the route every [spacingM] from [phaseM] on, between [fromM]
 * and [toM] along it, pointing the way the route goes there, [halfWidthM] to either side and as far back. Placed by
 * the distance from the route's start, not from the car, so they move on evenly as [phaseM] grows whatever the car
 * does. A GeoJSON MultiLineString, longitude first.
 */
internal fun flowChevrons(route: NavRoute, fromM: Double, toM: Double, spacingM: Double, phaseM: Double, halfWidthM: Double): String {
    val cumulative = route.cumulative
    val out = StringBuilder("""{"type":"Feature","properties":{},"geometry":{"type":"MultiLineString","coordinates":[""")
    if (spacingM > 0 && route.points.size >= 4) {
        var d = Math.ceil((fromM - phaseM) / spacingM) * spacingM + phaseM
        var i = 0
        var first = true
        while (d <= minOf(toM, cumulative.last())) {
            while (i < cumulative.size - 2 && cumulative[i + 1] < d) i++
            val length = cumulative[i + 1] - cumulative[i]
            if (length > 0 && d >= cumulative[i]) {
                val t = (d - cumulative[i]) / length
                val lat = route.lat(i) + (route.lat(i + 1) - route.lat(i)) * t
                val lon = route.lon(i) + (route.lon(i + 1) - route.lon(i)) * t
                // Metres north and east per degree here, and the way the route goes as a unit vector in metres
                val perLat = 111_320.0
                val perLon = 111_320.0 * cos(Math.toRadians(lat))
                val north = (route.lat(i + 1) - route.lat(i)) * perLat / length
                val east = (route.lon(i + 1) - route.lon(i)) * perLon / length
                // An arm's end: back by the half width, out to one side by it (the side vector is the way turned 90°)
                fun arm(side: Int) {
                    val n = (-north - side * east) * halfWidthM
                    val e = (-east + side * north) * halfWidthM
                    out.append('[').append(lon + e / perLon).append(',').append(lat + n / perLat).append(']')
                }
                if (!first) out.append(',')
                first = false
                out.append('[')
                arm(1)
                out.append(",[").append(lon).append(',').append(lat).append("],")
                arm(-1)
                out.append(']')
            }
            d += spacingM
        }
    }
    return out.append("]}}").toString()
}

/** About 12 steps a second: the flow reads as a gentle movement, and costs a frame only that often. */
internal const val FLOW_FRAME_MS = 83L

/**
 * The camera's padding (left, top, right, bottom, pixels) that looks ahead: the car moved back from the middle,
 * away from where it goes, by [share] of the map's size. Heading up the road is always ahead (the top); north up, the
 * way the car goes ([bearing], degrees from north) in steps of 45°, so a winding road doesn't swing the map.
 */
internal fun lookAheadPadding(widthPx: Int, heightPx: Int, share: Double, headingUp: Boolean, bearing: Float?): DoubleArray {
    if (headingUp) return doubleArrayOf(0.0, heightPx * share, 0.0, 0.0)
    val b = bearing ?: return doubleArrayOf(0.0, 0.0, 0.0, 0.0)
    val sector = Math.toRadians((b / 45f).roundToInt() * 45.0)
    val north = cos(sector)
    val east = sin(sector)
    fun part(v: Double) = if (v > 1e-6) v else 0.0
    return doubleArrayOf(
        widthPx * share * part(-east),
        heightPx * share * part(north),
        widthPx * share * part(east),
        heightPx * share * part(-north),
    )
}

/** The bearing's 45° sector, what [lookAheadPadding] changes with north up. */
internal fun bearingSector(bearing: Float?): Int? = bearing?.let { ((it / 45f).roundToInt() % 8 + 8) % 8 }

/**
 * The cameras to draw: of [cameras] (those near the car), with a [route] only those within [nearM] of it from
 * [alongM] on (behind the car they no longer matter), [aheadM] at most; without one, all of them.
 */
internal fun camerasToShow(cameras: List<SpeedCamera>, route: NavRoute?, alongM: Double, aheadM: Double = 5_000.0, nearM: Double = 60.0): List<SpeedCamera> {
    if (route == null || cameras.isEmpty()) return cameras
    val piece = route.slice((alongM - nearM).coerceAtLeast(0.0), alongM + aheadM)
    if (piece.size < 4) return emptyList()
    // By segment, not by point: on a straight road the points are far apart and a camera sits between two
    return cameras.filter { c -> (0 until piece.size / 2 - 1).any { i -> nearSegment(c, piece, i, nearM) } }
}

/** Within [nearM] of the segment from point [i] to the next of [piece], on a flat local projection. */
private fun nearSegment(c: SpeedCamera, piece: DoubleArray, i: Int, nearM: Double): Boolean {
    val lat0 = piece[2 * i]
    val lon0 = piece[2 * i + 1]
    val k = cos(Math.toRadians(lat0))
    val bx = (piece[2 * i + 3] - lon0) * k
    val by = piece[2 * i + 2] - lat0
    val px = (c.longitude - lon0) * k
    val py = c.latitude - lat0
    val len = bx * bx + by * by
    val t = if (len <= 0) 0.0 else ((px * bx + py * by) / len).coerceIn(0.0, 1.0)
    val lat = lat0 + by * t
    val lon = lon0 + bx * t / k
    return distanceM(c.latitude, c.longitude, lat, lon) <= nearM
}

/**
 * A U-turn's arrow as a clear "U" (latitude, longitude pairs): up the road to the turn, a half circle to the side the
 * route turns to, and back the other way. Wider than the road really is (at least [U_MIN_RADIUS_M] each side of the
 * middle): drawn along the road, both halves lay one over the other. [before]: the route up to the turn, [after]:
 * from it (side and width from where it goes). Null without enough of either.
 */
internal fun uTurnArrow(before: DoubleArray, after: DoubleArray): DoubleArray? {
    if (before.size < 4 || after.size < 4) return null
    val oLat = before[before.size - 2]
    val oLon = before[before.size - 1]
    val mLat = 111_320.0
    val mLon = 111_320.0 * kotlin.math.cos(Math.toRadians(oLat))
    // Metres east and north of the turn
    fun east(lon: Double) = (lon - oLon) * mLon
    fun north(lat: Double) = (lat - oLat) * mLat
    val fx = -east(before[1])
    val fy = -north(before[0])
    val len = kotlin.math.hypot(fx, fy).takeIf { it > 1.0 } ?: return null
    val ux = fx / len
    val uy = fy / len
    // Left of the way in; the side the route goes to, and how far across
    val lx = -uy
    val ly = ux
    val ax = east(after[after.size - 1])
    val ay = north(after[after.size - 2])
    val across = ax * lx + ay * ly
    val side = if (across >= 0) 1.0 else -1.0
    val r = (kotlin.math.abs(across) / 2).coerceIn(U_MIN_RADIUS_M, U_MAX_RADIUS_M)
    val out = ArrayList<Double>()
    fun add(along: Double, lateral: Double) {
        val x = along * ux + lateral * side * lx
        val y = along * uy + lateral * side * ly
        out += oLat + y / mLat
        out += oLon + x / mLon
    }
    add(-U_ARM_M, 0.0)
    for (i in 0..U_STEPS) {
        val t = Math.PI * i / U_STEPS
        add(r * kotlin.math.sin(t), r * (1 - kotlin.math.cos(t)))
    }
    add(-U_ARM_M * 0.6, 2 * r)
    return out.toDoubleArray()
}

private const val U_MIN_RADIUS_M = 9.0
private const val U_MAX_RADIUS_M = 20.0
private const val U_ARM_M = 30.0
private const val U_STEPS = 12

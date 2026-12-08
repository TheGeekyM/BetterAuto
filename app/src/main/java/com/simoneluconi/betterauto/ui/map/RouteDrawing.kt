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

/**
 * The flow along the route: light dashes that move forward, one step of this cycle every [FLOW_FRAME_MS] (the line's
 * dash pattern, a cheap paint property; the same few patterns over and over, each made once by MapLibre). Lengths in
 * line widths: a dash of 3 every 7, moved half a width a step.
 */
internal val FlowDashes: List<Array<Float>> = listOf(
    // The dash split across the end of one period and the start of the next, moving on half a width a step
    arrayOf(0f, 4f, 3f), arrayOf(0.5f, 4f, 2.5f), arrayOf(1f, 4f, 2f), arrayOf(1.5f, 4f, 1.5f),
    arrayOf(2f, 4f, 1f), arrayOf(2.5f, 4f, 0.5f), arrayOf(3f, 4f, 0f),
    // Then whole, the gap moving from in front of it to behind it
    arrayOf(0f, 0.5f, 3f, 3.5f), arrayOf(0f, 1f, 3f, 3f), arrayOf(0f, 1.5f, 3f, 2.5f), arrayOf(0f, 2f, 3f, 2f),
    arrayOf(0f, 2.5f, 3f, 1.5f), arrayOf(0f, 3f, 3f, 1f), arrayOf(0f, 3.5f, 3f, 0.5f),
)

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

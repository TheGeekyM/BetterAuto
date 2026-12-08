package com.simoneluconi.betterauto.map

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.tan

/** A box on the map in degrees, south-west corner to north-east corner. */
data class GeoBox(val south: Double, val west: Double, val north: Double, val east: Double)

/**
 * The areas the phone app keeps for the map with no network ([OfflineMap]), with what a download of one costs.
 * OpenFreeMap lets an app download areas for offline use only up to [OfflineTiles.MAX_TILES] tiles or
 * [OfflineTiles.MAX_BYTES] each (https://openfreemap.org/tos/, October 2026): the whole country fits to zoom 10, the
 * Cairo and Giza box to the tiles' last zoom (14, the map draws them on to 16 and beyond).
 *
 * [tileBytes]: a tile's average size at each zoom (0..14), sampled from OpenFreeMap in November 2026 (desert is
 * nearly empty, central Cairo up to 160 KB a tile): only for the estimate shown before downloading.
 */
enum class OfflineArea(val box: GeoBox, val zoomChoices: List<Int>, val defaultMaxZoom: Int, private val tileBytes: IntArray) {
    EGYPT(
        GeoBox(22.0, 24.7, 31.7, 36.9), listOf(6, 7, 8, 9, 10), 10,
        intArrayOf(60_000, 60_000, 60_000, 60_000, 60_000, 60_000, 60_000, 60_000, 23_000, 9_500, 6_700, 5_500, 5_000, 4_500, 4_000),
    ),
    CAIRO_GIZA(
        GeoBox(29.85, 31.0, 30.25, 31.6), listOf(16), 16,
        intArrayOf(80_000, 80_000, 80_000, 80_000, 80_000, 80_000, 80_000, 80_000, 80_000, 80_000, 80_000, 80_000, 54_000, 22_000, 23_000),
    ),
    ;

    /** How many tiles a download to [maxZoom] takes (zoom 0 up). */
    fun tiles(maxZoom: Int): Long = OfflineTiles.count(box, 0, maxZoom)

    /** About how many bytes a download to [maxZoom] takes. */
    fun estimatedBytes(maxZoom: Int): Long {
        var bytes = 0L
        for (z in 0..min(maxZoom, OfflineTiles.SOURCE_MAX_ZOOM)) bytes += OfflineTiles.count(box, z, z) * tileBytes[z]
        return bytes + OfflineTiles.GLYPH_BYTES
    }

    /** Within what OpenFreeMap allows for one download. */
    fun allowed(maxZoom: Int): Boolean = OfflineTiles.allowed(tiles(maxZoom), estimatedBytes(maxZoom))

    companion object {
        fun of(name: String?): OfflineArea? = entries.firstOrNull { it.name == name }
    }
}

/** The tile pyramid of OpenFreeMap's vector tiles (Web Mercator, 512 px tiles, zoom 0 to 14) and its download limits. */
object OfflineTiles {
    /** The tiles stop at 14: deeper zooms draw the zoom 14 tiles larger, so a download needs nothing beyond. */
    const val SOURCE_MAX_ZOOM = 14

    /** OpenFreeMap's limits for one offline download. */
    const val MAX_TILES = 3_000L
    const val MAX_BYTES = 50L * 1024 * 1024
    const val MAX_PARALLEL = 4

    /** The two fonts' letters (the download takes every range of both; most are empty). */
    const val GLYPH_BYTES = 2L * 1024 * 1024

    fun tileX(longitude: Double, zoom: Int): Int {
        val n = 1 shl zoom
        return floor((longitude + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    }

    fun tileY(latitude: Double, zoom: Int): Int {
        val n = 1 shl zoom
        val lat = Math.toRadians(latitude.coerceIn(-85.05112878, 85.05112878))
        return floor((1.0 - asinh(tan(lat)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
    }

    /** The tiles covering [box] from [minZoom] to [maxZoom] (both included; past [SOURCE_MAX_ZOOM] there are none). */
    fun count(box: GeoBox, minZoom: Int, maxZoom: Int): Long {
        var total = 0L
        for (z in minZoom..min(maxZoom, SOURCE_MAX_ZOOM)) {
            val columns = tileX(box.east, z) - tileX(box.west, z) + 1
            // North is the smaller row
            val rows = tileY(box.south, z) - tileY(box.north, z) + 1
            total += columns.toLong() * rows
        }
        return total
    }

    fun allowed(tiles: Long, bytes: Long): Boolean = tiles <= MAX_TILES && bytes <= MAX_BYTES
}

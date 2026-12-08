package com.simoneluconi.betterauto.map.hazards

import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.cameras.CameraGeometry
import com.simoneluconi.betterauto.map.cameras.SpeedCamera
import com.simoneluconi.betterauto.map.nav.NavRoute
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Whether a hazard is ahead of the car on its way (pure), with the speed cameras' geometry ([CameraGeometry]): within
 * 30 m of the route ahead when there is one, else of the road the car is on followed ahead ([com.simoneluconi.betterauto.map.roads.RoadInfo.follow]),
 * else, no road known, of the line it heads along; a hazard counts only for the way it was reported in (±60°).
 */
object HazardGeometry {
    /**
     * The nearest of [hazards] ahead, and how far along the way, within [warnM]: on [route] from [alongM] when there
     * is one, else on [road] (latitude, longitude pairs from the car on) when known, else by [bearing]. Null with none,
     * or a car with no heading and no route.
     */
    fun ahead(
        hazards: List<RoadHazard>,
        latitude: Double,
        longitude: Double,
        bearing: Float?,
        route: NavRoute?,
        alongM: Double,
        road: DoubleArray?,
        warnM: Double,
    ): Pair<RoadHazard, Double>? {
        if (hazards.isEmpty()) return null
        val byId = hazards.associateBy { it.id }
        // A camera that watches the way it was reported in: the same test, the same 30 m
        val points = hazards.map { SpeedCamera(it.id, it.latitude, it.longitude, null, it.headingDeg) }
        val found = when {
            route != null -> CameraGeometry.onRoute(route, alongM, latitude, longitude, points)
            bearing == null -> null
            // On a known road only along it: the street beside it has its own bumps
            road != null -> CameraGeometry.onLine(road, points)
            else -> CameraGeometry.byHeading(latitude, longitude, bearing, points)
        } ?: return null
        val (point, metres) = found
        if (metres > warnM) return null
        return byId[point.id]?.let { it to metres }
    }

    /**
     * [hazards] on [route] (within [OFF_M] of its line, reported the way it goes), with how far along it each is, by
     * that distance: for the route strip. The box around the route looked at first.
     */
    fun alongRoute(route: NavRoute, hazards: List<RoadHazard>): List<Pair<RoadHazard, Double>> {
        if (route.size < 2 || hazards.isEmpty()) return emptyList()
        var south = 90.0
        var north = -90.0
        var west = 180.0
        var east = -180.0
        for (i in 0 until route.size) {
            south = minOf(south, route.lat(i))
            north = maxOf(north, route.lat(i))
            west = minOf(west, route.lon(i))
            east = maxOf(east, route.lon(i))
        }
        val margin = 0.001
        val c = route.cumulative
        val out = ArrayList<Pair<RoadHazard, Double>>()
        for (h in hazards) {
            if (h.latitude !in south - margin..north + margin || h.longitude !in west - margin..east + margin) continue
            val cosLat = cos(Math.toRadians(h.latitude))
            var best = Double.MAX_VALUE
            var bestAlong = 0.0
            for (i in 0 until route.size - 1) {
                val ax = Math.toRadians(route.lon(i) - h.longitude) * cosLat * R
                val ay = Math.toRadians(route.lat(i) - h.latitude) * R
                val dx = Math.toRadians(route.lon(i + 1) - route.lon(i)) * cosLat * R
                val dy = Math.toRadians(route.lat(i + 1) - route.lat(i)) * R
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                val d = sqrt(px * px + py * py)
                if (d >= best) continue
                if (!HazardRules.sameWay(h.headingDeg, bearingDeg(route.lat(i), route.lon(i), route.lat(i + 1), route.lon(i + 1)))) continue
                best = d
                bestAlong = c[i] + t * (c[i + 1] - c[i])
            }
            if (best <= OFF_M) out += h to bestAlong
        }
        return out.sortedBy { it.second }
    }

    const val OFF_M = CameraGeometry.OFF_M
    private const val R = 6_371_000.0
}

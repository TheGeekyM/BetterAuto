package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.map.distanceM
import org.json.JSONArray
import org.json.JSONObject

/** How the traffic flows on a stretch, as Google reads it (`speedReadingIntervals`). */
enum class TrafficSpeed { NORMAL, SLOW, JAM }

/** A stretch of the route from [fromM] to [toM] metres along it ([NavRoute.cumulative]) and its traffic. */
data class TrafficSegment(val fromM: Double, val toM: Double, val speed: TrafficSpeed)

/**
 * Google's live traffic on a route, for the map: the route's `travelAdvisory.speedReadingIntervals` (or, without
 * them, each leg's) turned into stretches of our route in metres. Google counts an interval by the points of the
 * line it indexes (the route's whole line, or the leg's), which are not our points (the steps' lines joined): an
 * interval's ends go to metres along that line, scaled to our route's length.
 */
object RouteTraffic {
    /** The stretches of [route] (Google's JSON) on a route of [lengthM] whose legs end at [legEndsM]; empty without. */
    fun segments(route: JSONObject, lengthM: Double, legEndsM: DoubleArray): List<TrafficSegment> {
        route.optJSONObject("travelAdvisory")?.optJSONArray("speedReadingIntervals")?.let { intervals ->
            val line = route.optJSONObject("polyline")?.optString("encodedPolyline").orEmpty()
            return of(intervals, line, 0.0, lengthM)
        }
        // Per leg, each over its own line
        val legs = route.optJSONArray("legs") ?: return emptyList()
        val out = ArrayList<TrafficSegment>()
        for (l in 0 until legs.length()) {
            val leg = legs.getJSONObject(l)
            val intervals = leg.optJSONObject("travelAdvisory")?.optJSONArray("speedReadingIntervals") ?: continue
            if (l >= legEndsM.size) break
            val start = if (l == 0) 0.0 else legEndsM[l - 1]
            val end = legEndsM[l]
            out += of(intervals, leg.optJSONObject("polyline")?.optString("encodedPolyline").orEmpty(), start, end)
        }
        return out
    }

    /** [intervals] on the encoded [line], placed between [startM] and [endM] of our route. */
    private fun of(intervals: JSONArray, line: String, startM: Double, endM: Double): List<TrafficSegment> {
        val points = NavRoute.decodePolyline(line, 1e5)
        val count = points.size / 2
        if (count < 2 || endM <= startM) return emptyList()
        val along = DoubleArray(count)
        for (i in 1 until count) along[i] = along[i - 1] + distanceM(points[2 * i - 2], points[2 * i - 1], points[2 * i], points[2 * i + 1])
        val total = along.last()
        if (total <= 0) return emptyList()
        val scale = (endM - startM) / total
        return (0 until intervals.length()).mapNotNull { i ->
            val interval = intervals.getJSONObject(i)
            val speed = when (interval.optString("speed")) {
                "NORMAL" -> TrafficSpeed.NORMAL
                "SLOW" -> TrafficSpeed.SLOW
                "TRAFFIC_JAM" -> TrafficSpeed.JAM
                else -> return@mapNotNull null
            }
            // Proto3 JSON leaves out a zero: an interval from the start has no start index
            val from = interval.optInt("startPolylinePointIndex", 0).coerceIn(0, count - 1)
            val to = interval.optInt("endPolylinePointIndex", 0).coerceIn(0, count - 1)
            if (to <= from) null else TrafficSegment(startM + along[from] * scale, startM + along[to] * scale, speed)
        }
    }

    /**
     * The route's traffic as GeoJSON for a MapLibre line source: one LineString per stretch from [fromM] on (the part
     * still ahead, say), with a `speed` property "NORMAL", "SLOW" or "JAM". Coordinates are longitude, latitude.
     */
    fun geoJson(route: NavRoute, fromM: Double = 0.0): String {
        val features = JSONArray()
        for (segment in route.trafficSegments) {
            if (segment.toM <= fromM) continue
            val line = route.slice(maxOf(segment.fromM, fromM), segment.toM)
            if (line.size < 4) continue
            val coordinates = JSONArray()
            for (i in 0 until line.size / 2) coordinates.put(JSONArray().put(line[2 * i + 1]).put(line[2 * i]))
            features.put(
                JSONObject().put("type", "Feature")
                    .put("properties", JSONObject().put("speed", segment.speed.name))
                    .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coordinates)),
            )
        }
        return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
    }

    /** The traffic at [alongM] metres along [route]; null where Google said nothing. */
    fun at(route: NavRoute, alongM: Double): TrafficSpeed? =
        route.trafficSegments.firstOrNull { alongM >= it.fromM && alongM < it.toM }?.speed
}

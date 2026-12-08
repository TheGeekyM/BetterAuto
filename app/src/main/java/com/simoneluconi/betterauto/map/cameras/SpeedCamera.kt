package com.simoneluconi.betterauto.map.cameras

import com.simoneluconi.betterauto.map.GeoBox
import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.turnDeg
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A fixed speed camera from OpenStreetMap: where it is, the limit it enforces when the map says ([maxspeedKmh]), and
 * the way of the traffic it watches when the map says ([directionDeg], degrees from north; few have it).
 */
data class SpeedCamera(val id: Long, val latitude: Double, val longitude: Double, val maxspeedKmh: Int?, val directionDeg: Float?)

/** A camera ahead of the car: which, how far along the way, and the limit to say (the camera's, else the road's). */
data class CameraAhead(val camera: SpeedCamera, val distanceM: Double, val limitKmh: Int?)

/**
 * OpenStreetMap's speed cameras through the Overpass API (https://wiki.openstreetmap.org/wiki/Overpass_API): the
 * query, and its answer read. Nodes tagged `highway=speed_camera`, and the `type=enforcement` relations for speed
 * (`enforcement=maxspeed` or `average_speed`), whose `device` member is the camera, with the relation's limit and the
 * way from its `from` member to the device as the camera's direction.
 */
object Overpass {
    /** One query for every box (Egypt and any offline-map area beyond it), relations with their member nodes. */
    fun query(boxes: List<GeoBox>, timeoutS: Int): String {
        val parts = StringBuilder()
        for (b in boxes) {
            val bbox = "(${b.south},${b.west},${b.north},${b.east})"
            parts.append("node[\"highway\"=\"speed_camera\"]$bbox;")
            parts.append("relation[\"type\"=\"enforcement\"][\"enforcement\"~\"^(maxspeed|average_speed)$\"]$bbox;")
        }
        return "[out:json][timeout:$timeoutS];($parts);out body;>;out skel qt;"
    }

    /** Overpass's answer, or null when it is not one (an error page, a query that ran out of time). */
    fun parse(json: String): List<SpeedCamera>? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        // A query cut short still answers, with what it had and a remark
        if (root.optString("remark").contains("error", ignoreCase = true)) return null
        val elements = root.optJSONArray("elements") ?: return null
        val nodes = HashMap<Long, JSONObject>()
        val relations = ArrayList<JSONObject>()
        for (i in 0 until elements.length()) {
            val e = elements.getJSONObject(i)
            when (e.optString("type")) {
                "node" -> {
                    // A node may come twice: tagged in the first output, bare as a relation member in the second
                    val id = e.getLong("id")
                    if (nodes[id]?.has("tags") != true) nodes[id] = e
                }
                "relation" -> relations += e
            }
        }
        val cameras = LinkedHashMap<Long, SpeedCamera>()
        for ((id, node) in nodes) {
            val tags = node.optJSONObject("tags") ?: continue
            if (tags.optString("highway") != "speed_camera") continue
            cameras[id] = SpeedCamera(id, node.getDouble("lat"), node.getDouble("lon"), maxspeedOf(tags.optString("maxspeed")), directionOf(tags.optString("direction")))
        }
        for (relation in relations) {
            val tags = relation.optJSONObject("tags") ?: JSONObject()
            val members = relation.optJSONArray("members") ?: JSONArray()
            var device: JSONObject? = null
            var from: JSONObject? = null
            for (m in 0 until members.length()) {
                val member = members.getJSONObject(m)
                if (member.optString("type") != "node") continue
                val node = nodes[member.optLong("ref")] ?: continue
                when (member.optString("role")) {
                    "device" -> if (device == null) device = node
                    "from" -> if (from == null) from = node
                }
            }
            val d = device ?: continue
            val id = d.getLong("id")
            val lat = d.getDouble("lat")
            val lon = d.getDouble("lon")
            val towards = from?.let { bearingDeg(it.getDouble("lat"), it.getDouble("lon"), lat, lon) }
            val known = cameras[id]
            cameras[id] = SpeedCamera(
                id, lat, lon,
                known?.maxspeedKmh ?: maxspeedOf(tags.optString("maxspeed")),
                known?.directionDeg ?: towards,
            )
        }
        return cameras.values.toList()
    }

    /** "80", "80 km/h", "50 mph" in km/h; null for anything else ("EG:urban", "signals", empty). */
    internal fun maxspeedOf(text: String): Int? {
        val m = Regex("^\\s*(\\d{1,3})\\s*(km/h|kmh|kph|mph)?\\s*$").find(text) ?: return null
        val value = m.groupValues[1].toInt()
        if (value <= 0) return null
        return if (m.groupValues[2] == "mph") (value * 1.609344).roundToInt() else value
    }

    /** "270", "W", "NNE" in degrees from north; null for "forward", "backward" (which need the road), ranges, empty. */
    internal fun directionOf(text: String): Float? {
        val t = text.trim().uppercase()
        t.toFloatOrNull()?.let { return ((it % 360) + 360) % 360 }
        val i = Compass.indexOf(t)
        return if (i < 0) null else i * 22.5f
    }

    private val Compass = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

    /** The cameras as GeoJSON points for a MapLibre source: coordinates longitude, latitude; `maxspeed` when known. */
    fun geoJson(cameras: List<SpeedCamera>): String {
        val features = JSONArray()
        for (c in cameras) {
            val properties = JSONObject().put("id", c.id)
            c.maxspeedKmh?.let { properties.put("maxspeed", it) }
            c.directionDeg?.let { properties.put("direction", it.toDouble()) }
            features.put(
                JSONObject().put("type", "Feature").put("properties", properties)
                    .put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(c.longitude).put(c.latitude))),
            )
        }
        return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
    }
}

/**
 * Whether a camera is ahead of the car on its way (pure): within [OFF_M] of the line ahead in the next [AHEAD_M], the
 * line being the route's ([onRoute]), else the road's the car is on, followed ahead ([onLine]), else the one the car
 * is heading along ([byHeading]). A camera that states its direction counts only for traffic going within
 * [DIRECTION_DEG] of it (most don't: then both ways).
 */
object CameraGeometry {
    const val AHEAD_M = 500.0
    const val OFF_M = 30.0
    private const val DIRECTION_DEG = 60.0
    private const val HEADING_SLACK_DEG = 5.0
    private val SLACK = kotlin.math.tan(Math.toRadians(HEADING_SLACK_DEG))

    /** The nearest camera ahead along [route] from [alongM] metres along it (the car at [latitude], [longitude]). */
    fun onRoute(route: NavRoute, alongM: Double, latitude: Double, longitude: Double, cameras: List<SpeedCamera>): Pair<SpeedCamera, Double>? {
        val c = route.cumulative
        if (route.size < 2) return null
        var best: Pair<SpeedCamera, Double>? = null
        for (camera in cameras) {
            // Out of reach as the crow flies: not along the route either
            if (distanceM(latitude, longitude, camera.latitude, camera.longitude) > AHEAD_M + OFF_M) continue
            val cosLat = cos(Math.toRadians(camera.latitude))
            var nearest = Double.MAX_VALUE
            var nearestAhead = 0.0
            for (i in 0 until route.size - 1) {
                if (c[i + 1] < alongM) continue
                if (c[i] > alongM + AHEAD_M) break
                val ax = Math.toRadians(route.lon(i) - camera.longitude) * cosLat * R
                val ay = Math.toRadians(route.lat(i) - camera.latitude) * R
                val dx = Math.toRadians(route.lon(i + 1) - route.lon(i)) * cosLat * R
                val dy = Math.toRadians(route.lat(i + 1) - route.lat(i)) * R
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                val d = sqrt(px * px + py * py)
                if (d >= nearest) continue
                val ahead = c[i] + t * (c[i + 1] - c[i]) - alongM
                if (ahead <= 0 || ahead > AHEAD_M) continue
                if (!watchesWay(camera, bearingDeg(route.lat(i), route.lon(i), route.lat(i + 1), route.lon(i + 1)))) continue
                nearest = d
                nearestAhead = ahead
            }
            if (nearest <= OFF_M && (best == null || nearestAhead < best.second)) best = camera to nearestAhead
        }
        return best
    }

    /**
     * The nearest camera along [line] (latitude, longitude pairs from the car on: the road it is on, followed ahead),
     * the car at its first point.
     */
    fun onLine(line: DoubleArray, cameras: List<SpeedCamera>): Pair<SpeedCamera, Double>? {
        if (line.size < 4) return null
        val road = NavRoute(line, emptyList(), 0.0, 0.0)
        return onRoute(road, 0.0, line[0], line[1], cameras)
    }

    /**
     * The nearest camera ahead of a car at [latitude], [longitude] heading [bearing], no road known: within [OFF_M]
     * of the line it heads along, widening with the distance by [HEADING_SLACK_DEG] (the GPS course a few degrees
     * off, a gentle bend).
     */
    fun byHeading(latitude: Double, longitude: Double, bearing: Float, cameras: List<SpeedCamera>): Pair<SpeedCamera, Double>? {
        var best: Pair<SpeedCamera, Double>? = null
        for (camera in cameras) {
            val d = distanceM(latitude, longitude, camera.latitude, camera.longitude)
            if (d > AHEAD_M + OFF_M || d < 1.0) continue
            val off = Math.toRadians(turnDeg(bearing, bearingDeg(latitude, longitude, camera.latitude, camera.longitude)))
            val ahead = d * cos(off)
            val aside = abs(d * sin(off))
            if (ahead <= 0 || ahead > AHEAD_M || aside > maxOf(OFF_M, ahead * SLACK)) continue
            if (!watchesWay(camera, bearing)) continue
            if (best == null || ahead < best.second) best = camera to ahead
        }
        return best
    }

    private fun watchesWay(camera: SpeedCamera, travelDeg: Float): Boolean =
        camera.directionDeg?.let { abs(turnDeg(it, travelDeg)) <= DIRECTION_DEG } ?: true

    private const val R = 6_371_000.0
}

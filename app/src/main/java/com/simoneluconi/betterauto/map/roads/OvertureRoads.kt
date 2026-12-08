package com.simoneluconi.betterauto.map.roads

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

/**
 * Roads from Overture Maps' transportation tiles (https://docs.overturemaps.org/examples/overture-tiles/):
 * the "segment" layer, every attribute kept by Overture's own tiling, structured ones as JSON text. Overture's
 * transportation data comes from OpenStreetMap (ODbL). Only roads a car drives on are kept.
 */
object OvertureRoads {
    const val ZOOM = 14

    /** The roads in one tile ([z]/[x]/[y]) as decoded from [tile]. */
    fun parse(tile: ByteArray, z: Int, x: Int, y: Int): List<RoadSegment> {
        val layer = VectorTile.layer(tile, "segment") ?: return emptyList()
        // Where the roads meet: the connector layer's points, by id (one object per junction, shared by its roads)
        val junctions = HashMap<String, Junction>()
        VectorTile.layer(tile, "connector")?.let { c ->
            for (f in c.features) {
                val id = f.attributes["id"] as? String ?: continue
                val p = f.point ?: continue
                junctions[id] = Junction(id, tileLat(z, y + p[1].toDouble() / c.extent), tileLon(z, x + p[0].toDouble() / c.extent))
            }
        }
        val out = ArrayList<RoadSegment>()
        for (f in layer.features) {
            val a = f.attributes
            if (a["subtype"] != "road") continue
            val roadClass = a["class"] as? String ?: continue
            if (roadClass !in DRIVABLE) continue
            val id = a["id"] as? String ?: continue
            val name = (a["@name"] as? String)?.takeIf { it.isNotBlank() }
            val refs = (a["routes"] as? String)?.let(::routeRefs).orEmpty()
            val limits = (a["speed_limits"] as? String)?.let(::limitRules).orEmpty()
            val names = (a["names"] as? String)?.let(::nameRules).orEmpty()
            val connectors = (a["connectors"] as? String)?.let(::connectors).orEmpty()
            val levels = (a["level_rules"] as? String)?.let(::levelRules).orEmpty()
            val flags = (a["road_flags"] as? String)?.let(::flagRules).orEmpty()
            val subclass = (a["subclass"] as? String)?.takeIf { it.isNotBlank() }
            val oneWay = (a["access_restrictions"] as? String)?.let(::oneWay)
            for (line in f.lines) {
                // Cut at the tile's edge (the tile keeps a margin beyond it): not the whole road
                val partial = f.lines.size > 1 || line.indices.step(2).any { i ->
                    line[i] <= 0 || line[i] >= layer.extent || line[i + 1] <= 0 || line[i + 1] >= layer.extent
                }
                val points = DoubleArray(line.size)
                for (i in line.indices step 2) {
                    points[i] = tileLat(z, y + line[i + 1].toDouble() / layer.extent)
                    points[i + 1] = tileLon(z, x + line[i].toDouble() / layer.extent)
                }
                // A junction the tile has no point for: placed along the road, where that can be known
                val joins = connectors.mapNotNull { (cid, at) ->
                    junctions[cid] ?: if (partial) null else alongLine(points, at)?.let { (la, lo) -> Junction(cid, la, lo) }
                }
                out += RoadSegment(id, name, refs, roadClass, points, limits, partial, names, joins, levels, flags, subclass, oneWay)
            }
        }
        return out
    }

    /**
     * The numbers of `[{"ref":"A1","network":"IT:A-road"},{"ref":"E 35","network":"e-road"}]`: the country's own
     * first, then a European route, two at most (what fits on the road's pill), each once.
     */
    internal fun routeRefs(json: String): List<RouteRef> = runCatching {
        val routes = JSONArray(json)
        val all = (0 until routes.length()).mapNotNull { i ->
            val r = routes.optJSONObject(i) ?: return@mapNotNull null
            val ref = r.optString("ref").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            RouteRef(ref, r.optString("network").takeIf { it.isNotBlank() })
        }.distinctBy { it.ref }
        all.sortedBy { if (it.network.equals("e-road", ignoreCase = true)) 1 else 0 }.take(MAX_REFS)
    }.getOrDefault(emptyList())

    /**
     * `[{"max_speed":{"value":50,"unit":"km/h"},"between":[0.0,0.68],"when":{"heading":"forward"}}]`. A rule for some
     * vehicles, times or conditions only ("when" with anything but the heading) is left out: it may not be this car's.
     */
    internal fun limitRules(json: String): List<LimitRule> = runCatching {
        val rules = JSONArray(json)
        (0 until rules.length()).mapNotNull { i ->
            val r = rules.optJSONObject(i) ?: return@mapNotNull null
            val max = r.optJSONObject("max_speed") ?: return@mapNotNull null
            val value = max.optInt("value", -1).takeIf { it > 0 } ?: return@mapNotNull null
            val mph = max.optString("unit") == "mph"
            val (from, to) = between(r)
            val whenRule = r.optJSONObject("when")
            var direction: TravelDirection? = null
            if (whenRule != null) {
                if (whenRule.keys().asSequence().any { it != "heading" }) return@mapNotNull null
                direction = when (whenRule.optString("heading")) {
                    "forward" -> TravelDirection.FORWARD
                    "backward" -> TravelDirection.BACKWARD
                    else -> null
                }
            }
            LimitRule(SpeedLimit(value, mph), from, to, direction)
        }
    }.getOrDefault(emptyList())

    /** The common names along parts of the road: `{"rules":[{"variant":"common","value":"...","between":[0,0.85]}]}`. */
    internal fun nameRules(json: String): List<NameRule> = runCatching {
        val rules = JSONObject(json).optJSONArray("rules") ?: return@runCatching emptyList()
        (0 until rules.length()).mapNotNull { i ->
            val r = rules.optJSONObject(i) ?: return@mapNotNull null
            if (r.optString("variant") != "common" || !r.has("between") || r.has("language")) return@mapNotNull null
            val (from, to) = between(r)
            NameRule(r.optString("value").takeIf { it.isNotBlank() } ?: return@mapNotNull null, from, to)
        }
    }.getOrDefault(emptyList())

    /** `[{"connector_id":"…","at":0.0},…]`: the junctions along the road and where (fraction of its length). */
    internal fun connectors(json: String): List<Pair<String, Double>> = runCatching {
        val list = JSONArray(json)
        (0 until list.length()).mapNotNull { i ->
            val c = list.optJSONObject(i) ?: return@mapNotNull null
            val id = c.optString("connector_id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            id to c.optDouble("at", 0.0)
        }
    }.getOrDefault(emptyList())

    /** `[{"value":1,"between":[0.0,0.59]}]`: how high parts of the road run. */
    internal fun levelRules(json: String): List<LevelRule> = runCatching {
        val list = JSONArray(json)
        (0 until list.length()).mapNotNull { i ->
            val r = list.optJSONObject(i) ?: return@mapNotNull null
            if (!r.has("value")) return@mapNotNull null
            val (from, to) = between(r)
            LevelRule(r.optInt("value"), from, to)
        }
    }.getOrDefault(emptyList())

    /** `[{"values":["is_bridge","is_link"],"between":[0.0,0.59]}]`. */
    internal fun flagRules(json: String): List<FlagRule> = runCatching {
        val list = JSONArray(json)
        (0 until list.length()).mapNotNull { i ->
            val r = list.optJSONObject(i) ?: return@mapNotNull null
            val values = r.optJSONArray("values") ?: return@mapNotNull null
            val set = (0 until values.length()).mapNotNull { values.optString(it).takeIf { v -> v.isNotBlank() } }.toSet()
            if (set.isEmpty()) return@mapNotNull null
            val (from, to) = between(r)
            FlagRule(set, from, to)
        }
    }.getOrDefault(emptyList())

    /**
     * The one way a road may be driven, from its access rules: denied all along one heading (for every vehicle, at
     * every time) is a one-way road the other way. Anything less certain: null.
     */
    internal fun oneWay(json: String): TravelDirection? = runCatching {
        val list = JSONArray(json)
        var denied: String? = null
        for (i in 0 until list.length()) {
            val r = list.optJSONObject(i) ?: continue
            if (r.optString("access_type") != "denied" || r.has("between")) continue
            val w = r.optJSONObject("when") ?: continue
            if (w.keys().asSequence().any { it != "heading" }) continue
            denied = w.optString("heading")
        }
        when (denied) {
            "backward" -> TravelDirection.FORWARD
            "forward" -> TravelDirection.BACKWARD
            else -> null
        }
    }.getOrNull()

    /** The point at [fraction] of a line's length (latitude, longitude pairs). */
    private fun alongLine(points: DoubleArray, fraction: Double): Pair<Double, Double>? {
        val n = points.size / 2
        if (n < 2) return null
        var total = 0.0
        for (i in 0 until n - 1) total += RoadSegment.metresBetween(points[2 * i], points[2 * i + 1], points[2 * i + 2], points[2 * i + 3])
        var left = fraction.coerceIn(0.0, 1.0) * total
        for (i in 0 until n - 1) {
            val len = RoadSegment.metresBetween(points[2 * i], points[2 * i + 1], points[2 * i + 2], points[2 * i + 3])
            if (len > 0 && left <= len) {
                val t = left / len
                return (points[2 * i] + (points[2 * i + 2] - points[2 * i]) * t) to (points[2 * i + 1] + (points[2 * i + 3] - points[2 * i + 1]) * t)
            }
            left -= len
        }
        return points[2 * n - 2] to points[2 * n - 1]
    }

    private fun between(r: JSONObject): Pair<Double, Double> {
        val b = r.optJSONArray("between") ?: return 0.0 to 1.0
        return b.optDouble(0, 0.0) to b.optDouble(1, 1.0)
    }

    /** The z/x/y tile holding a point. */
    fun tileOf(latitude: Double, longitude: Double, z: Int = ZOOM): Pair<Int, Int> {
        val n = 1 shl z
        val x = ((longitude + 180) / 360 * n).toInt().coerceIn(0, n - 1)
        val latR = Math.toRadians(latitude)
        val y = ((1 - kotlin.math.ln(kotlin.math.tan(latR) + 1 / kotlin.math.cos(latR)) / PI) / 2 * n).toInt().coerceIn(0, n - 1)
        return x to y
    }

    /** Longitude of a (fractional) tile column. */
    fun tileLon(z: Int, x: Double): Double = x / (1 shl z) * 360 - 180

    /** Latitude of a (fractional) tile row. */
    fun tileLat(z: Int, y: Double): Double = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / (1 shl z)))))

    private const val MAX_REFS = 2

    /** Roads a car drives on; paths, steps, footways and the like are not. */
    private val DRIVABLE = setOf(
        "motorway", "trunk", "primary", "secondary", "tertiary", "residential", "living_street", "unclassified", "service", "unknown",
    )
}

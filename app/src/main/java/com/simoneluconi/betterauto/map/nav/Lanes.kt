package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.turnDeg
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Where a lane's arrow points, as painted on the road (OpenStreetMap's turn:lanes). */
enum class LaneDirection { U_TURN, SHARP_LEFT, LEFT, SLIGHT_LEFT, STRAIGHT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, NONE }

/**
 * One lane at a junction: its arrows, whether it leads the route's way ([valid]) and whether it is the one to be in
 * ([active], the best of the valid ones: usually those that need no change of lane after).
 */
data class Lane(val directions: List<LaneDirection>, val valid: Boolean, val active: Boolean)

/** Which lanes to keep to, for the voice: the [count] leftmost, rightmost or middle ones. */
data class LaneHint(val side: Side, val count: Int) {
    enum class Side { LEFT, RIGHT, MIDDLE }

    /** The recording's key, should one be recorded ("lanes_left_2"); until then the phone's voice says the line. */
    val clip: String get() = "lanes_${side.name.lowercase()}_$count"
}

/**
 * Lane guidance. Google's Routes API (REST, v2 computeRoutes) has no lanes at all: its steps carry a maneuver and a
 * sentence only (the lanes are in Google's Navigation SDK, not in this API). Valhalla's own answer has none either;
 * its OSRM-shaped answer (`"format": "osrm"`) has, at every intersection, the lanes with their arrows, which lead the
 * route's way and which to be in. So the lanes come from a second request to the same Valhalla server, made after the
 * route is taken ([Navigation]); its turns are matched to our maneuvers by place and by the way out (Google and
 * Valhalla may part ways: a turn of Valhalla's that is not ours gives no lanes). Only the intersection where a step's
 * maneuver happens counts: the others along a step are junctions driven through.
 */
object Lanes {
    /** The lanes at one turn of Valhalla's: where it is and the way out of it. */
    class AtTurn(val latitude: Double, val longitude: Double, val bearingAfter: Double, val lanes: List<Lane>)

    /** Every turn with lanes in Valhalla's OSRM-shaped `/route` answer, all legs. */
    fun parseOsrm(json: String): List<AtTurn> {
        val routes = JSONObject(json).optJSONArray("routes") ?: return emptyList()
        if (routes.length() == 0) return emptyList()
        val legs = routes.getJSONObject(0).optJSONArray("legs") ?: return emptyList()
        val out = ArrayList<AtTurn>()
        for (l in 0 until legs.length()) {
            val steps = legs.getJSONObject(l).optJSONArray("steps") ?: continue
            for (s in 0 until steps.length()) {
                val step = steps.getJSONObject(s)
                val maneuver = step.optJSONObject("maneuver") ?: continue
                val location = maneuver.optJSONArray("location") ?: continue
                val lanes = step.optJSONArray("intersections")?.optJSONObject(0)?.optJSONArray("lanes") ?: continue
                val parsed = lanesOf(lanes)
                if (parsed.isEmpty()) continue
                out += AtTurn(location.getDouble(1), location.getDouble(0), maneuver.optDouble("bearing_after", Double.NaN), parsed)
            }
        }
        return out
    }

    private fun lanesOf(array: JSONArray): List<Lane> = (0 until array.length()).map { i ->
        val lane = array.getJSONObject(i)
        val indications = lane.optJSONArray("indications") ?: JSONArray()
        Lane(
            directions = (0 until indications.length()).map { directionOf(indications.optString(it)) }.ifEmpty { listOf(LaneDirection.NONE) },
            valid = lane.optBoolean("valid"),
            active = lane.optBoolean("active"),
        )
    }

    internal fun directionOf(indication: String): LaneDirection = when (indication) {
        "uturn" -> LaneDirection.U_TURN
        "sharp left" -> LaneDirection.SHARP_LEFT
        "left" -> LaneDirection.LEFT
        "slight left" -> LaneDirection.SLIGHT_LEFT
        "straight" -> LaneDirection.STRAIGHT
        "slight right" -> LaneDirection.SLIGHT_RIGHT
        "right" -> LaneDirection.RIGHT
        "sharp right" -> LaneDirection.SHARP_RIGHT
        else -> LaneDirection.NONE
    }

    /**
     * [route] with the lanes of [turns] on its maneuvers: a turn within [MATCH_M] of where the maneuver happens, its
     * way out within [MATCH_DEG] of the route's. The arrivals get none.
     */
    fun attach(route: NavRoute, turns: List<AtTurn>): NavRoute {
        if (turns.isEmpty()) return route
        var changed = false
        val maneuvers = route.maneuvers.map { m ->
            if (m.kind == ManeuverKind.ARRIVE || m.beginIndex !in 0 until route.size) return@map m
            val lat = route.lat(m.beginIndex)
            val lon = route.lon(m.beginIndex)
            val out = bearingOut(route, m.beginIndex)
            val turn = turns
                .filter { distanceM(lat, lon, it.latitude, it.longitude) < MATCH_M }
                .filter { out == null || it.bearingAfter.isNaN() || abs(turnDeg(out, it.bearingAfter.toFloat())) < MATCH_DEG }
                .minByOrNull { distanceM(lat, lon, it.latitude, it.longitude) }
                ?: return@map m
            changed = true
            m.copy(lanes = turn.lanes)
        }
        return if (changed) route.withManeuvers(maneuvers) else route
    }

    /**
     * [fresh] with the lanes [old] had at the same turns (the same kind, within [MATCH_M]): the traffic check's new
     * route on the same roads keeps them without asking again.
     */
    fun carryOver(fresh: NavRoute, old: NavRoute): NavRoute {
        val known = old.maneuvers.filter { it.lanes != null && it.beginIndex in 0 until old.size }
        if (known.isEmpty()) return fresh
        var changed = false
        val maneuvers = fresh.maneuvers.map { m ->
            if (m.lanes != null || m.beginIndex !in 0 until fresh.size) return@map m
            val lat = fresh.lat(m.beginIndex)
            val lon = fresh.lon(m.beginIndex)
            val same = known.firstOrNull { it.kind == m.kind && distanceM(lat, lon, old.lat(it.beginIndex), old.lon(it.beginIndex)) < MATCH_M }
                ?: return@map m
            changed = true
            m.copy(lanes = same.lanes)
        }
        return if (changed) fresh.withManeuvers(maneuvers) else fresh
    }

    /** The route's way out of the point [index]: toward its first point [OUT_M] or more on; null at the end. */
    private fun bearingOut(route: NavRoute, index: Int): Float? {
        val c = route.cumulative
        var j = index + 1
        while (j < route.size - 1 && c[j] - c[index] < OUT_M) j++
        if (j >= route.size || c[j] - c[index] <= 0) return null
        return bearingDeg(route.lat(index), route.lon(index), route.lat(j), route.lon(j))
    }

    /**
     * Which lanes to keep to, when only some lead the way: the valid ones, at the left, at the right, or in the
     * middle. Null when every lane does, or none (no help in saying it).
     */
    fun hint(lanes: List<Lane>?): LaneHint? {
        if (lanes.isNullOrEmpty()) return null
        val valid = lanes.indices.filter { lanes[it].valid }
        if (valid.isEmpty() || valid.size == lanes.size) return null
        val side = when {
            valid.first() == 0 && valid.last() == valid.size - 1 -> LaneHint.Side.LEFT
            valid.last() == lanes.size - 1 && valid.first() == lanes.size - valid.size -> LaneHint.Side.RIGHT
            else -> LaneHint.Side.MIDDLE
        }
        return LaneHint(side, valid.size)
    }

    /** A turn of Valhalla's this close to our maneuver is the same junction. */
    private const val MATCH_M = 25.0

    /** And its way out this close to ours: the same turn there. */
    private const val MATCH_DEG = 35.0

    /** The way out measured over this much of the route: a few metres are only the junction's corner. */
    private const val OUT_M = 20.0
}

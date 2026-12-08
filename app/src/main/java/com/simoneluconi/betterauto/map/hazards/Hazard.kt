package com.simoneluconi.betterauto.map.hazards

import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.turnDeg
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** What the driver felt on the road. */
enum class HazardKind(val key: String) {
    BUMP("bump"),
    POTHOLE("pothole"),
    OTHER("other");

    companion object {
        fun of(key: String?): HazardKind? = entries.firstOrNull { it.key == key }
    }
}

/**
 * A bump or a pothole the driver reported: where, which way the car was going ([headingDeg], degrees from north; null
 * when it was not known: then it counts both ways), the road matched then ([roadId], Overture's id) when there was
 * one, when it was last reported ([at], epoch ms) and how many times ([count]: reports within [HazardRules.MERGE_M]
 * the same way are one). Personal driving data: on the phone only, never logged with its place, never sent.
 */
data class RoadHazard(
    val id: Long,
    val latitude: Double,
    val longitude: Double,
    val kind: HazardKind,
    val headingDeg: Float?,
    val roadId: String?,
    val at: Long,
    val count: Int = 1,
)

/** A position of the car, kept a short while for reports said after the bump was passed. */
data class TrackPoint(val at: Long, val latitude: Double, val longitude: Double, val bearing: Float?, val roadId: String?)

/**
 * The last [keepMs] of the car's positions ([TrackPoint.at] in [android.os.SystemClock.elapsedRealtime] time), so a
 * bump said a few seconds after it was felt goes where it was, not where the car is by then. Pure.
 */
class TrackBuffer(private val keepMs: Long = KEEP_MS) {
    private val points = ArrayDeque<TrackPoint>()

    val newest: TrackPoint? get() = points.lastOrNull()

    fun add(p: TrackPoint) {
        // The same fix again, or one out of order: the track only goes forward
        val last = points.lastOrNull()
        if (last != null && p.at <= last.at) return
        points.addLast(p)
        while (points.size > 1 && p.at - points.first().at > keepMs) points.removeFirst()
    }

    fun clear() = points.clear()

    /**
     * Where the car was at [t]: between the two positions around it, in proportion; the oldest kept before them all,
     * the newest after. Null with none.
     */
    fun at(t: Long): TrackPoint? {
        if (points.isEmpty()) return null
        if (t <= points.first().at) return points.first()
        if (t >= points.last().at) return points.last()
        for (i in 1 until points.size) {
            val b = points[i]
            if (b.at < t) continue
            val a = points[i - 1]
            val f = (t - a.at).toDouble() / (b.at - a.at)
            val near = if (f < 0.5) a else b
            return TrackPoint(
                t,
                a.latitude + (b.latitude - a.latitude) * f,
                a.longitude + (b.longitude - a.longitude) * f,
                near.bearing ?: a.bearing ?: b.bearing,
                near.roadId ?: a.roadId ?: b.roadId,
            )
        }
        return points.last()
    }

    companion object {
        const val KEEP_MS = 30_000L
    }
}

/** The rules of the reports (pure): where a report goes, when it is one already known, when it is gone. */
object HazardRules {
    /** A report this close to a known hazard, going the same way, is that hazard again. */
    const val MERGE_M = 25.0

    /** Within this of each other two headings are the same way (as [com.simoneluconi.betterauto.map.cameras.CameraGeometry]'s cameras). */
    const val SAME_WAY_DEG = 60.0

    /** Said by voice: the bump was felt before the voice turn began (a key pressed, "hi batata" said). */
    const val VOICE_BACK_MS = 2_000L

    /** Tapped on the map: just a moment late. */
    const val TAP_BACK_MS = 1_500L

    /** "مفيش" / "it's fixed" counts for the hazard just warned about when said within this after the warning. */
    const val GONE_WINDOW_MS = 10_000L

    /** At most this many kept: the oldest go first. */
    const val MAX_KEPT = 2_000

    /** The warning comes about this long before the car gets there. */
    const val WARN_AHEAD_S = 6.0
    const val WARN_MIN_M = 100.0
    const val WARN_MAX_M = 300.0

    /** How far ahead a hazard is warned about at [speedMs]: about [WARN_AHEAD_S] seconds, 100 to 300 m. */
    fun warnDistance(speedMs: Float?): Double = ((speedMs ?: 0f) * WARN_AHEAD_S).coerceIn(WARN_MIN_M, WARN_MAX_M)

    /** The same way of travel, or one of them unknown. */
    fun sameWay(a: Float?, b: Float?): Boolean = a == null || b == null || abs(turnDeg(a, b)) <= SAME_WAY_DEG

    /**
     * [hazards] with [report] added: the nearest known one within [MERGE_M] going the same way takes it (its place the
     * average of all its reports, its kind the latest, one more report), else it is a new one. Any kind merges with any:
     * a bump said a pothole the second time is still one place in the road. The second value: merged.
     */
    fun add(hazards: List<RoadHazard>, report: RoadHazard): Pair<List<RoadHazard>, Boolean> {
        val same = hazards
            .filter { sameWay(it.headingDeg, report.headingDeg) }
            .map { it to distanceM(it.latitude, it.longitude, report.latitude, report.longitude) }
            .filter { it.second <= MERGE_M }
            .minByOrNull { it.second }?.first
        if (same == null) {
            val all = hazards + report
            return (if (all.size > MAX_KEPT) all.sortedBy { it.at }.drop(all.size - MAX_KEPT) else all) to false
        }
        val n = same.count.toDouble()
        val merged = same.copy(
            latitude = (same.latitude * n + report.latitude) / (n + 1),
            longitude = (same.longitude * n + report.longitude) / (n + 1),
            kind = report.kind,
            headingDeg = same.headingDeg ?: report.headingDeg,
            roadId = report.roadId ?: same.roadId,
            at = maxOf(same.at, report.at),
            count = same.count + 1,
        )
        return hazards.map { if (it.id == same.id) merged else it } to true
    }

    /** [hazards] without the one [id]. */
    fun remove(hazards: List<RoadHazard>, id: Long): List<RoadHazard> = hazards.filterNot { it.id == id }

    /**
     * "مفيش" said in a voice turn begun at [turnAt] removes the hazard warned about at [warnedAt] (both
     * elapsedRealtime): within [GONE_WINDOW_MS] after it, or begun while it was still being said.
     */
    fun goneInTime(warnedAt: Long?, turnAt: Long): Boolean =
        warnedAt != null && turnAt - warnedAt in -GONE_SLACK_MS..GONE_WINDOW_MS

    private const val GONE_SLACK_MS = 4_000L
}

/** The hazards file's JSON, and the map's GeoJSON (pure). */
object HazardJson {
    fun encode(hazards: List<RoadHazard>): String {
        val list = JSONArray()
        for (h in hazards) {
            val o = JSONObject()
                .put("id", h.id)
                .put("lat", h.latitude)
                .put("lon", h.longitude)
                .put("kind", h.kind.key)
                .put("at", h.at)
                .put("count", h.count)
            h.headingDeg?.let { o.put("heading", it.toDouble()) }
            h.roadId?.let { o.put("road", it) }
            list.put(o)
        }
        return JSONObject().put("version", 1).put("hazards", list).toString()
    }

    /** The file read back; what can't be read is left out, a file that is no such list gives none. */
    fun decode(json: String): List<RoadHazard> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val list = root.optJSONArray("hazards") ?: return emptyList()
        val out = ArrayList<RoadHazard>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val kind = HazardKind.of(o.optString("kind")) ?: continue
            if (!o.has("lat") || !o.has("lon") || !o.has("id")) continue
            out += RoadHazard(
                o.getLong("id"), o.getDouble("lat"), o.getDouble("lon"), kind,
                if (o.has("heading")) o.getDouble("heading").toFloat() else null,
                o.optString("road").takeIf { it.isNotEmpty() },
                o.optLong("at"), o.optInt("count", 1).coerceAtLeast(1),
            )
        }
        return out
    }

    /** As points for a MapLibre source: property `icon`, the picture of its kind ([iconOf]). */
    fun geoJson(hazards: List<RoadHazard>, iconOf: (HazardKind) -> String): String {
        val features = JSONArray()
        for (h in hazards) {
            features.put(
                JSONObject().put("type", "Feature").put("properties", JSONObject().put("icon", iconOf(h.kind)))
                    .put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(h.longitude).put(h.latitude))),
            )
        }
        return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
    }
}

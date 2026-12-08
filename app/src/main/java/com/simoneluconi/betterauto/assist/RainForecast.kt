package com.simoneluconi.betterauto.assist

import com.simoneluconi.betterauto.map.nav.NavRoute
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * Rain along the route (pure): a few points of the route with the time the car will be there, Open-Meteo's hourly
 * forecast for them (https://open-meteo.com, free, no key) asked in one request, and the first point where rain is
 * likely then: [MIN_PROBABILITY] % or [MIN_MM] mm in that hour.
 */
internal object RainForecast {
    const val MIN_PROBABILITY = 60
    const val MIN_MM = 1.0

    /** A place on the route and when the car gets there (epoch ms). */
    data class Point(val latitude: Double, val longitude: Double, val atMs: Long)

    /** Rain expected at [point] (index in the points asked), in the hour starting at [hour] (local time there). */
    data class Rain(val point: Int, val hour: Int)

    /**
     * Where to ask: the car now, the middle of what is left and the destination, with the times along the route;
     * the middle left out on a short way (one forecast covers it). [aheadM]: how far along the route the car is;
     * [remainingS]: the guidance's own time left (with the driver's pace), the route's times scaled to it.
     */
    fun points(route: NavRoute, aheadM: Double, remainingS: Double, nowMs: Long): List<Point> {
        val c = route.cumulative
        val total = c.last()
        val here = aheadM.coerceIn(0.0, total)
        val left = route.durationS - route.secondsTo(here)
        val scale = if (left > 0) remainingS / left else 1.0
        fun at(m: Double): Point {
            val (lat, lon) = pointAt(route, m)
            return Point(lat, lon, nowMs + ((route.secondsTo(m) - route.secondsTo(here)) * scale * 1000).toLong())
        }
        val out = ArrayList<Point>(3)
        out += at(here)
        if (total - here >= MIN_MIDDLE_M) out += at(here + (total - here) / 2)
        out += at(total)
        return out
    }

    /** The request for [points], in their order. */
    fun url(points: List<Point>): String {
        fun join(values: List<Double>) = values.joinToString(",") { String.format(Locale.US, "%.4f", it) }
        return "https://api.open-meteo.com/v1/forecast?latitude=${join(points.map { it.latitude })}" +
            "&longitude=${join(points.map { it.longitude })}" +
            "&hourly=precipitation_probability,precipitation&timezone=auto&forecast_days=2"
    }

    /** The first of [points] with rain likely when the car is there; null with none (or an answer not understood). */
    fun rainOnRoute(json: String, points: List<Point>): Rain? {
        val trimmed = json.trimStart()
        // One place: an object; several: an array of them, in the order asked
        val answers = if (trimmed.startsWith("[")) JSONArray(trimmed).let { a -> List(a.length()) { a.getJSONObject(it) } } else listOf(JSONObject(trimmed))
        points.forEachIndexed { i, point ->
            val answer = answers.getOrNull(i) ?: return@forEachIndexed
            rainHour(answer, point.atMs)?.let { return Rain(i, it) }
        }
        return null
    }

    /**
     * The local hour of the car's time at that place, if rain is likely about then. Open-Meteo's hourly values are for
     * the hour before their time: the hour the car is in (17:40: the 18:00 value) and the one just before it count.
     */
    private fun rainHour(answer: JSONObject, atMs: Long): Int? {
        val offset = answer.optInt("utc_offset_seconds", 0)
        val hourly = answer.optJSONObject("hourly") ?: return null
        val times = hourly.optJSONArray("time") ?: return null
        val local = LocalDateTime.ofEpochSecond(Math.floorDiv(atMs, 1000L) + offset, 0, ZoneOffset.UTC).withMinute(0).withSecond(0)
        val probabilities = hourly.optJSONArray("precipitation_probability")
        val mms = hourly.optJSONArray("precipitation")
        for (slot in listOf(local.plusHours(1), local)) {
            val name = String.format(Locale.US, "%04d-%02d-%02dT%02d:00", slot.year, slot.monthValue, slot.dayOfMonth, slot.hour)
            val i = (0 until times.length()).firstOrNull { times.optString(it) == name } ?: continue
            val probability = probabilities?.let { if (it.isNull(i)) null else it.optDouble(i) }
            val mm = mms?.let { if (it.isNull(i)) null else it.optDouble(i) }
            if ((probability != null && probability >= MIN_PROBABILITY) || (mm != null && mm >= MIN_MM)) return local.hour
        }
        return null
    }

    /** The point [alongM] metres along [route]. */
    private fun pointAt(route: NavRoute, alongM: Double): Pair<Double, Double> {
        val c = route.cumulative
        if (route.size < 2) return route.lat(0) to route.lon(0)
        val m = alongM.coerceIn(0.0, c.last())
        val i = c.indexOfLast { it <= m }.coerceIn(0, route.size - 2)
        val length = c[i + 1] - c[i]
        val t = if (length <= 0) 0.0 else ((m - c[i]) / length).coerceIn(0.0, 1.0)
        return (route.lat(i) + (route.lat(i + 1) - route.lat(i)) * t) to (route.lon(i) + (route.lon(i + 1) - route.lon(i)) * t)
    }

    /** Shorter than this is left: start and destination are enough. */
    private const val MIN_MIDDLE_M = 20_000.0
}

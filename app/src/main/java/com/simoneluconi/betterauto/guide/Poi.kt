package com.simoneluconi.betterauto.guide

import com.simoneluconi.betterauto.map.GeoBox
import com.simoneluconi.betterauto.map.distanceM
import org.json.JSONObject
import java.util.Locale
import kotlin.math.cos

/**
 * A landmark the tour guide may tell about: its name (and its names by language, `name:ar`, `name:en`), where it is
 * ([points]: every part of it OpenStreetMap has, e.g. the segments of a long bridge, as latitude, longitude pairs), what
 * it is ([kind]), its Wikipedia / Wikidata links, and how notable it looks ([score], [GuideOverpass.notability]).
 */
data class Poi(
    val key: String,
    val name: String,
    val names: Map<String, String>,
    val points: DoubleArray,
    val kind: String,
    val wikidata: String?,
    /** Wikipedia articles by language ("ar" to "قلعة صلاح الدين"), from `wikipedia` and `wikipedia:xx`. */
    val wikipedia: Map<String, String>,
    val score: Int,
) {
    val latitude: Double get() = points[0]
    val longitude: Double get() = points[1]

    /** The name to say in [language], else the one on the map. */
    fun nameIn(language: String): String = names[language] ?: name

    /** The other names it goes by (for Claude: a name written in another script is still the same place). */
    fun otherNames(language: String): List<String> = (names.values + name).distinct().filter { it != nameIn(language) }

    override fun equals(other: Any?) = other is Poi && other.key == key
    override fun hashCode() = key.hashCode()
}

/**
 * OpenStreetMap's landmarks along the way through the Overpass API (pure): the query for a corridor (a line of points
 * and a radius, asked as a few boxes and kept to the corridor here), its answer read with each way's or relation's centre (`out center`), the
 * notable ones kept ([notability]) and the same place met in several parts merged ([dedupe]).
 */
object GuideOverpass {
    /**
     * One query for the places in [boxes] (the corridor cut in pieces, [boxes]): bounding boxes, which Overpass answers
     * from its index at once (an `around` a long line took minutes), the corridor itself kept on the phone ([near]).
     * Each clause asks for a kind of landmark; the ones that are often minor need a Wikidata or Wikipedia link (the
     * mark of a place someone wrote about) already in the query, so a city's thousand small things stay out.
     */
    fun query(boxes: List<GeoBox>, timeoutS: Int): String {
        val parts = StringBuilder()
        for (b in boxes) {
            val bbox = "(${coordinate(b.south)},${coordinate(b.west)},${coordinate(b.north)},${coordinate(b.east)})"
            for (c in Clauses) parts.append(c).append(bbox).append(';')
        }
        return "[out:json][timeout:$timeoutS];($parts);out tags center qt;"
    }

    private val Clauses = listOf(
        "nwr[\"tourism\"~\"^(attraction|museum|viewpoint|gallery)$\"][\"name\"]",
        "nwr[\"historic\"][\"name\"][\"wikidata\"]",
        "nwr[\"historic\"][\"name\"][\"wikipedia\"]",
        "nwr[\"heritage\"][\"name\"]",
        "nwr[\"amenity\"~\"^(place_of_worship|library|university|theatre)$\"][\"name\"][\"wikidata\"]",
        "nwr[\"man_made\"~\"^(bridge|tower|lighthouse)$\"][\"name\"][\"wikidata\"]",
        "way[\"bridge\"][\"name\"][\"wikidata\"]",
        "nwr[\"leisure\"~\"^(park|garden)$\"][\"name\"][\"wikidata\"]",
        "nwr[\"natural\"~\"^(water|peak|bay|cape|spring)$\"][\"name\"][\"wikidata\"]",
        "nwr[\"boundary\"=\"protected_area\"][\"name\"][\"wikidata\"]",
    )

    /**
     * The corridor within [radiusM] of [line] (latitude, longitude pairs; one pair is a circle) as boxes of about
     * [pieceM] of line each, widened by the radius: small boxes, so a diagonal route doesn't ask for a whole city.
     */
    fun boxes(line: DoubleArray, radiusM: Double, pieceM: Double = 5_000.0): List<GeoBox> {
        if (line.size < 2) return emptyList()
        val out = ArrayList<GeoBox>()
        var s = line[0]; var w = line[1]; var n = line[0]; var e = line[1]
        var length = 0.0
        var i = 2
        while (i + 1 < line.size) {
            length += distanceM(line[i - 2], line[i - 1], line[i], line[i + 1])
            s = minOf(s, line[i]); n = maxOf(n, line[i]); w = minOf(w, line[i + 1]); e = maxOf(e, line[i + 1])
            if (length >= pieceM) {
                out += widen(GeoBox(s, w, n, e), radiusM)
                s = line[i]; n = line[i]; w = line[i + 1]; e = line[i + 1]
                length = 0.0
            }
            i += 2
        }
        if (out.isEmpty() || length > 0) out += widen(GeoBox(s, w, n, e), radiusM)
        return out
    }

    private fun widen(b: GeoBox, m: Double): GeoBox {
        val dLat = m / 111_320.0
        val dLon = m / (111_320.0 * cos(Math.toRadians((b.south + b.north) / 2)))
        return GeoBox(b.south - dLat, b.west - dLon, b.north + dLat, b.east + dLon)
    }

    /** Whether some part of [poi] lies within [radiusM] of [line] (a point of it, or a stretch between two). */
    fun near(poi: Poi, line: DoubleArray, radiusM: Double): Boolean {
        var p = 0
        while (p + 1 < poi.points.size) {
            val lat = poi.points[p]
            val lon = poi.points[p + 1]
            p += 2
            if (line.size == 2) {
                if (distanceM(lat, lon, line[0], line[1]) <= radiusM) return true
                continue
            }
            val cosLat = cos(Math.toRadians(lat))
            var i = 0
            while (i + 3 < line.size) {
                val ax = Math.toRadians(line[i + 1] - lon) * cosLat * R
                val ay = Math.toRadians(line[i] - lat) * R
                val dx = Math.toRadians(line[i + 3] - line[i + 1]) * cosLat * R
                val dy = Math.toRadians(line[i + 2] - line[i]) * R
                val len2 = dx * dx + dy * dy
                val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
                val px = ax + t * dx
                val py = ay + t * dy
                if (px * px + py * py <= radiusM * radiusM) return true
                i += 2
            }
        }
        return false
    }

    private const val R = 6_371_000.0

    private fun coordinate(v: Double) = String.format(Locale.ROOT, "%.5f", v)

    /** Overpass's answer as landmarks (notable ones only, merged), or null when it is not one (an error, a timeout). */
    fun parse(json: String): List<Poi>? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        // A query cut short still answers, with what it had and a remark
        if (root.optString("remark").let { it.contains("error", true) || it.contains("timed out", true) }) return null
        val elements = root.optJSONArray("elements") ?: return null
        val found = ArrayList<Poi>()
        for (i in 0 until elements.length()) {
            val e = elements.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags") ?: continue
            val map = HashMap<String, String>()
            tags.keys().forEach { k -> map[k] = tags.optString(k) }
            val score = notability(map) ?: continue
            val center = e.optJSONObject("center")
            val lat = center?.optDouble("lat") ?: e.optDouble("lat")
            val lon = center?.optDouble("lon") ?: e.optDouble("lon")
            if (lat.isNaN() || lon.isNaN()) continue
            found += poi("${e.optString("type").take(1)}${e.optLong("id")}", map, lat, lon, score)
        }
        return dedupe(found)
    }

    internal fun poi(id: String, tags: Map<String, String>, lat: Double, lon: Double, score: Int): Poi {
        val names = HashMap<String, String>()
        for (lang in listOf("ar", "en", "it")) tags["name:$lang"]?.takeIf { it.isNotBlank() }?.let { names[lang] = it.trim() }
        val wikidata = tags["wikidata"]?.trim()?.takeIf { Regex("^Q\\d+$").matches(it) }
        return Poi(wikidata ?: id, tags.getValue("name").trim(), names, doubleArrayOf(lat, lon), kindOf(tags), wikidata, wikipedia(tags), score)
    }

    /** `wikipedia=ar:Title` and `wikipedia:en=Title` as language to title. */
    internal fun wikipedia(tags: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        tags["wikipedia"]?.let { v ->
            val m = Regex("^([a-z]{2,3}):(.+)$").find(v.trim())
            if (m != null) out[m.groupValues[1]] = m.groupValues[2].trim()
        }
        for ((k, v) in tags) {
            val m = Regex("^wikipedia:([a-z]{2,3})$").find(k) ?: continue
            if (v.isNotBlank()) out.putIfAbsent(m.groupValues[1], v.trim().substringAfter("${m.groupValues[1]}:"))
        }
        return out
    }

    /** What it is, in a word for Claude: the most telling tag's value. */
    internal fun kindOf(tags: Map<String, String>): String =
        listOf("historic", "tourism", "man_made", "amenity", "leisure", "natural", "boundary").firstNotNullOfOrNull { k ->
            tags[k]?.takeIf { it.isNotBlank() && it != "yes" }?.let { v -> if (k == "amenity" && v == "place_of_worship") tags["religion"]?.let { "place of worship ($it)" } ?: v else v }
        } ?: if (tags.containsKey("bridge")) "bridge" else "landmark"

    /**
     * How notable a place looks, or null to leave it out. A Wikipedia article or a Wikidata item counts most (someone
     * wrote about it); a museum or an attraction, a major historic kind (a castle, an archaeological site, a palace), a
     * heritage listing add to it. Without either link only a museum or attraction that is also historic or listed is
     * kept; never roads (but bridges), places (towns, districts), shops, stations or minor memorials.
     */
    fun notability(tags: Map<String, String>): Int? {
        if (tags["name"].isNullOrBlank()) return null
        val bridge = tags.containsKey("bridge") || tags["man_made"] == "bridge"
        if (tags.containsKey("highway") && !bridge) return null
        if (Excluded.any { tags.containsKey(it) }) return null
        val wikipedia = tags.keys.any { it == "wikipedia" || it.startsWith("wikipedia:") }
        val wikidata = tags["wikidata"]?.matches(Regex("^Q\\d+$")) == true
        val wiki = wikipedia || wikidata
        val historic = tags["historic"]
        val tourism = tags["tourism"]
        if (!wiki && historic in MinorHistoric) return null
        var score = 0
        if (wikipedia) score += 4
        if (wikidata) score += 3
        score += when (tourism) {
            "attraction", "museum" -> 2
            "viewpoint", "gallery" -> 1
            else -> 0
        }
        score += when {
            historic == null -> 0
            historic in MajorHistoric -> 2
            else -> 1
        }
        if (tags.containsKey("heritage")) score += 1
        // Named in both Arabic and English: known well beyond its street
        if (tags.containsKey("name:ar") && tags.containsKey("name:en")) score += 1
        if (!wiki && !(tourism in setOf("attraction", "museum") && (historic != null || tags.containsKey("heritage")))) return null
        return score.takeIf { it >= MIN_SCORE }
    }

    /**
     * One landmark per place: by Wikidata item first (a bridge comes as dozens of way segments, all kept as its
     * [Poi.points]), then by the same name within [SAME_M]; the best score and links of the parts kept. Best first.
     */
    fun dedupe(list: List<Poi>): List<Poi> {
        val byKey = LinkedHashMap<String, Poi>()
        for (p in list) byKey[p.key] = byKey[p.key]?.let { merge(it, p) } ?: p
        val out = ArrayList<Poi>()
        for (p in byKey.values) {
            val i = out.indexOfFirst { o -> sameName(o, p) && near(o, p) }
            if (i >= 0) out[i] = merge(out[i], p) else out += p
        }
        return out.sortedByDescending { it.score }
    }

    private fun merge(a: Poi, b: Poi): Poi {
        val (best, other) = if (b.score > a.score) b to a else a to b
        val points = (best.points + other.points).let { if (it.size > MAX_POINTS * 2) it.copyOf(MAX_POINTS * 2) else it }
        return best.copy(
            points = points,
            names = other.names + best.names,
            wikidata = best.wikidata ?: other.wikidata,
            wikipedia = other.wikipedia + best.wikipedia,
        )
    }

    private fun sameName(a: Poi, b: Poi) = fold(a.name) == fold(b.name) || a.names.values.any { n -> b.names.values.any { fold(it) == fold(n) } }

    private fun near(a: Poi, b: Poi) = distanceM(a.latitude, a.longitude, b.latitude, b.longitude) < SAME_M

    private fun fold(s: String) = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}]"), "")

    private val Excluded = listOf("place", "shop", "office", "railway", "public_transport", "aeroway", "craft")
    private val MinorHistoric = setOf("memorial", "wayside_cross", "wayside_shrine", "boundary_stone", "milestone", "plaque", "yes", "tomb", "grave", "stone")
    private val MajorHistoric = setOf(
        "castle", "archaeological_site", "monument", "palace", "fort", "citadel", "ruins", "city_gate", "city_walls",
        "mosque", "church", "monastery", "building", "manor", "tower", "aqueduct", "bridge", "pyramid", "temple",
    )
    private const val MIN_SCORE = 3
    private const val SAME_M = 400.0
    private const val MAX_POINTS = 60
}

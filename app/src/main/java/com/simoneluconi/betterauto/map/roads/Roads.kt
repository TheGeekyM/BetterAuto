package com.simoneluconi.betterauto.map.roads

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A speed limit as the road data states it, in its own unit. [guessed]: not stated by the data but guessed from the
 * road's class or the driver's fixed value ([LimitGuess]): the sign shows it apart, it is never official.
 */
data class SpeedLimit(val value: Int, val mph: Boolean, val guessed: Boolean = false) {
    val kmh: Double get() = if (mph) value * KM_PER_MILE else value.toDouble()

    /** The same limit for a driver reading [inMph]: as the sign says when units match, else converted and rounded to 5. */
    fun shown(inMph: Boolean): Int = when {
        inMph == mph -> value
        inMph -> ((kmh / KM_PER_MILE) / 5).roundToInt() * 5
        else -> (kmh / 5).roundToInt() * 5
    }

    companion object {
        const val KM_PER_MILE = 1.609344
    }
}

/** Which way along a road's drawing the car goes. */
enum class TravelDirection { FORWARD, BACKWARD }

/** One limit of a road: along which part of it (fractions of its length) and which way, null for both. */
data class LimitRule(val limit: SpeedLimit, val from: Double = 0.0, val to: Double = 1.0, val direction: TravelDirection? = null)

/** A name for part of a road ("Viale ..." that ends as "Piazzale ..."). */
data class NameRule(val name: String, val from: Double, val to: Double)

/** A road number and the network it belongs to, as the data has them ("A1", "IT:A-road"; "E 35", "e-road"). */
data class RouteRef(val ref: String, val network: String?) {
    /** How the road sign shows this number, by country and kind of road. */
    val shield: ShieldKind get() = shieldKind(ref, network)
}

/** The colours of a road-number sign. NEUTRAL where the country's signs are not known here: better than a wrong colour. */
enum class ShieldKind { GREEN, BLUE, RED, YELLOW, UK_PRIMARY, WHITE, NEUTRAL }

/**
 * The sign colours of a road number, from its network ("IT:A-road", "DE:BAB", "FR:N-road", "e-road", or a
 * province "IT:FI") or, within a known country, its letters. European routes are green; in Italy motorways
 * green, every other numbered road blue; elsewhere as each country signs them.
 */
fun shieldKind(ref: String, network: String?): ShieldKind {
    val net = network?.lowercase()
    val country = net?.takeIf { ':' in it }?.substringBefore(':')?.uppercase()
    val prefix = ref.takeWhile { it.isLetter() }.uppercase()
    if (net == "e-road" || (prefix == "E" && country == null)) return ShieldKind.GREEN
    return when (country) {
        // Motorways (and the link roads run as motorways) green; state, regional and provincial roads blue
        "IT" -> if (prefix == "A" || net == "it:a-road") ShieldKind.GREEN else ShieldKind.BLUE
        "DE" -> when (prefix) {
            "A" -> ShieldKind.BLUE
            "B" -> ShieldKind.YELLOW
            else -> ShieldKind.NEUTRAL
        }
        "FR" -> when (prefix) {
            "A", "N" -> ShieldKind.RED
            "D", "M" -> ShieldKind.YELLOW
            else -> ShieldKind.NEUTRAL
        }
        "CH" -> if (prefix == "A") ShieldKind.RED else ShieldKind.BLUE
        "ES" -> when (prefix) {
            "A", "AP" -> ShieldKind.BLUE
            "N" -> ShieldKind.RED
            else -> ShieldKind.NEUTRAL
        }
        "NL" -> when (prefix) {
            "A" -> ShieldKind.RED
            "N" -> ShieldKind.YELLOW
            else -> ShieldKind.NEUTRAL
        }
        "GB" -> when (prefix) {
            "M" -> ShieldKind.BLUE
            "A" -> ShieldKind.UK_PRIMARY
            "B" -> ShieldKind.WHITE
            else -> ShieldKind.NEUTRAL
        }
        else -> ShieldKind.NEUTRAL
    }
}

/**
 * One stretch of road, between two junctions, as a source draws it. [partial]: the source had only a piece
 * of it (cut at a tile's edge), so fractions along it are not the road's own and rules tied to a part of the
 * road are not trusted.
 */
class RoadSegment(
    val id: String,
    val name: String?,
    /** Road numbers, as on the signs: the country's own first ("A1"), then a European route ("E 35"). */
    val refs: List<RouteRef>,
    val roadClass: String,
    /** Latitude, longitude pairs. */
    val points: DoubleArray,
    val limits: List<LimitRule>,
    val partial: Boolean = false,
    /** Names for parts of it, when it changes name along the way; [name] otherwise. */
    val nameRules: List<NameRule> = emptyList(),
    /** Where it meets other roads (Overture's connectors): two roads sharing one are joined there, nowhere else. */
    val junctions: List<Junction> = emptyList(),
    /** How high parts of it run (OSM's layer: 1 a flyover, -1 an underpass), where the data says. */
    val levels: List<LevelRule> = emptyList(),
    /** "is_bridge", "is_tunnel", "is_link" along parts of it. */
    val flags: List<FlagRule> = emptyList(),
    /** Overture's subclass: "link" for a ramp or slip road, "parking_aisle", … */
    val subclass: String? = null,
    /** The only way it may be driven, for a one-way road; null both ways or not known. */
    val oneWay: TravelDirection? = null,
) {
    /** A ramp or slip road: where an expressway or flyover meets the rest. */
    val isLink: Boolean get() = subclass == "link" || flags.any { LINK in it.flags }

    /**
     * How high the road runs at [fraction]: its level where stated, else 1 on a bridge, -1 in a tunnel, 0 on the
     * ground. Null when it can't be told (a piece of a road whose parts differ).
     */
    fun elevationAt(fraction: Double): Int? {
        if (levels.isEmpty() && flags.none { BRIDGE in it.flags || TUNNEL in it.flags }) return 0
        if (!partial) return elevationAtKnown(fraction)
        // Where along the road a piece is is not known: only an answer that holds all along it
        return ELEVATION_SAMPLES.map { elevationAtKnown(it) }.toSet().singleOrNull()
    }

    private fun elevationAtKnown(fraction: Double): Int {
        levels.firstOrNull { fraction >= it.from - EDGE && fraction <= it.to + EDGE }?.let { return it.level }
        val here = flags.filter { fraction >= it.from - EDGE && fraction <= it.to + EDGE }.flatMap { it.flags }
        return when {
            BRIDGE in here -> 1
            TUNNEL in here -> -1
            else -> 0
        }
    }

    /** Its length along the line, metres. */
    val lengthM: Double by lazy {
        var total = 0.0
        for (i in 0 until size - 1) total += metresBetween(lat(i), lon(i), lat(i + 1), lon(i + 1))
        total
    }

    /** The name at [fraction] along the road. */
    fun nameAt(fraction: Double): String? {
        if (partial || nameRules.isEmpty()) return name
        return nameRules.firstOrNull { fraction >= it.from - EDGE && fraction <= it.to + EDGE }?.name ?: name
    }

    val size: Int get() = points.size / 2
    fun lat(i: Int) = points[2 * i]
    fun lon(i: Int) = points[2 * i + 1]

    /** The point of the road nearest to [latitude], [longitude], how far it is, and the road's direction there. */
    fun nearestPoint(latitude: Double, longitude: Double): RoadPoint? {
        val cosLat = cos(Math.toRadians(latitude))
        var best: RoadPoint? = null
        for (i in 0 until size - 1) {
            val ax = Math.toRadians(lon(i) - longitude) * cosLat * EARTH_RADIUS_M
            val ay = Math.toRadians(lat(i) - latitude) * EARTH_RADIUS_M
            val dx = Math.toRadians(lon(i + 1) - lon(i)) * cosLat * EARTH_RADIUS_M
            val dy = Math.toRadians(lat(i + 1) - lat(i)) * EARTH_RADIUS_M
            val len2 = dx * dx + dy * dy
            if (len2 == 0.0) continue
            val t = ((-ax) * dx + (-ay) * dy).div(len2).coerceIn(0.0, 1.0)
            val d = sqrt((ax + t * dx) * (ax + t * dx) + (ay + t * dy) * (ay + t * dy))
            if (best == null || d < best.distanceM) {
                best = RoadPoint(
                    lat(i) + (lat(i + 1) - lat(i)) * t,
                    lon(i) + (lon(i + 1) - lon(i)) * t,
                    d,
                    (Math.toDegrees(atan2(dx, dy)) + 360) % 360,
                )
            }
        }
        return best
    }

    /** The limit for a car at [fraction] of the road going [direction]; null when the data says nothing sure. */
    fun limitAt(fraction: Double, direction: TravelDirection?): SpeedLimit? {
        val applying = limits.filter { r -> r.direction == null || direction == null || r.direction == direction }
        // On a piece of the road where along it the car is is not known: only a rule for the whole road holds
        val here = if (partial) applying.filter { it.from <= EDGE && it.to >= 1 - EDGE }
        else applying.filter { fraction >= it.from - EDGE && fraction <= it.to + EDGE }
        // Two different limits here (the way unknown, rules overlapping): nothing sure to say
        return here.map { it.limit }.toSet().singleOrNull()
    }

    companion object {
        private const val EDGE = 0.001
        private const val EARTH_RADIUS_M = 6_371_000.0
        const val BRIDGE = "is_bridge"
        const val TUNNEL = "is_tunnel"
        const val LINK = "is_link"
        private val ELEVATION_SAMPLES = listOf(0.0, 0.25, 0.5, 0.75, 1.0)

        internal fun metresBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val x = Math.toRadians(lon2 - lon1) * cos(Math.toRadians((lat1 + lat2) / 2)) * EARTH_RADIUS_M
            val y = Math.toRadians(lat2 - lat1) * EARTH_RADIUS_M
            return sqrt(x * x + y * y)
        }
    }
}

/** A point where roads meet (an Overture connector), with its place. */
class Junction(val id: String, val latitude: Double, val longitude: Double)

/** The level of part of a road (fractions of its length). */
data class LevelRule(val level: Int, val from: Double = 0.0, val to: Double = 1.0)

/** Flags of part of a road ([RoadSegment.BRIDGE], …). */
data class FlagRule(val flags: Set<String>, val from: Double = 0.0, val to: Double = 1.0)

/** A point on a road's line, [distanceM] from where it was asked for, with the line's [bearing] (drawing order). */
data class RoadPoint(val latitude: Double, val longitude: Double, val distanceM: Double, val bearing: Double)

/** Where the car is on a road. */
data class RoadMatch(val segment: RoadSegment, val fraction: Double, val direction: TravelDirection?, val distanceM: Double)


package com.simoneluconi.betterauto.map.roads

import com.simoneluconi.betterauto.settings.UnknownLimit

/**
 * The limit to go by where the map data states none (most Egyptian roads in Overture have no limit rule): guessed from
 * the road's class with Egypt's urban defaults, or the driver's fixed value, as the setting says; always marked
 * [SpeedLimit.guessed] so it is never taken for a sign. Only on a road the map matched: no road, no limit. Pure.
 */
object LimitGuess {
    /** A slip road is driven slower than the road it leaves: at most this. */
    const val LINK_KMH = 60

    /** Egyptian urban defaults by Overture class, km/h; null for a class with none (service roads, tracks…). */
    fun byClass(roadClass: String?, link: Boolean = false): Int? {
        val kmh = when (roadClass) {
            "motorway" -> 100
            "trunk" -> 90
            "primary" -> 80
            "secondary" -> 60
            "tertiary", "residential", "unclassified" -> 50
            else -> return null
        }
        return if (link) minOf(kmh, LINK_KMH) else kmh
    }

    /** The road's own limit where it states one, else the guess [mode] asks for ([fixedKmh] for a fixed one). */
    fun limit(road: RoadState?, mode: UnknownLimit, fixedKmh: Int): SpeedLimit? {
        if (road == null) return null
        road.limit?.let { return it }
        val kmh = when (mode) {
            UnknownLimit.GUESS -> byClass(road.roadClass, road.link)
            UnknownLimit.FIXED -> fixedKmh.takeIf { it > 0 }
            UnknownLimit.OFF -> null
        } ?: return null
        return SpeedLimit(kmh, mph = false, guessed = true)
    }
}

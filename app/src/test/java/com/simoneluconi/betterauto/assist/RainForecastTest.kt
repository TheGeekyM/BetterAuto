package com.simoneluconi.betterauto.assist

import com.simoneluconi.betterauto.map.nav.NavRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.abs

class RainForecastTest {
    /** 15:20 in Cairo (UTC+2) on 22 November 2026. */
    private val now = LocalDateTime.of(2026, 11, 22, 13, 20).toEpochSecond(ZoneOffset.UTC) * 1000

    /** Open-Meteo's answer for three places, as it comes (trimmed to the hours around the trip). */
    private fun answer(probability: List<Int?>, mm: List<Double>) = """
        {"latitude":30.04,"longitude":31.24,"utc_offset_seconds":7200,"timezone":"Africa/Cairo","timezone_abbreviation":"EET",
         "hourly_units":{"time":"iso8601","precipitation_probability":"%","precipitation":"mm"},
         "hourly":{"time":["2026-11-22T15:00","2026-11-22T16:00","2026-11-22T17:00"],
                   "precipitation_probability":[${probability.joinToString(",") { it?.toString() ?: "null" }}],
                   "precipitation":[${mm.joinToString(",")}]}}
    """.trimIndent()

    private val points = listOf(
        RainForecast.Point(30.04, 31.24, now),
        RainForecast.Point(30.4, 31.1, now + 50 * 60_000L),
        RainForecast.Point(30.79, 31.0, now + 100 * 60_000L),
    )

    @Test
    fun rainAtTheDestinationWhenTheCarIsThere() {
        val dry = answer(listOf(10, 20, 10), listOf(0.0, 0.0, 0.0))
        // At the destination at 17:00: 70 %
        val wet = answer(listOf(10, 30, 70), listOf(0.0, 0.0, 0.4))
        val rain = RainForecast.rainOnRoute("[$dry,$dry,$wet]", points)
        assertEquals(RainForecast.Rain(2, 17), rain)
    }

    @Test
    fun rainInTheMiddleByMillimetres() {
        val dry = answer(listOf(10, 20, 10), listOf(0.0, 0.0, 0.0))
        // In the middle at 16:10: 40 % only, but 1.2 mm
        val showers = answer(listOf(10, 40, 10), listOf(0.0, 1.2, 0.0))
        assertEquals(RainForecast.Rain(1, 16), RainForecast.rainOnRoute("[$dry,$showers,$dry]", points))
    }

    @Test
    fun rainOnlyAtAnotherHourIsNoRain() {
        // 90 % in the hour to 17:00 where the car is at 15:20
        val later = answer(listOf(10, 20, 90), listOf(0.0, 0.0, 3.0))
        val dry = answer(listOf(10, 20, 10), listOf(0.0, 0.0, 0.0))
        assertNull(RainForecast.rainOnRoute("[$later,$dry,$dry]", points))
        // Missing values count as dry
        assertNull(RainForecast.rainOnRoute("[$dry,${answer(listOf(null, null, null), listOf(0.0, 0.0, 0.0))},$dry]", points))
    }

    @Test
    fun theValueAfterTheCarsHourCountsForIt() {
        // At 15:20 the car is in the hour Open-Meteo gives at 16:00
        val wet = answer(listOf(10, 75, 10), listOf(0.0, 0.0, 0.0))
        assertEquals(RainForecast.Rain(0, 15), RainForecast.rainOnRoute(wet, points.take(1)))
    }

    @Test
    fun onePlaceIsAnObject() {
        val wet = answer(listOf(80, 20, 10), listOf(0.0, 0.0, 0.0))
        assertEquals(RainForecast.Rain(0, 15), RainForecast.rainOnRoute(wet, points.take(1)))
    }

    @Test
    fun pointsAlongTheRoute() {
        // 100 km north in a straight line, 1 h 40 min; the car 10 km in
        val route = NavRoute(doubleArrayOf(30.0, 31.0, 30.9, 31.0), emptyList(), 100_000.0, 6_000.0)
        val points = RainForecast.points(route, 10_000.0, 5_400.0, now)
        assertEquals(3, points.size)
        assertEquals(30.09, points[0].latitude, 0.01)
        assertEquals(30.495, points[1].latitude, 0.01)
        assertEquals(30.9, points[2].latitude, 1e-9)
        assertTrue(abs(points[1].atMs - (now + 2_700_000L)) < 5_000)
        assertTrue(abs(points[2].atMs - (now + 5_400_000L)) < 5_000)
        // A short way: start and destination only
        assertEquals(2, RainForecast.points(route, 90_000.0, 600.0, now).size)
        val url = RainForecast.url(points)
        assertTrue(url.contains("&longitude=31.0000,31.0000,31.0000&hourly=precipitation_probability,precipitation&timezone=auto"))
    }
}

package com.simoneluconi.betterauto.assist

import com.simoneluconi.betterauto.assist.WarningDistance.Spoken
import com.simoneluconi.betterauto.map.cameras.CameraWatch
import com.simoneluconi.betterauto.map.hazards.HazardWatch
import org.junit.Assert.assertEquals
import org.junit.Test

class WarningDistanceTest {
    /** 120 km/h. */
    private val fast = 120 / 3.6f

    private fun hazard(metres: Double, sinceMs: Long, speedMs: Float? = fast) =
        WarningDistance.spoken(WarningDistance.now(metres, speedMs, sinceMs), 30.0, 80.0, HazardWatch::rounded)

    @Test
    fun theDistanceIsTheOneHeardNotTheOneMeasured() {
        // A fix half a second old, the voice starting half a second later: 33 m nearer at 120 km/h
        assertEquals(200.0 - fast * 1.0, WarningDistance.now(200.0, fast, 500), 1e-6)
        // Standing, or no speed known: as measured
        assertEquals(150.0, WarningDistance.now(150.0, null, 2_000), 1e-6)
        assertEquals(150.0, WarningDistance.now(150.0, 0f, 2_000), 1e-6)
        // Nonsense in (a clock going back, a negative speed) never pushes the place farther away
        assertEquals(150.0, WarningDistance.now(150.0, -3f, -1_000), 1e-6)
    }

    @Test
    fun aPotholeHeldBehindANavigationPromptAt120() {
        // Measured at 200 m; said at once it is "150"
        assertEquals(Spoken.Metres(150), hazard(200.0, 500))
        // Held 3 s behind a prompt: "100", not the "200" measured
        assertEquals(Spoken.Metres(100), hazard(200.0, 3_000))
        // A little longer: the near form, no number
        assertEquals(Spoken.Near, hazard(200.0, 3_200))
        assertEquals(Spoken.Near, hazard(200.0, 4_500))
        // Too late to help: nothing
        assertEquals(Spoken.Late, hazard(200.0, 5_000))
    }

    @Test
    fun aCameraHasNoNearForm() {
        val camera = { metres: Double, sinceMs: Long ->
            WarningDistance.spoken(WarningDistance.now(metres, fast, sinceMs), 80.0, 80.0, CameraWatch::rounded)
        }
        assertEquals(Spoken.Metres(500), camera(500.0, 0))
        // Held 7 s: 250 m driven, then the camera's rounding (50 m steps under 300 m)
        assertEquals(Spoken.Metres(250), camera(500.0, 7_000))
        // Under 80 m: nothing
        assertEquals(Spoken.Late, camera(500.0, 13_000))
    }
}

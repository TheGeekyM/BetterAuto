package com.simoneluconi.betterauto.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class MoonPhaseTest {
    private fun at(iso: String) = MoonPhase.of(Instant.parse(iso).toEpochMilli())

    @Test
    fun knownMoons() {
        // Published times: new moon 2024-04-08 18:21 UTC, full moon 2024-04-23 23:49 UTC, full moon 2026-12-24 01:28 UTC
        assertEquals(0.0, minOf(at("2024-04-08T18:21:00Z"), 1 - at("2024-04-08T18:21:00Z")), 0.02)
        assertEquals(0.5, at("2024-04-23T23:49:00Z"), 0.03)
        assertEquals(0.5, at("2026-12-24T01:28:00Z"), 0.03)
    }
}

package com.simoneluconi.betterauto.voice

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

class EtaTextTest {
    private val en = EtaText.Words(
        soon = "Almost there 🚗",
        minutes = { _, said -> "On my way, about $said min" },
        plain = { "$it 🚗" },
        withClock = { said, clock -> "$said, there around $clock 🚗" },
    )
    private val ar = EtaText.Words(
        soon = "خلاص قربت أوصل 🚗",
        minutes = { n, said -> if (n in 3..10) "جاي بعد $said دقايق" else "جاي بعد $said دقيقة" },
        plain = { "$it 🚗" },
        withClock = { said, clock -> "$said، هوصل على $clock 🚗" },
    )
    /** 2026-01-01 14:00 UTC. */
    private val now = 1_767_276_000_000L

    @Test
    fun `minutes as people say them`() {
        assertEquals(0, EtaText.minutes(30.0))
        assertEquals(0, EtaText.minutes(60.0))
        assertEquals(2, EtaText.minutes(61.0))
        assertEquals(7, EtaText.minutes(6.5 * 60))
        assertEquals(10, EtaText.minutes(10 * 60.0))
        assertEquals(10, EtaText.minutes(12 * 60.0))
        assertEquals(15, EtaText.minutes(13 * 60.0))
        assertEquals(20, EtaText.minutes(19 * 60.0 + 10))
        assertEquals(45, EtaText.minutes(44 * 60.0))
    }

    @Test
    fun `the message`() {
        assertEquals("Almost there 🚗", EtaText.message(40.0, now, ZoneOffset.UTC, false, en))
        assertEquals("On my way, about 20 min 🚗", EtaText.message(19.5 * 60, now, ZoneOffset.UTC, false, en))
        assertEquals("جاي بعد ٢٠ دقيقة 🚗", EtaText.message(19.5 * 60, now, ZoneOffset.UTC, true, ar))
        assertEquals("جاي بعد ٥ دقايق 🚗", EtaText.message(4.2 * 60, now, ZoneOffset.UTC, true, ar))
        // A longer drive says when, too
        assertEquals("On my way, about 45 min, there around 14:44 🚗", EtaText.message(44 * 60.0, now, ZoneOffset.UTC, false, en))
        assertEquals("جاي بعد ٤٥ دقيقة، هوصل على ١٤:٤٤ 🚗", EtaText.message(44 * 60.0, now, ZoneOffset.UTC, true, ar))
    }
}

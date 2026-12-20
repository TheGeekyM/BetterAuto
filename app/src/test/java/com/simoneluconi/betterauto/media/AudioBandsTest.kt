package com.simoneluconi.betterauto.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioBandsTest {
    @Test
    fun silenceIsFlatAndALowToneLightsTheLowBands() {
        val silent = ByteArray(1024)
        assertTrue(AudioBands.fromFft(silent, 48).all { it == 0f })
        val bass = ByteArray(1024).also { it[2 * 3] = 100; it[2 * 3 + 1] = 100 }
        val bands = AudioBands.fromFft(bass, 48)
        assertTrue(bands.take(24).any { it > 0.5f })
        assertTrue(bands.drop(30).all { it == 0f })
    }

    @Test
    fun aLoudLowToneInTheSoundLightsALowBand() {
        val tone = FloatArray(1024) { kotlin.math.sin(2 * Math.PI * 4 * it / 1024).toFloat() * 0.8f }
        val bands = AudioBands.fromSamples(tone, 48)
        assertTrue(bands.take(24).any { it > 0.5f })
        assertTrue(bands.drop(30).all { it < 0.2f })
    }

    @Test
    fun loudAndQuietBothSpreadOverTheRange() {
        val gain = AutoGain()
        val loud = gain.apply(floatArrayOf(0.9f, 0.7f, 0.45f))
        assertEquals(1f, loud[0], 1e-6f)
        assertTrue(loud[1] in 0.3f..0.8f)
        assertEquals(0f, loud[2], 1e-6f)
        // Silence after it stays dark
        assertTrue(gain.apply(floatArrayOf(0f, 0f, 0f)).all { it == 0f })
    }

    @Test
    fun barsRiseAtOnceAndFallGently() {
        assertEquals(1f, AudioBands.smooth(floatArrayOf(0f), floatArrayOf(1f))[0])
        assertEquals(0.8f, AudioBands.smooth(floatArrayOf(1f), floatArrayOf(0f))[0], 1e-6f)
    }
}

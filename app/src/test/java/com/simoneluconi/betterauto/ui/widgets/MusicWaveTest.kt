package com.simoneluconi.betterauto.ui.widgets

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicWaveTest {
    @Test
    fun aSongHasTheSameWaveEveryTimeWithinTheBars() {
        val a = MusicWave.heights("أغنية العمر", 90)
        assertArrayEquals(a, MusicWave.heights("أغنية العمر", 90), 0f)
        assertTrue(a.all { it in 0.15f..1f })
    }
}

package com.simoneluconi.betterauto.ui

import androidx.compose.ui.graphics.vector.PathParser
import org.junit.Assert.assertTrue
import org.junit.Test

/** Path strings written by hand parse (a bad one would break the whole icon set at its first use). */
class CarIconsTest {
    @Test
    fun theSparkleParses() {
        assertTrue(CarIcons.Sparkle.root.size >= 3)
        assertTrue(PathParser().parsePathString("M10 3c.7 4.2 2.8 6.3 7 7-4.2.7-6.3 2.8-7 7z").toNodes().size >= 3)
    }
}

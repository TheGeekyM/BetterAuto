package com.simoneluconi.betterauto.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class ContrastTest {
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun ratiosMatchWcag() {
        assertEquals(21.0, Contrast.ratio(black, white), 1e-9)
        assertEquals(21.0, Contrast.ratio(white, black), 1e-9)
        assertEquals(1.0, Contrast.ratio(0xFF3A9AD9.toInt(), 0xFF3A9AD9.toInt()), 1e-9)
        // Mid grey: luminance 0.2159, 3.95:1 on white (published values)
        assertEquals(0.2159, Contrast.luminance(0xFF808080.toInt()), 1e-4)
        assertEquals(3.95, Contrast.ratio(0xFF808080.toInt(), white), 0.01)
        // The day's baby blue on white, as its comment in CarTheme says (a little over 3:1)
        assertEquals(3.09, Contrast.ratio(0xFF3A9AD9.toInt(), white), 0.01)
    }

    @Test
    fun overBlendsByAlpha() {
        assertEquals(white, Contrast.over(white, black))
        assertEquals(black, Contrast.over(0x00FFFFFF, black))
        assertEquals(0xFF808080.toInt(), Contrast.over(0x80FFFFFF.toInt(), black))
        assertEquals(0xFF7F7F7F.toInt(), Contrast.over(white, black, 0.5))
    }

    @Test
    fun oklabRoundTrips() {
        for (c in listOf(white, black, 0xFF3A9AD9.toInt(), 0xFFFF9580.toInt(), 0xFF9276DE.toInt())) {
            val lab = Contrast.toOklab(c)
            assertEquals(c, Contrast.linearToArgb(Contrast.oklabToLinear(lab[0], lab[1], lab[2])))
        }
        assertEquals(1.0, Contrast.toOklab(white)[0], 1e-3)
    }
}

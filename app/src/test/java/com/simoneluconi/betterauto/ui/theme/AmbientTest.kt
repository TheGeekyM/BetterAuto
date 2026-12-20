package com.simoneluconi.betterauto.ui.theme

import androidx.compose.ui.graphics.toArgb
import com.simoneluconi.betterauto.prayer.AsrJuristic
import com.simoneluconi.betterauto.prayer.Prayer
import com.simoneluconi.betterauto.prayer.PrayerMethod
import com.simoneluconi.betterauto.prayer.PrayerTimes
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The ambient accent stays as legible as the theme's accent it replaces, at every anchor and at every moment between them,
 * on both themes; the page under it (glow, Ramadan's teal and motif) keeps `text2` at 4.5:1 or more.
 */
class AmbientTest {
    private val ink = AmbientInk.toArgb()
    private val white = 0xFFFFFFFF.toInt()
    private val nightPage = NightColors.bg.toArgb()
    private val nightGlass = Contrast.over(NightColors.glass.toArgb(), nightPage)

    private fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)

    /** By day: as the baby blue #3A9AD9, 3:1 on white glass, the dark ink 4.5:1 on it. */
    private fun assertDayLegible(c: Int, what: String) {
        assertTrue("$what ${hex(c)} on white: ${Contrast.ratio(c, white)}", Contrast.ratio(c, white) >= 3.0)
        assertTrue("$what ink on ${hex(c)}: ${Contrast.ratio(ink, c)}", Contrast.ratio(ink, c) >= 4.5)
    }

    /** By night: the ink 4.5:1 on it, the accent as text 7:1 on the page, 4.5:1 on the floating glass (grey, as the driver asked). */
    private fun assertNightLegible(c: Int, what: String) {
        assertTrue("$what ink on ${hex(c)}: ${Contrast.ratio(ink, c)}", Contrast.ratio(ink, c) >= 4.5)
        assertTrue("$what ${hex(c)} on the page: ${Contrast.ratio(c, nightPage)}", Contrast.ratio(c, nightPage) >= 7.0)
        assertTrue("$what ${hex(c)} on glass: ${Contrast.ratio(c, nightGlass)}", Contrast.ratio(c, nightGlass) >= 4.5)
    }

    @Test
    fun everyAnchorIsLegibleOnBothThemes() {
        for (anchor in AmbientAnchor.entries) {
            assertDayLegible(anchor.day, "${anchor.name} day")
            assertNightLegible(anchor.night, "${anchor.name} night")
        }
    }


    @Test
    fun warmAnchorsStayApartFromTheWarningAmber() {
        for (anchor in listOf(AmbientAnchor.DAWN, AmbientAnchor.GOLDEN, AmbientAnchor.LANTERN)) {
            for (c in listOf(anchor.day, anchor.night)) {
                assertTrue("${anchor.name} ${hex(c)} too close to the warning amber: ${fromAmber(c)}", fromAmber(c) >= AMBER_APART)
            }
        }
    }

    /** OKLab distance from `WarningAmber`: about 0.02 is a just-noticeable difference. */
    private fun fromAmber(c: Int): Double {
        val amber = Contrast.toOklab(WarningAmber.toArgb())
        val lab = Contrast.toOklab(c)
        return Math.sqrt((0..2).sumOf { (lab[it] - amber[it]) * (lab[it] - amber[it]) })
    }

    private val AMBER_APART = 0.06

    @Test
    fun mixEndsOnTheAnchorsAndHoldsTheLuminanceBetween() {
        val a = AmbientAnchor.DAY.night
        val b = AmbientAnchor.GOLDEN.night
        assertEquals(a, AmbientRules.mix(a, b, 0.0))
        assertEquals(b, AmbientRules.mix(a, b, 1.0))
        for (i in 1..9) {
            val t = i / 10.0
            val expected = Contrast.luminance(a) + (Contrast.luminance(b) - Contrast.luminance(a)) * t
            assertEquals("luminance at $t", expected, Contrast.luminance(AmbientRules.mix(a, b, t)), 0.01)
        }
    }

    @Test
    fun mixGoesAroundGreen() {
        // Baby blue to amber: the short way is through green, the mix goes through violet and rose instead
        for (pair in listOf(AmbientAnchor.DAY to AmbientAnchor.GOLDEN, AmbientAnchor.DAWN to AmbientAnchor.DAY)) {
            for (i in 1..19) {
                for (c in listOf(AmbientRules.mix(pair.first.day, pair.second.day, i / 20.0), AmbientRules.mix(pair.first.night, pair.second.night, i / 20.0))) {
                    assertFalse("${pair.first}→${pair.second} at ${i / 20.0}: ${hex(c)} is green", green(c))
                }
            }
        }
    }

    private fun green(c: Int): Boolean {
        val lab = Contrast.toOklab(c)
        val hue = (Math.toDegrees(atan2(lab[2], lab[1])) + 360) % 360
        return hypot(lab[1], lab[2]) > 0.03 && hue in 115.0..175.0
    }

    private fun assertFalse(message: String, value: Boolean) = assertTrue(message, !value)

    private val cairo = ZoneId.of("Africa/Cairo")

    private fun cairoSun(date: LocalDate): SunDay {
        val day = PrayerTimes.day(date, 30.0444, 31.2357, cairo, PrayerMethod.EGYPTIAN, AsrJuristic.SHAFII)
        return SunDay(day[Prayer.FAJR]?.toEpochSecond(), day[Prayer.SUNRISE]!!.toEpochSecond(), day[Prayer.MAGHRIB]!!.toEpochSecond(), day[Prayer.ISHA]?.toEpochSecond())
    }

    @Test
    fun theAnchorsSitOnTheSun() {
        val date = LocalDate.of(2026, 6, 21)
        val sun = cairoSun(date)
        val noon = date.atTime(12, 30).atZone(cairo).toEpochSecond()
        assertEquals(AmbientAnchor.DAY.pair, AmbientRules.accentAt(noon, sun))
        assertEquals(AmbientAnchor.DAWN.pair, AmbientRules.accentAt(sun.sunrise, sun))
        assertEquals(AmbientAnchor.GOLDEN.pair, AmbientRules.accentAt(sun.maghrib - 20 * 60, sun))
        assertEquals(AmbientAnchor.DUSK.pair, AmbientRules.accentAt(sun.maghrib + 15 * 60, sun))
        assertEquals(AmbientAnchor.NIGHT.pair, AmbientRules.accentAt(sun.fajr!! - 60, sun))
        assertEquals(AmbientAnchor.NIGHT.pair, AmbientRules.accentAt(date.atTime(23, 30).atZone(cairo).toEpochSecond(), sun))
    }

    @Test
    fun everyMomentOfTheDayIsLegibleAndTurnsGently() {
        for (date in listOf(LocalDate.of(2026, 6, 21), LocalDate.of(2026, 12, 21), LocalDate.of(2027, 2, 20))) {
            val sun = cairoSun(date)
            val start = date.atStartOfDay(cairo).toEpochSecond()
            var last: AccentPair? = null
            for (minute in 0 until 24 * 60) {
                val pair = AmbientRules.accentAt(start + minute * 60L, sun)
                assertNotNull(pair)
                pair!!
                if (minute % 5 == 0) {
                    assertDayLegible(pair.day, "$date +${minute}min day")
                    assertNightLegible(pair.night, "$date +${minute}min night")
                    assertFalse("$date +${minute}min green", green(pair.day) || green(pair.night))
                    // On the way through rose and orange in the evening too, never the warnings' amber
                    for (c in listOf(pair.day, pair.night)) {
                        assertTrue("$date +${minute}min ${hex(c)} near the warning amber: ${fromAmber(c)}", fromAmber(c) >= AMBER_APART)
                    }
                }
                // From one minute to the next: no visible jump (the steps are then 5 min apart, each faded)
                last?.let { before ->
                    for ((x, y) in listOf(before.day to pair.day, before.night to pair.night)) {
                        val step = (0..2).maxOf { abs((x shr (it * 8) and 0xFF) - (y shr (it * 8) and 0xFF)) }
                        assertTrue("$date +${minute}min jumps $step: ${hex(x)} → ${hex(y)}", step <= 16)
                    }
                }
                last = pair
            }
        }
    }

    @Test
    fun aDayTooShortForTheAnchorsHasNone() {
        val sunrise = 1_800_000_000L
        assertNull(AmbientRules.keyframes(SunDay(null, sunrise, sunrise + 90 * 60, null)))
        assertEquals(AmbientLook.Off, AmbientRules.look(AmbientTheme.TIME_OF_DAY, sunrise, SunDay(null, sunrise, sunrise + 90 * 60, null), false))
    }

    @Test
    fun theModesPickTheLook() {
        val sun = cairoSun(LocalDate.of(2026, 3, 1))
        val noon = sun.sunrise + 6 * 3600
        assertEquals(AmbientLook.Off, AmbientRules.look(AmbientTheme.OFF, noon, sun, ramadan = true))
        assertEquals(AmbientLook.Off, AmbientRules.look(AmbientTheme.RAMADAN, noon, sun, ramadan = false))
        assertEquals(AmbientLook.Off, AmbientRules.look(AmbientTheme.TIME_OF_DAY, noon, null, ramadan = false))
        val sunOnly = AmbientRules.look(AmbientTheme.TIME_OF_DAY, noon, sun, ramadan = true)
        assertEquals(AmbientAnchor.DAY.pair, sunOnly.accent)
        assertTrue(!sunOnly.ramadan && sunOnly.iftarAt == null)
        for (mode in listOf(AmbientTheme.RAMADAN, AmbientTheme.BOTH)) {
            val look = AmbientRules.look(mode, noon, sun, ramadan = true)
            assertEquals(AmbientLook(AmbientAnchor.LANTERN.pair, ramadan = true, iftarAt = sun.maghrib), look)
        }
        assertEquals(AmbientAnchor.DAY.pair, AmbientRules.look(AmbientTheme.BOTH, noon, sun, ramadan = false).accent)
    }

    @Test
    fun nightIsFromSunsetToSunrise() {
        val sun = SunDay(null, 1_000, 5_000, null)
        assertTrue(AmbientRules.night(999, sun))
        assertFalse("day", AmbientRules.night(1_000, sun))
        assertFalse("day", AmbientRules.night(4_999, sun))
        assertTrue(AmbientRules.night(5_000, sun))
    }

    @Test
    fun theStepIsFiveMinutes() {
        assertEquals(1_800_000_000L, AmbientRules.step(1_800_000_000L + 299))
        assertEquals(1_800_000_300L, AmbientRules.step(1_800_000_300L))
    }

    /**
     * The worst page under `text2`: the glow at its brightest (the accent at 0.10, or Ramadan's teal at its strength
     * on the teal page, with the motif over it), with and without a card's glass on top.
     */
    @Test
    fun text2StaysLegibleOnTheAmbientPage() {
        data class Theme(val text2: Int, val page: Int, val ramadanPage: Int, val surface: Int, val teal: Int, val glow: Float, val motif: Float, val accents: List<Int>, val lantern: Int)
        val day = Theme(DayColors.text2.toArgb(), DayColors.bg.toArgb(), RamadanTint.PAGE_DAY, DayColors.surface.toArgb(), RamadanTint.GLOW_DAY, RamadanTint.GLOW_ALPHA_DAY, RamadanTint.MOTIF_ALPHA_DAY, AmbientAnchor.entries.map { it.day }, AmbientAnchor.LANTERN.day)
        val night = Theme(NightColors.text2.toArgb(), NightColors.bg.toArgb(), RamadanTint.PAGE_NIGHT, NightColors.surface.toArgb(), RamadanTint.GLOW_NIGHT, RamadanTint.GLOW_ALPHA_NIGHT, RamadanTint.MOTIF_ALPHA_NIGHT, AmbientAnchor.entries.map { it.night }, AmbientAnchor.LANTERN.night)
        for ((name, theme) in listOf("day" to day, "night" to night)) {
            val pages = theme.accents.map { Contrast.over(it, theme.page, 0.10) } +
                Contrast.over(theme.lantern, Contrast.over(theme.teal, theme.ramadanPage, theme.glow.toDouble()), theme.motif.toDouble())
            for (page in pages) {
                for (under in listOf(page, Contrast.over(theme.surface, page))) {
                    val ratio = Contrast.ratio(theme.text2, under)
                    assertTrue("$name text2 on ${hex(under)}: $ratio", ratio >= 4.5)
                }
            }
        }
    }
}

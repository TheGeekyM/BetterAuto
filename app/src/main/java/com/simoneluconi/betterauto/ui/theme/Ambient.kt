package com.simoneluconi.betterauto.ui.theme

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** What the accent follows: nothing (the driver's baby blue), the sun, Ramadan, or both (Ramadan wins during it). */
enum class AmbientTheme {
    OFF, TIME_OF_DAY, RAMADAN, BOTH;

    val followsSun: Boolean get() = this == TIME_OF_DAY || this == BOTH
    val followsRamadan: Boolean get() = this == RAMADAN || this == BOTH
}

/**
 * The accent for the day theme and for the night theme (ARGB). The theme's own fade picks between the two, so the
 * moment of the day and the car's lights stay apart: a tunnel at noon is the night theme in the noon colour.
 */
data class AccentPair(val day: Int, val night: Int)

/**
 * The colours the ambient accent passes through, each in a day-theme and a night-theme variant. The variants are
 * matched to the baby blue's own legibility (checked by `AmbientTest`): by day 3:1 or more on white glass (as
 * #3A9AD9, large text and fills) with the dark ink on it 4.5:1 or more; by night light enough for the ink (4.5:1)
 * and far above the black page. Dawn's coral and the amber stay apart from `WarningAmber` (#FF8A1F, orange): coral
 * pinker, amber yellower.
 */
enum class AmbientAnchor(val day: Int, val night: Int) {
    /** Sunrise: warm coral. */
    DAWN(0xFFE06246.toInt(), 0xFFFF9580.toInt()),
    /** The day: baby blue (the theme's own accent is black and white, no colour to follow the sun from). */
    DAY(0xFF3A9AD9.toInt(), 0xFF89CFF0.toInt()),
    /** The hour before sunset: amber, more yellow than orange. */
    GOLDEN(0xFFB27D12.toInt(), 0xFFF5BC4F.toInt()),
    /** After sunset: violet toward indigo. */
    DUSK(0xFF9276DE.toInt(), 0xFFB49DF7.toInt()),
    /** The night: a deeper, cooler ice blue. */
    NIGHT(0xFF3C8BD8.toInt(), 0xFF80B8EE.toInt()),
    /** Ramadan: the warm gold of a lantern. */
    LANTERN(0xFFAA8114.toInt(), 0xFFEFC24A.toInt());

    val pair: AccentPair get() = AccentPair(day, night)
}

/**
 * The sun's day at the place, in epoch seconds, from the prayer times: [fajr] (dawn's first light, may be missing at
 * high latitudes), sunrise, Maghrib (sunset) and [isha] (night, may be missing).
 */
data class SunDay(val fajr: Long?, val sunrise: Long, val maghrib: Long, val isha: Long?)

/**
 * What the launcher's look follows now: the accent pair ([accent] null: the theme's own baby blue), [ramadan] for the
 * lantern look (gold, teal glass, the motif on the page), and [iftarAt] (today's Maghrib in epoch seconds during
 * Ramadan) for the countdown.
 */
data class AmbientLook(val accent: AccentPair?, val ramadan: Boolean = false, val iftarAt: Long? = null) {
    companion object {
        val Off = AmbientLook(null)
    }
}

/** Ramadan's glass: a deep teal glow on the page, the page itself barely tinted toward it. */
object RamadanTint {
    const val GLOW_DAY = 0xFF2A8C88.toInt()
    const val GLOW_NIGHT = 0xFF1E8E8A.toInt()
    const val PAGE_DAY = 0xFFEEF5F4.toInt()
    const val PAGE_NIGHT = 0xFF071113.toInt()
    /**
     * The glow's strength at its brightest (the plain glow is the accent at 0.10): lighter by day, where the teal
     * darkens the page under grey text (`AmbientTest` keeps `text2` at 4.5:1 with the motif over it).
     */
    const val GLOW_ALPHA_DAY = 0.08f
    const val GLOW_ALPHA_NIGHT = 0.16f
    /** How much of the accent the lantern and crescent take: a watermark, not a picture. */
    const val MOTIF_ALPHA_DAY = 0.05f
    const val MOTIF_ALPHA_NIGHT = 0.09f
}

/**
 * The ambient accent along the day, pure. The sun's anchors in time: night until Fajr, coral at sunrise, baby blue
 * an hour later until 70 min before Maghrib, amber 20 min before it, violet 15 min after, night again at Isha. Between
 * two anchors the colour is mixed in OKLCH (its hue turned smoothly, never through green: no sky is green) at the
 * luminance mixed between theirs, so every colour on the way reads as well as the anchors do.
 */
object AmbientRules {
    /** The accent changes at most this often: the time is taken on this step, so a change is rare and animated once. */
    const val STEP_SECONDS = 5 * 60L

    private const val MIN = 60L

    /** The look for [mode] at [now] (epoch seconds), with today's [sun] (null: unknown) and whether it is [ramadan]. */
    fun look(mode: AmbientTheme, now: Long, sun: SunDay?, ramadan: Boolean): AmbientLook = when {
        mode.followsRamadan && ramadan -> AmbientLook(AmbientAnchor.LANTERN.pair, ramadan = true, iftarAt = sun?.maghrib)
        mode.followsSun -> sun?.let { accentAt(now, it) }?.let { AmbientLook(it) } ?: AmbientLook.Off
        else -> AmbientLook.Off
    }

    /** Whether [now] (epoch seconds) is in the dark of [sun]'s day: from sunset to sunrise. */
    fun night(now: Long, sun: SunDay): Boolean = now < sun.sunrise || now >= sun.maghrib

    /** [now] brought down to its [STEP_SECONDS] step. */
    fun step(now: Long): Long = Math.floorDiv(now, STEP_SECONDS) * STEP_SECONDS

    /** The anchors of [sun]'s day in time order; null when the day is too short for them (polar days and nights). */
    fun keyframes(sun: SunDay): List<Pair<Long, AmbientAnchor>>? {
        val fajr = (sun.fajr ?: (sun.sunrise - 80 * MIN)).coerceAtMost(sun.sunrise - 20 * MIN)
        val isha = (sun.isha ?: (sun.maghrib + 80 * MIN)).coerceAtLeast(sun.maghrib + 45 * MIN)
        val frames = listOf(
            fajr to AmbientAnchor.NIGHT,
            sun.sunrise to AmbientAnchor.DAWN,
            sun.sunrise + 60 * MIN to AmbientAnchor.DAY,
            sun.maghrib - 70 * MIN to AmbientAnchor.DAY,
            sun.maghrib - 20 * MIN to AmbientAnchor.GOLDEN,
            sun.maghrib + 15 * MIN to AmbientAnchor.DUSK,
            isha to AmbientAnchor.NIGHT,
        )
        return frames.takeIf { it.zipWithNext().all { (a, b) -> b.first > a.first } }
    }

    /** The accent at [now] (epoch seconds) on [sun]'s day; null when the day has no anchors. */
    fun accentAt(now: Long, sun: SunDay): AccentPair? {
        val frames = keyframes(sun) ?: return null
        if (now <= frames.first().first || now >= frames.last().first) return AmbientAnchor.NIGHT.pair
        val i = frames.indexOfLast { it.first <= now }
        val (from, a) = frames[i]
        val (to, b) = frames[i + 1]
        if (a == b) return a.pair
        // Eased: the colour lingers near each anchor and turns in the middle
        val t = smooth((now - from).toDouble() / (to - from))
        return AccentPair(mix(a.day, b.day, t), mix(a.night, b.night, t))
    }

    /**
     * [a] toward [b] by [t] (0..1): lightness and chroma mixed, the hue turned along the shorter way unless that
     * crosses green, at the relative luminance mixed between theirs (so contrast stays between theirs).
     */
    fun mix(a: Int, b: Int, t: Double): Int {
        if (t <= 0.0) return a
        if (t >= 1.0) return b
        val la = Contrast.toOklab(a)
        val lb = Contrast.toOklab(b)
        val ca = hypot(la[1], la[2])
        val cb = hypot(lb[1], lb[2])
        // A grey has no hue of its own: it takes the other's
        var ha = Math.toDegrees(atan2(la[2], la[1]))
        var hb = Math.toDegrees(atan2(lb[2], lb[1]))
        if (ca < GREY_CHROMA) ha = hb
        if (cb < GREY_CHROMA) hb = ha
        var dh = ((hb - ha) % 360 + 540) % 360 - 180
        if (crosses(ha, dh, GREEN_HUE)) dh -= 360 * Math.signum(dh)
        val hue = Math.toRadians(ha + dh * t)
        val chroma = ca + (cb - ca) * t
        val target = Contrast.luminance(a) + (Contrast.luminance(b) - Contrast.luminance(a)) * t
        // The OKLab lightness that gives the target luminance at this hue (the chroma cut back where out of gamut)
        var lo = 0.0
        var hi = 1.0
        repeat(30) {
            val mid = (lo + hi) / 2
            if (Contrast.luminance(inGamut(mid, chroma, hue)) < target) lo = mid else hi = mid
        }
        return inGamut((lo + hi) / 2, chroma, hue)
    }

    /** OKLCH hue of green, which the mix goes around. */
    private const val GREEN_HUE = 145.0
    private const val GREY_CHROMA = 0.02

    /** Whether going [dh] degrees from [from] passes [hue]. */
    internal fun crosses(from: Double, dh: Double, hue: Double): Boolean {
        val along = if (dh >= 0) ((hue - from) % 360 + 360) % 360 else ((from - hue) % 360 + 360) % 360
        return along <= kotlin.math.abs(dh)
    }

    /** The colour at OKLab [lightness], [hue], and [chroma] or as much of it as the screen can show. */
    private fun inGamut(lightness: Double, chroma: Double, hue: Double): Int {
        fun at(c: Double) = Contrast.oklabToLinear(lightness, c * cos(hue), c * sin(hue))
        fun fits(rgb: DoubleArray) = rgb.all { it in -1e-4..1.0001 }
        var rgb = at(chroma)
        if (!fits(rgb)) {
            var lo = 0.0
            var hi = chroma
            repeat(20) {
                val mid = (lo + hi) / 2
                if (fits(at(mid))) lo = mid else hi = mid
            }
            rgb = at(lo)
        }
        return Contrast.linearToArgb(rgb)
    }

    private fun smooth(x: Double): Double {
        val t = x.coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }
}

package com.simoneluconi.betterauto.ui.theme

import kotlin.math.cbrt
import kotlin.math.pow

/**
 * Colour arithmetic on plain ARGB ints, free of Android so the palette's legibility can be checked in JVM tests:
 * the WCAG relative luminance and contrast ratio, a translucent colour laid over an opaque one, and OKLab (a
 * perceptual space where mixing two colours turns their hue smoothly, without the muddy midpoints of sRGB).
 */
object Contrast {
    /** WCAG 2 relative luminance of an opaque [argb] (alpha ignored), 0 (black) to 1 (white). */
    fun luminance(argb: Int): Double =
        0.2126 * linear(argb shr 16 and 0xFF) + 0.7152 * linear(argb shr 8 and 0xFF) + 0.0722 * linear(argb and 0xFF)

    /** WCAG 2 contrast ratio between two opaque colours, 1 to 21. */
    fun ratio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** [top] (with its alpha, times [alpha]) laid over the opaque [under]: what the eye sees, opaque. */
    fun over(top: Int, under: Int, alpha: Double = 1.0): Int {
        val a = (top ushr 24) / 255.0 * alpha
        fun ch(shift: Int) = ((top shr shift and 0xFF) * a + (under shr shift and 0xFF) * (1 - a)).toInt().coerceIn(0, 255)
        return argb(ch(16), ch(8), ch(0))
    }

    fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun linear(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun gamma(c: Double): Double = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1 / 2.4) - 0.055

    /** OKLab of an opaque colour: lightness, then the green-red and blue-yellow axes. */
    fun toOklab(argb: Int): DoubleArray {
        val r = linear(argb shr 16 and 0xFF)
        val g = linear(argb shr 8 and 0xFF)
        val b = linear(argb and 0xFF)
        val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return doubleArrayOf(
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
        )
    }

    /** Linear sRGB of an OKLab colour; outside 0..1 when it is out of the screen's gamut. */
    internal fun oklabToLinear(lightness: Double, a: Double, b: Double): DoubleArray {
        val l = (lightness + 0.3963377774 * a + 0.2158037573 * b).pow(3)
        val m = (lightness - 0.1055613458 * a - 0.0638541728 * b).pow(3)
        val s = (lightness - 0.0894841775 * a - 1.2914855480 * b).pow(3)
        return doubleArrayOf(
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
    }

    /** Linear sRGB (each 0..1) to an opaque ARGB int. */
    internal fun linearToArgb(rgb: DoubleArray): Int {
        fun ch(c: Double) = Math.round(gamma(c.coerceIn(0.0, 1.0)) * 255).toInt().coerceIn(0, 255)
        return argb(ch(rgb[0]), ch(rgb[1]), ch(rgb[2]))
    }
}

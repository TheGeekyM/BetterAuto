package com.simoneluconi.betterauto.voice

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The "on my way" message with the live arrival time ("جاي بعد ٢٠ دقيقة 🚗", "On my way, about 20 min 🚗"): minutes
 * rounded as people say them, the clock time added on a longer drive. Pure, so it is tested.
 */
object EtaText {
    /**
     * The texts, in the voice language: [soon] for a minute or less; [minutes] "On my way, about %s min" (with the
     * number as it is to be written); [plain] and [withClock] put the emoji and the arrival time around it.
     */
    class Words(
        val soon: String,
        val minutes: (Int, String) -> String,
        val plain: (String) -> String,
        val withClock: (String, String) -> String,
    )

    /** Minutes as said: exact up to 10, then by 5. 0 means "almost there". */
    fun minutes(seconds: Double): Int {
        val m = Math.ceil(seconds / 60.0).toInt()
        return when {
            m <= 1 -> 0
            m <= 10 -> m
            else -> ((m + 2) / 5) * 5
        }
    }

    /** The message for [seconds] left at [now], digits written the Arabic way when [arabicDigits]. */
    fun message(seconds: Double, now: Long, zone: ZoneId, arabicDigits: Boolean, words: Words): String {
        val m = minutes(seconds)
        if (m == 0) return words.soon
        val said = words.minutes(m, digits(m.toString(), arabicDigits))
        if (m < CLOCK_FROM_MIN) return words.plain(said)
        val at = Instant.ofEpochMilli(now + (seconds * 1000).toLong()).atZone(zone)
        return words.withClock(said, digits(at.format(Clock), arabicDigits))
    }

    /** ASCII digits as ٠–٩: not left to the locale's formatter, which differs between phones (and the JVM). */
    fun digits(text: String, arabic: Boolean): String =
        if (!arabic) text else text.map { c -> if (c in '0'..'9') '٠' + (c - '0') else c }.joinToString("")

    /** From this long a drive, the arrival time is said too. */
    private const val CLOCK_FROM_MIN = 30
    private val Clock = DateTimeFormatter.ofPattern("HH:mm")
}

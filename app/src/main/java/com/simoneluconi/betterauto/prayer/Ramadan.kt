package com.simoneluconi.betterauto.prayer

import android.content.Context
import androidx.core.content.edit
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.chrono.HijrahDate
import java.time.temporal.ChronoField

/** A day of the Islamic calendar: [month] 1..12 (9 is Ramadan, 10 Shawwal), [day] 1..30. */
data class HijriDay(val year: Int, val month: Int, val day: Int)

/** The Hijri date of a civil date; null when the calendar can't say (outside its tables). */
fun interface HijriCalendar {
    fun of(date: LocalDate): HijriDay?
}

/**
 * How many days the local start of Ramadan differs from the Umm al-Qura calendar: the month begins with the sighting
 * of the new moon, which a country may announce a day before or after Makkah's tables (Egypt often agrees, not always).
 */
enum class RamadanOffset(val days: Int) { EARLIER(-1), NONE(0), LATER(1) }

/**
 * Ramadan and Eid al-Fitr on a civil date, pure: the [HijriCalendar] says, shifted by the driver's [RamadanOffset]
 * (LATER: every day of the month one day later than the tables). The Islamic day begins at sunset; this goes by the
 * civil day, the day of fasting.
 */
object Ramadan {
    private const val RAMADAN = 9
    private const val SHAWWAL = 10

    private fun hijri(date: LocalDate, offset: RamadanOffset, calendar: HijriCalendar): HijriDay? =
        calendar.of(date.minusDays(offset.days.toLong()))

    fun isRamadan(date: LocalDate, offset: RamadanOffset, calendar: HijriCalendar = UmmAlQura): Boolean =
        hijri(date, offset, calendar)?.month == RAMADAN

    /** The first day of Shawwal. */
    fun isEidAlFitr(date: LocalDate, offset: RamadanOffset, calendar: HijriCalendar = UmmAlQura): Boolean =
        hijri(date, offset, calendar)?.let { it.month == SHAWWAL && it.day == 1 } == true
}

/**
 * The Umm al-Qura calendar (Saudi Arabia's official tables): Android's ICU `IslamicCalendar` with its Umm al-Qura
 * calculation, else java.time's `HijrahDate` (the same tables in the JDK; what JVM tests run on). Not a sighting: a
 * country may differ by a day, hence [RamadanOffset].
 */
object UmmAlQura : HijriCalendar {
    override fun of(date: LocalDate): HijriDay? = runCatching { icu(date) }.getOrNull() ?: java(date)

    /** Null where ICU is only a stub (JVM tests return zeros: no month 0 exists). */
    private fun icu(date: LocalDate): HijriDay? {
        val calendar = android.icu.util.IslamicCalendar(android.icu.util.TimeZone.GMT_ZONE)
        calendar.calculationType = android.icu.util.IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
        // Noon UTC of the civil date: no time zone can move it to another day
        calendar.timeInMillis = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val year = calendar.get(android.icu.util.Calendar.YEAR)
        // ICU counts months from 0
        val month = calendar.get(android.icu.util.Calendar.MONTH) + 1
        val day = calendar.get(android.icu.util.Calendar.DAY_OF_MONTH)
        return HijriDay(year, month, day).takeIf { year > 0 && day > 0 }
    }

    internal fun java(date: LocalDate): HijriDay? = runCatching {
        val h = HijrahDate.from(date)
        HijriDay(h.get(ChronoField.YEAR), h.get(ChronoField.MONTH_OF_YEAR), h.get(ChronoField.DAY_OF_MONTH))
    }.getOrNull()
}

/**
 * The Eid greeting is said once: the day it was last said, on the phone only. Offered when the brief is put together,
 * marked only once the brief was really said ([confirm]): a brief dropped (the driver busy) keeps it for the next.
 */
internal object EidGreeting {
    private const val PREFS = "ambient"
    private const val KEY_EID_GREETED = "eid_greeted"

    @Volatile
    private var offered: LocalDate? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether to greet on [date] (an Eid al-Fitr day): not yet said that day. */
    fun offer(context: Context, date: LocalDate): Boolean {
        if (prefs(context).getString(KEY_EID_GREETED, null) == date.toString()) return false
        offered = date
        return true
    }

    /** The brief with the greeting was said. */
    fun confirm(context: Context) {
        val date = offered ?: return
        offered = null
        prefs(context).edit { putString(KEY_EID_GREETED, date.toString()) }
    }
}

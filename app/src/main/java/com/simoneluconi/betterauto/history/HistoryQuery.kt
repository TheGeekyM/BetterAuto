package com.simoneluconi.betterauto.history

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import java.time.DayOfWeek

/**
 * "Where did I go", offline: "روحت فين امبارح؟", "كنت فين يوم الخميس", "where did I go yesterday", "dove sono stato
 * ieri". A "where" and a past "went/was" are both needed, so "أنا فين", "where is my car" and "فين أقرب بنزينة" stay
 * what they were; no day word is today. Pure.
 */
object HistoryQuery {
    /** [text] as [CommandParser.normalize] leaves it. */
    fun parse(text: String): VoiceCommand? {
        val t = fold(text)
        if (t.isEmpty()) return null
        val words = t.split(' ').toSet()
        fun has(keys: Collection<String>) = keys.any { k -> if (' ' in k) " $t ".contains(" $k ") else k in words }
        if (!(has(Where) && has(Went)) && !has(Asked)) return null
        val weekday = Weekdays.entries.firstOrNull { (_, names) -> has(names) }?.key
        val daysAgo = when {
            has(DayBefore) -> 2
            has(Yesterday) -> 1
            else -> 0
        }
        return VoiceCommand.Visits(if (weekday != null) null else daysAgo, weekday)
    }

    private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه')

    private fun ar(vararg words: String) = words.map { fold(CommandParser.normalize(it)) }

    private val Where = ar("فين", "وين", "where", "dove")
    private val Went = ar(
        "روحت", "رحت", "روحنا", "رحنا", "كنت", "كنا", "مشيت", "زرت", "وقفت",
        "did i go", "did we go", "was i", "were we", "have i been", "i went", "i was", "i ve been", "did i drive", "did i stop",
        "sono andato", "sono andata", "sono stato", "sono stata", "siamo andati", "siamo stati", "ero", "eravamo", "mi sono fermato",
    )
    /** Asked with no "where": "the places I went yesterday", "i posti di ieri". */
    private val Asked = ar("الاماكن اللي رحتها", "الاماكن اللي روحتها", "places i went", "places i ve been", "posti dove sono stato")

    private val DayBefore = ar("اول امبارح", "أول إمبارح", "اول امس", "قبل امبارح", "day before yesterday", "l altro ieri", "altro ieri", "ieri l altro")
    private val Yesterday = ar("امبارح", "إمبارح", "مبارح", "امس", "أمس", "yesterday", "ieri")
    private val Weekdays = linkedMapOf(
        DayOfWeek.SATURDAY to ar("السبت", "saturday", "sabato"),
        DayOfWeek.SUNDAY to ar("الحد", "الاحد", "الأحد", "sunday", "domenica"),
        DayOfWeek.MONDAY to ar("الاتنين", "الاثنين", "الإثنين", "monday", "lunedì"),
        DayOfWeek.TUESDAY to ar("التلات", "الثلاثاء", "التلاتاء", "tuesday", "martedì"),
        DayOfWeek.WEDNESDAY to ar("الاربع", "الأربع", "الاربعاء", "الأربعاء", "wednesday", "mercoledì"),
        DayOfWeek.THURSDAY to ar("الخميس", "thursday", "giovedì"),
        DayOfWeek.FRIDAY to ar("الجمعة", "الجمعه", "friday", "venerdì"),
    )
}

package com.simoneluconi.betterauto.carcare

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand

/**
 * Questions about the trip log, offline: "مشيت كام النهارده؟", "صرفت كام بنزين الشهر ده؟", "how far did I drive this
 * week", "quanta benzina ho consumato questo mese". A question word (or a past "I drove/spent" with a period) is
 * needed, so "وديني البنزينة" stays a place and "how much fuel is left" the car's level. Also the driving score
 * ("سكوري كام الأسبوع ده؟", "what's my driving score", "come sto guidando"). Pure.
 */
object CarLogQuery {
    /** [text] as [CommandParser.normalize] leaves it. */
    fun parse(text: String): VoiceCommand? {
        val t = fold(text)
        if (t.isEmpty()) return null
        val words = t.split(' ').toSet()
        fun has(keys: Collection<String>) = keys.any { k -> if (' ' in k) " $t ".contains(" $k ") else k in words }
        // The driving score first: "سكوري كام الأسبوع ده؟" has a question and a period too. A score alone ("what's
        // the score") is a match's, not the driver's: it needs "my" or "driving"
        if (has(MyScore) || (has(Score) && has(Driving)) || (has(MyDriving) && (has(Question) || has(HowIs)))) {
            return VoiceCommand.DrivingScore
        }
        val period = when {
            has(Today) -> LogPeriod.TODAY
            has(Week) -> LogPeriod.WEEK
            has(Month) -> LogPeriod.MONTH
            else -> null
        }
        val question = has(Question)
        if (has(Fuel) && (has(Spent) || (question && period != null))) return VoiceCommand.CarLog(period ?: LogPeriod.MONTH, fuel = true)
        // "كام كيلو للبيت" asks how far a place is: kilometres alone need a period
        val drove = (has(Drove) && question) || (has(Distance) && question && period != null) || (has(DroveArabic) && period != null)
        if (drove) {
            return VoiceCommand.CarLog(period ?: LogPeriod.TODAY, fuel = false)
        }
        return null
    }

    private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه')

    private fun ar(vararg words: String) = words.map { fold(CommandParser.normalize(it)) }

    private val MyScore = ar("سكوري", "my score", "my driving score", "il mio punteggio", "mio punteggio")
    private val Score = ar("سكور", "السكور", "سكورك", "score", "rating", "punteggio", "voto")
    private val Driving = ar("سواقه", "السواقه", "سواقتي", "driving", "guida")
    private val MyDriving = ar("سواقتي", "my driving", "am i driving", "la mia guida", "come guido", "come sto guidando")
    private val HowIs = ar("ازاي", "ايه", "عامله", "قيم", "قيملي", "how", "rate", "come", "valuta")

    private val Today = ar("النهارده", "النهاردة", "انهارده", "النهارد", "اليوم", "today", "oggi")
    private val Week = ar("الاسبوع", "الأسبوع", "اسبوع", "this week", "week", "settimana")
    private val Month = ar("الشهر", "شهر", "this month", "month", "mese")
    private val Question = ar(
        "كام", "قد ايه", "اد ايه", "قد اية", "قديش", "how much", "how many", "how far", "quanto", "quanta", "quanti", "quante",
    )
    private val Fuel = ar("بنزين", "البنزين", "وقود", "الوقود", "fuel", "petrol", "gas", "gasoline", "benzina", "carburante", "litri", "liters", "litres")
    private val Spent = ar(
        "صرفت", "صرفنا", "استهلكت", "استهلكنا", "spent", "spend", "used", "use", "consumed", "burned",
        "speso", "spesi", "consumato", "consumati", "usato",
    )
    private val DroveArabic = ar("مشيت", "مشينا", "سقت", "سوقت")
    /** Past only: "how far is the drive to Alexandria" asks about a place, "how far did I drive" about the log. */
    private val Drove = DroveArabic + ar("drove", "driven", "did i drive", "guidato", "percorso", "percorsi", "fatto", "fatti")
    private val Distance = ar("كيلو", "كيلومتر", "كيلومترات", "km", "kilometers", "kilometres", "miles", "chilometri", "distance", "distanza")
}

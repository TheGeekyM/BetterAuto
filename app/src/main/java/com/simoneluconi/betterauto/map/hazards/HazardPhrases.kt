package com.simoneluconi.betterauto.map.hazards

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand

/**
 * The driver's words for a road hazard (pure), for [CommandParser]'s fast path: "مطب", "حفرة", "مطب هنا", "فيه حفرة",
 * "bump", "pothole", "c'è una buca" report one where the car just was; "مفيش", "اتصلح", "it's fixed" say the one just
 * warned about is gone. Whole sentences only: "take me to Pothole Café" is a place, "مفيش حاجة" a dismissal.
 */
object HazardPhrases {
    /** [t] as [CommandParser] has it (normalized, courtesy words off): a report, a hazard gone, or null. */
    fun parse(t: String): VoiceCommand? {
        val f = fold(t)
        if (f in Gone) return VoiceCommand.HazardGone
        return report(f)?.let { VoiceCommand.ReportHazard(it) }
    }

    /** [verb]? [there is]? kind [here, big…]*: the kind, else null. */
    private fun report(f: String): HazardKind? {
        var rest = " $f "
        // Longest first: "there is a" before "a"
        Verbs.firstOrNull { rest.startsWith(" $it ") }?.let { rest = " " + rest.removePrefix(" $it ") }
        There.firstOrNull { rest.startsWith(" $it ") }?.let { rest = " " + rest.removePrefix(" $it ") }
        var changed = true
        while (changed) {
            changed = false
            After.firstOrNull { rest.endsWith(" $it ") && rest.length > it.length + 2 }?.let {
                rest = rest.removeSuffix(" $it ") + " "
                changed = true
            }
        }
        val word = rest.trim()
        return Kinds.firstOrNull { (words, _) -> word in words }?.second
    }

    private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه').replace("أ", "ا").replace("إ", "ا")

    private fun words(vararg w: String) = w.map { fold(CommandParser.normalize(it)) }

    private val Kinds = listOf(
        words("مطب", "مطب صناعي", "مطبات", "bump", "speed bump", "a bump", "hump", "speed hump", "dosso", "un dosso", "dosso artificiale").toSet() to HazardKind.BUMP,
        words("حفرة", "حفر", "نقرة", "pothole", "a pothole", "potholes", "buca", "una buca", "buche").toSet() to HazardKind.POTHOLE,
    )

    private val Verbs = words("سجل", "سجلي", "سجلى", "بلغ عن", "بلغ", "report a", "report", "mark a", "mark", "segnala un", "segnala una", "segnala")
        .sortedByDescending { it.length }

    private val There = words("فيه", "في", "فى", "في هنا", "there is a", "there s a", "theres a", "there is", "there s", "c e un", "c e una", "c e", "ce un", "ce una")
        .sortedByDescending { it.length }

    private val After = words(
        "هنا", "اهو", "اهي", "كبير", "كبيرة", "جامد", "جامدة", "وحش", "وحشة", "اوي", "قوي", "here", "big", "huge", "right here",
        "qui", "qua", "grande", "enorme",
    ).sortedByDescending { it.length }

    private val Gone = words(
        "مفيش", "مافيش", "مفيش مطب", "مفيش حفرة", "مفيش مطب هنا", "مفيش حفرة هنا", "مش موجود", "مش موجودة", "مبقاش موجود",
        "اتصلح", "اتصلحت", "اتصلح خلاص", "خلاص اتصلح", "اتردم", "اتردمت", "اتشال", "شالوه",
        "no bump", "no pothole", "there s no bump", "there s no pothole", "it s gone", "gone", "it s fixed", "fixed", "not there",
        "non c e", "non c e piu", "riparata", "riparato", "sistemata", "sistemato",
    ).toSet()
}

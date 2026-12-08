package com.simoneluconi.betterauto.guide

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand

/** What the driver asks of the tour guide. */
enum class GuideAction {
    /** The setting on ("شغّلي المرشد السياحي"). */
    ON,
    /** The setting off. */
    OFF,
    /** No more stories this trip ("كفاية مرشد", "اسكتي" right after one). */
    QUIET,
    /** One more fact about the place just told ("قولي أكتر"). */
    MORE,
    /** The place just told as a stop ("وديني هناك"). */
    GO_THERE,
}

/**
 * When the guide last spoke, for the words that mean something only right after a story ("قولي أكتر", "وديني هناك",
 * "اسكتي"): kept here so [GuidePhrases] stays a pure function of the text and this one time.
 */
object GuideMoment {
    /** [System.currentTimeMillis] when the last story ended (or is being said: then it is now); 0 for none. */
    @Volatile var toldAt = 0L

    fun since(now: Long = System.currentTimeMillis()): Long? = toldAt.takeIf { it > 0 }?.let { now - it }
}

/**
 * The driver's words for the tour guide (pure), for [CommandParser]'s fast path. Whole sentences only, and none that
 * is only the start of another command (a partial result held for a moment runs): not "وديني" alone, nor "tour guide". Turning it on
 * or off, and "كفاية مرشد", work any time; "قولي أكتر", "وديني هناك" only within [FOLLOW_MS] of a story, and
 * "اسكتي", "كفاية" (otherwise a dismissal) only within [HUSH_MS]: then they are about the story.
 */
object GuidePhrases {
    const val FOLLOW_MS = 3 * 60_000L
    const val HUSH_MS = 60_000L

    /** [t] as [CommandParser] has it (normalized, courtesy words off); [sinceMs] since the last story (null: none). */
    fun parse(t: String, sinceMs: Long? = GuideMoment.since()): VoiceCommand.TourGuide? {
        val f = fold(t)
        val action = when (f) {
            in On -> GuideAction.ON
            in Off -> GuideAction.OFF
            in Quiet -> GuideAction.QUIET
            else -> when {
                sinceMs == null -> null
                sinceMs <= HUSH_MS && f in Hush -> GuideAction.QUIET
                sinceMs <= FOLLOW_MS && f in More -> GuideAction.MORE
                sinceMs <= FOLLOW_MS && f in GoThere -> GuideAction.GO_THERE
                else -> null
            }
        } ?: return null
        return VoiceCommand.TourGuide(action)
    }

    private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه').replace("أ", "ا").replace("إ", "ا")

    private fun words(vararg w: String) = w.map { fold(CommandParser.normalize(it)) }.toSet()

    private val On = words(
        "شغّلي المرشد السياحي", "شغّل المرشد السياحي", "شغّلي المرشد", "شغّل المرشد", "افتحي المرشد السياحي", "افتح المرشد السياحي",
        "شغّلي الدليل السياحي", "عايز المرشد السياحي", "عاوز المرشد السياحي",
        "tour guide on", "turn on the tour guide", "turn on tour guide", "turn the tour guide on", "start the tour guide",
        "start tour guide", "tour guide mode on",
        "attiva la guida turistica", "accendi la guida turistica", "guida turistica on",
    )

    private val Off = words(
        "اقفلي المرشد السياحي", "اقفل المرشد السياحي", "اقفلي المرشد", "اقفل المرشد", "وقفي المرشد السياحي", "وقف المرشد السياحي",
        "وقفي المرشد", "طفي المرشد السياحي", "طفي المرشد", "الغي المرشد السياحي",
        "tour guide off", "turn off the tour guide", "turn off tour guide", "turn the tour guide off", "stop the tour guide",
        "stop tour guide", "tour guide mode off",
        "disattiva la guida turistica", "spegni la guida turistica", "guida turistica off",
    )

    private val Quiet = words(
        "كفاية مرشد", "كفاية يا مرشد", "كفاية مرشد سياحي", "كفاية المرشد", "كفاية حكايات", "كفاية حواديت", "مش عايز حكايات",
        "مش عايز مرشد", "مش عاوز مرشد", "no more stories", "enough stories", "enough tour guide", "no more tour guide",
        "basta guida", "basta storie", "basta guida turistica",
    )

    private val Hush = words(
        "اسكتي", "اسكت", "كفاية", "كفاية كده", "خلاص كفاية", "بطلي", "enough", "be quiet", "quiet", "shut up",
        "stop talking", "that s enough", "basta", "zitta", "silenzio",
    )

    private val More = words(
        "قولي أكتر", "قوليلي أكتر", "قولي كمان", "قوليلي كمان", "احكي أكتر", "احكيلي أكتر", "احكيلي كمان", "كمان", "أكتر",
        "عايز أعرف أكتر", "عاوز أعرف أكتر", "قولي حاجة كمان", "كملي",
        "tell me more", "more", "tell me more about it", "go on", "more please", "and then",
        "dimmi di più", "raccontami di più", "dimmi di piu", "raccontami di piu", "ancora", "continua",
    )

    private val GoThere = words(
        "وديني هناك", "خدني هناك", "روحي هناك", "عايز أروح هناك", "عاوز أروح هناك", "نروح هناك", "ضيفيها وقفة", "ضيفه وقفة",
        "take me there", "go there", "let s go there", "add it as a stop", "navigate there",
        "portami lì", "portami li", "portamici", "andiamo lì", "andiamo li",
    )
}

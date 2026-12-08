package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.voice.CommandParser

/** What to do with a faster route by other roads that the traffic check found: ask the driver, take it, or nothing. */
enum class TrafficReroute { ASK, SWITCH, OFF }

/** How much faster another road must be before it is offered (or taken). */
enum class FasterBy(val minutes: Int) { MIN_3(3), MIN_5(5), MIN_10(10) }

/**
 * The traffic check's decision (pure): a fresher route on the same roads is always taken quietly (a better arrival
 * time); one by other roads only when it saves at least the threshold, and, after the driver said no (or nothing),
 * only once it saves a threshold more than the one turned down: asked every 5 minutes about the same road is nagging.
 * Never asked again within [MIN_ASK_GAP_MS] of the last question, whatever it saves.
 */
internal object FasterRoute {
    enum class Action { KEEP, REFRESH, ASK, SWITCH }

    /** [sinceAskedMs]: how long ago the driver was last asked on this trip, null when not yet. */
    fun decide(
        savesS: Double, sameRoads: Boolean, thresholdS: Double, mode: TrafficReroute, declinedSavesS: Double? = null,
        sinceAskedMs: Long? = null,
    ): Action = when {
        sameRoads -> Action.REFRESH
        savesS < thresholdS -> Action.KEEP
        declinedSavesS != null && savesS < declinedSavesS + thresholdS -> Action.KEEP
        mode == TrafficReroute.ASK && sinceAskedMs != null && sinceAskedMs < MIN_ASK_GAP_MS -> Action.KEEP
        mode == TrafficReroute.ASK -> Action.ASK
        mode == TrafficReroute.SWITCH -> Action.SWITCH
        else -> Action.KEEP
    }

    /** The minutes said: never "0 minutes faster". */
    fun minutes(savesS: Double): Int = (savesS / 60).toInt().coerceAtLeast(1)

    /** Questions about a faster road at least this far apart. */
    const val MIN_ASK_GAP_MS = 10 * 60_000L

    /**
     * The answer to "a road 8 minutes faster, shall I switch?": true to switch ("آه", "yes", "غيّر", "switch"), false
     * to keep this route ("لا", "متغيرش", "keep going", "خليك"), null for anything else. A "don't change" is looked
     * for before the yes and no words, so its "change" is not a yes.
     */
    fun answer(text: String): Boolean? {
        val words = fold(CommandParser.normalize(text)).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > MAX_ANSWER_WORDS) return null
        val t = " ${words.joinToString(" ")} "
        if (KeepPhrases.any { t.contains(" $it ") }) return false
        CommandParser.yesNo(text)?.let { return it }
        if (words.any { it in SwitchWords } || SwitchPhrases.any { t.contains(" $it ") }) return true
        return null
    }

    private const val MAX_ANSWER_WORDS = 5

    private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه').replace("ـ", "")

    private fun ar(vararg words: String) = words.map { fold(CommandParser.normalize(it)) }

    /** Saying to stay, some with a "change" in them ("don't change"). */
    private val KeepPhrases = listOf(
        "don t switch", "dont switch", "don t change", "dont change", "do not switch", "do not change", "keep going", "keep it",
        "keep this", "keep the route", "stay", "same route", "non cambiare", "resta", "restiamo", "continua",
    ) + ar("متغيرش", "متغيريش", "ما تغيرش", "ما تغيريش", "بلاش", "خليك", "خليكي", "خليه", "خليها", "كمل", "كملي", "زي ما احنا",
        "نفس الطريق")
    private val SwitchWords = setOf("switch", "change", "cambia", "cambialo", "cambiamo") +
        ar("غير", "غيري", "غيره", "غيريه", "غيرها", "غيريها", "غيرلي", "بدل", "بدلي")
    private val SwitchPhrases = listOf("take it", "go faster way", "the faster one", "faster route", "prendilo") +
        ar("الاسرع", "الطريق الاسرع", "خده", "خديه", "خدي الاسرع")
}

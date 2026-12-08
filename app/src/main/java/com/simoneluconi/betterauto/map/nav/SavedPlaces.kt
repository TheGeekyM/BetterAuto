package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.assist.LikelyDestination
import com.simoneluconi.betterauto.assist.PlaceKind
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand

/** The driver's two saved places, kept with the recents ([Destinations.saved]). */
enum class SavedPlace { HOME, WORK }

/**
 * Home and work, pure (tested without Android): which one a search or "take me …" names, the place it stands for
 * (the one saved first, then the old guesses), and what "this" is in "set this as home".
 */
internal object SavedPlaces {
    /** "البيت", "home", "a casa": home; "الشغل", "work", "ufficio": work; anything else null. */
    fun kindOf(query: String): SavedPlace? {
        val q = fold(CommandParser.normalize(query))
        return when (q) {
            in HomeQueries -> SavedPlace.HOME
            in WorkQueries -> SavedPlace.WORK
            else -> null
        }
    }

    /**
     * The place for [kind]: the one the driver saved, else for home the linked smart home's place, else the newest
     * recent destination called so (or, for home, within reach of the smart home); null when there is none yet.
     */
    fun pick(kind: SavedPlace, saved: Destination?, smartHome: Destination?, recents: List<Destination>): Destination? {
        if (saved != null) return saved
        if (kind == SavedPlace.HOME && smartHome != null) return smartHome
        val home = smartHome?.let { it.latitude to it.longitude }
        val wanted = if (kind == SavedPlace.HOME) PlaceKind.HOME else PlaceKind.WORK
        return recents.firstOrNull { LikelyDestination.kindOf(it.name, it.latitude, it.longitude, home) == wanted }
    }

    /**
     * What "this" is in "البيت ده" / "set this as home": the trip's destination while there is one (the arrival card
     * shows it until the trip is cleared); else, where the car is ([here]): a recent destination within [NEAR_M] by its
     * own name (just arrived there), or the position itself called [hereName]. Null with neither a trip nor a position.
     */
    fun target(trip: List<Destination>, recents: List<Destination>, here: Pair<Double, Double>?, hereName: String): Destination? {
        trip.lastOrNull()?.let { return it }
        val (lat, lon) = here ?: return null
        return recents.map { it to distanceM(lat, lon, it.latitude, it.longitude) }.filter { it.second <= NEAR_M }
            .minByOrNull { it.second }?.first
            ?: Destination(hereName, null, lat, lon)
    }

    /** A recent destination this close to the car is where it stands. */
    const val NEAR_M = 300.0

    internal fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه').replace("ـ", "")

    private fun ar(vararg words: String) = words.map { fold(CommandParser.normalize(it)) }

    // Only words that can mean nothing else: "the office", "المكتب", "الشركة" may be a place's own name, searched for
    private val HomeQueries = setOf("home", "my home", "casa", "a casa", "la mia casa") +
        ar("البيت", "بيتي", "المنزل", "منزلي", "عالبيت", "على البيت", "البيت بتاعي")
    private val WorkQueries = setOf("work", "my work", "lavoro", "al lavoro", "il lavoro", "il mio lavoro") +
        ar("الشغل", "شغلي", "عالشغل", "على الشغل", "الشغل بتاعي")
}

/**
 * "البيت ده", "خلي ده الشغل", "set this as home", "salva come casa": the place in front of the driver saved as home or
 * work ([VoiceCommand.SavePlace]). Whole sentences only, read before the places and the sections ("take me home",
 * "home" alone are not this). [parse] takes the text as [CommandParser.normalize] leaves it. Pure, so it is tested.
 */
internal object SavedPlacePhrases {
    fun parse(normalized: String): VoiceCommand.SavePlace? {
        val t = SavedPlaces.fold(normalized).trim()
        if (t.isEmpty()) return null
        for ((regex, kindGroup) in Regexes) {
            val m = regex.matchEntire(t) ?: continue
            return kind(m.groupValues[kindGroup])?.let { VoiceCommand.SavePlace(it) }
        }
        return null
    }

    private fun kind(word: String): SavedPlace? {
        // "كالبيت", "كشغل": the "as" written on the word (no home or work word starts with ك)
        val w = word.trim().let { if (it.startsWith("ك")) it.drop(1) else it }
        return when (w) {
            in HomeWords -> SavedPlace.HOME
            in WorkWords -> SavedPlace.WORK
            else -> null
        }
    }

    private fun ar(vararg words: String) = words.map { SavedPlaces.fold(CommandParser.normalize(it)) }

    private fun alt(words: Collection<String>) = words.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    private val BareHome = ar("بيت", "بيتي", "منزل", "منزلي")
    private val BareWork = ar("شغل", "شغلي", "مكتب", "مكتبي")
    private val HomeWords = setOf("home", "casa") + ar("البيت", "المنزل") + BareHome
    private val WorkWords = setOf("work", "office", "lavoro", "ufficio") + ar("الشغل", "المكتب") + BareWork

    private val SaveVerbsAr = ar("خلي", "خليه", "خليها", "اعتبر", "اعتبري", "سجل", "سجلي", "احفظ", "احفظي", "حط", "حطي", "علم", "علمي")
    private val ThisAr = ar("ده", "دا", "دي", "هنا", "المكان ده", "المكان دا", "المكان دي", "الحته دي", "اللوكيشن ده", "الموقع ده", "العنوان ده")
    private val BeAr = ar("هو", "هي", "يبقى", "يبقي", "على انه", "علي انه", "انه")
    private val KindAr = ar("البيت", "المنزل", "الشغل", "المكتب", "بيتي", "شغلي", "مكتبي", "منزلي", "كالبيت", "كالشغل", "كالمكتب", "كبيت", "كشغل")
    // Named first then "this": the bare "شغل ده" is "play this" (شغّل), so only with "ال"
    private val KindFirstAr = ar("البيت", "المنزل", "الشغل", "المكتب", "بيتي", "مكتبي", "منزلي")

    private val ThisEn = listOf("this", "here", "this place", "this location", "this address", "this spot", "the destination",
        "this destination", "where i am", "my location", "my current location", "the current location")
    private val ThisIt = listOf("questo", "questa", "qui", "qua", "questo posto", "questo luogo", "la destinazione", "questa destinazione", "questo indirizzo")

    /** Each with the group holding the home or work word. */
    private val Regexes: List<Pair<Regex, Int>> = listOf(
        // "خلي ده الشغل", "ده البيت", "سجل المكان ده كالبيت", "اعتبري هنا الشغل"
        Regex("^(?:(?:${alt(SaveVerbsAr)}) )?(?:${alt(ThisAr)}) (?:(?:${alt(BeAr)}) )?(${alt(KindAr)})$") to 1,
        // "البيت ده", "خلي الشغل هنا", "بيتي هنا"
        Regex("^(?:(?:${alt(SaveVerbsAr)}) )?(${alt(KindFirstAr)}) (?:${alt(ThisAr)})$") to 1,
        // "set this as home", "save this place as my work", "make here my home", "mark the destination as work"
        Regex("^(?:please )?(?:set|save|make|mark|store|use) (?:${alt(ThisEn)}) (?:as |to be |for )?(?:my |the )?(home|work|office)(?: address| place| location)?(?: please)?$") to 1,
        // "this is my home", "here is work"
        Regex("^(?:this|here|this place) (?:is|s) (?:my |the )?(home|work|office)$") to 1,
        // "save as home", "set as my work", "set home here", "set my work to this"
        Regex("^(?:please )?(?:set|save|make|mark) (?:it )?as (?:my |the )?(home|work|office)(?: please)?$") to 1,
        Regex("^(?:set|save|mark) (?:my )?(home|work|office)(?: address| location)? (?:here|to here|as here|to this|to this place|to the destination)$") to 1,
        // "salva questo posto come casa", "imposta qui come lavoro", "salva come casa"
        Regex("^(?:imposta|salva|segna|metti|usa) (?:(?:${alt(ThisIt)}) )?come (?:la mia |il mio |mia |mio )?(casa|lavoro|ufficio)$") to 1,
        // "questa è casa mia", "qui è il lavoro"
        Regex("^(?:${alt(ThisIt)}) e (?:la mia |il mio |il |l )?(casa|lavoro|ufficio)(?: mia| mio)?$") to 1,
    )
}

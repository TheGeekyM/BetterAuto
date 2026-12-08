package com.simoneluconi.betterauto.voice

/**
 * The commands that join the chats and the trip, read before the parser's replies and places: "ابعت لماما إني جاي",
 * "send my ETA to Sam" ([VoiceCommand.ShareEta]); "وديني للوكيشن اللي أحمد بعته", "navigate to the location Sam sent"
 * ([VoiceCommand.NavigateShared]). [parse] takes the text as [CommandParser.normalize] leaves it; names come back
 * as heard (matched against the chats and contacts later). Pure, so it is tested.
 */
internal object MessageCommands {
    fun parse(normalized: String): VoiceCommand? {
        val t = fold(normalized.replace("ـ", "")).trim()
        if (t.isEmpty()) return null
        shareEta(t)?.let { return it }
        return navigateShared(t)
    }

    private fun shareEta(t: String): VoiceCommand.ShareEta? {
        for (regex in EtaRegexes) {
            val m = regex.matchEntire(t) ?: continue
            // "tell me when the rain is coming", "text Sam saying…": not a name, someone else's phrase
            val who = who(m.groupValues[1]) ?: return null
            return VoiceCommand.ShareEta(who.name)
        }
        return null
    }

    /** A name as said, or nobody's ([name] null: the last chat). */
    private class Who(val name: String?)

    /**
     * "ماما", "لـأحمد" without its "to"; "him" or "ها" (the last chat): nobody. Null when it can't be a name: too
     * long, or with words no name has ("me", "saying"): the phrase is left to the replies and the online assistant.
     */
    private fun who(said: String): Who? {
        val words = said.trim().split(' ').filter { it.isNotEmpty() && it !in NameFillers }
        if (words.size > MAX_NAME_WORDS || words.any { it in NotInName }) return null
        val n = words.joinToString(" ")
        return Who(n.takeUnless { it.isEmpty() || it in NoName })
    }

    private fun navigateShared(t: String): VoiceCommand.NavigateShared? {
        val m = NavigateRegex.matchEntire(t) ?: return null
        val owner = m.groupValues[1].trim()
        val word = m.groupValues[2]
        val rest = m.groupValues[3].trim().split(' ').filter { it.isNotEmpty() }
        // Whose without "sent" ("Sam's location", "the location from Sam") only for the words that mean a pin:
        // "Joe's Place", "the place by the river" are places
        val pinWord = word in AloneWords
        if (owner.isNotEmpty()) return if (rest.isEmpty() && pinWord) who(owner)?.let { VoiceCommand.NavigateShared(it.name) } else null
        if (rest.isEmpty()) return if (pinWord) VoiceCommand.NavigateShared(null) else null
        // Who sent it: a word saying "sent" (or "from", with a pin word) must be there, else it is a place ("وديني موقع الشغل")
        val sent = rest.any { w -> SentWords.any { w.startsWith(it) } }
        if (!sent && !(pinWord && rest.any { it in FromWords })) return null
        val named = rest.filterNot { w -> SentWords.any { w.startsWith(it) } || w in FromWords || w in Fillers }
        return who(named.joinToString(" "))?.let { VoiceCommand.NavigateShared(it.name) }
    }

    private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه')

    private fun alt(words: Collection<String>) = words.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }

    private fun ar(vararg words: String) = words.map { fold(CommandParser.normalize(it)) }

    // What says "I'm coming", after the name
    private val ComingAr = ar("جاي", "جايه", "جاية", "جايلك", "جايلكم", "جايلها", "جايله", "راجع", "راجعه", "في الطريق", "في السكه",
        "ف السكه", "ع الطريق", "على الطريق", "جاي في الطريق", "جاي اهو", "في الطريق اهو", "قربت", "قربت اوصل", "داخل عليكم")
    private val ComingEn = listOf("on my way", "on the way", "coming", "heading over", "heading home", "on my way home", "coming home")
    private val ComingIt = listOf("sto arrivando", "arrivo", "sto venendo", "sono per strada", "sono in arrivo", "sto tornando")
    private val EtaNounAr = ar("ميعاد وصولي", "معاد وصولي", "وقت وصولي", "وصولي", "هوصل امتي", "هوصل امته", "الوقت اللي هوصل فيه")
    private val EtaNounEn = listOf("my eta", "eta", "my e t a", "e t a", "my arrival time", "arrival time", "my arrival")
    private val EtaNounIt = listOf("il mio orario di arrivo", "l orario di arrivo", "orario di arrivo", "il mio orario d arrivo", "il mio arrivo",
        "la mia eta", "il mio eta", "eta")

    private val EtaRegexes = listOf(
        // "ابعت لماما إني جاي", "قول لأحمد إني في الطريق", "ابعت رسالة لماما قوليلها إني جاي"
        Regex("^(?:${alt(ar("ابعت", "ابعتي", "تبعت", "تبعتي", "قول", "قولي", "بلغ", "بلغي", "عرف", "عرفي", "طمن", "طمني"))})" +
            "(?: (?:${alt(ar("رساله", "مسج", "ماسدج"))}))? ل ?(.+?)(?: (?:${alt(ar("قوله", "قولها", "قوليله", "قوليلها", "وقوله", "وقولها"))}))?" +
            "(?: (?:${alt(ar("ان", "اني", "بان", "باني", "انه", "انها"))}))?(?: انا)? (?:${alt(ComingAr)})$"),
        // "ابعت ميعاد وصولي لماما", "ابعت لماما ميعاد وصولي"
        Regex("^(?:${alt(ar("ابعت", "ابعتي", "شير", "شيري", "تبعت", "تبعتي"))}) (?:${alt(EtaNounAr)}) ل ?(.+)$"),
        Regex("^(?:${alt(ar("ابعت", "ابعتي", "شير", "شيري", "تبعت", "تبعتي"))}) ل ?(.+?) (?:${alt(EtaNounAr)})$"),
        // "send my ETA to Sam", "share my arrival time with Sam", "send Sam my ETA"
        Regex("^(?:send|share|text|give) (?:${alt(EtaNounEn)}) (?:to|with) (.+)$"),
        Regex("^(?:send|text|give|message) (.+?) (?:${alt(EtaNounEn)})$"),
        // "tell Sam I'm on my way", "let Mom know I'm coming", "text Sam that I'm on my way"
        Regex("^(?:tell|text|message|let|send|notify) (.+?)(?: know)?(?: that)?(?: i m| i am| im)? (?:${alt(ComingEn)})(?: now)?$"),
        // "manda il mio orario di arrivo a Giulia", "di' a Giulia che sto arrivando"
        Regex("^(?:manda|invia|condividi|mandagli|mandale) (?:${alt(EtaNounIt)}) (?:a|ad) (.+)$"),
        Regex("^(?:di|dici|scrivi|avvisa|manda un messaggio|invia un messaggio) (?:a |ad )?(.+?) che (?:${alt(ComingIt)})$"),
    )

    private const val MAX_NAME_WORDS = 3
    /** Words no name has: the phrase is something else ("tell me when…", "text Sam saying…"). */
    private val NotInName = setOf("me", "us", "saying", "say", "says", "that", "when", "what", "where", "if", "is", "are",
        "mi", "ci", "dicendo", "quando") + ar("قوله", "قولها", "قوليله", "قوليلها", "اني", "انا", "لما", "امتي", "امته", "لي", "ليا")
    /** In a name, before it or after it: not the name. */
    private val NameFillers = setOf("to", "a", "ad", "the") + ar("ل", "لـ")
    /** "him", "ها": the person of the last chat. */
    private val NoName = setOf("him", "her", "them", "it", "lui", "lei", "loro") + ar("ه", "ها", "هم", "يه", "يها")

    // "Go to the location Sam sent"
    private val GoVerbs = listOf(
        "navigate", "take me", "drive me", "drive", "go", "get me", "route me", "lets go", "let s go", "head",
        "portami", "naviga", "vai", "andiamo", "guidami", "accompagnami",
    ) + ar("وديني", "وديتي", "خدني", "خذني", "روح", "روحي", "روحني", "وصلني", "ودينا", "خدنا", "نروح", "يلا", "يلا بينا", "عايز اروح",
        "عاوز اروح", "انا عايز اروح", "تعالي")
    private val GoPrepositions = listOf("to the", "to", "towards", "alla", "al", "a", "verso la", "verso", "presso la") +
        ar("على", "علي", "عند", "الى", "الي", "ناحيه")
    /** The location word, with "the"/"to the" written on it in Arabic ("للوكيشن", "اللوكيشن", "الموقع"). */
    private val LocationWords = listOf("location", "pin", "place", "address", "spot", "posizione", "pin", "indirizzo", "luogo") +
        ar("لوكيشن", "وكيشن", "لوكيشان", "لوكاشن", "موقع", "مكان", "عنوان", "لوكيشين")
    /** Enough alone ("navigate to the location"): the latest one anyone sent. */
    private val AloneWords = setOf("location", "pin", "posizione") + ar("لوكيشن", "وكيشن", "لوكيشان", "لوكاشن", "لوكيشين")
    private val NavigateRegex = Regex(
        "^(?:${alt(GoVerbs)})(?: (?:${alt(GoPrepositions)}))?(?: (?:the|la|l|il))?(?: (?:last|latest|shared|sent|ultima))?" +
            "(?: (.+?) s)? (?:${alt(ar("ال", "لل", "ل"))})?(${alt(LocationWords)})(?: (.*))?$",
    )

    /** Starts of the words that say "sent" or "shared" (with the "to me" stuck on: "بعتهولي", "mandata"). */
    private val SentWords = listOf("sent", "shared", "send", "texted", "mandat", "inviat", "condivis", "spedit") +
        ar("بعت", "باعت", "اتبعت", "شير", "مبعوت", "بعتت")
    private val FromWords = setOf("from", "by", "di", "da", "dal", "dalla") + ar("من", "بتاع", "بتاعه", "بتاعت", "بتاعة")
    private val Fillers = setOf(
        "me", "us", "that", "which", "the", "in", "last", "message", "just", "has", "had", "to", "earlier",
        "che", "mi", "ci", "ha", "nel", "messaggio", "ultimo", "appena", "l",
    ) + ar("اللي", "الي", "لي", "ليا", "لينا", "هو", "هي", "ده", "دي", "في", "الرساله", "رساله", "الاخيره", "الاخير", "اخر", "دلوقتي", "من شويه", "شويه")
}

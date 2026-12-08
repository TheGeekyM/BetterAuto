package com.simoneluconi.betterauto.voice

/** What the news is about: [LOCAL] is the phone's country (Egypt when it can't tell). [key]: the online tool's value. */
enum class NewsTopic(val key: String) {
    LOCAL("general"), EGYPT("egypt"), SPORTS("sports"), ECONOMY("economy"), WORLD("world"), TECH("tech");

    companion object {
        fun of(key: String?): NewsTopic? = entries.firstOrNull { it.key == key }
    }
}

/** Between two headlines: the next one, enough, or more about this one. */
enum class NewsReaction { NEXT, STOP, MORE }

/**
 * The spoken news, as phrases: "قوليلي أخبار النهارده", "إيه الأخبار", "أخبار الكورة", "news", "football news",
 * "dimmi le notizie" ([parse], on the text as [CommandParser.normalize] leaves it); and what the driver says between
 * the headlines ([reaction]). A request is a short sentence with a news word and only words that go with one, so
 * "I heard some news about Ahmed" is left to the online assistant. Pure, so it is tested.
 */
internal object NewsCommands {
    fun parse(normalized: String): VoiceCommand.News? {
        val words = fold(normalized).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > MAX_WORDS || words.none { it in NewsWords }) return null
        if (words.any { it !in NewsWords && it !in Fillers && it !in TopicWords }) return null
        val topic = Topics.firstOrNull { (_, w) -> words.any { it in w } }?.first ?: NewsTopic.LOCAL
        return VoiceCommand.News(topic)
    }

    /** The driver's word between two headlines, or null when it is something else (a command, a question). */
    fun reaction(text: String): NewsReaction? {
        val t = fold(CommandParser.normalize(text))
        if (t.isEmpty()) return null
        // Whole phrases first: "no more" is enough, not more
        if (t in Stop) return NewsReaction.STOP
        if (t in Next) return NewsReaction.NEXT
        if (t.split(' ').any { it in MoreWords } || More.any { t.contains(it) }) return NewsReaction.MORE
        return if (CommandParser.endsConversation(text)) NewsReaction.STOP else null
    }

    private const val MAX_WORDS = 8

    private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه')

    private fun ar(vararg words: String) = words.map { fold(CommandParser.normalize(it)) }.toSet()

    private val NewsWords = ar("أخبار", "الأخبار", "اخبار", "الاخبار", "خبر", "نشرة", "النشرة", "نشرة الأخبار") +
        setOf("news", "headlines", "notizie", "telegiornale", "tg", "notiziario")

    private val Topics: List<Pair<NewsTopic, Set<String>>> = listOf(
        NewsTopic.SPORTS to ar("الكورة", "كورة", "الرياضة", "رياضة", "الدوري", "رياضية", "الرياضية", "الماتشات", "الأهلي", "الزمالك") +
            setOf("sport", "sports", "football", "soccer", "calcio", "sportive", "sportivo"),
        NewsTopic.ECONOMY to ar("الاقتصاد", "اقتصاد", "اقتصادية", "الاقتصادية", "الدولار", "البورصة", "الأسعار", "اسعار", "الفلوس") +
            setOf("economy", "economic", "business", "finance", "money", "economia", "economiche", "borsa"),
        NewsTopic.TECH to ar("التكنولوجيا", "تكنولوجيا", "التقنية", "تقنية", "الموبايلات") +
            setOf("tech", "technology", "tecnologia"),
        NewsTopic.WORLD to ar("العالم", "عالمية", "العالمية", "الدولية", "دولية", "بره") +
            setOf("world", "international", "global", "mondo", "esteri", "mondiali"),
        NewsTopic.EGYPT to ar("مصر", "المصرية", "مصرية", "البلد") + setOf("egypt", "egyptian", "egitto"),
    )

    private val TopicWords = Topics.flatMap { it.second }.toSet()

    /** Words that go with a news request ("قوليلي", "today", "di oggi"), none of them a news word alone. */
    private val Fillers = ar(
        "قوليلي", "قولي", "قولّي", "قول", "قولي إيه", "احكيلي", "سمعيني", "سمّعيني", "اسمع", "عايز", "عاوز", "عايزة", "نفسي",
        "إيه", "ايه", "هي", "في", "فيه", "النهارده", "انهارده", "النهاردة", "اليوم", "دلوقتي", "آخر", "اخر", "أهم", "اهم",
        "جديد", "الجديدة", "جديدة", "يا", "من", "عن", "على", "بتاعة", "بتاع", "و", "شو", "ممكن", "لو", "سمحت", "إيه هي",
        "أخبار إيه", "حاجة", "حصل", "حصلت", "حبيبتي", "حبيبي", "قمر",
    ).flatMap { it.split(' ') }.toSet() + setOf(
        "tell", "me", "the", "what", "s", "is", "are", "today", "todays", "latest", "top", "give", "read", "any", "of", "in",
        "about", "on", "whats", "hey", "please", "some", "from", "for", "us", "new", "main", "and",
        "dimmi", "le", "di", "oggi", "ultime", "cosa", "che", "ci", "sono", "quali", "del", "della", "dello", "giorno", "dammi",
        "leggi", "principali", "sul", "sulla", "su", "un", "po", "fammi", "sentire", "notizia",
    )

    private val Next = ar(
        "التالي", "اللي بعده", "اللي بعدها", "الي بعده", "بعده", "بعدها", "كملي", "كمل", "كمّلي", "وبعدين", "التانية", "التاني",
        "الخبر اللي بعده", "الخبر التالي", "يلا", "ماشي", "تمام",
    ) + setOf(
        "next", "next one", "the next one", "go on", "skip", "skip it", "continue", "ok", "okay", "next please",
        "avanti", "prossima", "prossimo", "la prossima", "successiva", "continua", "vai avanti", "salta",
    )

    private val Stop = ar("كفاية", "كفايه", "كفاية كده", "كفاية كدة", "خلاص", "بس", "بس كده", "بس كفاية", "اسكتي", "اقفلي") +
        setOf("stop", "enough", "that s enough", "ok stop", "okay stop", "no more", "basta", "basta cosi", "stop it")

    private val MoreWords = ar("أكتر", "اكتر", "أكثر", "اكثر", "تفاصيل", "التفاصيل", "احكيلي") + setOf("more", "details", "detail", "explain")

    private val More = setOf("di piu", "dimmi di piu", "approfondisci")
}

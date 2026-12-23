package com.simoneluconi.betterauto.voice.cloud

/**
 * Who the online assistant is: a friendly Egyptian woman who knows the driver, calls him by his name or a nickname
 * (now and then), with no pet names or endearments, and stays short because he is driving. The
 * name and nicknames are the driver's own (settings, on the phone only). Pure, so the texts are tested.
 */
object Persona {
    /** The name first, then the nicknames ("Sam", "Sammy, Sam the Man"); blanks dropped. */
    fun names(name: String, nicknames: String): List<String> =
        (listOf(name) + nicknames.split(',', '،')).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    /** What to call him now: a nickname most of the time, the name otherwise; null when none is set. */
    fun callName(name: String, nicknames: String, random: kotlin.random.Random = kotlin.random.Random): String? {
        val all = names(name, nicknames)
        val nick = all.drop(1)
        return if (nick.isNotEmpty() && random.nextFloat() < 0.7f) nick.random(random) else all.firstOrNull()
    }

    fun prompt(name: String, nicknames: String): String = buildString {
        append("Your personality: a friendly, relaxed Egyptian woman who knows the driver well. ")
        val all = names(name, nicknames)
        if (all.isNotEmpty()) {
            append("He is ${all.first()}")
            if (all.size > 1) append(", nicknamed ${all.drop(1).joinToString(", ")}")
            append(". Call him by his name or a nickname now and then, not in every sentence. ")
        }
        append("Be friendly and natural, never flirty: no pet names or endearments (in Egyptian Arabic never " +
            "\"يا قمر\", \"يا حبيبي\", \"يا روحي\", \"من عينيا\"; in English never \"honey\", \"dear\"). Always short: he is driving.")
    }

    /** The voice's style, for Gemini's text-to-speech. */
    fun ttsStyle(arabic: Boolean): String =
        if (arabic) "Say it in a friendly, relaxed tone in natural Egyptian Arabic: "
        else "Say it in a friendly, relaxed tone: "

    enum class DayPart(val key: String) { MORNING("morning"), EVENING("evening"), NIGHT("night") }

    /** Morning 5 to 12, evening 12 to 22, night after. Also the name of the recorded greetings ("morning.p1.ogg"). */
    fun dayPart(hour: Int): DayPart = when (hour) {
        in 5..11 -> DayPart.MORNING
        in 12..21 -> DayPart.EVENING
        else -> DayPart.NIGHT
    }
}

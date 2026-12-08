package com.simoneluconi.betterauto.help

import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand

/**
 * "إيه اللي أقدر أقوله؟", "أقول إيه؟", "what can I say", "cosa posso dire": the driver asks what the assistant
 * understands ([VoiceCommand.WhatCanISay]). Whole sentences only, for [CommandParser]'s fast path: "قولي إيه
 * الأخبار" or "what can I say to Ahmed" are something else. Pure.
 */
object HelpPhrases {
    /** [t] as [CommandParser] has it (normalized, courtesy words off). */
    fun parse(t: String): VoiceCommand? = if (fold(t) in Asks) VoiceCommand.WhatCanISay else null

    private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه').replace("أ", "ا").replace("إ", "ا")

    private val Asks = listOf(
        "إيه اللي أقدر أقوله", "إيه اللي ممكن أقوله", "أقدر أقول إيه", "أقول إيه", "أقولك إيه", "أقولك ايه",
        "إيه الأوامر", "إيه الأوامر اللي بتفهميها", "بتفهمي إيه", "تقدري تعملي إيه", "بتعرفي تعملي إيه",
        "الدليل", "افتح الدليل", "افتحي الدليل", "ساعديني",
        "what can i say", "what can i ask", "what can you do", "what do you understand", "what are the commands",
        "show me what i can say", "voice commands", "help",
        "cosa posso dire", "che cosa posso dire", "cosa sai fare", "cosa puoi fare", "aiuto",
    ).map { fold(CommandParser.normalize(it)) }.toSet()
}

package com.simoneluconi.betterauto.voice.cloud

import com.simoneluconi.betterauto.voice.NewsTopic
import java.time.LocalDate

/**
 * The spoken news: what Claude is asked (web search, reputable sources, neutral headlines of today, never made up)
 * and how its reply becomes headlines to say one at a time. Pure, so it is tested.
 */
object NewsText {
    /** Claude's whole reply when the search failed or found nothing it can trust. */
    const val NONE = "NO_NEWS"
    const val MAX_HEADLINES = 5
    const val MAX_WORDS = 15
    /** A line shorter than this is no headline ("Here they are", "Sports:"). */
    private const val MIN_WORDS = 3

    fun system(): String =
        "You read the news to someone driving. First use web_search to find today's news, from reputable sources only: " +
            "major news agencies (Reuters, AP, AFP), national broadcasters and well-known newspapers (for Egypt e.g. " +
            "Al-Ahram, Ahram Online, Al-Masry Al-Youm, Youm7, Masrawy, BBC Arabic, Sky News Arabia). Then reply with the " +
            "headlines only, one per line: no introduction, numbering, bullets, markdown, sources, links or dates. Each " +
            "headline neutral and factual, a short spoken sentence of at most $MAX_WORDS words, easy to understand by ear. " +
            "Never invent or guess: only what the search results report from today or the last day. If the search " +
            "fails or finds nothing recent you can trust, reply only $NONE."

    /** [country]: the place of [NewsTopic.LOCAL], in English; [language]: the voice's ("ar", "it", "en"). */
    fun request(topic: NewsTopic, country: String, language: String, date: LocalDate, count: Int): String {
        val about = when (topic) {
            NewsTopic.LOCAL -> "the main news in $country"
            NewsTopic.EGYPT -> "the main news in Egypt"
            NewsTopic.SPORTS -> "sports, football first (for Egypt: the Egyptian league, the national team, Egyptian players abroad, the big European games)"
            NewsTopic.ECONOMY -> "the economy, prices and markets${if (country == "Egypt") " in Egypt" else ""}"
            NewsTopic.WORLD -> "the main world news"
            NewsTopic.TECH -> "technology"
        }
        val tongue = when (language) {
            "ar" -> "Egyptian Arabic, simple and clear (standard words where there is no colloquial one)"
            "it" -> "Italian"
            else -> "English"
        }
        return "Today is $date. The $count top headlines of today about $about, in $tongue."
    }

    /**
     * Claude's reply as headlines, best first: one per line, numbering, bullets, links and citation marks taken out,
     * an introduction or a heading line dropped, a long one cut to its first sentence (else its first [MAX_WORDS]
     * words). Empty for [NONE] or nothing usable.
     */
    fun headlines(reply: String): List<String> {
        if (reply.contains(NONE)) return emptyList()
        return reply.split('\n')
            .map { CloudTools.speakable(it.replace(Numbering, "")) }
            .filter { it.isNotEmpty() && !it.endsWith(':') && words(it).size >= MIN_WORDS }
            .map(::short)
            .distinct()
            .take(MAX_HEADLINES)
    }

    /** At most [MAX_WORDS] words: the first sentence when that is short enough, else the words cut there. */
    internal fun short(line: String): String {
        if (words(line).size <= MAX_WORDS) return line
        val first = FirstSentence.find(line)?.value?.trim()
        if (first != null && words(first).size in MIN_WORDS..MAX_WORDS) return first
        return words(line).take(MAX_WORDS).joinToString(" ").trimEnd(',', '،', ';', '؛', ':', '-', '–')
    }

    private fun words(s: String) = s.split(' ').filter { it.isNotBlank() }

    /** "1.", "١)", "2 -", "•" at the start of a line, in any digits. */
    private val Numbering = Regex("^\\s*(\\p{Nd}+\\s*[.)\\-–:]|[-*•–])\\s*")
    /** Up to a full stop that ends a sentence ("3.5%" goes on). */
    private val FirstSentence = Regex("^.+?[.!?؟؛;](?=\\s|$)")
}

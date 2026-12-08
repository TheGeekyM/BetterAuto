package com.simoneluconi.betterauto.guide

import com.simoneluconi.betterauto.voice.cloud.CloudTools
import org.json.JSONObject

/** A Wikipedia page's REST summary: the first paragraph ([extract]) and its few words of description. */
data class WikiSummary(val title: String, val extract: String, val description: String?) {
    companion object {
        /** `/api/rest_v1/page/summary/<title>`'s answer; null for a disambiguation page, an error or no text. */
        fun parse(json: String): WikiSummary? {
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
            if (o.optString("type") == "disambiguation") return null
            val extract = o.optString("extract").trim()
            if (extract.isEmpty()) return null
            return WikiSummary(o.optString("title"), extract, o.optString("description").trim().takeIf { it.isNotEmpty() })
        }

        /** Wikidata's `wbgetentities` sitelinks answer: the article's title in [language]'s Wikipedia, if any. */
        fun sitelink(json: String, qid: String, language: String): String? {
            val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
            return o.optJSONObject("entities")?.optJSONObject(qid)?.optJSONObject("sitelinks")
                ?.optJSONObject("${language}wiki")?.optString("title")?.takeIf { it.isNotBlank() }
        }
    }
}

/**
 * What the tour guide asks Claude, and what it makes of the answer (pure): a short spoken story about a landmark
 * passed, in the persona's voice and the voice's language, from the place's name and its Wikipedia summary (web search
 * only without one); factual, warm, one surprising fact, nothing invented. No coordinates are ever sent.
 */
object StoryPrompt {
    const val MAX_WORDS = 35
    private const val MAX_EXTRACT = 1_200

    /** The language as Claude is told it: Egyptian Arabic, Italian, else English. */
    fun languageName(language: String): String = when (language) {
        "ar" -> "Egyptian Arabic (colloquial Cairo dialect, not formal Arabic)"
        "it" -> "Italian"
        else -> "English"
    }

    /** Where it is, in the words the story should use. */
    fun sideWords(side: Side, language: String): String = when (language) {
        "ar" -> when (side) {
            Side.RIGHT -> "على يمينك"
            Side.LEFT -> "على شمالك"
            Side.AHEAD -> "قدامك"
        }
        "it" -> when (side) {
            Side.RIGHT -> "alla tua destra"
            Side.LEFT -> "alla tua sinistra"
            Side.AHEAD -> "davanti a te"
        }
        else -> when (side) {
            Side.RIGHT -> "on your right"
            Side.LEFT -> "on your left"
            Side.AHEAD -> "ahead of you"
        }
    }

    /** The system prompt: who speaks ([persona]: [com.simoneluconi.betterauto.voice.cloud.Persona.prompt]) and the rules. */
    fun system(persona: String, language: String, maxWords: Int = MAX_WORDS): String = buildString {
        appendLine("You are the tour guide of BetterAuto, the driver's car assistant: you tell the driver about a landmark they are passing right now.")
        if (persona.isNotBlank()) appendLine(persona)
        appendLine("Write in ${languageName(language)}, to be spoken aloud to someone driving: at most $maxWords words (about 15 seconds), one or two short sentences.")
        appendLine("The app has just said where it is and its name (\"On your right, Cairo Tower.\"): carry on right after, without repeating either. Be warm and natural, and include one surprising or memorable fact.")
        appendLine("Be factual: use only the summary given or facts you are certain of. Never invent dates, numbers, names or legends; if unsure, keep it general.")
        appendLine("No lists, markdown, links, sources, emojis or questions. Reply with the spoken words only.")
    }

    /** The user message for the first story: the place as data. */
    fun story(poi: Poi, side: Side, language: String, summary: WikiSummary?): String = buildString {
        appendLine("Place: ${poi.nameIn(language)}")
        poi.otherNames(language).takeIf { it.isNotEmpty() }?.let { appendLine("Also known as: ${it.joinToString(", ")}") }
        appendLine("What it is: ${poi.kind.replace('_', ' ')}")
        appendLine("Where: ${sideWords(side, language)}")
        if (summary != null) {
            appendLine("Wikipedia summary: ${summary.extract.take(MAX_EXTRACT)}")
        } else {
            appendLine("No summary at hand: if you need facts, search the web once; otherwise keep it general.")
        }
    }

    /** The user message for "قولي أكتر": one more fact, not the one already said. */
    fun more(poi: Poi, language: String, summary: WikiSummary?, said: String, maxWords: Int = MAX_WORDS): String = buildString {
        appendLine("Place: ${poi.nameIn(language)}")
        poi.otherNames(language).takeIf { it.isNotEmpty() }?.let { appendLine("Also known as: ${it.joinToString(", ")}") }
        appendLine("What it is: ${poi.kind.replace('_', ' ')}")
        summary?.let { appendLine("Wikipedia summary: ${it.extract.take(MAX_EXTRACT)}") }
        appendLine("You already said: \"$said\"")
        appendLine("The driver asked for more: give one more, different fact about it, at most $maxWords words, without repeating where it is.")
        if (summary == null) appendLine("If you need facts, search the web once; otherwise keep it general.")
    }

    /**
     * Claude's words as they can be said: links and marks out ([CloudTools.speakable]), quotes around it off, cut to
     * whole sentences within [maxWords] (a sentence longer than that alone is cut at a word and ended); null when
     * nothing is left.
     */
    fun clean(text: String, maxWords: Int = MAX_WORDS): String? {
        val t = CloudTools.speakable(text).trim().trim('"', '«', '»', '“', '”').trim()
        if (t.isEmpty()) return null
        val out = StringBuilder()
        var words = 0
        for (sentence in CloudTools.sentences(t)) {
            val n = wordCount(sentence)
            if (words + n > maxWords) {
                if (words == 0) out.append(sentence.split(Regex("\\s+")).take(maxWords).joinToString(" ").trimEnd(',', '،', ';') + ".")
                break
            }
            if (out.isNotEmpty()) out.append(' ')
            out.append(sentence)
            words += n
        }
        return out.toString().trim().takeIf { it.isNotEmpty() }
    }

    fun wordCount(text: String) = text.split(Regex("\\s+")).count { it.isNotBlank() }

    /** The one line under the place's name: Wikipedia's description, else the story's first sentence; short. */
    fun caption(summary: WikiSummary?, story: String?): String? {
        val line = summary?.description ?: story?.let { CloudTools.sentences(it).firstOrNull() } ?: return null
        return if (line.length <= MAX_CAPTION) line else line.take(MAX_CAPTION).substringBeforeLast(' ') + "…"
    }

    private const val MAX_CAPTION = 70
}

package com.simoneluconi.betterauto.radio

import org.json.JSONObject
import java.text.Normalizer

/**
 * The radio's Quran group, shown before Egypt's other stations: Egypt's own Quran stations (by name or tag: "إذاعة
 * القرآن الكريم", "Holy Quran Radio") and radio-browser's stations tagged "quran" (reciters' channels, other countries'
 * Quran radios). Egyptian first, then Arabic, then the most voted and played, each station once. Pure: tested with
 * canned directory answers.
 */
internal object QuranStations {
    /** radio-browser's stations tagged "quran", the most voted 50 that work. */
    const val TAG_URL = "https://all.api.radio-browser.info/json/stations/bytagexact/quran?limit=50&order=votes&reverse=true&hidebroken=true"

    private val Marks = Regex("\\p{M}")
    private val NotWord = Regex("[^\\p{L}\\p{N}]+")
    private val Arabic = Regex("\\p{IsArabic}")

    /** Inside a word, so "القرآن", "للقرآن", "alquran", "quranic" all count. */
    private val Roots = listOf("قران", "quran", "koran", "coran")
    /** "Qur'an", "Kur'an": the apostrophe splits the word. */
    private val SplitWords = Regex("(^| )(qur|kur) an( |$)")

    /** No accents or Arabic marks (آ, أ and إ are ا), lowercase, anything but letters and digits a space. */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKD).lowercase()
            .replace(Marks, "")
            .replace('ٱ', 'ا')
            .replace(NotWord, " ")
            .trim()

    fun isQuran(name: String, tags: String): Boolean {
        val text = normalize("$name $tags")
        return Roots.any { it in text } || SplitWords.containsMatchIn(text)
    }

    fun isQuran(entry: JSONObject): Boolean = isQuran(entry.optString("name"), entry.optString("tags"))

    private fun arabic(entry: JSONObject) =
        "arabic" in entry.optString("language").lowercase() || Arabic.containsMatchIn(entry.optString("name"))

    private fun egyptian(entry: JSONObject) = entry.optString("countrycode").equals("EG", ignoreCase = true)

    /** The best first: working, Egyptian, Arabic, then votes and plays. */
    private fun order(egyptian: (JSONObject) -> Boolean): Comparator<JSONObject> =
        compareByDescending<JSONObject> { it.optInt("lastcheckok", 1) }
            .thenByDescending { egyptian(it) }
            .thenByDescending { arabic(it) }
            .thenByDescending { it.optInt("votes") }
            .thenByDescending { it.optInt("clickcount") }

    /** The group's entries from Egypt's list (all of them Egyptian) and the tagged list, best first. */
    fun pick(egypt: List<JSONObject>, tagged: List<JSONObject>): List<JSONObject> {
        val local = egypt.filter(::isQuran)
        // JSONObject has no equals of its own: the very entries of Egypt's list
        val fromEgypt = local.toHashSet()
        return (local + tagged).sortedWith(order { it in fromEgypt || egyptian(it) })
    }
}

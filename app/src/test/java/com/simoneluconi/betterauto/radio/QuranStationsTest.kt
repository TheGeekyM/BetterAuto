package com.simoneluconi.betterauto.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuranStationsTest {
    /** Egypt's list as radio-browser answers bycountrycodeexact/EG (trimmed). */
    private val egypt = """[
      {"stationuuid":"eg-nogoum","name":"Nogoum FM","url_resolved":"https://a","votes":500,"lastcheckok":1,"tags":"pop,arabic","countrycode":"EG","language":"arabic"},
      {"stationuuid":"eg-quran","name":"إذاعة القرآن الكريم من القاهرة","url_resolved":"https://b","votes":120,"lastcheckok":1,"tags":"","countrycode":"EG","language":"arabic"},
      {"stationuuid":"eg-holy","name":"Egypt Holy Quran Radio","url_resolved":"https://c","votes":40,"lastcheckok":1,"tags":"","countrycode":"EG"},
      {"stationuuid":"eg-tagged","name":"Radio Masr Islamic","url_resolved":"https://d","votes":10,"lastcheckok":1,"tags":"islam,koran","countrycode":"EG"},
      {"stationuuid":"eg-mega","name":"Mega FM","url_resolved":"https://e","votes":300,"lastcheckok":1,"tags":"","countrycode":"EG"},
      {"stationuuid":"eg-dead","name":"Qur'an Radio Alex","url_resolved":"https://f","votes":999,"lastcheckok":0,"tags":"","countrycode":"EG"}
    ]"""

    /** The "quran" tag, as bytagexact/quran answers (trimmed): one is Egypt's own again, one has the same name. */
    private val tagged = """[
      {"stationuuid":"sa-mishary","name":"Mishary Alafasy","url_resolved":"https://g","votes":900,"clickcount":50,"lastcheckok":1,"tags":"quran","countrycode":"KW","language":"arabic"},
      {"stationuuid":"en-quran","name":"Quran in English","url_resolved":"https://h","votes":2000,"lastcheckok":1,"tags":"quran","countrycode":"GB","language":"english"},
      {"stationuuid":"eg-quran","name":"إذاعة القرآن الكريم من القاهرة","url_resolved":"https://b","votes":120,"lastcheckok":1,"tags":"quran","countrycode":"EG","language":"arabic"},
      {"stationuuid":"other-holy","name":"egypt holy quran radio","url_resolved":"https://i","votes":5,"lastcheckok":1,"tags":"quran","countrycode":"US"},
      {"stationuuid":"sa-basit","name":"عبد الباسط عبد الصمد","url_resolved":"https://j","votes":300,"clickcount":900,"lastcheckok":1,"tags":"quran","countrycode":"SA"},
      {"stationuuid":"no-url","name":"Broken","url_resolved":"","url":"","votes":5000,"lastcheckok":1,"tags":"quran"}
    ]"""

    @Test
    fun keywordsInNameOrTags() {
        assertTrue(QuranStations.isQuran("إذاعة القرآن الكريم", ""))
        assertTrue(QuranStations.isQuran("قرآن كريم", ""))
        assertTrue(QuranStations.isQuran("للقران", ""))
        assertTrue(QuranStations.isQuran("Holy Quran Radio", ""))
        assertTrue(QuranStations.isQuran("Radio", "islam,koran"))
        assertTrue(QuranStations.isQuran("Qur'an 24/7", ""))
        assertTrue(QuranStations.isQuran("AlQuranAlKareem", ""))
        assertFalse(QuranStations.isQuran("Nogoum FM", "pop,arabic"))
        assertFalse(QuranStations.isQuran("Radio Masr", "news,talk"))
    }

    @Test
    fun quranGroupFirstEgyptianThenArabicThenVotes() {
        val list = Radio.groups(egypt, tagged)
        val quran = list.filter { it.quran }
        assertEquals(
            listOf("eg-quran", "eg-holy", "eg-tagged", "sa-mishary", "sa-basit", "en-quran", "eg-dead"),
            quran.map { it.id },
        )
        // The whole Quran group before the rest, which keeps Egypt's order (most voted, working first)
        assertEquals(quran, list.take(quran.size))
        assertEquals(listOf("eg-nogoum", "eg-mega"), list.drop(quran.size).map { it.id })
    }

    @Test
    fun eachStationOnce() {
        val list = Radio.groups(egypt, tagged)
        assertEquals(list.size, list.map { it.id }.toSet().size)
        assertEquals(list.size, list.map { it.name.lowercase() }.toSet().size)
        assertFalse(list.any { it.id == "other-holy" || it.id == "no-url" })
    }

    @Test
    fun oneListMissingKeepsTheOther() {
        assertEquals(listOf("eg-quran", "eg-holy", "eg-tagged", "eg-dead"), Radio.groups(egypt, null).filter { it.quran }.map { it.id })
        assertEquals(listOf("eg-quran", "eg-holy", "eg-tagged", "eg-dead", "eg-nogoum", "eg-mega"), Radio.groups(egypt, "not json").map { it.id })
        // Egypt's own Quran radio leads the tagged list too, by its country
        assertEquals(listOf("eg-quran", "sa-mishary", "sa-basit"), Radio.groups(null, tagged).take(3).map { it.id })
        assertTrue(Radio.groups(null, null).isEmpty())
    }
}

package com.simoneluconi.betterauto.radio

import org.junit.Assert.assertEquals
import org.junit.Test

class RadioTest {
    @Test
    fun oneStationPerNameWorkingAndMostVotedFirst() {
        val json = """[
          {"stationuuid":"a","name":"Nogoum FM","url_resolved":"https://a","votes":5,"lastcheckok":1,"tags":"pop,arabic"},
          {"stationuuid":"b","name":"Nile FM","url":"http://b","url_resolved":"","votes":90,"lastcheckok":0,"tags":""},
          {"stationuuid":"c","name":"nogoum  fm ","url_resolved":"https://c","votes":50,"lastcheckok":1,"tags":""},
          {"stationuuid":"d","name":"No address","url_resolved":"","url":"","votes":99,"lastcheckok":1}
        ]"""
        val list = Radio.parse(json)
        assertEquals(listOf("c", "b"), list.map { it.id })
        assertEquals("http://b", list[1].url)
        assertEquals("nogoum fm", list[0].name)
    }

    @Test
    fun theFrequencyComesFromTheName() {
        fun f(name: String) = Station("x", name, "u", "").frequency
        assertEquals("88.2", f("Radio Hits 88.2 Cairo"))
        assertEquals("87.8", f("87.8 Mix FM"))
        assertEquals("100.6", f("Nile FM 100,6"))
        assertEquals(null, f("Nogoum Mix 320"))
        assertEquals(null, f("Radio 9090"))
    }

    @Test
    fun filtersPickByFavouritesAndTags() {
        val pop = Station("a", "Nogoum", "u", "pop · arabic")
        val sport = Station("b", "On Sport FM", "u", "")
        val quran = Station("c", "Quran", "u", "music", quran = true)
        assertEquals(listOf(pop), listOf(pop, sport, quran).filter { RadioFilter.MUSIC.matches(it, emptySet()) })
        assertEquals(listOf(sport), listOf(pop, sport, quran).filter { RadioFilter.SPORTS.matches(it, emptySet()) })
        assertEquals(listOf(quran), listOf(pop, sport, quran).filter { RadioFilter.FAVORITES.matches(it, setOf("c")) })
    }
}

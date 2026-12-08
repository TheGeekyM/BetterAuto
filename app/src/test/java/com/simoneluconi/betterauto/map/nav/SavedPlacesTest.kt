package com.simoneluconi.betterauto.map.nav

import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.voice.CommandParser
import com.simoneluconi.betterauto.voice.VoiceCommand
import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudTools
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Saved home and work: what names them, where they lead, what "this" is, and the phrases that save them. */
class SavedPlacesTest {
    // Made-up places
    private val flat = Destination("Palm Street 4", "Palm Street 4, Springfield", 30.000, 31.000)
    private val office = Destination("Acme Tower", null, 30.100, 31.100)
    private val gym = Destination("Gym", null, 30.200, 31.200)
    private val casa = Destination("Casa", null, 30.300, 31.300)

    @After
    fun forget() = SavedPlace.entries.forEach(Destinations::forget)

    @Test
    fun theWordsForHomeAndWork() {
        for (q in listOf("البيت", "بيتي", "home", "Home", "casa", "a casa", "المنزل")) assertEquals(q, SavedPlace.HOME, SavedPlaces.kindOf(q))
        for (q in listOf("الشغل", "شغلي", "work", "my work", "lavoro", "al lavoro")) assertEquals(q, SavedPlace.WORK, SavedPlaces.kindOf(q))
        // A place's own name, searched for as such
        for (q in listOf("Homebase Pizza", "مطعم البيت السوري", "workshop", "the office", "ufficio", "المكتب", "الشركة", "house", ""))
            assertNull(q, SavedPlaces.kindOf(q))
    }

    @Test
    fun savedFirstThenTheGuesses() {
        val smart = Destination("Our house", null, 29.9, 31.1)
        assertEquals(flat, SavedPlaces.pick(SavedPlace.HOME, flat, smart, listOf(casa)))
        assertEquals(smart, SavedPlaces.pick(SavedPlace.HOME, null, smart, listOf(casa)))
        assertEquals(casa, SavedPlaces.pick(SavedPlace.HOME, null, null, listOf(gym, casa)))
        // The smart home is no workplace
        assertNull(SavedPlaces.pick(SavedPlace.WORK, null, smart, listOf(gym, casa)))
        assertEquals(office, SavedPlaces.pick(SavedPlace.WORK, office, smart, listOf(gym)))
    }

    @Test
    fun whatThisIs() {
        // During a trip (the arrival card too): its destination
        assertEquals(office, SavedPlaces.target(listOf(gym, office), listOf(flat), 30.0 to 31.0, "Home"))
        // No trip, standing at a recent place (just arrived): that place, by its own name
        assertEquals(flat, SavedPlaces.target(emptyList(), listOf(gym, flat), 30.001 to 31.001, "Home"))
        // Anywhere else: the position itself
        val here = SavedPlaces.target(emptyList(), listOf(gym, flat), 30.05 to 31.05, "Home")
        assertEquals(Destination("Home", null, 30.05, 31.05), here)
        // Nowhere known
        assertNull(SavedPlaces.target(emptyList(), listOf(flat), null, "Home"))
    }

    @Test
    fun theStoreKeepsOneOfEach() {
        Destinations.save(SavedPlace.HOME, flat)
        Destinations.save(SavedPlace.WORK, office)
        Destinations.save(SavedPlace.HOME, casa)
        assertEquals(mapOf(SavedPlace.HOME to casa, SavedPlace.WORK to office), Destinations.saved.value)
        assertEquals(SavedPlace.WORK, Destinations.savedAs(office.copy(name = "Acme", latitude = 30.1001)))
        assertNull(Destinations.savedAs(gym))
        Destinations.forget(SavedPlace.WORK)
        assertEquals(mapOf(SavedPlace.HOME to casa), Destinations.saved.value)
        // Kept as a one-place list in the recents' own format
        assertEquals(listOf(flat), Destinations.decode(Destinations.encode(listOf(flat))))
    }

    private val parser = CommandParser(listOf("Sam Fox", "ماما"))
    private fun save(kind: SavedPlace) = VoiceCommand.SavePlace(kind)

    @Test
    fun thePhrasesThatSave() {
        for (t in listOf("البيت ده", "ده البيت", "خلي ده البيت", "هنا البيت", "سجّل المكان ده كالبيت", "اعتبري ده البيت", "بيتي هنا",
            "set this as home", "set this as my home", "save this place as home", "make here my home", "this is my home",
            "save as home", "set home here", "salva come casa", "imposta questo posto come casa", "questa è casa mia"))
            assertEquals(t, save(SavedPlace.HOME), parser.parse(t))
        for (t in listOf("خلي ده الشغل", "الشغل ده", "ده الشغل", "خلي المكان ده المكتب", "سجل ده كالشغل", "خلّي هنا الشغل",
            "set this as work", "save this as my office", "mark the destination as work", "this is work", "salva come lavoro"))
            assertEquals(t, save(SavedPlace.WORK), parser.parse(t))
    }

    @Test
    fun phrasesThatOnlyLookLikeThem() {
        assertEquals(VoiceCommand.Navigate("البيت"), parser.parse("روحني البيت"))
        assertEquals(VoiceCommand.Navigate("البيت"), parser.parse("وديني البيت"))
        assertEquals(VoiceCommand.Navigate("الشغل"), parser.parse("روحني الشغل"))
        assertEquals(VoiceCommand.Navigate("home"), parser.parse("take me home"))
        assertEquals(VoiceCommand.Navigate("work"), parser.parse("take me to work"))
        assertEquals(VoiceCommand.Open(Section.HOME), parser.parse("home"))
        assertTrue(parser.parse("call Sam home") is VoiceCommand.Call)
        // "شغّل ده" is "play this", not "this is work"
        assertTrue(parser.parse("شغل ده") !is VoiceCommand.SavePlace)
        for (t in listOf("البيت", "الشغل", "this is great", "set a timer", "save this song"))
            assertTrue(t, parser.parse(t) !is VoiceCommand.SavePlace)
        // Loose forms that a passenger's remark could be
        for (t in listOf("it's home", "the place is work", "home is where the heart is"))
            assertTrue(t, parser.parse(t) !is VoiceCommand.SavePlace)
    }

    @Test
    fun theOnlineToolSavesToo() {
        fun r(vararg input: Pair<String, Any?>) = CloudTools.result("navigate", mapOf(*input)) { _, _ -> null }
        assertEquals(CloudResult.Command(save(SavedPlace.HOME)), r("save_as" to "home"))
        assertEquals(CloudResult.Command(save(SavedPlace.WORK)), r("save_as" to "work"))
        assertEquals(CloudResult.Command(VoiceCommand.Navigate("home")), r("place" to "home"))
        assertEquals(CloudResult.NotUnderstood, r("save_as" to "gym"))
    }
}

package com.simoneluconi.betterauto.voice

import com.simoneluconi.betterauto.voice.cloud.CloudResult
import com.simoneluconi.betterauto.voice.cloud.CloudTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class QuranRadioCommandTest {
    private val parser = CommandParser(listOf("Ahmed Ali"))

    @Test
    fun quranRadioByVoice() {
        listOf(
            "شغّلي إذاعة القرآن", "شغلي اذاعة القران الكريم", "شغل إذاعة القرآن الكريم لو سمحتي", "افتحي إذاعة القرآن",
            "إذاعة القرآن الكريم", "play the quran radio", "quran radio", "metti radio corano", "open the koran station",
        ).forEach { assertEquals(it, VoiceCommand.QuranRadio, parser.parse(it)) }
    }

    @Test
    fun suraOrReciterStaysMusicAndPlacesStayPlaces() {
        assertEquals(VoiceCommand.Play("سورة الكهف"), parser.parse("شغل سورة الكهف"))
        // No radio word: a search, as before
        assertEquals(VoiceCommand.Play("القران الكريم"), parser.parse("شغل القرآن الكريم"))
        assertNotEquals(VoiceCommand.QuranRadio, parser.parse("شغل القرآن بصوت عبد الباسط"))
        assertNotEquals(VoiceCommand.QuranRadio, parser.parse("take me to the quran radio"))
        assertEquals(VoiceCommand.Play("amr diab"), parser.parse("play amr diab"))
    }

    @Test
    fun onlineAssistantToo() {
        assertEquals(CloudResult.Command(VoiceCommand.QuranRadio), CloudTools.result("media", mapOf("action" to "quran_radio")) { _, _ -> null })
    }
}

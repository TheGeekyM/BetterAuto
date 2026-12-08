package com.simoneluconi.betterauto.voice

import com.simoneluconi.betterauto.voice.cloud.Brain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Calls by voice to names spelled loosely: other scripts, emoji, extra words, slips; never a wrong silent call. */
class ContactMatchTest {
    private fun call(vararg candidates: String, exact: Boolean = true) = VoiceCommand.Call(candidates.toList(), null, exact)

    @Test
    fun `a name saved with an emoji is found as said`() {
        val parser = CommandParser(listOf("Yorty ❤️", "Mario Rossi"))
        assertEquals(call("Yorty ❤️"), parser.parse("call yorty"))
        assertEquals(call("Yorty ❤️"), parser.parse("call Yorty please"))
        assertEquals(call("Yorty ❤️"), parser.parse("please call yorty now"))
        assertEquals(call("Yorty ❤️"), parser.callCommand("Yorty", null))
        assertEquals(call("Yorty ❤️"), parser.callCommand("Yorty ❤️", null))
    }

    @Test
    fun `arabic letters find a name saved in latin ones`() {
        val parser = CommandParser(listOf("Yorty ❤️", "Mario Rossi"))
        // The Arabic recognizer writes the English "call" too
        assertEquals(call("Yorty ❤️"), parser.parse("كول يورتي"))
        assertEquals(call("Yorty ❤️"), parser.parse("كلم يورتي"))
        assertEquals(call("Yorty ❤️"), parser.parse("كلمي يورتى"))
        // "بيورتي": the "by" sticks to the name
        assertEquals(call("Yorty ❤️"), parser.parse("اتصل بيورتي"))
        assertEquals(call("Yorty ❤️"), parser.parse("اتصلي بيورتي"))
        // Claude may hand back the name as heard rather than as listed
        assertEquals(call("Yorty ❤️"), parser.callCommand("يورتي", null))
        // A name that starts with ب keeps it when that names someone
        assertEquals(call("بسمة"), CommandParser(listOf("بسمة", "سمر")).parse("اتصل بسمة"))
        assertEquals(call("Basma", exact = false), CommandParser(listOf("Basma")).parse("اتصل ببسمة"))
        assertEquals(CommandParser.Miss.ContactNotFound("فلان"), parser.miss("كول فلان"))
    }

    @Test
    fun `latin letters find a name saved in arabic ones`() {
        val parser = CommandParser(listOf("أحمد", "Mario Rossi"))
        // Found, but short vowels are not written in Arabic: a guess to confirm
        assertEquals(call("أحمد", exact = false), parser.parse("call ahmed"))
        assertEquals(call("أحمد", exact = false), parser.callCommand("Ahmed", null))
        assertEquals(call("يورتي"), CommandParser(listOf("يورتي")).parse("call yorty"))
    }

    @Test
    fun `arabic spellings of the same letters are one`() {
        assertEquals(call("يورتى"), CommandParser(listOf("يورتى")).parse("كلم يورتي"))
        assertEquals(call("فاطمة"), CommandParser(listOf("فاطمة")).parse("كلم فاطمه"))
    }

    @Test
    fun `symbols and other words in the saved name`() {
        val parser = CommandParser(listOf("Yorty 💙 Work", "Dr. Ahmed (Cairo)", "Mario Rossi"))
        assertEquals(call("Yorty 💙 Work"), parser.parse("call yorty"))
        assertEquals(call("Dr. Ahmed (Cairo)"), parser.parse("call ahmed"))
        assertEquals(call("Yorty 💙 Work"), parser.parse("كلم يورتي"))
        // Letters in a fancy font are letters
        assertEquals(call("𝒀𝒐𝒓𝒕𝒚 ❤️"), CommandParser(listOf("𝒀𝒐𝒓𝒕𝒚 ❤️")).parse("call yorty"))
    }

    @Test
    fun `the whole name beats one with more words`() {
        val parser = CommandParser(listOf("Yorty ❤️", "Yorty 💙 Work"))
        assertEquals(call("Yorty ❤️"), parser.parse("call yorty"))
        assertEquals(call("Yorty ❤️"), parser.parse("كلم يورتي"))
    }

    @Test
    fun `slips and nicknames are found as guesses`() {
        assertEquals(call("Yortyy", exact = false), CommandParser(listOf("Yortyy", "Mario Rossi")).parse("call yorty"))
        assertEquals(call("Yorti", exact = false), CommandParser(listOf("Yorti", "Mario Rossi")).parse("call yorty"))
        assertEquals(call("Alexandra", exact = false), CommandParser(listOf("Alexandra", "Mario Rossi")).parse("call alex"))
    }

    @Test
    fun `names that sound alike in arabic letters are told apart or offered`() {
        // Consonants alike, vowels not: no match rather than the wrong person
        assertNull(CommandParser(listOf("Mahmoud")).parse("كلم محمد"))
        assertNull(CommandParser(listOf("محمد")).parse("call mahmoud"))
        assertNull(CommandParser(listOf("Hussein")).parse("كلم حسن"))
        val both = CommandParser(listOf("Hassan", "Hussein"))
        assertEquals(call("Hassan", exact = false), both.parse("كلم حسن"))
        assertEquals(call("Hussein", exact = false), both.parse("كلم حسين"))
        // "عمر" is Omar or Amr: both offered, and a lone one only as a guess
        assertEquals(setOf("Omar", "Amr"), (CommandParser(listOf("Omar", "Amr")).parse("كلم عمر") as VoiceCommand.Call).candidates.toSet())
        assertEquals(call("Amr", exact = false), CommandParser(listOf("Amr")).parse("كلم عمر"))
        // Two people spelled alike: the driver chooses
        assertEquals(setOf("Yorty", "Yorti"), (CommandParser(listOf("Yorty", "Yorti")).parse("call yorty") as VoiceCommand.Call).candidates.toSet())
    }

    @Test
    fun `only a sure name takes the fast path`() {
        val parser = CommandParser(listOf("Yorty ❤️", "أحمد"))
        assertTrue(Brain.fastPath(parser.parse("كلم يورتي"), emptyList()))
        assertFalse(Brain.fastPath(parser.parse("call ahmed"), emptyList()))
    }

    @Test
    fun `two thousand contacts are matched quickly`() {
        val letters = "bcdfghklmnprstvz"
        val names = (0 until 2000).map { i -> "N${letters[i % 16]}a${letters[i / 16 % 16]}o ${letters[i / 256]}eri" } + "Yorty ❤️"
        val parser = CommandParser(names)
        val start = System.nanoTime()
        repeat(20) { assertEquals(call("Yorty ❤️"), parser.parse("كلم يورتي")) }
        val ms = (System.nanoTime() - start) / 1_000_000 / 20
        assertTrue("$ms ms per parse", ms < 100)
    }
}

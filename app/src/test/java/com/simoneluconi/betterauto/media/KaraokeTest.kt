package com.simoneluconi.betterauto.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeTest {
    @Test
    fun wordTimesLeaveTheTextAndMarkEachWord() {
        val lines = Lyrics.parseSynced("[00:10.00]<00:10.00>Hello <00:10.50>big <00:11.00>world<00:12.00>\n[00:13.00]next line")
        val first = lines[0]
        assertEquals("Hello big world", first.text)
        assertEquals(listOf(10_000L, 10_500L, 11_000L), first.words.map { it.timeMs })
        assertEquals(listOf("Hello", "big", "world"), first.words.map { first.text.substring(it.start, it.end) })
        assertEquals(12_000L, first.endMs)
        // A plain line keeps no words
        assertEquals("next line", lines[1].text)
        assertTrue(lines[1].words.isEmpty())
        assertEquals(-1L, lines[1].endMs)
    }

    @Test
    fun wordsBeforeTheFirstTagStartWithTheLine() {
        val line = Lyrics.words("  Ya <00:05.40>habibi ", 5_000)
        assertEquals("Ya habibi", line.text)
        assertEquals(listOf(5_000L, 5_400L), line.words.map { it.timeMs })
        assertEquals("habibi", line.text.substring(line.words[1].start, line.words[1].end))
        assertEquals(-1L, line.endMs)
    }

    @Test
    fun aRepeatedLineMovesItsWordTimesAlong() {
        val lines = Lyrics.parseSynced("[00:01.00][00:31.00]<00:01.00>la <00:01.50>la")
        assertEquals(listOf(1_000L, 31_000L), lines.map { it.timeMs })
        assertEquals(listOf(31_000L, 31_500L), lines[1].words.map { it.timeMs })
    }

    @Test
    fun aLineWithoutWordsFillsEvenlyUntilTheNextLine() {
        val lines = listOf(LyricLine(10_000, "abcdefghij"), LyricLine(14_000, "next"))
        assertEquals(-1, Karaoke.frame(lines, 9_000).current)
        assertEquals(0f, Karaoke.frame(lines, 10_000).sung, 0.001f)
        // Half way to the next line: half the characters
        val half = Karaoke.frame(lines, 12_000)
        assertEquals(0, half.current)
        assertEquals(5f, half.sung, 0.001f)
        assertEquals(0.5f, half.fraction(10), 0.001f)
        assertEquals(1, Karaoke.frame(lines, 14_000).current)
    }

    @Test
    fun aLongBreakDoesNotSlowTheFill() {
        val lines = listOf(LyricLine(0, "intro words"), LyricLine(60_000, "after the solo"))
        assertEquals(Karaoke.MAX_FILL_MS, Karaoke.fillEnd(lines, 0))
        assertEquals("intro words".length.toFloat(), Karaoke.frame(lines, 20_000).sung, 0.001f)
    }

    @Test
    fun theLastLineIsTimedByItsLength() {
        val lines = listOf(LyricLine(0, "a"), LyricLine(5_000, "x".repeat(40)))
        assertEquals(5_000L + 40 * 160L, Karaoke.fillEnd(lines, 1))
        // Short: a few seconds at least
        assertEquals(3_000L, Karaoke.fillEnd(listOf(LyricLine(0, "hi")), 0))
    }

    @Test
    fun wordTimesFillWordByWord() {
        val line = Lyrics.parseSynced("[00:10.00]<00:10.00>Hello <00:11.00>world<00:12.00>").single()
        val lines = listOf(line)
        // Half through "Hello"
        assertEquals(2.5f, Karaoke.frame(lines, 10_500).sung, 0.001f)
        // "Hello" done, "world" just starting: the space is passed when the next word starts
        assertEquals(6f, Karaoke.frame(lines, 11_000).sung, 0.001f)
        assertEquals(8.5f, Karaoke.frame(lines, 11_500).sung, 0.001f)
        assertEquals(11f, Karaoke.frame(lines, 13_000).sung, 0.001f)
    }

    @Test
    fun arabicFillsInReadingOrderFromTheRight() {
        val line = Lyrics.parseSynced("[00:20.00]<00:20.00>يا <00:21.00>حبيبي<00:22.00>").single()
        assertEquals("يا حبيبي", line.text)
        assertTrue(Karaoke.rtl(line.text))
        // The first word in reading order is the one sung first: on screen, the right-hand one
        val sung = Karaoke.frame(listOf(line), 21_000).sung.toInt()
        assertEquals("يا ", line.text.substring(0, sung))
        assertFalse(Karaoke.rtl("Habibi (يا)"))
    }
}

package com.simoneluconi.betterauto.voice.wake

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeMatcherTest {
    private val t = WakeMatcher.threshold(0.5f)
    private val eager = WakeMatcher.threshold(0.75f)

    @Test
    fun `what the grammar recognizer hears for the phrase wakes it`() {
        // The outputs Vosk gave for synthetic "hi batata" on the laptop evaluation
        listOf("hi bata ta", "hey bata ta", "hi but a ta", "hi bata tata", "[unk] hi bata ta",
            "high but a ta", "hey but tata").forEach {
            assertTrue("$it should wake", WakeMatcher.matches(it, t))
        }
        // A syllable lost: only when eager
        listOf("hi tata", "hi bata", "hey bata").forEach {
            assertFalse("$it at the default", WakeMatcher.matches(it, t))
            assertTrue("$it when eager", WakeMatcher.matches(it, eager))
        }
    }

    @Test
    fun `no greeting no score`() {
        listOf("bata ta", "potato", "tata", "but a ta", "[unk] bata ta").forEach {
            assertEquals("$it", 0f, WakeMatcher.score(it), 0f)
        }
    }

    @Test
    fun `a decoy after the greeting does not wake`() {
        listOf("hi potato", "hey banana", "hi better", "hi ta potato").forEach {
            assertFalse("$it should not wake", WakeMatcher.matches(it, eager))
        }
    }

    @Test
    fun `the word on its own wakes as a whole utterance`() {
        // What Vosk gave for synthetic "batata" alone (British and Arabic voices) with the grammar
        listOf("bata ta", "but a ta", "but tata", "bata tata").forEach {
            assertTrue("$it should wake", WakeMatcher.bare(it))
            assertTrue("$it should wake", WakeMatcher.matches(it, WakeMatcher.threshold(0f)))
        }
        assertTrue(WakeMatcher.bare("batata"))
        // With its greeting it is the other path, as before
        listOf("hi batata", "hey batata").forEach {
            assertTrue(it, WakeMatcher.matches(it, t))
            assertFalse(it, WakeMatcher.bare(it))
        }
    }

    @Test
    fun `near words on their own do not wake`() {
        // What Vosk gave for them said alone: "potato" and "banana" land on their decoys, "batman", "better", "data"
        // on a decoy or on "bata", "papa" and "but that" on "but bata", "tomato" on nothing
        listOf("potato", "banana", "batman", "better", "data", "bata", "tata", "ta", "but", "but bata", "bata bata",
            "better ta", "hey ta", "but [unk]", "", "[unk]", "ta ta ta").forEach {
            assertFalse("$it should not wake", WakeMatcher.bare(it))
            assertFalse("$it should not wake", WakeMatcher.matches(it, eager))
        }
    }

    @Test
    fun `the word inside a sentence does not wake`() {
        // Finals Vosk gave for "say batata now", "the batata is good" and a potato sentence
        listOf("[unk] bata ta", "bata ta [unk]", "hey bata [unk]", "[unk] ta but a ta", "a ta but a ta", "bata ta potato",
            "bata ta bata ta", "tata ta hi but a").forEach {
            assertFalse("$it should not wake", WakeMatcher.bare(it))
        }
    }

    @Test
    fun `the lone word needs a final result and quiet around it`() {
        val d = WakeDetector(stable = 2)
        // Never from partials, however long they hold
        repeat(5) { assertFalse(d.feed("bata ta", final = false, threshold = t, alone = true)) }
        assertFalse(d.feed("bata ta", final = true, threshold = t))
        assertFalse(d.feed("bata ta", final = true, threshold = t, alone = false))
        assertTrue(d.feed("bata ta", final = true, threshold = t, alone = true))
        // Quiet around it does not make a near word the word
        assertFalse(d.feed("bata", final = true, threshold = t, alone = true))
        assertFalse(d.feed("potato", final = true, threshold = t, alone = true))
        // The greeting path does not ask for it
        assertTrue(d.feed("hi bata ta", final = true, threshold = t, alone = false))
    }

    /** 2.5 s of reads: [before] then [word] reads of speech, then quiet to the end. */
    private fun surround(before: List<Float>, word: Int, speech: Float = -25f, quiet: Float = -60f): WakeSurround {
        val s = WakeSurround(reads = 25)
        val levels = before + List(word) { speech }
        (levels + List(25 - levels.size) { quiet }).forEach { s.add(it) }
        return s
    }

    @Test
    fun `a word in quiet stands alone`() {
        // 0.7 s of quiet, the word over 7 reads (0.6 s by Vosk's times), 1.1 s of quiet to the final
        assertTrue(surround(List(7) { -60f }, word = 7).alone(600))
        assertTrue(WakeMatcher.bareNearMiss("better") && WakeMatcher.bareNearMiss("bata") && !WakeMatcher.bareNearMiss("bata ta"))
        assertFalse(WakeMatcher.bareNearMiss("hi bata") || WakeMatcher.bareNearMiss("[unk]") || WakeMatcher.bareNearMiss(""))
        // Road noise 20 dB under the voice is still quiet, 8 dB under is not
        assertFalse(surround(List(7) { -33f }, word = 7, quiet = -33f).alone(600))
        assertTrue(surround(List(7) { -45f }, word = 7, quiet = -45f).alone(600))
        // Car noise 12 dB under the voice, rising and falling by 2 dB: the background, not speech
        val car = List(25) { if (it % 2 == 0) -37f else -39f }
        assertTrue(WakeSurround(reads = 25).apply { car.forEachIndexed { i, db -> add(if (i in 7..13) -25f else db) } }.alone(600))
    }

    @Test
    fun `speech or music around the word and it does not stand alone`() {
        // A sentence of which Vosk kept only "bata ta": speech right before the 0.6 s it timed
        assertFalse(surround(List(8) { -27f }, word = 7).alone(600))
        // Someone spoke a second earlier
        assertFalse(surround(listOf(-26f, -26f, -26f) + List(6) { -60f }, word = 7).alone(600))
        // Music as loud as the voice, all along
        assertFalse(surround(List(7) { -28f }, word = 7, quiet = -28f).alone(600))
        // Not enough heard yet (the microphone just opened)
        assertFalse(WakeSurround(reads = 25).apply { repeat(10) { add(if (it in 2..7) -25f else -60f) } }.alone(600))
        assertFalse(WakeSurround().alone(600))
    }

    @Test
    fun `levels come from the samples and reset forgets them`() {
        val s = WakeSurround(reads = 5)
        val quiet = ShortArray(1600)
        val loud = ShortArray(1600) { if (it % 2 == 0) 8000 else -8000 }
        listOf(quiet, quiet, loud, quiet, quiet).forEach { s.add(it, it.size) }
        assertTrue(s.alone(100))
        // The older reads fall out: the last five are now all loud
        repeat(5) { s.add(loud, loud.size) }
        assertFalse(s.alone(100))
        s.reset()
        assertFalse(s.alone(100))
    }

    @Test
    fun `other speech does not wake it`() {
        listOf("", "[unk]", "hi", "hi ta", "hey [unk]", "hi there how are you", "turn the volume up", "hey siri",
            "ta ta ta", "hi a", "hello batata").forEach {
            assertFalse("$it should not wake", WakeMatcher.matches(it, t))
        }
    }

    @Test
    fun `sensitivity moves the threshold`() {
        assertEquals(0.9f, WakeMatcher.threshold(0f), 1e-6f)
        assertEquals(0.5f, WakeMatcher.threshold(1f), 1e-6f)
        assertEquals(0.7f, WakeMatcher.threshold(0.5f), 1e-6f)
        assertTrue(WakeMatcher.threshold(0.6f) < 2f / 3)
        assertTrue(WakeMatcher.matches("hi bata ta", WakeMatcher.threshold(0f)))
        assertFalse(WakeMatcher.matches("hi tata", WakeMatcher.threshold(0f)))
    }

    @Test
    fun `phonetic key folds look-alikes`() {
        assertEquals("batata", WakeMatcher.key("potato"))
        assertEquals("batata", WakeMatcher.key("butata"))
        assertEquals("batata", WakeMatcher.key("batta-ta"))
        assertEquals(1f, WakeMatcher.similarity("batata", "batata"), 0f)
        assertEquals(2f / 3, WakeMatcher.similarity("tata", "batata"), 1e-6f)
    }

    @Test
    fun `a partial must hold, a final counts at once`() {
        val d = WakeDetector(stable = 2)
        assertFalse(d.feed("hi bata ta", final = false, threshold = t))
        assertTrue(d.feed("hi bata ta", final = false, threshold = t))
        assertFalse(WakeDetector().feed("hi tata", final = true, threshold = t))
        d.reset()
        assertFalse(d.feed("hi bata ta", final = false, threshold = t))
        assertFalse(d.feed("hi bat", final = false, threshold = t)) // flickered away
        assertFalse(d.feed("hi bata ta", final = false, threshold = t))
        assertTrue(WakeDetector().feed("hi bata ta", final = true, threshold = t))
        assertFalse(WakeDetector().feed("", final = true, threshold = t))
    }
}

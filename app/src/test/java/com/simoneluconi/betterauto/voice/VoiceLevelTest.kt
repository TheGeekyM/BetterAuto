package com.simoneluconi.betterauto.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class VoiceLevelTest {
    @Test
    fun scaleFromTheNoiseToALoudVoice() {
        // The noise itself (well under the bar for speech) is nothing
        assertEquals(0f, VoiceLevel.of(100.0, 320.0), 0.001f)
        // Ordinary speech, 6 to 14 dB over the bar, reads 0.6 to 1; shouting stays at 1
        assertEquals(0.6f, VoiceLevel.of(320.0 * 2.0, 320.0), 0.01f)
        assertEquals(1f, VoiceLevel.of(320.0 * 6.0, 320.0), 0.001f)
        assertEquals(1f, VoiceLevel.of(32_000.0, 320.0), 0.001f)
        assertEquals(0f, VoiceLevel.of(0.0, 320.0), 0.001f)
    }

    @Test
    fun quickUpSlowerDown() {
        val meter = VoiceLevel(intervalMs = 0)
        var now = 0L
        fun feed(level: Float) = meter.feed(level, now).also { now += 20 }
        val up = feed(1f)!!
        assertTrue("a word shows in the first frame: $up", up > 0.5f)
        repeat(3) { feed(1f) }
        val top = feed(1f)!!
        val down = feed(0f)!!
        assertTrue("a pause lets it down gently: $down", down > top * 0.8f)
        var last = down
        repeat(30) { feed(0f)?.let { last = it } }
        assertTrue("settled: $last", last < 0.05f)
    }

    @Test
    fun aboutThirtyUpdatesASecondAtMost() {
        val meter = VoiceLevel()
        var shown = 0
        // A second of a voice going up and down, 50 frames
        for (i in 0 until 50) if (meter.feed(((sin(i / 3.0) + 1) / 2).toFloat(), i * 20L) != null) shown++
        assertTrue("$shown updates", shown in 20..30)
        // Nothing changes: nothing more to send to the screen
        val still = VoiceLevel()
        assertEquals(0f, still.feed(0f, 0))
        assertNull(still.feed(0f, 1_000))
    }

    @Test
    fun theVadHandsOutEveryFramesLevel() {
        val rate = 16_000
        val random = Random(3)
        val levels = ArrayList<Float>()
        val vad = Vad(rate, 1, 1_000) { levels += it }
        fun sound(ms: Int, amplitude: Double): ByteArray {
            val n = rate * ms / 1000
            val out = ByteArray(n * 2)
            for (i in 0 until n) {
                val v = (amplitude * sin(2 * PI * 200 * i / rate) + (random.nextDouble() * 2 - 1) * 80).toInt().coerceIn(-32768, 32767)
                out[2 * i] = v.toByte()
                out[2 * i + 1] = (v shr 8).toByte()
            }
            return out
        }
        vad.feed(sound(400, 0.0))
        val quiet = levels.toList()
        assertEquals(20, quiet.size)
        assertTrue("quiet ${quiet.max()}", quiet.max() < 0.1f)
        // Over this noise the bar for speech is the VAD's least (300): a voice some 7 dB over it reads about 0.65,
        // not pinned at 1; a loud one (about 17 dB over) is at the top
        levels.clear()
        vad.feed(sound(400, 950.0))
        assertTrue("ordinary speech ${levels.average()}", levels.average() in 0.55..0.8)
        levels.clear()
        vad.feed(sound(400, 3000.0))
        assertTrue("loud speech ${levels.average()}", levels.average() > 0.95)
    }
}

package com.simoneluconi.betterauto.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** [Vad.speechMs]: how long the driver spoke, the drowsy check's answer when no words came through. */
class VadSpeechTest {
    private val rate = 16_000
    private val random = Random(2)

    private fun sound(ms: Int, amplitude: Double, noise: Double = 80.0): ByteArray {
        val n = rate * ms / 1000
        val out = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = (amplitude * sin(2 * PI * 200 * i / rate) + (random.nextDouble() * 2 - 1) * noise).toInt().coerceIn(-32768, 32767)
            out[2 * i] = v.toByte()
            out[2 * i + 1] = (v shr 8).toByte()
        }
        return out
    }

    @Test
    fun silenceIsNoSpeech() {
        val vad = Vad(rate, 1, silenceMs = 1_000)
        vad.feed(sound(3_000, 0.0))
        assertEquals(0L, vad.speechMs)
    }

    @Test
    fun aShortWordAndASentenceWithAPause() {
        val vad = Vad(rate, 1, silenceMs = 1_000)
        vad.feed(sound(500, 0.0))
        vad.feed(sound(600, 4_000.0))
        assertTrue(vad.speechMs in 560L..620L)
        // A pause inside the sentence counts, the silence after it does not
        vad.feed(sound(300, 0.0))
        vad.feed(sound(400, 4_000.0))
        vad.feed(sound(1_200, 0.0))
        assertTrue(vad.speechMs in 1_260L..1_320L)
    }
}

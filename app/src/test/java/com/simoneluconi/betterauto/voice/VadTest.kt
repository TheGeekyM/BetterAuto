package com.simoneluconi.betterauto.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class VadTest {
    private val rate = 16_000
    private val random = Random(1)

    /** [ms] of a 200 Hz tone at [amplitude] over noise at [noise], as 16-bit little-endian PCM. */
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
    fun aPauseMidSentenceDoesNotEndIt() {
        val vad = Vad(rate, 1, silenceMs = 1_300)
        val events = vad.feed(sound(500, 0.0)) + vad.feed(sound(800, 4000.0)) + vad.feed(sound(900, 0.0)) +
            vad.feed(sound(700, 4000.0)) + vad.feed(sound(1_000, 0.0))
        assertEquals(listOf(Vad.Event.SPEECH), events)
        assertEquals(listOf(Vad.Event.END), vad.feed(sound(400, 0.0)))
    }

    @Test
    fun roadNoiseAloneIsNotSpeech() {
        val vad = Vad(rate, 1, silenceMs = 1_300)
        // Loud, steady noise: the floor rises with it
        assertTrue(vad.feed(sound(4_000, 0.0, noise = 2_000.0)).isEmpty())
        // A voice over that noise still counts
        assertEquals(listOf(Vad.Event.SPEECH), vad.feed(sound(600, 9_000.0, noise = 2_000.0)))
    }

    /** Frames of 20 ms, each a tone whose whole frame (with the noise) has about [rms]; noise alone for 0. */
    private fun frames(noise: Double, vararg rms: Double): ByteArray {
        val noiseAmp = noise * kotlin.math.sqrt(3.0)
        return rms.map { r ->
            val tone = if (r <= noise) 0.0 else kotlin.math.sqrt(r * r - noise * noise) * kotlin.math.sqrt(2.0)
            sound(20, tone, noiseAmp)
        }.reduce(ByteArray::plus)
    }

    @Test
    fun aQuietVoiceOnTheCarMicrophoneIsHeard() {
        // The Geely's microphone: the voice only some 9 dB over the noise at its loudest, 5 dB between, with a dip
        // inside a syllable and short gaps. The phone's bar (10 dB over the noise) never heard it
        val noise = 250.0
        val hi = noise * 2.9
        val lo = noise * 1.8
        val cycle = doubleArrayOf(hi, hi, lo, hi, hi, lo, lo, lo, noise, noise)
        val sentence = (0 until 15).map { frames(noise, *cycle) }.reduce(ByteArray::plus)
        val phone = Vad(rate, 1, silenceMs = 1_000)
        assertTrue(phone.feed(frames(noise, *DoubleArray(50) { noise })).isEmpty())
        assertTrue(phone.feed(sentence).isEmpty())

        val car = Vad(rate, 1, silenceMs = 1_000, mic = Vad.Mic.CAR)
        assertTrue(car.feed(frames(noise, *DoubleArray(50) { noise })).isEmpty())
        // Heard within the first syllable (a dip inside it does not reset the start), and not ended in its gaps
        assertEquals(listOf(Vad.Event.SPEECH), car.feed(frames(noise, *cycle)))
        assertTrue(car.feed(sentence).isEmpty())
        assertTrue("${car.speechMs}", car.speechMs > 3_000)
        assertEquals(listOf(Vad.Event.END), car.feed(frames(noise, *DoubleArray(60) { noise })))
    }

    @Test
    fun aSoftStartDoesNotLiftTheFloorOutOfReach() {
        // "ممكن…" said softly (7 dB over the noise), a breath, then the command 12 dB over it. The floor used to follow
        // the soft words at 0.05 a frame, and the command no longer reached the bar
        val noise = 200.0
        val vad = Vad(rate, 1, silenceMs = 1_000)
        assertTrue(vad.feed(frames(noise, *DoubleArray(50) { noise })).isEmpty())
        assertTrue(vad.feed(frames(noise, *DoubleArray(30) { noise * 2.2 })).isEmpty())
        assertTrue(vad.feed(frames(noise, *DoubleArray(7) { noise })).isEmpty())
        assertEquals(listOf(Vad.Event.SPEECH), vad.feed(frames(noise, *DoubleArray(10) { noise * 4.0 })))
    }

    @Test
    fun aBumpIsStillNoSpeech() {
        val noise = 200.0
        val vad = Vad(rate, 1, silenceMs = 1_000, mic = Vad.Mic.CAR)
        vad.feed(frames(noise, *DoubleArray(50) { noise }))
        // Two loud frames, then noise; then three loud frames scattered over 120 ms
        val bump = doubleArrayOf(noise * 6, noise * 6, noise, noise, noise, noise, noise * 6, noise, noise * 6, noise, noise * 6, noise)
        assertTrue(vad.feed(frames(noise, *bump)).isEmpty())
        assertEquals(false, vad.speaking)
    }

    /** Road noise around [base] as a moving car's microphone hears it: ±5 dB frame to frame, a slow drift, bumps. */
    private class Road(seed: Long, private val base: Double) {
        private val r = java.util.Random(seed)
        private var drift = 0.0
        fun next(bumps: Boolean = true): Double {
            drift += (r.nextGaussian() * 1.5 - drift) * 0.1
            if (bumps && r.nextDouble() < 0.015) return base * 4
            return base * Math.pow(10.0, ((r.nextDouble() * 10 - 5) + drift) / 20)
        }
    }

    private fun feedEach(vad: Vad, rms: List<Double>): List<Pair<Vad.Event, Int>> =
        rms.withIndex().flatMap { (i, r) -> vad.feed(frames(r, r)).map { it to i } }

    @Test
    fun aMovingCarsNoiseOnTheCarMicrophone() {
        val base = 250.0
        var falseStarts = 0
        for (seed in 1L..20L) {
            // Ten seconds of road alone: no speech (one false start in twenty drives at most)
            val road = Road(seed, base)
            val idle = Vad(rate, 1, silenceMs = 1_000, mic = Vad.Mic.CAR)
            if (feedEach(idle, List(500) { road.next() }).isNotEmpty()) falseStarts++

            // A sentence over it, then the road: the end comes about a second after the last word, bumps or not
            val talk = Vad(rate, 1, silenceMs = 1_000, mic = Vad.Mic.CAR)
            val hi = base * 2.9
            val lo = base * 1.8
            val sentence = (0 until 10).flatMap { listOf(hi, hi, lo, hi, hi, lo, lo, lo, road.next(false), road.next(false)) }
            val events = feedEach(talk, List(100) { road.next() } + sentence + List(150) { road.next() })
            assertEquals("seed $seed: $events", Vad.Event.SPEECH, events.firstOrNull()?.first)
            val end = events.firstOrNull { it.first == Vad.Event.END }
            assertTrue("seed $seed: $events", end != null && (end.second - 100 - sentence.size) * 20 <= 2_000)

            // A false start (a door, a cough): over again soon, not held open by the bumps after it
            val bump = Vad(rate, 1, silenceMs = 1_000, mic = Vad.Mic.CAR)
            val after = feedEach(bump, List(100) { road.next() } + List(6) { base * 6 } + List(150) { road.next() })
            val over = after.firstOrNull { it.first == Vad.Event.END }
            assertTrue("seed $seed: $after", over != null && (over.second - 106) * 20 <= 2_500)
        }
        assertTrue("$falseStarts false starts", falseStarts <= 1)
    }

    @Test
    fun theLevelsAreLoggedInDbfs() {
        val vad = Vad(rate, 1, silenceMs = 1_000, mic = Vad.Mic.CAR)
        vad.feed(frames(328.0, *DoubleArray(50) { 328.0 }))
        // 328 is -40 dBFS; the car's bar 8 dB over it
        val levels = vad.levels()
        assertTrue(levels, Regex("noise -4[01] dBFS, bar -3[23] dBFS, loudest -[34]\\d dBFS").matches(levels))
    }

    @Test
    fun stereoFramesWork() {
        val vad = Vad(48_000, 2, silenceMs = 500)
        // Mono samples at 16 kHz read as stereo at 48 kHz: the same 20 ms frames by count, loud is loud
        assertEquals(listOf(Vad.Event.SPEECH), vad.feed(sound(1_000, 0.0)) + vad.feed(sound(1_000, 5000.0)))
    }
}

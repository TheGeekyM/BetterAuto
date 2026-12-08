package com.simoneluconi.betterauto.voice

import kotlin.math.abs
import kotlin.math.log10

/**
 * The listening ring's level, from our own microphone audio (the recognizer's onRmsChanged does not come when it is
 * fed through a pipe, and online there may be no recognizer at all). [Vad] gives one raw level per 20 ms frame
 * ([of]); this smooths it, quick to rise and slower to fall, so a word swells the ring and a pause lets it settle,
 * and hands a value out at most every [intervalMs] (about 30 a second) for the main thread. Pure; one microphone
 * thread at a time.
 */
class VoiceLevel(private val intervalMs: Long = 33L) {
    private var value = 0f
    private var shown = -1f
    private var shownAt = Long.MIN_VALUE / 2

    /** One frame's raw [level] at [now] ms; the smoothed level when one is due (and it moved), else null. */
    fun feed(level: Float, now: Long): Float? {
        value += (level - value) * if (level > value) RISE else FALL
        if (now - shownAt < intervalMs || abs(value - shown) < MIN_CHANGE) return null
        shownAt = now
        shown = value
        return value
    }

    companion object {
        /** Per frame: up in a couple of frames, down over about a sixth of a second. */
        private const val RISE = 0.55f
        private const val FALL = 0.12f
        private const val MIN_CHANGE = 0.01f

        /**
         * A frame of loudness [rms] against the VAD's bar for speech, [threshold] (about 10 dB over the noise, never
         * below a whisper): 0 at [FROM_DB] under the bar (the noise itself), 1 at [TO_DB] over it. Ordinary speech is
         * some 6 to 14 dB over the bar, so it reads 0.6 to 1 in a quiet cabin and a noisy one alike, 1 only when loud.
         */
        fun of(rms: Double, threshold: Double): Float {
            if (rms <= 0.0 || threshold <= 0.0) return 0f
            val db = 20 * log10(rms / threshold)
            return ((db - FROM_DB) / (TO_DB - FROM_DB)).toFloat().coerceIn(0f, 1f)
        }

        private const val FROM_DB = -6.0
        private const val TO_DB = 14.0
    }
}

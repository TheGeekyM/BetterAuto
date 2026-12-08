package com.simoneluconi.betterauto.voice

import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Voice activity detection on the microphone's 16-bit PCM, so that we (not the recognizer, which ends at the first
 * short pause) decide when the driver has finished: speech starts after [START_FRAMES] loud frames out of the last
 * [START_WINDOW] (a syllable's own dip does not reset it), and ends after [silenceMs] without speech. "Loud" is
 * measured against the noise floor, learned from the frames that are not speech, so road noise and a fan raise the
 * bar instead of counting as a voice. [mic] sets how far over the floor a voice must be. [onLevel] gets every frame's
 * loudness against that bar, for the ring on screen (on the caller's thread, so it must be cheap).
 *
 * ponytail: energy against an adaptive floor, no spectral model; loud music in the cabin can read as speech (it
 * only makes the listening last longer, up to the caller's limit). A WebRTC/Silero VAD if that matters.
 */
class Vad(
    sampleRate: Int,
    channels: Int,
    private val silenceMs: Long,
    private val mic: Mic = Mic.PHONE,
    private val onLevel: (Float) -> Unit = {},
) {
    enum class Event { SPEECH, END }

    /**
     * How a microphone hears the driver. The phone's (VOICE_RECOGNITION, close by) gets a voice well over its noise.
     * The car's is far from the mouth and the head unit has already cleaned and levelled it: in the Geely the voice
     * peaked only a few dB over the bar of the phone's settings (the ring at 0.26 to 0.48), and turns where speech
     * was heard only after 12 s or not at all look like a voice under that bar (to be confirmed by [levels] in the
     * log); so a lower bar ([overFloor]) and a lower least loudness ([minSpeech]) for it.
     */
    enum class Mic(val overFloor: Double, val minSpeech: Double) {
        PHONE(3.2, 300.0),          // about 10 dB over the noise; whispering at the dashboard is not a command
        CAR(2.5, 150.0),            // about 8 dB over the noise
    }

    private val frameSamples = sampleRate * channels * FRAME_MS / 1000
    private val pending = ShortArray(frameSamples)
    private var filled = 0
    private var frames = 0
    private var floor = -1.0
    /** The last [START_WINDOW] frames, one bit each (bit 0 the newest): set when loud. */
    private var recent = 0
    private var quietMs = 0L
    var speaking = false
        private set
    var ended = false
        private set
    /** How long the speech heard so far lasted, ms: from its first loud frame to its last (pauses inside counted). */
    @Volatile var speechMs = 0L
        private set
    private var speechFrom = -1
    /** How loud the last frame was against the bar for speech ([VoiceLevel.of]), 0 to 1; also handed to [onLevel] per frame. */
    var level = 0f
        private set
    /** For the log, as RMS of 16-bit samples: the floor when speech began (else now), and the loudest frame. */
    @Volatile private var floorAtSpeech = -1.0
    @Volatile private var loudest = 0.0

    /** Little-endian 16-bit samples; the events this chunk caused, in order (SPEECH once, then END once). */
    fun feed(pcm: ByteArray, length: Int = pcm.size): List<Event> {
        val out = ArrayList<Event>(1)
        var i = 0
        while (i + 1 < length) {
            pending[filled++] = ((pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)).toShort()
            i += 2
            if (filled == frameSamples) {
                filled = 0
                frame()?.let(out::add)
            }
        }
        return out
    }

    private fun frame(): Event? {
        var sum = 0.0
        for (s in pending) sum += s.toDouble() * s
        val rms = sqrt(sum / frameSamples)
        frames++
        if (floor < 0) floor = max(rms, MIN_FLOOR)
        val bar = max(floor * mic.overFloor, mic.minSpeech)
        val loud = rms > bar && frames > WARMUP_FRAMES
        if (frames > WARMUP_FRAMES) loudest = max(loudest, rms)
        level = VoiceLevel.of(rms, bar)
        onLevel(level)
        // The floor is the noise between the words: down to a quieter frame, up quickly only with frames close to it.
        // A softer syllable under the bar must not lift it (at 0.05 a frame, as all frames under the bar once did, a
        // soft start lifts the bar toward the voice's own level), and a sentence must not become "noise"
        floor += (rms - floor) * when {
            rms < floor -> FALL
            speaking || loud -> CREEP
            rms < floor * NOISE_SPREAD -> RISE
            else -> SOFT
        }
        floor = max(floor, MIN_FLOOR)
        if (ended) return null
        recent = ((recent shl 1) or if (loud) 1 else 0) and ((1 shl START_WINDOW) - 1)
        if (!speaking) {
            if (loud && Integer.bitCount(recent) >= START_FRAMES) {
                speaking = true
                floorAtSpeech = floor
                // From the window's first loud frame
                val back = 31 - Integer.numberOfLeadingZeros(recent)
                speechFrom = frames - back
                speechMs = (back + 1L) * FRAME_MS
                return Event.SPEECH
            }
            return null
        }
        // Two loud frames of the last three go on with the sentence: a lone one in the pause after it (a bump on the
        // road) must not hold the listening open up to its limit
        if (loud && Integer.bitCount(recent and 0b111) >= 2) {
            quietMs = 0
            speechMs = (frames - speechFrom + 1L) * FRAME_MS
        } else {
            quietMs += FRAME_MS
            if (quietMs >= silenceMs) {
                ended = true
                return Event.END
            }
        }
        return null
    }

    /** "noise -52 dBFS, bar -44 dBFS, loudest -38 dBFS": what the VAD heard, for the log (levels only, no audio). */
    fun levels(): String {
        val f = if (floorAtSpeech > 0) floorAtSpeech else max(floor, MIN_FLOOR)
        return "noise ${dbfs(f)} dBFS, bar ${dbfs(max(f * mic.overFloor, mic.minSpeech))} dBFS, loudest ${dbfs(loudest)} dBFS"
    }

    private companion object {
        const val FRAME_MS = 20
        const val START_FRAMES = 4          // 80 ms of voice: a click or a bump is not speech
        const val START_WINDOW = 6          // ...within 120 ms
        const val WARMUP_FRAMES = 10        // the first 200 ms only learn the floor
        const val MIN_FLOOR = 30.0
        /**
         * The floor's step per frame toward: a quieter frame; noise (within [NOISE_SPREAD] of it); a louder frame under
         * the bar before any speech (a soft voice, or the noise grown: followed over a few seconds); speech.
         */
        const val FALL = 0.05
        const val RISE = 0.03
        const val SOFT = 0.005
        const val CREEP = 0.001
        const val NOISE_SPREAD = 1.5        // 3.5 dB: above it a frame is a soft voice rather than noise

        fun dbfs(rms: Double): String = if (rms <= 0.0) "-inf" else "%.0f".format(java.util.Locale.ROOT, 20 * log10(rms / 32768.0))
    }
}

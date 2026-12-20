package com.simoneluconi.betterauto.media

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.media.audiofx.Visualizer
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow

/**
 * The loudness of what the phone plays, band by band, for the music page's ring: Android's [Visualizer] on the
 * player's own audio session (players announce it for equalizers: [watchSessions]), else on the output mix (session
 * 0, which hears nothing when the phone sends the music through its spatializer), its spectrum about 20 times a second. Held while a ring is on screen ([acquire]); null
 * [bands] while nobody holds it, or when the phone refuses it (no microphone permission, or the maker blocks it).
 * Only levels: no audio is kept or sent anywhere.
 */
object AudioLevels {
    const val BANDS = 48

    private val _bands = MutableStateFlow<FloatArray?>(null)
    val bands: StateFlow<FloatArray?> = _bands

    private var visualizer: Visualizer? = null
    private var holders = 0
    private var smooth = FloatArray(BANDS)
    private val gain = AutoGain()
    /** The latest audio session a player announced, and the app it came from. */
    @Volatile private var playerSession = 0
    private var appContext: Context? = null

    /**
     * From the app's start: players say "OPEN_AUDIO_EFFECT_CONTROL_SESSION" when a song's audio starts, once, so it is
     * listened for all along. A new session while the ring shows moves the visualizer onto it.
     */
    fun watchSessions(context: Context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
                synchronized(this@AudioLevels) {
                    if (intent.action == AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION) {
                        if (session == playerSession) {
                            playerSession = 0
                            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_SESSION).apply()
                        }
                        return
                    }
                    if (session == 0 || session == playerSession) return
                    playerSession = session
                    // Kept: the player keeps its session while it lives, our app may restart before it says it again
                    c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_SESSION, session).apply()
                    EventLog.log("Audio levels: ${intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)} opened an audio session")
                    if (holders > 0) appContext?.let { stop(); start(it) }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
    }

    /** Starts reading (when the first holder comes); the returned function lets go. */
    @Synchronized
    fun acquire(context: Context): () -> Unit {
        if (holders++ == 0) start(context)
        var released = false
        return {
            synchronized(this) {
                if (!released) {
                    released = true
                    if (--holders == 0) stop()
                }
            }
        }
    }

    private fun start(context: Context) {
        appContext = context
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (playerSession == 0) playerSession = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_SESSION, 0)
        val session = playerSession
        visualizer = runCatching {
            Visualizer(session).apply {
                captureSize = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
                setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, rate: Int) = Unit
                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, rate: Int) {
                        fft ?: return
                        // The car's audio path feeds the ring meanwhile: it hears the real sound
                        if (System.currentTimeMillis() - fedAt < FED_HOLD_MS) return
                        smooth = AudioBands.smooth(smooth, gain.apply(AudioBands.fromFft(fft, BANDS)))
                        _bands.value = smooth
                    }
                }, (Visualizer.getMaxCaptureRate() / 2).coerceAtMost(CAPTURE_MILLIHERTZ), false, true)
                enabled = true
            }
        }.onSuccess { EventLog.log("Audio levels: listening to ${if (session == 0) "the output mix" else "the player's session"}") }
            .onFailure { EventLog.log("Audio levels: the phone refused the visualizer (${it.javaClass.simpleName})") }.getOrNull()
    }

    /**
     * The sound on its way to the car (copy or Shizuku capture), when the ring is on screen: [samples] interleaved
     * floats of [channels]. Better than the visualizer, which may hear nothing; it takes over while sound comes.
     */
    fun feed(samples: FloatArray, count: Int, channels: Int) {
        if (holders == 0) return
        val mono = FloatArray(FFT_SIZE)
        val frames = minOf(count / channels, FFT_SIZE)
        for (f in 0 until frames) { var sum = 0f; for (c in 0 until channels) sum += samples[f * channels + c]; mono[f] = sum / channels }
        fedAt = System.currentTimeMillis()
        smooth = AudioBands.smooth(smooth, gain.apply(AudioBands.fromSamples(mono, BANDS)))
        _bands.value = smooth
    }

    /** [feed] for 16-bit little-endian PCM. */
    fun feed16(pcm: ByteArray, length: Int, channels: Int) {
        if (holders == 0) return
        val count = length / 2
        val samples = FloatArray(count) { i -> ((pcm[2 * i + 1].toInt() shl 8) or (pcm[2 * i].toInt() and 0xFF)) / 32768f }
        feed(samples, count, channels)
    }

    @Volatile private var fedAt = 0L

    private fun stop() {
        visualizer?.runCatching { enabled = false; release() }
        visualizer = null
        smooth = FloatArray(BANDS)
        _bands.value = null
    }

    private const val PREFS = "audio_levels"
    private const val KEY_SESSION = "player_session"
    private const val FFT_SIZE = 1024
    private const val FED_HOLD_MS = 500L

    /** About 20 updates a second (the visualizer counts in millihertz). */
    private const val CAPTURE_MILLIHERTZ = 20_000
}

/**
 * Pure: levels against the recent loudest moment, so a loud song and a quiet talk both fill the range and the bars
 * move with the beat instead of sitting at the top: the peak follows a louder frame at once and sinks slowly
 * ([FALL] a frame), the levels are spread over the [SPAN] under it. Never below [MIN_PEAK]: silence stays dark.
 */
class AutoGain {
    private var peak = MIN_PEAK

    fun apply(levels: FloatArray): FloatArray {
        peak = maxOf(peak * FALL, levels.maxOrNull() ?: 0f, MIN_PEAK)
        val floor = peak - SPAN
        return FloatArray(levels.size) { ((levels[it] - floor) / SPAN).coerceIn(0f, 1f) }
    }

    private companion object {
        const val FALL = 0.995f
        const val SPAN = 0.45f
        const val MIN_PEAK = 0.5f
    }
}

/** Pure: an FFT capture (Visualizer's layout) to loudness bands in 0..1, low notes first. */
object AudioBands {
    /** Bands spread on a log scale from the lowest bin to [TOP_SHARE] of the spectrum (the rest is hiss). */
    fun fromFft(fft: ByteArray, bands: Int): FloatArray {
        val bins = fft.size / 2
        val top = (bins * TOP_SHARE).toInt().coerceAtLeast(bands + 1)
        return FloatArray(bands) { b ->
            val from = (top.toDouble().pow(b.toDouble() / bands)).toInt().coerceIn(1, top - 1)
            val to = (top.toDouble().pow((b + 1).toDouble() / bands)).toInt().coerceIn(from + 1, top)
            var peak = 0.0
            for (k in from until to) peak = maxOf(peak, hypot(fft[2 * k].toDouble(), fft[2 * k + 1].toDouble()))
            // ponytail: a fixed dB window; an automatic gain if quiet songs look flat
            ((20 * log10(peak + 1)) / FULL_DB).toFloat().coerceIn(0f, 1f)
        }
    }

    /**
     * [samples] (mono, a power of two long) to bands: a plain FFT, scaled like the visualizer's bytes so both read
     * alike through [fromFft].
     */
    fun fromSamples(samples: FloatArray, bands: Int): FloatArray {
        val n = samples.size
        val re = DoubleArray(n) { samples[it].toDouble() }
        val im = DoubleArray(n)
        fft(re, im)
        val bytes = ByteArray(n)
        for (k in 0 until n / 2) {
            bytes[2 * k] = (re[k] / n * VISUALIZER_SCALE).coerceIn(-128.0, 127.0).toInt().toByte()
            bytes[2 * k + 1] = (im[k] / n * VISUALIZER_SCALE).coerceIn(-128.0, 127.0).toInt().toByte()
        }
        return fromFft(bytes, bands)
    }

    /** In-place radix-2 FFT. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { re[i] = re[j].also { re[j] = re[i] }; im[i] = im[j].also { im[j] = im[i] } }
        }
        var len = 2
        while (len <= n) {
            val angle = -2 * Math.PI / len
            for (i in 0 until n step len) {
                for (k in 0 until len / 2) {
                    val c = kotlin.math.cos(angle * k); val s = kotlin.math.sin(angle * k)
                    val a = i + k; val b = a + len / 2
                    val tr = re[b] * c - im[b] * s; val ti = re[b] * s + im[b] * c
                    re[b] = re[a] - tr; im[b] = im[a] - ti; re[a] += tr; im[a] += ti
                }
            }
            len = len shl 1
        }
    }

    /** Up at once, down gently, so the bars fall rather than flicker. */
    fun smooth(last: FloatArray, now: FloatArray): FloatArray =
        FloatArray(now.size) { i -> if (now[i] >= last.getOrElse(i) { 0f }) now[i] else last[i] * FALL + now[i] * (1 - FALL) }

    private const val TOP_SHARE = 0.5
    /** A full-scale sine comes out of the visualizer near 128 in its bin: ours scaled to match. */
    private const val VISUALIZER_SCALE = 256.0
    private const val FULL_DB = 42.0
    private const val FALL = 0.8f
}

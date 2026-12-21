package com.simoneluconi.betterauto.voice.wake

import kotlin.math.max
import kotlin.math.min

/**
 * Decides whether a recognizer's text is the wake phrase: "hi batata" ([score]), or "batata" said on its own ([bare]).
 *
 * "batata" is not in the Vosk small English lexicon (a grammar word outside it is dropped), so the recognizer runs
 * with [GRAMMAR]: in-lexicon words that sound alike ("bata", "ta", "tata", "but a ta"). Whatever comes out is
 * folded to a rough phonetic key (vowels merged, p/b and d/t merged) and compared with "batata"; unconstrained
 * text scores the same way ("high but a ta"). The choices below were measured on a laptop evaluation:
 * synthetic takes of the phrase, other speech (English and Arabic) and noise streamed through Vosk as the app does.
 * No real voice, car or music was in it.
 *
 * Pure Kotlin, no Android: unit-tested.
 */
object WakeMatcher {
    /**
     * Vosk grammar: look-alikes of the phrase, [Decoys], and [unk] for everything else. Filler words are left out
     * (they took a sixth of the phrases away for a third of the false wakes).
     */
    const val GRAMMAR = """["hi bata ta", "hey bata ta", "high bata ta", "hi but a ta", "hi tata", "bata ta", "but a ta", "bata", "tata", "ta", "potato", "banana", "batman", "better", "data", "[unk]"]"""

    /**
     * Real words that sound like "batata", in the grammar so that Vosk has them to choose, and never counted: without
     * them a lone "potato" came out as "but a ta" and "banana" as "but tata", the very strings "batata" gives (50
     * false wakes of the lone word on 612 near words said alone, 5 with them, as many takes of the word still heard).
     */
    private val Decoys = setOf("potato", "banana", "batman", "better", "data")

    private val Greetings = setOf("hi", "hey", "high", "hay", "hai", "hii")
    private val Target = key("batata")

    /**
     * 0..1: how much of [text] looks like "hi batata": the best window of up to 3 words right after a greeting,
     * against "batata". Without the greeting it is 0: on the evaluation that cut false wakes 3 to 6 times
     * (Arabic speech is full of "bata ta") and cost almost no detections.
     */
    fun score(text: String): Float {
        val words = text.lowercase().split(Regex("[^a-z\\[\\]]+")).filter { it.isNotEmpty() && it != "[unk]" }
        var best = 0f
        for (i in 1 until words.size) {
            if (words[i - 1] !in Greetings) continue
            for (n in 1..min(3, words.size - i)) {
                val tail = words.subList(i, i + n)
                if (tail.last() in Greetings || tail.last() in Decoys) break
                best = max(best, similarity(key(tail.joinToString("")), Target))
            }
        }
        return best
    }

    /**
     * "batata" without the greeting: [text] must be a whole utterance (a final result) made of the word and nothing
     * else, so anything Vosk heard around it ([unk], a decoy, a greeting, more syllables) rules it out. All three
     * syllables are wanted ("bata ta", "but a ta", "but tata"; one too many, "bata tata", is how many takes come
     * out), exactly and whatever the sensitivity: "bata" or "tata" alone is what "batman", "better" and "data" give. A sentence
     * can still leave such a final behind (Vosk takes the rest for noise): [WakeSurround] is the check on that.
     */
    fun bare(text: String): Boolean {
        val words = text.lowercase().split(Regex("[^a-z\\[\\]]+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.any { it == "[unk]" || it in Decoys || it in Greetings }) return false
        return key(words.joinToString("")) in BareKeys
    }

    /**
     * A final result of one grammar word or decoy that is not the word: where a take of "batata" lands when it
     * misses ("bata" with the last syllable lost, "better" in an American mouth). For the log only.
     */
    fun bareNearMiss(text: String): Boolean = !bare(text) && text.trim().lowercase() in NearMisses

    private val NearMisses = Decoys + setOf("bata", "tata", "but tata ta", "bata bata", "but bata")

    /** [text] as a whole utterance: the phrase with its greeting at [threshold], or the word on its own. */
    fun matches(text: String, threshold: Float): Boolean = score(text) >= threshold || bare(text)

    /** The word, and with a syllable too many; nothing merely close ("but bata" is "papa", "bata bata" is "but that"). */
    private val BareKeys = setOf(Target, key("batatata"))

    /**
     * The sensitivity (0 = strict, 1 = eager) as a score threshold. The default 0.5 gives 0.70: the whole phrase
     * ("hi bata ta", "hi but a ta"). From about 0.6 up (0.66 and below) a lost syllable ("hi tata", "hey bata")
     * wakes it too: on the evaluation that caught 97% of the phrases instead of 67%, but woke 7 times as often on
     * other speech.
     */
    fun threshold(sensitivity: Float): Float = 0.9f - sensitivity.coerceIn(0f, 1f) * 0.4f

    /** A rough phonetic key: letters only, a/e/o/u merged, p→b, d→t, v→b, doubled letters once. */
    internal fun key(s: String): String {
        val out = StringBuilder()
        for (c in s.lowercase()) {
            val k = when (c) {
                'a', 'e', 'o', 'u' -> 'a'
                'y' -> 'i'
                'p', 'v' -> 'b'
                'd' -> 't'
                in 'a'..'z' -> c
                else -> continue
            }
            if (out.isEmpty() || out.last() != k) out.append(k)
        }
        return out.toString()
    }

    /** 1 − edit distance / longer length. */
    internal fun similarity(a: String, b: String): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return 1f - prev[b.length].toFloat() / max(a.length, b.length)
    }
}

/**
 * Recognizer results over time → wake or not. A final result counts at once; a partial has to hold over
 * [stable] partials in a row (100 ms each), since partials flicker through look-alikes on ordinary speech.
 * The word without its greeting ([WakeMatcher.bare]) counts only as a final, and only when the caller found it
 * [alone]: a partial cannot tell whether more speech follows.
 */
class WakeDetector(private val stable: Int = 2) {
    private var run = 0

    fun feed(text: String, final: Boolean, threshold: Float, alone: Boolean = false): Boolean {
        val hit = text.isNotEmpty() && WakeMatcher.score(text) >= threshold
        if (final) {
            run = 0
            return hit || (alone && WakeMatcher.bare(text))
        }
        run = if (hit) run + 1 else 0
        return run >= stable
    }

    fun reset() {
        run = 0
    }
}

/**
 * Whether a word just heard stood alone in quiet: the levels of the last 100 ms reads, asked when Vosk ends an
 * utterance. With so small a grammar Vosk takes most of a sentence for noise and can leave "bata ta" as all it heard
 * of "what time does the match start tonight"; the sound itself tells the two apart. Everything loud in the last
 * [reads] (2.5 s: the word, the silence that ended the utterance, and a moment before) has to fit in the time the
 * word took. On the evaluation that left none of the false wakes sentences gave (6 of 204 without it) and lost no take
 * of the word, also with a noise floor 22 dB under the voice's loudest read. Noise, music or talk within [LOUD_DB] of
 * the voice fails it, on purpose: there the word alone does not wake, and the driver says "hi batata".
 */
class WakeSurround(private val reads: Int = 25) {
    private val levels = FloatArray(reads)
    private var count = 0

    /** One read of the microphone, [n] samples of [chunk]. */
    fun add(chunk: ShortArray, n: Int) {
        var sum = 0.0
        for (i in 0 until n) sum += chunk[i].toDouble() * chunk[i]
        val rms = if (n > 0) kotlin.math.sqrt(sum / n) else 0.0
        add((20 * kotlin.math.log10(max(rms, 1.0) / 32768.0)).toFloat())
    }

    /** One read's level, in dBFS. */
    fun add(db: Float) {
        levels[count % reads] = db
        count++
    }

    /**
     * True when the reads within [LOUD_DB] of the loudest one span no more than a word of [spanMs] (Vosk's word
     * times), [SLACK_MS] allowed for reads that straddle its ends. False until [reads] were heard.
     */
    fun alone(spanMs: Int): Boolean {
        if (count < reads) return false
        val peak = levels.max()
        val floor = floor()
        if (peak - floor < MIN_ABOVE_FLOOR_DB) return false
        // Steady noise (road, the A/C's fan) sits at the floor: only what rises over it counts as loud
        val bar = max(peak - LOUD_DB, floor + FLOOR_DB)
        var first = -1
        var last = -1
        for (i in 0 until reads) {
            // Oldest first
            if (levels[(count + i) % reads] >= bar) {
                if (first < 0) first = i
                last = i
            }
        }
        return (last - first + 1) * READ_MS <= spanMs + SLACK_MS
    }

    /** The background: the level a fifth of the reads stay under. */
    private fun floor(): Float = levels.sorted()[reads / 5]

    /** For the log when the lone word is turned down: the voice's peak and the background, in dBFS. */
    fun describe(): String = if (count < reads) "only ${count * READ_MS} ms heard" else
        "peak %.0f dB, background %.0f dB".format(java.util.Locale.ROOT, levels.max(), floor())

    fun reset() {
        count = 0
    }

    private companion object {
        const val READ_MS = 100
        /** The smallest margin that kept sentences out with some to spare (2 of 144 got through at 8 dB, none from 10). */
        const val LOUD_DB = 12f
        const val SLACK_MS = 300
        /** Reads less than this over the background are background too, however close to the voice's peak. */
        const val FLOOR_DB = 6f
        /** A voice this little over the background (music, talk all along) is never alone. */
        const val MIN_ABOVE_FLOOR_DB = 10f
    }
}

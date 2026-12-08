package com.simoneluconi.betterauto.voice

/**
 * Finds the contacts a spoken name means, for calls and replies. Pure, so it is tested.
 *
 * Every spoken word must fit a word of the name, compared three ways, the best counting: as spelled (edit distance),
 * loosely in the same script ("Yorti", "Yortyy" for "Yorty"; "يورتى" for "يورتي"; a nickname that starts the name),
 * and by sound across scripts: the recognizer writes in the voice language's letters, so "يورتي" must find
 * "Yorty ❤️" and "Ahmed" "أحمد" ([soundDistance]). Emoji and symbols in a saved name are no words of it.
 *
 * A match is [Found.exact] (dialled without asking) only when it is the one candidate and every spoken word is a word
 * of the name: the same letters, or across scripts the same sounds with every vowel written on both sides and at
 * least three consonants. "احمد" for "Ahmed" leaves the short vowels unwritten, "عمر" is Omar or Amr: those are
 * guesses the driver confirms.
 */
internal class ContactMatcher(names: List<String>) {
    /** [names] best first; [best] the top score. */
    data class Found(val names: List<String>, val best: Double, val exact: Boolean)

    private class Contact(val name: String, val words: List<Word>)

    /** Built once per contact: the forms every comparison needs. */
    private class Word(normalized: String) {
        val text = fold(normalized)
        val script = scriptOf(normalized)
        val loose = if (script == Script.LATIN) looseLatin(text) else collapse(text)
        val sounds = when (script) {
            Script.LATIN -> latinSounds(normalized)
            Script.ARABIC -> arabicSounds(normalized)
            Script.OTHER -> emptyList()
        }
        val consonants = sounds.count { it.vowels.isEmpty() }
    }

    private val index = names.map { name -> Contact(name, words(CommandParser.normalize(name))) }

    /** The contacts that fit [spoken] (normalized words), or null when none does. */
    fun find(spoken: String): Found? {
        val said = words(spoken)
        if (said.isEmpty()) return null
        val scored = index.mapNotNull { c -> score(said, c.words).takeIf { it >= MIN_SCORE }?.let { c to it } }
        val best = scored.maxOfOrNull { it.second } ?: return null
        // Clear winner, or every name about as good (the driver will choose)
        val top = scored.filter { it.second >= best - AMBIGUITY }.sortedByDescending { it.second }
            .distinctBy { it.first.name }.take(MAX_CANDIDATES)
        val exact = top.size == 1 && said.all { s -> top[0].first.words.any { w -> exact(s, w) } }
        return Found(top.map { it.first.name }, best, exact)
    }

    private fun score(said: List<Word>, words: List<Word>): Double {
        if (words.isEmpty()) return 0.0
        // Each spoken word against its best word of the name; every spoken word must fit, not just on average
        var sum = 0.0
        for (s in said) {
            val best = words.maxOf { w -> wordScore(s, w) }
            if (best < MIN_WORD) return 0.0
            sum += best
        }
        val coverage = said.size.toDouble() / words.size
        return sum / said.size * (0.85 + 0.15 * coverage.coerceAtMost(1.0))
    }

    private fun wordScore(s: Word, w: Word): Double {
        if (s.text == w.text) return 1.0
        if (s.script != w.script) {
            if (s.script == Script.OTHER || w.script == Script.OTHER) return 0.0
            val (latin, arabic) = if (s.script == Script.LATIN) s to w else w to s
            val (d, full) = soundDistance(latin.sounds, arabic.sounds)
            return when {
                d == 0 -> if (full) SOUND_FULL else SOUND
                d == 1 && minOf(latin.sounds.size, arabic.sounds.size) >= NEAR_MIN_SOUNDS -> SOUND_NEAR
                else -> 0.0
            }
        }
        var score = CommandParser.similarity(s.text, w.text)
        if (s.loose == w.loose) return maxOf(score, LOOSE)
        score = maxOf(score, CommandParser.similarity(s.loose, w.loose))
        // A nickname that starts the name ("Alex" for "Alexandra")
        if (s.loose.length >= PREFIX_MIN && w.loose.startsWith(s.loose)) score = maxOf(score, PREFIX)
        return score
    }

    private fun exact(s: Word, w: Word): Boolean {
        if (s.text == w.text) return true
        if (s.script == w.script || s.script == Script.OTHER || w.script == Script.OTHER) return false
        val (latin, arabic) = if (s.script == Script.LATIN) s to w else w to s
        return latin.consonants >= EXACT_MIN_CONSONANTS && soundDistance(latin.sounds, arabic.sounds) == (0 to true)
    }

    private enum class Script { LATIN, ARABIC, OTHER }

    /**
     * A sound of a word: what consonants ([cons]) or vowels ([vowels]) it may be. Latin: one consonant, or a run of
     * vowels ([long] for two or more: "ou", "ee"). Arabic: a letter, often both (و is w or o/u). [silent]: may go
     * unsaid (ة).
     */
    private class Sound(val cons: String, val vowels: String, val long: Boolean = false, val silent: Boolean = false)

    companion object {
        private const val MIN_SCORE = 0.78
        private const val MIN_WORD = 0.75
        private const val AMBIGUITY = 0.04
        private const val MAX_CANDIDATES = 5
        /** Same letters, written loosely: below the exact spelling, so that one wins when both are contacts. */
        private const val LOOSE = 0.97
        /** Across scripts, every sound alike and every vowel written on both sides ("Yorty" / "يورتي"). */
        private const val SOUND_FULL = 0.95
        /** Across scripts, alike once the short vowels Arabic doesn't write are left out ("Ahmed" / "احمد"). */
        private const val SOUND = 0.93
        /** One sound off, in a long name only: short ones (محمد / Mahmoud) differ by just that. */
        private const val SOUND_NEAR = 0.8
        private const val NEAR_MIN_SOUNDS = 5
        private const val PREFIX = 0.82
        private const val PREFIX_MIN = 4
        private const val EXACT_MIN_CONSONANTS = 3

        private const val ANY_VOWEL = "aeiou"

        private fun words(normalized: String): List<Word> =
            normalized.split(' ').filter { it.isNotEmpty() }.map(::Word)

        /** People and the recognizer write ى for ي and ة for ه, and stretch words with ـ. */
        private fun fold(s: String) = s.replace('ى', 'ي').replace('ة', 'ه').replace("ـ", "")

        private fun scriptOf(w: String): Script = when {
            w.any { it in '؀'..'ۿ' } -> Script.ARABIC
            w.any { it in 'a'..'z' } -> Script.LATIN
            else -> Script.OTHER
        }

        /** Doubled letters once. */
        private fun collapse(s: String): String = buildString { for (c in s) if (isEmpty() || last() != c) append(c) }

        /** Spellings of the same sound as one: "ph" f, "ck" k, y i, doubled letters once. */
        private fun looseLatin(s: String) = collapse(s.replace("ph", "f").replace("ck", "k").replace('y', 'i'))

        private fun isVowel(c: Char?) = c != null && c in ANY_VOWEL

        /**
         * A Latin name as sounds. Digraphs are one sound with their own symbol (sh/ch x, kh K, gh G, th T, dh D);
         * letters Arabic has no sound for take the nearest (p b, v f, j g as in Egypt, q/c k); y is a vowel inside a word
         * unless one follows it; a last h after a vowel is silent ("Sarah").
         */
        private fun latinSounds(w: String): List<Sound> {
            val out = ArrayList<Sound>()
            fun cons(c: Char) {
                if (out.lastOrNull()?.cons != c.toString()) out.add(Sound(c.toString(), ""))
            }
            var i = 0
            while (i < w.length) {
                val c = w[i]
                val next = w.getOrNull(i + 1)
                if (isVowel(c) || c == 'y' && i > 0 && !isVowel(next)) {
                    val run = StringBuilder()
                    while (i < w.length && (isVowel(w[i]) || w[i] == 'y' && i > 0 && !isVowel(w.getOrNull(i + 1)))) {
                        run.append(if (w[i] == 'y') 'i' else w[i])
                        i++
                    }
                    out.add(Sound("", run.toString(), long = run.length > 1))
                    if (i == w.length - 1 && w[i] == 'h') i++
                    continue
                }
                val digraph = when {
                    next == 'h' && c in "scktdgp" -> when (c) {
                        's', 'c' -> 'x'
                        'k' -> 'K'
                        'g' -> 'G'
                        't' -> 'T'
                        'd' -> 'D'
                        else -> 'f'
                    }
                    c == 'c' && next == 'k' -> 'k'
                    else -> null
                }
                if (digraph != null) {
                    cons(digraph)
                    i += 2
                    continue
                }
                when (c) {
                    'p' -> cons('b')
                    'c', 'q' -> cons('k')
                    'v' -> cons('f')
                    'j' -> cons('g')
                    'x' -> { cons('k'); cons('s') }
                    in 'a'..'z' -> cons(c)
                }
                i++
            }
            return out
        }

        /**
         * An Arabic name as sounds: each letter with the Latin ones it is written with, Egyptian ways included (ج g,
         * ق k or g, ث s or t, ذ z or d). Long vowels and ع are vowels; و and ي also w and y; ة and a last ه may be "a"
         * or nothing. Hamza seats are gone already ([CommandParser.normalize] strips the marks).
         */
        private fun arabicSounds(w: String): List<Sound> {
            val letters = w.filter { it != 'ـ' }
            val out = ArrayList<Sound>()
            for ((k, c) in letters.withIndex()) {
                val first = k == 0
                val last = k == letters.lastIndex
                val sound = when (c) {
                    'ا' -> Sound("", if (first) ANY_VOWEL else "ae")
                    'ع', 'ء' -> Sound("", ANY_VOWEL)
                    'و' -> Sound("w", "ou")
                    'ي' -> Sound("y", "ie")
                    'ى' -> Sound("", "aie")
                    'ة' -> Sound("h", "ae", silent = true)
                    'ه' -> if (last && !first) Sound("h", "ae") else Sound("h", "")
                    'ب', 'پ' -> Sound("b", "")
                    'ت', 'ط' -> Sound("tT", "")
                    'ث' -> Sound("Tts", "")
                    'ج', 'چ', 'گ' -> Sound("g", "")
                    'ح' -> Sound("h", "")
                    'خ' -> Sound("Kkh", "")
                    'د' -> Sound("dD", "")
                    'ذ' -> Sound("Dzd", "")
                    'ر' -> Sound("r", "")
                    'ز' -> Sound("zs", "")
                    'س', 'ص' -> Sound("s", "")
                    'ش' -> Sound("x", "")
                    'ض' -> Sound("dDz", "")
                    'ظ' -> Sound("zD", "")
                    'غ' -> Sound("Gg", "")
                    'ف', 'ڤ' -> Sound("f", "")
                    'ق' -> Sound("kg", "")
                    'ك', 'ک' -> Sound("k", "")
                    'ل' -> Sound("l", "")
                    'م' -> Sound("m", "")
                    'ن' -> Sound("n", "")
                    else -> null
                } ?: continue
                out.add(sound)
            }
            return out
        }

        private fun fits(latin: Sound, arabic: Sound): Boolean =
            if (latin.vowels.isEmpty()) latin.cons[0] in arabic.cons else latin.vowels.any { it in arabic.vowels }

        /**
         * How many sounds differ between a Latin and an Arabic word (an alignment like an edit distance), and whether
         * every vowel was written on both sides. Free: a short Latin vowel (Arabic doesn't write those), a silent ة,
         * an Arabic vowel next to another (إيمان, Eman). Not free: a long Latin vowel or an Arabic long vowel with
         * nothing for it (Mahmoud is not محمد, Hassan is not حسين).
         */
        private fun soundDistance(l: List<Sound>, a: List<Sound>): Pair<Int, Boolean> {
            if (l.isEmpty() || a.isEmpty()) return Int.MAX_VALUE to false
            fun latinSkip(s: Sound) = if (s.vowels.isNotEmpty() && !s.long) 0 else 1
            fun arabicSkip(j: Int): Int {
                val s = a[j]
                if (s.silent) return 0
                if (s.vowels.isEmpty()) return 1
                val nextToVowel = a.getOrNull(j - 1)?.vowels?.isNotEmpty() == true || a.getOrNull(j + 1)?.vowels?.isNotEmpty() == true
                return if (nextToVowel) 0 else 1
            }
            val n = l.size
            val m = a.size
            // dist and "some vowel only on one side" per cell; equal distances prefer the full alignment
            val dist = Array(n + 1) { IntArray(m + 1) }
            val partial = Array(n + 1) { BooleanArray(m + 1) }
            for (i in 1..n) {
                dist[i][0] = dist[i - 1][0] + latinSkip(l[i - 1])
                partial[i][0] = partial[i - 1][0] || l[i - 1].vowels.isNotEmpty()
            }
            for (j in 1..m) {
                dist[0][j] = dist[0][j - 1] + arabicSkip(j - 1)
                partial[0][j] = partial[0][j - 1] || a[j - 1].silent
            }
            for (i in 1..n) {
                for (j in 1..m) {
                    var d = dist[i - 1][j - 1] + if (fits(l[i - 1], a[j - 1])) 0 else 1
                    var p = partial[i - 1][j - 1]
                    fun consider(cd: Int, cp: Boolean) {
                        if (cd < d || cd == d && p && !cp) {
                            d = cd
                            p = cp
                        }
                    }
                    consider(dist[i - 1][j] + latinSkip(l[i - 1]), partial[i - 1][j] || l[i - 1].vowels.isNotEmpty())
                    consider(dist[i][j - 1] + arabicSkip(j - 1), partial[i][j - 1] || a[j - 1].silent)
                    dist[i][j] = d
                    partial[i][j] = p
                }
            }
            return dist[n][m] to !partial[n][m]
        }
    }
}

package com.simoneluconi.betterauto.media

/**
 * The karaoke's timing over timed lyrics ([LyricLine]s in time order): which line is sung, and how much of it, as a
 * number of characters from the line's logical start. A line with word times fills word by word, each word across
 * its own time; one without fills evenly over the time to the next line. Drawn as a colour up to that character, the
 * fill runs the way the line reads: right to left for Arabic. Pure.
 */
object Karaoke {
    /** A line with no word times takes at most this long to fill: after it an instrumental break, not a slow line. */
    const val MAX_FILL_MS = 10_000L
    /** The last line, with nothing after it to time it: about this long per character, a few seconds at least. */
    private const val LAST_MS_PER_CHAR = 160L
    private const val LAST_MIN_MS = 3_000L

    /** The line sung at [positionMs] ([current], -1 before the first) and how far into it ([sung] characters). */
    data class Frame(val current: Int, val sung: Float) {
        /** The part of the line sung, 0..1, for a line [length] characters long. */
        fun fraction(length: Int): Float = if (length <= 0) 0f else (sung / length).coerceIn(0f, 1f)
    }

    fun frame(lines: List<LyricLine>, positionMs: Long): Frame {
        val i = Lyrics.lineAt(lines, positionMs)
        if (i < 0) return Frame(-1, 0f)
        return Frame(i, sung(lines[i], positionMs, fillEnd(lines, i)))
    }

    /**
     * When line [i] is sung through: its closing word time when it has one, else the next line's start, not more
     * than [MAX_FILL_MS] later; the last line by its length.
     */
    fun fillEnd(lines: List<LyricLine>, i: Int): Long {
        val line = lines[i]
        if (line.endMs > line.timeMs) return line.endMs
        // The next line at another time: two lines on the same stamp would fill in no time
        val next = lines.drop(i + 1).firstOrNull { it.timeMs > line.timeMs }?.timeMs
        val cap = line.timeMs + MAX_FILL_MS
        return next?.coerceAtMost(cap) ?: (line.timeMs + maxOf(LAST_MIN_MS, line.text.length * LAST_MS_PER_CHAR)).coerceAtMost(cap)
    }

    /** Characters of [line] sung at [positionMs], the line done at [endMs]. */
    fun sung(line: LyricLine, positionMs: Long, endMs: Long): Float {
        val length = line.text.length
        if (length == 0 || positionMs <= line.timeMs) return 0f
        if (line.words.isEmpty()) return length * part(positionMs, line.timeMs, endMs)
        val words = line.words
        val at = words.indexOfLast { it.timeMs <= positionMs }
        // Before its first word (a line timed early): nothing yet
        if (at < 0) return 0f
        val word = words[at]
        // A word lasts until the next one starts, the last until the line ends
        val until = words.getOrNull(at + 1)?.timeMs ?: endMs
        return word.start + (word.end - word.start) * part(positionMs, word.timeMs, until)
    }

    /** How far [now] is from [from] to [to], 0..1; done at once when the span is empty. */
    private fun part(now: Long, from: Long, to: Long): Float =
        if (to <= from) 1f else ((now - from).toFloat() / (to - from)).coerceIn(0f, 1f)

    /** The line reads right to left: more Arabic (or Hebrew) letters than Latin ones. */
    fun rtl(text: String): Boolean {
        val rtl = text.count { it in '֐'..'ࣿ' || it in 'יִ'..'ﻼ' }
        val ltr = text.count { it in 'A'..'Z' || it in 'a'..'z' || it in 'À'..'ɏ' }
        return rtl > ltr
    }
}

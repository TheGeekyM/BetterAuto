package com.simoneluconi.betterauto.media

import android.util.LruCache
import com.simoneluconi.betterauto.EventLog
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/** A song's words: [lines] with their time when [synced], else the plain text one line each. */
data class SongLyrics(val lines: List<LyricLine>, val synced: Boolean)

/**
 * A line from [timeMs], its [text] without any time tags. [words]: when the LRC times each word ("<01:02.50>word", the
 * enhanced LRC karaoke files use), where each starts in [text]; [endMs] the time the last word ends when the line
 * says it (a closing tag), else -1.
 */
data class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord> = emptyList(), val endMs: Long = -1)

/** A word sung from [timeMs]: the characters [start] until [end] (exclusive) of its line's text. */
data class LyricWord(val timeMs: Long, val start: Int, val end: Int)

/**
 * Lyrics from LRCLIB (https://lrclib.net, free, no key): players don't share theirs. Only the title, artist,
 * album and length of the song go out. Timed lyrics when there are, so the line being sung can be shown.
 */
object Lyrics {
    private const val API = "https://lrclib.net/api"
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    // Null held as NONE: a song without lyrics isn't asked again
    private val cache by lazy { LruCache<String, Any>(64) }
    private val NONE = Any()

    /** Songs whose words are kept on the phone at most: the oldest go first. */
    private const val MAX_SAVED = 300

    /**
     * Blocking: off the main thread. Null when LRCLIB has none (or can't be reached). [dir]: where the words found are
     * kept, so a song heard before has them without internet too (a tunnel, the karaoke on a trip abroad).
     */
    fun find(title: String, artist: String, album: String, durationMs: Long, dir: File? = null): SongLyrics? {
        if (title.isBlank()) return null
        val key = "$artist|$title|${durationMs / 1000}"
        cache.get(key)?.let { return it as? SongLyrics }
        val file = dir?.let { File(it, "lyrics/${sha1(key)}.json") }
        file?.takeIf { it.isFile }?.let { saved ->
            runCatching { of(JSONObject(saved.readText())) }.getOrNull()?.let {
                saved.setLastModified(System.currentTimeMillis())
                cache.put(key, it)
                return it
            }
        }
        val song = runCatching { exact(title, artist, album, durationMs) ?: search(plain(title), plain(artist)) }
            .onFailure { EventLog.log("Lyrics: LRCLIB not reached ($it)") }
            .getOrElse { return null }
        val found = song?.let(::of)
        if (found != null && file != null) save(file, song)
        cache.put(key, found ?: NONE)
        return found
    }

    /** Only the words go to disk: no ids, nothing of LRCLIB's record but what [of] reads. */
    private fun save(file: File, song: JSONObject) = runCatching {
        val words = JSONObject()
            .put("syncedLyrics", song.optString("syncedLyrics"))
            .put("plainLyrics", song.optString("plainLyrics"))
        file.parentFile?.mkdirs()
        file.writeText(words.toString())
        val saved = file.parentFile?.listFiles().orEmpty()
        if (saved.size > MAX_SAVED) saved.sortedBy { it.lastModified() }.take(saved.size - MAX_SAVED).forEach { it.delete() }
    }.onFailure { EventLog.log("Lyrics: not saved ($it)") }

    private fun sha1(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    /** The song itself: same title, artist and length (within 2 s, LRCLIB's rule). */
    private fun exact(title: String, artist: String, album: String, durationMs: Long): JSONObject? {
        val url = "$API/get".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title)
            .addQueryParameter("artist_name", artist)
            .apply { if (album.isNotBlank()) addQueryParameter("album_name", album) }
            .apply { if (durationMs > 0) addQueryParameter("duration", (durationMs / 1000).toString()) }
            .build()
        val body = get(url.toString()) ?: return null
        return JSONObject(body).takeIf { of(it) != null }
    }

    /** Else the best match by name: the titles of streaming players often carry extras ("(Official Video)"). */
    private fun search(title: String, artist: String): JSONObject? {
        val url = "$API/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", title.replace(Extras, "").trim())
            .apply { if (artist.isNotBlank()) addQueryParameter("artist_name", artist) }
            .build()
        val body = get(url.toString()) ?: return null
        val results = JSONArray(body)
        val all = (0 until results.length()).map { results.getJSONObject(it) }
        return (all.firstOrNull { it.optString("syncedLyrics").isNotBlank() } ?: all.firstOrNull())?.takeIf { of(it) != null }
    }

    private fun get(url: String): String? {
        val request = Request.Builder().url(url).header("User-Agent", "BetterAuto (https://github.com/simoneluconi/BetterAuto)").build()
        return client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            check(response.isSuccessful) { "HTTP ${response.code}" }
            response.body?.string()
        }
    }

    private fun of(song: JSONObject): SongLyrics? {
        if (song.optBoolean("instrumental")) return null
        parseSynced(song.optString("syncedLyrics").takeIf { it != "null" }.orEmpty()).takeIf { it.isNotEmpty() }
            ?.let { return SongLyrics(it, synced = true) }
        val plain = song.optString("plainLyrics").takeIf { it != "null" }.orEmpty().lines().map { it.trim() }
        return plain.takeIf { lines -> lines.any { it.isNotEmpty() } }?.let { lines -> SongLyrics(lines.map { LyricLine(0, it) }, synced = false) }
    }

    /**
     * "[01:02.50] words" lines, in time order; a line may carry several times. Word times ("<01:02.50>") are taken
     * out of the text into [LyricLine.words]; a line sung again at another time has them moved along with it.
     */
    internal fun parseSynced(lrc: String): List<LyricLine> = lrc.lines().flatMap { line ->
        val times = Stamp.findAll(line).toList()
        if (times.isEmpty()) return@flatMap emptyList()
        val starts = times.map { ms(it.destructured) }
        val first = words(line.substring(times.last().range.last + 1), starts.first())
        starts.map { t ->
            val shift = t - starts.first()
            if (shift == 0L) first
            else first.copy(timeMs = t, words = first.words.map { it.copy(timeMs = it.timeMs + shift) }, endMs = if (first.endMs < 0) -1 else first.endMs + shift)
        }
    }.sortedBy { it.timeMs }

    /**
     * A line's text at [lineMs] with its word times out: each "<mm:ss.xx>" starts the words after it, the words
     * before the first start with the line, a tag with nothing after it is where the line ends. Spaces at the ends go.
     */
    internal fun words(raw: String, lineMs: Long): LyricLine {
        val tags = WordStamp.findAll(raw).toList()
        if (tags.isEmpty()) return LyricLine(lineMs, raw.trim())
        val text = StringBuilder()
        val words = ArrayList<LyricWord>()
        var end = -1L
        // Each piece between two tags, with the time it starts at
        val pieces = ArrayList<Pair<Long, String>>()
        pieces += lineMs to raw.substring(0, tags.first().range.first)
        tags.forEachIndexed { i, tag ->
            val stop = if (i + 1 < tags.size) tags[i + 1].range.first else raw.length
            pieces += ms(tag.destructured) to raw.substring(tag.range.last + 1, stop)
        }
        for ((at, piece) in pieces) {
            if (piece.isBlank()) {
                // Only the last tag with nothing after it is the end: one between two words is a held space
                if (at != lineMs || words.isNotEmpty()) end = at
                text.append(piece)
                continue
            }
            end = -1
            val lead = piece.length - piece.trimStart().length
            val start = text.length + lead
            text.append(piece)
            words += LyricWord(at, start, start + piece.trim().length)
        }
        // The line's own leading spaces go: every range moves left with them
        val cut = text.length - text.trimStart().length
        val trimmed = text.toString().trim()
        return LyricLine(
            lineMs, trimmed,
            words.map { it.copy(start = it.start - cut, end = (it.end - cut).coerceAtMost(trimmed.length)) },
            endMs = end,
        )
    }

    private fun ms(parts: MatchResult.Destructured): Long {
        val (min, sec, frac) = parts
        val fracMs = if (frac.isEmpty()) 0 else frac.padEnd(3, '0').take(3).toInt()
        return min.toLong() * 60_000 + sec.toLong() * 1000 + fracMs
    }

    /** The line being sung at [positionMs]: the last one started, -1 before the first. */
    fun lineAt(lines: List<LyricLine>, positionMs: Long): Int = lines.indexOfLast { it.timeMs <= positionMs }

    /** Without harakat and tatweel: LRCLIB's titles are mostly written plain. */
    private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Marks, "").replace("ـ", "")

    private val Stamp = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
    private val WordStamp = Regex("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>")
    private val Marks = Regex("\\p{Mn}")
    private val Extras = Regex("\\s*[(\\[][^)\\]]*(official|video|audio|lyrics|clip|كليب|فيديو)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE)
}

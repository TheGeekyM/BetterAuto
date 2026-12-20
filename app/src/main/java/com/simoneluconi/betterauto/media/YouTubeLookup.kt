package com.simoneluconi.betterauto.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * "Play Amr Diab" for YouTube Music, which takes a "play from search" from us and does nothing (seen on the driver's
 * phone, also with Android's own intent): the song is looked up on YouTube and its link opened in the app, the one
 * way that played every time. The song alone: with its mix asked for too the app began on another song; what comes
 * after is the app's own autoplay.
 */
object YouTubeLookup {
    const val MUSIC_APP = "com.google.android.apps.youtube.music"

    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()

    fun installed(context: Context) = context.packageManager.getLaunchIntentForPackage(MUSIC_APP) != null

    /** Looks [query] up and opens the first song in YouTube Music; says in the log how it went, never what was asked. */
    fun play(context: Context, query: String, scope: CoroutineScope) {
        scope.launch {
            val page = withContext(Dispatchers.IO) { runCatching { fetch(query) } }
            val id = page.getOrNull()?.let(::firstVideo)
            if (id == null) {
                EventLog.log("Now playing: YouTube lookup found nothing (${page.exceptionOrNull() ?: "a page of ${page.getOrNull()?.length} characters"})")
                return@launch
            }
            val link = Uri.parse("https://music.youtube.com/watch?v=$id")
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, link).setPackage(MUSIC_APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onSuccess { EventLog.log("Now playing: YouTube lookup found a song, its link opened in YouTube Music") }
                .onFailure { EventLog.log("Now playing: YouTube Music not opened: $it") }
        }
    }

    // ponytail: reads YouTube's search page, which may change shape any day; the Data API (a key, a quota) if it breaks
    private fun fetch(query: String): String {
        val url = Uri.parse("https://www.youtube.com/results").buildUpon().appendQueryParameter("search_query", query).build().toString()
        val request = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .header("Accept-Language", "en").build()
        return client.newCall(request).execute().use { it.body?.string().orEmpty() }
    }

    /**
     * The first video of a search page: the first of its video results ("videoWithContextRenderer"), not the cards
     * above them (an artist's mix began with another singer's song, an album with another of its tracks) nor the
     * shorts; on a page of another shape any watch link, else any id. Some pages carry their data escaped (\x22 for a
     * quote): read the same.
     */
    internal fun firstVideo(escaped: String): String? {
        val page = escaped.replace("\\x22", "\"").replace("\\x7b", "{")
        val id = Regex("\"videoId\":\"([\\w-]{11})\"")
        val result = page.indexOf("\"videoWithContextRenderer\":{")
        return (if (result >= 0) id.find(page.substring(result, minOf(page.length, result + RESULT_SPAN))) else null)?.groupValues?.get(1)
            ?: Regex("\"watchEndpoint\":\\{\"videoId\":\"([\\w-]{11})\"").find(page)?.groupValues?.get(1)
            ?: id.find(page)?.groupValues?.get(1)
    }

    /** How far into a result its id is looked for: seen near 1,900 characters in. */
    private const val RESULT_SPAN = 6_000
}

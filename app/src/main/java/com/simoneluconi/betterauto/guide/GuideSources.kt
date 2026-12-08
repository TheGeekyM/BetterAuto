package com.simoneluconi.betterauto.guide

import com.simoneluconi.betterauto.BuildConfig
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Where the tour guide's knowledge comes from, over the network: the landmarks along the way from OpenStreetMap's
 * Overpass API (one request at a time, a time limit in the query and on the connection, a User-Agent naming the app,
 * as https://dev.overpass-api.de/overpass-doc/en/preface/commons.html asks; how often is [FetchPlan]'s), and a
 * landmark's Wikipedia summary (REST API; the article in the voice's language found through Wikidata when the map links
 * another). Nothing here logs a place or a position.
 */
object GuideSources {
    private const val OVERPASS = "https://overpass-api.de/api/interpreter"
    /** A busy server is slow: twenty corridor boxes (four routes) took about a minute in a test at a busy hour. */
    private const val QUERY_TIMEOUT_S = 50
    private val AGENT = "BetterAuto/${BuildConfig.VERSION_NAME} (https://github.com/simoneluconi/BetterAuto)"

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(QUERY_TIMEOUT_S + 15L, TimeUnit.SECONDS)
        .build()
    private val overpassLock = Mutex()

    /** Overpass's answer: the landmarks, or why there are none ([refused]: busy or rate-limited, to wait longer). */
    class Landmarks(val pois: List<Poi>?, val refused: Boolean)

    /** The landmarks within [radiusM] of [line] (latitude, longitude pairs). */
    suspend fun landmarks(line: DoubleArray, radiusM: Int): Landmarks = overpassLock.withLock {
        withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(OVERPASS)
                    .header("User-Agent", AGENT)
                    .post(FormBody.Builder().add("data", GuideOverpass.query(GuideOverpass.boxes(line, radiusM.toDouble()), QUERY_TIMEOUT_S)).build())
                    .build()
                client.newCall(request).execute().use { r ->
                    // At capacity (429, or a full queue: 502 to 504): Overpass asks to back off
                    if (r.code == 429 || r.code in 502..504) return@withContext Landmarks(null, refused = true)
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val list = GuideOverpass.parse(r.body?.string().orEmpty()) ?: throw IOException("not an answer")
                    // The boxes hold more than the corridor
                    Landmarks(list.filter { GuideOverpass.near(it, line, radiusM.toDouble()) }, refused = false)
                }
            } catch (e: Exception) {
                EventLog.log("Guide: landmarks not fetched (${e.message})")
                Landmarks(null, refused = false)
            }
        }
    }

    /**
     * [poi]'s Wikipedia summary in [language] (its own link, else Wikidata's sitelink), else in English; null when it
     * has neither or nothing answers.
     */
    suspend fun summary(poi: Poi, language: String): WikiSummary? = withContext(Dispatchers.IO) {
        val tries = LinkedHashMap<String, String>()
        poi.wikipedia[language]?.let { tries[language] = it }
        if (language !in tries && poi.wikidata != null) sitelink(poi.wikidata, language)?.let { tries[language] = it }
        if (language != "en") {
            poi.wikipedia["en"]?.let { tries.putIfAbsent("en", it) }
            if ("en" !in tries && poi.wikidata != null) sitelink(poi.wikidata, "en")?.let { tries["en"] = it }
        }
        // The map's own link in another language, as a last resort (Claude reads it all the same)
        poi.wikipedia.entries.firstOrNull()?.let { (l, t) -> tries.putIfAbsent(l, t) }
        for ((l, title) in tries) {
            val found = get("https://$l.wikipedia.org/api/rest_v1/page/summary/${path(title)}")?.let(WikiSummary::parse)
            if (found != null) return@withContext found
        }
        null
    }

    private fun sitelink(qid: String, language: String): String? =
        get("https://www.wikidata.org/w/api.php?action=wbgetentities&format=json&props=sitelinks&ids=$qid&sitefilter=${language}wiki")
            ?.let { WikiSummary.sitelink(it, qid, language) }

    private fun path(title: String) = URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20")

    private fun get(url: String): String? = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", AGENT).build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }.getOrNull()
}

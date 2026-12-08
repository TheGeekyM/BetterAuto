package com.simoneluconi.betterauto.map.nav

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * A location someone sent in a chat message: a map link (Google's short `maps.app.goo.gl` ones followed by hand, one
 * redirect at a time), a `geo:` link, "lat, lng" in the text, or WhatsApp's own "📍 Location" pin, whose notification
 * often says no more than that. The parsing is pure, so it is tested; [resolve] does the network part.
 */
object SharedLocation {
    /** What a message holds. */
    sealed interface Found {
        data class Coordinates(val latitude: Double, val longitude: Double, val name: String? = null) : Found
        /** A place by name or address (a link that carries no coordinates, or WhatsApp's "📍 City Stars"). */
        data class Query(val text: String) : Found
        /** A short link: only its redirect says where. */
        data class ShortLink(val url: String) : Found
        /** WhatsApp's pin or live location, without the place in the notification. */
        data object PinOnly : Found
    }

    /** The location in [text], or null when it holds none. */
    fun find(text: String): Found? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val link = LinkRegex.find(t)?.value?.trimEnd('.', ',', ')', '!', '?', '»', '"')
        if (link != null) {
            if (isShortLink(link)) return Found.ShortLink(link)
            if (isMapLink(link)) fromTarget(link)?.let { return it }
        }
        // "📍 Location", "📍 Live location", "📍 الموقع"...; with a place after the pin, that place
        if (t.startsWith(PIN)) {
            val rest = t.removePrefix(PIN).trim().trim(':', '-', '·').trim()
            if (rest.isEmpty() || rest.lowercase(Locale.ROOT) in PinLabels) return Found.PinOnly
            PlaceSearch.coordinatesIn(rest)?.let { (lat, lon) -> return Found.Coordinates(lat, lon) }
            return Found.Query(rest)
        }
        if (t.lowercase(Locale.ROOT) in PinLabels) return Found.PinOnly
        // Coordinates written out: a pair with decimals, not any two numbers
        PlaceSearch.coordinatesIn(t)?.takeIf { link == null || isMapLink(link) }?.let { (lat, lon) -> return Found.Coordinates(lat, lon) }
        return null
    }

    /** `maps.app.goo.gl`, `goo.gl/maps`, `g.co/kgs`: the address is in the redirect only. */
    internal fun isShortLink(url: String): Boolean {
        val u = url.lowercase(Locale.ROOT)
        return ShortHosts.any { u.startsWith("https://$it") || u.startsWith("http://$it") }
    }

    /** A link a map app made (not any web page that happens to hold numbers). */
    internal fun isMapLink(url: String): Boolean {
        val u = url.lowercase(Locale.ROOT)
        if (u.startsWith("geo:") || u.startsWith("google.navigation:")) return true
        val host = url.toHttpUrlOrNull()?.host?.lowercase(Locale.ROOT) ?: return false
        return host.startsWith("maps.") || (host.contains("google.") && "/maps" in u) || host in MapHosts
    }

    /**
     * Where a redirect leads ([location], the `Location` header, maybe relative) from [from]: the absolute address,
     * or null with none.
     */
    internal fun redirectTarget(from: String, location: String?): String? {
        val l = location?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return from.toHttpUrlOrNull()?.resolve(l)?.toString() ?: l.takeIf { it.startsWith("http") || it.startsWith("geo:") }
    }

    /**
     * The place a full map address names: its coordinates (the pin before the view's centre), else the searched text
     * or the place's name. Google's consent page carries the real address in "continue".
     */
    internal fun fromTarget(url: String): Found? {
        val consent = url.toHttpUrlOrNull()?.takeIf { it.host.startsWith("consent.") }?.queryParameter("continue")
        if (consent != null) return fromTarget(consent)
        val name = PlaceSearch.placeNameIn(url)
        PlaceSearch.coordinatesIn(url)?.let { (lat, lon) -> return Found.Coordinates(lat, lon, name) }
        return (PlaceSearch.queryIn(url) ?: name)?.let { Found.Query(it) }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        // One hop at a time: each address may already say where, and the last one is often a heavy page
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Where a message points; [searched]: found by a text search (its best guess, to be said by name). */
    class Resolved(val destination: Destination, val searched: Boolean)

    /**
     * Where [found] points, as a [Destination] named [label] (unless the link names the place): short links followed
     * redirect by redirect (HEAD, GET where HEAD gets no redirect), names searched near the car. Null when it can't
     * be told; never for [Found.PinOnly].
     */
    suspend fun resolve(context: Context, found: Found, label: String): Resolved? = withContext(Dispatchers.IO) {
        when (found) {
            is Found.Coordinates -> Resolved(Destination(found.name ?: label, null, found.latitude, found.longitude), searched = false)
            is Found.Query -> PlaceSearch.search(context, found.text, limit = 1).firstOrNull()?.destination?.let { Resolved(it, searched = true) }
            is Found.ShortLink -> runCatching { follow(found.url) }
                .onFailure { EventLog.log("Messages: short map link not followed (${it.javaClass.simpleName})") }
                .getOrNull()?.let { resolve(context, it, label) }
            Found.PinOnly -> null
        }
    }

    /** The redirects of a short link, until an address says where. */
    private fun follow(url: String): Found? {
        var current = url
        repeat(MAX_HOPS) {
            val next = hop(current, "HEAD") ?: hop(current, "GET") ?: return fromTarget(current)
            fromTarget(next)?.let { return it }
            current = next
        }
        return fromTarget(current)
    }

    private fun hop(url: String, method: String): String? {
        val request = Request.Builder().url(url).method(method, null).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            return if (response.isRedirect) redirectTarget(url, response.header("Location")) else null
        }
    }

    private const val PIN = "📍"
    private const val MAX_HOPS = 5
    private const val USER_AGENT = "BetterAuto (https://github.com/simoneluconi/BetterAuto)"
    private val LinkRegex = Regex("""(https?://\S+|geo:\S+|google\.navigation:\S+)""")
    private val ShortHosts = listOf("maps.app.goo.gl/", "goo.gl/maps", "g.co/kgs/", "maps.google.com/?cid", "share.google/")
    private val MapHosts = setOf("www.openstreetmap.org", "openstreetmap.org", "osm.org", "www.waze.com", "waze.com", "ul.waze.com")

    /** What WhatsApp writes for a pin with no place: "Location", "Live location", in the phone's languages. */
    private val PinLabels = setOf(
        "location", "live location", "current location", "shared location", "my location", "location shared",
        "posizione", "posizione in tempo reale", "posizione attuale",
        "الموقع", "موقع", "الموقع المباشر", "موقع مباشر", "الموقع الحالي", "موقعي", "مشاركة الموقع",
    )
}

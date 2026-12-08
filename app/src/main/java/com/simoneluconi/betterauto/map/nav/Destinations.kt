package com.simoneluconi.betterauto.map.nav

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A place to drive to: what to call it, its address when known, where it is. */
data class Destination(val name: String, val address: String?, val latitude: Double, val longitude: Double)

/**
 * The recent destinations and stops, kept on the phone: the last [MAX_RECENTS], the newest first. Also the driver's
 * saved home and work ([saved]), one place each, kept beside them.
 */
object Destinations {
    private val _recents = MutableStateFlow<List<Destination>>(emptyList())
    val recents: StateFlow<List<Destination>> = _recents

    private val _saved = MutableStateFlow<Map<SavedPlace, Destination>>(emptyMap())
    /** Home and work as the driver saved them ("Save as Home", "البيت ده"); a place not saved is missing. */
    val saved: StateFlow<Map<SavedPlace, Destination>> = _saved

    private val _searches = MutableStateFlow<List<String>>(emptyList())
    /** What the driver searched for in the car, the newest first: shown before typing, to search it again. */
    val searches: StateFlow<List<String>> = _searches

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("destinations", Context.MODE_PRIVATE)
        prefs = p
        _recents.value = runCatching { decode(p.getString(KEY_RECENTS, null)) }.getOrDefault(emptyList())
        _searches.value = runCatching {
            JSONArray(p.getString(KEY_SEARCHES, null) ?: "[]").let { a -> List(a.length()) { a.getString(it) } }
        }.getOrDefault(emptyList())
        _saved.value = SavedPlace.entries.mapNotNull { kind ->
            runCatching { decode(p.getString(savedKey(kind), null)).firstOrNull() }.getOrNull()?.let { kind to it }
        }.toMap()
    }

    /** [destination] becomes the driver's home or work, in place of the one saved before. */
    fun save(kind: SavedPlace, destination: Destination) {
        _saved.value = _saved.value + (kind to destination)
        prefs?.edit()?.putString(savedKey(kind), encode(listOf(destination)))?.apply()
    }

    /** No home (or work) saved any more: the guesses from the recents come back. */
    fun forget(kind: SavedPlace) {
        _saved.value = _saved.value - kind
        prefs?.edit()?.remove(savedKey(kind))?.apply()
    }

    /** Which of home and work [destination] is saved as (within about 50 m), if any. */
    fun savedAs(destination: Destination): SavedPlace? = _saved.value.entries.firstOrNull { same(it.value, destination) }?.key

    private fun savedKey(kind: SavedPlace) = "saved_${kind.name.lowercase()}"

    /** [text] goes to the top of the searches (once, whatever its case). */
    fun addSearch(text: String) {
        val query = text.trim().takeIf { it.isNotEmpty() } ?: return
        _searches.value = (listOf(query) + _searches.value.filterNot { it.equals(query, ignoreCase = true) }).take(MAX_SEARCHES)
        prefs?.edit()?.putString(KEY_SEARCHES, JSONArray(_searches.value).toString())?.apply()
    }

    /** [destination] goes to the top of the recents. */
    fun add(destination: Destination) {
        // The same place again moves to the top instead of showing twice
        val list = listOf(destination) + _recents.value.filterNot { same(it, destination) }
        _recents.value = list.take(MAX_RECENTS)
        prefs?.edit()?.putString(KEY_RECENTS, encode(_recents.value))?.apply()
    }

    /** Within about 50 m: the same place, whatever it was called. */
    private fun same(a: Destination, b: Destination) =
        Math.abs(a.latitude - b.latitude) < 0.0005 && Math.abs(a.longitude - b.longitude) < 0.0005

    internal fun encode(list: List<Destination>): String = JSONArray().apply {
        list.forEach { d ->
            put(JSONObject().put("name", d.name).put("address", d.address).put("lat", d.latitude).put("lon", d.longitude))
        }
    }.toString()

    internal fun decode(json: String?): List<Destination> {
        if (json.isNullOrBlank()) return emptyList()
        val array = JSONArray(json)
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            Destination(o.getString("name"), o.optString("address").takeIf { it.isNotBlank() && it != "null" }, o.getDouble("lat"), o.getDouble("lon"))
        }
    }

    private const val KEY_RECENTS = "recents"
    private const val MAX_RECENTS = 10
    private const val KEY_SEARCHES = "searches"
    private const val MAX_SEARCHES = 8
}

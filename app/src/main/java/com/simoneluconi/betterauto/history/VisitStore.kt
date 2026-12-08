package com.simoneluconi.betterauto.history

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The visit history, on this phone only: `files/history/visits.json` (positions rounded to about 50 m, the names
 * they go by), and the end of the drive under way, saved now and then in case the process goes before the session
 * ends. Never logged with a place or a position, never backed up (the app allows no backup).
 */
object VisitStore {
    private var prefs: SharedPreferences? = null
    private var file: File? = null

    private val _visits = MutableStateFlow<List<Visit>>(emptyList())
    val visits: StateFlow<List<Visit>> = _visits

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        prefs = app.getSharedPreferences("history", Context.MODE_PRIVATE)
        file = File(app.filesDir, "history/visits.json")
        _visits.value = runCatching { file?.takeIf { it.exists() }?.readText()?.let(::decode) }
            .onFailure { EventLog.log("History: unreadable (${it.javaClass.simpleName})") }.getOrNull().orEmpty()
    }

    /** [change] applied and saved at once (the process may go with the session). */
    @Synchronized
    fun update(change: (List<Visit>) -> List<Visit>) {
        val before = _visits.value
        val list = change(before)
        if (list == before) return
        _visits.value = list
        save(list)
    }

    @Synchronized
    fun clear() {
        _visits.value = emptyList()
        setPendingEnd(null)
        runCatching { file?.delete() }
    }

    /** The geocoder's [area] for every stay at that rounded place. */
    fun setArea(latitude: Double, longitude: Double, area: String) = update { list ->
        list.map { if (it.latitude == latitude && it.longitude == longitude && it.area == null) it.copy(area = area) else it }
    }

    private fun save(list: List<Visit>) {
        runCatching {
            val f = file ?: return
            if (list.isEmpty()) {
                f.delete()
                return
            }
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(encode(list))
            if (!tmp.renameTo(f)) f.writeText(tmp.readText())
        }.onFailure { EventLog.log("History: not saved (${it.javaClass.simpleName})") }
    }

    /** Where and when the drive under way would end now; null clears it. */
    fun setPendingEnd(end: Visit?) = prefs?.edit { if (end == null) remove(KEY_PENDING) else putString(KEY_PENDING, encodeVisit(end).toString()) }

    fun pendingEnd(): Visit? = runCatching { prefs?.getString(KEY_PENDING, null)?.let { decodeVisit(JSONObject(it)) } }.getOrNull()

    internal fun encodeVisit(v: Visit): JSONObject = JSONObject()
        .put("lat", v.latitude).put("lon", v.longitude)
        .put("arrive", v.arrive ?: JSONObject.NULL).put("leave", v.leave ?: JSONObject.NULL)
        .put("name", v.name ?: JSONObject.NULL).put("road", v.road ?: JSONObject.NULL).put("area", v.area ?: JSONObject.NULL)

    internal fun decodeVisit(o: JSONObject) = Visit(
        o.getDouble("lat"), o.getDouble("lon"),
        if (o.isNull("arrive")) null else o.getLong("arrive"),
        if (o.isNull("leave")) null else o.getLong("leave"),
        o.optString("name").takeIf { !o.isNull("name") && it.isNotBlank() },
        o.optString("road").takeIf { !o.isNull("road") && it.isNotBlank() },
        o.optString("area").takeIf { !o.isNull("area") && it.isNotBlank() },
    )

    internal fun encode(list: List<Visit>): String = JSONArray().apply { list.forEach { put(encodeVisit(it)) } }.toString()

    internal fun decode(json: String): List<Visit> {
        val a = JSONArray(json)
        return (0 until a.length()).mapNotNull { runCatching { decodeVisit(a.getJSONObject(it)) }.getOrNull() }
    }

    private const val KEY_PENDING = "pending_end"
}

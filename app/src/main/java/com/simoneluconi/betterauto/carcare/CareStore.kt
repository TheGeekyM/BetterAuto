package com.simoneluconi.betterauto.carcare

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
 * What car care keeps, on this phone only: the service items, the fuel price and tank size, the last odometer seen
 * (so "Done today" works with the phone in hand), the trip log (a small JSON file, the latest [TripLog.MAX_TRIPS],
 * no coordinates) and the drive being recorded, saved now and then in case the process goes before the session ends.
 */
object CareStore {
    private var prefs: SharedPreferences? = null
    private var file: File? = null

    private val _items = MutableStateFlow(ServiceItem.Defaults)
    val items: StateFlow<List<ServiceItem>> = _items

    private val _trips = MutableStateFlow<List<TripRecord>>(emptyList())
    val trips: StateFlow<List<TripRecord>> = _trips

    private val _fuelPrice = MutableStateFlow(DEFAULT_FUEL_PRICE)
    /** Per litre, in the driver's currency (EGP by default: 92 octane). */
    val fuelPrice: StateFlow<Double> = _fuelPrice

    private val _tankLitres = MutableStateFlow(DEFAULT_TANK_LITRES)
    val tankLitres: StateFlow<Double> = _tankLitres

    private val _fills = MutableStateFlow<List<FillUp>>(emptyList())
    /** The fuel log, oldest first. */
    val fills: StateFlow<List<FillUp>> = _fills

    private val _lastOdometer = MutableStateFlow<Double?>(null)
    val lastOdometer: StateFlow<Double?> = _lastOdometer

    @Synchronized
    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        val p = app.getSharedPreferences("carcare", Context.MODE_PRIVATE)
        prefs = p
        file = File(app.filesDir, "carcare/trips.json")
        _items.value = runCatching { decodeItems(p.getString(KEY_ITEMS, null)) }.getOrNull() ?: ServiceItem.Defaults
        _fuelPrice.value = p.getString(KEY_FUEL_PRICE, null)?.toDoubleOrNull() ?: DEFAULT_FUEL_PRICE
        _tankLitres.value = p.getString(KEY_TANK, null)?.toDoubleOrNull() ?: DEFAULT_TANK_LITRES
        _lastOdometer.value = p.getString(KEY_ODOMETER, null)?.toDoubleOrNull()
        _fills.value = runCatching { decodeFills(p.getString(KEY_FILLS, null)) }.getOrDefault(emptyList())
        _trips.value = runCatching { file?.takeIf { it.exists() }?.readText()?.let(::decodeTrips) }
            .onFailure { EventLog.log("Car care: trip log unreadable ($it)") }.getOrNull().orEmpty()
    }

    fun setItem(item: ServiceItem) {
        val list = _items.value.map { if (it.kind == item.kind) item else it }
        _items.value = list
        prefs?.edit { putString(KEY_ITEMS, encodeItems(list)) }
    }

    fun setFuelPrice(value: Double) {
        _fuelPrice.value = value
        prefs?.edit { putString(KEY_FUEL_PRICE, value.toString()) }
    }

    fun setTankLitres(value: Double) {
        _tankLitres.value = value
        prefs?.edit { putString(KEY_TANK, value.toString()) }
    }

    fun addFill(fill: FillUp) = setFills(_fills.value + fill)

    fun removeFill(fill: FillUp) = setFills(_fills.value - fill)

    private fun setFills(list: List<FillUp>) {
        _fills.value = list
        prefs?.edit { putString(KEY_FILLS, encodeFills(list)) }
    }

    internal fun encodeFills(list: List<FillUp>): String = JSONArray().apply {
        list.forEach { f -> put(JSONObject().put("at", f.at).put("cost", f.cost).apply { f.litres?.let { put("litres", it) } }) }
    }.toString()

    internal fun decodeFills(json: String?): List<FillUp> {
        val a = JSONArray(json ?: return emptyList())
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            FillUp(o.getLong("at"), o.getDouble("cost"), if (o.has("litres")) o.getDouble("litres") else null)
        }
    }

    fun setLastOdometer(km: Double) {
        if (_lastOdometer.value == km) return
        _lastOdometer.value = km
        prefs?.edit { putString(KEY_ODOMETER, km.toString()) }
    }

    fun serviceRemindedDay(): Long = prefs?.getLong(KEY_SERVICE_DAY, Long.MIN_VALUE) ?: Long.MIN_VALUE

    fun setServiceRemindedDay(day: Long) = prefs?.edit { putLong(KEY_SERVICE_DAY, day) }

    @Synchronized
    fun addTrip(trip: TripRecord) {
        val before = _trips.value
        val list = TripLog.add(before, trip)
        if (list == before) return
        _trips.value = list
        runCatching {
            val f = file ?: return
            f.parentFile?.mkdirs()
            val tmp = File(f.path + ".tmp")
            tmp.writeText(encodeTrips(list))
            if (!tmp.renameTo(f)) f.writeText(tmp.readText())
        }.onFailure { EventLog.log("Car care: trip log not saved ($it)") }
    }

    @Synchronized
    fun clearTrips() {
        _trips.value = emptyList()
        runCatching { file?.delete() }
    }

    /** The drive being recorded, as it would be kept now; null clears it. */
    fun setOpenTrip(trip: TripRecord?) = prefs?.edit {
        if (trip == null) remove(KEY_OPEN_TRIP) else putString(KEY_OPEN_TRIP, encodeTrip(trip).toString())
    }

    fun openTrip(): TripRecord? = runCatching { prefs?.getString(KEY_OPEN_TRIP, null)?.let { decodeTrip(JSONObject(it)) } }.getOrNull()

    internal fun encodeItems(list: List<ServiceItem>): String = JSONArray().apply {
        list.forEach {
            put(
                JSONObject().put("kind", it.kind.name).put("on", it.enabled)
                    .put("km", it.intervalKm ?: JSONObject.NULL).put("days", it.intervalDays ?: JSONObject.NULL)
                    .put("lastKm", it.lastKm ?: JSONObject.NULL).put("lastAt", it.lastAt),
            )
        }
    }.toString()

    /** Stored items over the defaults: a kind added later still shows. */
    internal fun decodeItems(json: String?): List<ServiceItem> {
        if (json.isNullOrBlank()) return ServiceItem.Defaults
        val a = JSONArray(json)
        val stored = (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val kind = ServiceKind.entries.firstOrNull { it.name == o.optString("kind") } ?: return@mapNotNull null
            ServiceItem(
                kind, o.optBoolean("on", true),
                o.optInt("km", -1).takeIf { !o.isNull("km") && it > 0 },
                o.optInt("days", -1).takeIf { !o.isNull("days") && it > 0 },
                o.optDouble("lastKm", Double.NaN).takeIf { !o.isNull("lastKm") && it.isFinite() },
                o.optLong("lastAt", 0L),
            )
        }.associateBy { it.kind }
        return ServiceItem.Defaults.map { stored[it.kind] ?: it }
    }

    internal fun encodeTrip(t: TripRecord): JSONObject = JSONObject()
        .put("start", t.start).put("end", t.end).put("km", t.km)
        .put("l", t.litres ?: JSONObject.NULL).put("cost", t.cost ?: JSONObject.NULL)
        .put("from", t.from ?: JSONObject.NULL).put("to", t.to ?: JSONObject.NULL)
        .apply { t.drive?.let { put("drive", encodeDrive(it).put("score", t.score)) } }

    internal fun decodeTrip(o: JSONObject) = TripRecord(
        o.getLong("start"), o.getLong("end"), o.getDouble("km"),
        o.optDouble("l", Double.NaN).takeIf { !o.isNull("l") && it.isFinite() },
        o.optDouble("cost", Double.NaN).takeIf { !o.isNull("cost") && it.isFinite() },
        o.optString("from").takeIf { !o.isNull("from") && it.isNotBlank() },
        o.optString("to").takeIf { !o.isNull("to") && it.isNotBlank() },
        // Absent in trips kept before the driving score: they stay unscored
        o.optJSONObject("drive")?.let(::decodeDrive),
    )

    /** The raw numbers; the score kept beside them is for reading the file, worked out again when loaded. */
    internal fun encodeDrive(d: DriveStats): JSONObject = JSONObject()
        .put("brakes", d.harshBrakes).put("accels", d.harshAccels)
        .put("overMs", d.overMs).put("limitMs", d.limitMs).put("peakOver", d.peakOverKmh)
        .put("idleMs", d.idleMs ?: JSONObject.NULL).put("movingMs", d.movingMs)

    internal fun decodeDrive(o: JSONObject) = DriveStats(
        o.optInt("brakes", 0).coerceAtLeast(0),
        o.optInt("accels", 0).coerceAtLeast(0),
        o.optLong("overMs", 0L).coerceAtLeast(0L),
        o.optLong("limitMs", 0L).coerceAtLeast(0L),
        o.optDouble("peakOver", 0.0).takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
        if (o.isNull("idleMs")) null else o.optLong("idleMs", 0L).coerceAtLeast(0L),
        o.optLong("movingMs", 0L).coerceAtLeast(0L),
    )

    internal fun encodeTrips(list: List<TripRecord>): String = JSONArray().apply { list.forEach { put(encodeTrip(it)) } }.toString()

    internal fun decodeTrips(json: String): List<TripRecord> {
        val a = JSONArray(json)
        return (0 until a.length()).mapNotNull { runCatching { decodeTrip(a.getJSONObject(it)) }.getOrNull() }
    }

    /** 92 octane in Egypt, EGP per litre. */
    const val DEFAULT_FUEL_PRICE = 15.75
    /** A compact car's tank; the driver sets their own on the phone. */
    const val DEFAULT_TANK_LITRES = 45.0

    private const val KEY_ITEMS = "service_items"
    private const val KEY_FUEL_PRICE = "fuel_price"
    private const val KEY_TANK = "tank_litres"
    private const val KEY_ODOMETER = "last_odometer"
    private const val KEY_FILLS = "fill_ups"
    private const val KEY_SERVICE_DAY = "service_reminded_day"
    private const val KEY_OPEN_TRIP = "open_trip"
}

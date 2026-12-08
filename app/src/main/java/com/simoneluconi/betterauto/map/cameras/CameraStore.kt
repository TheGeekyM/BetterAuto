package com.simoneluconi.betterauto.map.cameras

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.simoneluconi.betterauto.BuildConfig
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.map.GeoBox
import com.simoneluconi.betterauto.map.OfflineArea
import com.simoneluconi.betterauto.map.distanceM
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Egypt's speed cameras from OpenStreetMap, kept on the phone (`files/cameras/eg.json`, Overpass's answer as it came)
 * and asked again once a week ([CameraRefresh]). One request each time, for Egypt's box and any offline-map area
 * outside it (none today: both lie inside), with a time limit and a User-Agent naming the app, as Overpass asks
 * (https://dev.overpass-api.de/overpass-doc/en/preface/commons.html). For the map and [CameraWatch]: [cameras],
 * [near], [asGeoJson].
 */
object CameraStore {
    private const val URL = "https://overpass-api.de/api/interpreter"

    /** Egypt, as [OfflineArea.EGYPT] draws it. */
    val EGYPT = GeoBox(22.0, 24.7, 31.7, 36.9)
    private const val QUERY_TIMEOUT_S = 90

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _cameras = MutableStateFlow<List<SpeedCamera>>(emptyList())

    /** Every camera known (empty until the file is read, or with none downloaded yet). */
    val cameras: StateFlow<List<SpeedCamera>> = _cameras

    private var loaded = false

    /** When the last download was tried (in this process): a failure is not tried again at once. */
    @Volatile private var triedAt = 0L

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(QUERY_TIMEOUT_S + 30L, TimeUnit.SECONDS)
        .build()

    /** Reads the cameras kept, then downloads them when due. Any thread; cheap when called again. */
    fun init(context: Context) {
        val app = context.applicationContext
        scope.launch {
            lock.withLock {
                val file = file(app)
                if (!loaded) {
                    loaded = true
                    if (file.exists()) {
                        val list = runCatching { Overpass.parse(file.readText()) }.getOrNull()
                        if (list != null) {
                            _cameras.value = list
                            EventLog.log("Cameras: ${list.size} kept")
                        }
                    }
                }
                val age = if (file.exists()) System.currentTimeMillis() - file.lastModified() else null
                if (CameraRefresh.due(age, unmetered(app), System.currentTimeMillis() - triedAt)) download(file)
            }
        }
    }

    /** The cameras within [radiusM] of a place. */
    fun near(latitude: Double, longitude: Double, radiusM: Double): List<SpeedCamera> =
        _cameras.value.filter { distanceM(latitude, longitude, it.latitude, it.longitude) <= radiusM }

    /**
     * [cameras] (all by default) as a GeoJSON FeatureCollection of points, for a MapLibre source: properties `id`,
     * `maxspeed` (km/h) and `direction` (degrees) when known.
     */
    fun asGeoJson(cameras: List<SpeedCamera> = _cameras.value): String = Overpass.geoJson(cameras)

    /** Egypt's box and the offline areas not inside it. */
    internal fun boxes(): List<GeoBox> = listOf(EGYPT) + OfflineArea.entries.map { it.box }.filterNot { it.inside(EGYPT) }

    private fun GeoBox.inside(other: GeoBox) = south >= other.south && west >= other.west && north <= other.north && east <= other.east

    private fun download(file: File) {
        triedAt = System.currentTimeMillis()
        try {
            val request = Request.Builder().url(URL)
                .header("User-Agent", "BetterAuto/${BuildConfig.VERSION_NAME} (https://github.com/simoneluconi/BetterAuto)")
                .post(FormBody.Builder().add("data", Overpass.query(boxes(), QUERY_TIMEOUT_S)).build())
                .build()
            val text = client.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                r.body?.string().orEmpty()
            }
            val list = Overpass.parse(text) ?: throw IOException("not an answer")
            file.parentFile?.mkdirs()
            val partial = File(file.parentFile, file.name + ".part")
            partial.writeText(text)
            if (!partial.renameTo(file)) throw IOException("not saved")
            _cameras.value = list
            EventLog.log("Cameras: ${list.size} downloaded")
        } catch (e: Exception) {
            EventLog.log("Cameras: download failed (${e.message})")
        }
    }

    private fun file(context: Context) = File(context.filesDir, "cameras/eg.json")

    private fun unmetered(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}

/**
 * When the cameras are downloaded (pure): with none on the phone, at once on any network (about 100 KB); a week old,
 * on Wi-Fi (or another unmetered network), looked at again at each car session; four weeks old, on any. Never within
 * [RETRY_MS] of the last try: a failure waits.
 */
internal object CameraRefresh {
    const val WEEK_MS = 7 * 24 * 3_600_000L
    const val STALE_MS = 4 * WEEK_MS
    const val RETRY_MS = 6 * 3_600_000L

    /** [ageMs]: how old the kept copy is (null: none); [sinceTriedMs]: since the last try in this process. */
    fun due(ageMs: Long?, unmetered: Boolean, sinceTriedMs: Long): Boolean = when {
        sinceTriedMs < RETRY_MS -> false
        ageMs == null -> true
        ageMs >= STALE_MS -> true
        ageMs >= WEEK_MS -> unmetered
        else -> false
    }
}

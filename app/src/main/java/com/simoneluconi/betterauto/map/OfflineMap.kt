package com.simoneluconi.betterauto.map

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.core.content.edit
import com.simoneluconi.betterauto.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The map kept on the phone for driving with no network: an [OfflineArea] downloaded once, from the phone app's
 * Offline map page, as a MapLibre offline region (a tile pyramid on our own style), which the car's map then reads
 * like any tile it saw before.
 *
 * OpenFreeMap publishes a new version of its tiles every week under a new address, and the address our style names
 * ("planet") always points to the newest: the tiles of a download would be found by nobody a week later. So the first
 * download pins the version it took ([pinnedTiles]) and the car's map style uses that one while any area is kept
 * ([MapStyle.json]); deleting the last area lets go of it. Downloads keep to OpenFreeMap's terms: an area within
 * [OfflineTiles.MAX_TILES] and [OfflineTiles.MAX_BYTES], at most [OfflineTiles.MAX_PARALLEL] requests at once,
 * MapLibre's User-Agent naming the app. Main thread (MapLibre calls back there).
 */
object OfflineMap {
    /** One downloaded (or downloading) area, as the phone page shows it. */
    data class Region(
        val id: Long,
        val area: OfflineArea?,
        val maxZoom: Int,
        val complete: Boolean = false,
        val downloading: Boolean = false,
        val doneResources: Long = 0,
        val requiredResources: Long = 0,
        val bytes: Long = 0,
        val problem: Problem? = null,
    )

    /** Why an area is not coming: the server or the network failed, it outgrew OpenFreeMap's limit, no Wi-Fi. */
    enum class Problem { FAILED, TOO_BIG, NO_WIFI }

    private val _regions = MutableStateFlow<List<Region>>(emptyList())
    val regions: StateFlow<List<Region>> = _regions

    private val _wifiOnly = MutableStateFlow(true)

    /** Downloads only on an unmetered network (Wi-Fi): paused on mobile data, resumed on Wi-Fi. */
    val wifiOnly: StateFlow<Boolean> = _wifiOnly

    private var app: Context? = null
    private val live = HashMap<Long, OfflineRegion>()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var throttled = false

    private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    /** MapLibre's requests while a download runs: no more than OpenFreeMap allows at once. */
    private val throttledClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(Dispatcher().apply {
                maxRequests = OfflineTiles.MAX_PARALLEL
                maxRequestsPerHost = OfflineTiles.MAX_PARALLEL
            })
            .build()
    }

    /** The tiles address of the version the kept areas were downloaded from; null with none kept. */
    fun pinnedTiles(context: Context): String? = prefs(context).getString(KEY_TILES, null)

    /** The areas kept, read from MapLibre's database (the page calls this when it opens). */
    fun init(context: Context) {
        val context = context.applicationContext
        _wifiOnly.value = prefs(context).getBoolean(KEY_WIFI_ONLY, true)
        if (app != null) return
        app = context
        manager(context).listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                offlineRegions.orEmpty().forEach { region ->
                    live[region.id] = region
                    put(regionOf(region))
                    region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                        override fun onStatus(status: OfflineRegionStatus?) {
                            if (status != null) update(region.id) { withStatus(status) }
                        }

                        override fun onError(error: String?) = Unit
                    })
                }
                // Areas gone (the app's data cleared by hand): the pin goes with them
                if (offlineRegions.isNullOrEmpty()) unpin(context)
            }

            override fun onError(error: String) {
                EventLog.log("Offline map: areas not read ($error)")
            }
        })
    }

    fun setWifiOnly(context: Context, value: Boolean) {
        _wifiOnly.value = value
        prefs(context).edit { putBoolean(KEY_WIFI_ONLY, value) }
        // Allowed on mobile data now: what waited goes on
        if (!value) _regions.value.filter { it.problem == Problem.NO_WIFI }.forEach { start(context, it.id) }
    }

    /** No Wi-Fi while the download should wait for it. */
    fun mustWait(context: Context): Boolean = _wifiOnly.value && !unmetered(context)

    /** Downloads [area] to [maxZoom]; false when it could not start (not allowed, no Wi-Fi, OpenFreeMap not reached). */
    suspend fun download(context: Context, area: OfflineArea, maxZoom: Int): Boolean {
        val context = context.applicationContext
        init(context)
        if (!area.allowed(maxZoom) || mustWait(context)) return false
        // Every area on the same version, so the style can name one; the first takes this week's
        val tiles = pinnedTiles(context)?.takeIf { _regions.value.isNotEmpty() } ?: try {
            withContext(Dispatchers.IO) { newestTiles() }
        } catch (e: IOException) {
            EventLog.log("Offline map: OpenFreeMap not reached (${e.message})")
            return false
        }
        prefs(context).edit { putString(KEY_TILES, tiles) }
        val manager = manager(context)
        // The style is put in MapLibre's database under an address of ours, so the download finds it there and
        // never asks the network for it
        val now = System.currentTimeMillis() / 1000
        // Times in seconds, as MapLibre takes them
        manager.putResourceWithUrl(STYLE_URL, MapStyle.offline(context, tiles).toByteArray(), now, now + STYLE_KEEP_S, "betterauto", false)
        val box = area.box
        val definition = OfflineTilePyramidRegionDefinition(
            STYLE_URL, LatLngBounds.from(box.north, box.east, box.south, box.west), 0.0, maxZoom.toDouble(),
            context.resources.displayMetrics.density, false,
        )
        val metadata = JSONObject().put(META_AREA, area.name).put(META_ZOOM, maxZoom).toString().toByteArray()
        manager.createOfflineRegion(definition, metadata, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                live[offlineRegion.id] = offlineRegion
                put(regionOf(offlineRegion))
                EventLog.log("Offline map: ${area.name} to zoom $maxZoom, about ${area.tiles(maxZoom)} tiles")
                start(context, offlineRegion.id)
            }

            override fun onError(error: String) {
                EventLog.log("Offline map: area not created ($error)")
                // A pin with no area would keep the map on an old week for nothing
                if (_regions.value.isEmpty()) unpin(context)
            }
        })
        return true
    }

    /** Goes on with an area not finished (paused, or the app closed meanwhile). */
    fun start(context: Context, id: Long) {
        val context = context.applicationContext
        val region = live[id] ?: return
        watchNetwork(context)
        if (mustWait(context)) {
            update(id) { copy(downloading = false, problem = Problem.NO_WIFI) }
            return
        }
        throttle(true)
        region.setObserver(observer(context, id))
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
        update(id) { copy(downloading = true, problem = null) }
    }

    /** Deletes an area; with the last one gone, the map goes back to the newest tiles. */
    fun delete(context: Context, id: Long) {
        val context = context.applicationContext
        val region = live[id] ?: return
        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() {
                live.remove(id)
                _regions.value = _regions.value.filter { it.id != id }
                EventLog.log("Offline map: an area deleted")
                if (_regions.value.isEmpty()) unpin(context)
                idle(context)
            }

            override fun onError(error: String) {
                EventLog.log("Offline map: area not deleted ($error)")
            }
        })
    }

    private fun observer(context: Context, id: Long) = object : OfflineRegion.OfflineRegionObserver {
        override fun onStatusChanged(status: OfflineRegionStatus) {
            val region = live[id] ?: return
            if (status.isComplete) {
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                update(id) { withStatus(status).copy(downloading = false, problem = null) }
                EventLog.log("Offline map: area downloaded, ${status.completedTileCount} tiles, ${status.completedResourceSize / (1024 * 1024)} MB")
                idle(context)
            } else if (status.completedResourceSize > OfflineTiles.MAX_BYTES) {
                // Beyond what OpenFreeMap allows for one download: stopped, what came is kept
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                update(id) { withStatus(status).copy(downloading = false, problem = Problem.TOO_BIG) }
                EventLog.log("Offline map: area stopped at ${status.completedResourceSize / (1024 * 1024)} MB, over OpenFreeMap's limit")
                idle(context)
            } else {
                update(id) { withStatus(status).copy(problem = problem.takeIf { it != Problem.FAILED }) }
            }
        }

        override fun onError(error: OfflineRegionError) {
            // MapLibre tries again by itself; the page says so meanwhile. Only the reason: the message has addresses
            EventLog.log("Offline map: download error (${error.reason})")
            update(id) { copy(problem = Problem.FAILED) }
        }

        override fun mapboxTileCountLimitExceeded(limit: Long) = Unit
    }

    /** Wi-Fi gone with Wi-Fi only: the downloads wait; back on Wi-Fi they go on. */
    private fun watchNetwork(context: Context) {
        if (networkCallback != null) return
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                val free = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                android.os.Handler(android.os.Looper.getMainLooper()).post { onNetwork(context, free) }
            }
        }
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }.onSuccess { networkCallback = callback }
    }

    private fun onNetwork(context: Context, unmetered: Boolean) {
        if (!_wifiOnly.value) return
        for (r in _regions.value) {
            if (!unmetered && r.downloading) {
                live[r.id]?.setDownloadState(OfflineRegion.STATE_INACTIVE)
                update(r.id) { copy(downloading = false, problem = Problem.NO_WIFI) }
                EventLog.log("Offline map: no Wi-Fi, download paused")
            } else if (unmetered && r.problem == Problem.NO_WIFI) {
                start(context, r.id)
            }
        }
        idle(context)
    }

    /** Nothing downloading or waiting: MapLibre's own client back, the network no longer watched. */
    private fun idle(context: Context) {
        val regions = _regions.value
        if (regions.none { it.downloading }) throttle(false)
        if (regions.none { it.downloading || it.problem == Problem.NO_WIFI }) {
            networkCallback?.let { cb -> runCatching { context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
            networkCallback = null
        }
    }

    private fun throttle(on: Boolean) {
        if (throttled == on) return
        throttled = on
        // The car's map shares it meanwhile: a little slower to fill while an area downloads
        HttpRequestUtil.setOkHttpClient(if (on) throttledClient else null)
    }

    private fun unmetered(context: Context): Boolean {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun unpin(context: Context) {
        if (pinnedTiles(context) == null) return
        prefs(context).edit { remove(KEY_TILES) }
        EventLog.log("Offline map: no area kept, back to the newest tiles")
    }

    /** The address of this week's tiles, from OpenFreeMap's TileJSON. */
    private fun newestTiles(): String {
        val request = Request.Builder().url(TILEJSON_URL).header("User-Agent", USER_AGENT).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return tilesOf(response.body?.string().orEmpty()) ?: throw IOException("no tiles in the TileJSON")
        }
    }

    private fun regionOf(region: OfflineRegion): Region {
        val meta = runCatching { JSONObject(String(region.metadata)) }.getOrNull()
        return Region(region.id, OfflineArea.of(meta?.optString(META_AREA)), meta?.optInt(META_ZOOM) ?: 0)
    }

    private fun Region.withStatus(status: OfflineRegionStatus) = copy(
        complete = status.isComplete,
        doneResources = status.completedResourceCount,
        requiredResources = status.requiredResourceCount,
        bytes = status.completedResourceSize,
    )

    private fun put(region: Region) {
        _regions.value = _regions.value.filter { it.id != region.id } + region
    }

    private fun update(id: Long, change: Region.() -> Region) {
        _regions.value = _regions.value.map { if (it.id == id) it.change() else it }
    }

    private fun manager(context: Context): OfflineManager {
        MapLibre.getInstance(context.applicationContext)
        return OfflineManager.getInstance(context.applicationContext)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The first tiles address in a TileJSON, if it is OpenFreeMap's. */
    internal fun tilesOf(tileJson: String): String? = runCatching {
        JSONObject(tileJson).getJSONArray("tiles").getString(0)
    }.getOrNull()?.takeIf { it.startsWith("https://tiles.openfreemap.org/") && "{z}" in it }

    /** The day a pinned version was made ("2026-11-15"), from its address. */
    fun versionDate(tiles: String): String? =
        Regex("/(\\d{4})(\\d{2})(\\d{2})_\\d+").find(tiles)?.destructured?.let { (y, m, d) -> "$y-$m-$d" }

    private const val PREFS = "offline_map"
    private const val KEY_TILES = "tiles"
    private const val KEY_WIFI_ONLY = "wifi_only"
    private const val META_AREA = "area"
    private const val META_ZOOM = "maxZoom"
    private const val TILEJSON_URL = "https://tiles.openfreemap.org/planet"
    private const val USER_AGENT = "BetterAuto (https://github.com/simoneluconi/BetterAuto)"

    /** Ours, never fetched: ".invalid" names no host. */
    private const val STYLE_URL = "https://betterauto.invalid/offline-style.json"
    private const val STYLE_KEEP_S = 10 * 365 * 24 * 3600L
}

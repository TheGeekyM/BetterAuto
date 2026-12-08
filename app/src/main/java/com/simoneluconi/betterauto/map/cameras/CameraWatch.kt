package com.simoneluconi.betterauto.map.cameras

import android.content.Context
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.AssistVoice
import com.simoneluconi.betterauto.assist.WarningDistance
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.roads.RoadInfo
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/**
 * The speed camera ahead, while driving (held by the driving assistant for the car session, as the setting allows):
 * every second the nearest camera within 500 m on the way ([CameraGeometry]: along the route when there is one, else
 * along the road the car is on ([RoadInfo.follow]), else straight ahead), published in [ahead] for the map and said once ("Speed camera in 500 metres, limit 80"),
 * with the camera's limit, else the road's ([RoadInfo]: a stated one, never a guess). Said right after a navigation
 * prompt or a message being read when one is (held, never dropped, the distance worked out as it is said). Main thread.
 */
object CameraWatch {
    private val _ahead = MutableStateFlow<CameraAhead?>(null)

    /** The camera ahead now (null with none, or the setting off). */
    val ahead: StateFlow<CameraAhead?> = _ahead

    /** Until cancelled: follows the setting, and the cameras while it is on. */
    suspend fun watch(context: Context) {
        val settings = LauncherSettings.get(context)
        try {
            settings.assistCameras.collectLatest { on ->
                _ahead.value = null
                if (!on) return@collectLatest
                CameraStore.init(context)
                // The road's limit, for cameras that don't state one
                val release = RoadInfo.request(context)
                try {
                    follow(context)
                } finally {
                    release()
                }
            }
        } finally {
            _ahead.value = null
        }
    }

    private suspend fun follow(context: Context) {
        // The cameras already said, by id: once each, until the car is well past them
        val said = HashSet<Long>()
        // The cameras chimed at (over their limit near them): once each, the same way
        val chimed = HashSet<Long>()
        // A camera held while another voice speaks (a navigation prompt, a message): looked at often, said as it ends
        var holding: Long? = null
        var held = false
        while (true) {
            delay(if (held) HOLD_TICK_MS else TICK_MS)
            held = false
            val cameras = CameraStore.cameras.value
            val fix = MapLocation.fix.value?.takeIf { SystemClock.elapsedRealtime() - it.at < FRESH_MS }
            if (cameras.isEmpty() || fix == null) {
                _ahead.value = null
                continue
            }
            val gone = { id: Long -> cameras.firstOrNull { it.id == id }?.let { distanceM(fix.latitude, fix.longitude, it.latitude, it.longitude) > FORGET_M } ?: true }
            said.removeAll(gone)
            chimed.removeAll(gone)
            val nav = Navigation.state.value?.takeIf { !it.arrived && !it.rerouting }
            val moving = (fix.speedMs ?: 0f) > MOVING_MS
            val found = when {
                nav != null -> {
                    val along = nav.route.cumulative.last() - nav.remainingM
                    CameraGeometry.onRoute(nav.route, along, fix.latitude, fix.longitude, cameras)
                }
                // Standing or crawling, the heading is noise
                moving && fix.bearing != null ->
                    roadAhead(fix.latitude, fix.longitude, fix.bearing.toDouble())?.let { CameraGeometry.onLine(it, cameras) }
                        ?: CameraGeometry.byHeading(fix.latitude, fix.longitude, fix.bearing, cameras)
                else -> null
            }
            if (found == null) {
                _ahead.value = null
                continue
            }
            val (camera, metres) = found
            val limit = camera.maxspeedKmh ?: RoadInfo.state.value?.limit?.kmh?.roundToInt()
            _ahead.value = CameraAhead(camera, metres, limit)
            if (camera.id !in chimed && tooFast((fix.speedMs ?: 0f) * 3.6, limit, metres)) {
                chimed += camera.id
                EventLog.log("Cameras: over the camera's limit near it, chime")
                AssistVoice.chime(loud = true)
            }
            if (camera.id in said || !moving) continue
            // The distance when the voice starts, the fix being up to a second old; too close to be of use: kept quiet
            val spoken = WarningDistance.spoken(
                WarningDistance.now(metres, fix.speedMs, SystemClock.elapsedRealtime() - fix.at), LATE_M, LATE_M, ::rounded,
            )
            if (spoken !is WarningDistance.Spoken.Metres) {
                if (holding == camera.id) EventLog.log("Cameras: one held too long, the car is there")
                said += camera.id
                continue
            }
            // Something else is being said: right after it, not dropped (the distance worked out again then)
            if (!AssistVoice.free(context)) {
                if (holding != camera.id) EventLog.log("Cameras: one ahead waits for the voice")
                holding = camera.id
                held = true
                continue
            }
            val res = AppLocales.voiceContext(context).resources
            val text = if (limit != null) res.getString(R.string.assist_camera_ahead, spoken.metres, limit) else res.getString(R.string.assist_camera_ahead_no_limit, spoken.metres)
            if (AssistVoice.say(context, text)) {
                said += camera.id
                holding = null
                EventLog.log("Cameras: one ahead said${if (limit != null) "" else ", no limit known"}")
            }
        }
    }

    /**
     * The road the car is on, followed [CameraGeometry.AHEAD_M] ahead the way it goes (and onto the roads it joins), as
     * latitude, longitude pairs; null with no road known.
     */
    private fun roadAhead(latitude: Double, longitude: Double, bearing: Double): DoubleArray? {
        val out = ArrayList<Double>()
        var m = 0.0
        while (m <= CameraGeometry.AHEAD_M + ROAD_STEP_M) {
            val p = RoadInfo.follow(latitude, longitude, bearing, m) ?: break
            out += p.latitude
            out += p.longitude
            m += ROAD_STEP_M
        }
        return out.takeIf { it.size >= 4 }?.toDoubleArray()
    }

    /** Over [limit] by more than [OVER_KMH] within [CHIME_M] of the camera: time to brake, said with a loud chime. */
    internal fun tooFast(kmh: Double, limit: Int?, metres: Double): Boolean =
        limit != null && metres <= CHIME_M && kmh > limit + OVER_KMH

    /** The distance as a driver hears it: 50 m steps near, 100 m farther. */
    internal fun rounded(metres: Double): Int {
        val step = if (metres < 300) 50 else 100
        return (Math.round(metres / step) * step).coerceAtLeast(step.toLong()).toInt()
    }

    private const val TICK_MS = 1_000L
    private const val CHIME_M = 300.0
    private const val OVER_KMH = 5
    /** While a camera waits for another voice to end. */
    private const val HOLD_TICK_MS = 150L
    private const val ROAD_STEP_M = 25.0
    private const val FRESH_MS = 5_000L
    private const val MOVING_MS = 4f
    private const val LATE_M = 80.0
    private const val FORGET_M = 1_500.0
}

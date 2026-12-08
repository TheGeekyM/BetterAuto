package com.simoneluconi.betterauto.map.hazards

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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Road hazards while driving (held by the driving assistant for the car session, as the settings allow): keeps the
 * last seconds of the car's track so a report ([report], by voice or the map's button) lands where the bump was felt;
 * every second the nearest saved hazard ahead within about six seconds ([HazardRules.warnDistance], the cameras' way:
 * [HazardGeometry]) said once per pass ("Bump ahead in 200 metres"), right after a navigation prompt or a message being
 * read when one is (held, never dropped, the distance worked out as it is said); "مفيش" said soon after ([gone]) removes it.
 * Main thread.
 */
object HazardWatch {
    private val track = TrackBuffer()

    private val _ahead = MutableStateFlow<Pair<HazardKind, Double>?>(null)

    /** The nearest marked hazard ahead within the warning distance and how far it is (metres), for the map's alert. */
    val ahead: StateFlow<Pair<HazardKind, Double>?> = _ahead

    /** The hazard last warned about and when it was heard (elapsedRealtime), for [gone]. */
    private var warned: Pair<Long, Long>? = null

    /** Until cancelled: follows the two settings. */
    suspend fun watch(context: Context) {
        val settings = LauncherSettings.get(context)
        combine(settings.hazardReports, settings.hazardWarnings) { r, w -> r to w }.collectLatest { (reports, warnings) ->
            track.clear()
            warned = null
            if (!reports && !warnings) return@collectLatest
            HazardStore.init(context)
            // The road under the car: its id for a report, and the way ahead for a warning
            val release = RoadInfo.request(context)
            try {
                coroutineScope {
                    if (reports) launch { follow() }
                    if (warnings) launch { warn(context) }
                }
            } finally {
                release()
            }
        }
    }

    private suspend fun follow() {
        MapLocation.fix.filterNotNull().collect { fix ->
            track.add(TrackPoint(fix.at, fix.latitude, fix.longitude, fix.bearing, RoadInfo.roadId))
        }
    }

    /**
     * A [kind] reported, the bump felt about [HazardRules.VOICE_BACK_MS] (or [HazardRules.TAP_BACK_MS] with [tapped])
     * before [at] (elapsedRealtime: the voice turn's start, the tap): saved where the car was then. The words to
     * answer with (a string id): saved, or why not.
     */
    fun report(context: Context, kind: HazardKind, at: Long, tapped: Boolean = false): Int {
        val settings = LauncherSettings.get(context)
        if (!settings.hazardReports.value) return R.string.hazard_reports_off
        val now = SystemClock.elapsedRealtime()
        val then = at - if (tapped) HazardRules.TAP_BACK_MS else HazardRules.VOICE_BACK_MS
        // The track, else (just started) the position now
        val point = track.newest?.takeIf { now - it.at < FRESH_MS }?.let { track.at(then) }
            ?: MapLocation.fix.value?.takeIf { now - it.at < FRESH_MS }?.let { TrackPoint(it.at, it.latitude, it.longitude, it.bearing, RoadInfo.roadId) }
        if (point == null) {
            EventLog.log("Hazards: a ${kind.key} not saved, no position")
            return R.string.hazard_no_position
        }
        val merged = HazardStore.add(
            context,
            RoadHazard(0, point.latitude, point.longitude, kind, point.bearing, point.roadId, System.currentTimeMillis()),
        )
        EventLog.log("Hazards: a ${kind.key} ${if (merged) "reported again" else "saved"} (${if (tapped) "tap" else "voice"}, ${HazardStore.hazards.value.size} kept)")
        return R.string.hazard_saved
    }

    /** The map's button: [report], then a soft "saved" unless something else is being said; what was said (a string id). */
    fun reportTapped(context: Context, kind: HazardKind, at: Long): Int {
        val said = report(context, kind, at, tapped = true)
        AssistVoice.say(context, AppLocales.voiceContext(context).resources.getString(said))
        return said
    }

    /**
     * "مفيش", "اتصلح" in a voice turn begun at [turnAt]: the hazard warned about just before is removed. False when
     * there was none so recent (nothing removed).
     */
    fun gone(context: Context, turnAt: Long): Boolean {
        val (id, at) = warned ?: return false
        if (!HazardRules.goneInTime(at, turnAt)) return false
        warned = null
        HazardStore.remove(context, id)
        EventLog.log("Hazards: one removed, the driver says it is gone (${HazardStore.hazards.value.size} kept)")
        return true
    }

    private suspend fun warn(context: Context) {
        // Said once each, until the car is well past
        val said = HashSet<Long>()
        // A warning held while another voice speaks (a navigation prompt, a message): looked at often, said as it ends
        var holding: Long? = null
        var held = false
        try { while (true) {
            delay(if (held) HOLD_TICK_MS else TICK_MS)
            held = false
            _ahead.value = null
            val hazards = HazardStore.hazards.value
            val fix = MapLocation.fix.value?.takeIf { SystemClock.elapsedRealtime() - it.at < FRESH_MS }
            if (hazards.isEmpty() || fix == null) continue
            said.removeAll { id -> hazards.firstOrNull { it.id == id }?.let { distanceM(fix.latitude, fix.longitude, it.latitude, it.longitude) > FORGET_M } ?: true }
            // Standing or crawling, the heading is noise
            if ((fix.speedMs ?: 0f) <= MOVING_MS) continue
            val nearAll = hazards.filter { distanceM(fix.latitude, fix.longitude, it.latitude, it.longitude) <= NEAR_M }
            if (nearAll.isEmpty()) continue
            val nav = Navigation.state.value?.takeIf { !it.arrived && !it.rerouting }
            val along = nav?.let { it.route.cumulative.last() - it.remainingM } ?: 0.0
            val road = if (nav == null) fix.bearing?.let { roadAhead(fix.latitude, fix.longitude, it.toDouble()) } else null
            // On screen until the car is over it, said or not
            _ahead.value = HazardGeometry.ahead(
                nearAll, fix.latitude, fix.longitude, fix.bearing, nav?.route, along, road, HazardRules.warnDistance(fix.speedMs),
            )?.let { (h, m) -> h.kind to m }
            val near = nearAll.filter { it.id !in said }
            if (near.isEmpty()) continue
            val (hazard, metres) = HazardGeometry.ahead(
                near, fix.latitude, fix.longitude, fix.bearing, nav?.route, along, road, HazardRules.warnDistance(fix.speedMs),
            ) ?: continue
            val id = hazard.id
            // The distance when the voice starts, the fix being up to a second old
            val spoken = WarningDistance.spoken(
                WarningDistance.now(metres, fix.speedMs, SystemClock.elapsedRealtime() - fix.at), LATE_M, SHORT_M, ::rounded,
            )
            // Too close to be of use: kept quiet
            if (spoken == WarningDistance.Spoken.Late) {
                if (holding == id) EventLog.log("Hazards: a ${hazard.kind.key} held too long, the car is there")
                said += id
                continue
            }
            // Something else is being said: right after it, not dropped (the distance worked out again then)
            if (!AssistVoice.free(context)) {
                if (holding != id) EventLog.log("Hazards: a ${hazard.kind.key} ahead waits for the voice")
                holding = id
                held = true
                continue
            }
            val res = AppLocales.voiceContext(context).resources
            val text = when (spoken) {
                is WarningDistance.Spoken.Metres ->
                    res.getString(when (hazard.kind) { HazardKind.BUMP -> R.string.hazard_ahead_bump; HazardKind.POTHOLE -> R.string.hazard_ahead_pothole; HazardKind.OTHER -> R.string.hazard_ahead_other }, spoken.metres)
                else ->
                    res.getString(when (hazard.kind) { HazardKind.BUMP -> R.string.hazard_ahead_bump_near; HazardKind.POTHOLE -> R.string.hazard_ahead_pothole_near; HazardKind.OTHER -> R.string.hazard_ahead_other_near })
            }
            if (AssistVoice.say(context, text) { warned = id to SystemClock.elapsedRealtime() }) {
                said += id
                holding = null
                warned = id to SystemClock.elapsedRealtime()
                EventLog.log("Hazards: a ${hazard.kind.key} ahead said${if (hazard.count > 1) ", reported ${hazard.count} times" else ""}")
            }
        } } finally {
            _ahead.value = null
        }
    }

    /** The road the car is on, followed ahead the way it goes, as latitude, longitude pairs; null with no road known. */
    private fun roadAhead(latitude: Double, longitude: Double, bearing: Double): DoubleArray? {
        val out = ArrayList<Double>()
        var m = 0.0
        while (m <= HazardRules.WARN_MAX_M + ROAD_STEP_M) {
            val p = RoadInfo.follow(latitude, longitude, bearing, m) ?: break
            out += p.latitude
            out += p.longitude
            m += ROAD_STEP_M
        }
        return out.takeIf { it.size >= 4 }?.toDoubleArray()
    }

    /** The distance as a driver hears it: 50 m steps. */
    internal fun rounded(metres: Double): Int = (Math.round(metres / 50) * 50).coerceAtLeast(50L).toInt()

    private const val TICK_MS = 1_000L
    /** While a warning waits for another voice to end. */
    private const val HOLD_TICK_MS = 150L
    private const val ROAD_STEP_M = 25.0
    private const val FRESH_MS = 5_000L
    private const val MOVING_MS = 4f
    private const val LATE_M = 30.0
    private const val SHORT_M = 80.0
    private const val NEAR_M = 600.0
    private const val FORGET_M = 400.0
}

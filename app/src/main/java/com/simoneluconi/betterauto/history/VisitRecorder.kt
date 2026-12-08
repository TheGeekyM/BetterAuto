package com.simoneluconi.betterauto.history

import android.content.Context
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.map.roads.RoadInfo
import com.simoneluconi.betterauto.settings.LauncherSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Records the visits ([VisitLog]) for the length of each car session: where the drive starts (the first good fix),
 * standstills of 5 minutes or more on the way ([StopDetector]), where it ends, named after the trip's destination or
 * stop when the car stopped near one. Positions come from [MapLocation] (held by
 * [com.simoneluconi.betterauto.assist.DrivingAssist] for the session); never logged. Started from DrivingAssist. Main thread.
 */
object VisitRecorder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    private var session: Job? = null
    /** The session's start, until a position says where it was. */
    private var pendingStart: Long? = null
    private var lastGood: Triple<Double, Double, Long>? = null
    private var detector = StopDetector()
    private var anchorSince: Long? = null
    private var anchorRoad: String? = null

    fun init(context: Context) {
        if (app != null) return
        val context = context.applicationContext
        app = context
        VisitStore.init(context)
        Trip.init(context)
        val settings = LauncherSettings.get(context)
        // A drive the process lost before its end: it ended where it was last saved
        VisitStore.pendingEnd()?.let { end ->
            val at = end.leave
            if (at != null) write(context) { VisitLog.ended(it, at, end.latitude, end.longitude, end.arrive, end.name, end.road) }
            VisitStore.setPendingEnd(null)
        }
        scope.launch {
            settings.historyKeep.collect { keep ->
                if (keep == HistoryKeep.OFF) VisitStore.clear()
                else VisitStore.update { VisitLog.prune(it, System.currentTimeMillis(), keep) }
            }
        }
        scope.launch {
            VehicleData.snapshot.map { it.connected }.distinctUntilChanged().collect { connected ->
                if (connected) started(context) else if (session != null) ended(context)
            }
        }
    }

    private fun started(context: Context) {
        session?.cancel()
        pendingStart = System.currentTimeMillis()
        lastGood = null
        detector = StopDetector()
        anchorSince = null
        anchorRoad = null
        session = scope.launch {
            // No position for a while: the drive starts where the last one ended
            launch {
                delay(START_WAIT_MS)
                applyStart(context, null, null)
            }
            launch { follow(context) }
            while (true) {
                delay(CHECKPOINT_MS)
                checkpoint()
            }
        }
    }

    private fun ended(context: Context) {
        session?.cancel()
        session = null
        val now = System.currentTimeMillis()
        val good = lastGood
        applyStart(context, good?.first, good?.second, good?.third)
        VisitStore.setPendingEnd(null)
        if (good == null) return
        write(context) { VisitLog.ended(it, now, good.first, good.second, detector.stillSince, nameNear(good.first, good.second), anchorRoad) }
        EventLog.log("History: drive ended, ${VisitStore.visits.value.size} stays kept")
    }

    private suspend fun follow(context: Context) {
        MapLocation.fix.collect { fix ->
            if (fix == null || fix.source == MapSource.ESTIMATED || (fix.accuracyM ?: 0f) > ACCURACY_M) return@collect
            // Just arrived, not a position kept from before
            if (SystemClock.elapsedRealtime() - fix.at > FIX_FRESH_MS) return@collect
            val now = System.currentTimeMillis()
            lastGood = Triple(fix.latitude, fix.longitude, now)
            if (pendingStart != null) applyStart(context, fix.latitude, fix.longitude, now)
            val stop = detector.fix(fix.latitude, fix.longitude, now)
            if (stop != null) {
                val road = anchorRoad
                write(context) { VisitLog.stopped(it, stop.from, stop.to, stop.latitude, stop.longitude, nameNear(stop.latitude, stop.longitude), road) }
                EventLog.log("History: a stop of ${(stop.to - stop.from) / 60_000} min kept")
            }
            // The road where the car stands now: the stop's or the end's
            if (detector.stillSince != anchorSince) {
                anchorSince = detector.stillSince
                anchorRoad = RoadInfo.state.value?.name
            } else if (anchorRoad == null) {
                anchorRoad = RoadInfo.state.value?.name
            }
        }
    }

    private fun applyStart(context: Context, lat: Double?, lon: Double?, fixAt: Long? = null) {
        val at = pendingStart ?: return
        pendingStart = null
        val road = RoadInfo.state.value?.name
        write(context) { VisitLog.started(it, at, lat, lon, road, fixAt) }
    }

    /** Where the drive would end now, kept in case the process goes before the session ends. */
    private fun checkpoint() {
        val good = lastGood ?: return
        val now = System.currentTimeMillis()
        VisitStore.setPendingEnd(
            Visit(VisitLog.round(good.first), VisitLog.round(good.second), detector.stillSince, now, nameNear(good.first, good.second), anchorRoad),
        )
    }

    /** The trip's destination or stop the car stopped by. */
    private fun nameNear(lat: Double, lon: Double): String? = Trip.places.value
        .filter { VisitLog.metres(lat, lon, it.latitude, it.longitude) <= TRIP_PLACE_M }
        .minByOrNull { VisitLog.metres(lat, lon, it.latitude, it.longitude) }?.name

    /** [change] kept, older visits out; nothing while the history is off. */
    private fun write(context: Context, change: (List<Visit>) -> List<Visit>) {
        val keep = LauncherSettings.get(context).historyKeep.value
        if (keep == HistoryKeep.OFF) return
        VisitStore.update { VisitLog.prune(change(it), System.currentTimeMillis(), keep) }
    }

    private const val START_WAIT_MS = 3 * 60_000L
    private const val CHECKPOINT_MS = 60_000L
    private const val FIX_FRESH_MS = 5_000L
    private const val ACCURACY_M = 50f
    /** A car park by the destination is still the destination. */
    private const val TRIP_PLACE_M = 300.0
}

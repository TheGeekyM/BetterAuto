package com.simoneluconi.betterauto.carcare

import android.content.Context
import android.content.res.Resources
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.AssistVoice
import com.simoneluconi.betterauto.car.GearPosition
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.roads.LimitGuess
import com.simoneluconi.betterauto.map.roads.RoadInfo
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.voice.cloud.Persona
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The driving score during a car session ([DriveScore] for the rules): feeds the drive's [DriveEvents] from the car's
 * speed (else the GPS's), the road's limit and the rpm, and at the arrival (guidance) or with the gear put in P says the
 * drive's score once, past 5 km ([ScoreSummaryRule], a setting). Nothing when a harsh brake happens: it is only counted
 * and logged, never chimed. Also the answer to "what's my driving score". Started by [CarCare] with the drive. Main thread.
 */
object DriveScoring {
    /** Lives across sessions: a dropped link joins the same drive, already said. */
    private val summary = ScoreSummaryRule()

    /** Follows the drive [trip] (started at [since], wall clock) until cancelled. */
    suspend fun follow(context: Context, trip: TripMeter, since: Long) = coroutineScope {
        // The road's limit, also with the speed warning off (shared: held once for all its users)
        launch {
            val release = RoadInfo.request(context)
            try {
                awaitCancellation()
            } finally {
                release()
            }
        }
        launch {
            // Every sample once, at its own time: the snapshot changes with every other sensor too
            VehicleData.snapshot.map { it.speed }.distinctUntilChanged().collect { s ->
                if (s != null && s.at >= since) trip.events.speed(s.at, s.value.kmh, SpeedSource.CAR)?.let(::logEvent)
            }
        }
        launch {
            MapLocation.fix.collect { fix ->
                if (fix == null || fix.source == MapSource.ESTIMATED) return@collect
                val ms = fix.speedMs ?: return@collect
                val now = System.currentTimeMillis()
                // The car's own speed while it comes: the two are never mixed
                if (carSpeed(now, since) != null) return@collect
                val age = SystemClock.elapsedRealtime() - fix.at
                if (age > FRESH_MS) return@collect
                trip.events.speed(now - age, ms * 3.6, SpeedSource.GPS, fix.accuracyM?.toDouble())?.let(::logEvent)
            }
        }
        launch { watchEnd(context, since) }
        val settings = LauncherSettings.get(context)
        while (true) {
            val now = System.currentTimeMillis()
            val rpm = VehicleData.snapshot.value.rpm?.takeIf { it.at >= since && now - it.at < FRESH_MS }?.value
            // The limit the speed sign shows: a street with none stated gets the guess the driver chose (Settings)
            val limit = LimitGuess.limit(RoadInfo.state.value, settings.unknownLimit.value, settings.fixedLimit.value.kmh)?.kmh
            trip.events.tick(now, speedKmh(now, since), limit, rpm)
            delay(TICK_MS)
        }
    }

    /** Only logged, never said or chimed: a sound at that moment would distract. No place, only the numbers. */
    private fun logEvent(e: HarshEvent) = EventLog.log(
        "Car care: harsh ${if (e.area == DriveArea.BRAKING) "brake" else "acceleration"} " +
            "${"%.1f".format(Locale.US, e.ms2)} m/s² at ${e.kmh.roundToInt()} km/h (${e.source.name.lowercase()})",
    )

    private fun carSpeed(now: Long, since: Long): Double? =
        VehicleData.snapshot.value.speed?.takeIf { it.at >= since && now - it.at < FRESH_MS }?.value?.kmh

    /** The car's speed while fresh, else the GPS's (as the speed warning takes it). */
    private fun speedKmh(now: Long, since: Long): Double? {
        carSpeed(now, since)?.let { return it }
        val fix = MapLocation.fix.value ?: return null
        if (fix.source == MapSource.ESTIMATED || SystemClock.elapsedRealtime() - fix.at > FRESH_MS) return null
        return fix.speedMs?.let { it * 3.6 }
    }

    /** The arrival of a guidance, or the gear put in P: the moment the drive's line fits (the car still listens). */
    private suspend fun watchEnd(context: Context, since: Long) {
        val arrived = Navigation.state.map { it?.arrived == true }.distinctUntilChanged().filter { it }
        val parked = VehicleData.snapshot.map { s -> s.gear?.takeIf { it.at >= since }?.value?.position == GearPosition.PARK }
            .distinctUntilChanged().filter { it }
        merge(arrived, parked).collectLatest { sayScore(context, since) }
    }

    private suspend fun sayScore(context: Context, since: Long) {
        if (!LauncherSettings.get(context).careScoreVoice.value) return
        // After the navigation's own "you have arrived"
        delay(SETTLE_MS)
        val done = withTimeoutOrNull(FREE_WAIT_MS) {
            while (!trySay(context, since)) delay(2_000)
        }
        if (done == null) EventLog.log("Car care: driving score not said, the driver stayed busy")
    }

    /** True when there is nothing (more) to do: said, or not due. */
    private fun trySay(context: Context, since: Long): Boolean {
        // The drive as the log joins it (a dropped link is the same drive), checked again each time
        val trip = CarCare.tripsNow(context).lastOrNull()?.takeIf { it.end >= since } ?: return true
        if (!summary.due(trip)) return true
        val line = summaryLine(context, trip) ?: return true
        if (!(AssistVoice.free(context) && AssistVoice.say(context, line))) return false
        summary.said(trip)
        EventLog.log("Car care: driving score ${trip.score} said")
        return true
    }

    // --- what is said ---------------------------------------------------------------------------------------------

    private fun voiceRes(context: Context) = AppLocales.voiceContext(context).resources

    /** "مشوار هادي يا سام، سكورك ٩٢", "سكورك ٧٤: فرملت جامد ٣ مرات، حاول تهدي شوية". Null without a score. */
    fun summaryLine(context: Context, trip: TripRecord): String? {
        val result = DriveScore.of(trip) ?: return null
        val drive = trip.drive ?: return null
        val res = voiceRes(context)
        val locale = AppLocales.voice(context)
        val score = String.format(locale, "%d", result.score)
        val issue = DriveScore.mainIssue(result)
        if (issue == null) {
            val settings = LauncherSettings.get(context)
            val who = Persona.callName(settings.driverName.value, settings.nicknames.value)
            return if (who != null) res.getString(R.string.care_score_calm_named, who, score) else res.getString(R.string.care_score_calm, score)
        }
        return res.getString(R.string.care_score_issue, score, issueText(res, locale, issue, drive))
    }

    private fun issueText(res: Resources, locale: Locale, area: DriveArea, d: DriveStats): String {
        val n = when (area) {
            DriveArea.BRAKING -> d.harshBrakes
            DriveArea.ACCELERATION -> d.harshAccels
            DriveArea.SPEEDING -> minutes(d.overMs).coerceAtLeast(1)
            DriveArea.IDLING -> minutes(d.idleMs ?: 0L).coerceAtLeast(1)
        }
        val id = when (area) {
            DriveArea.BRAKING -> R.plurals.care_score_brakes
            DriveArea.ACCELERATION -> R.plurals.care_score_accels
            DriveArea.SPEEDING -> R.plurals.care_score_speeding
            DriveArea.IDLING -> R.plurals.care_score_idling
        }
        return res.getQuantityString(id, n, String.format(locale, "%d", n))
    }

    fun minutes(ms: Long): Int = (ms / 60_000.0).roundToInt()

    /** The answer to "سكوري كام الأسبوع ده؟" / "what's my driving score": the week's, the trend, a tip. */
    fun answer(context: Context): String {
        val res = voiceRes(context)
        val locale = AppLocales.voice(context)
        val trips = CarCare.tripsNow(context)
        val (week, before) = DriveScore.weeks(trips, System.currentTimeMillis(), ZoneId.systemDefault(), CarCare.firstDayOfWeek(context))
        val score = week.score ?: return res.getString(R.string.care_score_none)
        val tip = tipText(res, DriveScore.tips(week.result).first())
        val n = String.format(locale, "%d", score)
        val trend = DriveScore.trend(week, before) ?: return res.getString(R.string.care_score_week, n, tip)
        val change = when {
            trend > 0 -> res.getString(R.string.care_score_week_up, String.format(locale, "%d", trend))
            trend < 0 -> res.getString(R.string.care_score_week_down, String.format(locale, "%d", -trend))
            else -> res.getString(R.string.care_score_week_same)
        }
        return res.getString(R.string.care_score_week_trend, n, change, tip)
    }

    fun tipText(res: Resources, tip: DriveTip): String = res.getString(
        when (tip.area) {
            DriveArea.BRAKING -> if (tip.index == 0) R.string.drive_tip_braking_1 else R.string.drive_tip_braking_2
            DriveArea.ACCELERATION -> if (tip.index == 0) R.string.drive_tip_accel_1 else R.string.drive_tip_accel_2
            DriveArea.SPEEDING -> if (tip.index == 0) R.string.drive_tip_speed_1 else R.string.drive_tip_speed_2
            DriveArea.IDLING -> if (tip.index == 0) R.string.drive_tip_idle_1 else R.string.drive_tip_idle_2
            null -> R.string.drive_tip_calm
        },
    )

    private const val TICK_MS = 1_000L
    private const val FRESH_MS = 3_000L
    private const val SETTLE_MS = 4_000L
    private const val FREE_WAIT_MS = 90_000L
}

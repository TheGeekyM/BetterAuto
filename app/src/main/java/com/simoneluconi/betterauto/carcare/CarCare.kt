package com.simoneluconi.betterauto.carcare

import android.content.Context
import android.icu.util.LocaleData
import android.icu.util.ULocale
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.AssistVoice
import com.simoneluconi.betterauto.car.CarControl
import com.simoneluconi.betterauto.car.UnitSystem
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.car.VehicleField
import com.simoneluconi.betterauto.car.VehicleSource
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.map.roads.RoadInfo
import com.simoneluconi.betterauto.phone.PhoneCountry
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

/**
 * Car care for the length of a car session (the car connected, as [VehicleData] says), each part a setting: the tyres
 * checked every [TIRE_POLL_MS] ([TireAlerts], from the head unit's "tires" control when it has one, else the pressures
 * the car's sensors share), the service reminder once a day at the start of a drive ([ServiceRules]), and the drive
 * recorded in the trip log ([TripMeter], [CareStore]). Spoken through [AssistVoice]: a line dropped while the driver is
 * busy is tried again, never counted as said. Started from [com.simoneluconi.betterauto.assist.DrivingAssist]. Main thread.
 */
object CarCare {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var app: Context? = null
    private var session: Job? = null
    private var meter: TripMeter? = null
    private var lastEnd = 0L
    private var sessionStart = 0L

    /** Kept across a reconnection within [TripLog.JOIN_GAP_MS]: a tyre said is not said again for the same drive. */
    private val tires = TireAlerts()

    private val _tireProblems = MutableStateFlow<List<TireProblem>>(emptyList())
    /** What is wrong with the tyres now (the warning chip); empty with no data. */
    val tireProblems: StateFlow<List<TireProblem>> = _tireProblems

    /** Tyre pressures from our head unit app's "tires" control, under the car's own sensors. */
    val HEAD_UNIT = VehicleSource("headunit", R.string.vehicle_source_headunit, 40)

    fun init(context: Context) {
        if (app != null) return
        val context = context.applicationContext
        app = context
        CareStore.init(context)
        // A drive the process lost before its end (killed with the session): kept as far as it was saved
        CareStore.openTrip()?.let {
            CareStore.addTrip(it)
            CareStore.setOpenTrip(null)
        }
        scope.launch {
            VehicleData.snapshot.map { it.connected }.distinctUntilChanged().collect { connected ->
                if (connected) started(context) else if (session != null) ended(context)
            }
        }
    }

    private fun started(context: Context) {
        val now = System.currentTimeMillis()
        session?.cancel()
        sessionStart = now
        if (now - lastEnd > TripLog.JOIN_GAP_MS) tires.reset()
        _tireProblems.value = tires.problems
        val trip = TripMeter(now)
        meter = trip
        val settings = LauncherSettings.get(context)
        session = scope.launch {
            launch { record(context, trip, now) }
            // How the drive goes, for the driving score (kept with the trip, said at the arrival)
            if (settings.careTrips.value || settings.careScoreVoice.value) launch { DriveScoring.follow(context, trip, now) }
            launch { watchTires(context) }
            if (settings.careService.value) launch { serviceReminder(context) }
        }
    }

    private fun ended(context: Context) {
        session?.cancel()
        session = null
        val now = System.currentTimeMillis()
        lastEnd = now
        VehicleData.stop(HEAD_UNIT)
        _tireProblems.value = emptyList()
        val trip = meter ?: return
        meter = null
        // At once: the process may go with the service
        if (LauncherSettings.get(context).careTrips.value) {
            val record = trip.record(now, CareStore.tankLitres.value, CareStore.fuelPrice.value)
            CareStore.addTrip(record)
            EventLog.log("Car care: drive of ${"%.1f".format(Locale.US, record.km)} km${if (record.litres != null) ", fuel known" else ""}" +
                record.drive?.let { d ->
                    ", score ${record.score} (brakes ${d.harshBrakes}, accelerations ${d.harshAccels}, over the limit " +
                        "${DriveScoring.minutes(d.overMs)} of ${DriveScoring.minutes(d.limitMs)} min, idling ${d.idleMs?.let(DriveScoring::minutes) ?: "?"} min)"
                }.orEmpty())
        }
        CareStore.setOpenTrip(null)
    }

    /** Feeds the meter from the car and the GPS; values kept from before the session are not this drive's. */
    private suspend fun record(context: Context, trip: TripMeter, since: Long) = kotlinx.coroutines.coroutineScope {
        val settings = LauncherSettings.get(context)
        launch {
            VehicleData.snapshot.collect { s ->
                s.odometer?.takeIf { it.at >= since }?.let {
                    trip.odometer(it.value.totalKm)
                    CareStore.setLastOdometer(it.value.totalKm)
                }
                s.fuel?.takeIf { it.at >= since }?.value?.levelPercent?.let(trip::fuel)
                s.consumption?.takeIf { it.at >= since }?.value?.shortTermL100km?.let(trip::consumption)
            }
        }
        launch {
            MapLocation.fix.collect { fix ->
                if (fix == null || fix.source == MapSource.ESTIMATED) return@collect
                // Only a fix that just arrived, not one kept from before
                if (SystemClock.elapsedRealtime() - fix.at > FIX_FRESH_MS) return@collect
                if (trip.from == null) trip.from = RoadInfo.state.value?.name
                trip.fix(fix.latitude, fix.longitude, fix.accuracyM?.toDouble(), System.currentTimeMillis())
            }
        }
        launch {
            // Where the drive went: the destination set during it, else the last road known
            Trip.places.collect { places -> places.lastOrNull()?.name?.let { trip.to = it } }
        }
        while (true) {
            delay(CHECKPOINT_MS)
            if (trip.to == null) RoadInfo.state.value?.name?.let { trip.to = it }
            if (settings.careTrips.value) {
                CareStore.setOpenTrip(trip.record(System.currentTimeMillis(), CareStore.tankLitres.value, CareStore.fuelPrice.value))
            }
        }
    }

    private suspend fun watchTires(context: Context) {
        val settings = LauncherSettings.get(context)
        // The head unit says what it offers in its hello, a moment after the session starts
        withTimeoutOrNull(HELLO_WAIT_MS) { CarControl.caps.first { "tires" in it } }
        // The car's audio comes up in the first seconds (the arrival brief waits too): a line said earlier is lost
        val start = sessionStart
        var polledAt = 0L
        while (true) {
            val now = System.currentTimeMillis()
            if (settings.careTires.value) {
                if (now - polledAt >= TIRE_POLL_MS) {
                    polledAt = now
                    val readings = readTires()
                    tires.update(now, readings, settings.tireThreshold.value.bar)
                    _tireProblems.value = tires.problems
                }
                for (problem in tires.due(now).takeIf { now - start >= FIRST_LINE_MS }.orEmpty()) {
                    if (!AssistVoice.free(context)) break
                    if (AssistVoice.say(context, tireLine(context, problem))) {
                        tires.said(problem, now)
                        EventLog.log("Car care: tyre ${problem.pos} ${problem.issue.name.lowercase()} said")
                    }
                    break
                }
            } else {
                _tireProblems.value = emptyList()
            }
            delay(TICK_MS)
        }
    }

    /** The head unit's own tyre data (warnings too), else the pressures the car's sensors share; empty: none. */
    private suspend fun readTires(): List<TireReading> {
        if ("tires" in CarControl.caps.value) {
            val readings = TireUnits.parse(CarControl.request("tires"))
            if (readings.isNotEmpty()) {
                // The vehicle screen's diagram shows them like any car's pressures
                if (readings.size == 4 && readings.all { it.bar != null }) {
                    VehicleData.publish(HEAD_UNIT, VehicleField.TirePressures of readings.sortedBy { it.pos.ordinal }.map { it.bar!! })
                }
                return readings
            }
        }
        val pressures = VehicleData.snapshot.value.tires?.takeIf { System.currentTimeMillis() - it.at < TIRE_FRESH_MS }
        return TireUnits.fromPressures(pressures?.value?.bar)
    }

    private suspend fun serviceReminder(context: Context) {
        // After the arrival brief, and once the odometer had time to come
        delay(SERVICE_DELAY_MS)
        val zone = ZoneId.systemDefault()
        if (!ServiceRules.remindToday(CareStore.serviceRemindedDay(), System.currentTimeMillis(), zone)) return
        val odometer = VehicleData.snapshot.value.odometer?.value?.totalKm
        val now = System.currentTimeMillis()
        val due = CareStore.items.value.filter { it.enabled }
            .map { it to ServiceRules.due(it, odometer, now) }
            .filter { it.second is ServiceDue.Soon || it.second is ServiceDue.Overdue }
            // Overdue first
            .sortedBy { if (it.second is ServiceDue.Overdue) 0 else 1 }
            .take(2)
        if (due.isEmpty()) return
        val text = due.joinToString(". ") { (item, d) -> serviceLine(context, item.kind, d) }
        // Waits for a quiet moment (the brief, a message being read); a line dropped is not a reminder given
        val heard = withTimeoutOrNull(FREE_WAIT_MS) {
            while (!(AssistVoice.free(context) && AssistVoice.say(context, text))) delay(2_000)
            true
        } == true
        if (heard) {
            CareStore.setServiceRemindedDay(ServiceRules.epochDay(now, zone))
            EventLog.log("Car care: service reminder said (${due.joinToString { it.first.kind.name.lowercase() }})")
        }
    }

    // --- what is said ---------------------------------------------------------------------------------------------

    private fun voiceRes(context: Context) = AppLocales.voiceContext(context).resources

    fun tireName(context: Context, pos: TirePos, voice: Boolean = true): String {
        val res = if (voice) voiceRes(context) else context.resources
        return res.getString(
            when (pos) {
                TirePos.FL -> R.string.care_tire_fl
                TirePos.FR -> R.string.care_tire_fr
                TirePos.RL -> R.string.care_tire_rl
                TirePos.RR -> R.string.care_tire_rr
            },
        )
    }

    /** "1.7 bar" or "25 psi", in the voice's digits. */
    fun pressure(context: Context, bar: Double, locale: Locale, voice: Boolean = true): String {
        val res = if (voice) voiceRes(context) else context.resources
        return if (imperial(context)) res.getString(R.string.care_psi, String.format(locale, "%.0f", TireUnits.psi(bar)))
        else res.getString(R.string.care_bar, String.format(locale, "%.1f", bar))
    }

    private fun tireLine(context: Context, p: TireProblem): String {
        val res = voiceRes(context)
        val locale = AppLocales.voice(context)
        val name = tireName(context, p.pos)
        val bar = p.bar
        return when {
            p.issue == TireIssue.LEAK && bar != null -> res.getString(R.string.care_tire_leak, name, pressure(context, bar, locale))
            p.issue == TireIssue.LEAK -> res.getString(R.string.care_tire_leak_plain, name)
            p.issue == TireIssue.LOW && bar != null -> res.getString(R.string.care_tire_low, name, pressure(context, bar, locale))
            else -> res.getString(R.string.care_tire_warning, name)
        }
    }

    fun serviceName(context: Context, kind: ServiceKind, voice: Boolean = true): String {
        val res = if (voice) voiceRes(context) else context.resources
        return res.getString(
            when (kind) {
                ServiceKind.OIL -> R.string.care_service_oil
                ServiceKind.TYRE_ROTATION -> R.string.care_service_rotation
                ServiceKind.BRAKES -> R.string.care_service_brakes
            },
        )
    }

    /** "500 km" (miles with imperial units) or "12 days", in the voice's digits. */
    private fun amount(context: Context, km: Int?, days: Int?, voice: Boolean): String {
        val res = if (voice) voiceRes(context) else context.resources
        val locale = if (voice) AppLocales.voice(context) else AppLocales.formats(context)
        return if (km != null) distance(context, km.toDouble(), locale, voice)
        else res.getString(R.string.care_days, String.format(locale, "%d", days ?: 0))
    }

    fun distance(context: Context, km: Double, locale: Locale, voice: Boolean = true): String {
        val res = if (voice) voiceRes(context) else context.resources
        val value = if (imperial(context)) km / KM_PER_MILE else km
        val text = if (value >= 10 || value == Math.floor(value)) String.format(locale, "%,d", Math.round(value)) else String.format(locale, "%.1f", value)
        return res.getString(if (imperial(context)) R.string.assist_miles else R.string.assist_km, text)
    }

    /** "فاضل ٥٠٠ كيلو على تغيير الزيت", "معاد تغيير الزيت عدى بـ٢٠٠ كيلو". */
    fun serviceLine(context: Context, kind: ServiceKind, due: ServiceDue, voice: Boolean = true): String {
        val res = if (voice) voiceRes(context) else context.resources
        val name = serviceName(context, kind, voice)
        return when (due) {
            is ServiceDue.Soon -> res.getString(R.string.care_service_soon, amount(context, due.km, due.days, voice), name)
            is ServiceDue.Overdue -> res.getString(R.string.care_service_overdue, name, amount(context, due.km, due.days, voice))
            else -> name
        }
    }

    /** The trip log with the drive under way joined in, as it would be kept now. */
    internal fun tripsNow(context: Context): List<TripRecord> {
        CareStore.init(context)
        val open = meter?.record(System.currentTimeMillis(), CareStore.tankLitres.value, CareStore.fuelPrice.value)
        return CareStore.trips.value.let { if (open != null) TripLog.add(it, open) else it }
    }

    /** The answer to "مشيت كام النهارده؟" / "صرفت كام بنزين الشهر ده؟". */
    fun logAnswer(context: Context, period: LogPeriod, fuel: Boolean): String {
        CareStore.init(context)
        val res = voiceRes(context)
        val locale = AppLocales.voice(context)
        val now = System.currentTimeMillis()
        // The drive under way counts too
        val open = meter?.record(now, CareStore.tankLitres.value, CareStore.fuelPrice.value)
        val trips = CareStore.trips.value.let { if (open != null) TripLog.add(it, open) else it }
        val t = TripTotalsRules.totals(trips, period, now, ZoneId.systemDefault(), firstDayOfWeek(context))
        val when_ = res.getString(
            when (period) {
                LogPeriod.TODAY -> R.string.care_period_today
                LogPeriod.WEEK -> R.string.care_period_week
                LogPeriod.MONTH -> R.string.care_period_month
            },
        )
        if (t.trips == 0 || t.km < TripLog.MIN_KM) return res.getString(R.string.care_log_none)
        val km = distance(context, t.km, locale)
        if (!fuel) return res.getString(R.string.care_log_km, km, when_, duration(res, t.hours, locale))
        if (t.fuelTrips == 0) return res.getString(R.string.care_log_fuel_unknown, km, when_)
        return res.getString(
            R.string.care_log_fuel, String.format(locale, "%.1f", t.litres), when_,
            res.getString(R.string.care_money, String.format(locale, "%,.0f", t.cost)),
        )
    }

    fun duration(res: android.content.res.Resources, hours: Double, locale: Locale): String {
        val minutes = Math.round(hours * 60).toInt()
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> res.getString(R.string.care_duration_m, String.format(locale, "%d", m))
            m == 0 -> res.getString(R.string.care_duration_h, String.format(locale, "%d", h))
            else -> res.getString(R.string.care_duration_hm, String.format(locale, "%d", h), String.format(locale, "%d", m))
        }
    }

    /** Where the phone is used: Saturday in Egypt, Monday in Italy. */
    fun firstDayOfWeek(context: Context): DayOfWeek =
        runCatching { WeekFields.of(Locale.Builder().setRegion(PhoneCountry.of(context)).build()).firstDayOfWeek }.getOrDefault(DayOfWeek.MONDAY)

    /** Miles and psi, as the units setting says (Auto: the SIM's country), outside Compose. */
    fun imperial(context: Context): Boolean = when (LauncherSettings.get(context).unitSystem.value) {
        UnitSystem.METRIC -> false
        UnitSystem.IMPERIAL -> true
        UnitSystem.AUTO -> runCatching {
            val where = Locale.Builder().setRegion(PhoneCountry.of(context)).build()
            LocaleData.getMeasurementSystem(ULocale.forLocale(where)) != LocaleData.MeasurementSystem.SI
        }.getOrDefault(false)
    }

    private const val KM_PER_MILE = 1.609344
    private const val TICK_MS = 30_000L
    private const val FIRST_LINE_MS = 8_000L
    const val TIRE_POLL_MS = 2 * 60_000L
    private const val TIRE_FRESH_MS = 5 * 60_000L
    private const val HELLO_WAIT_MS = 15_000L
    private const val CHECKPOINT_MS = 60_000L
    private const val FIX_FRESH_MS = 5_000L
    private const val SERVICE_DELAY_MS = 40_000L
    private const val FREE_WAIT_MS = 5 * 60_000L
}

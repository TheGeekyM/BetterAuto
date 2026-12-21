package com.simoneluconi.betterauto.ui.vehicle

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.AssistStore
import com.simoneluconi.betterauto.assist.ParkedCar
import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.carcare.CarCare
import com.simoneluconi.betterauto.carcare.CareStore
import com.simoneluconi.betterauto.carcare.DriveScore
import com.simoneluconi.betterauto.carcare.DriveScoring
import com.simoneluconi.betterauto.carcare.LogPeriod
import com.simoneluconi.betterauto.carcare.ServiceDue
import com.simoneluconi.betterauto.carcare.ServiceItem
import com.simoneluconi.betterauto.carcare.ServiceKind
import com.simoneluconi.betterauto.carcare.ServiceRules
import com.simoneluconi.betterauto.carcare.TireIssue
import com.simoneluconi.betterauto.carcare.TireUnits
import com.simoneluconi.betterauto.carcare.TripRecord
import com.simoneluconi.betterauto.carcare.TripTotalsRules
import com.simoneluconi.betterauto.history.HistoryKeep
import com.simoneluconi.betterauto.history.PlaceNames
import com.simoneluconi.betterauto.history.Visit
import com.simoneluconi.betterauto.history.VisitDays
import com.simoneluconi.betterauto.history.VisitPlaces
import com.simoneluconi.betterauto.history.VisitStore
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.LocalFormatLocale
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.launcher.carZone
import com.simoneluconi.betterauto.ui.launcher.contentFocus
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.verticalScrollWithBar
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** The pure choices of the "My car" screen. */
internal object MyCarRules {
    /** Lists and scrolling only while the car stands; no data (UNKNOWN) counts as standing, as for the settings. */
    fun showLists(motion: CarMotion): Boolean = motion != CarMotion.MOVING

    /**
     * The service item to name first: the enabled ones overdue (the most overdue first), then those due soon (the
     * nearest first); null when none is due.
     */
    fun nextService(items: List<ServiceItem>, odometerKm: Double?, now: Long): Pair<ServiceKind, ServiceDue>? =
        items.filter { it.enabled }.map { it.kind to ServiceRules.due(it, odometerKm, now) }
            .filter { it.second is ServiceDue.Overdue || it.second is ServiceDue.Soon }
            .sortedWith(compareBy({ if (it.second is ServiceDue.Overdue) 0 else 1 }, { urgency(it.second) }))
            .firstOrNull()

    /** Overdue: more past first; soon: less left first. Days weigh like 50 km so the two kinds of item can be ranked. */
    private fun urgency(due: ServiceDue): Int = when (due) {
        is ServiceDue.Overdue -> -((due.km ?: 0) + (due.days ?: 0) * KM_PER_DAY)
        is ServiceDue.Soon -> (due.km ?: 0) + (due.days ?: 0) * KM_PER_DAY
        else -> Int.MAX_VALUE
    }

    /** Items are turned on but none has a last time to count from (the default oil change, never recorded). */
    fun nothingRecorded(items: List<ServiceItem>, odometerKm: Double?, now: Long): Boolean {
        val enabled = items.filter { it.enabled }
        return enabled.isNotEmpty() && enabled.all { ServiceRules.due(it, odometerKm, now) == ServiceDue.Unknown }
    }

    /** One row of cards only where each still gets [MIN_CARD_WIDTH_DP]: else two columns. */
    fun columns(cards: Int, widthDp: Float): Int = when {
        cards <= 1 -> 1
        widthDp / cards >= MIN_CARD_WIDTH_DP -> cards
        else -> 2
    }

    /** Today's driving score: the drives started today, weighted by distance; null with no scored drive. */
    fun todayScore(trips: List<TripRecord>, now: Long, zone: ZoneId): Int? =
        DriveScore.week(trips, TripTotalsRules.since(LogPeriod.TODAY, now, zone, DayOfWeek.MONDAY)).score

    /** The last drive kept, the latest to end. */
    fun lastTrip(trips: List<TripRecord>): TripRecord? = trips.maxByOrNull { it.end }

    private const val KM_PER_DAY = 50
    private const val MIN_CARD_WIDTH_DP = 340f
}

/** One big card of the screen: what it is, the value, a line under it. */
private data class Headline(val icon: ImageVector, val title: String, val value: String, val detail: String?, val warning: Boolean = false)

/**
 * "My car": what the phone keeps about the car, read from the same stores as the phone app's cards (trip log and
 * driving score, the parked car, "My days", service items and tyres); nothing new is stored. While the car moves only
 * four big cards (last trip, today's score, where it was parked, next service); the lists, scrolling and the day's
 * places only while it stands ([MyCarRules.showLists]). Each part shows only while its setting is on, as on the phone.
 * The places are named from what the phone already knows: the geocoder is never asked from here.
 */
@Composable
fun MyCarScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    LaunchedEffect(Unit) {
        CareStore.init(context)
        AssistStore.init(context)
        VisitStore.init(context)
    }
    val settings = remember { LauncherSettings.get(context) }
    val motion by CarMotionState.state.collectAsStateWithLifecycle()
    val lists = MyCarRules.showLists(motion)
    val tripsOn by settings.careTrips.collectAsStateWithLifecycle()
    val serviceOn by settings.careService.collectAsStateWithLifecycle()
    val parkedOn by settings.assistParked.collectAsStateWithLifecycle()
    val trips by CareStore.trips.collectAsStateWithLifecycle()
    val items by CareStore.items.collectAsStateWithLifecycle()
    val parked by AssistStore.parked.collectAsStateWithLifecycle()
    // Only the odometer: the snapshot itself changes with every sensor reading
    val live by remember { VehicleData.snapshot.map { it.odometer?.value?.totalKm } }.collectAsStateWithLifecycle(null)
    val stored by CareStore.lastOdometer.collectAsStateWithLifecycle()
    val odometer = live ?: stored
    val locale = LocalFormatLocale.current
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()

    val headlines = buildList {
        if (tripsOn) {
            val last = MyCarRules.lastTrip(trips)
            add(
                Headline(
                    CarIcons.Fuel, stringResource(R.string.mycar_last_trip),
                    last?.let { CarCare.distance(context, it.km, locale, voice = false) } ?: "–",
                    last?.let { tripWhen(context, it) } ?: stringResource(R.string.mycar_no_trips),
                ),
            )
            val score = remember(trips) { MyCarRules.todayScore(trips, now, zone) }
            add(
                Headline(
                    CarIcons.Gauge, stringResource(R.string.mycar_today_score),
                    score?.let { String.format(locale, "%d", it) } ?: "–",
                    if (score == null) stringResource(R.string.mycar_no_score) else null,
                    warning = score != null && score < 60,
                ),
            )
        }
        if (parkedOn) {
            val car = parked
            add(
                Headline(
                    CarIcons.Parking, stringResource(R.string.mycar_parking),
                    car?.let { it.road ?: whenText(context, it.at) } ?: "–",
                    car?.let { parkedSince(context, it) } ?: stringResource(R.string.mycar_no_parking),
                ),
            )
        }
        if (serviceOn) {
            val next = MyCarRules.nextService(items, odometer, now)
            val idle = when {
                items.none { it.enabled } -> "–"
                MyCarRules.nothingRecorded(items, odometer, now) -> stringResource(R.string.mycar_service_unknown)
                else -> stringResource(R.string.care_up_to_date)
            }
            add(
                Headline(
                    CarIcons.Engine, stringResource(R.string.mycar_next_service),
                    next?.let { CarCare.serviceName(context, it.first, voice = false) } ?: idle,
                    next?.let { CarCare.serviceLine(context, it.first, it.second, voice = false) },
                    warning = next?.second is ServiceDue.Overdue,
                ),
            )
        }
    }

    Column(
        modifier
            .carZone()
            .glass(RoundedCornerShape(32.dp))
            .clip(RoundedCornerShape(32.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(56.dp).background(colors.surface2, CircleShape), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.Car, colors.text, Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f)) {
                CarLabel(stringResource(R.string.nav_my_car), 26.sp, colors.text, weight = FontWeight.ExtraBold)
                if (!lists) CarLabel(stringResource(R.string.mycar_moving_note), 18.sp, colors.text2, maxLines = 2)
            }
        }
        if (headlines.isEmpty() && !lists) {
            CarLabel(stringResource(R.string.mycar_all_off), 19.sp, colors.text2, maxLines = 3)
        } else if (!lists) {
            // Driving: the four cards share the whole screen, nothing scrolls
            HeadlineGrid(headlines, Modifier.weight(1f).fillMaxWidth())
        } else {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScrollWithBar(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (headlines.isNotEmpty()) HeadlineGrid(headlines, Modifier.fillMaxWidth().height(HEADLINES_HEIGHT))
                if (tripsOn) TripsSection(context, trips, locale, now, zone)
                DaysSection(context, trips, locale, now, zone)
                if (serviceOn) ServiceSection(context, items, odometer, now)
                TyresSection(context, locale)
                if (headlines.isEmpty()) CarLabel(stringResource(R.string.mycar_all_off), 19.sp, colors.text2, maxLines = 3)
            }
        }
    }
}

/** Two columns (all in one row on a very wide screen), the rows sharing the height. */
@Composable
private fun HeadlineGrid(cards: List<Headline>, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val columns = MyCarRules.columns(cards.size, maxWidth.value)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            cards.chunked(columns).forEachIndexed { row, chunk ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    chunk.forEachIndexed { column, card ->
                        HeadlineCard(card, Modifier.weight(1f).fillMaxHeight().contentFocus(enabled = row == 0 && column == 0))
                    }
                    // A last row with one card keeps the column width
                    repeat(columns - chunk.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun HeadlineCard(card: Headline, modifier: Modifier) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            // Focusable so the knob can reach the screen; nothing to do on a press
            .carClickable(shape, card.title) {}
            .background(if (card.warning) WarningAmber.copy(alpha = 0.18f) else colors.surface2, shape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CarIcon(card.icon, if (card.warning) WarningAmber else colors.accent, Modifier.size(26.dp))
            CarLabel(card.title, 18.sp, colors.text2, Modifier.weight(1f), weight = FontWeight.Bold)
        }
        CarLabel(card.value, 36.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true)
        card.detail?.let { CarLabel(it, 18.sp, colors.text2, maxLines = 2, tabularNumbers = true) }
    }
}

/** A titled card of the standing view; focusable so turning the knob scrolls through them. */
@Composable
private fun InfoSection(icon: ImageVector, title: String, content: @Composable () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .carClickable(shape, title) {}
            .background(colors.surface2, shape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CarIcon(icon, colors.text2, Modifier.size(24.dp))
            CarLabel(title, 21.sp, colors.text, Modifier.weight(1f), weight = FontWeight.Bold)
        }
        content()
    }
}

@Composable
private fun Line(label: String, value: String, warning: Boolean = false) {
    val colors = LocalCarColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CarLabel(label, 18.sp, colors.text2, Modifier.weight(1f), maxLines = 2)
        CarLabel(value, 19.sp, if (warning) WarningAmber else colors.text, Modifier.weight(1f), weight = FontWeight.Bold, tabularNumbers = true, maxLines = 3)
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalCarColors.current.line))
}

@Composable
private fun TripsSection(context: Context, trips: List<TripRecord>, locale: Locale, now: Long, zone: ZoneId) {
    val firstDay = remember { CarCare.firstDayOfWeek(context) }
    InfoSection(CarIcons.Fuel, stringResource(R.string.care_trips_title)) {
        if (trips.isEmpty()) {
            CarLabel(stringResource(R.string.care_trips_none), 18.sp, LocalCarColors.current.text2, maxLines = 3)
            return@InfoSection
        }
        for (period in LogPeriod.entries) {
            val t = TripTotalsRules.totals(trips, period, now, zone, firstDay)
            val facts = listOfNotNull(
                CarCare.distance(context, t.km, locale, voice = false),
                CarCare.duration(context.resources, t.hours, locale),
                if (t.fuelTrips > 0) stringResource(R.string.care_litres, String.format(locale, "%.1f", t.litres)) else null,
                if (t.fuelTrips > 0) stringResource(R.string.care_money, String.format(locale, "%,.0f", t.cost)) else null,
            )
            Line(stringResource(periodLabel(period)), facts.joinToString(" · "))
            Hairline()
        }
        val (week, _) = remember(trips) { DriveScore.weeks(trips, now, zone, firstDay) }
        week.score?.let { score ->
            Line(stringResource(R.string.care_score_title), String.format(locale, "%d", score), warning = score < 60)
            val s = week.stats
            Line(stringResource(R.string.care_score_brakes_label), String.format(locale, "%d", s.harshBrakes))
            Line(stringResource(R.string.care_score_accels_label), String.format(locale, "%d", s.harshAccels))
            Line(stringResource(R.string.care_score_speeding_label), stringResource(R.string.care_score_minutes, String.format(locale, "%d", DriveScoring.minutes(s.overMs))))
            Hairline()
        }
        CarLabel(stringResource(R.string.care_trips_recent), 18.sp, LocalCarColors.current.text2, weight = FontWeight.Bold)
        trips.takeLast(RECENT_TRIPS).asReversed().forEachIndexed { i, trip ->
            if (i > 0) Hairline()
            TripRow(context, trip, locale)
        }
    }
}

@Composable
private fun TripRow(context: Context, trip: TripRecord, locale: Locale) {
    val colors = LocalCarColors.current
    val facts = listOfNotNull(
        CarCare.distance(context, trip.km, locale, voice = false),
        CarCare.duration(context.resources, trip.durationMs / 3_600_000.0, locale),
        trip.litres?.let { stringResource(R.string.care_litres, String.format(locale, "%.1f", it)) },
        trip.score?.let { stringResource(R.string.care_score_trip, String.format(locale, "%d", it)) },
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        CarLabel(tripWhen(context, trip), 19.sp, colors.text, weight = FontWeight.Bold, maxLines = 2)
        CarLabel(facts.joinToString(" · "), 18.sp, colors.text2, tabularNumbers = true, maxLines = 2)
    }
}

/** "My days" for one day, a day earlier or later by the two buttons; shown while the history is kept or holds some. */
@Composable
private fun DaysSection(context: Context, trips: List<TripRecord>, locale: Locale, now: Long, zone: ZoneId) {
    val colors = LocalCarColors.current
    val keep by LauncherSettings.get(context).historyKeep.collectAsStateWithLifecycle()
    val visits by VisitStore.visits.collectAsStateWithLifecycle()
    if (keep == HistoryKeep.OFF && visits.isEmpty()) return
    var back by remember { mutableIntStateOf(0) }
    val today = LocalDate.now(zone)
    val date = today.minusDays(back.toLong())
    val home = remember(visits) { VisitPlaces.home(visits) }
    val known = remember(visits) { VisitPlaces.known(context) }
    fun name(v: Visit) = VisitPlaces.label(context.resources, PlaceNames.pick(v, home, known))
    val stays = VisitDays.day(visits, date, zone, now)
    InfoSection(CarIcons.Map, stringResource(R.string.history_card_title)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(stringResource(R.string.option_day_earlier)) { back++ }
            CarLabel(dayLabel(context, date, today), 19.sp, colors.text, Modifier.weight(1f), weight = FontWeight.Bold, shrinkToFit = true)
            if (back > 0) Pill(stringResource(R.string.option_day_later)) { back-- }
        }
        val day = VisitDays.bounds(date, zone)
        val km = trips.filter { it.start in day }.sumOf { it.km }
        if (km > 0) CarLabel(stringResource(R.string.history_card_km, CarCare.distance(context, km, locale, voice = false)), 18.sp, colors.text2)
        if (stays.isEmpty()) CarLabel(stringResource(R.string.history_card_none), 18.sp, colors.text2, maxLines = 2)
        stays.forEachIndexed { i, s ->
            if (i > 0) Hairline()
            fun t(at: Long) = DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME)
            val from = s.from
            val to = s.to
            val time = when {
                s.open && from != null -> stringResource(R.string.history_card_since, t(from))
                from != null && to != null -> "${t(from)} – ${t(to)}"
                from != null -> t(from)
                to != null -> stringResource(R.string.history_card_until, t(to))
                else -> ""
            }
            Line(time, name(s.visit))
        }
    }
}

@Composable
private fun ServiceSection(context: Context, items: List<ServiceItem>, odometer: Double?, now: Long) {
    val enabled = items.filter { it.enabled }
    InfoSection(CarIcons.Engine, stringResource(R.string.mycar_service)) {
        if (enabled.isEmpty()) {
            CarLabel(stringResource(R.string.mycar_service_none), 18.sp, LocalCarColors.current.text2, maxLines = 2)
            return@InfoSection
        }
        enabled.forEachIndexed { i, item ->
            if (i > 0) Hairline()
            val due = ServiceRules.due(item, odometer, now)
            val status = when (due) {
                is ServiceDue.Soon, is ServiceDue.Overdue -> CarCare.serviceLine(context, item.kind, due, voice = false)
                ServiceDue.Ok -> stringResource(R.string.care_up_to_date)
                ServiceDue.Unknown -> stringResource(R.string.mycar_service_unknown)
            }
            Line(CarCare.serviceName(context, item.kind, voice = false), status, warning = due is ServiceDue.Overdue)
        }
    }
}

/** The tyres' problems now and the pressures the car shares; nothing while the tyre check is off. */
@Composable
private fun TyresSection(context: Context, locale: Locale) {
    val on by LauncherSettings.get(context).careTires.collectAsStateWithLifecycle()
    val problems by CarCare.tireProblems.collectAsStateWithLifecycle()
    val bar by remember { VehicleData.snapshot.map { it.tires?.value?.bar } }.collectAsStateWithLifecycle(null)
    if (!on) return
    val readings = TireUnits.fromPressures(bar).filter { it.bar != null }
    InfoSection(CarIcons.Tire, stringResource(R.string.mycar_tyres)) {
        for (p in problems) {
            val name = CarCare.tireName(context, p.pos, voice = false)
            val text = when {
                p.issue == TireIssue.LEAK -> stringResource(R.string.care_chip_leak, name)
                p.issue == TireIssue.LOW && p.bar != null -> stringResource(R.string.care_chip_low, name, CarCare.pressure(context, p.bar, locale, voice = false))
                else -> stringResource(R.string.care_chip_warning, name)
            }
            CarLabel(text, 19.sp, WarningAmber, weight = FontWeight.Bold, maxLines = 2)
        }
        if (problems.isEmpty() && readings.isNotEmpty()) CarLabel(stringResource(R.string.mycar_tyres_ok), 18.sp, LocalCarColors.current.text2)
        readings.forEach { r -> Line(CarCare.tireName(context, r.pos, voice = false), CarCare.pressure(context, r.bar!!, locale, voice = false)) }
        if (problems.isEmpty() && readings.isEmpty()) CarLabel(stringResource(R.string.mycar_tyres_none), 18.sp, LocalCarColors.current.text2, maxLines = 2)
    }
}

@Composable
private fun Pill(label: String, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .carClickable(shape, label, onClick = onClick)
            .glass(shape)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        CarLabel(label, 18.sp, colors.text, weight = FontWeight.Bold)
    }
}

/** "Tue 18:40 · Via Roma → Corso Italia". */
internal fun tripWhen(context: Context, trip: TripRecord): String {
    val route = listOfNotNull(trip.from, trip.to).distinct().joinToString(" → ")
    val time = whenText(context, trip.start)
    return if (route.isEmpty()) time else "$time · $route"
}

/** The time, with the date when not today. */
internal fun whenText(context: Context, at: Long): String {
    val flags = DateUtils.FORMAT_SHOW_TIME or if (DateUtils.isToday(at)) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL
    return DateUtils.formatDateTime(context, at, flags)
}

/** "Parked since 18:40" under the road (or the time alone when the road had no name). */
internal fun parkedSince(context: Context, car: ParkedCar): String = context.getString(R.string.assist_parked_card_time, whenText(context, car.at))

private fun periodLabel(period: LogPeriod) = when (period) {
    LogPeriod.TODAY -> R.string.care_period_today
    LogPeriod.WEEK -> R.string.care_period_week
    LogPeriod.MONTH -> R.string.care_period_month
}

private fun dayLabel(context: Context, date: LocalDate, today: LocalDate): String = when (today.toEpochDay() - date.toEpochDay()) {
    0L -> context.getString(R.string.history_today)
    1L -> context.getString(R.string.history_yesterday)
    else -> DateUtils.formatDateTime(
        context, date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
    )
}

private const val RECENT_TRIPS = 10
/** Standing, the cards above the lists: two rows of them, or one row on a very wide screen. */
private val HEADLINES_HEIGHT = 300.dp

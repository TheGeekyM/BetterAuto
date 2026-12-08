package com.simoneluconi.betterauto.carcare

import androidx.compose.ui.res.pluralStringResource
import com.simoneluconi.betterauto.ui.theme.glassKey
import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.PhoneSwitch
import com.simoneluconi.betterauto.PillButton
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.smarthome.PhoneTextField
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import kotlinx.coroutines.flow.map
import java.time.ZoneId
import java.util.Locale

// --- in the car ------------------------------------------------------------------------------------------------

/** The status bar's tyre light, only while a tyre is low or warned about: opens the vehicle screen. */
@Composable
fun TireWarningLight(settings: LauncherSettings) {
    val problems by CarCare.tireProblems.collectAsStateWithLifecycle()
    if (problems.isEmpty()) return
    Box(
        Modifier
            .carClickable(CircleShape, stringResource(R.string.care_tire_light)) { settings.setSection(Section.VEHICLE) }
            .background(WarningAmber.copy(alpha = 0.22f), CircleShape)
            .size(52.dp),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(CarIcons.Tire, WarningAmber, Modifier.size(28.dp))
    }
}

/** The service items due soon or overdue now (enabled ones, with the reminders on). */
@Composable
private fun rememberServiceDue(): List<Pair<ServiceKind, ServiceDue>> {
    val context = LocalContext.current
    LaunchedEffect(Unit) { CareStore.init(context) }
    val on by LauncherSettings.get(context).careService.collectAsStateWithLifecycle()
    val items by CareStore.items.collectAsStateWithLifecycle()
    // Only the odometer: the snapshot itself changes with every sensor reading
    val live by remember { VehicleData.snapshot.map { it.odometer?.value?.totalKm } }.collectAsStateWithLifecycle(null)
    val stored by CareStore.lastOdometer.collectAsStateWithLifecycle()
    if (!on) return emptyList()
    val now = System.currentTimeMillis()
    return items.filter { it.enabled }.map { it.kind to ServiceRules.due(it, live ?: stored, now) }
        .filter { it.second is ServiceDue.Soon || it.second is ServiceDue.Overdue }
}

/** Above the vehicle overview: a chip per tyre problem and per service due. Nothing when all is well. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CarCareChips(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val tires by CarCare.tireProblems.collectAsStateWithLifecycle()
    val service = rememberServiceDue()
    if (tires.isEmpty() && service.isEmpty()) return
    val locale = AppLocales.formats(context)
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tires.forEach { p ->
            val name = CarCare.tireName(context, p.pos, voice = false)
            val text = when {
                p.issue == TireIssue.LEAK -> stringResource(R.string.care_chip_leak, name)
                p.issue == TireIssue.LOW && p.bar != null -> stringResource(R.string.care_chip_low, name, CarCare.pressure(context, p.bar, locale, voice = false))
                else -> stringResource(R.string.care_chip_warning, name)
            }
            Chip(CarIcons.Tire, text)
        }
        service.forEach { (kind, due) -> Chip(CarIcons.Engine, CarCare.serviceLine(context, kind, due, voice = false)) }
    }
}

@Composable
private fun Chip(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    val colors = LocalCarColors.current
    Row(
        Modifier
            .background(WarningAmber.copy(alpha = 0.22f), RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CarIcon(icon, WarningAmber, Modifier.size(22.dp))
        CarLabel(text, 18.sp, colors.text, weight = FontWeight.Bold)
    }
}

// --- the phone app ---------------------------------------------------------------------------------------------

/** The phone app's "Trips & fuel" card: today / this week / this month, then the latest drives. Hidden while off. */
@Composable
fun TripsCard() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    LaunchedEffect(Unit) { CareStore.init(context) }
    val on by LauncherSettings.get(context).careTrips.collectAsStateWithLifecycle()
    val trips by CareStore.trips.collectAsStateWithLifecycle()
    val price by CareStore.fuelPrice.collectAsStateWithLifecycle()
    if (!on) return
    val locale = AppLocales.formats(context)
    val now = System.currentTimeMillis()
    val zone = ZoneId.systemDefault()
    val firstDay = remember { CarCare.firstDayOfWeek(context) }
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).glassKey(CircleShape), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.Fuel, colors.text, Modifier.size(22.dp))
            }
            CarLabel(stringResource(R.string.care_trips_title), 18.sp, colors.text, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        if (trips.isEmpty()) {
            CarLabel(stringResource(R.string.care_trips_none), 15.sp, colors.text2, maxLines = 3)
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (period in LogPeriod.entries) {
                val t = TripTotalsRules.totals(trips, period, now, zone, firstDay)
                Column(
                    Modifier.weight(1f).glassKey(RoundedCornerShape(18.dp)).padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CarLabel(stringResource(periodLabel(period)), 14.sp, colors.text2, weight = FontWeight.Bold, shrinkToFit = true)
                    CarLabel(CarCare.distance(context, t.km, locale, voice = false), 19.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true)
                    CarLabel(hm(t.hours), 14.sp, colors.text2, tabularNumbers = true)
                    if (t.fuelTrips > 0) {
                        CarLabel(stringResource(R.string.care_litres, String.format(locale, "%.1f", t.litres)), 14.sp, colors.text2, tabularNumbers = true)
                        CarLabel(stringResource(R.string.care_money, String.format(locale, "%,.0f", t.cost)), 14.sp, colors.text2, tabularNumbers = true, shrinkToFit = true)
                    }
                }
            }
        }
        WeekBars(TripTotalsRules.byDay(trips, now, zone, firstDay), firstDay, locale)
        CarLabel(stringResource(R.string.care_trips_recent), 15.sp, colors.text2, weight = FontWeight.Bold)
        trips.takeLast(RECENT).asReversed().forEachIndexed { i, trip ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
            TripRow(context, trip, locale)
        }
        CarLabel(stringResource(R.string.care_trips_price, String.format(locale, "%.2f", price)), 13.sp, colors.text2, maxLines = 2)
    }
}

/**
 * The fuel log (phone): a fill-up typed in as it is paid (the amount, the litres if known), this month's spend and
 * the fuel cost per km, worked out from the fill-ups and the trips between them; the last ones, each removable.
 */
@Composable
fun FuelLogCard() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    LaunchedEffect(Unit) { CareStore.init(context) }
    val fills by CareStore.fills.collectAsStateWithLifecycle()
    val trips by CareStore.trips.collectAsStateWithLifecycle()
    val locale = AppLocales.formats(context)
    val s = FuelLogRules.summary(fills, trips, System.currentTimeMillis(), ZoneId.systemDefault())
    var paid by remember { mutableStateOf("") }
    var litres by remember { mutableStateOf("") }
    fun money(v: Double, pattern: String = "%,.0f") = context.getString(R.string.care_money, String.format(locale, pattern, v))
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).glassKey(CircleShape), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.FuelPump, colors.text, Modifier.size(22.dp))
            }
            CarLabel(stringResource(R.string.fuel_log_title), 18.sp, colors.text, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((label, value, detail) in listOf(
                Triple(stringResource(R.string.care_period_month), money(s.monthCost), pluralStringResource(R.plurals.fuel_log_fills, s.monthFills, s.monthFills)),
                Triple(stringResource(R.string.fuel_log_per_km), s.perKm?.let { money(it, "%.2f") } ?: "–", if (s.perKm == null) stringResource(R.string.fuel_log_per_km_wait) else ""),
            )) {
                Column(
                    Modifier.weight(1f).glassKey(RoundedCornerShape(18.dp)).padding(horizontal = 10.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CarLabel(label, 14.sp, colors.text2, weight = FontWeight.Bold, shrinkToFit = true)
                    CarLabel(value, 19.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true)
                    if (detail.isNotEmpty()) CarLabel(detail, 13.sp, colors.text2, maxLines = 2)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PhoneTextField(paid, { paid = it }, stringResource(R.string.fuel_log_paid_hint), keyboard = KeyboardType.Decimal) }
            Box(Modifier.weight(1f)) { PhoneTextField(litres, { litres = it }, stringResource(R.string.fuel_log_litres_hint), keyboard = KeyboardType.Decimal) }
        }
        PillButton(stringResource(R.string.fuel_log_add), primary = true, modifier = Modifier.fillMaxWidth()) {
            val cost = parseAmount(paid)?.takeIf { it > 0 } ?: return@PillButton
            CareStore.addFill(FillUp(System.currentTimeMillis(), cost, parseAmount(litres)?.takeIf { it > 0 }))
            paid = ""
            litres = ""
            EventLog.log("Car care: fill-up added")
        }
        fills.takeLast(3).asReversed().forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                val time = DateUtils.formatDateTime(context, f.at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)
                val text = listOfNotNull(time, money(f.cost), f.litres?.let { stringResource(R.string.care_litres, String.format(locale, "%.1f", it)) }).joinToString(" · ")
                CarLabel(text, 15.sp, colors.text, tabularNumbers = true, modifier = Modifier.weight(1f), maxLines = 1, shrinkToFit = true)
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable { CareStore.removeFill(f) },
                    contentAlignment = Alignment.Center,
                ) { CarIcon(CarIcons.Close, colors.text2, Modifier.size(18.dp)) }
            }
        }
    }
}

@Composable
private fun TripRow(context: Context, trip: TripRecord, locale: Locale) {
    val colors = LocalCarColors.current
    val time = DateUtils.formatDateTime(context, trip.start, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY)
    val facts = listOfNotNull(
        CarCare.distance(context, trip.km, locale, voice = false),
        hm(trip.durationMs / 3_600_000.0),
        trip.averageKmh?.let { if (CarCare.imperial(context)) String.format(locale, "%.0f mph", it / 1.609344) else String.format(locale, "%.0f km/h", it) },
        trip.litres?.let { stringResource(R.string.care_litres, String.format(locale, "%.1f", it)) },
        trip.cost?.let { stringResource(R.string.care_money, String.format(locale, "%,.0f", it)) },
        trip.score?.let { stringResource(R.string.care_score_trip, String.format(locale, "%d", it)) },
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        val route = listOfNotNull(trip.from, trip.to).distinct().joinToString(" → ")
        CarLabel(if (route.isEmpty()) time else "$time · $route", 15.sp, colors.text, weight = FontWeight.Bold, maxLines = 2)
        CarLabel(facts.joinToString(" · "), 14.sp, colors.text2, tabularNumbers = true, maxLines = 2)
    }
}

private fun periodLabel(period: LogPeriod) = when (period) {
    LogPeriod.TODAY -> R.string.care_period_today
    LogPeriod.WEEK -> R.string.care_period_week
    LogPeriod.MONTH -> R.string.care_period_month
}

/** "1:05 h". */
private fun hm(hours: Double): String {
    val minutes = Math.round(hours * 60)
    return "%d:%02d h".format(Locale.ROOT, minutes / 60, minutes % 60)
}

private const val RECENT = 8
private const val KM_PER_MILE = 1.609344

/**
 * Phone-only (typing): the service items with their interval and last time, "Done today", the fuel price and the
 * tank size the trip log's fuel and cost come from.
 */
@Composable
internal fun CarCarePhoneSettings() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    LaunchedEffect(Unit) { CareStore.init(context) }
    val items by CareStore.items.collectAsStateWithLifecycle()
    val price by CareStore.fuelPrice.collectAsStateWithLifecycle()
    val tank by CareStore.tankLitres.collectAsStateWithLifecycle()
    val live by remember { VehicleData.snapshot.map { it.odometer?.value?.totalKm } }.collectAsStateWithLifecycle(null)
    val stored by CareStore.lastOdometer.collectAsStateWithLifecycle()
    val odometer = live ?: stored
    val imperial = CarCare.imperial(context)
    val unit = if (imperial) "mi" else "km"
    val locale = AppLocales.formats(context)
    fun shown(km: Double?) = km?.let { String.format(Locale.ROOT, "%.0f", if (imperial) it / KM_PER_MILE else it) }.orEmpty()
    fun typedKm(text: String) = parseAmount(text)?.let { if (imperial) it * KM_PER_MILE else it }

    var typedPrice by remember(price) { mutableStateOf(String.format(Locale.ROOT, "%.2f", price)) }
    var typedTank by remember(tank) { mutableStateOf(String.format(Locale.ROOT, "%.0f", tank)) }
    var saved by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CarLabel(
            odometer?.let { stringResource(R.string.care_odometer, CarCare.distance(context, it, locale, voice = false)) }
                ?: stringResource(R.string.care_no_odometer),
            14.sp, colors.text2, maxLines = 3,
        )
        for (item in items) {
            ServiceItemEditor(item, odometer, unit, ::shown, ::typedKm)
        }
        CarLabel(stringResource(R.string.care_fuel_price), 15.sp, colors.text2, weight = FontWeight.Bold)
        PhoneTextField(typedPrice, { typedPrice = it; saved = false }, "15.75", keyboard = KeyboardType.Decimal)
        CarLabel(stringResource(R.string.care_tank), 15.sp, colors.text2, weight = FontWeight.Bold)
        PhoneTextField(typedTank, { typedTank = it; saved = false }, "45", keyboard = KeyboardType.Decimal)
        if (saved) CarLabel(stringResource(R.string.care_saved), 14.sp, colors.text2)
        PillButton(stringResource(R.string.care_save), primary = true) {
            parseAmount(typedPrice)?.let(CareStore::setFuelPrice)
            parseAmount(typedTank)?.takeIf { it in 5.0..200.0 }?.let(CareStore::setTankLitres)
            saved = true
            EventLog.log("Car care: fuel price and tank saved")
        }
    }
}

@Composable
private fun ServiceItemEditor(
    item: ServiceItem,
    odometer: Double?,
    unit: String,
    shown: (Double?) -> String,
    typedKm: (String) -> Double?,
) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    var every by remember(item) { mutableStateOf(shown(item.intervalKm?.toDouble())) }
    var days by remember(item) { mutableStateOf(item.intervalDays?.toString().orEmpty()) }
    var last by remember(item) { mutableStateOf(shown(item.lastKm)) }
    fun edited() = item.copy(
        intervalKm = typedKm(every)?.toInt()?.takeIf { it > 0 },
        intervalDays = days.trim().toIntOrNull()?.takeIf { it > 0 },
        lastKm = typedKm(last),
    )
    Column(
        Modifier.fillMaxWidth().background(colors.surface2, RoundedCornerShape(18.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                CareStore.setItem(edited().copy(enabled = !item.enabled))
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CarLabel(CarCare.serviceName(context, item.kind, voice = false), 16.sp, colors.text, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            PhoneSwitch(item.enabled)
        }
        if (!item.enabled) return@Column
        val due = ServiceRules.due(item, odometer, System.currentTimeMillis())
        val status = when {
            due is ServiceDue.Soon || due is ServiceDue.Overdue -> CarCare.serviceLine(context, item.kind, due, voice = false)
            item.lastAt <= 0L && item.lastKm == null -> stringResource(R.string.care_not_recorded)
            else -> stringResource(
                R.string.care_last_done,
                if (item.lastAt > 0L) DateUtils.formatDateTime(context, item.lastAt, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR) else "–",
            )
        }
        CarLabel(status, 14.sp, if (due is ServiceDue.Overdue) WarningAmber else colors.text2, weight = FontWeight.Bold, maxLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CarLabel(stringResource(R.string.care_every_distance, unit), 13.sp, colors.text2, maxLines = 2)
                PhoneTextField(every, { every = it }, "10000", keyboard = KeyboardType.Number)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CarLabel(stringResource(R.string.care_every_days), 13.sp, colors.text2, maxLines = 2)
                PhoneTextField(days, { days = it }, "180", keyboard = KeyboardType.Number)
            }
        }
        CarLabel(stringResource(R.string.care_last_at, unit), 13.sp, colors.text2, maxLines = 2)
        PhoneTextField(last, { last = it }, odometer?.let { shown(it) } ?: "", keyboard = KeyboardType.Number)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(stringResource(R.string.care_done_today), primary = true, modifier = Modifier.weight(1f)) {
                CareStore.setItem(ServiceRules.done(edited(), odometer, System.currentTimeMillis()))
                EventLog.log("Car care: ${item.kind.name.lowercase()} done today")
            }
            PillButton(stringResource(R.string.care_save), primary = false) {
                CareStore.setItem(edited())
            }
        }
    }
}

/** The settings home's line: the most urgent item, else "Up to date". */
@Composable
internal fun carCareSummary(): String? {
    val due = rememberServiceDue()
    val context = LocalContext.current
    return due.firstOrNull()?.let { (kind, d) -> CarCare.serviceLine(context, kind, d, voice = false) }
        ?: stringResource(R.string.care_up_to_date)
}

/** This week's kilometres as seven glass bars, a day each from the week's first; the tallest day fills the height. */
@Composable
private fun WeekBars(km: List<Double>, firstDay: java.time.DayOfWeek, locale: java.util.Locale) {
    val colors = LocalCarColors.current
    val top = km.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
    Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        km.forEachIndexed { i, d ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (d > 0.0) CarLabel(String.format(locale, if (d < 10) "%.1f" else "%.0f", d), 11.sp, colors.text2, tabularNumbers = true, maxLines = 1)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((70 * (d / top)).coerceAtLeast(4.0).dp)
                        .glassKey(RoundedCornerShape(8.dp), if (d > 0.0) colors.accent else null)
                )
                CarLabel(firstDay.plus(i.toLong()).getDisplayName(java.time.format.TextStyle.SHORT, locale), 12.sp, colors.text2, weight = FontWeight.Bold)
            }
        }
    }
}

package com.simoneluconi.betterauto.ui.vehicle

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.AssistStore
import com.simoneluconi.betterauto.car.Units
import com.simoneluconi.betterauto.car.VehicleSnapshot
import com.simoneluconi.betterauto.carcare.CarCare
import com.simoneluconi.betterauto.carcare.CareStore
import com.simoneluconi.betterauto.carcare.ServiceDue
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.settings.Section
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.LocalFormatLocale
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.launcher.contentFocus
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.verticalScrollWithBar
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

private val OkGreen = Color(0xFF2E9E5B)

/**
 * The Vehicle page, three columns of cards: the car (its status, tyres and what's open, speed and fuel, "All data"),
 * where it is (position, the last trip), and what the phone keeps about it (parked, today's score, service, "My car").
 * The "My car" headlines and the position of "All data" on one page; both lists stay one tap away.
 */
@Composable
internal fun VehicleOverview(s: VehicleSnapshot, onAllData: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { LauncherSettings.get(context) }
    LaunchedEffect(Unit) {
        CareStore.init(context)
        AssistStore.init(context)
    }
    val tripsOn by settings.careTrips.collectAsStateWithLifecycle()
    val serviceOn by settings.careService.collectAsStateWithLifecycle()
    val parkedOn by settings.assistParked.collectAsStateWithLifecycle()
    val columns = listOf<@Composable (Modifier) -> Unit>(
        { StatusCard(s, onAllData, it) },
        { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(GAP)) {
                PositionCard(s, Modifier.weight(1f).fillMaxWidth())
                if (tripsOn) LastTripCard(Modifier.weight(0.85f).fillMaxWidth())
            }
        },
        { m ->
            Column(m, verticalArrangement = Arrangement.spacedBy(GAP)) {
                if (parkedOn) ParkedCard(Modifier.weight(1f).fillMaxWidth())
                if (tripsOn) ScoreCard(Modifier.weight(0.8f).fillMaxWidth())
                ServiceCard(s, serviceOn, Modifier.weight(1.1f).fillMaxWidth()) { settings.setSection(Section.MY_CAR) }
            }
        },
    )
    BoxWithConstraints(modifier) {
        if (maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                columns.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
            }
        } else {
            // Portrait: the columns one under the other, scrolled
            Column(Modifier.fillMaxSize().verticalScrollWithBar(), verticalArrangement = Arrangement.spacedBy(GAP)) {
                columns.forEach { it(Modifier.fillMaxWidth().height(PORTRAIT_COLUMN)) }
            }
        }
    }
}

/** A card of the page: icon and title in capitals, something at the right of the title, then [content]. */
@Composable
private fun Card(
    icon: ImageVector,
    title: String,
    modifier: Modifier,
    iconTint: Color? = null,
    corner: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalCarColors.current
    Column(
        modifier.background(colors.surface2, CARD).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CarIcon(icon, iconTint ?: colors.text2, Modifier.size(24.dp))
            CarLabel(title.uppercase(LocalFormatLocale.current), 18.sp, colors.text, Modifier.weight(1f), weight = FontWeight.Bold, shrinkToFit = true)
            corner()
        }
        content()
    }
}

@Composable
private fun StatusCard(s: VehicleSnapshot, onAllData: () -> Unit, modifier: Modifier) {
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val faults = s.diagnostics?.value.orEmpty()
    Card(CarIcons.Car, stringResource(R.string.vehicle_status), modifier, corner = {
        when {
            faults.isNotEmpty() -> StatusPill(stringResource(R.string.vehicle_faults_short, faults.size), WarningAmber) {
                VehicleScreenState.showDiagnostics.value = true
            }
            s.connected -> StatusPill(stringResource(R.string.vehicle_ready), colors.neon)
            else -> StatusPill(stringResource(R.string.vehicle_last_known), colors.text2)
        }
    }) {
        val tires = s.tires?.value?.bar?.takeIf { it.size == 4 }
        val low = tires?.let { values -> values.indices.filter { values.max() - values[it] >= LOW_TIRE_BAR } }.orEmpty()
        val spin = rememberCarSpin()
        // The model all around fills the card, the pressures over its corners; the photo from above between them
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (spin != null) CarSpinView(spin, Modifier.fillMaxSize())
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                TireColumn(tires, units, left = true, low = low, modifier = Modifier.weight(1f).fillMaxHeight(), outward = spin != null)
                if (spin != null) Spacer(Modifier.weight(2.2f)) else CarPicture(Modifier.fillMaxHeight())
                TireColumn(tires, units, left = false, low = low, modifier = Modifier.weight(1f).fillMaxHeight(), outward = spin != null)
            }
        }
        // What's open, or that all is closed: only from a car that says so
        if (s.doors != null) {
            CarLabel(diagramCaption(s), 17.sp, if (anythingOpen(s)) WarningAmber else colors.text2, Modifier.fillMaxWidth(), weight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // The speed only while connected: one kept from before would read as now
            Reading(CarIcons.Gauge, stringResource(R.string.vehicle_speed), s.speed?.value?.kmh?.takeIf { s.connected }?.let { units.speed(it) }, Modifier.weight(1f))
            val fuel = s.fuel?.value?.let { f -> f.levelPercent?.let { "$it%" } ?: f.rangeKm?.let { units.distance(it.toDouble()) } }
            if (fuel != null) {
                Box(Modifier.width(1.dp).height(40.dp).background(colors.line))
                Reading(CarIcons.Fuel, stringResource(R.string.vehicle_fuel), fuel, Modifier.weight(1f), warning = s.fuel.value.low == true)
            }
        }
        WideButton(stringResource(R.string.vehicle_all_data), Modifier.fillMaxWidth().contentFocus(), onAllData)
    }
}

/**
 * The car from above on a soft glow: the driver's own photo of it when the build has one (assets/vehicle/car_top.webp,
 * and the black car_top_night.webp as the map's car is chosen; local only, never in git: a maker's photo is not ours to publish), else our render of an SUV (scripts/render_cars.py).
 */
@Composable
private fun CarPicture(modifier: Modifier) {
    val context = LocalContext.current
    val glow = LocalCarColors.current.neon
    // The colour of the car chosen for the map: black for the black SUV, else white
    val icon by remember { LauncherSettings.get(context) }.carIcon.collectAsStateWithLifecycle()
    val black = icon == com.simoneluconi.betterauto.settings.CarIcon.SUV
    val photo = remember(black) { (ownCarPhoto(context, black) ?: ownCarPhoto(context, !black))?.asImageBitmap() }
    val picture = photo?.let { BitmapPainter(it) } ?: painterResource(R.drawable.vehicle_car_top)
    val ratio = picture.intrinsicSize.let { it.width / it.height }
    Box(
        modifier
            .aspectRatio(ratio, matchHeightConstraintsFirst = true)
            .drawBehind {
                val r = size.height * 0.42f
                drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.22f), Color.Transparent), center, r), r, center)
            },
    ) {
        Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}

/**
 * The driver's own car model all around, from a few heights (assets/vehicle/<model>/spin/<row>/NN.webp, made by
 * scripts/render_model.py; local only, never in git): [rows] heights, level first, [count] pictures around each.
 */
private class CarSpin(private val assets: android.content.res.AssetManager, private val dir: String, val rows: Int, val count: Int) {
    // ponytail: frames decoded as they are shown, the last 24 kept (~20 MB); decode all ahead if a drag stutters
    private val cache = android.util.LruCache<Int, ImageBitmap>(24)
    fun frame(row: Int, i: Int): ImageBitmap = (row * count + i).let { key ->
        cache[key] ?: assets.open("$dir/$row/%02d.webp".format(Locale.ROOT, i)).use { BitmapFactory.decodeStream(it) }.asImageBitmap().also { cache.put(key, it) }
    }
}

@Composable
private fun rememberCarSpin(): CarSpin? {
    val context = LocalContext.current
    // The one chosen in the settings when the build has it, else the next one it has
    val chosen by remember { LauncherSettings.get(context) }.pageCar.collectAsStateWithLifecycle()
    return remember(chosen) {
        (listOf(chosen) + com.simoneluconi.betterauto.settings.PageCar.entries).firstNotNullOfOrNull { car ->
            val dir = "vehicle/${car.name.lowercase(Locale.ROOT)}/spin"
            val rows = context.assets.list(dir).orEmpty().count { name -> name.all { it.isDigit() } }
            val count = context.assets.list("$dir/0").orEmpty().size
            CarSpin(context.assets, dir, rows, count).takeIf { rows > 0 && count > 0 }
        }
    }
}

/**
 * The car turned all the way round by a sideways drag, seen from higher by a drag down and from lower by a drag up, as
 * a 3D viewer. ponytail: touch only, the knob leaves it be (it shows, it does nothing).
 */
@Composable
private fun CarSpinView(spin: CarSpin, modifier: Modifier) {
    val glow = LocalCarColors.current.neon
    var turn by remember { mutableFloatStateOf(0f) } // in pictures
    var height by remember { mutableFloatStateOf(1f) } // in rows: opens a little above the car
    val step = with(LocalDensity.current) { SPIN_STEP.toPx() }
    val rise = with(LocalDensity.current) { SPIN_RISE.toPx() }
    Box(
        modifier
            .pointerInput(spin) {
                detectDragGestures { change, drag ->
                    change.consume()
                    turn += drag.x / step
                    height = (height + drag.y / rise).coerceIn(0f, spin.rows - 1f)
                }
            }
            .drawBehind {
                val r = size.height * 0.5f
                drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.22f), Color.Transparent), center, r), r, center)
            },
    ) {
        // A little past the frame: the pictures keep room for the car's full length at every angle
        Image(BitmapPainter(spin.frame(height.roundToInt(), Math.floorMod(turn.roundToInt(), spin.count))), null, Modifier.fillMaxSize().graphicsLayer { scaleX = SPIN_ZOOM; scaleY = SPIN_ZOOM }, contentScale = ContentScale.Fit)
    }
}

/**
 * The driver's own model [car] (coupe, muscle, racer) on the map, turned [turn] steps of 5° clockwise from driving
 * away from the camera (assets/vehicle/<car>/map/NN.png, scripts/render_model.py), null without.
 */
internal fun ownCarModelTurned(context: android.content.Context, car: String, turn: Int): android.graphics.Bitmap? = runCatching {
    context.assets.open("vehicle/$car/map/%02d.png".format(Locale.ROOT, turn)).use { BitmapFactory.decodeStream(it) }
}.getOrNull()

@Composable
private fun StatusPill(label: String, tint: Color, onClick: (() -> Unit)? = null) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .then(if (onClick != null) Modifier.carClickable(shape, label, onClick = onClick) else Modifier)
            .background(tint.copy(alpha = 0.16f), shape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).background(tint, CircleShape))
        CarLabel(label, 15.sp, colors.text, weight = FontWeight.Bold)
    }
}

@Composable
private fun Reading(icon: ImageVector, label: String, value: String?, modifier: Modifier, warning: Boolean = false) {
    val colors = LocalCarColors.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CarIcon(icon, if (warning) WarningAmber else colors.text2, Modifier.size(30.dp))
        Column {
            CarLabel(label, 16.sp, colors.text2, maxLines = 1)
            CarLabel(value ?: "–", 22.sp, if (warning) WarningAmber else colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true)
        }
    }
}

/** "All data" and "My car": a slim pill across the card. */
@Composable
private fun WideButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .carClickable(shape, label, onClick = onClick)
            .border(1.dp, colors.neon.copy(alpha = 0.45f), shape)
            .background(colors.surface, shape)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        CarLabel(label, 18.sp, colors.text, weight = FontWeight.Bold)
        CarIcon(CarIcons.Chevron, colors.text2, Modifier.size(20.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String, icon: ImageVector? = null, iconTint: Color? = null, warning: Boolean = false) {
    val colors = LocalCarColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        icon?.let { CarIcon(it, iconTint ?: colors.text2, Modifier.size(22.dp)) }
        CarLabel(label, 17.sp, colors.text2, Modifier.weight(1f), maxLines = 1)
        CarLabel(value, 18.sp, if (warning) WarningAmber else colors.text, weight = FontWeight.Bold, tabularNumbers = true, maxLines = 1)
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalCarColors.current.line))
}

@Composable
private fun PositionCard(s: VehicleSnapshot, modifier: Modifier) {
    val units = rememberUnits()
    val locale = LocalFormatLocale.current
    val p = s.position?.value
    Card(CarIcons.Map, stringResource(R.string.vehicle_position_nav), modifier) {
        Spacer(Modifier.weight(1f))
        CarLabel(
            p?.let { "%.5f, %.5f".format(Locale.ROOT, it.latitude, it.longitude) } ?: "–",
            32.sp, LocalCarColors.current.text, weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true,
        )
        Spacer(Modifier.weight(0.4f))
        val rows = listOfNotNull<@Composable () -> Unit>(
            p?.accuracyM?.let { { InfoRow(stringResource(R.string.vehicle_accuracy), "± ${units.length(it)}", CarIcons.Check, OkGreen) } },
            p?.bearing?.let { { InfoRow(stringResource(R.string.vehicle_heading), "%.0f° %s".format(locale, it, compassPoint(it)), CarIcons.Compass) } },
            s.satellites?.value?.let { sat ->
                { InfoRow(stringResource(R.string.vehicle_satellites_short), sat.inView?.let { "${sat.inUse} / $it" } ?: sat.inUse.toString(), CarIcons.Wireless) }
            },
        )
        rows.forEachIndexed { i, row ->
            if (i > 0) Hairline()
            row()
        }
    }
}

/** 42° → "NE". */
internal fun compassPoint(degrees: Double): String =
    listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((degrees % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]

@Composable
private fun LastTripCard(modifier: Modifier) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val trips by CareStore.trips.collectAsStateWithLifecycle()
    val last = MyCarRules.lastTrip(trips)
    Card(CarIcons.Car, stringResource(R.string.mycar_last_trip), modifier, corner = { RouteDoodle(Modifier.width(72.dp).height(26.dp)) }) {
        Spacer(Modifier.weight(1f))
        CarLabel(
            last?.let { CarCare.distance(context, it.km, LocalFormatLocale.current, voice = false) } ?: "–",
            34.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true,
        )
        if (last == null) {
            CarLabel(stringResource(R.string.mycar_no_trips), 17.sp, colors.text2, maxLines = 2)
        } else {
            CarLabel(whenText(context, last.start), 17.sp, colors.text2, tabularNumbers = true)
            val route = listOfNotNull(last.from, last.to).distinct().joinToString(" → ")
            if (route.isNotEmpty()) CarLabel(route, 17.sp, colors.text2, maxLines = 2)
        }
    }
}

/** A little route from a ring to a dot, at the corner of the last trip. */
@Composable
private fun RouteDoodle(modifier: Modifier) {
    val c = LocalCarColors.current.neon
    Canvas(modifier) {
        val w = 2.dp.toPx()
        val from = Offset(6.dp.toPx(), size.height * 0.7f)
        val to = Offset(size.width - 6.dp.toPx(), size.height * 0.3f)
        val path = Path().apply {
            moveTo(from.x, from.y)
            cubicTo(size.width * 0.35f, 0f, size.width * 0.6f, size.height, to.x, to.y)
        }
        drawPath(path, c, style = Stroke(w, cap = StrokeCap.Round))
        drawCircle(c, 4.dp.toPx(), from, style = Stroke(w))
        drawCircle(c, 5.dp.toPx(), to)
    }
}

@Composable
private fun ParkedCard(modifier: Modifier) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val car by AssistStore.parked.collectAsStateWithLifecycle()
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            value = System.currentTimeMillis()
        }
    }
    Card(CarIcons.Parking, stringResource(R.string.mycar_parking), modifier, iconTint = colors.neon) {
        Spacer(Modifier.weight(1f))
        val parked = car
        CarLabel(parked?.let { whenText(context, it.at) } ?: "–", 30.sp, colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true)
        CarLabel(parked?.let { it.road ?: parkedSince(context, it) } ?: stringResource(R.string.mycar_no_parking), 17.sp, colors.text2, maxLines = 2)
        if (parked != null) {
            val shape = RoundedCornerShape(10.dp)
            Row(
                Modifier.background(colors.surface, shape).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CarIcon(CarIcons.Clock, colors.text2, Modifier.size(18.dp))
                CarLabel(parkedFor(now - parked.at), 16.sp, colors.text, weight = FontWeight.Bold, tabularNumbers = true)
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

/** "45m", "13h 08m", "3d 4h". */
internal fun parkedFor(ms: Long): String {
    val m = (ms / 60_000).coerceAtLeast(0)
    return when {
        m < 60 -> "${m}m"
        m < 48 * 60 -> "%dh %02dm".format(Locale.ROOT, m / 60, m % 60)
        else -> "${m / 1440}d ${m / 60 % 24}h"
    }
}

@Composable
private fun ScoreCard(modifier: Modifier) {
    val colors = LocalCarColors.current
    val trips by CareStore.trips.collectAsStateWithLifecycle()
    val score = remember(trips) { MyCarRules.todayScore(trips, System.currentTimeMillis(), ZoneId.systemDefault()) }
    val warning = score != null && score < 60
    Card(CarIcons.Gauge, stringResource(R.string.mycar_today_score), modifier, iconTint = OkGreen) {
        Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                CarLabel(score?.let { String.format(LocalFormatLocale.current, "%d", it) } ?: "–", 34.sp, if (warning) WarningAmber else colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true)
                if (score == null) CarLabel(stringResource(R.string.mycar_no_score), 17.sp, colors.text2, maxLines = 2)
            }
            ScoreRing(score, if (warning) WarningAmber else OkGreen, Modifier.fillMaxHeight(0.85f).aspectRatio(1f))
        }
    }
}

@Composable
private fun ScoreRing(score: Int?, tint: Color, modifier: Modifier) {
    val track = LocalCarColors.current.line
    Canvas(modifier) {
        val w = 7.dp.toPx()
        val stroke = Stroke(w, cap = StrokeCap.Round)
        val inset = Offset(w / 2, w / 2)
        val arc = androidx.compose.ui.geometry.Size(size.width - w, size.height - w)
        drawArc(track, 135f, 270f, false, inset, arc, style = stroke)
        if (score != null) drawArc(tint, 135f, 270f * score.coerceIn(0, 100) / 100f, false, inset, arc, style = stroke)
    }
}

@Composable
private fun ServiceCard(s: VehicleSnapshot, serviceOn: Boolean, modifier: Modifier, onMyCar: () -> Unit) {
    val context = LocalContext.current
    val items by CareStore.items.collectAsStateWithLifecycle()
    val stored by CareStore.lastOdometer.collectAsStateWithLifecycle()
    val odometer = s.odometer?.value?.totalKm ?: stored
    Card(CarIcons.Engine, stringResource(R.string.vehicle_service_health), modifier) {
        Spacer(Modifier.weight(1f))
        if (serviceOn) {
            val now = System.currentTimeMillis()
            val next = MyCarRules.nextService(items, odometer, now)
            val value = when {
                next != null -> CarCare.serviceName(context, next.first, voice = false)
                items.none { it.enabled } -> "–"
                MyCarRules.nothingRecorded(items, odometer, now) -> stringResource(R.string.mycar_service_unknown)
                else -> stringResource(R.string.care_up_to_date)
            }
            InfoRow(stringResource(R.string.mycar_next_service), value, warning = next?.second is ServiceDue.Overdue)
            Hairline()
        }
        InfoRow(stringResource(R.string.vehicle_data_shared), s.offered.size.toString())
        Spacer(Modifier.weight(1f))
        WideButton(stringResource(R.string.nav_my_car), Modifier.fillMaxWidth(), onMyCar)
    }
}

/** Front and rear pressure on one side, level with the wheels of the drawing. */
@Composable
private fun TireColumn(tires: List<Double>?, units: Units, left: Boolean, low: List<Int>, modifier: Modifier, outward: Boolean = false) {
    val colors = LocalCarColors.current
    val front = if (left) 0 else 1
    val rear = if (left) 2 else 3
    // Toward the car beside them; toward the card's edges over the model
    Column(modifier, horizontalAlignment = if (left != outward) Alignment.End else Alignment.Start) {
        Spacer(Modifier.weight(0.15f))
        TireLabel(tires?.getOrNull(front), units, front in low, colors.text)
        Spacer(Modifier.weight(0.52f))
        TireLabel(tires?.getOrNull(rear), units, rear in low, colors.text)
        Spacer(Modifier.weight(0.15f))
    }
}

@Composable
private fun TireLabel(bar: Double?, units: Units, low: Boolean, color: Color) {
    val colors = LocalCarColors.current
    if (bar == null) {
        Spacer(Modifier.size(1.dp))
        return
    }
    Column(Modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CarLabel(units.tirePressureValue(bar), 32.sp, if (low) WarningAmber else color, weight = FontWeight.ExtraBold, tabularNumbers = true)
        CarLabel(units.tirePressureUnit, 16.sp, colors.text2)
    }
}

@Composable
private fun diagramCaption(s: VehicleSnapshot): String {
    val d = s.doors?.value
    val open = buildList {
        if (d?.hoodOpen == true) add(stringResource(R.string.vehicle_hood))
        if (d?.trunkOpen == true) add(stringResource(R.string.vehicle_trunk))
        val doors = d?.doorsOpen?.count { it } ?: 0
        if (doors > 0) add(stringResource(R.string.vehicle_open_doors_count, doors))
    }
    return when {
        open.isNotEmpty() -> stringResource(R.string.vehicle_open_now, open.joinToString(", "))
        d != null -> stringResource(R.string.vehicle_all_closed_long)
        s.tires != null -> stringResource(R.string.vehicle_tires)
        else -> listOfNotNull(s.info.year, s.info.headUnit).joinToString(" · ").ifEmpty { stringResource(R.string.nav_vehicle) }
    }
}

private fun anythingOpen(s: VehicleSnapshot): Boolean {
    val d = s.doors?.value ?: return false
    return d.hoodOpen == true || d.trunkOpen == true || d.doorsOpen.any { it }
}

private const val SPIN_ZOOM = 1.12f
private val SPIN_STEP = 12.dp // the drag that turns the car one picture (5°)
private val SPIN_RISE = 40.dp // the drag that moves the camera one row up or down
private val GAP = 14.dp
private val CARD = RoundedCornerShape(26.dp)
private val PORTRAIT_COLUMN = 460.dp
private const val LOW_TIRE_BAR = 0.25
/**
 * The driver's own photo of the car from above, front up: the white one (assets/vehicle/car_top.webp) or the [black]
 * one (car_top_night.webp); null when the build has none. Local only, never in git: a maker's photo is not ours to publish.
 * Also the map's black and white SUVs.
 */
internal fun ownCarPhoto(context: android.content.Context, black: Boolean): android.graphics.Bitmap? =
    runCatching { context.assets.open(if (black) "vehicle/car_top_night.webp" else "vehicle/car_top.webp").use { BitmapFactory.decodeStream(it) } }.getOrNull()

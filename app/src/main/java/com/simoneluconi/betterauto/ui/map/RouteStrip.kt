package com.simoneluconi.betterauto.ui.map

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.hazards.HazardGeometry
import com.simoneluconi.betterauto.map.hazards.HazardStore
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.cameras.CameraStore
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.nav.NavState
import com.simoneluconi.betterauto.map.nav.PlaceSearch
import com.simoneluconi.betterauto.map.nav.TrafficSpeed
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.prayer.PrayerPlace
import com.simoneluconi.betterauto.prayer.PrayerTimes
import com.simoneluconi.betterauto.prayer.prayerDay
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.LocalFormatLocale
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.vehicle.StopRed
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import com.simoneluconi.betterauto.ui.widgets.Clock12
import com.simoneluconi.betterauto.ui.widgets.Clock24
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sqrt

/** What a mark on the route strip is; the order is the one a group of close marks shows first. */
enum class StripMarkKind { STOP, MOSQUE, FUEL, CAMERA, HAZARD }

/** Something along the route, [alongM] metres from its start; [place] when it can be added as a stop. */
data class StripMark(val kind: StripMarkKind, val alongM: Double, val name: String, val place: Destination? = null)

/** Marks drawn as one, too close on the strip to touch apart: at [position] (0 the car, 1 the destination). */
data class StripGroup(val position: Float, val marks: List<StripMark>) {
    val kind: StripMarkKind get() = marks.minOf { it.kind }
}

/** A stretch of traffic on the strip: from, to (0 the car, 1 the destination), and whether it is a jam. */
data class StripSpan(val from: Float, val to: Float, val jam: Boolean)

/** A stretch of traffic along the route, in metres from its start. */
data class AlongSpan(val fromM: Double, val toM: Double, val jam: Boolean)

/** The route strip's geometry: pure, so it can be tested without Android. */
internal object RouteStripLayout {
    /** Where [alongM] falls on the strip from the car ([nowM]) to the destination ([endM]); null when behind or past it. */
    fun position(alongM: Double, nowM: Double, endM: Double): Float? {
        val left = endM - nowM
        if (left <= 0 || alongM < nowM || alongM > endM) return null
        return ((alongM - nowM) / left).toFloat()
    }

    /**
     * The marks ahead as groups on a strip [lengthPx] long: marks closer than [minGapPx] go together (a finger, or the
     * knob, takes them as one), each group at the middle of its marks.
     */
    fun groups(marks: List<StripMark>, nowM: Double, endM: Double, lengthPx: Float, minGapPx: Float): List<StripGroup> {
        val placed = marks.mapNotNull { m -> position(m.alongM, nowM, endM)?.let { it to m } }.sortedBy { it.first }
        val out = ArrayList<StripGroup>()
        var current = ArrayList<Pair<Float, StripMark>>()
        fun flush() {
            if (current.isEmpty()) return
            out += StripGroup(current.map { it.first }.average().toFloat(), current.map { it.second })
            current = ArrayList()
        }
        for (p in placed) {
            val first = current.firstOrNull()
            if (first != null && (p.first - first.first) * lengthPx >= minGapPx) flush()
            current += p
        }
        flush()
        return out
    }

    /** The traffic ahead on the strip: each stretch cut to what is between the car and the destination. */
    fun traffic(spans: List<AlongSpan>, nowM: Double, endM: Double): List<StripSpan> {
        val left = endM - nowM
        if (left <= 0) return emptyList()
        return spans.mapNotNull { s ->
            val from = maxOf(s.fromM, nowM)
            val to = minOf(s.toM, endM)
            if (to <= from) null else StripSpan(((from - nowM) / left).toFloat(), ((to - nowM) / left).toFloat(), s.jam)
        }
    }

    /** How far along [route] the point nearest to [lat], [lon] is, and how far off the line (metres). */
    fun project(route: NavRoute, lat: Double, lon: Double): Pair<Double, Double> {
        val c = route.cumulative
        var bestAlong = 0.0
        var bestOff = Double.MAX_VALUE
        val k = cos(Math.toRadians(lat))
        for (i in 0 until route.size - 1) {
            val ax = (route.lon(i) - lon) * k
            val ay = route.lat(i) - lat
            val bx = (route.lon(i + 1) - lon) * k
            val by = route.lat(i + 1) - lat
            val dx = bx - ax
            val dy = by - ay
            val len = dx * dx + dy * dy
            val t = if (len <= 0) 0.0 else (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0)
            val px = ax + dx * t
            val py = ay + dy * t
            val off = sqrt(px * px + py * py) * M_PER_DEG
            if (off < bestOff) {
                bestOff = off
                bestAlong = c[i] + (c[i + 1] - c[i]) * t
            }
        }
        return bestAlong to bestOff
    }

    /** [places] that lie on [route] (within [maxOffM] of the line), as marks of [kind] where the route passes them. */
    fun onRoute(places: List<Destination>, route: NavRoute, kind: StripMarkKind, maxOffM: Double = NEAR_ROUTE_M): List<StripMark> {
        if (route.size < 2) return emptyList()
        return places.mapNotNull { p ->
            val (along, off) = project(route, p.latitude, p.longitude)
            if (off > maxOffM) null else StripMark(kind, along, p.name, p)
        }.sortedBy { it.alongM }
    }

    /** The first of [marks] still ahead of [nowM] (the next station, the next mosque). */
    fun nextAhead(marks: List<StripMark>, nowM: Double): StripMark? = marks.filter { it.alongM > nowM }.minByOrNull { it.alongM }

    /** The route's stops (every leg's end but the last), named by the trip's places in order. */
    fun stops(route: NavRoute, places: List<Destination>): List<StripMark> {
        val ends = route.legEnds
        return (0 until ends.size - 1).mapNotNull { i ->
            val place = places.getOrNull(i) ?: return@mapNotNull null
            StripMark(StripMarkKind.STOP, route.cumulative[ends[i].coerceIn(0, route.size - 1)], place.name, place)
        }
    }

    /** The traffic stretches (latitude, longitude pairs) as spans along [route], by where they start and end. */
    fun alongSpans(route: NavRoute, stretches: List<Pair<DoubleArray, Boolean>>): List<AlongSpan> {
        if (route.size < 2) return emptyList()
        return stretches.mapNotNull { (points, jam) ->
            if (points.size < 4) return@mapNotNull null
            val from = project(route, points[0], points[1]).first
            val to = project(route, points[points.size - 2], points[points.size - 1]).first
            if (to <= from) null else AlongSpan(from, to, jam)
        }
    }

    /**
     * The cameras of [points] (latitude, longitude) on [route]: within [CAMERA_M] of its line (a camera on the road
     * beside it is not ours), the box around the route looked at first so a country's cameras cost little.
     */
    fun cameras(route: NavRoute, points: List<Pair<Double, Double>>): List<StripMark> {
        if (route.size < 2 || points.isEmpty()) return emptyList()
        var south = 90.0
        var north = -90.0
        var west = 180.0
        var east = -180.0
        for (i in 0 until route.size) {
            south = minOf(south, route.lat(i))
            north = maxOf(north, route.lat(i))
            west = minOf(west, route.lon(i))
            east = maxOf(east, route.lon(i))
        }
        val margin = 0.002
        return points.filter { (lat, lon) -> lat in south - margin..north + margin && lon in west - margin..east + margin }
            .mapNotNull { (lat, lon) ->
                val (along, off) = project(route, lat, lon)
                if (off > CAMERA_M) null else StripMark(StripMarkKind.CAMERA, along, "")
            }
            .sortedBy { it.alongM }
    }

    /** A camera this close to the route's line watches it. */
    const val CAMERA_M = 30.0

    /** A place this far from the route's line is on the way. */
    const val NEAR_ROUTE_M = 300.0
    private const val M_PER_DEG = 111_320.0
}

/**
 * The places found for the strip, kept per trip (by its destination): one fuel search when the trip starts, one mosque
 * search when a prayer comes near. Lives as long as the app, so the map coming and going asks nothing again.
 */
private object StripPlaces {
    var trip: String? = null
    var fuel: List<Destination>? = null
    var mosques: List<Destination>? = null
    val asking = mutableSetOf<String>()

    fun forTrip(key: String) {
        if (trip == key) return
        trip = key
        fuel = null
        mosques = null
        asking.clear()
    }
}

/** The trip's key for [StripPlaces]: its destination, to about ten metres. */
private fun tripKey(places: List<Destination>): String? =
    places.lastOrNull()?.let { "%.4f,%.4f".format(Locale.ROOT, it.latitude, it.longitude) }

/** The search words, in the voice's language as the fuel stop asks. */
internal fun fuelQuery(context: Context): String = when (AppLocales.voice(context).language) {
    "ar" -> "محطة بنزين"
    "it" -> "distributore di benzina"
    else -> "gas station"
}

internal fun mosqueQuery(context: Context): String = when (AppLocales.voice(context).language) {
    "ar" -> "مسجد"
    "it" -> "moschea"
    else -> "mosque"
}

/** Whether a prayer is near: the next within [PRAYER_BEFORE_MIN] minutes, or the last one under [PRAYER_AFTER_MIN] ago. */
internal fun prayerNear(now: ZonedDateTime, next: ZonedDateTime?, last: ZonedDateTime?): Boolean =
    (next != null && Duration.between(now, next).toMinutes() in 0..PRAYER_BEFORE_MIN) ||
        (last != null && Duration.between(last, now).toMinutes() in 0..PRAYER_AFTER_MIN)

private const val PRAYER_BEFORE_MIN = 45L
private const val PRAYER_AFTER_MIN = 20L

/**
 * The route strip: the rest of the route as a line along the map's edge, from the car to the destination (vertical
 * on a wide frame, the car at the bottom; horizontal on a narrow one, the car at the start). On it the traffic, the
 * stops, the next fuel station, near a prayer time the next mosque on the way, the speed cameras ([CameraStore]); the
 * arrival time at the car's end. A mark tapped (or pressed with the knob) says what it is and how far; a station or
 * a mosque can then be added as a stop. Takes the whole map area ([modifier]), draws only at its edge.
 */
@Composable
fun RouteStrip(nav: NavState, places: List<Destination>, vertical: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = LauncherSettings.get(context)
    val route = nav.route
    val endM = route.cumulative.last()
    val nowM = (endM - nav.remainingM).coerceIn(0.0, endM)
    val key = tripKey(places)

    // The places on the way, asked once per trip
    var fuel by remember(key) { mutableStateOf(key?.let { StripPlaces.trip.takeIf { t -> t == it }?.let { StripPlaces.fuel } }.orEmpty()) }
    var mosques by remember(key) { mutableStateOf(key?.let { StripPlaces.trip.takeIf { t -> t == it }?.let { StripPlaces.mosques } }.orEmpty()) }
    LaunchedEffect(key) {
        key ?: return@LaunchedEffect
        StripPlaces.forTrip(key)
        StripPlaces.fuel?.let { fuel = it; return@LaunchedEffect }
        if (!StripPlaces.asking.add("fuel")) return@LaunchedEffect
        try {
            val found = runCatching { PlaceSearch.search(context, fuelQuery(context), limit = 8) }.getOrNull()
            if (found != null) {
                StripPlaces.fuel = found.map { it.destination }
                fuel = StripPlaces.fuel.orEmpty()
                EventLog.log("Map: route strip, ${found.size} fuel stations found")
            }
        } finally {
            StripPlaces.asking.remove("fuel")
        }
    }
    // Every minute: is a prayer near?
    var minute by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            minute++
        }
    }
    val prayerSoon = remember(minute) {
        runCatching {
            val place = PrayerPlace.of(context, settings)
            val now = ZonedDateTime.now()
            val day = { d: java.time.LocalDate -> prayerDay(d, place, settings) }
            prayerNear(now, PrayerTimes.next(now, day)?.second, PrayerTimes.last(now, day)?.second)
        }.getOrDefault(false)
    }
    LaunchedEffect(key, prayerSoon) {
        key ?: return@LaunchedEffect
        if (!prayerSoon) return@LaunchedEffect
        StripPlaces.forTrip(key)
        StripPlaces.mosques?.let { mosques = it; return@LaunchedEffect }
        if (!StripPlaces.asking.add("mosque")) return@LaunchedEffect
        try {
            val found = runCatching { PlaceSearch.search(context, mosqueQuery(context), limit = 8) }.getOrNull()
            if (found != null) {
                StripPlaces.mosques = found.map { it.destination }
                mosques = StripPlaces.mosques.orEmpty()
                EventLog.log("Map: route strip, ${found.size} mosques found")
            }
        } finally {
            StripPlaces.asking.remove("mosque")
        }
    }

    // The speed cameras on the route, found once per route off the main thread (a country's worth of them)
    val known by CameraStore.cameras.collectAsStateWithLifecycle()
    var cameras by remember(route) { mutableStateOf(emptyList<StripMark>()) }
    LaunchedEffect(route, known) {
        cameras = withContext(Dispatchers.Default) { RouteStripLayout.cameras(route, known.map { it.latitude to it.longitude }) }
    }

    // Along the route, worked out once per route; per position only where the car is
    val fuelMarks = remember(route, fuel) { RouteStripLayout.onRoute(fuel, route, StripMarkKind.FUEL) }
    val mosqueMarks = remember(route, mosques) { RouteStripLayout.onRoute(mosques, route, StripMarkKind.MOSQUE) }
    val stopMarks = remember(route, places) { RouteStripLayout.stops(route, places) }
    val spans = remember(route) {
        // Google's stretches by metres when the route has them, else the slow and jammed lines, placed on the route
        if (route.trafficSegments.isNotEmpty()) {
            route.trafficSegments.filter { it.speed != TrafficSpeed.NORMAL }.map { AlongSpan(it.fromM, it.toM, it.speed == TrafficSpeed.JAM) }
        } else {
            RouteStripLayout.alongSpans(route, route.traffic.map { it.points to it.jam })
        }
    }
    // The driver's own bump and pothole reports on the route, the way it goes
    val reported by HazardStore.hazards.collectAsStateWithLifecycle()
    val hazardName = listOf(stringResource(R.string.hazard_bump), stringResource(R.string.hazard_pothole), stringResource(R.string.hazard_other))
    var hazards by remember(route) { mutableStateOf(emptyList<StripMark>()) }
    LaunchedEffect(route, reported) {
        hazards = withContext(Dispatchers.Default) {
            HazardGeometry.alongRoute(route, reported).map { (h, along) -> StripMark(StripMarkKind.HAZARD, along, hazardName[h.kind.ordinal]) }
        }
    }
    val marks = stopMarks + cameras + hazards +
        listOfNotNull(RouteStripLayout.nextAhead(fuelMarks, nowM), RouteStripLayout.nextAhead(mosqueMarks, nowM).takeIf { prayerSoon })

    StripBody(nav, nowM, endM, marks, RouteStripLayout.traffic(spans, nowM, endM), vertical, modifier)
}

@Composable
private fun StripBody(nav: NavState, nowM: Double, endM: Double, marks: List<StripMark>, traffic: List<StripSpan>, vertical: Boolean, modifier: Modifier) {
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val locale = LocalFormatLocale.current
    val context = LocalContext.current
    var selected by remember { mutableStateOf<StripGroup?>(null) }
    // The info goes away by itself after a while
    LaunchedEffect(selected) {
        if (selected != null) {
            delay(INFO_MS)
            selected = null
        }
    }
    val arrival = LocalTime.now().plusSeconds(nav.remainingS.toLong())
        .format(if (AppLocales.is24Hours(context, locale)) Clock24 else Clock12)
    val shape = RoundedCornerShape(STRIP_THICKNESS / 2)

    BoxWithConstraints(modifier) {
        val stripModifier = Modifier
            .shadow(6.dp, shape, clip = false)
            .glass(shape) { it.glass }
        var markAt by remember { mutableStateOf(0f) }
        if (vertical) {
            Column(
                stripModifier.width(STRIP_THICKNESS).fillMaxHeight().padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                FinishBadge()
                Track(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp), vertical = true, marks, traffic, nowM, endM, selected,
                    onSelect = { g, at -> selected = if (selected?.marks == g.marks) null else g; markAt = at })
                Box(Modifier.size(12.dp).clip(CircleShape).background(colors.map.routeDone))
                CarLabel(arrival, 15.sp, colors.text, Modifier.padding(top = 6.dp), weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true)
            }
        } else {
            Row(
                stripModifier.height(STRIP_THICKNESS).fillMaxWidth().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(12.dp).clip(CircleShape).background(colors.map.routeDone))
                Track(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 8.dp), vertical = false, marks, traffic, nowM, endM, selected,
                    onSelect = { g, at -> selected = if (selected?.marks == g.marks) null else g; markAt = at })
                FinishBadge()
                CarLabel(arrival, 16.sp, colors.text, Modifier.padding(start = 8.dp), weight = FontWeight.ExtraBold, tabularNumbers = true)
            }
        }
        selected?.let { group ->
            // Beside the mark: to the side of a vertical strip, under a horizontal one, kept on the screen
            val infoW = 300.dp
            // About what the card takes: a row per mark, and its button
            val infoH = 32.dp + 110.dp * group.marks.take(3).size
            val offset = if (vertical) {
                Pair(STRIP_THICKNESS + 12.dp, (markAt.dp - infoH / 2).coerceIn(0.dp, (maxHeight - infoH).coerceAtLeast(0.dp)))
            } else {
                Pair((markAt.dp - infoW / 2).coerceIn(0.dp, (maxWidth - infoW).coerceAtLeast(0.dp)), STRIP_THICKNESS + 12.dp)
            }
            MarkInfo(group, nowM, units, Modifier.offset(offset.first, offset.second).widthIn(max = infoW), onClose = { selected = null })
        }
    }
}

/** The line itself, with the traffic and the marks at their places. [onSelect] gets the mark's place in dp along the strip's box. */
@Composable
private fun Track(
    modifier: Modifier,
    vertical: Boolean,
    marks: List<StripMark>,
    traffic: List<StripSpan>,
    nowM: Double,
    endM: Double,
    selected: StripGroup?,
    onSelect: (StripGroup, Float) -> Unit,
) {
    val colors = LocalCarColors.current
    BoxWithConstraints(modifier) {
        val length = if (vertical) maxHeight else maxWidth
        val lengthPx = length.value
        // The whole trip, the start at the bottom of a vertical strip (the start of a horizontal one): the part driven
        // [done], the rest after it. [f] is a place on the rest, 0 the car, 1 the destination
        val done = if (endM > 0) (nowM / endM).toFloat().coerceIn(0f, 1f) else 0f
        fun along(f: Float): Dp {
            val g = done + f * (1f - done)
            return if (vertical) length * (1f - g) else length * g
        }
        val lineW = 8.dp
        Box(
            if (vertical) Modifier.align(Alignment.Center).width(lineW).fillMaxHeight().clip(RoundedCornerShape(50)).background(colors.map.route)
            else Modifier.align(Alignment.Center).height(lineW).fillMaxWidth().clip(RoundedCornerShape(50)).background(colors.map.route),
        )
        // Driven already: greyed, as on the map
        Box(
            if (vertical) Modifier.align(Alignment.TopCenter).offset(y = along(0f)).width(lineW).height(length * done).clip(RoundedCornerShape(50)).background(colors.map.routeDone)
            else Modifier.align(Alignment.CenterStart).width(length * done).height(lineW).clip(RoundedCornerShape(50)).background(colors.map.routeDone),
        )
        // The traffic over it, as on the map: amber where slow, red where jammed
        for (s in traffic) {
            val span = length * (s.to - s.from) * (1f - done)
            val color = if (s.jam) StopRed else WarningAmber
            Box(
                if (vertical) Modifier.align(Alignment.TopCenter).offset(y = along(s.to)).width(lineW).height(span.coerceAtLeast(3.dp)).background(color)
                else Modifier.align(Alignment.CenterStart).offset(x = along(s.from)).height(lineW).width(span.coerceAtLeast(3.dp)).background(color),
            )
        }
        val groups = RouteStripLayout.groups(marks, nowM, endM, lengthPx * (1f - done), MARK_TOUCH.value)
        for (g in groups) {
            val at = along(g.position)
            val half = MARK_TOUCH / 2
            val pos = (at - half).coerceIn(0.dp, (length - MARK_TOUCH).coerceAtLeast(0.dp))
            val label = g.marks.joinToString { it.name }
            Box(
                (if (vertical) Modifier.align(Alignment.TopCenter).offset(y = pos) else Modifier.align(Alignment.CenterStart).offset(x = pos))
                    .size(MARK_TOUCH)
                    .carClickable(CircleShape, label) { onSelect(g, (pos + half).value + if (vertical) TOP_PART.value else START_PART.value) },
                contentAlignment = Alignment.Center,
            ) {
                MarkDot(g, g.marks == selected?.marks)
            }
        }
        // Where the car is on the trip
        val puck = 18.dp
        Box(
            (if (vertical) Modifier.align(Alignment.TopCenter).offset(y = (along(0f) - puck / 2).coerceIn(0.dp, length - puck))
            else Modifier.align(Alignment.CenterStart).offset(x = (along(0f) - puck / 2).coerceIn(0.dp, length - puck)))
                .size(puck)
                .shadow(3.dp, CircleShape)
                .background(colors.map.puck, CircleShape)
                .border(3.dp, Color.White, CircleShape),
        )
    }
}

/** The destination at the strip's end: the chequered flag on a glass disc, like the marks along the line. */
@Composable
private fun FinishBadge() {
    val colors = LocalCarColors.current
    Box(
        Modifier
            .size(32.dp)
            .shadow(3.dp, CircleShape)
            .background(colors.glass, CircleShape)
            .border(1.5.dp, colors.glassEdge, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(CarIcons.FlagFinish, colors.accent, Modifier.size(20.dp))
    }
}

@Composable
private fun MarkDot(group: StripGroup, selected: Boolean) {
    val colors = LocalCarColors.current
    val kind = group.kind
    // All on glass: warnings (cameras, hazards) with their glyph and edge in amber, places in the accent; the one
    // tapped ringed in the accent
    val warning = kind == StripMarkKind.CAMERA || kind == StripMarkKind.HAZARD
    val ink = if (warning) WarningAmber else colors.accent
    // A lone camera stays smaller: many on a motorway, none worth a big one
    val size = if (kind == StripMarkKind.CAMERA && group.marks.size == 1 && !selected) 24.dp else 32.dp
    Box(
        Modifier
            .size(size)
            .shadow(3.dp, CircleShape)
            .background(colors.glass, CircleShape)
            .border(if (selected) 2.5.dp else 1.5.dp, if (selected) colors.accent else if (warning) WarningAmber else colors.glassEdge, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(iconOf(kind), ink, Modifier.size(size * 0.62f))
    }
}

private fun iconOf(kind: StripMarkKind): ImageVector = when (kind) {
    StripMarkKind.STOP -> CarIcons.FlagFinish
    StripMarkKind.FUEL -> CarIcons.FuelPump
    StripMarkKind.MOSQUE -> CarIcons.MosqueDome
    StripMarkKind.CAMERA -> CarIcons.SpeedCamera
    StripMarkKind.HAZARD -> CarIcons.RoadHazard
}

/** What the marks tapped are, and how far; a station or a mosque can be added as a stop from here. */
@Composable
private fun MarkInfo(group: StripGroup, nowM: Double, units: com.simoneluconi.betterauto.car.Units, modifier: Modifier, onClose: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(24.dp)
    val first = remember { FocusRequester() }
    LaunchedEffect(group) { runCatching { first.requestFocus() } }
    Column(
        modifier
            .shadow(8.dp, shape)
            .glass(shape) { it.glass }
            .clip(shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for ((i, m) in group.marks.take(3).withIndex()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CarIcon(iconOf(m.kind), colors.text2, Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    CarLabel(markName(m), 19.sp, colors.text, weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true)
                    CarLabel(distanceText((m.alongM - nowM).coerceAtLeast(0.0), units), 17.sp, colors.text2, weight = FontWeight.Bold, tabularNumbers = true)
                }
            }
            val place = m.place
            if (place != null && (m.kind == StripMarkKind.FUEL || m.kind == StripMarkKind.MOSQUE)) {
                val label = stringResource(R.string.nav_strip_add_stop)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .carClickable(RoundedCornerShape(50), label) {
                            val fix = MapLocation.fix.value
                            Trip.addStop(place, fix?.latitude, fix?.longitude)
                            EventLog.log("Map: route strip, ${m.kind.name.lowercase()} added as a stop")
                            onClose()
                        }
                        .background(colors.accent, RoundedCornerShape(50))
                        .height(48.dp)
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CarLabel(label, 18.sp, colors.onAccent, weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true)
                }
            }
        }
        if (group.marks.none { it.place != null && (it.kind == StripMarkKind.FUEL || it.kind == StripMarkKind.MOSQUE) }) {
            val label = stringResource(R.string.nav_strip_close)
            Box(
                Modifier
                    .fillMaxWidth()
                    .focusRequester(first)
                    .carClickable(RoundedCornerShape(50), label, onClick = onClose)
                    .background(colors.surface2, RoundedCornerShape(50))
                    .height(44.dp),
                contentAlignment = Alignment.Center,
            ) {
                CarLabel(label, 17.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/** A mark's name, or what it is when it has none (a camera). */
@Composable
private fun markName(m: StripMark): String = m.name.ifBlank {
    stringResource(
        when (m.kind) {
            StripMarkKind.CAMERA -> R.string.nav_strip_camera
            StripMarkKind.HAZARD -> R.string.nav_strip_hazard
            StripMarkKind.FUEL -> R.string.nav_strip_fuel
            StripMarkKind.MOSQUE -> R.string.nav_strip_mosque
            StripMarkKind.STOP -> R.string.nav_destination_label
        },
    )
}

/** The strip's width (vertical) or height (horizontal). */
val STRIP_THICKNESS = 64.dp

/** A mark's touch target: marks closer than this on the strip are one. */
private val MARK_TOUCH = 40.dp

/** The flag and padding above the track of a vertical strip, for placing the info beside a mark. */
private val TOP_PART = 10.dp + 24.dp + 8.dp

/** The same before the track of a horizontal strip: padding, the car's dot, the track's padding. */
private val START_PART = 14.dp + 14.dp + 8.dp

private const val INFO_MS = 10_000L

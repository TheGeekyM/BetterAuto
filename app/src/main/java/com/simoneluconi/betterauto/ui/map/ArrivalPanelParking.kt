package com.simoneluconi.betterauto.ui.map

import androidx.compose.animation.core.tween
import androidx.compose.runtime.remember
import com.simoneluconi.betterauto.carcare.CareStore
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.NavState
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.nav.PlaceSearch
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Which parking places to offer at the arrival, and when the arrival card comes: pure, tested without Android. */
internal object ParkingRank {
    /** The card comes this close to the destination (along the route). */
    const val ARRIVAL_M = 300.0

    /** Farther than this from the destination a car park is not "nearby". */
    const val MAX_M = 1_000.0

    /** Two results this close are one place (the two sources name the same car park). */
    private const val SAME_M = 40.0

    /**
     * The [limit] places of [found] nearest to the destination ([lat], [lon]) within [MAX_M], with how far each is from
     * it: the destination itself left out (it may be a car park already), the same place found twice kept once.
     */
    fun rank(found: List<Destination>, lat: Double, lon: Double, limit: Int = 3): List<Pair<Destination, Double>> {
        val out = ArrayList<Pair<Destination, Double>>()
        for ((d, m) in found.map { it to distanceM(lat, lon, it.latitude, it.longitude) }.sortedBy { it.second }) {
            if (out.size >= limit) break
            if (m > MAX_M || m < SAME_M) continue
            if (out.any { distanceM(it.first.latitude, it.first.longitude, d.latitude, d.longitude) < SAME_M }) continue
            out += d to m
        }
        return out
    }

    /** Whether [nav] is on its last leg within [ARRIVAL_M] of the end: the arrival card's moment. */
    fun arriving(nav: NavState?): Boolean =
        nav != null && !nav.rerouting && nav.stop == null && nav.remainingM <= ARRIVAL_M

    /**
     * Whether the card latches on [target] (the trip's last place): arriving, on a route that ends there. Right after
     * the trip changes, the guidance still holds the old route for a moment: its arrival is not the new place's.
     */
    fun latches(nav: NavState?, target: Destination?): Boolean {
        if (nav == null || target == null || !arriving(nav)) return false
        val route = nav.route
        if (route.size == 0) return false
        val end = route.size - 1
        return distanceM(route.lat(end), route.lon(end), target.latitude, target.longitude) <= ROUTE_END_M
    }

    /** A route ending this close to a place leads there (a destination off the road is reached from its nearest point). */
    private const val ROUTE_END_M = 200.0

    /** The same place: a destination the driver drove on to from the card is not offered parking again. */
    fun same(a: Destination?, b: Destination?): Boolean =
        a != null && b != null && distanceM(a.latitude, a.longitude, b.latitude, b.longitude) < SAME_M
}

/**
 * The arrival card's state, kept by the map screen: the destination being arrived at, latched when the car gets
 * within [ParkingRank.ARRIVAL_M] so the card stays after the guidance ends by itself (the trip is cleared a few
 * seconds after the arrival), and the parking places found around it. Closed by "Done", a parking place picked or a
 * new trip.
 */
@Stable
class ArrivalCardState {
    var destination by mutableStateOf<Destination?>(null)
        private set

    /** Null while being searched (or not asked); empty when nothing was found. */
    var parking by mutableStateOf<List<Pair<Destination, Double>>?>(null)
        internal set

    /** The parking place last driven to from the card: no parking offered there again. */
    private var pickedParking: Destination? = null

    /** Destinations already closed with "Done": not opened again on the next position. */
    private var closed: Destination? = null

    /** Whether parking places are to be looked for at [destination] (not where the driver already went from the card). */
    val wantsParking: Boolean get() = destination != null && !ParkingRank.same(destination, pickedParking)

    fun update(nav: NavState?, places: List<Destination>) {
        val target = places.lastOrNull() ?: return
        if (!ParkingRank.latches(nav, target)) return
        if (ParkingRank.same(target, destination) || ParkingRank.same(target, closed)) return
        destination = target
        parking = null
        EventLog.log("Map: arriving, the arrival card shown")
    }

    fun pick(place: Destination) {
        pickedParking = place
        close()
        Trip.newDestination(place)
        EventLog.log("Map: arrival card, driving on to a car park")
    }

    fun done() {
        EventLog.log("Map: arrival card, done")
        if (Navigation.state.value != null || Trip.places.value.isNotEmpty()) Navigation.end()
        close()
    }

    /** A new trip: the card for the old one goes. */
    fun newTrip() {
        if (destination != null && !ParkingRank.same(Trip.places.value.lastOrNull(), destination)) close()
        // A trip set again to a place closed before gets its card again
        closed = null
    }

    /** Left open a long while after the guidance ended: put away. */
    fun dismiss() = close()

    private fun close() {
        closed = destination
        destination = null
        parking = null
    }
}

/** The searches for parking: a general word, plus the driver's language's own ("جراج", "موقف سيارات"). */
internal fun parkingQueries(context: Context): List<String> = when (AppLocales.voice(context).language) {
    "ar" -> listOf("parking", "جراج", "موقف سيارات")
    "it" -> listOf("parking", "parcheggio")
    else -> listOf("parking")
}

/**
 * The arrival card, in the maneuver card's column: where the car is arriving, the nearest parking places (when the
 * setting allows, [parkingOn]) with how far each is from the destination, a tap driving there, and "Done", ending the
 * guidance. The guidance's own arrival (the stop reached, "you have arrived") goes on as before.
 */
@Composable
fun ArrivalCard(state: ArrivalCardState, parkingOn: Boolean, modifier: Modifier = Modifier) {
    val destination = state.destination ?: return
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val searching = parkingOn && state.wantsParking
    LaunchedEffect(destination, searching) {
        if (!searching || state.parking != null) return@LaunchedEffect
        // The car is all but there: the searches, biased to the car, look around the destination
        val found = coroutineScope {
            parkingQueries(context).map { q -> async { runCatching { PlaceSearch.search(context, q, limit = 8) }.getOrNull().orEmpty() } }.awaitAll()
        }.flatten().map { it.destination }
        state.parking = ParkingRank.rank(found, destination.latitude, destination.longitude)
        EventLog.log("Map: arrival card, ${state.parking?.size ?: 0} parking places nearby")
    }
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .widthIn(max = 460.dp)
            .shadow(8.dp, shape)
            .glass(shape) { it.glass }
            .clip(shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CarIcon(CarIcons.Arrive, colors.accent, Modifier.size(26.dp))
            Column(Modifier.weight(1f)) {
                CarLabel(stringResource(R.string.nav_arrival_title), 16.sp, colors.text2, weight = FontWeight.Bold, maxLines = 1)
                CarLabel(destination.name, 22.sp, colors.text, weight = FontWeight.ExtraBold, maxLines = 1, shrinkToFit = true)
                // A little fun: the fastest drive here this month, or how many times the car came
                val stat = remember(destination) {
                    ArrivalStat.of(CareStore.trips.value, destination.name, CareStore.openTrip()?.start, System.currentTimeMillis(), java.time.ZoneId.systemDefault())
                }
                when (stat) {
                    is ArrivalStat.Stat.Fastest -> stringResource(R.string.nav_arrival_fastest, stat.minutes)
                    is ArrivalStat.Stat.Nth -> stringResource(R.string.nav_arrival_nth, stat.n)
                    null -> null
                }?.let { CarLabel(it, 16.sp, colors.accent, weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true) }
            }
        }
        if (searching) {
            CarLabel(stringResource(R.string.nav_arrival_parking), 17.sp, colors.text2, weight = FontWeight.Bold, maxLines = 1)
            val list = state.parking
            when {
                list == null -> CarLabel(stringResource(R.string.nav_arrival_parking_searching), 17.sp, colors.text2, maxLines = 1)
                list.isEmpty() -> CarLabel(stringResource(R.string.nav_arrival_parking_none), 17.sp, colors.text2, maxLines = 2)
                else -> for ((place, metres) in list) {
                    val distance = distanceText(metres, units)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .carClickable(RoundedCornerShape(18.dp), "${place.name}, $distance") { state.pick(place) }
                            .background(colors.surface2, RoundedCornerShape(18.dp))
                            .height(52.dp)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CarIcon(CarIcons.Parking, colors.text, Modifier.size(22.dp))
                        CarLabel(place.name, 18.sp, colors.text, Modifier.weight(1f), weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true)
                        CarLabel(distance, 17.sp, colors.text2, weight = FontWeight.Bold, tabularNumbers = true)
                    }
                }
            }
        }
        // Arrived where the driver lives or works: saved for the map's chips and "take me home"
        SaveAsRow(destination, height = 48.dp)
        val done = stringResource(R.string.nav_arrival_done)
        Box(
            Modifier
                .fillMaxWidth()
                .carClickable(RoundedCornerShape(50), done) { state.done() }
                .background(colors.accent, RoundedCornerShape(50))
                .height(52.dp),
            contentAlignment = Alignment.Center,
        ) {
            CarLabel(done, 19.sp, colors.onAccent, weight = FontWeight.ExtraBold, maxLines = 1)
        }
    }
}

/** The arrival card's little stat, from the trip log: pure. */
internal object ArrivalStat {
    sealed interface Stat {
        data class Fastest(val minutes: Int) : Stat
        data class Nth(val n: Int) : Stat
    }

    /**
     * Against this month's drives that ended at [to]: the fastest of them when this one ([startedAt] to [now], a
     * real drive of 2 minutes or more) beat them all, else which drive here this is; null the first time.
     */
    fun of(trips: List<com.simoneluconi.betterauto.carcare.TripRecord>, to: String, startedAt: Long?, now: Long, zone: java.time.ZoneId): Stat? {
        val monthStart = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val before = trips.filter { it.to == to && it.start >= monthStart && it.durationMs > 0 }
        if (before.isEmpty()) return null
        val took = startedAt?.let { now - it }
        if (took != null && took >= MIN_DRIVE_MS && took < before.minOf { it.durationMs }) return Stat.Fastest(Math.round(took / 60_000.0).toInt())
        return Stat.Nth(before.size + 1)
    }

    private const val MIN_DRIVE_MS = 2 * 60_000L
}

/**
 * Confetti over the map as the car arrives: a burst from the top, the pieces fluttering down in the accent and a few
 * bright colours, gone in [CONFETTI_MS]. Once per [key] (the destination). Drawn only while it falls.
 */
@Composable
internal fun Confetti(key: Any?, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val progress = remember(key) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(key) { progress.animateTo(1f, tween(CONFETTI_MS, easing = androidx.compose.animation.core.LinearEasing)) }
    if (progress.value >= 1f) return
    val palette = listOf(colors.accent, Color(0xFFFFC94A), Color(0xFFFF6B8A), Color(0xFF6BE3A8), Color.White)
    val pieces = remember(key) {
        val random = kotlin.random.Random(System.nanoTime())
        List(80) { ConfettiPiece(random.nextFloat(), -random.nextFloat() * 0.3f, (random.nextFloat() - 0.5f) * 0.5f, 0.7f + random.nextFloat() * 0.8f, random.nextFloat() * 360f, (random.nextFloat() - 0.5f) * 900f, palette[random.nextInt(palette.size)], random.nextFloat()) }
    }
    androidx.compose.foundation.Canvas(modifier) {
        val t = progress.value
        val unit = minOf(size.width, size.height) / 100f
        for (p in pieces) {
            val x = (p.x + p.drift * t + 0.02f * kotlin.math.sin((t * 8 + p.wobble * 6) * Math.PI).toFloat()) * size.width
            val y = (p.y + p.speed * t * 1.4f) * size.height
            if (y < -unit * 4) continue
            val fade = if (t > 0.75f) (1f - t) / 0.25f else 1f
            rotate(p.spin + p.turn * t, Offset(x, y)) {
                drawRect(p.color.copy(alpha = fade), Offset(x - unit * 0.9f, y - unit * 0.45f), Size(unit * 1.8f, unit * 0.9f))
            }
        }
    }
}

private class ConfettiPiece(
    val x: Float, val y: Float, val drift: Float, val speed: Float,
    val spin: Float, val turn: Float, val color: Color, val wobble: Float,
)

private const val CONFETTI_MS = 3_500

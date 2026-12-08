package com.simoneluconi.betterauto.ui.map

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

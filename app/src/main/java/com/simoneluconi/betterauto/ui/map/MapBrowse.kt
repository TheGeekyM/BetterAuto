package com.simoneluconi.betterauto.ui.map

import android.content.Context
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.map.nav.PlaceResult
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.simoneluconi.betterauto.map.nav.PlaceSearch
import org.maplibre.android.geometry.LatLng
import androidx.compose.runtime.produceState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.PlaceKind
import com.simoneluconi.betterauto.car.CarMotion
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.Destinations
import com.simoneluconi.betterauto.map.nav.SavedPlace
import com.simoneluconi.betterauto.map.nav.SavedPlaces
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.map.roads.RoadState
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.smarthome.SmartHome
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import com.simoneluconi.betterauto.voice.VoiceAssistant
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The shortcuts under the map's search: the assistant, the driver's two places, then places around by kind. */
enum class MapChip { ASK, HOME, WORK, GAS, RESTAURANTS, MOSQUES, PARKING }

/** When the map shows its browsing layer and what its shortcuts lead to: pure, tested without Android. */
internal object MapBrowse {
    /**
     * The search pill, the chips and the place card: only with no trip ([tripPlaces]), no guidance and the car not
     * moving ([CarMotion.UNKNOWN] counts as standing, as for the settings). Typing is for a car standing; on the way the
     * voice stays (the status bar's mic, the steering wheel's key, "hi batata").
     */
    fun shown(tripPlaces: Int, guiding: Boolean, motion: CarMotion): Boolean =
        tripPlaces == 0 && !guiding && motion != CarMotion.MOVING

    /**
     * The driver's home or work: the one saved ([stored], "Save as Home"), else from what is already kept: for home
     * the linked smart home's place, else the newest recent destination called so (or within reach of that home);
     * null when there is none yet ([SavedPlaces.pick]).
     */
    fun saved(kind: PlaceKind, recents: List<Destination>, smartHome: Destination?, stored: Destination? = null): Destination? =
        SavedPlaces.pick(if (kind == PlaceKind.WORK) SavedPlace.WORK else SavedPlace.HOME, stored, smartHome, recents)

    /** The linked smart home's place, as a destination. */
    fun smartHome(): Destination? =
        SmartHome.linked.value.firstNotNullOfOrNull { it.catalog.value?.home }?.let { Destination(it.name, null, it.latitude, it.longitude) }
}

/** What a place chip searches for, in the voice's language (the queries the route strip and the arrival card use). */
internal fun chipQuery(context: Context, chip: MapChip): String? = when (chip) {
    MapChip.GAS -> fuelQuery(context)
    MapChip.MOSQUES -> mosqueQuery(context)
    MapChip.PARKING -> parkingQueries(context).first()
    MapChip.RESTAURANTS -> when (AppLocales.voice(context).language) {
        "ar" -> "مطعم"
        "it" -> "ristorante"
        else -> "restaurant"
    }
    else -> null
}

/**
 * The search over the map, as on a phone's maps app: a floating pill ("Search here", the assistant's mic at its end),
 * the chips beside it on a wide frame, under it on a narrow one. [pillWidth]: the pill's; [chipsWidth]: the room for
 * the chips, which scroll sideways.
 */
@Composable
internal fun MapSearchBar(wide: Boolean, pillWidth: Dp, chipsWidth: Dp, onSearch: () -> Unit, onChip: (MapChip) -> Unit) {
    if (wide) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SearchPill(pillWidth, onSearch)
            MapChips(chipsWidth, onChip)
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SearchPill(pillWidth, onSearch)
            MapChips(chipsWidth, onChip)
        }
    }
}

@Composable
private fun SearchPill(width: Dp, onSearch: () -> Unit) {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    val shape = RoundedCornerShape(50)
    val label = stringResource(R.string.map_search_here)
    Row(
        Modifier
            .width(width)
            .height(PILL_HEIGHT)
            .shadow(6.dp, shape, clip = false)
            .carClickable(shape, label, onClick = onSearch)
            .glass(shape) { it.glass }
            .padding(start = 20.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CarIcon(CarIcons.Search, colors.text2, Modifier.size(26.dp))
        CarLabel(label, 20.sp, colors.text2, Modifier.weight(1f), maxLines = 1, shrinkToFit = true)
        // The assistant from here too: what the driver can't type, they say
        Box(
            Modifier
                .size(PILL_HEIGHT - 12.dp)
                .carClickable(CircleShape, stringResource(R.string.voice_start)) { VoiceAssistant.toggle(context) }
                .background(colors.surface2, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            CarIcon(CarIcons.Mic, colors.accent, Modifier.size(24.dp))
        }
    }
}

@Composable
private fun MapChips(width: Dp, onChip: (MapChip) -> Unit) {
    Row(
        Modifier
            .width(width)
            .horizontalScroll(rememberScrollState())
            // Room inside the scroll's clip for the chips' shadow and focus ring
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (chip in MapChip.entries) {
            val (icon, label) = chipLook(chip)
            Chip(icon, stringResource(label), accent = chip == MapChip.ASK) { onChip(chip) }
        }
    }
}

private fun chipLook(chip: MapChip): Pair<ImageVector, Int> = when (chip) {
    MapChip.ASK -> CarIcons.Sparkle to R.string.map_chip_ask
    MapChip.HOME -> CarIcons.Home to R.string.map_chip_home
    MapChip.WORK -> CarIcons.Work to R.string.map_chip_work
    MapChip.GAS -> CarIcons.FuelPump to R.string.map_chip_gas
    MapChip.RESTAURANTS -> CarIcons.Restaurant to R.string.map_chip_restaurants
    MapChip.MOSQUES -> CarIcons.MosqueDome to R.string.map_chip_mosques
    MapChip.PARKING -> CarIcons.Parking to R.string.map_chip_parking
}

/** One chip: glass, its icon and its name; the assistant's icon in the accent. */
@Composable
internal fun Chip(icon: ImageVector, label: String, accent: Boolean, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .height(CHIP_HEIGHT)
            .shadow(4.dp, shape, clip = false)
            .carClickable(shape, label, onClick = onClick)
            .glass(shape) { it.glass }
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CarIcon(icon, if (accent) colors.accent else colors.text, Modifier.size(22.dp))
        CarLabel(label, 18.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * The phone maps' bottom sheet, folded into a card at the bottom left so it never covers the car: a handle, where the
 * car is (the road's numbers and name) with the car's outside temperature, and the latest [recents] destinations to
 * drive to with a tap. The handle and the title unfold it into "Where to?" ([onOpen]).
 */
@Composable
internal fun MapPlaceCard(road: RoadState?, width: Dp, recents: Int, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    val units = rememberUnits()
    val shape = RoundedCornerShape(28.dp)
    LaunchedEffect(Unit) { Destinations.init(context) }
    val recent by Destinations.recents.collectAsStateWithLifecycle()
    val outside by remember { VehicleData.snapshot.map { it.environment?.value?.temperatureC }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(VehicleData.snapshot.value.environment?.value?.temperatureC)
    Column(
        modifier
            .width(width)
            .shadow(8.dp, shape, clip = false)
            .glass(shape) { it.glass }
            .clip(shape)
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val head = RoundedCornerShape(18.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .carClickable(head, stringResource(R.string.nav_destinations), onClick = onOpen)
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.width(40.dp).height(5.dp).background(colors.line, RoundedCornerShape(50)))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                road?.refs?.forEach { RoadShield(it) }
                CarLabel(
                    road?.name ?: stringResource(R.string.map_around_here), 22.sp, colors.text, Modifier.weight(1f),
                    weight = FontWeight.ExtraBold, maxLines = 1, shrinkToFit = true,
                )
                // The weather chip: the car's own thermometer (the phone's weather widget has no values to read)
                outside?.let { t ->
                    Row(
                        Modifier.clip(RoundedCornerShape(50)).background(colors.surface2).padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CarIcon(CarIcons.Thermometer, colors.accent, Modifier.size(20.dp))
                        CarLabel(units.temperature(t, 0), 18.sp, colors.text, weight = FontWeight.Bold, tabularNumbers = true, maxLines = 1)
                    }
                }
            }
        }
        val fix = MapLocation.fix.value
        for (place in recent.take(recents)) {
            val distance = fix?.let { distanceM(it.latitude, it.longitude, place.latitude, place.longitude) }
            PanelRow(
                CarIcons.Map, place.name,
                listOfNotNull(place.address, distance?.let { distanceText(it, units) }).joinToString(" · ").ifBlank { null },
                Modifier,
            ) { Trip.choose(place) }
        }
    }
}

private val PILL_HEIGHT = 60.dp
private val CHIP_HEIGHT = 48.dp

/**
 * The dropped pin's card, as in Google Maps: its name (the shared place's, else the street or area at it), its
 * address and how far; Go ([Trip.choose]: during a trip, a stop or the new destination); save it as Home or Work,
 * share it (the phone's share sheet), or the gas stations, parking and restaurants around it, each a tap to go.
 * The address comes a moment after (the geocoder): Go does not wait for it.
 */
@Composable
internal fun PinCard(
    pin: DroppedPin.Pin,
    width: Dp,
    onGo: (Destination) -> Unit,
    onSaved: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    val units = rememberUnits()
    val lat = pin.at.latitude
    val lon = pin.at.longitude
    val place by produceState(pin.place ?: Destination(PlaceSearch.pinName(lat = lat, lon = lon), null, lat, lon), pin) {
        if (pin.place == null) value = PlaceSearch.at(context, lat, lon)
    }
    var nearby by remember(pin) { mutableStateOf<MapChip?>(null) }
    val around by produceState<List<PlaceResult>?>(null, pin, nearby) {
        value = null
        val q = nearby?.let { chipQuery(context, it) } ?: return@produceState
        value = runCatching { PlaceSearch.search(context, q, around = lat to lon) }.getOrDefault(emptyList())
            .sortedBy { distanceM(lat, lon, it.destination.latitude, it.destination.longitude) }.take(NEARBY_ROWS)
    }
    val distance = MapLocation.fix.value?.let { distanceM(it.latitude, it.longitude, lat, lon) }
    Column(
        modifier
            .width(width)
            .shadow(8.dp, RoundedCornerShape(28.dp), clip = false)
            .glass(RoundedCornerShape(28.dp)) { it.glass }
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CarLabel(place.name, 24.sp, colors.text, weight = FontWeight.ExtraBold, maxLines = 2, shrinkToFit = true)
        listOfNotNull(place.address?.takeIf { it != place.name }, distance?.let { distanceText(it, units) }).joinToString(" · ").takeIf { it.isNotEmpty() }
            ?.let { CarLabel(it, 17.sp, colors.text2, maxLines = 2) }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Chip(CarIcons.Home, stringResource(R.string.map_pin_set_home), accent = false) {
                Destinations.save(SavedPlace.HOME, place)
                onSaved(R.string.map_pin_saved_home)
            }
            Chip(CarIcons.Work, stringResource(R.string.map_pin_set_work), accent = false) {
                Destinations.save(SavedPlace.WORK, place)
                onSaved(R.string.map_pin_saved_work)
            }
            Chip(CarIcons.Share, stringResource(R.string.map_pin_share), accent = false) { sharePlace(context, place) }
            for (chip in listOf(MapChip.GAS, MapChip.PARKING, MapChip.RESTAURANTS)) {
                val (icon, label) = chipLook(chip)
                Chip(icon, stringResource(label), accent = nearby == chip) { nearby = if (nearby == chip) null else chip }
            }
        }
        if (nearby != null) {
            val found = around
            when {
                found == null -> CarLabel(stringResource(R.string.nav_searching), 17.sp, colors.text2)
                found.isEmpty() -> CarLabel(stringResource(R.string.nav_search_none), 17.sp, colors.text2)
                else -> for (r in found) {
                    val d = r.destination
                    val fromPin = distanceM(lat, lon, d.latitude, d.longitude)
                    PanelRow(chipLook(nearby!!).first, d.name, distanceText(fromPin, units), Modifier) { onGo(d) }
                }
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChoicePill(stringResource(R.string.map_pin_go), primary = true, knob = false, Modifier.weight(1f)) { onGo(place) }
            ChoicePill(stringResource(R.string.voice_call_cancel), primary = false, knob = false, Modifier.weight(1f), onClose)
        }
    }
}

/** The phone's share sheet with the place's name and a map link anyone can open. */
private fun sharePlace(context: Context, place: Destination) {
    val link = "https://maps.google.com/?q=%.6f,%.6f".format(java.util.Locale.ROOT, place.latitude, place.longitude)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, "${place.name}\n$link")
    runCatching {
        context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { EventLog.log("Map: sharing a pin failed: $it") }
}

// Two: with more the card no longer fits a car's short screen
private const val NEARBY_ROWS = 2

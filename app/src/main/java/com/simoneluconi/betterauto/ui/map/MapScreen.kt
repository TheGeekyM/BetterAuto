package com.simoneluconi.betterauto.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.simoneluconi.betterauto.ui.phone.CallRed
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.SystemClock
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.assist.PlaceKind
import com.simoneluconi.betterauto.car.CarMotionState
import com.simoneluconi.betterauto.map.nav.Destinations
import com.simoneluconi.betterauto.map.nav.SavedPlace
import com.simoneluconi.betterauto.settings.MapOrientation
import com.simoneluconi.betterauto.voice.VoiceAssistant
import kotlinx.coroutines.delay
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapLocationProblem
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.map.hazards.HazardWatch
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.map.nav.Trip
import com.simoneluconi.betterauto.map.roads.RoadInfo
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.launcher.carZone
import com.simoneluconi.betterauto.ui.launcher.contentFocus
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass

/**
 * The Map section: the map following the car. The knob goes from the map to its buttons as on any screen (zoom by
 * pressing + or −; turning to zoom kept it on the map, a road test); a press on the map comes back to the car or
 * opens the destinations. Touch moves and pinches it, with "recenter" while it is moved away. With no trip and the car
 * standing it is also for browsing, as on a phone's maps app ([MapBrowse]): a search pill with chips up top, a card with
 * the road, the outside temperature and recent places at the bottom left (clear of the car), layers and compass.
 * The map itself is under the whole screen, as the home's ([MapSectionBackground]); this draws what floats over it.
 */
@Composable
fun MapScreen(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val orientation by settings.mapOrientation.collectAsStateWithLifecycle()
    val zoom by settings.mapZoom.collectAsStateWithLifecycle()
    val autoZoom by settings.mapAutoZoom.collectAsStateWithLifecycle()
    val showLimit by settings.showSpeedLimit.collectAsStateWithLifecycle()
    val showSpeed by settings.mapShowSpeed.collectAsStateWithLifecycle()
    val road by RoadInfo.state.collectAsStateWithLifecycle()
    val nav by Navigation.state.collectAsStateWithLifecycle()
    val places by Trip.places.collectAsStateWithLifecycle()
    val offer by Trip.offer.collectAsStateWithLifecycle()
    val guidance by settings.guidanceVoice.collectAsStateWithLifecycle()
    val planning by Navigation.planning.collectAsStateWithLifecycle()
    val alternatives by Navigation.alternatives.collectAsStateWithLifecycle()
    val junctionOn by settings.junctionView.collectAsStateWithLifecycle()
    val stripOn by settings.routeStrip.collectAsStateWithLifecycle()
    val parkingOn by settings.arrivalParking.collectAsStateWithLifecycle()
    val reportsOn by settings.hazardReports.collectAsStateWithLifecycle()
    val motion by CarMotionState.state.collectAsStateWithLifecycle()
    val buildings3d by settings.map3dBuildings.collectAsStateWithLifecycle()
    // The report choice, open since the tap (elapsedRealtime: the bump was just before); "saved" shown a moment after
    var reportAt by remember { mutableStateOf<Long?>(null) }
    var savedText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(savedText) {
        if (savedText != null) {
            delay(SAVED_MS)
            savedText = null
        }
    }
    val context = LocalContext.current
    // The arrival card, latched near the destination: it stays when the guidance ends by itself on arrival
    val arrival = remember { ArrivalCardState() }
    LaunchedEffect(nav, places) { arrival.update(nav, places) }
    // Latched near the destination (its parking searched meanwhile), shown only once the car is there
    val arrivalShown = arrival.destination != null && (nav?.arrived ?: true)
    LaunchedEffect(arrivalShown, nav == null) {
        if (arrivalShown && nav == null) {
            delay(ARRIVAL_KEEP_MS)
            arrival.dismiss()
        }
    }
    val state = remember { CarMapState(zoom.level, tilt = SECTION_TILT) }
    LaunchedEffect(zoom) { state.setDefaultZoom(zoom.level) }
    // Lent to the map under the screen; only its own taken back, in case the next visit's screen already has it
    DisposableEffect(state) {
        MapSection.state = state
        onDispose { if (MapSection.state == state) MapSection.state = null }
    }
    var focused by remember { mutableStateOf(false) }
    var panelOpen by remember { mutableStateOf(false) }
    // The panel opened straight on its search, with this text (the search pill, a chip)
    var panelSearch by remember { mutableStateOf<String?>(null) }
    val mapFocus = remember { FocusRequester() }
    // A destination set meanwhile (on the phone, after "search on the phone"): the panel has done its job
    // (the panel is never open when the screen is first drawn)
    val newTrips by Trip.newTrips.collectAsStateWithLifecycle()
    LaunchedEffect(newTrips) {
        arrival.newTrip()
        if (panelOpen) {
            panelOpen = false
            runCatching { mapFocus.requestFocus() }
        }
    }
    // The knob's hint
    var hint by remember { mutableStateOf(false) }
    LaunchedEffect(hint) {
        if (hint) {
            delay(HINT_MS)
            hint = false
        }
    }
    val shape = RoundedCornerShape(32.dp)

    BoxWithConstraints(
        modifier
            .clip(shape)
            .carZone()
            .contentFocus()
            .focusRequester(mapFocus)
            .onFocusChanged {
                focused = it.isFocused
                // What the knob does here, until the driver uses it on the map; then again only after a good rest.
                // Being given the focus is not using it: the map takes it by itself when a trip starts
                if (it.isFocused && SystemClock.elapsedRealtime() - mapKnobUsedAt > HINT_AGAIN_MS) hint = true
            }
            .onPreviewKeyEvent { event ->
                // The destinations panel and the stop-or-destination choice have the knob while they are open; the
                // buttons over the map take their own presses
                if (panelOpen || offer != null || !focused) return@onPreviewKeyEvent false
                val down = event.type == KeyEventType.KeyDown
                when (event.key) {
                    // A press: back to the car if the map was moved away, else where to go
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (down) {
                            mapKnobUsedAt = SystemClock.elapsedRealtime()
                            hint = false
                            if (!state.following) {
                                state.recenter()
                                EventLog.log("Map: back to the car")
                            } else {
                                panelOpen = true
                            }
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
    ) {
        // The route strip along the edge: down the side of a wide frame, across the top of a narrow one
        val stripShown = stripOn && nav != null && planning == null
        val stripVertical = maxWidth > maxHeight
        val startInset = if (stripShown && stripVertical) 18.dp + STRIP_THICKNESS else 0.dp
        val topInset = if (stripShown && !stripVertical) 18.dp + STRIP_THICKNESS else 0.dp
        // The junction or arrival card beside the maneuver card where the frame is wide enough, else under it
        val sideBySide = maxWidth - startInset >= SIDE_BY_SIDE_MIN
        val short = maxHeight < SHORT_FRAME
        // The junction close-up at the right where there is room for it beside the maneuver card and the buttons
        val junctionRight = maxWidth - startInset >= JUNCTION_RIGHT_MIN
        val sideCard: @Composable () -> Unit = {
            val current = nav
            when {
                current != null && junctionOn && !junctionRight ->
                    JunctionView(current, junctionLanes(current.next), signHeight = if (!sideBySide && short) 110.dp else 210.dp)
            }
        }

        // Browsing: no trip and the car standing (the arrival card still up counts as the trip). The pill and chips
        // leave the top right corner to the layers button
        val browse = MapBrowse.shown(places.size, nav != null || arrivalShown, motion)
        val wide = maxWidth >= WIDE_BROWSE
        val room = maxWidth - 36.dp - BUTTON_SIZE - 12.dp
        val pillWidth = if (wide) minOf(PILL_WIDTH, room / 2) else room
        val chipsWidth = if (wide) room - pillWidth - 12.dp else room
        fun openPanel(search: String?) {
            panelSearch = search
            panelOpen = true
        }
        fun onChip(chip: MapChip) {
            EventLog.log("Map: chip ${chip.name.lowercase()}")
            when (chip) {
                MapChip.ASK -> VoiceAssistant.toggle(context)
                MapChip.HOME, MapChip.WORK -> {
                    Destinations.init(context)
                    val kind = if (chip == MapChip.HOME) PlaceKind.HOME else PlaceKind.WORK
                    val stored = Destinations.saved.value[if (chip == MapChip.HOME) SavedPlace.HOME else SavedPlace.WORK]
                    // Not known yet: the search, to find it and go (then "Save as Home" in the panel)
                    MapBrowse.saved(kind, Destinations.recents.value, MapBrowse.smartHome(), stored)?.let { Trip.choose(it) } ?: openPanel("")
                }
                else -> openPanel(chipQuery(context, chip))
            }
        }

        // The next maneuver while a route is on, the word on the position under it
        Row(
            Modifier.align(Alignment.TopStart).padding(start = 18.dp + startInset, top = 18.dp + topInset, end = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AnimatedVisibility(browse, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    MapSearchBar(wide, pillWidth, chipsWidth, onSearch = { openPanel("") }, onChip = { onChip(it) })
                }
                // A trip waiting for its route says why where the maneuver goes
                val waiting = planning
                if (waiting != null && places.isNotEmpty()) {
                    PlanningCard(waiting, places, onRetry = { Navigation.retry() }, onEnd = { Navigation.end() })
                } else {
                    // On a short frame with the cards stacked, the arrival card takes the maneuver card's place
                    if (!(arrivalShown && !sideBySide && short)) nav?.let { ManeuverCard(it, junctionShown = junctionOn) }
                    if (!sideBySide) sideCard()
                }
                MapStatus()
                // Browsing, the top right is the layers button's
                if (browse) MapAttribution()
            }
            if (sideBySide && planning == null) sideCard()
        }
        // The credits up in the free corner: the bottom is for the road
        if (!browse) MapAttribution(Modifier.align(Alignment.TopEnd).padding(top = 14.dp + topInset, end = 14.dp))
        // The junction close-up at the right, under the credits and left of the buttons; it slides in as the turn nears
        nav?.takeIf { junctionRight && junctionOn && !arrivalShown && planning == null }?.let { current ->
            JunctionView(
                current, junctionLanes(current.next),
                Modifier.align(Alignment.TopEnd).padding(top = 18.dp + topInset + 26.dp, end = 18.dp + BUTTON_SIZE + 14.dp),
                fromEnd = true,
            )
        }
        AnimatedVisibility(browse, Modifier.align(Alignment.TopEnd).padding(18.dp), enter = fadeIn(), exit = fadeOut()) {
            MapButton(CarIcons.Layers, stringResource(R.string.settings_map_3d_buildings), BUTTON_SIZE, CircleShape, if (buildings3d) colors.accent else colors.text) {
                settings.setMap3dBuildings(!buildings3d)
            }
        }
        // A marked bump or pothole ahead: flashing at the top, in the middle, over everything on the road
        HazardAlert(Modifier.align(Alignment.TopCenter).padding(top = 18.dp + topInset))
        // Or a speed camera, when it is the nearer: one alert at a time, in the same place
        CameraAlert(Modifier.align(Alignment.TopCenter).padding(top = 18.dp + topInset))
        // Arrived: the card rises from the bottom, over the road's name and the speed
        AnimatedVisibility(
            arrivalShown,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp, start = 18.dp + startInset, end = 18.dp + BUTTON_SIZE + 14.dp),
            enter = slideInVertically(tween(450)) { it } + fadeIn(tween(450)),
            exit = slideOutVertically(tween(300)) { it } + fadeOut(tween(300)),
        ) {
            ArrivalCard(arrival, parkingOn, Modifier.widthIn(min = 360.dp))
        }
        // Arrived: a burst of confetti over the map, once per arrival
        if (arrivalShown) Confetti(arrival.destination, Modifier.matchParentSize())
        nav?.takeIf { stripShown }?.let {
            RouteStrip(it, places, vertical = stripVertical, modifier = Modifier.matchParentSize().padding(18.dp))
        }

        // The trip along the bottom as in Google Maps, with the other routes while they are offered (the arrival card
        // takes its place); the speed, the road's name and the rest at the bottom go up above it, whatever its height
        val tripSheet = nav != null && planning == null && !arrivalShown
        val density = LocalDensity.current
        var sheetHeight by remember { mutableStateOf(0.dp) }
        val lift = if (tripSheet) sheetHeight + 12.dp else 0.dp
        nav?.takeIf { tripSheet }?.let {
            TripSheet(
                it, alternatives,
                onChoose = { r -> Navigation.chooseRoute(r) },
                onKeep = { Navigation.dismissRoutes() },
                onEnd = { Navigation.end() },
                // As wide as what it shows, at the bottom left: the map keeps the rest of the bottom
                modifier = Modifier.align(Alignment.BottomStart)
                    .padding(start = 18.dp + startInset, end = 18.dp + BUTTON_SIZE + 14.dp, bottom = 18.dp)
                    .onSizeChanged { size -> sheetHeight = with(density) { size.height.toDp() } },
            )
        }
        // The road under the car: its limit at the bottom left, as on a factory display, its name in the middle
        // (browsing, the name is in the place card)
        // (the map moved away from the car, the recenter pill takes its place)
        road?.takeIf { !browse && state.following }?.let { current ->
            RoadNamePill(current, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp + lift))
        }
        // Back to the car, in the middle at the bottom where the eye goes (the driver asked), over the trip bar
        AnimatedVisibility(
            visible = !state.following,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp + lift),
            enter = fadeIn() + scaleIn(initialScale = 0.8f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
        ) {
            RecenterPill { state.recenter() }
        }
        // The car's speed beside the road's limit (or a camera's ahead), as on a factory navigation screen; browsing,
        // the place card under it, folded away as the car moves or a trip starts
        val cardWidth = minOf(CARD_WIDTH, maxWidth - 54.dp - BUTTON_SIZE - startInset)
        val cardRecents = if (maxHeight < TALL_FRAME) 1 else 2
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 18.dp + startInset, top = 18.dp, end = 18.dp, bottom = 18.dp + lift),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val pin = DroppedPin.value
            // The pin's card takes the room (the car's own dashboard shows the speed meanwhile)
            if (pin == null) SpeedAndLimit(road, showSpeed, showLimit)
            if (pin != null) {
                PinCard(
                    pin, cardWidth,
                    onGo = { DroppedPin.value = null; Trip.choose(it) },
                    onSaved = { savedText = context.getString(it) },
                    onClose = { DroppedPin.value = null },
                )
            }
            AnimatedVisibility(browse && pin == null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                MapPlaceCard(road, cardWidth, cardRecents, onOpen = { openPanel(null) })
            }
        }

        if (CarIconChooser.open) CarIconSheet(onClose = { CarIconChooser.open = false })

        // What the knob does on the map, above the road's name
        AnimatedVisibility(
            visible = hint && focused,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp + lift),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            CarLabel(
                stringResource(R.string.map_knob_hint), 18.sp, colors.text, weight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier
                    .glass(RoundedCornerShape(50)) { it.glass }
                    .clip(RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }

        // Zoom always in the same place, so nothing moves under the finger
        Row(
            Modifier.align(Alignment.BottomEnd).padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // The voice guidance during a trip, above the rest so nothing moves when it comes
                if (places.isNotEmpty()) {
                    MapButton(guidance.icon(), stringResource(R.string.nav_voice), BUTTON_SIZE, CircleShape, dark = true) {
                        settings.setGuidanceVoice(guidance.next())
                    }
                }
                // One tall pill of glass, the buttons split by hairlines: clear while browsing, the darker floating glass
                // while driving, over a busy map going by. Not clipped: the focus ring of each button is drawn just outside it
                Column(
                    Modifier.glass(RoundedCornerShape(BUTTON_SIZE / 2)) { if (browse) it.surface else it.glass },
                ) {
                    val line = @Composable { Box(Modifier.width(BUTTON_SIZE).padding(horizontal = 14.dp).height(1.dp).background(colors.line)) }
                    // North up or the way the car goes, on a trip too (the way back from north up): a compass's N under
                    // its red tip, the N in the accent while north stays up
                    val north = orientation == MapOrientation.NORTH
                    NorthButton(north) { settings.setMapOrientation(if (north) MapOrientation.HEADING else MapOrientation.NORTH) }
                    line()
                    // A bump or pothole just passed: right above the search, so it is found by feel
                    if (reportsOn) {
                        MapButton(CarIcons.RoadHazard, stringResource(R.string.map_report), BUTTON_SIZE, null) { reportAt = SystemClock.elapsedRealtime() }
                        line()
                    }
                    if (browse) {
                        MapButton(CarIcons.Directions, stringResource(R.string.map_directions), BUTTON_SIZE, null, colors.map.route) { openPanel(null) }
                    } else {
                        MapButton(CarIcons.Search, stringResource(R.string.nav_destinations), BUTTON_SIZE, null) { openPanel(null) }
                    }
                    line()
                    MapButton(CarIcons.Plus, stringResource(R.string.map_zoom_in), BUTTON_SIZE, null) { zoomBy(state, 1.0) }
                    line()
                    MapButton(CarIcons.Minus, stringResource(R.string.map_zoom_out), BUTTON_SIZE, null) { zoomBy(state, -1.0) }
                }
            }
        }

        savedText?.let { HazardSaved(true, it, Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp + lift)) }
        reportAt?.let { at ->
            fun close() {
                reportAt = null
                runCatching { mapFocus.requestFocus() }
            }
            HazardChoice(
                onPick = { kind ->
                    val said = HazardWatch.reportTapped(context, kind, at)
                    savedText = if (said == R.string.hazard_saved) context.getString(said) + " \uD83D\uDC4D" else context.getString(said)
                    close()
                },
                onCancel = { close() },
            )
        }

        if (panelOpen && offer == null) {
            DestinationPanel(search = panelSearch, onClose = {
                panelOpen = false
                panelSearch = null
                // The knob goes back to the map
                runCatching { mapFocus.requestFocus() }
            })
        }
        offer?.let { place ->
            fun done() {
                Trip.clearOffer()
                panelOpen = false
                runCatching { mapFocus.requestFocus() }
            }
            TripChoice(
                place, places.lastOrNull(),
                onStop = {
                    val fix = MapLocation.fix.value
                    Trip.addStop(place, fix?.latitude, fix?.longitude)
                    done()
                },
                onNewDestination = {
                    Trip.newDestination(place)
                    done()
                },
                onCancel = { done() },
            )
        }
    }
}

/**
 * The Map section's map, as the latest Android Auto's: under the whole screen ([MapSectionBackground], drawn by
 * `LauncherRoot`), the rail, the status bar and [MapScreen]'s cards and buttons floating over it.
 */
object MapSection {
    /** [MapScreen]'s camera, while it is on screen. */
    var state by mutableStateOf<CarMapState?>(null)

    /** The screen's area beside the bar and under the status bar, in the root (px): the car is framed in it. */
    var window by mutableStateOf<Rect?>(null)
}

/** The map under the whole Map section, moved by touch as before; the car framed in [MapSection.window]. */
@Composable
fun MapSectionBackground(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val orientation by settings.mapOrientation.collectAsStateWithLifecycle()
    val autoZoom by settings.mapAutoZoom.collectAsStateWithLifecycle()
    val state = MapSection.state
    val window = MapSection.window
    var bounds by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(state, window, bounds) {
        val map = bounds ?: return@LaunchedEffect
        val w = window ?: return@LaunchedEffect
        state?.setInset((w.left - map.left).toDouble(), (w.top - map.top).toDouble(), (map.right - w.right).toDouble(), (map.bottom - w.bottom).toDouble())
    }
    // The land's color until the screen lends its camera (its first frame), so nothing flashes
    Box(modifier.background(colors.map.land).onGloballyPositioned { bounds = it.boundsInRoot() }) {
        if (state != null) key(state) {
            CarMap(state, orientation, interactive = true, Modifier.fillMaxSize(), corner = 0.dp, autoZoom = autoZoom)
        }
    }
}

/**
 * A word on where the car's arrow comes from when it is not the car's own GPS: missing, the phone's
 * (only for a car with a GPS of its own: otherwise the phone is the normal way), estimated, or stale.
 */
@Composable
internal fun MapStatus(modifier: Modifier = Modifier, compact: Boolean = false) {
    val colors = LocalCarColors.current
    val problem by MapLocation.problem.collectAsStateWithLifecycle()
    val fix by MapLocation.fix.collectAsStateWithLifecycle()
    val lost by MapLocation.lost.collectAsStateWithLifecycle()
    val carHasGps by remember { VehicleData.snapshot.map { MapLocation.carHasGps(it) }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(MapLocation.carHasGps(VehicleData.snapshot.value))
    val current = fix
    val text = when {
        current == null && problem == MapLocationProblem.NO_PERMISSION -> R.string.map_no_permission
        current == null -> R.string.map_searching
        lost -> R.string.map_no_signal
        current.source == MapSource.ESTIMATED -> R.string.map_estimated
        current.source == MapSource.PHONE && carHasGps -> R.string.map_phone_gps
        else -> null
    } ?: return
    // Searching is just waiting; the others are a warning about what the arrow shows
    val warning = current != null
    Row(
        modifier
            .glass(RoundedCornerShape(50)) { it.glass }
            .clip(RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (warning) Box(Modifier.size(10.dp).background(WarningAmber, CircleShape))
        CarLabel(stringResource(text), if (compact) 16.sp else 18.sp, colors.text2, weight = FontWeight.Bold, maxLines = 2)
    }
}

/** The map data's credits, small in a corner as their licences ask. */
@Composable
internal fun MapAttribution(modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    // With a route on the map, its source too
    val routed by remember { Navigation.state.map { it != null }.distinctUntilChanged() }.collectAsStateWithLifecycle(Navigation.state.value != null)
    CarLabel(
        stringResource(if (routed) R.string.map_attribution_route else R.string.map_attribution), 11.sp, colors.text2, maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(colors.glass.copy(alpha = colors.glass.alpha * 0.8f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

private fun zoomBy(state: CarMapState, step: Double) {
    state.zoomBy(step)
    EventLog.log("Map: zoom to ${"%.1f".format(state.zoom)}")
}

/** A button over the map, for touch and the knob alike. [shape]: its own round background, else none (in a pill). */
@Composable
private fun MapButton(icon: ImageVector, label: String, size: Dp, shape: Shape?, tint: Color = LocalCarColors.current.text, dark: Boolean = false, onTap: () -> Unit) {
    val colors = LocalCarColors.current
    Box(
        Modifier
            .size(size)
            .carClickable(shape ?: CircleShape, label, onClick = onTap)
            .then(if (shape != null) Modifier.glass(shape) { if (dark) it.glass else it.surface } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        CarIcon(icon, tint, Modifier.size(30.dp))
    }
}

/** The map's way up, as a compass: a red tip over an N, the N in the accent while north stays up. */
@Composable
private fun NorthButton(north: Boolean, onTap: () -> Unit) {
    val colors = LocalCarColors.current
    Column(
        Modifier.size(BUTTON_SIZE).carClickable(CircleShape, stringResource(R.string.settings_map_orientation), onClick = onTap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Canvas(Modifier.size(14.dp, 10.dp)) {
            drawPath(Path().apply { moveTo(size.width / 2, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close() }, CallRed)
        }
        CarLabel("N", 19.sp, if (north) colors.accent else colors.text, weight = FontWeight.Bold)
    }
}

/**
 * Back to the car after the map was moved: a labelled glass pill at the bottom centre, its sign in the accent so it is
 * seen at a glance.
 */
@Composable
private fun RecenterPill(onTap: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    val label = stringResource(R.string.map_recenter)
    Row(
        Modifier
            .height(BUTTON_SIZE)
            .shadow(6.dp, shape, clip = false)
            .carClickable(shape, label, onClick = onTap)
            .glass(shape) { it.glass }
            .padding(start = 18.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CarIcon(CarIcons.Recenter, colors.accent, Modifier.size(28.dp))
        CarLabel(label, 20.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
    }
}

/** Bigger than the usual round button: on a map in motion a finger aims less well (52 was small to the touch). */
private val BUTTON_SIZE = 64.dp

/** When the knob was last used on the map ([SystemClock.elapsedRealtime]): the hint comes back only after a rest. */
private var mapKnobUsedAt = 0L
private const val HINT_MS = 3_000L
private const val SAVED_MS = 2_500L
private const val HINT_AGAIN_MS = 2 * 60_000L
private const val SECTION_TILT = 60.0

/** From this wide the search pill has the chips beside it, else under it. */
private val WIDE_BROWSE = 900.dp
private val PILL_WIDTH = 420.dp
private val CARD_WIDTH = 400.dp

/** Lower than this, the place card shows one recent place instead of two. */
private val TALL_FRAME = 660.dp

/** Room for the maneuver card, the junction close-up and the buttons in a row (the junction then at the right). */
private val JUNCTION_RIGHT_MIN = 18.dp + 460.dp + 24.dp + 420.dp + 14.dp + BUTTON_SIZE + 18.dp

/** Room for the maneuver card and a junction or arrival card side by side. */
private val SIDE_BY_SIDE_MIN = 18.dp + 460.dp + 12.dp + 380.dp + 18.dp

/** Lower than this, cards stacked under the maneuver card get smaller. */
private val SHORT_FRAME = 620.dp

/** The arrival card stays this long after the guidance ended, unless "Done" closes it first. */
private const val ARRIVAL_KEEP_MS = 2 * 60_000L

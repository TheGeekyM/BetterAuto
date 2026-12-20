package com.simoneluconi.betterauto.ui.map

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.car.Units
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.ui.widgets.Clock12
import com.simoneluconi.betterauto.ui.widgets.Clock24
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.map.nav.BridgeGuide
import com.simoneluconi.betterauto.map.nav.BridgeMove
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.nav.Maneuver
import com.simoneluconi.betterauto.map.nav.ManeuverKind
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.nav.NavState
import com.simoneluconi.betterauto.map.nav.RoutePlanning
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.ui.phone.CallGreen
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.LocalFormatLocale
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.theme.SignWhite
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import java.time.LocalTime
import kotlin.math.roundToInt

/**
 * The next maneuver, as a factory navigation shows it: its arrow, how far it is, the street it leads onto, the lanes
 * to be in when the route has them and it is near ([LANES_M]), and the next stop. What is left of the trip is at the
 * bottom of the map, as in Google Maps ([TripBar]). [junctionShown]: the junction close-up is on, and draws lanes that
 * split itself once it comes up.
 */
@Composable
fun ManeuverCard(nav: NavState, modifier: Modifier = Modifier, junctionShown: Boolean = false) {
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val next = nav.next
    Column(
        modifier
            .widthIn(max = 460.dp)
            // As wide as its widest line, so the hairline spans the card
            .width(IntrinsicSize.Max)
            .shadow(8.dp, RoundedCornerShape(24.dp))
            .glass(RoundedCornerShape(24.dp)) { it.glass }
            .clip(RoundedCornerShape(24.dp))
            .animateContentSize(),
    ) {
        val toNext = if (nav.rerouting) null else nav.toNextM
        // Close to it: the arrow breathes and its tile lights up, so a glance says "now"
        val now = toNext != null && toNext < NOW_M && next != null && next.kind != ManeuverKind.ARRIVE
        val pulse = rememberInfiniteTransition(label = "now")
        val beat by pulse.animateFloat(1f, 1.08f, infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "beat")
        // The route's deep edge, so a white arrow reads on it by day and by night; close to it the accent, its ink on it
        val tile by animateColorAsState(if (now) colors.accent else colors.map.routeCasing, tween(400), label = "tile")
        val ink by animateColorAsState(if (now) colors.onAccent else SignWhite, tween(400), label = "ink")
        Row(
            Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                // The route's blue, as the line on the map it points along
                Modifier
                    .size(80.dp)
                    .graphicsLayer { if (now) { scaleX = beat; scaleY = beat } }
                    .shadow(if (now) 12.dp else 4.dp, RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.verticalGradient(listOf(lerp(tile, Color.White, 0.12f), tile))),
                contentAlignment = Alignment.Center,
            ) {
                // A new maneuver slides in from below, the one done slides away up
                AnimatedContent(
                    targetState = next?.let { it.kind to it.beginIndex },
                    transitionSpec = {
                        (slideInVertically(tween(380)) { it } + fadeIn(tween(380))) togetherWith
                            (slideOutVertically(tween(300)) { -it } + fadeOut(tween(300)))
                    },
                    label = "arrow",
                ) { key ->
                    val kind = key?.first ?: ManeuverKind.ARRIVE
                    // Clockwise where traffic keeps left: the arrow drawn for the right, mirrored
                    val mirrored = kind == ManeuverKind.ROUNDABOUT && roundaboutsClockwise()
                    val shown = key?.let { (k, at) -> nav.route.maneuvers.firstOrNull { it.kind == k && it.beginIndex == at } }
                    CarIcon(iconOf(shown, nav.route, mirrored), ink, Modifier.size(58.dp).graphicsLayer { scaleX = if (mirrored) -1f else 1f })
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val distance = toNext?.let { distanceText(it, units) }
                CarLabel(distance ?: "…", 36.sp, if (now) colors.accent else colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true)
                AnimatedContent(
                    targetState = next,
                    transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(200)) },
                    label = "label",
                ) { m ->
                    if (m != null) CarLabel(maneuverLabel(m), 20.sp, colors.text2, weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true)
                }
                // Which lanes to be in, as the maneuver nears; the close-up has them once it shows
                val lanes = junctionLanes(next)
                val lanesShown = lanes.isNotEmpty() && toNext != null && toNext <= LANES_M &&
                    !(junctionShown && toNext <= JunctionRules.SHOW_M && JunctionRules.lanesSplit(lanes))
                AnimatedVisibility(lanesShown, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    Box(Modifier.padding(top = 2.dp)) { LaneRow(lanes, compact = true) }
                }
                // Counting down to it over the last stretch: the bar fills as the car gets there
                val fill by animateFloatAsState(
                    if (toNext == null || toNext > COUNTDOWN_M) 0f else (1f - toNext / COUNTDOWN_M).toFloat().coerceIn(0f, 1f),
                    tween(900), label = "fill",
                )
                AnimatedVisibility(toNext != null && toNext <= COUNTDOWN_M, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    Box(Modifier.padding(top = 4.dp).width(200.dp).height(6.dp).clip(RoundedCornerShape(50)).background(colors.line)) {
                        Box(Modifier.fillMaxWidth(fill).height(6.dp).clip(RoundedCornerShape(50)).background(if (now) colors.accent else colors.map.route))
                    }
                }
            }
        }
        // The one right after it, when it comes quickly: "Then ↱"
        val then = next?.let { thenManeuver(nav.route, it) }
        AnimatedVisibility(then != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            val m = then ?: return@AnimatedVisibility
            Row(
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(50)).background(colors.map.route.copy(alpha = 0.14f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CarLabel(stringResource(R.string.nav_card_then), 17.sp, colors.text2, weight = FontWeight.Bold)
                CarIcon(iconOf(m.kind), colors.map.routeCasing, Modifier.size(26.dp))
                m.street?.substringBefore('/')?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    CarLabel(it, 16.sp, colors.text2, weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true)
                }
            }
        }
        // The next stop on the way, with how far it is; the bar at the bottom is for the whole trip
        nav.stop?.let { stop ->
            Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(colors.line))
            Row(
                Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CarIcon(CarIcons.Arrive, colors.text2, Modifier.size(20.dp))
                CarLabel(
                    stringResource(R.string.nav_card_stop, stop.name), 18.sp, colors.text, Modifier.weight(1f, fill = false),
                    weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true,
                )
                CarLabel(distanceText(nav.toStopM, units), 18.sp, colors.text2, weight = FontWeight.Bold, tabularNumbers = true)
            }
        }
    }
}

/**
 * The trip at the bottom of the map, as Google Maps' bottom sheet: the end button, then the time left big in green
 * with the distance and the arrival time. While the other routes found as the trip starts are offered ([others]),
 * each one is a chip with the time it adds or saves and its roads (a tap or the knob takes it, [onChoose]), and
 * "Keep" closes the offer ([onKeep]): beside the time on a wide frame, under it on a narrow one. As wide as what it
 * shows, never the whole bottom.
 */
@Composable
fun TripSheet(
    nav: NavState,
    others: List<NavRoute>,
    onChoose: (NavRoute) -> Unit,
    onKeep: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val locale = LocalFormatLocale.current
    val shape = RoundedCornerShape(28.dp)
    BoxWithConstraints(
        modifier
            .shadow(8.dp, shape)
            .glass(shape) { it.glass }
            .clip(shape)
            .animateContentSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        val wide = maxWidth >= SHEET_ONE_ROW
        val summary: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                EndButton(onEnd)
                Column {
                    CarLabel(durationText(nav.remainingS), 30.sp, CallGreen, weight = FontWeight.ExtraBold, tabularNumbers = true, maxLines = 1)
                    val arrival = LocalTime.now().plusSeconds(nav.remainingS.toLong())
                    // The arrival time as the clocks of the launcher show time: 24 h or 12 h by the formats setting
                    val clock = if (AppLocales.is24Hours(LocalContext.current, locale)) Clock24 else Clock12
                    // While routes are offered, the roads of the one taken too, to compare
                    val line = listOfNotNull(
                        distanceText(nav.remainingM, units), arrival.format(clock), nav.route.description?.takeIf { others.isNotEmpty() }?.let(::isolated),
                    ).joinToString(" · ")
                    CarLabel(line, 18.sp, colors.text2, weight = FontWeight.Bold, tabularNumbers = true, maxLines = 1, shrinkToFit = true)
                }
            }
        }
        val choices: @Composable (Modifier) -> Unit = { m ->
            Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (route in others) RouteChip(route, nav.route, units, Modifier.weight(1f, fill = false)) { onChoose(route) }
                val keep = stringResource(R.string.nav_route_keep)
                Box(
                    Modifier
                        .carClickable(RoundedCornerShape(50), keep, onClick = onKeep)
                        // Grey like the route chips beside it, not the accent's black by day
                        .background(colors.surface2, RoundedCornerShape(50))
                        .height(52.dp)
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CarLabel(keep, 19.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        if (others.isEmpty()) {
            summary()
        } else if (wide) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                summary()
                Box(Modifier.width(1.dp).height(44.dp).background(colors.line))
                choices(Modifier)
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                summary()
                choices(Modifier)
            }
        }
    }
}

/** One of the other routes: "+5 min" (or "−9 min" in green), its roads and length; a tap or the knob takes it. */
@Composable
private fun RouteChip(route: NavRoute, taken: NavRoute, units: Units, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    val extra = ((route.durationS - taken.durationS) / 60).roundToInt()
    val time = when {
        extra > 0 -> stringResource(R.string.nav_route_slower, extra)
        extra < 0 -> stringResource(R.string.nav_route_faster, -extra)
        else -> stringResource(R.string.nav_route_same_short)
    }
    val roads = listOfNotNull(distanceText(route.lengthM, units), route.description?.let(::isolated)).joinToString(" · ")
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .widthIn(max = 260.dp)
            .carClickable(shape, "$time, $roads", onClick = onClick)
            .background(colors.surface2, shape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        CarLabel(time, 20.sp, if (extra < 0) CallGreen else colors.text, weight = FontWeight.ExtraBold, tabularNumbers = true, maxLines = 1)
        CarLabel(roads, 15.sp, colors.text2, maxLines = 1, shrinkToFit = true)
    }
}

/** [text] in its own direction: an Arabic road name beside "14 km" no longer pulls the number apart from its unit. */
private fun isolated(text: String) = "\u2068$text\u2069"

/** Wider than this the sheet keeps the route choices beside the time, on one row. */
private val SHEET_ONE_ROW = 860.dp

/** Where traffic keeps left roundabouts turn clockwise: told by the steering wheel's side (the setting, else the car). */
@Composable
private fun roundaboutsClockwise(): Boolean {
    val settings = LauncherSettings.get(LocalContext.current)
    val side by settings.driverSide.collectAsStateWithLifecycle()
    val carSays by CarState.driverOnRight.collectAsStateWithLifecycle()
    return side.onRight(carSays)
}

/**
 * A trip without a route to follow, where the maneuver card goes: being calculated, or why none came, with a way
 * to ask again and to end it.
 */
@Composable
fun PlanningCard(planning: RoutePlanning, places: List<Destination>, onRetry: () -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val failed = planning != RoutePlanning.CALCULATING
    Column(
        modifier
            .widthIn(max = 460.dp)
            .shadow(8.dp, RoundedCornerShape(24.dp))
            .glass(RoundedCornerShape(24.dp)) { it.glass }
            .clip(RoundedCornerShape(24.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (failed) Box(Modifier.size(12.dp).background(WarningAmber, CircleShape))
            CarLabel(planningText(planning, places).orEmpty(), 20.sp, colors.text, Modifier.weight(1f, fill = false), weight = FontWeight.Bold, maxLines = 3)
        }
        if (planning == RoutePlanning.NO_ROUTE) CarLabel(stringResource(R.string.nav_no_route_hint), 16.sp, colors.text2, maxLines = 2)
        if (failed) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val label = stringResource(R.string.nav_retry)
                Box(
                    Modifier
                        .height(40.dp)
                        .carClickable(RoundedCornerShape(50), label, onClick = onRetry)
                        .clip(RoundedCornerShape(50))
                        .background(colors.surface2)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CarLabel(label, 17.sp, colors.text, weight = FontWeight.Bold, maxLines = 1)
                }
                Box(Modifier.weight(1f))
                EndButton(onEnd)
            }
        }
    }
}

/**
 * The end of the navigation: a first tap or press asks, showing what it does, a second one ends it, so a trip with
 * its stops is not lost to a slip of the finger. The question goes away by itself after a while.
 */
@Composable
private fun EndButton(onEnd: () -> Unit) {
    val colors = LocalCarColors.current
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(asking) {
        if (asking) {
            delay(END_ASK_MS)
            asking = false
        }
    }
    val label = stringResource(R.string.nav_stop)
    Box(
        Modifier
            .height(40.dp)
            .widthIn(min = 40.dp)
            .carClickable(RoundedCornerShape(50), label) { if (asking) onEnd() else asking = true }
            .clip(RoundedCornerShape(50))
            .background(if (asking) colors.fill else colors.surface2)
            .padding(horizontal = if (asking) 16.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (asking) CarLabel(label, 17.sp, colors.onFill, weight = FontWeight.Bold, maxLines = 1)
        else CarIcon(CarIcons.Close, colors.text, Modifier.size(20.dp))
    }
}

private const val END_ASK_MS = 4_000L

/** Closer than this the maneuver is "now": the arrow pulses. */
private const val NOW_M = 80.0
/** The lanes show under the label within this of the maneuver. */
private const val LANES_M = 500.0
/** The countdown bar shows over this last stretch before a maneuver. */
private const val COUNTDOWN_M = 500.0
/** A maneuver this soon after the next one is shown with it ("Then"). */
private const val THEN_M = 300.0

/** The maneuver right after [next] when it comes within [THEN_M] of it, else null. */
internal fun thenManeuver(route: NavRoute, next: Maneuver): Maneuver? {
    val i = route.maneuvers.indexOf(next)
    val after = route.maneuvers.getOrNull(i + 1)?.takeIf { i >= 0 && it.kind != ManeuverKind.ARRIVE } ?: return null
    val c = route.cumulative
    val gap = c.getOrElse(after.beginIndex) { return null } - c.getOrElse(next.beginIndex) { return null }
    return after.takeIf { gap in 0.0..THEN_M }
}

/**
 * What the card says under the distance, read at a glance: the street it leads onto, else a few words for the
 * maneuver, never the server's whole sentence ("Svolta a destra su… Poi…"). A roundabout says its exit first; a
 * fork or a ramp its side before the street ("Keep left · …"), on a bridge whether it stays up or goes down.
 */
@Composable
private fun maneuverLabel(m: Maneuver): String {
    val exit = m.roundaboutExit?.takeIf { m.kind == ManeuverKind.ROUNDABOUT }?.let { stringResource(R.string.nav_card_exit, it) }
    val street = m.street?.substringBefore('/')?.trim()?.takeIf { it.isNotEmpty() }
    if (exit != null) return if (street != null) "$exit · $street" else exit
    val side = BridgeGuide.side(m.kind)
    when (m.bridge) {
        BridgeMove.STAY -> return stringResource(
            when {
                side == null || side == 0 -> R.string.nav_bridge_stay
                side < 0 -> R.string.nav_bridge_stay_left
                else -> R.string.nav_bridge_stay_right
            },
        )
        BridgeMove.DOWN -> return stringResource(if (side != null && side < 0) R.string.nav_bridge_down_left else R.string.nav_bridge_down_right)
        null -> {}
    }
    if (m.kind in Forks) {
        val words = stringResource(kindLabel(m.kind))
        return if (street != null) "$words · $street" else words
    }
    return street ?: stringResource(kindLabel(m.kind))
}

/** The forks, ramps and merges: their words lead, the street follows. */
private val Forks = setOf(
    ManeuverKind.KEEP_LEFT, ManeuverKind.KEEP_RIGHT, ManeuverKind.KEEP_STRAIGHT, ManeuverKind.RAMP_LEFT, ManeuverKind.RAMP_RIGHT, ManeuverKind.MERGE,
)

/** A few words for a maneuver of [kind]. */
private fun kindLabel(kind: ManeuverKind): Int = when (kind) {
        ManeuverKind.STRAIGHT -> R.string.nav_card_straight
        ManeuverKind.SLIGHT_RIGHT -> R.string.nav_card_slight_right
        ManeuverKind.RIGHT -> R.string.nav_card_right
        ManeuverKind.SHARP_RIGHT -> R.string.nav_card_sharp_right
        ManeuverKind.SLIGHT_LEFT -> R.string.nav_card_slight_left
        ManeuverKind.LEFT -> R.string.nav_card_left
        ManeuverKind.SHARP_LEFT -> R.string.nav_card_sharp_left
        ManeuverKind.U_TURN -> R.string.nav_card_u_turn
        ManeuverKind.ROUNDABOUT -> R.string.nav_card_roundabout
        ManeuverKind.ARRIVE -> R.string.nav_destination_label
        ManeuverKind.KEEP_LEFT -> R.string.nav_card_keep_left
        ManeuverKind.KEEP_RIGHT -> R.string.nav_card_keep_right
        ManeuverKind.KEEP_STRAIGHT -> R.string.nav_card_keep_straight
        ManeuverKind.RAMP_LEFT -> R.string.nav_card_ramp_left
        ManeuverKind.RAMP_RIGHT -> R.string.nav_card_ramp_right
        ManeuverKind.MERGE -> R.string.nav_card_merge
}

/**
 * [m]'s arrow on [route]: a roundabout drawn with its real exit (where the road out goes from the road in,
 * [roundaboutTurn]), [mirrored] where traffic keeps left; any other maneuver as [iconOf] its kind.
 */
internal fun iconOf(m: Maneuver?, route: NavRoute?, mirrored: Boolean = false): ImageVector {
    if (m == null) return iconOf(ManeuverKind.ARRIVE)
    val turn = if (m.kind == ManeuverKind.ROUNDABOUT && route != null) roundaboutTurn(route, m) else null
    return turn?.let { CarIcons.roundabout(if (mirrored) -it else it) } ?: iconOf(m.kind)
}

/** How far the road out of [m]'s roundabout turns from the road in, -180..180 (right positive); null unknown. */
internal fun roundaboutTurn(route: NavRoute, m: Maneuver): Int? {
    val exit = m.exitIndex ?: return null
    val inAt = route.cumulative[m.beginIndex]
    val outAt = route.cumulative[exit]
    val before = route.slice(inAt - ROUNDABOUT_LOOK_M, inAt)
    val after = route.slice(outAt, outAt + ROUNDABOUT_LOOK_M)
    if (before.size < 4 || after.size < 4) return null
    val bIn = bearingDeg(before[0], before[1], before[before.size - 2], before[before.size - 1])
    val bOut = bearingDeg(after[0], after[1], after[after.size - 2], after[after.size - 1])
    return (((bOut - bIn) % 360 + 540) % 360 - 180).toInt()
}

private const val ROUNDABOUT_LOOK_M = 25.0

/** A maneuver's arrow: on the card, and drawn for the car's cluster. */
internal fun iconOf(kind: ManeuverKind): ImageVector = when (kind) {
    ManeuverKind.STRAIGHT -> CarIcons.TurnStraight
    ManeuverKind.SLIGHT_RIGHT -> CarIcons.TurnSlightRight
    ManeuverKind.RIGHT -> CarIcons.TurnRight
    ManeuverKind.SHARP_RIGHT -> CarIcons.TurnSharpRight
    ManeuverKind.SLIGHT_LEFT -> CarIcons.TurnSlightLeft
    ManeuverKind.LEFT -> CarIcons.TurnLeft
    ManeuverKind.SHARP_LEFT -> CarIcons.TurnSharpLeft
    ManeuverKind.U_TURN -> CarIcons.UTurn
    ManeuverKind.ROUNDABOUT -> CarIcons.Roundabout
    ManeuverKind.ARRIVE -> CarIcons.Arrive
    ManeuverKind.KEEP_LEFT -> CarIcons.KeepLeft
    ManeuverKind.KEEP_RIGHT -> CarIcons.KeepRight
    ManeuverKind.KEEP_STRAIGHT -> CarIcons.KeepStraight
    ManeuverKind.RAMP_LEFT -> CarIcons.RampLeft
    ManeuverKind.RAMP_RIGHT -> CarIcons.RampRight
    ManeuverKind.MERGE -> CarIcons.Merge
}

/** "350 m", "1,2 km": rounded as a driver reads it, in the driver's units. */
@Composable
internal fun distanceText(metres: Double, units: Units): String {
    if (units.imperial) {
        val miles = metres / 1609.344
        return if (miles < 0.1) stringResource(R.string.nav_distance_ft, (metres * 3.28084 / 50).roundToInt() * 50)
        else units.distance(metres / 1000, decimals = if (miles < 10) 1 else 0)
    }
    if (metres < 1000) {
        val step = if (metres < 300) 10 else 50
        return stringResource(R.string.nav_distance_m, (metres / step).roundToInt() * step)
    }
    return units.distance(metres / 1000, decimals = if (metres < 10_000) 1 else 0)
}

/** "8 min", "1 h 20". */
@Composable
private fun durationText(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt().coerceAtLeast(1)
    return if (minutes < 60) stringResource(R.string.nav_duration_min, minutes)
    else stringResource(R.string.nav_duration_hours, minutes / 60, minutes % 60)
}

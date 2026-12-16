package com.simoneluconi.betterauto.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import com.simoneluconi.betterauto.ui.theme.SignWhite
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.map.nav.LaneDirection
import com.simoneluconi.betterauto.map.nav.Maneuver
import com.simoneluconi.betterauto.map.nav.ManeuverKind
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.nav.NavState
import com.simoneluconi.betterauto.map.roads.RoadInfo
import com.simoneluconi.betterauto.map.roads.RoadSegment
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** One lane before a junction, as the arrows painted on it: the ways it goes, and whether it is one to be in. */
data class JunctionLane(val arrows: List<ManeuverKind>, val take: Boolean)

/** [m]'s lanes from the route ([Lane]s), as the close-up draws them; empty without. */
fun junctionLanes(m: Maneuver?): List<JunctionLane> = m?.lanes.orEmpty().map { lane ->
    JunctionLane(lane.directions.map(::arrowOf).distinct(), take = lane.valid)
}

private fun arrowOf(d: LaneDirection): ManeuverKind = when (d) {
    LaneDirection.U_TURN -> ManeuverKind.U_TURN
    LaneDirection.SHARP_LEFT -> ManeuverKind.SHARP_LEFT
    LaneDirection.LEFT -> ManeuverKind.LEFT
    LaneDirection.SLIGHT_LEFT -> ManeuverKind.SLIGHT_LEFT
    LaneDirection.SLIGHT_RIGHT -> ManeuverKind.SLIGHT_RIGHT
    LaneDirection.RIGHT -> ManeuverKind.RIGHT
    LaneDirection.SHARP_RIGHT -> ManeuverKind.SHARP_RIGHT
    LaneDirection.STRAIGHT, LaneDirection.NONE -> ManeuverKind.STRAIGHT
}

/**
 * A junction drawn as a sign: lines in metres around the maneuver's point (at 0, 0), turned so the car comes from
 * the bottom going up. [approach] ends at the point, [ahead] is the way to take from it, [branches] the other roads
 * there. Each line is x, y pairs.
 */
class JunctionShape(val approach: DoubleArray, val ahead: DoubleArray, val branches: List<DoubleArray>)

/** The roads met at a junction, from the road tiles: the lines (latitude, longitude pairs), and whether one is a motorway. */
class JunctionRoads(val lines: List<DoubleArray>, val highway: Boolean)

/**
 * Which maneuvers get the close-up and what it draws: pure, so it can be tested without Android.
 */
internal object JunctionRules {
    /** The close-up comes this far before the maneuver. */
    const val SHOW_M = 400.0

    /** How much of the route before and after the point is drawn. */
    private const val BEFORE_M = 110.0
    private const val AFTER_M = 150.0

    /** Past a roundabout's exit, a little of the road it leads onto. */
    private const val AFTER_EXIT_M = 50.0

    /** A road with a point this close to the route around the junction meets it there (shares its node). */
    private const val TOUCH_M = 6.0

    /** The other roads cut to this distance from the point. */
    private const val CLIP_M = 160.0

    /** Classes a car takes (Overture's), the only ones drawn: footways and car park aisles would clutter the sign. */
    private val Drivable = setOf("motorway", "trunk", "primary", "secondary", "tertiary", "residential", "unclassified", "living_street")
    private val Highways = setOf("motorway", "trunk")

    /** The maneuvers that may be an exit or a fork. */
    private val Forks = setOf(
        ManeuverKind.SLIGHT_LEFT, ManeuverKind.SLIGHT_RIGHT, ManeuverKind.KEEP_LEFT, ManeuverKind.KEEP_RIGHT,
        ManeuverKind.KEEP_STRAIGHT, ManeuverKind.RAMP_LEFT, ManeuverKind.RAMP_RIGHT,
    )

    /** A maneuver whose next step only has to be followed: nothing worth a close-up. */
    fun candidate(m: Maneuver?, toNextM: Double, lanes: List<JunctionLane>): Boolean {
        if (m == null || toNextM < 0 || toNextM > SHOW_M) return false
        return when {
            m.kind == ManeuverKind.ARRIVE || m.stop != null -> false
            lanesSplit(lanes) -> true
            m.kind == ManeuverKind.ROUNDABOUT -> (m.roundaboutExit ?: 0) >= 3
            // An exit or a fork: worth it only on a motorway, known once the roads are read
            m.kind in Forks -> true
            else -> false
        }
    }

    /**
     * Whether [m], [toNextM] ahead, gets the close-up: a roundabout taken at its third exit or later, lanes that split
     * (some to be in, some not), or an exit or fork on a motorway ([highway], from the roads around it).
     */
    fun wanted(m: Maneuver?, toNextM: Double, lanes: List<JunctionLane>, highway: Boolean): Boolean {
        if (!candidate(m, toNextM, lanes)) return false
        m ?: return false
        return when {
            lanesSplit(lanes) -> true
            m.kind == ManeuverKind.ROUNDABOUT -> true
            else -> highway
        }
    }

    /** Lanes that split: some lead the way to go, some don't. */
    fun lanesSplit(lanes: List<JunctionLane>): Boolean = lanes.size >= 2 && lanes.any { it.take } && lanes.any { !it.take }

    /** The roads among [roads] that meet the route's line [path] (latitude, longitude pairs) near the junction. */
    fun roadsAt(path: DoubleArray, roads: List<RoadSegment>): JunctionRoads {
        val touching = roads.filter { it.roadClass in Drivable && touches(it.points, path) }
        return JunctionRoads(touching.map { it.points }, touching.any { it.roadClass in Highways })
    }

    private fun touches(points: DoubleArray, path: DoubleArray): Boolean {
        for (i in 0 until points.size / 2) {
            for (j in 0 until path.size / 2 - 1) {
                if (pointToSegmentM(points[2 * i], points[2 * i + 1], path[2 * j], path[2 * j + 1], path[2 * j + 2], path[2 * j + 3]) < TOUCH_M) return true
            }
        }
        return false
    }

    /** The route around [m] (latitude, longitude pairs), for [roadsAt]. */
    fun pathAround(route: NavRoute, m: Maneuver): DoubleArray {
        val at = route.cumulative[m.beginIndex.coerceIn(0, route.size - 1)]
        return route.slice(at - BEFORE_M, at + afterM(route, m, at))
    }

    private fun afterM(route: NavRoute, m: Maneuver, at: Double): Double {
        val exit = m.exitIndex?.takeIf { it in 0 until route.size } ?: return AFTER_M
        return max(AFTER_M, route.cumulative[exit] - at + AFTER_EXIT_M)
    }

    /**
     * The close-up of [m] on [route]: the route's line before and after the point and the other [roads] (latitude,
     * longitude pairs) cut around it, in metres, turned so the approach points up (+y).
     */
    fun shape(route: NavRoute, m: Maneuver, roads: List<DoubleArray>): JunctionShape {
        val index = m.beginIndex.coerceIn(0, route.size - 1)
        val at = route.cumulative[index]
        val lat0 = route.lat(index)
        val lon0 = route.lon(index)
        // The whole way in from where the close-up comes, so the car on it is always where it really is
        val approachLl = route.slice(at - SHOW_M, at)
        val aheadLl = route.slice(at, at + afterM(route, m, at))
        val approach = local(approachLl, lat0, lon0)
        // The way the car comes in: from a point some way back (the last few metres may already bend)
        val heading = if (approach.size >= 4) {
            val back = pointBack(approach, APPROACH_DIR_M)
            atan2(-back.first, -back.second)
        } else 0.0
        val c = cos(heading)
        val s = sin(heading)
        fun turn(xy: DoubleArray): DoubleArray {
            val out = DoubleArray(xy.size)
            for (i in 0 until xy.size / 2) {
                val x = xy[2 * i]
                val y = xy[2 * i + 1]
                out[2 * i] = x * c - y * s
                out[2 * i + 1] = x * s + y * c
            }
            return out
        }
        val branches = roads.flatMap { clip(local(it, lat0, lon0), CLIP_M) }.map(::turn)
        return JunctionShape(turn(approach), turn(local(aheadLl, lat0, lon0)), branches)
    }

    /** The point [m] metres back from the end of [xy] (x, y pairs ending at 0, 0), as x, y. */
    private fun pointBack(xy: DoubleArray, m: Double): Pair<Double, Double> {
        var left = m
        var i = xy.size / 2 - 1
        while (i > 0) {
            val dx = xy[2 * i - 2] - xy[2 * i]
            val dy = xy[2 * i - 1] - xy[2 * i + 1]
            val d = sqrt(dx * dx + dy * dy)
            if (d >= left && d > 0) return (xy[2 * i] + dx * left / d) to (xy[2 * i + 1] + dy * left / d)
            left -= d
            i--
        }
        return xy[0] to xy[1]
    }

    /** Latitude, longitude pairs as metres east and north of [lat0], [lon0] (flat: a junction is small). */
    fun local(ll: DoubleArray, lat0: Double, lon0: Double): DoubleArray {
        val k = cos(Math.toRadians(lat0))
        val out = DoubleArray(ll.size)
        for (i in 0 until ll.size / 2) {
            out[2 * i] = (ll[2 * i + 1] - lon0) * M_PER_DEG * k
            out[2 * i + 1] = (ll[2 * i] - lat0) * M_PER_DEG
        }
        return out
    }

    /** The runs of [xy] within [radius] of 0, 0 (a road leaving the picture and coming back is two runs). */
    fun clip(xy: DoubleArray, radius: Double): List<DoubleArray> {
        val runs = ArrayList<DoubleArray>()
        val run = ArrayList<Double>()
        fun flush() {
            if (run.size >= 4) runs += run.toDoubleArray()
            run.clear()
        }
        for (i in 0 until xy.size / 2) {
            val x = xy[2 * i]
            val y = xy[2 * i + 1]
            if (x * x + y * y <= radius * radius) {
                run += x
                run += y
            } else {
                flush()
            }
        }
        flush()
        return runs
    }

    /** The bounds of [shape]'s route lines with the branches inside them: what the sign must show. */
    /** The point [backM] metres before the junction along [approach] (x, y pairs ending at the junction, 0, 0). */
    fun pointBefore(approach: DoubleArray, backM: Double): Pair<Double, Double> {
        val n = approach.size / 2
        if (n == 0) return 0.0 to 0.0
        var left = backM
        for (i in n - 1 downTo 1) {
            val x1 = approach[2 * i]
            val y1 = approach[2 * i + 1]
            val x0 = approach[2 * i - 2]
            val y0 = approach[2 * i - 1]
            val len = kotlin.math.hypot(x1 - x0, y1 - y0)
            if (left <= len && len > 0) return (x1 + (x0 - x1) * left / len) to (y1 + (y0 - y1) * left / len)
            left -= len
        }
        return approach[0] to approach[1]
    }

    fun extent(shape: JunctionShape): Double {
        var r = MIN_EXTENT_M
        // The way out, and the way in only near the junction: the long way in scrolls by under the car
        for (line in listOf(shape.approach, shape.ahead)) for (i in 0 until line.size / 2) {
            val x = line[2 * i]
            val y = line[2 * i + 1]
            if (line === shape.approach && x * x + y * y > FRAME_BEFORE_M * FRAME_BEFORE_M) continue
            r = max(r, max(kotlin.math.abs(x), kotlin.math.abs(y)))
        }
        return min(r, CLIP_M)
    }

    private fun pointToSegmentM(lat: Double, lon: Double, aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val k = cos(Math.toRadians(lat))
        val px = (lon - aLon) * k
        val py = lat - aLat
        val bx = (bLon - aLon) * k
        val by = bLat - aLat
        val len = bx * bx + by * by
        val t = if (len <= 0) 0.0 else ((px * bx + py * by) / len).coerceIn(0.0, 1.0)
        val dx = px - bx * t
        val dy = py - by * t
        return sqrt(dx * dx + dy * dy) * M_PER_DEG
    }

    private const val M_PER_DEG = 111_320.0
    private const val APPROACH_DIR_M = 30.0
    private const val MIN_EXTENT_M = 40.0
    /** How much of the way in the sign frames still (metres): what is farther scrolls by as the car drives it. */
    private const val FRAME_BEFORE_M = 60.0
}

/**
 * The junction close-up: a big card with the junction drawn as a sign (the way in from the bottom, the branch to
 * take in the accent colour, the other roads in the map's), the lanes' arrows under it when the route has them,
 * and the distance counting down. Shown within [JunctionRules.SHOW_M] of a complex maneuver; gone after it, sliding in
 * and out ([fromEnd]: from the right, where the map puts it on a wide frame). [lanes]: the next maneuver's lanes, empty
 * without them.
 */
@Composable
fun JunctionView(nav: NavState, lanes: List<JunctionLane>, modifier: Modifier = Modifier, signHeight: Dp = 210.dp, fromEnd: Boolean = false) {
    val next = nav.next
    val candidate = next != null && !nav.rerouting && JunctionRules.candidate(next, nav.toNextM, lanes)
    val route = nav.route
    val context = LocalContext.current
    // The roads at the junction, read once per maneuver: the tile is usually in memory already, the car being near
    var roads by remember(route, next?.beginIndex) { mutableStateOf<JunctionRoads?>(null) }
    LaunchedEffect(route, next?.beginIndex, candidate) {
        if (!candidate || next == null || roads != null) return@LaunchedEffect
        val path = JunctionRules.pathAround(route, next)
        roads = withContext(Dispatchers.Default) {
            RoadInfo.init(context)
            val near = runCatching { RoadInfo.roadsNear(route.lat(next.beginIndex), route.lon(next.beginIndex)) }.getOrNull()
            near?.let { JunctionRules.roadsAt(path, it) } ?: JunctionRoads(emptyList(), highway = false)
        }
    }
    val found = roads
    // An exit or fork waits for the roads to say whether it is on a motorway
    val shown = if (candidate && next != null && JunctionRules.wanted(next, nav.toNextM, lanes, found?.highway == true)) {
        JunctionShown(remember(route, next.beginIndex, found) { JunctionRules.shape(route, next, found?.lines.orEmpty()) }, next, nav.toNextM, lanes)
    } else null
    // The card last shown, drawn while it slides away after the turn
    val last = remember { arrayOfNulls<JunctionShown>(1) }
    SideEffect { if (shown != null) last[0] = shown }
    AnimatedVisibility(
        visible = shown != null,
        modifier = modifier,
        enter = fadeIn() + slideInHorizontally { if (fromEnd) it / 3 else -it / 3 },
        exit = fadeOut() + slideOutHorizontally { if (fromEnd) it / 3 else -it / 3 },
    ) {
        (shown ?: last[0])?.let { JunctionCard(it.shape, it.next, it.toNextM, it.lanes, signHeight, Modifier) }
    }
}

/** What the junction card draws, kept so it can leave with an animation. */
private class JunctionShown(val shape: JunctionShape, val next: Maneuver, val toNextM: Double, val lanes: List<JunctionLane>)

@Composable
private fun JunctionCard(shape: JunctionShape, next: Maneuver, toNextM: Double, lanes: List<JunctionLane>, signHeight: Dp, modifier: Modifier) {
    val colors = LocalCarColors.current
    val cardShape = RoundedCornerShape(26.dp)
    // Close: the countdown in the accent
    val now = toNextM < NOW_M
    val loop = rememberInfiniteTransition(label = "junction")
    // The dashes on the way to take flow toward it, always: the eye finds the moving line first
    val flow by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "flow")
    // The car glides along the way in as the distance counts down, not in jumps: toward where it will be when the next
    // position comes ([GLIDE_MS] at its speed), at an even pace, so it moves as fast as the car and is on the spot at
    // each position (aimed at where it was, with an easing, it was always a little behind)
    val speed = MapLocation.fix.collectAsStateWithLifecycle().value?.speedMs ?: 0f
    val ahead = (toNextM - speed * GLIDE_MS / 1000.0).coerceAtLeast(0.0)
    val glide = tween<Float>(GLIDE_MS, easing = LinearEasing)
    val toShownM by animateFloatAsState(ahead.toFloat(), glide, label = "toShown")
    val left by animateFloatAsState((ahead / JunctionRules.SHOW_M).coerceIn(0.0, 1.0).toFloat(), glide, label = "left")
    Column(
        modifier
            .widthIn(max = 420.dp)
            .shadow(12.dp, cardShape)
            .glass(cardShape) { it.glass }
            .clip(cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The sign: on the map's own ground, so the roads read as roads
        val signShape = RoundedCornerShape(20.dp)
        Box(
            Modifier
                .fillMaxWidth()
                .height(signHeight)
                .clip(signShape)
                .background(Brush.verticalGradient(listOf(colors.map.land, colors.map.land.copy(alpha = 0.75f))), signShape)
                .border(1.dp, colors.line, signShape),
        ) {
            val road = colors.map.roadMajor
            val casing = colors.map.roadMajorCasing
            val route = colors.map.route
            val car = colors.accent
            Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
                val extent = JunctionRules.extent(shape)
                // The junction a little above the middle: more of the way out than of the way in
                val origin = Offset(size.width / 2f, size.height * 0.55f)
                val margin = 30.dp.toPx()
                // The car where it really is on the way in ([toShownM] before the junction), and the junction with the
                // way to take always in view with it: far back the sign is zoomed out to hold both, and closes in on
                // the junction as the car nears (followed instead, the way to take was out of the picture)
                val carAt = JunctionRules.pointBefore(shape.approach, toShownM.toDouble())
                val fit = min(size.width, size.height) / 2f * 0.9f / extent.toFloat()
                val scale = min(
                    fit,
                    min(
                        if (carAt.second < 0) (size.height - margin - origin.y) / (-carAt.second).toFloat() else fit,
                        if (kotlin.math.abs(carAt.first) > 0) (size.width / 2f - margin) / kotlin.math.abs(carAt.first).toFloat() else fit,
                    ),
                )
                fun path(xy: DoubleArray): Path = junctionPath(xy, origin, scale)
                val width = 20.dp.toPx()
                for (b in shape.branches) line(path(b), casing, width + 4.dp.toPx())
                for (b in shape.branches) line(path(b), road, width)
                val approach = path(shape.approach)
                val ahead = path(shape.ahead)
                // The way to take: a soft glow, its casing, the route's blue, and white dashes flowing along it
                for (p in listOf(approach, ahead)) line(p, route.copy(alpha = 0.25f), width + 16.dp.toPx())
                for (p in listOf(approach, ahead)) line(p, casing, width + 4.dp.toPx())
                for (p in listOf(approach, ahead)) line(p, route, width)
                val dash = 14.dp.toPx()
                val dashes = PathEffect.dashPathEffect(floatArrayOf(dash, dash), -flow * 2 * dash)
                for (p in listOf(approach, ahead)) {
                    drawPath(p, Color.White.copy(alpha = 0.85f), style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, pathEffect = dashes))
                }
                // The way out's end: an arrowhead, so the direction reads without the card's arrow
                val measure = PathMeasure()
                measure.setPath(ahead, false)
                if (measure.length > 0f) {
                    val tip = measure.getPosition(measure.length)
                    val t = measure.getTangent(measure.length)
                    val h = 16.dp.toPx()
                    val nx = -t.y
                    val ny = t.x
                    drawPath(
                        Path().apply {
                            moveTo(tip.x + t.x * h, tip.y + t.y * h)
                            lineTo(tip.x + nx * h, tip.y + ny * h)
                            lineTo(tip.x - nx * h, tip.y - ny * h)
                            close()
                        },
                        route,
                    )
                }
                // The car on the way in, where it is: it reaches the junction as the distance reaches 0
                measure.setPath(approach, false)
                val (base, dir) = if (measure.length > 0f) {
                    val d = (measure.length - toShownM * scale).coerceIn(0f, measure.length)
                    measure.getPosition(d) to measure.getTangent(d)
                } else {
                    Offset(size.width / 2f, size.height - 14.dp.toPx()) to Offset(0f, -1f)
                }
                val r = 12.dp.toPx()
                val sx = -dir.y
                val sy = dir.x
                drawCircle(Color.White, r * 1.35f, base)
                drawPath(
                    Path().apply {
                        moveTo(base.x + dir.x * r * 1.2f, base.y + dir.y * r * 1.2f)
                        lineTo(base.x - dir.x * r * 0.8f + sx * r * 0.9f, base.y - dir.y * r * 0.8f + sy * r * 0.9f)
                        lineTo(base.x - dir.x * r * 0.35f, base.y - dir.y * r * 0.35f)
                        lineTo(base.x - dir.x * r * 0.8f - sx * r * 0.9f, base.y - dir.y * r * 0.8f - sy * r * 0.9f)
                        close()
                    },
                    car,
                )
            }
        }
        if (lanes.isNotEmpty()) LaneRow(lanes)
        // The countdown: a bar that empties as on the boards before a motorway exit
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(colors.surface2)) {
            Box(Modifier.fillMaxWidth(left).fillMaxHeight().clip(RoundedCornerShape(50)).background(if (now) colors.accent else colors.map.route))
        }
    }
}

/** About the time between two positions: the close-up's car glides this long toward where the next one will put it. */
private const val GLIDE_MS = 1_000
/** Closer than this the turn is "now". */
private const val NOW_M = 80.0
/** [xy] (metres, y up, the junction at 0, 0) as a path on the sign, the junction at [origin], [scale] pixels a metre. */
private fun junctionPath(xy: DoubleArray, origin: Offset, scale: Float): Path = Path().apply {
    for (i in 0 until xy.size / 2) {
        val p = Offset(origin.x + xy[2 * i].toFloat() * scale, origin.y - xy[2 * i + 1].toFloat() * scale)
        if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
    }
}

/**
 * The lanes as on the overhead sign: every lane's arrows, the ones to be in bright on the accent. [compact]: the small
 * row under the maneuver card's label, from its start.
 */
@Composable
internal fun LaneRow(lanes: List<JunctionLane>, compact: Boolean = false) {
    val colors = LocalCarColors.current
    // Left to right as on the road, in an Arabic layout too
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Row(
        if (compact) Modifier else Modifier.fillMaxWidth(),
        horizontalArrangement = if (compact) Arrangement.spacedBy(4.dp) else Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Too many lanes for the card: the arrows get smaller, not cut
        val each = when {
            compact -> if (lanes.size > 6) 18.dp else 22.dp
            lanes.size > 6 -> 34.dp
            else -> 44.dp
        }
        for (lane in lanes) {
            Box(
                Modifier
                    .size(each + 8.dp, each + 8.dp)
                    .clip(RoundedCornerShape(if (compact) 8.dp else 12.dp))
                    .background(if (lane.take) colors.accent else colors.surface2),
                contentAlignment = Alignment.Center,
            ) {
                val tint = if (lane.take) colors.onAccent else colors.text2
                // Several ways on one lane: drawn over each other, as painted on the road
                for (arrow in lane.arrows.ifEmpty { listOf(ManeuverKind.STRAIGHT) }) CarIcon(iconOf(arrow), tint, Modifier.size(each))
            }
        }
    } }
}

private fun DrawScope.line(path: Path, color: Color, width: Float) =
    drawPath(path, color, style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round))

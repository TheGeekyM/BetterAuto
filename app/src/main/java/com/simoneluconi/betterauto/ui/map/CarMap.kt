package com.simoneluconi.betterauto.ui.map

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.settings.CarIcon
import com.simoneluconi.betterauto.settings.carIconLabel
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.launcher.contentFocus
import com.simoneluconi.betterauto.ui.theme.glass
import kotlin.math.hypot
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.nav.Destination
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.ComposePathEffect
import android.graphics.CornerPathEffect
import android.graphics.DashPathEffect
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorMatrix
import android.graphics.BitmapFactory
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.map.MapFix
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.map.cameras.CameraStore
import com.simoneluconi.betterauto.map.MapStyle
import com.simoneluconi.betterauto.map.bearingDeg
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.Maneuver
import com.simoneluconi.betterauto.map.nav.ManeuverKind
import com.simoneluconi.betterauto.map.nav.NavRoute
import com.simoneluconi.betterauto.map.nav.Navigation
import com.simoneluconi.betterauto.ui.vehicle.StopRed
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.ui.phone.CallGreen
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.theme.SignInk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import org.maplibre.android.maps.ImageContent
import org.maplibre.android.maps.ImageStretches
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import com.simoneluconi.betterauto.map.roads.RoadInfo
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import com.simoneluconi.betterauto.settings.MapOrientation
import com.simoneluconi.betterauto.ui.theme.LocalAmbient
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.settled
import com.simoneluconi.betterauto.ui.theme.SignWhite
import com.simoneluconi.betterauto.ui.theme.MapColors
import com.simoneluconi.betterauto.ui.theme.CarColors
import kotlinx.coroutines.flow.scan
import org.maplibre.android.style.layers.CircleLayer
import org.json.JSONObject
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.layers.FillLayer
import kotlin.math.pow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.OnLocationCameraTransitionListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import kotlin.math.roundToInt

/**
 * What a screen asks of its [CarMap]: zoom, and back to the car. [following] turns false when the driver
 * moves the map by touch; the map comes back to the car by itself after a while, at [defaultZoom]. [tilt]: how far
 * the map leans back while a route is followed (heading up, the "tilted view" setting on); flat otherwise, and far
 * out (an overview), where a tilt would only waste the top of the screen on the horizon.
 */
/**
 * The pin on the map, until it is driven to or put away: dropped by a long press (as in Google Maps), or a place
 * shared on the phone while the car shows BetterAuto ([place]: its name known, else looked up).
 */
/** The choice of the car's look on the map, opened by a long press on the car. */
object CarIconChooser {
    var open by mutableStateOf(false)
}

object DroppedPin {
    data class Pin(val at: LatLng, val place: Destination? = null)

    var value by mutableStateOf<Pin?>(null)
}

@Stable
class CarMapState(private var defaultZoom: Double, private val tilt: Double) {
    var following by mutableStateOf(true)
        private set

    /** The camera leans back (a route followed heading up): a 3D car is shown from behind, standing. */
    var tilted by mutableStateOf(false)
        private set

    /** When the driver last moved the map by hand ([SystemClock.uptimeMillis]). */
    var touchedAt by mutableLongStateOf(0L)
        internal set

    /** The zoom the map is at, or going to. */
    var zoom = defaultZoom
        internal set

    internal var map: MapLibreMap? = null
    internal var orientation = MapOrientation.HEADING
    internal var heightPx = 0
    internal var widthPx = 0

    /** Px of the map hidden under what floats over it (left, top, right, bottom): the car is framed in the rest. */
    private var inset = DoubleArray(4)

    fun setInset(left: Double, top: Double, right: Double, bottom: Double) {
        val next = doubleArrayOf(left, top, right, bottom).map { it.coerceAtLeast(0.0) }.toDoubleArray()
        if (next contentEquals inset) return
        inset = next
        map?.let { camera(it, animate = true) }
    }

    /** A route is being followed: the camera tilts ([tiltWhileNavigating]) and looks ahead. */
    private var navigating = false
    private var tiltWhileNavigating = true

    /** North up while navigating: the 45° sector the car heads in, which way the camera looks ahead. */
    private var aheadSector: Int? = null

    /** A route started or ended, or the tilt setting changed: the camera leans back or goes flat. */
    internal fun setNavigating(on: Boolean, tiltSetting: Boolean) {
        if (on == navigating && tiltSetting == tiltWhileNavigating) return
        val changed = on != navigating
        navigating = on
        // A trip: a step farther out for all of it, to see more of the way (never in closer as it starts)
        if (changed && !zoomChosen && following) zoom = speedZoom()
        tiltWhileNavigating = tiltSetting
        map?.let { camera(it, animate = true) }
    }

    /** North up while navigating, the camera keeps the room ahead of the car: moved when it turns another way. */
    internal fun onBearing(bearing: Float?) {
        val sector = bearingSector(bearing)
        if (sector == aheadSector) return
        aheadSector = sector
        if (navigating && orientation == MapOrientation.NORTH) map?.let { camera(it, animate = true) }
    }

    /** The camera's pitch: [tilt] heading up along a route (the setting on), close enough to see the road; else flat. */
    private fun pitch(): Double =
        if (orientation == MapOrientation.HEADING && navigating && tiltWhileNavigating && zoom >= OVERVIEW_ZOOM) tilt else 0.0

    /** How far out the speed takes the map: 0 in town, 1 on faster roads, 2 on motorways. */
    private var speedBand = 0

    /** The driver chose a zoom with the knob or the buttons: the speed leaves it alone until the map comes back. */
    private var zoomChosen = false

    /** [steps] whole zoom levels in (positive) or out, from where the last step was going. */
    fun zoomBy(steps: Double) {
        val map = map ?: return
        zoomChosen = true
        zoom = (zoom + steps).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val component = map.locationComponent
        when {
            // Ignored by MapLibre meanwhile: applied as the transition ends
            transitioning() -> Unit
            following && component.isLocationComponentActivated && component.cameraMode in Tracking -> {
                component.zoomWhileTracking(zoom, ZOOM_MS)
                // Out to an overview it goes flat, back in it leans again
                component.tiltWhileTracking(pitch(), ZOOM_MS)
            }
            else -> map.animateCamera(CameraUpdateFactory.zoomTo(zoom), ZOOM_MS.toInt())
        }
    }

    /** Back to the car, at the default zoom (as far out as the speed asks). */
    fun recenter() {
        following = true
        zoomChosen = false
        zoom = speedZoom()
        map?.let { camera(it, animate = true) }
    }

    /**
     * The N tapped, north up or heading up: following, the camera turns at once; a map moved by hand turns to north
     * where it is, or comes back to the car for heading up (the car's way up has no meaning away from it).
     */
    fun orientationChanged() {
        val map = map ?: return
        when {
            following -> camera(map, animate = true)
            orientation == MapOrientation.NORTH -> map.animateCamera(CameraUpdateFactory.bearingTo(0.0), CAMERA_MS.toInt())
            else -> recenter()
        }
    }

    /** The driver picked another default zoom: the map goes there at once. */
    fun setDefaultZoom(level: Double) {
        if (level == defaultZoom) return
        defaultZoom = level
        zoomChosen = false
        zoom = speedZoom()
        map?.let { camera(it, animate = true) }
    }

    /**
     * The car's speed ([enabled]: the "zoom with speed" setting): past a band's threshold the map slowly
     * goes one step farther out, or back in. A band is left a little below where it starts, so a speed
     * hovering around a threshold doesn't pump the zoom.
     */
    internal fun onSpeed(speedMs: Float?, enabled: Boolean) {
        val band = if (!enabled) 0 else speedMs?.let { speedBand(it * 3.6, speedBand) } ?: speedBand
        if (band == speedBand) return
        speedBand = band
        if (zoomChosen || !following) return
        zoom = speedZoom()
        val component = map?.locationComponent ?: return
        if (!transitioning() && component.isLocationComponentActivated && component.cameraMode in Tracking) component.zoomWhileTracking(zoom, SPEED_ZOOM_MS)
    }

    private fun speedZoom() = (defaultZoom - speedBand + if (navigating) TRIP_ZOOM_IN else 0.0).coerceIn(MIN_ZOOM, MAX_ZOOM)

    internal fun dismissed() {
        following = false
    }

    /** The names of the style loaded are in Arabic ([MapStyle.arabic] when it was built). */
    internal var arabicLabels = false

    /** The camera went to the car once: until then it waits far out for the first position. */
    internal var placed = false

    /**
     * When a camera mode change started ([SystemClock.uptimeMillis]), 0 with none: MapLibre ignores zoom, tilt and
     * padding until it ends, so they wait for its end ([settle]).
     */
    private var transitionSince = 0L

    /** A mode change that never reported its end: MapLibre still thinks it is moving and leaves the camera where it is. */
    private var transitionLost = false

    private fun transitioning(): Boolean {
        // Never stuck: a transition that never reported its end is over anyway, and the camera goes to the car again
        if (transitionSince != 0L && SystemClock.uptimeMillis() - transitionSince > TRANSITION_MAX_MS) {
            transitionSince = 0L
            transitionLost = true
        }
        return transitionSince != 0L
    }

    private val transitionEnd = object : OnLocationCameraTransitionListener {
        override fun onLocationCameraTransitionFinished(cameraMode: Int) = settle()
        override fun onLocationCameraTransitionCanceled(cameraMode: Int) = settle()
    }

    /** The mode change is over: what was asked meanwhile (a knob zoom, the size, the speed, the orientation) now. */
    private fun settle() {
        transitionSince = 0L
        transitionLost = false
        map?.let { camera(it, animate = true) }
    }

    /** Follows the car: turning with it and looking ahead, or north up with the car in the middle. */
    internal fun camera(map: MapLibreMap, animate: Boolean) {
        val component = map.locationComponent
        if (!component.isLocationComponentActivated || !following || MapLocation.fix.value == null) return
        placed = true
        if (transitioning()) return
        val heading = orientation == MapOrientation.HEADING
        val duration = if (animate) CAMERA_MS else 0L
        val pitch = pitch()
        tilted = pitch > 0
        val mode = if (heading) CameraMode.TRACKING_GPS else CameraMode.TRACKING_GPS_NORTH
        // Looking ahead: the car sits back on the screen, the road in front gets the room (heading up always; north up
        // while a route is followed, away from where the car goes)
        val bearing = aheadSector?.takeIf { navigating }?.let { it * 45f }
        val ahead = lookAheadPadding(
            (widthPx - inset[0] - inset[2]).toInt().coerceAtLeast(1), (heightPx - inset[1] - inset[3]).toInt().coerceAtLeast(1),
            if (heading) AHEAD_SHARE else NORTH_AHEAD_SHARE, heading, bearing,
        )
        component.paddingWhileTracking(DoubleArray(4) { ahead[it] + inset[it] }, duration)
        if (component.cameraMode == mode) {
            // Already following this way: a new mode would start a transition that swallows the zoom and tilt
            component.zoomWhileTracking(zoom, duration)
            component.tiltWhileTracking(pitch, duration)
            return
        }
        transitionSince = SystemClock.uptimeMillis()
        transitionLost = false
        // Never in no time: MapLibre reports the end only of an animated move, and until then the camera ignores the
        // car (a new map, as a trip opens the Map section, stood still until the car drove 50 m off)
        component.setCameraMode(mode, maxOf(duration, MODE_MIN_MS), zoom, null, pitch, transitionEnd)
    }

    /** Positions in a row the camera was not with the car. */
    private var lostFixes = 0

    /**
     * Following, but the camera is not with the car: tracking lost on the way, or a camera that says it tracks while
     * it stays put (a big jump of the position, e.g. a car GPS back from a garage 3 km off, leaves MapLibre in a
     * transition that never ends: the map stood still until the car drove off the screen). Following, the camera's
     * centre is the car, a glide behind at most: farther than the car goes in a few seconds, twice in a row, the
     * camera goes there at once; and at once after a mode change that never reported its end, without waiting for
     * the car to drive away, or after a [jumped] position (the GPS back after a stall, a kilometre on).
     */
    internal fun keepTracking(map: MapLibreMap, fix: MapFix, jumped: Boolean = false) {
        val component = map.locationComponent
        if (!following || !component.isLocationComponentActivated) return
        val target = map.cameraPosition.target
        val away = target?.let { distanceM(it.latitude, it.longitude, fix.latitude, fix.longitude) } ?: 0.0
        val allowed = maxOf(LOST_MIN_M, (fix.speedMs ?: 0f).toDouble() * LOST_SECONDS)
        // Asked first, every time: it is what notices a lost transition
        val moving = transitioning()
        lostFixes = if (away > allowed && !moving) lostFixes + 1 else 0
        val leapt = jumped && away > allowed
        if (lostFixes >= LOST_FIXES || transitionLost || leapt) {
            EventLog.log(
                when {
                    transitionLost -> "Map: the camera's move to the car never ended, back to it"
                    leapt -> "Map: the car jumped ${away.roundToInt()} m, the camera goes there at once"
                    else -> "Map: the camera was ${away.roundToInt()} m from the car, back to it"
                },
            )
            lostFixes = 0
            transitionLost = false
            transitionSince = 0L
            // A move of our own also ends MapLibre's unfinished one: its camera follows the car again
            component.cameraMode = CameraMode.NONE
            map.moveCamera(CameraUpdateFactory.newLatLng(LatLng(fix.latitude, fix.longitude)))
            camera(map, animate = false)
            return
        }
        if (component.cameraMode !in Tracking && !moving) camera(map, animate = true)
    }

    companion object {
        const val MIN_ZOOM = 4.0
        const val MAX_ZOOM = 20.0
        private const val ZOOM_MS = 250L
        private const val CAMERA_MS = 750L
        private const val TRANSITION_MAX_MS = CAMERA_MS + 1_500L
        /** The shortest mode change: still an animation, over in the next frame. */
        private const val MODE_MIN_MS = 1L

        /** The camera this far from the car while following, or as far as the car goes in [LOST_SECONDS], is lost. */
        private const val LOST_MIN_M = 50.0
        private const val LOST_SECONDS = 3.0
        private const val LOST_FIXES = 2
        private const val AHEAD_SHARE = 0.35
        /** North up the car moves only a little off the middle: it may head any way, the map must not swing far. */
        private const val NORTH_AHEAD_SHARE = 0.25
        /** Farther out than this the map is an overview: flat. */
        private const val OVERVIEW_ZOOM = 13.0
        /** How much closer the map is along a trip (zoom levels): the road ahead bigger, as the driver asked. */
        private const val TRIP_ZOOM_IN = 0.4
        /** A zoom change for speed is slow, the eye barely notices it. */
        private const val SPEED_ZOOM_MS = 2_500L

        /** The speed band for [kmh], coming from [current]: up at 65 and 105 km/h, back down at 55 and 95. */
        internal fun speedBand(kmh: Double, current: Int): Int = when {
            kmh >= 105 -> 2
            kmh >= 95 && current == 2 -> 2
            kmh >= 65 -> 1
            kmh >= 55 && current >= 1 -> 1
            else -> 0
        }
        /** A position this far from the last one drawn is a jump, not a drive: shown at once, not glided to. */
        private const val JUMP_M = 250.0

        /** From [from] to [to] the car jumped (a stall of the GPS, a stale position replaced), it did not drive. */
        internal fun jumped(from: MapFix, to: MapFix): Boolean = distanceM(from.latitude, from.longitude, to.latitude, to.longitude) > JUMP_M

        private val Tracking = setOf(CameraMode.TRACKING, CameraMode.TRACKING_COMPASS, CameraMode.TRACKING_GPS, CameraMode.TRACKING_GPS_NORTH)
    }
}

/**
 * The map in our style (`res/raw/map_style.json`, OpenFreeMap tiles), with the car drawn on it, following
 * [MapLocation]. Day and night fade with the rest of the UI. [interactive]: touch can move and zoom it
 * (the Map section); otherwise it only follows the car (the home widget). Drawn in a TextureView, so it
 * clips, fades and scales like any other part of the launcher.
 */
@Composable
fun CarMap(
    state: CarMapState,
    orientation: MapOrientation,
    interactive: Boolean,
    modifier: Modifier = Modifier,
    corner: Dp = 32.dp,
    /** The car's arrow, about 6-7% of a full map's height as in a factory navigation: a small map takes a smaller one. */
    arrow: Dp = 70.dp,
    /** Farther out as the car goes faster (a setting). */
    autoZoom: Boolean = false,
) {
    val context = LocalContext.current
    val cornerPx = with(LocalDensity.current) { corner.toPx() }
    val palette = LocalCarColors.current
    val colors by rememberUpdatedState(palette.map)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val settings = remember(context) { LauncherSettings.get(context) }
    val buildings3d by settings.map3dBuildings.collectAsStateWithLifecycle()
    val navTilt by settings.mapNavTilt.collectAsStateWithLifecycle()
    val voiceLanguage by settings.voiceLanguage.collectAsStateWithLifecycle()
    val puckLook by remember { puckLooks() }.collectAsStateWithLifecycle(PuckLook.MOVING)
    // The arrow in the day's or the night's baby blue: drawn again as the theme flips (with the text), not every frame
    // of the fade
    val night = palette.text.luminance() > 0.5f
    val mapView = remember(context) {
        MapLibre.getInstance(context.applicationContext)
        MapView(
            context,
            MapLibreMapOptions.createFromAttributes(context)
                .textureMode(true)
                .attributionEnabled(false)
                .logoEnabled(false)
                .compassEnabled(false)
                .foregroundLoadColor(palette.map.land.toArgb()),
        ).apply {
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            // The map draws in a TextureView, which Compose's rounded clip does not reach: the view rounds itself,
            // like the cards around it
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, cornerPx)
            }
            clipToOutline = true
            // Before it is attached: the drawing surface is set up here
            onCreate(null)
        }
    }
    var style by remember { mutableStateOf<Style?>(null) }
    // Known before the first camera move, so the map opens the right way round
    SideEffect { state.orientation = orientation }

    MapViewLifecycle(mapView, lifecycle)

    DisposableEffect(mapView) {
        mapView.getMapAsync { map ->
            // MapLibre makes its view focusable as it sets up (the d-pad pans it): the knob stopped on it, an empty
            // stop between the map and its buttons
            mapView.isFocusable = false
            mapView.isFocusableInTouchMode = false
            // No more than the car's video takes: frames beyond it would only cost battery
            mapView.setMaximumFps(MAX_FPS)
            if (interactive) {
                // Two fingers down: the hand takes the map at once, so a twist or tilt turns it even while a route is
                // followed (MapLibre's tracking otherwise keeps a two-finger gesture on the car and swallows it)
                @Suppress("ClickableViewAccessibility")
                mapView.setOnTouchListener { _, e ->
                    if (e.pointerCount >= 2 && state.following) {
                        map.locationComponent.takeIf { it.isLocationComponentActivated }?.cameraMode = CameraMode.NONE
                        state.dismissed()
                        state.touchedAt = SystemClock.uptimeMillis()
                    }
                    false
                }
            }
            setUp(context, map, state, interactive, colors) { style = it }
        }
        onDispose {
            state.map = null
            style = null
        }
    }

    // The road only while the map is on screen: the network rests otherwise. The position runs for the whole car
    // session anyway (LauncherRoot); this keeps it for a map shown without one (the preview on the phone)
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val releaseLocation = MapLocation.request(context)
            val releaseRoad = RoadInfo.request(context)
            try {
                awaitCancellation()
            } finally {
                releaseRoad()
                releaseLocation()
            }
        }
    }

    LaunchedEffect(autoZoom) {
        state.onSpeed(MapLocation.fix.value?.speedMs, autoZoom)
        MapLocation.fix.filterNotNull().collect { state.onSpeed(it.speedMs, autoZoom) }
    }

    // The car's heading and the map's: which side of the driver's own 3D car the camera sees
    var carBearing by remember { mutableFloatStateOf(0f) }
    var mapBearing by remember { mutableFloatStateOf(0f) }
    DisposableEffect(style) {
        val map = state.map
        val turned = MapLibreMap.OnCameraMoveListener { map?.let { mapBearing = it.cameraPosition.bearing.toFloat() } }
        map?.addOnCameraMoveListener(turned)
        onDispose { map?.removeOnCameraMoveListener(turned) }
    }

    LaunchedEffect(style) {
        val map = state.map ?: return@LaunchedEffect
        if (style == null) return@LaunchedEffect
        var fedAt = 0L
        var lastShown: MapFix? = null
        MapLocation.fix.filterNotNull().collect { fix ->
            // A car sends some fixes a tenth of a second after the one before: MapLibre glides to the next one in the
            // time between the last two, so the car lurched ahead and then stood still for a second. Evenly, at most
            // about one a second
            if (fedAt != 0L && fix.at - fedAt in 0 until MIN_FEED_MS) return@collect
            fedAt = fix.at
            // On the route, or else on the road, when the GPS is just a few metres beside it
            val shown = Navigation.snapToRoute(fix) ?: RoadInfo.snap(fix) ?: fix
            state.onBearing(shown.bearing)
            shown.bearing?.let { carBearing = it }
            val jumped = lastShown?.let { CarMapState.jumped(it, shown) } ?: false
            lastShown = shown
            val location = shown.toLocation()
            map.locationComponent.forceLocationUpdate(location)
            // A jump: MapLibre glides to a new position for as long as the gap since the last one (up to 2 s), the car
            // sliding across the map. Fed again at once, that gap is nothing: the car is there
            if (jumped) map.locationComponent.forceLocationUpdate(location)
            // The map opened before any position, far out: the first one brings it down to the car
            if (!state.placed) state.camera(map, animate = true) else state.keepTracking(map, shown, jumped)
        }
    }

    LaunchedEffect(style, palette.map) {
        style?.let { MapStyle.apply(context, it, palette.map) }
    }

    // The names in another language (the voice's changed): in place, the map is not reloaded
    LaunchedEffect(style, voiceLanguage) {
        val loaded = style ?: return@LaunchedEffect
        val arabic = MapStyle.arabic(context)
        if (arabic == state.arabicLabels) return@LaunchedEffect
        state.arabicLabels = arabic
        MapStyle.applyLabels(context, loaded, arabic)
    }

    LaunchedEffect(style, buildings3d) {
        style?.let { MapStyle.setBuildings3d(it, buildings3d) }
    }

    // Tilted, looking ahead, while a route is followed; flat otherwise
    LaunchedEffect(style, navTilt) {
        if (style == null) return@LaunchedEffect
        Navigation.state.map { it != null }.distinctUntilChanged().collect { state.setNavigating(it, navTilt) }
    }

    // The route being followed, under the buildings, the street names and the car: the whole of it in the driven
    // part's grey, the part still ahead over it, glowing. The part ahead starts under the car as it is drawn: MapLibre
    // glides the car from one position to the next over the time between them, so the cut glides the same way, a few
    // times a second, off the main thread (a long route is thousands of points). Cut only at each position, a piece
    // of route was left behind the car as it glided on (the driver saw it)
    LaunchedEffect(style) {
        val loaded = style ?: return@LaunchedEffect
        addRouteLayers(loaded)
        var shownRoute: NavRoute? = null
        var shownAlong = Double.NaN
        // Where the drawn car set off from and is going to along the route, when, and for how long it glides
        var fromAlong = Double.NaN
        var toAlong = Double.NaN
        var setAt = 0L
        var glideMs = AHEAD_GLIDE_MS
        fun drawnAlong(now: Long): Double {
            if (fromAlong.isNaN()) return toAlong
            val t = ((now - setAt).toDouble() / glideMs).coerceIn(0.0, 1.0)
            return fromAlong + (toAlong - fromAlong) * t
        }
        suspend fun cut(route: NavRoute, along: Double) {
            val end = route.cumulative.last()
            val (ahead, traffic) = withContext(Dispatchers.Default) {
                val line = route.slice(along, end).takeIf { it.size >= 4 }?.let { lineGeoJson(it) } ?: EMPTY_FEATURES
                // The traffic behind the car no longer matters: cut with the line (when the route says where it is)
                val jams = if (route.trafficSegments.isEmpty()) null else trafficGeoJson(trafficPieces(route, along))
                line to jams
            }
            // Still the route on the map: a new one meanwhile is drawn whole until its own first cut
            if (route === shownRoute) {
                loaded.getSourceAs<GeoJsonSource>(AHEAD_SOURCE)?.setGeoJson(ahead)
                traffic?.let { loaded.getSourceAs<GeoJsonSource>(TRAFFIC_SOURCE)?.setGeoJson(it) }
            }
        }
        coroutineScope {
            launch {
                while (true) {
                    delay(AHEAD_TICK_MS)
                    val route = shownRoute ?: continue
                    if (toAlong.isNaN()) continue
                    val along = drawnAlong(SystemClock.uptimeMillis())
                    if (!shownAlong.isNaN() && abs(along - shownAlong) < AHEAD_STEP_M) continue
                    shownAlong = along
                    cut(route, along)
                }
            }
            Navigation.state.collect { nav ->
                val route = nav?.route
                if (route !== shownRoute) {
                    shownRoute = route
                    shownAlong = Double.NaN
                    fromAlong = Double.NaN
                    toAlong = Double.NaN
                    showRoute(loaded, route)
                }
                if (route == null || nav == null) return@collect
                val end = route.cumulative.last()
                val along = (end - nav.remainingM).coerceIn(0.0, end)
                if (along == toAlong) return@collect
                val now = SystemClock.uptimeMillis()
                if (toAlong.isNaN()) {
                    // The first position on this route: cut there at once
                    toAlong = along
                    setAt = now
                    shownAlong = along
                    cut(route, along)
                    return@collect
                }
                val from = drawnAlong(now)
                glideMs = (now - setAt).coerceIn(AHEAD_GLIDE_MIN_MS, AHEAD_GLIDE_MAX_MS)
                // A jump (the car shown somewhere else at once): no glide
                fromAlong = if (abs(along - from) > AHEAD_JUMP_M) Double.NaN else from
                toAlong = along
                setAt = now
            }
        }
    }

    // The flow along the route: only while it is on screen, a route is followed and the car moves (standing, the map
    // would draw again a dozen times a second for nothing): arrowheads moving on along the next stretch of it
    LaunchedEffect(style) {
        val loaded = style ?: return@LaunchedEffect
        addRouteLayers(loaded)
        val routed = Navigation.state.map { it != null }.distinctUntilChanged()
        val moving = MapLocation.fix.map { (it?.speedMs ?: 0f) >= FLOW_MIN_SPEED_MS }.distinctUntilChanged()
        // Stopped, the map view draws nothing anyway: the layer is left as it is
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            combine(routed, moving) { r, m -> r && m }.distinctUntilChanged().collectLatest { on ->
                val flow = loaded.getLayer(ROUTE_FLOW) ?: return@collectLatest
                flow.setProperties(PropertyFactory.visibility(if (on) Property.VISIBLE else Property.NONE))
                val source = loaded.getSourceAs<GeoJsonSource>(FLOW_SOURCE) ?: return@collectLatest
                val start = SystemClock.uptimeMillis()
                while (on) {
                    val nav = Navigation.state.value
                    val zoom = state.map?.cameraPosition?.zoom
                    val route = nav?.route
                    // Far out the route is a few pixels wide: no room for arrowheads
                    if (nav == null || route == null || zoom == null || zoom < FLOW_MIN_ZOOM) {
                        source.setGeoJson(EMPTY_FEATURES)
                    } else {
                        val end = route.cumulative.last()
                        val along = (end - nav.remainingM).coerceIn(0.0, end)
                        // Sized to the line as drawn at this zoom: its width in metres here
                        val widthM = routeWidthPx(zoom) * 78_271.5 * cos(Math.toRadians(route.lat(0))) / 2.0.pow(zoom)
                        val spacing = widthM * FLOW_SPACING
                        val phase = (SystemClock.uptimeMillis() - start) / FLOW_PERIOD_MS * spacing % spacing
                        source.setGeoJson(flowChevrons(route, along + widthM, along + spacing * FLOW_COUNT, spacing, phase, widthM * FLOW_HALF))
                    }
                    delay(FLOW_FRAME_MS)
                }
            }
        }
    }

    // The trees over parks and woods: their pictures drawn again as the theme flips
    LaunchedEffect(style, palette.map.tree) {
        val loaded = style ?: return@LaunchedEffect
        loaded.addImage("betterauto-trees", treeTile(context, palette.map.tree, trees = 22))
        loaded.addImage("betterauto-trees-dense", treeTile(context, palette.map.tree, trees = 60))
    }

    // Water that moves, as in a game: two sheets of light swells and sparkles over the sea, lakes and rivers' areas,
    // each turning its own slow circle the other way round, so the surface shimmers (a moved pattern is redrawn each
    // frame; a new pattern image is not, MapLibre keeps it per tile). Under the foam at the bank, over the shallows
    LaunchedEffect(style, night) {
        val loaded = style ?: return@LaunchedEffect
        val sheets = WaveSheets.map { sheet ->
            loaded.addImage(sheet.name, waveTile(context, night, sheet))
            loaded.getLayerAs<FillLayer>(sheet.name) ?: FillLayer(sheet.name, "openmaptiles").also { l ->
                l.sourceLayer = "water"
                l.setFilter(Expression.neq(Expression.get("brunnel"), Expression.literal("tunnel")))
                l.setProperties(PropertyFactory.fillPattern(sheet.name))
                val under = listOf("water_shallow", "water").firstOrNull { loaded.getLayer(it) != null }
                if (under != null) loaded.addLayerAbove(l, under) else loaded.addLayer(l)
            }
        }
        val start = SystemClock.uptimeMillis()
        while (true) {
            val elapsed = SystemClock.uptimeMillis() - start
            WaveSheets.forEachIndexed { i, sheet ->
                val t = elapsed / sheet.periodMs * 2 * Math.PI
                // A circle, a little wider than tall: a swell, not a shake. Small, so the swells cross the bank by a hair
                sheets[i].setProperties(PropertyFactory.fillTranslate(arrayOf((sheet.sway * cos(t)).toFloat(), (sheet.sway * 0.6 * sin(t)).toFloat())))
            }
            delay(WAVE_FRAME_MS)
        }
    }

    // Rain on the map (RainViewer's radar, the last hour looped): only on the Map section, where the driver looks
    LaunchedEffect(style, interactive) {
        val loaded = style ?: return@LaunchedEffect
        if (interactive) showRain(loaded)
    }

    // The dropped pin (a long press)
    LaunchedEffect(style, DroppedPin.value) {
        showPin(context, style ?: return@LaunchedEffect, DroppedPin.value?.at)
    }

    // The trip's destination at the end of the route: the red marker drops in when the destination changes (not on a
    // reroute or a traffic check, the same end), then a ring pulses under it, only while the map is on screen
    LaunchedEffect(style) {
        val loaded = style ?: return@LaunchedEffect
        val end = Navigation.state.map { s -> s?.route?.points?.takeIf { it.size >= 2 }?.let { it[it.size - 2] to it[it.size - 1] } }.distinctUntilChanged()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            end.collectLatest { showDestination(context, loaded, it) }
        }
    }

    // The speed cameras near the route, when the cameras setting is on
    LaunchedEffect(style) {
        val loaded = style ?: return@LaunchedEffect
        speedCameras(context).collect { showCameras(context, loaded, it) }
    }

    // The bumps and potholes the driver reported, near the car (map/hazards)
    LaunchedEffect(style) {
        val loaded = style ?: return@LaunchedEffect
        hazardFeatures(context).collect {
            showHazards(context, loaded, it, (loaded.getLayer(MANEUVER_CASING) ?: loaded.getLayer(MANEUVER_LINE))?.id ?: loaded.layers.firstOrNull { l -> l.id.startsWith(LOCATION_LAYERS) }?.id)
        }
    }

    // The other routes offered when a trip starts, dimmed grey under the one taken, each with a bubble saying the time it
    // adds or saves ("+5 min", "−9 min"), as in Google Maps
    LaunchedEffect(style, palette.map.puck, palette.glass, palette.glassEdge, palette.text) {
        val loaded = style ?: return@LaunchedEffect
        val bubble = shieldBitmap(context, palette.glass, palette.glassEdge)
        loaded.addImage(ALT_BUBBLE, bubble.bitmap, bubble.stretchX, bubble.stretchY, bubble.content)
        val taken = Navigation.state.map { it?.route }.distinctUntilChanged()
        combine(Navigation.alternatives, taken) { others, route -> others to route }.collectLatest { (others, route) ->
            val labels = withContext(Dispatchers.Default) {
                if (route == null) emptyList() else others.mapNotNull { alt ->
                    val at = divergencePoint(alt.points, route.points) ?: return@mapNotNull null
                    val minutes = ((alt.durationS - route.durationS) / 60).roundToInt()
                    Triple(at, minutes, minutes < 0)
                }
            }
            val features = labels.map { (at, minutes, faster) ->
                val text = when {
                    minutes > 0 -> context.getString(R.string.nav_route_slower, minutes)
                    minutes < 0 -> context.getString(R.string.nav_route_faster, -minutes)
                    else -> context.getString(R.string.nav_route_same_short)
                }
                """{"type":"Feature","properties":{"label":${JSONObject.quote(text)},"faster":$faster},"geometry":{"type":"Point","coordinates":[${at.second},${at.first}]}}"""
            }
            showAlternatives(loaded, others, palette.map.puck, featureCollection(features), palette.text)
        }
    }

    // The next maneuver drawn on the road, as a factory navigation does: redrawn only when it changes
    LaunchedEffect(style) {
        val loaded = style ?: return@LaunchedEffect
        Navigation.state.map { s -> s?.next?.let { s.route to it } }.distinctUntilChanged().collect { showManeuver(loaded, it?.first, it?.second, colors) }
    }

    // The route in the driver's baby blue, glowing, edged darker; the driven part grey; the maneuver's head edged in it
    LaunchedEffect(style, palette.map.route, palette.map.routeCasing, palette.map.routeGlow, palette.map.routeDone) {
        style?.let { colorRoute(it, palette.map) }
    }
    // The turn's arrow: a picture for its head, so drawn again only as its colours change
    LaunchedEffect(style, palette.map.turnArrow, palette.map.turnArrowEdge) {
        style?.let { colorManeuver(context, it, palette.map) }
    }

    // The road-number shields: a picture, drawn again only as the theme flips (a few times in a fade)
    LaunchedEffect(style, palette.map.shield, palette.map.shieldEdge) {
        style?.let { addShield(context, it, palette.map.shield, palette.map.shieldEdge) }
    }

    // The car's arrow: one picture per look and theme, drawn the first time it is needed and swapped in only as the look
    // changes. An estimate breathes, its glow between two pictures about once a second, only while the map is on screen
    // In the ambient accent as it is settled (not mid-glide): a new picture every few minutes at most
    val ambient = LocalAmbient.current
    val carIcon by LauncherSettings.get(context).carIcon.collectAsStateWithLifecycle()
    // A 3D car: seen from behind while the map leans back, from above while it is flat
    // (the driver's own photo of the car is from above only: it stays flat on the road)
    val ownPhoto = remember(context, carIcon) { ownPhotoOf(carIcon)?.let { com.simoneluconi.betterauto.ui.vehicle.ownCarPhoto(context, it) != null } == true }
    val tilted = carIcon != CarIcon.ARROW && state.tilted && !ownPhoto
    // The driver's own 3D model all around: the side the camera sees, standing up facing it, a new picture every 5°
    val turning = remember(context, carIcon) { ownModelOf(carIcon)?.let { com.simoneluconi.betterauto.ui.vehicle.ownCarModelTurned(context, it, 0) != null } == true }
    val turn by remember(turning) { derivedStateOf { if (turning) Math.floorMod(((carBearing - mapBearing) / TURN_STEP).roundToInt(), TURNS) else -1 } }
    val puckPictures = remember(context, arrow, night, ambient.accent, carIcon, tilted, turn) {
        // Bigger than the arrow: a car standing up shows less of itself than one seen from above
        PuckPictures(context, arrow.value * if (turning) TURNING_SIZE else 1f, ambient.settled(night), carIcon, tilted, turn)
    }
    LaunchedEffect(style, puckPictures, puckLook) {
        val loaded = style ?: return@LaunchedEffect
        if (puckLook != PuckLook.ESTIMATED) {
            loaded.addImage(PUCK, puckPictures[puckLook, 0])
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var frame = 0
            while (true) {
                loaded.addImage(PUCK, puckPictures[PuckLook.ESTIMATED, frame])
                frame = 1 - frame
                delay(PULSE_MS)
            }
        }
    }

    LaunchedEffect(style, night, ambient.accent) {
        val accent = ambient.settled(night).accent.toArgb()
        style?.getLayer(PUCK_RING)?.setProperties(PropertyFactory.circleColor(accent), PropertyFactory.circleStrokeColor(accent))
    }

    // How sure the GPS is, as a light ring on the road around the car when it is vaguer than 15 m: its size set again
    // only when the accuracy changes a step (or the car is a degree of latitude on)
    LaunchedEffect(style) {
        val loaded = style ?: return@LaunchedEffect
        val map = state.map ?: return@LaunchedEffect
        var shown: Int? = null
        var shownLat = Double.NaN
        combine(MapLocation.fix, snapshotFlow { puckLook }) { fix, look -> fix to look }.collect { (fix, look) ->
            val ring = PuckRules.ringM(look, fix?.accuracyM, shown)
            val lat = fix?.latitude ?: Double.NaN
            if (ring == shown && (ring == null || abs(lat - shownLat) < RING_LAT_STEP)) return@collect
            shown = ring
            shownLat = lat
            showRing(loaded, map, ring, lat)
        }
    }

    // A change of the way up (the N) also turns a map moved by hand, which the camera alone leaves as it is
    var shownOrientation by remember { mutableStateOf(orientation) }
    LaunchedEffect(style, orientation) {
        val map = state.map?.takeIf { style != null } ?: return@LaunchedEffect
        if (orientation == shownOrientation) state.camera(map, animate = true) else state.orientationChanged()
        shownOrientation = orientation
    }

    LaunchedEffect(style, orientation, state.following, tilted, turning) {
        style?.let { alignArrow(it, state.following && orientation == MapOrientation.HEADING, standing = tilted, turning = turning) }
    }

    // A map moved by hand comes back to the car once the driver leaves it alone
    LaunchedEffect(state.following, state.touchedAt) {
        if (state.following) return@LaunchedEffect
        delay(RECENTER_AFTER_MS)
        state.recenter()
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier.onSizeChanged {
            if (it.height == state.heightPx && it.width == state.widthPx) return@onSizeChanged
            state.heightPx = it.height
            state.widthPx = it.width
            state.map?.let { map -> state.camera(map, animate = false) }
        },
    )
}

@SuppressLint("MissingPermission") // our own positions only: the component never asks the phone for any
private fun setUp(
    context: Context,
    map: MapLibreMap,
    state: CarMapState,
    interactive: Boolean,
    colors: MapColors,
    onStyle: (Style) -> Unit,
) {
    map.setMinZoomPreference(CarMapState.MIN_ZOOM)
    map.setMaxZoomPreference(CarMapState.MAX_ZOOM)
    map.uiSettings.apply {
        if (interactive) {
            // Two fingers turn (twist) and tilt (drag up/down) the map like Google Maps: a hand gesture ends the
            // following (onCameraTrackingDismissed), the recenter button brings the car and its camera back
            setRotateGesturesEnabled(true)
            setTiltGesturesEnabled(true)
        } else {
            setAllGesturesEnabled(false)
        }
    }
    val start = MapLocation.fix.value
    map.cameraPosition = if (start != null) {
        CameraPosition.Builder().target(LatLng(start.latitude, start.longitude)).zoom(state.zoom).build()
    } else {
        CameraPosition.Builder().target(LatLng(NO_FIX_LAT, NO_FIX_LON)).zoom(NO_FIX_ZOOM).build()
    }
    if (interactive) {
        // A long press drops a pin to drive to; a tap puts it away (and does nothing else while one is up)
        // On the car itself: the choice of its look, as Google Maps does
        map.addOnMapLongClickListener { at ->
            val car = map.locationComponent.takeIf { it.isLocationComponentActivated }?.lastKnownLocation
            val near = car != null && map.projection.toScreenLocation(LatLng(car.latitude, car.longitude))
                .let { p -> val q = map.projection.toScreenLocation(at); hypot(p.x - q.x, p.y - q.y) } < CAR_TOUCH_DP * context.resources.displayMetrics.density
            if (near) CarIconChooser.open = true else DroppedPin.value = DroppedPin.Pin(at)
            true
        }
        map.addOnMapClickListener { (DroppedPin.value != null).also { DroppedPin.value = null } }
    }
    var byHand = false
    map.addOnCameraMoveStartedListener { reason ->
        byHand = reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE
        if (byHand) state.touchedAt = SystemClock.uptimeMillis()
    }
    // A pinch changes the zoom too: the next knob step goes on from there. Only a hand's: the far view
    // before the first position is not a zoom anyone chose
    map.addOnCameraIdleListener { if (byHand) state.zoom = map.cameraPosition.zoom }

    state.arabicLabels = MapStyle.arabic(context)
    // The shield with the style, so the first road numbers are not laid out without it
    val shield = shieldBitmap(context, colors.shield, colors.shieldEdge)
    val builder = Style.Builder().fromJson(MapStyle.json(context, colors, state.arabicLabels))
        .withImage(SHIELD, shield.bitmap, shield.stretchX, shield.stretchY, shield.content)
    map.setStyle(builder) { loaded ->
        // A blank arrow for the component to start on: the real one follows as the style arrives
        loaded.addImage(PUCK, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        val component = map.locationComponent
        val options = LocationComponentOptions.builder(context)
            .gpsName(PUCK)
            // Seen at a glance at any zoom: it shrinks only a little when the map is far out
            .minZoomIconScale(0.85f)
            .maxZoomIconScale(1f)
            .accuracyAlpha(0f)
            .pulseEnabled(false)
            .enableStaleState(false)
            .elevation(0f)
            .build()
        component.activateLocationComponent(
            LocationComponentActivationOptions.Builder(context, loaded)
                .locationComponentOptions(options)
                .useDefaultLocationEngine(false)
                .build(),
        )
        component.isLocationComponentEnabled = true
        component.renderMode = RenderMode.GPS
        addPuckRing(loaded)
        PoiIcons.add(context, loaded)
        alignArrow(loaded, state.following && state.orientation == MapOrientation.HEADING)
        component.setMaxAnimationFps(MAX_FPS)
        component.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
            override fun onCameraTrackingDismissed() = state.dismissed()
            override fun onCameraTrackingChanged(currentMode: Int) = Unit
        })
        MapLocation.fix.value?.let { component.forceLocationUpdate(it.toLocation()) }
        state.map = map
        state.camera(map, animate = false)
        onStyle(loaded)
    }
}

/**
 * The route's sources and lines, added once: the whole route in the driven part's grey, and over it the part still
 * ahead as a glow (wide, soft, translucent) under an edged core, the traffic on the core and the flow on top. Below
 * the 3D buildings (never over a roof) and the road names, so they stay readable.
 */
private fun addRouteLayers(style: Style) {
    if (style.getSource(ROUTE_SOURCE) != null) return
    style.addSource(GeoJsonSource(ROUTE_SOURCE))
    style.addSource(GeoJsonSource(AHEAD_SOURCE))
    style.addSource(GeoJsonSource(TRAFFIC_SOURCE))
    style.addSource(GeoJsonSource(FLOW_SOURCE))
    // One lane wide at every zoom, as Android Auto's immersive view: [share] of ROUTE_LANE_WIDTH
    val width = { share: Float ->
        Expression.interpolate(
            Expression.exponential(1.5f), Expression.zoom(),
            *ROUTE_LANE_WIDTH.map { (zoom, px) -> Expression.stop(zoom, px * share * ROUTE_WIDE) }.toTypedArray(),
        )
    }
    fun line(id: String, source: String, share: Float) = LineLayer(id, source).withProperties(
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND), PropertyFactory.lineWidth(width(share)),
    )
    val done = line(ROUTE_DONE, ROUTE_SOURCE, 1f)
    // The glow: wide and blurred, so the blue line seems to shine on the road
    val glow = line(ROUTE_GLOW, AHEAD_SOURCE, 3.4f).withProperties(
        PropertyFactory.lineBlur(width(1.8f)), PropertyFactory.lineOpacity(GLOW_OPACITY),
    )
    // A thin darker edge, the bright core inside it
    val casing = line(ROUTE_CASING, AHEAD_SOURCE, 1.25f)
    val core = line(ROUTE_LINE, AHEAD_SOURCE, 1f)
    // Lighter along the middle, fading into the blue: a lit tube, not a flat band
    val shine = line(ROUTE_SHINE, AHEAD_SOURCE, 0.55f).withProperties(PropertyFactory.lineBlur(width(0.3f)))
    // The traffic on the route, as Google Maps shows it: amber where slow, red where jammed, green where the data says
    // it flows freely (without data the route keeps its blue). The whole line takes the colour there, its edge a
    // darker shade of it, its glow and its middle lighter ones: a blue edge around orange read as two lines (the
    // driver said so)
    fun trafficColor(shade: (Color) -> Color) = PropertyFactory.lineColor(
        Expression.match(
            Expression.get("level"),
            Expression.color(shade(WarningAmber).toArgb()),
            Expression.stop(TrafficLevel.JAM.key, Expression.color(shade(StopRed).toArgb())),
            Expression.stop(TrafficLevel.FREE.key, Expression.color(shade(CallGreen).toArgb())),
        ),
    )
    val trafficGlow = line(TRAFFIC_GLOW, TRAFFIC_SOURCE, 3.4f).withProperties(
        PropertyFactory.lineBlur(width(1.8f)), PropertyFactory.lineOpacity(GLOW_OPACITY),
        trafficColor { androidx.compose.ui.graphics.lerp(it, Color.White, 0.3f) },
    )
    val trafficCasing = line(TRAFFIC_CASING, TRAFFIC_SOURCE, 1.25f).withProperties(trafficColor { androidx.compose.ui.graphics.lerp(it, Color.Black, 0.28f) })
    val traffic = line(TRAFFIC_LINE, TRAFFIC_SOURCE, 1f).withProperties(trafficColor { it })
    val trafficShine = line(TRAFFIC_SHINE, TRAFFIC_SOURCE, 0.55f).withProperties(
        PropertyFactory.lineBlur(width(0.3f)), trafficColor { androidx.compose.ui.graphics.lerp(it, Color.White, 0.4f) },
    )
    // Light arrowheads along the middle that move forward (their shapes come from flowChevrons)
    val flow = LineLayer(ROUTE_FLOW, FLOW_SOURCE).withProperties(
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
        PropertyFactory.lineWidth(width(0.21f)), PropertyFactory.lineColor(SignWhite.toArgb()),
        PropertyFactory.lineOpacity(FLOW_OPACITY), PropertyFactory.visibility(Property.NONE),
    )
    val above = listOf(MapStyle.BUILDINGS_3D, FIRST_LABEL).firstOrNull { style.getLayer(it) != null }
    for (layer in listOf(done, glow, trafficGlow, casing, core, shine, trafficCasing, traffic, trafficShine, flow)) {
        if (above != null) style.addLayerBelow(layer, above) else style.addLayer(layer)
    }
}

/** Draws [route] (or nothing): the whole of it, the part ahead (whole until it is first cut) and its traffic. */
private fun showRoute(style: Style, route: NavRoute?) {
    addRouteLayers(style)
    val line = route?.takeIf { it.points.size >= 4 }?.let { lineGeoJson(it.points) } ?: EMPTY_FEATURES
    style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE)?.setGeoJson(line)
    style.getSourceAs<GeoJsonSource>(AHEAD_SOURCE)?.setGeoJson(line)
    style.getSourceAs<GeoJsonSource>(TRAFFIC_SOURCE)?.setGeoJson(route?.let { trafficGeoJson(trafficPieces(it)) } ?: EMPTY_FEATURES)
}

/** The other routes offered, thinner and grey, under the route taken (or under the names before there is one). */
private fun showAlternatives(style: Style, routes: List<NavRoute>, color: Color, labels: String, text: Color) {
    val source = style.getSourceAs<GeoJsonSource>(ALT_SOURCE) ?: GeoJsonSource(ALT_SOURCE).also { s ->
        style.addSource(s)
        style.addSource(GeoJsonSource(ALT_LABEL_SOURCE))
        // As wide as the road, a little narrower than the route taken
        val width = Expression.interpolate(
            Expression.exponential(1.5f), Expression.zoom(),
            *ROUTE_LANE_WIDTH.map { (zoom, px) -> Expression.stop(zoom, px * 0.8f) }.toTypedArray(),
        )
        val line = LineLayer(ALT_LINE, ALT_SOURCE).withProperties(
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND), PropertyFactory.lineWidth(width),
        )
        when {
            style.getLayer(ROUTE_DONE) != null -> style.addLayerBelow(line, ROUTE_DONE)
            style.getLayer(FIRST_LABEL) != null -> style.addLayerBelow(line, FIRST_LABEL)
            else -> style.addLayer(line)
        }
        // The time each one adds or saves, in a bubble over everything but the car; a faster one in green
        val bubble = SymbolLayer(ALT_LABEL_LAYER, ALT_LABEL_SOURCE).withProperties(
            PropertyFactory.textField(Expression.get("label")),
            PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
            PropertyFactory.textSize(17f),
            PropertyFactory.iconImage(ALT_BUBBLE),
            PropertyFactory.iconTextFit(Property.ICON_TEXT_FIT_BOTH),
            PropertyFactory.iconTextFitPadding(arrayOf(5f, 12f, 5f, 12f)),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.textAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.textIgnorePlacement(true),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
            PropertyFactory.textRotationAlignment(Property.TEXT_ROTATION_ALIGNMENT_VIEWPORT),
            PropertyFactory.textPitchAlignment(Property.TEXT_PITCH_ALIGNMENT_VIEWPORT),
        )
        val car = style.layers.firstOrNull { it.id.startsWith(LOCATION_LAYERS) }?.id
        if (car != null) style.addLayerBelow(bubble, car) else style.addLayer(bubble)
    }
    // Dimmed: there to be seen, not followed
    style.getLayer(ALT_LINE)?.setProperties(PropertyFactory.lineColor(color.toArgb()), PropertyFactory.lineOpacity(ALT_OPACITY))
    style.getLayer(ALT_LABEL_LAYER)?.setProperties(
        PropertyFactory.textColor(Expression.switchCase(Expression.get("faster"), Expression.color(CallGreen.toArgb()), Expression.color(text.toArgb()))),
    )
    source.setGeoJson(if (routes.isEmpty()) EMPTY_FEATURES else featureCollection(routes.map { lineGeoJson(it.points) }))
    style.getSourceAs<GeoJsonSource>(ALT_LABEL_SOURCE)?.setGeoJson(if (routes.isEmpty()) EMPTY_FEATURES else labels)
}

private fun colorRoute(style: Style, colors: MapColors) {
    style.getLayer(ROUTE_LINE)?.setProperties(PropertyFactory.lineColor(colors.route.toArgb()))
    style.getLayer(ROUTE_CASING)?.setProperties(PropertyFactory.lineColor(colors.routeCasing.toArgb()))
    style.getLayer(ROUTE_GLOW)?.setProperties(PropertyFactory.lineColor(colors.routeGlow.toArgb()))
    style.getLayer(ROUTE_SHINE)?.setProperties(PropertyFactory.lineColor(colors.routeShine.toArgb()))
    style.getLayer(ROUTE_DONE)?.setProperties(PropertyFactory.lineColor(colors.routeDone.toArgb()))
}

/** The turn's arrow in the theme's colours: its line, the line's edge, and its head (a picture). */
private fun colorManeuver(context: Context, style: Style, colors: MapColors) {
    style.addImage(MANEUVER_HEAD, arrowHeadBitmap(context, colors.turnArrow, colors.turnArrowEdge))
    style.getLayer(MANEUVER_LINE)?.setProperties(PropertyFactory.lineColor(colors.turnArrow.toArgb()))
    style.getLayer(MANEUVER_CASING)?.setProperties(PropertyFactory.lineColor(colors.turnArrowEdge.toArgb()))
}

/**
 * The next maneuver as an arrow on the route: a line along the road from a little before the turn to a little
 * after it (through a roundabout to its exit), edged all along, with a head at the end, and the same
 * for the one after when it follows close. Nothing for going straight on or the arrival. Added the first time, above the road names, which give way to it (one written
 * across it hid the head), and below the car.
 */
private fun showManeuver(style: Style, route: NavRoute?, next: Maneuver?, colors: MapColors) {
    val line = style.getSourceAs<GeoJsonSource>(MANEUVER_SOURCE) ?: GeoJsonSource(MANEUVER_SOURCE).also { s ->
        style.addSource(s)
        style.addSource(GeoJsonSource(MANEUVER_HEAD_SOURCE))
        // As the road grows, so does the arrow: as wide as the road, the head in proportion to the shaft
        fun byRoad(share: Float) = Expression.interpolate(
            Expression.exponential(1.5f), Expression.zoom(),
            *ROUTE_ROAD_WIDTH.map { (zoom, px) -> Expression.stop(zoom, px * share) }.toTypedArray(),
        )
        val width = byRoad(ARROW_SHARE)
        val iconSize = byRoad(ARROW_SHARE / ARROW_HEAD_PER_SHAFT)
        // The edge under the line, so it reads on any road, light or dark, and on the route under it
        val casing = LineLayer(MANEUVER_CASING, MANEUVER_SOURCE).withProperties(
            PropertyFactory.lineCap(Property.LINE_CAP_BUTT), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineWidth(byRoad(ARROW_SHARE * ARROW_EDGE_SHARE)), PropertyFactory.lineColor(colors.turnArrowEdge.toArgb()),
        )
        val shaft = LineLayer(MANEUVER_LINE, MANEUVER_SOURCE).withProperties(
            PropertyFactory.lineCap(Property.LINE_CAP_BUTT), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            PropertyFactory.lineWidth(width), PropertyFactory.lineColor(colors.turnArrow.toArgb()),
        )
        // Unseen marks all along the shaft: the names placed after them (every layer below) keep away from it
        val clear = SymbolLayer(MANEUVER_CLEAR_LAYER, MANEUVER_SOURCE).withProperties(
            PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
            PropertyFactory.symbolSpacing(CLEAR_SPACING_PX),
            PropertyFactory.iconImage(MANEUVER_HEAD),
            PropertyFactory.iconOpacity(0f),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconSize(iconSize),
        )
        val head = SymbolLayer(MANEUVER_HEAD_LAYER, MANEUVER_HEAD_SOURCE).withProperties(
            PropertyFactory.iconImage(MANEUVER_HEAD),
            PropertyFactory.iconRotate(Expression.get("bearing")),
            // Lying on the road, pointing along it, whatever else is drawn there
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconSize(iconSize),
        )
        // The location component's layers are the car: the arrow goes under it
        val car = style.layers.firstOrNull { it.id.startsWith(LOCATION_LAYERS) }?.id
        for (layer in listOf(casing, shaft, clear, head)) {
            if (car != null) style.addLayerBelow(layer, car) else style.addLayer(layer)
        }
    }
    val heads = style.getSourceAs<GeoJsonSource>(MANEUVER_HEAD_SOURCE) ?: return
    // The one after too when it comes right after: the driver gets ready for both
    val pieces = if (route == null) emptyList() else {
        listOfNotNull(next, followingSoon(route, next)).map { arrowPiece(route, it) }.filter { it.size >= 4 }
    }
    line.setGeoJson(featureCollection(pieces.map { lineGeoJson(it) }))
    heads.setGeoJson(
        featureCollection(
            pieces.map { piece ->
                val n = piece.size / 2
                val bearing = bearingDeg(piece[2 * n - 4], piece[2 * n - 3], piece[2 * n - 2], piece[2 * n - 1])
                """{"type":"Feature","properties":{"bearing":$bearing},"geometry":{"type":"Point","coordinates":[${piece[2 * n - 1]},${piece[2 * n - 2]}]}}"""
            },
        ),
    )
}

/** The part of [route] [m]'s arrow covers (latitude, longitude pairs); none for going straight on or the arrival. */
private fun arrowPiece(route: NavRoute, m: Maneuver): DoubleArray {
    if (m.kind == ManeuverKind.STRAIGHT || m.kind == ManeuverKind.ARRIVE) return DoubleArray(0)
    val at = route.cumulative[m.beginIndex]
    // A U-turn along the road would run back over itself (the other carriageway is a few metres away): a drawn U
    if (m.kind == ManeuverKind.U_TURN) {
        return uTurnArrow(route.slice(at - U_TURN_LOOK_M, at), route.slice(at, at + U_TURN_LOOK_M)) ?: DoubleArray(0)
    }
    val end = m.exitIndex?.let { route.cumulative[it] } ?: at
    return route.slice(at - ARROW_BEFORE_M, end + ARROW_AFTER_M)
}

/** The maneuver after [next], when it comes within [FOLLOWING_M] of it (of a roundabout's exit). */
private fun followingSoon(route: NavRoute, next: Maneuver?): Maneuver? {
    next ?: return null
    val after = route.maneuvers.getOrNull(route.maneuvers.indexOf(next) + 1) ?: return null
    val end = route.cumulative[next.exitIndex ?: next.beginIndex]
    return after.takeIf { route.cumulative[it.beginIndex] - end <= FOLLOWING_M }
}

/**
 * The head of the maneuver's arrow, pointing up: [fill], its two sides edged in [edge] like the line. The base stays
 * open: the line runs into it, one shape (edged all round, it looked shut off).
 */
private fun arrowHeadBitmap(context: Context, fill: Color, edge: Color): Bitmap {
    val metrics = context.resources.displayMetrics
    val size = (metrics.density * ARROW_HEAD_DP).roundToInt().coerceAtLeast(8)
    // The car screen's density, as for the car's arrow: left at the phone's, MapLibre drew the head a third as big,
    // no wider than the line (a road test: "it doesn't look like an arrow")
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { density = metrics.densityDpi }
    val canvas = android.graphics.Canvas(bitmap)
    // The two sides, from the base's left corner over the tip to its right one
    val sides = android.graphics.Path().apply {
        moveTo(size * 0.08f, size * 0.86f)
        lineTo(size / 2f, size * 0.08f)
        lineTo(size * 0.92f, size * 0.86f)
    }
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = android.graphics.Paint.Join.ROUND }
    paint.style = android.graphics.Paint.Style.FILL
    paint.color = fill.toArgb()
    canvas.drawPath(android.graphics.Path(sides).apply { close() }, paint)
    paint.style = android.graphics.Paint.Style.STROKE
    paint.strokeWidth = size * 0.08f
    paint.color = edge.toArgb()
    canvas.drawPath(sides, paint)
    return bitmap
}

private const val ROUTE_SOURCE = "betterauto-route"
private const val AHEAD_SOURCE = "betterauto-route-ahead"
private const val ROUTE_DONE = "betterauto-route-done"
private const val ROUTE_GLOW = "betterauto-route-glow"
private const val ROUTE_LINE = "betterauto-route-line"
private const val ROUTE_CASING = "betterauto-route-casing"
private const val ROUTE_FLOW = "betterauto-route-flow"
private const val GLOW_OPACITY = 0.6f
/**
 * A main road's width by zoom (px), a little over road_major in res/raw/map_style.json so the route covers it to its
 * edge; the route's layers are shares of it. Change both together.
 */
private val ROUTE_ROAD_WIDTH = listOf(10 to 3.5f, 12 to 4.5f, 15 to 10f, 18 to 40f, 20 to 105f)
/** The route's line: one lane of a main road (a third of [ROUTE_ROAD_WIDTH] close up), never thinner than a few px far out. */
private val ROUTE_LANE_WIDTH = listOf(10 to 3.5f, 12 to 4f, 15 to 5f, 18 to 13f, 20 to 34f)
private const val FLOW_OPACITY = 0.9f
private const val FLOW_SOURCE = "betterauto-route-flow"
/** The arrowheads: none below this zoom, one every this many line widths, each this share of the width to a side. */
private const val FLOW_MIN_ZOOM = 14.5
private const val FLOW_SPACING = 2.2
private const val FLOW_HALF = 0.33
/** How many arrowheads ahead of the car, and how long one takes to reach the next one's place (ms). */
private const val FLOW_COUNT = 45
private const val FLOW_PERIOD_MS = 900.0

/** The route line's width in pixels at [zoom]: what the style's exponential interpolation of [ROUTE_LANE_WIDTH] gives. */
private fun routeWidthPx(zoom: Double): Double {
    val stops = ROUTE_LANE_WIDTH
    val i = (stops.indexOfFirst { it.first > zoom } - 1).let { if (it == -2) stops.size - 2 else it.coerceAtLeast(0) }
    val (z0, v0) = stops[i]
    val (z1, v1) = stops[i + 1]
    val t = ((1.5.pow(zoom - z0) - 1) / (1.5.pow(z1 - z0) - 1)).coerceIn(0.0, 1.0)
    return (v0 + (v1 - v0) * t) * ROUTE_WIDE
}
/** The route drawn this much wider than one lane: a bold line, as in a map app (the driver asked). */
private const val ROUTE_WIDE = 1.3f
private const val ROUTE_SHINE = "betterauto-route-shine"
/** Slower than this (m/s, about 4 km/h) the car stands: no flow. */
private const val FLOW_MIN_SPEED_MS = 1.2f
/** The part ahead is cut again once the drawn car is this much farther along (metres): well under the arrow's size. */
private const val AHEAD_STEP_M = 1.5
/** How often the cut follows the gliding car (ms). */
private const val AHEAD_TICK_MS = 150L
/** The car's glide between two positions, as MapLibre does it: the time between them, within these bounds (ms). */
private const val AHEAD_GLIDE_MS = 1_000L
private const val AHEAD_GLIDE_MIN_MS = 300L
private const val AHEAD_GLIDE_MAX_MS = 2_000L
/** Farther than this between two positions (metres), the car jumps there rather than glides. */
private const val AHEAD_JUMP_M = 250.0
/** Cameras within this of the car are drawn (metres); the set is worked out again in cells of about 1/400° (~250 m). */
private const val CAMERA_RADIUS_M = 6_000.0
private const val CAMERA_CELLS = 400.0
private const val CAMERA_ALONG_STEP_M = 500.0
private const val CAMERA_SOURCE = "betterauto-cameras"
private const val PIN_SOURCE = "betterauto-pin"
private const val PIN_LAYER = "betterauto-pin"
private const val PIN_IMAGE = "betterauto-pin"
/** The marker's red, Google's own (a fixed fill, the same by day and night). */
private const val PIN_RED = 0xFFEA4335.toInt()
private const val DEST_SOURCE = "betterauto-destination"
private const val DEST_LAYER = "betterauto-destination"
private const val DEST_RING = "betterauto-destination-ring"
private const val DEST_IMAGE = "betterauto-destination-image"
private const val RAIN_INDEX = "https://api.rainviewer.com/public/weather-maps.json"
private const val RAIN_PREFIX = "betterauto-rain-"
private const val RAIN_FRAMES = 6
private const val RAIN_FRAME_MS = 500L
private const val RAIN_REFRESH_MS = 10 * 60_000L
private const val RAIN_OPACITY = 0.6f

private const val WAVE_FRAME_MS = 66L
private const val CAMERA_LAYER = "betterauto-cameras"
private const val CAMERA_IMAGE = "betterauto-camera-image"
/** The road-number shield, named in res/raw/map_style.json. */
private const val SHIELD = "betterauto-shield"
private const val TRAFFIC_SOURCE = "betterauto-traffic"
private const val TRAFFIC_LINE = "betterauto-traffic-line"
private const val TRAFFIC_GLOW = "betterauto-traffic-glow"
private const val TRAFFIC_CASING = "betterauto-traffic-casing"
private const val TRAFFIC_SHINE = "betterauto-traffic-shine"
private const val ALT_SOURCE = "betterauto-alternatives"
private const val ALT_LINE = "betterauto-alternatives-line"
private const val ALT_LABEL_SOURCE = "betterauto-alternatives-labels"
private const val ALT_LABEL_LAYER = "betterauto-alternatives-labels"
private const val ALT_BUBBLE = "betterauto-alternatives-bubble"
private const val ALT_OPACITY = 0.45f
private const val MANEUVER_SOURCE = "betterauto-maneuver"
private const val MANEUVER_LINE = "betterauto-maneuver-line"
private const val MANEUVER_HEAD_SOURCE = "betterauto-maneuver-head"
private const val MANEUVER_HEAD_LAYER = "betterauto-maneuver-head"
private const val MANEUVER_HEAD = "betterauto-maneuver-head-image"
private const val MANEUVER_CLEAR_LAYER = "betterauto-maneuver-clear"
private const val MANEUVER_CASING = "betterauto-maneuver-casing"
/** The arrow's edge: this much wider than its line. */
private const val ARROW_EDGE_SHARE = 1.5f
private const val CLEAR_SPACING_PX = 12f

/** The start of the ids of the layers MapLibre's location component adds (LocationComponentConstants). */
private const val LOCATION_LAYERS = "mapbox-location-"

/** The maneuver's arrow starts this far before the turn and ends this far after it (40 and 25 looked long). */
private const val ARROW_BEFORE_M = 20.0
private const val U_TURN_LOOK_M = 40.0
private const val ARROW_AFTER_M = 20.0

/** The maneuver after the next one this close after it: an arrow for it too. */
private const val FOLLOWING_M = 200.0
private const val ARROW_HEAD_DP = 40f
/** The turn arrow's shaft as a share of the road's width ([ROUTE_ROAD_WIDTH]): half of it (the whole road was too big, the driver said). */
private const val ARROW_SHARE = 0.5f
/** Pixels of shaft per unit of the head's icon size: the head about twice as wide as the shaft. */
private const val ARROW_HEAD_PER_SHAFT = 20f

/** The style's lowest label layer (res/raw/map_style.json): the route goes under it. */
private const val FIRST_LABEL = "label_road"

/**
 * The car's arrow lies on the road: on the tilted map it leans back with it, as if painted on the street ahead (the
 * old car stood up toward the driver). [locked]: the map turns with the car, so the arrow just points up; turning it
 * as well, two animations that don't quite agree left it a few degrees askew. Otherwise (north up, or the map moved
 * by hand) it turns with the car's heading. On the location component's own layers (LocationComponentConstants),
 * once it made them.
 */
private fun alignArrow(style: Style, locked: Boolean, standing: Boolean = false, turning: Boolean = false) {
    for (layer in listOf("mapbox-location-foreground-layer", "mapbox-location-background-layer")) {
        // A car drawn from every side stands facing the camera, never turned: its picture already shows the heading
        if (turning) {
            style.getLayer(layer)?.setProperties(
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
                PropertyFactory.iconRotate(0f),
            )
            continue
        }
        style.getLayer(layer)?.setProperties(
            // A 3D car seen from behind stands up, facing the camera (it was drawn at the map's tilt); else flat on the road
            PropertyFactory.iconPitchAlignment(if (standing && locked) Property.ICON_PITCH_ALIGNMENT_VIEWPORT else Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconRotationAlignment(if (locked) Property.ICON_ROTATION_ALIGNMENT_VIEWPORT else Property.ICON_ROTATION_ALIGNMENT_MAP),
            if (locked) PropertyFactory.iconRotate(0f) else PropertyFactory.iconRotate(Expression.get("mapbox-property-gps-bearing")),
        )
    }
}

/** Drives the MapView with the launcher's lifecycle: it stops drawing while the car shows its own screen. */
@Composable
private fun MapViewLifecycle(mapView: MapView, lifecycle: Lifecycle) {
    DisposableEffect(mapView, lifecycle) {
        // Created as it was made
        var at = Lifecycle.State.CREATED
        fun moveTo(target: Lifecycle.State) {
            if (at < Lifecycle.State.STARTED && target >= Lifecycle.State.STARTED) { mapView.onStart(); at = Lifecycle.State.STARTED }
            if (at < Lifecycle.State.RESUMED && target >= Lifecycle.State.RESUMED) { mapView.onResume(); at = Lifecycle.State.RESUMED }
            if (at == Lifecycle.State.RESUMED && target < Lifecycle.State.RESUMED) { mapView.onPause(); at = Lifecycle.State.STARTED }
            if (at == Lifecycle.State.STARTED && target < Lifecycle.State.STARTED) { mapView.onStop(); at = Lifecycle.State.CREATED }
        }
        val observer = LifecycleEventObserver { _, _ -> moveTo(maxOf(lifecycle.currentState, Lifecycle.State.CREATED)) }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            moveTo(Lifecycle.State.CREATED)
            mapView.onDestroy()
        }
    }
}

/**
 * The accuracy ring, on the location component's own source so it glides with the arrow: lying on the road, under
 * the arrow (and the maneuver's), hidden until [showRing] sizes it.
 */
private fun addPuckRing(style: Style) {
    if (style.getLayer(PUCK_RING) != null || style.getSource(LOCATION_SOURCE) == null) return
    val ring = CircleLayer(PUCK_RING, LOCATION_SOURCE).withProperties(
        PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
        PropertyFactory.circleOpacity(RING_FILL_OPACITY),
        PropertyFactory.circleStrokeWidth(RING_EDGE_DP),
        PropertyFactory.circleStrokeOpacity(RING_EDGE_OPACITY),
        PropertyFactory.visibility(Property.NONE),
    )
    val car = style.layers.firstOrNull { it.id.startsWith(LOCATION_LAYERS) }?.id
    if (car != null) style.addLayerBelow(ring, car) else style.addLayer(ring)
}

/**
 * The ring [radiusM] metres round the car (none for null), at [latitude]. A radius in pixels for every zoom: twice as
 * many a zoom level in, so one expression holds at any zoom and MapLibre does the rest.
 */
private fun showRing(style: Style, map: MapLibreMap, radiusM: Int?, latitude: Double) {
    val layer = style.getLayer(PUCK_RING) ?: return
    if (radiusM == null || latitude.isNaN()) {
        layer.setProperties(PropertyFactory.visibility(Property.NONE))
        return
    }
    val px = radiusM / map.projection.getMetersPerPixelAtLatitude(latitude)
    val atZero = px / 2.0.pow(map.cameraPosition.zoom)
    layer.setProperties(
        PropertyFactory.circleRadius(
            Expression.interpolate(
                Expression.exponential(2f), Expression.zoom(),
                Expression.stop(0, atZero.toFloat()), Expression.stop(RING_TOP_ZOOM, (atZero * 2.0.pow(RING_TOP_ZOOM)).toFloat()),
            ),
        ),
        PropertyFactory.visibility(Property.VISIBLE),
    )
}

/** What the arrow shows, from each position and whether it is only the last one known ([PuckRules]). */
private fun puckLooks(): Flow<PuckLook> =
    combine(MapLocation.fix, MapLocation.lost) { fix, lost -> fix to lost }
        .scan(PuckMotion()) { motion, (fix, lost) ->
            PuckRules.next(motion, fix?.speedMs, fix?.source == MapSource.ESTIMATED, lost, fix?.at)
        }
        .map { it.look }
        .distinctUntilChanged()

/** The arrow's pictures for one theme and size, each drawn the first time it is shown (an estimate has two frames). */
private class PuckPictures(private val context: Context, private val sizeDp: Float, colors: CarColors, private val icon: CarIcon = CarIcon.ARROW, private val tilted: Boolean = false, private val turn: Int = -1) {
    private val accent = colors.map.car.toArgb()
    private val ink = colors.onAccent.toArgb()
    private val grey = colors.map.puck.toArgb()
    private val drawn = HashMap<Int, Bitmap>()

    operator fun get(look: PuckLook, frame: Int): Bitmap =
        drawn.getOrPut(look.ordinal * 2 + frame) {
            puckBitmap(context, sizeDp, look, frame == 0, accent, ink, grey, icon, tilted, turn)
        }
}

/**
 * The car's arrow, pointing up, as navigation apps draw it: a sleek arrowhead with a notched back, in the theme's
 * [accent] with its left half lit (a light facet, so it reads as a shape and not a flat sticker), a thin dark [ink]
 * edge that keeps it apart from any map and from the route under it, on a soft round shadow and a glow of the accent.
 * Everything around it is round and centred, so nothing looks off as it turns. [PuckLook.STOPPED]: a dot with a
 * small notch toward the heading. [PuckLook.ESTIMATED]: dimmed, a dashed edge, its glow bright or faint ([glowHigh],
 * the two frames of the pulse). [PuckLook.LAST_KNOWN]: hollow, in [grey], no glow.
 */
private fun puckBitmap(context: Context, sizeDp: Float, look: PuckLook, glowHigh: Boolean, accent: Int, ink: Int, grey: Int, icon: CarIcon = CarIcon.ARROW, tilted: Boolean = false, turn: Int = -1): Bitmap {
    val metrics = context.resources.displayMetrics
    val size = (sizeDp * metrics.density).roundToInt().coerceAtLeast(16)
    // The car screen's density, not the phone's: MapLibre sizes the image by it
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { density = metrics.densityDpi }
    val s = size.toFloat()
    val c = s / 2f
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // The glow, round, fading out before the picture's edge
    val glow = when (look) {
        PuckLook.LAST_KNOWN -> 0f
        PuckLook.ESTIMATED -> if (glowHigh) 0.42f else 0.12f
        else -> 0.30f
    }
    if (glow > 0f) {
        val radius = s * 0.48f
        paint.shader = RadialGradient(
            c, c, radius,
            intArrayOf(withAlpha(accent, glow), withAlpha(accent, glow * 0.45f), withAlpha(accent, 0f)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(c, c, radius, paint)
        paint.shader = null
    }

    val car = carPicture(context, icon, tilted, turn)
    if (car != null) {
        // Dimmed for an estimate, grey and faint for the last known place
        val shown = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = when (look) {
                PuckLook.ESTIMATED -> 160
                PuckLook.LAST_KNOWN -> 190
                else -> 255
            }
            if (look == PuckLook.LAST_KNOWN) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        // The renders fill the square; a photo (not square) is fitted by its length, as long as the rendered cars
        val at = if (car.width == car.height) RectF(0f, 0f, s, s) else {
            val h = s * PHOTO_LENGTH
            val w = h * car.width / car.height
            RectF(c - w / 2, c - h / 2, c + w / 2, c + h / 2)
        }
        canvas.drawBitmap(car, null, at, shown)
        return bitmap
    }

    val corners = CornerPathEffect(s * 0.03f)
    val shape = if (look == PuckLook.STOPPED) dotPath(s) else arrowPath(s)
    // The shadow, centred: an offset one would turn with the car
    paint.color = 0x66000000
    paint.pathEffect = corners
    paint.maskFilter = BlurMaskFilter(s * 0.04f, BlurMaskFilter.Blur.NORMAL)
    canvas.drawPath(shape, paint)
    paint.maskFilter = null

    if (look == PuckLook.LAST_KNOWN) {
        // Hollow: a faint fill inside a grey edge, itself edged dark
        paint.color = withAlpha(grey, 0.28f)
        canvas.drawPath(shape, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = s * 0.055f
        paint.color = withAlpha(ink, 0.55f)
        canvas.drawPath(shape, paint)
        paint.strokeWidth = s * 0.032f
        paint.color = grey
        canvas.drawPath(shape, paint)
        return bitmap
    }

    val dim = if (look == PuckLook.ESTIMATED) 0.62f else 1f
    paint.color = withAlpha(accent, dim)
    canvas.drawPath(shape, paint)
    // The light: the arrow's left half, or a ring inside the dot
    val lit = withAlpha(mix(accent, 0xFFFFFFFF.toInt(), 0.45f), dim)
    if (look == PuckLook.STOPPED) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.026f
        paint.color = withAlpha(0xFFFFFFFF.toInt(), 0.85f * dim)
        canvas.drawCircle(c, c, s * DOT_R - s * 0.035f, paint)
        paint.style = Paint.Style.FILL
    } else {
        paint.color = lit
        canvas.drawPath(Path().apply {
            moveTo(s * 0.5f, s * ARROW_TIP)
            lineTo(s * (0.5f - ARROW_HALF), s * ARROW_BACK)
            lineTo(s * 0.5f, s * ARROW_NOTCH)
            close()
        }, paint)
    }

    paint.style = Paint.Style.STROKE
    paint.strokeJoin = Paint.Join.ROUND
    paint.strokeWidth = s * 0.022f
    paint.color = withAlpha(ink, 0.9f)
    if (look == PuckLook.ESTIMATED) paint.pathEffect = ComposePathEffect(DashPathEffect(floatArrayOf(s * 0.045f, s * 0.03f), 0f), corners)
    canvas.drawPath(shape, paint)
    return bitmap
}

/**
 * The 3D car's picture (rendered by scripts/render_cars.py): from straight above for a flat map, from behind at the
 * map's tilt for a tilted one; null for the arrow. The SUVs are the driver's photos of the car when the build has them;
 * the driver's own models are seen from the side the map's camera sees ([turn], from behind when not known).
 */
private fun carPicture(context: Context, icon: CarIcon, tilted: Boolean, turn: Int = -1): Bitmap? {
    ownPhotoOf(icon)?.let { black -> com.simoneluconi.betterauto.ui.vehicle.ownCarPhoto(context, black)?.let { return it } }
    ownModelOf(icon)?.let { car -> com.simoneluconi.betterauto.ui.vehicle.ownCarModelTurned(context, car, turn.coerceAtLeast(0))?.let { return it } }
    val id = when (icon) {
        CarIcon.ARROW -> return null
        CarIcon.CAR -> if (tilted) R.drawable.car_sedan_tilt else R.drawable.car_sedan_top
        CarIcon.SUV -> if (tilted) R.drawable.car_suv_tilt else R.drawable.car_suv_top
        CarIcon.SPORT, CarIcon.COUPE, CarIcon.MUSCLE, CarIcon.RACER -> if (tilted) R.drawable.car_sport_tilt else R.drawable.car_sport_top
        CarIcon.SUV_WHITE -> if (tilted) R.drawable.car_suv_white_tilt else R.drawable.car_suv_white_top
    }
    return BitmapFactory.decodeResource(context.resources, id, BitmapFactory.Options().apply { inScaled = false })
}

/** The folder of the driver's own model a look is (assets/vehicle/<folder>), null for the other looks. */
private fun ownModelOf(icon: CarIcon): String? = when (icon) {
    CarIcon.COUPE, CarIcon.MUSCLE, CarIcon.RACER -> icon.name.lowercase(java.util.Locale.ROOT)
    else -> null
}

/** Which of the driver's photos an SUV is: true the black one, false the white one; null for the other looks. */
private fun ownPhotoOf(icon: CarIcon): Boolean? = when (icon) {
    CarIcon.SUV -> true
    CarIcon.SUV_WHITE -> false
    else -> null
}

/** The share of the picture a car photo's length takes, as the rendered cars (4.7 m in 5.6 m). */
private const val PHOTO_LENGTH = 0.84f

/** The arrowhead: tip, back corners and the notch between them, centred on the picture. */
private fun arrowPath(s: Float) = Path().apply {
    moveTo(s * 0.5f, s * ARROW_TIP)
    lineTo(s * (0.5f + ARROW_HALF), s * ARROW_BACK)
    lineTo(s * 0.5f, s * ARROW_NOTCH)
    lineTo(s * (0.5f - ARROW_HALF), s * ARROW_BACK)
    close()
}

/** The standing car: a dot with a small point toward the heading (up). */
private fun dotPath(s: Float): Path {
    val c = s / 2f
    val r = s * DOT_R
    val dot = Path().apply { addCircle(c, c, r, Path.Direction.CW) }
    // The point's base meets the dot 40 degrees either side of up
    val side = r * 0.643f
    val rise = r * 0.766f
    val point = Path().apply {
        moveTo(c, c - r - s * 0.085f)
        lineTo(c + side, c - rise)
        lineTo(c - side, c - rise)
        close()
    }
    dot.op(point, Path.Op.UNION)
    return dot
}

private fun withAlpha(argb: Int, alpha: Float): Int = ((alpha.coerceIn(0f, 1f) * 255).roundToInt() shl 24) or (argb and 0xFFFFFF)

private fun mix(a: Int, b: Int, t: Float): Int {
    fun ch(shift: Int) = (((a shr shift) and 0xFF) * (1 - t) + ((b shr shift) and 0xFF) * t).roundToInt() and 0xFF
    return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

/** The arrow's proportions in its picture: tip, back corners and notch (from the top), half its width. */
private const val ARROW_TIP = 0.20f
private const val ARROW_BACK = 0.78f
private const val ARROW_NOTCH = 0.64f
private const val ARROW_HALF = 0.27f
/** How near the car a long press opens the choice of its look rather than dropping a pin. */
private const val CAR_TOUCH_DP = 48f
/** The standing car's dot: its radius in the picture. */
private const val DOT_R = 0.15f

/** A picture MapLibre stretches around a text: the corners kept, the middle stretched, the text inside the margins. */
private class StretchableImage(val bitmap: Bitmap, val stretchX: List<ImageStretches>, val stretchY: List<ImageStretches>, val content: ImageContent)

/** The road-number shield: a rounded pill of glass in [fill] with a 1.5 dp [edge], stretched around the number. */
private fun shieldBitmap(context: Context, fill: Color, edge: Color): StretchableImage {
    val metrics = context.resources.displayMetrics
    val radius = (metrics.density * SHIELD_RADIUS_DP).roundToInt().coerceAtLeast(4)
    val size = radius * 2 + 2
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { density = metrics.densityDpi }
    val canvas = Canvas(bitmap)
    val stroke = metrics.density * 1.5f
    val rect = RectF(stroke / 2f, stroke / 2f, size - stroke / 2f, size - stroke / 2f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = fill.toArgb()
    canvas.drawRoundRect(rect, radius.toFloat(), radius.toFloat(), paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = stroke
    paint.color = edge.toArgb()
    canvas.drawRoundRect(rect, radius.toFloat(), radius.toFloat(), paint)
    val r = radius.toFloat()
    val middle = listOf(ImageStretches(r, r + 2f))
    return StretchableImage(bitmap, middle, middle, ImageContent(r * 0.5f, r * 0.5f, size - r * 0.5f, size - r * 0.5f))
}

private fun addShield(context: Context, style: Style, fill: Color, edge: Color) {
    val shield = shieldBitmap(context, fill, edge)
    style.addImage(SHIELD, shield.bitmap, shield.stretchX, shield.stretchY, shield.content)
}

/**
 * A speed camera, as a sign: the same by day and night, like the real ones (a white square, an orange edge, a dark
 * camera), standing up toward the driver.
 */
private fun cameraBitmap(context: Context): Bitmap {
    val metrics = context.resources.displayMetrics
    val size = (metrics.density * CAMERA_ICON_DP).roundToInt().coerceAtLeast(12)
    // A pin as the places', bigger and in the warning's colours: a modern marker, not a road sign (the driver asked)
    return PoiIcons.camera(size, SignInk.toArgb(), WarningAmber.toArgb()).apply { density = metrics.densityDpi }
}

/**
 * The speed cameras to draw, as GeoJSON, while the cameras setting is on: those within a few kilometres of the car,
 * along the route when there is one. Worked out again only as the car crosses into another few hundred metres, the
 * route changes or the cameras are loaded; off the main thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
private fun speedCameras(context: Context): Flow<String> =
    LauncherSettings.get(context).assistCameras.flatMapLatest { on ->
        if (!on) return@flatMapLatest flowOf(EMPTY_FEATURES)
        val cell = MapLocation.fix.filterNotNull()
            .map { (it.latitude * CAMERA_CELLS).roundToInt() to (it.longitude * CAMERA_CELLS).roundToInt() }
            .distinctUntilChanged()
        val route = Navigation.state.map { nav -> nav?.let { it.route to ((it.route.cumulative.last() - it.remainingM) / CAMERA_ALONG_STEP_M).roundToInt() } }
            .distinctUntilChanged { a, b -> a?.first === b?.first && a?.second == b?.second }
        combine(CameraStore.cameras, cell, route) { cameras, _, nav -> cameras to nav }
            .mapLatest { (cameras, nav) ->
                if (cameras.isEmpty()) return@mapLatest EMPTY_FEATURES
                val fix = MapLocation.fix.value ?: return@mapLatest EMPTY_FEATURES
                withContext(Dispatchers.Default) {
                    val near = cameras.filter { distanceM(fix.latitude, fix.longitude, it.latitude, it.longitude) <= CAMERA_RADIUS_M }
                    val state = Navigation.state.value
                    val along = state?.let { it.route.cumulative.last() - it.remainingM } ?: 0.0
                    CameraStore.asGeoJson(camerasToShow(near, state?.route, along))
                }
            }
    }

/** The dropped pin, a red map marker standing on the spot, over the route and the names, under the arrow and the car; none: [pin] null. */
private fun showPin(context: Context, style: Style, pin: LatLng?) {
    val source = style.getSourceAs<GeoJsonSource>(PIN_SOURCE) ?: GeoJsonSource(PIN_SOURCE).also { s ->
        style.addSource(s)
        style.addImage(PIN_IMAGE, pinBitmap(context))
        val layer = SymbolLayer(PIN_LAYER, PIN_SOURCE).withProperties(
            PropertyFactory.iconImage(PIN_IMAGE),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
        )
        val under = style.getLayer(MANEUVER_LINE)?.id ?: style.layers.firstOrNull { it.id.startsWith(LOCATION_LAYERS) }?.id
        if (under != null) style.addLayerBelow(layer, under) else style.addLayer(layer)
    }
    source.setGeoJson(pin?.let { featureCollection(listOf("""{"type":"Feature","geometry":{"type":"Point","coordinates":[${it.longitude},${it.latitude}]}}""")) } ?: EMPTY_FEATURES)
}

/**
 * The trip's destination ([at]: latitude, longitude; null: none), the pin's red marker standing on it, under the arrow
 * and the car: dropped in with a small hop, then a ring pulsing on the ground under it until cancelled.
 */
private suspend fun showDestination(context: Context, style: Style, at: Pair<Double, Double>?) {
    val source = style.getSourceAs<GeoJsonSource>(DEST_SOURCE) ?: GeoJsonSource(DEST_SOURCE).also { s ->
        style.addSource(s)
        style.addImage(DEST_IMAGE, pinBitmap(context))
        val ring = CircleLayer(DEST_RING, DEST_SOURCE).withProperties(
            PropertyFactory.circleColor(PIN_RED),
            PropertyFactory.circleRadius(0f),
            PropertyFactory.circleOpacity(0f),
            // Lying on the ground when the map tilts
            PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
        )
        val marker = SymbolLayer(DEST_LAYER, DEST_SOURCE).withProperties(
            PropertyFactory.iconImage(DEST_IMAGE),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
        )
        val under = style.getLayer(MANEUVER_LINE)?.id ?: style.layers.firstOrNull { it.id.startsWith(LOCATION_LAYERS) }?.id
        if (under != null) {
            style.addLayerBelow(ring, under)
            style.addLayerBelow(marker, under)
        } else {
            style.addLayer(ring)
            style.addLayer(marker)
        }
    }
    source.setGeoJson(at?.let { pointGeoJson(it.first, it.second) } ?: EMPTY_FEATURES)
    if (at == null) return
    val ring = style.getLayer(DEST_RING) ?: return
    val marker = style.getLayer(DEST_LAYER) ?: return
    val start = SystemClock.uptimeMillis()
    while (true) {
        val t = SystemClock.uptimeMillis() - start
        // Landed, the marker stays put: only the ring is painted again
        if (t <= MARKER_DROP_MS + MARKER_FRAME_MS) marker.setProperties(PropertyFactory.iconTranslate(arrayOf(0f, -markerDrop(t))))
        val (radius, opacity) = markerPulse(t)
        ring.setProperties(PropertyFactory.circleRadius(radius), PropertyFactory.circleOpacity(opacity))
        delay(MARKER_FRAME_MS)
    }
}

/**
 * The rain radar, until cancelled: RainViewer's frames of the last hour (one every 10 minutes), each a raster layer
 * under the names, shown one after the other with the newest held longer, so the rain is seen moving. Read again
 * every [RAIN_REFRESH_MS]. Tiles only to zoom 7 (RainViewer's free limit), stretched closer in. No rain: clear tiles.
 */
private suspend fun showRain(style: Style) {
    var ids = emptyList<String>()
    try {
        while (true) {
            val paths = withContext(Dispatchers.IO) {
                runCatching {
                    val json = JSONObject(java.net.URL(RAIN_INDEX).readText())
                    val past = json.getJSONObject("radar").getJSONArray("past")
                    val host = json.getString("host")
                    (maxOf(0, past.length() - RAIN_FRAMES) until past.length()).map { host + past.getJSONObject(it).getString("path") }
                }.onFailure { EventLog.log("Map: rain radar unavailable ($it)") }.getOrNull()
            }
            if (paths != null) {
                ids.forEach { style.removeLayer(it); style.removeSource(it) }
                val under = style.layers.firstOrNull { it is SymbolLayer }?.id
                ids = paths.mapIndexed { n, path ->
                    val id = "$RAIN_PREFIX$n"
                    val tiles = TileSet("2.2.0", "$path/256/{z}/{x}/{y}/2/1_1.png").apply { maxZoom = 7f }
                    style.addSource(RasterSource(id, tiles, 256))
                    val layer = RasterLayer(id, id).withProperties(PropertyFactory.rasterOpacity(0f), PropertyFactory.rasterFadeDuration(0f))
                    if (under != null) style.addLayerBelow(layer, under) else style.addLayer(layer)
                    id
                }
            }
            // The loop: each frame in turn, the newest (now) held three times as long
            val until = SystemClock.uptimeMillis() + RAIN_REFRESH_MS
            while (ids.isNotEmpty() && SystemClock.uptimeMillis() < until) {
                for ((n, id) in ids.withIndex()) {
                    ids.forEach { other -> style.getLayer(other)?.setProperties(PropertyFactory.rasterOpacity(if (other == id) RAIN_OPACITY else 0f)) }
                    delay(if (n == ids.lastIndex) RAIN_FRAME_MS * 3 else RAIN_FRAME_MS)
                }
            }
            if (ids.isEmpty()) delay(RAIN_REFRESH_MS)
        }
    } finally {
        runCatching { ids.forEach { style.removeLayer(it); style.removeSource(it) } }
    }
}

/**
 * The trees' texture for parks and woods ("park_trees", "wood_trees" in the style): [trees] round crowns seen from
 * above scattered over one clear tile, each over its shadow and lit from the top left, drawn again across the tile's
 * edges so it repeats without a seam. The same scatter every time (a fixed seed).
 */
// ponytail: flat crowns, not standing trees (the tiles have no single trees, and patterns on 3D shapes blinked)
private fun treeTile(context: Context, crown: Color, trees: Int): Bitmap {
    val d = context.resources.displayMetrics.density
    // A big tile, so the eye does not find the scatter again a few trees on
    val size = (192 * d).roundToInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val random = kotlin.random.Random(trees)
    val light = androidx.compose.ui.graphics.lerp(crown, Color.White, 0.35f).toArgb()
    val dark = androidx.compose.ui.graphics.lerp(crown, Color.Black, 0.25f).toArgb()
    val around = listOf(-size, 0, size)
    repeat(trees) {
        val x = random.nextFloat() * size
        val y = random.nextFloat() * size
        val r = (5f + random.nextFloat() * 3.5f) * d
        for (ox in around) for (oy in around) {
            val cx = x + ox
            val cy = y + oy
            paint.color = android.graphics.Color.argb(46, 0, 0, 0)
            canvas.drawCircle(cx + r * 0.35f, cy + r * 0.45f, r, paint)
            paint.color = dark
            canvas.drawCircle(cx, cy, r, paint)
            paint.color = crown.toArgb()
            canvas.drawCircle(cx - r * 0.08f, cy - r * 0.1f, r * 0.86f, paint)
            paint.color = light
            canvas.drawCircle(cx - r * 0.3f, cy - r * 0.32f, r * 0.42f, paint)
        }
    }
    return bitmap
}

/**
 * One sheet of the water's light: its picture's name (the layer's too), how many swells and sparkles a tile holds, how
 * long and bright they are, and the circle it turns ([sway] pixels, negative the other way round, in [periodMs]).
 */
private class WaveSheet(val name: String, val seed: Int, val swells: Int, val sparkles: Int, val lengthDp: Float, val alpha: Int, val sway: Double, val periodMs: Double)

private val WaveSheets = listOf(
    WaveSheet("betterauto-waves", 7, swells = 26, sparkles = 10, lengthDp = 9f, alpha = 70, sway = 4.0, periodMs = 5_000.0),
    WaveSheet("betterauto-waves-far", 23, swells = 12, sparkles = 5, lengthDp = 17f, alpha = 46, sway = -6.0, periodMs = 8_000.0),
)

/**
 * The water's texture: light swells (a shallow arc each) and a few four-pointed sparkles scattered over one tile,
 * drawn again across its edges so the tile repeats without a seam. The same scatter every time (a fixed seed).
 * Dimmer by night.
 */
// ponytail: about 15 redraws a second while the map is up; a setting to turn it off if it shows on the battery
private fun waveTile(context: Context, night: Boolean, sheet: WaveSheet): Bitmap {
    val d = context.resources.displayMetrics.density
    val size = (160 * d).roundToInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    val random = kotlin.random.Random(sheet.seed)
    val dim = if (night) 0.5f else 1f
    val around = listOf(-size, 0, size)
    repeat(sheet.swells) {
        val x = random.nextFloat() * size
        val y = random.nextFloat() * size
        val half = sheet.lengthDp * (0.6f + random.nextFloat() * 0.8f) * d
        val rise = half * 0.22f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (1.2f + random.nextFloat() * 1.1f) * d
        paint.color = android.graphics.Color.argb(((sheet.alpha + random.nextInt(40)) * dim).toInt(), 255, 255, 255)
        for (ox in around) for (oy in around) {
            val path = Path()
            path.moveTo(x + ox - half, y + oy)
            path.quadTo(x + ox, y + oy - 2 * rise, x + ox + half, y + oy)
            canvas.drawPath(path, paint)
        }
    }
    repeat(sheet.sparkles) {
        val x = random.nextFloat() * size
        val y = random.nextFloat() * size
        val r = (1.6f + random.nextFloat() * 1.8f) * d
        val waist = r * 0.28f
        paint.style = Paint.Style.FILL
        paint.color = android.graphics.Color.argb(((sheet.alpha + 70) * dim).toInt(), 255, 255, 255)
        for (ox in around) for (oy in around) {
            // A four-pointed star: light caught on a ripple
            val cx = x + ox
            val cy = y + oy
            val path = Path()
            path.moveTo(cx, cy - r)
            path.lineTo(cx + waist, cy - waist)
            path.lineTo(cx + r, cy)
            path.lineTo(cx + waist, cy + waist)
            path.lineTo(cx, cy + r)
            path.lineTo(cx - waist, cy + waist)
            path.lineTo(cx - r, cy)
            path.lineTo(cx - waist, cy - waist)
            path.close()
            canvas.drawPath(path, paint)
        }
    }
    return bitmap
}

/** A modern map marker: a red drop with a white rim and a dark core, its tip on the spot over a soft shadow. */
private fun pinBitmap(context: Context): Bitmap {
    val metrics = context.resources.displayMetrics
    val d = metrics.density
    val w = 40f * d
    val h = 54f * d
    val bitmap = Bitmap.createBitmap(w.roundToInt(), h.roundToInt(), Bitmap.Config.ARGB_8888).apply { density = metrics.densityDpi }
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = w / 2
    val r = w * 0.36f
    val cy = r + 3f * d
    val tip = h - 4f * d
    // The shadow the tip stands on
    paint.color = android.graphics.Color.argb(90, 0, 0, 0)
    canvas.drawOval(RectF(cx - 7f * d, tip - 2.5f * d, cx + 7f * d, tip + 2.5f * d), paint)
    val drop = Path().apply {
        moveTo(cx, tip)
        cubicTo(cx - r * 0.3f, tip - r * 0.8f, cx - r, cy + r * 0.8f, cx - r, cy)
        arcTo(RectF(cx - r, cy - r, cx + r, cy + r), 180f, 180f)
        cubicTo(cx + r, cy + r * 0.8f, cx + r * 0.3f, tip - r * 0.8f, cx, tip)
        close()
    }
    paint.color = PIN_RED
    canvas.drawPath(drop, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2.5f * d
    paint.color = android.graphics.Color.WHITE
    canvas.drawPath(drop, paint)
    paint.style = Paint.Style.FILL
    paint.color = 0xFFA50E0E.toInt()
    canvas.drawCircle(cx, cy, r * 0.38f, paint)
    return bitmap
}

/** The speed cameras as GeoJSON points (an empty collection with none, or with the cameras setting off). */
private fun showCameras(context: Context, style: Style, geoJson: String) {
    val source = style.getSourceAs<GeoJsonSource>(CAMERA_SOURCE) ?: GeoJsonSource(CAMERA_SOURCE).also { s ->
        style.addSource(s)
        style.addImage(CAMERA_IMAGE, cameraBitmap(context))
        val layer = SymbolLayer(CAMERA_LAYER, CAMERA_SOURCE).withProperties(
            PropertyFactory.iconImage(CAMERA_IMAGE),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconSize(Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(11, 0.55f), Expression.stop(16, 1f))),
        ).apply { minZoom = CAMERA_MIN_ZOOM }
        // Over the route and the names, under the maneuver's arrow and the car
        val car = style.layers.firstOrNull { it.id.startsWith(LOCATION_LAYERS) }?.id
        val under = style.getLayer(MANEUVER_LINE)?.id ?: car
        if (under != null) style.addLayerBelow(layer, under) else style.addLayer(layer)
    }
    source.setGeoJson(geoJson)
}

private const val PUCK = "betterauto-car"
private const val PUCK_RING = "betterauto-car-accuracy"
/** The location component's source (LocationComponentConstants): the car's position as it glides. */
private const val LOCATION_SOURCE = "mapbox-location-source"
private const val RING_FILL_OPACITY = 0.12f
private const val RING_EDGE_OPACITY = 0.45f
private const val RING_EDGE_DP = 1.5f
private const val RING_TOP_ZOOM = 24
/** The ring is sized again when the car is this far north or south (degrees): the metres per pixel change with it. */
private const val RING_LAT_STEP = 1.0
/** Each half of the estimate's pulse. */
private const val PULSE_MS = 800L

/** The driver's own 3D car on the map: one picture every [TURN_STEP] degrees, [TURNS] all around. */
private const val TURN_STEP = 5f
private const val TURNS = 72
private const val TURNING_SIZE = 1.5f
private const val SHIELD_RADIUS_DP = 7f
private const val CAMERA_ICON_DP = 38f
private const val CAMERA_MIN_ZOOM = 11f
private const val MAX_FPS = 30


/** Fixes closer together than this are not drawn one by one (see the position collector). */
private const val MIN_FEED_MS = 500L
private const val RECENTER_AFTER_MS = 15_000L

/** Before the first position: Europe from afar. */
private const val NO_FIX_LAT = 45.0
private const val NO_FIX_LON = 10.0
private const val NO_FIX_ZOOM = 4.0

/**
 * The choice of the car's look on the map: the arrow or a car, each drawn as it will be, the one in use edged in the
 * accent. Over the map in the middle; a tap outside, or a choice, closes it.
 */
@Composable
fun CarIconSheet(onClose: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val settings = LauncherSettings.get(context)
    val chosen by settings.carIcon.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.shadow(8.dp, RoundedCornerShape(28.dp), clip = false).glass(RoundedCornerShape(28.dp)) { it.glass }
                .pointerInput(Unit) { detectTapGestures { } }.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CarLabel(stringResource(R.string.settings_car_icon), 21.sp, colors.text, weight = FontWeight.Bold)
            // Two rows: eight looks are too many for one across the screen
            CarIcon.entries.chunked(4).forEachIndexed { r, looks -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                looks.forEachIndexed { j, icon ->
                    val i = r * 4 + j
                    val label = stringResource(carIconLabel(icon))
                    val picture = remember(icon, colors.map.car) {
                        puckBitmap(context, 96f, PuckLook.MOVING, false, colors.map.car.toArgb(), colors.onAccent.toArgb(), colors.map.puck.toArgb(), icon, tilted = true).asImageBitmap()
                    }
                    val shape = RoundedCornerShape(24.dp)
                    Column(
                        Modifier.then(if (i == 0) Modifier.contentFocus() else Modifier)
                            .carClickable(shape, label) { settings.setCarIcon(icon); onClose() }
                            .background(colors.surface2, shape)
                            .border(2.dp, if (icon == chosen) colors.accent else Color.Transparent, shape)
                            .padding(horizontal = 22.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Image(picture, null, Modifier.size(96.dp))
                        CarLabel(label, 19.sp, colors.text, weight = FontWeight.Bold)
                    }
                }
            } }
        }
    }
}

package com.simoneluconi.betterauto.ui.map

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.delay
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.map.roads.LimitGuess
import com.simoneluconi.betterauto.map.roads.RoadInfo
import com.simoneluconi.betterauto.settings.LauncherSettings

/**
 * The home's map, as Android Auto's: one map under the whole home (drawn by `LauncherRoot`), the rail, the status bar
 * and the widgets floating over it. The map widget is a window onto it: the car is framed in the window.
 */
object HomeMap {
    /** The map widget's bounds in the root (px), null when none is on screen. */
    var window by mutableStateOf<Rect?>(null)
}

/** The map under the whole home screen: no gestures, the car framed in the map widget's window ([HomeMap]). */
@Composable
fun HomeMapBackground(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val orientation by settings.mapOrientation.collectAsStateWithLifecycle()
    val zoom by settings.mapZoom.collectAsStateWithLifecycle()
    val autoZoom by settings.mapAutoZoom.collectAsStateWithLifecycle()
    // A step farther than the Map section: the window is smaller
    val state = remember { CarMapState(zoom.level - 1, tilt = WIDGET_TILT) }
    LaunchedEffect(zoom) { state.setDefaultZoom(zoom.level - 1) }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val window = HomeMap.window
    LaunchedEffect(window, bounds) {
        val map = bounds ?: return@LaunchedEffect
        // After the widgets' glide, not at each of its frames
        delay(WINDOW_SETTLE_MS)
        // ponytail: no map widget on screen frames the car on the whole screen, under the widgets
        val w = window ?: map
        state.setInset((w.left - map.left).toDouble(), (w.top - map.top).toDouble(), (map.right - w.right).toDouble(), (map.bottom - w.bottom).toDouble())
    }
    Box(modifier.onGloballyPositioned { bounds = it.boundsInRoot() }) {
        CarMap(state, orientation, interactive = false, Modifier.fillMaxSize(), corner = 0.dp, arrow = 50.dp, autoZoom = autoZoom)
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
    }
}

/**
 * The home's map widget: a window onto [HomeMapBackground], with the road's status and the speed limit. It takes no
 * gestures of its own: a tap on it is a tap on the widget (made main), a double tap opens the Map section (`WidgetArea`).
 */
@Composable
fun MapWidget(settings: LauncherSettings, modifier: Modifier = Modifier) {
    val showLimit by settings.showSpeedLimit.collectAsStateWithLifecycle()
    val unknownLimit by settings.unknownLimit.collectAsStateWithLifecycle()
    val fixedLimit by settings.fixedLimit.collectAsStateWithLifecycle()
    val limit = LimitGuess.limit(RoadInfo.state.collectAsStateWithLifecycle().value, unknownLimit, fixedLimit.kmh)
    var mine by remember { mutableStateOf<Rect?>(null) }
    // Only its own: a widget fading out must not take the window from the one fading in
    DisposableEffect(Unit) { onDispose { if (HomeMap.window == mine) HomeMap.window = null } }
    Box(
        modifier
            .onGloballyPositioned { coordinates -> coordinates.boundsInRoot().let { mine = it; HomeMap.window = it } },
    ) {
        // Over the map, so a tap (and a double tap) reaches the widget
        Box(Modifier.matchParentSize().pointerInput(Unit) {})
        MapStatus(Modifier.align(Alignment.TopStart).padding(14.dp), compact = true)
        MapAttribution(Modifier.align(Alignment.BottomStart).padding(10.dp))
        if (showLimit && limit != null) SpeedLimitSign(limit, 60.dp, Modifier.align(Alignment.BottomEnd).padding(14.dp))
    }
}

private const val WIDGET_TILT = 30.0
private const val WINDOW_SETTLE_MS = 450L

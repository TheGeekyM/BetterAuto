package com.simoneluconi.betterauto.ui.map

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.cameras.CameraAhead
import com.simoneluconi.betterauto.map.cameras.CameraWatch
import com.simoneluconi.betterauto.map.hazards.HazardKind
import com.simoneluconi.betterauto.map.hazards.HazardWatch
import com.simoneluconi.betterauto.map.roads.SpeedLimit
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.SignRed
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import kotlinx.coroutines.delay

/** The map's road alerts, worked out apart from the drawing. Pure, so it is tested. */
object RoadAlerts {
    enum class Shown { HAZARD, CAMERA }

    /** One alert at a time: the nearer of a marked hazard and a speed camera ahead (metres), the hazard on a tie. */
    fun pick(hazardM: Double?, cameraM: Double?): Shown? = when {
        hazardM == null -> if (cameraM == null) null else Shown.CAMERA
        cameraM == null || hazardM <= cameraM -> Shown.HAZARD
        else -> Shown.CAMERA
    }

    /** Over the camera's limit at all (no margin: the camera has none to give): its alert flashes red. */
    fun overCamera(speedKmh: Double?, limitKmh: Int?): Boolean =
        speedKmh != null && limitKmh != null && limitKmh > 0 && speedKmh > limitKmh
}

/**
 * A marked bump or pothole ahead ([HazardWatch.ahead]): an amber pill that pops in and flashes, its glyph, what it is
 * and how far, until the car is over it. The voice says it once; this stays while it is ahead. A speed camera nearer
 * takes the place ([CameraAlert]): one alert at a time.
 */
@Composable
fun HazardAlert(modifier: Modifier = Modifier) {
    val ahead by HazardWatch.ahead.collectAsStateWithLifecycle()
    val camera by CameraWatch.ahead.collectAsStateWithLifecycle()
    // The last one, drawn while it leaves
    val last = remember { arrayOfNulls<Pair<HazardKind, Double>>(1) }
    val shown = ahead?.takeIf { RoadAlerts.pick(it.second, camera?.distanceM) == RoadAlerts.Shown.HAZARD }
    shown?.let { last[0] = it }
    AnimatedVisibility(shown != null, modifier, enter = scaleIn(tween(250)) + fadeIn(), exit = scaleOut(tween(250)) + fadeOut()) {
        val (kind, metres) = shown ?: last[0] ?: return@AnimatedVisibility
        val units = rememberUnits()
        // Closer: faster
        AlertPill(WarningAmber, fast = metres < 80) {
            Box(Modifier.size(48.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.RoadHazard, AlertInk, Modifier.size(30.dp))
            }
            val name = stringResource(
                when (kind) {
                    HazardKind.BUMP -> R.string.hazard_bump
                    HazardKind.POTHOLE -> R.string.hazard_pothole
                    HazardKind.OTHER -> R.string.hazard_other
                },
            )
            CarLabel(name, 24.sp, AlertInk, weight = FontWeight.ExtraBold, maxLines = 1)
            CarLabel(distanceText(metres, units), 24.sp, AlertInk, weight = FontWeight.ExtraBold, tabularNumbers = true)
        }
    }
}

/**
 * A speed camera ahead ([CameraWatch.ahead]), in the hazard alert's place when it is the nearer: the camera's glyph,
 * its limit as the road sign (when known) and the distance counting down; amber, flashing red while the car is over
 * the camera's limit.
 */
@Composable
fun CameraAlert(modifier: Modifier = Modifier) {
    val camera by CameraWatch.ahead.collectAsStateWithLifecycle()
    val hazard by HazardWatch.ahead.collectAsStateWithLifecycle()
    val last = remember { arrayOfNulls<CameraAhead>(1) }
    val shown = camera?.takeIf { RoadAlerts.pick(hazard?.second, it.distanceM) == RoadAlerts.Shown.CAMERA }
    shown?.let { last[0] = it }
    AnimatedVisibility(shown != null, modifier, enter = scaleIn(tween(250)) + fadeIn(), exit = scaleOut(tween(250)) + fadeOut()) {
        val ahead = shown ?: last[0] ?: return@AnimatedVisibility
        val units = rememberUnits()
        val speed by produceState(currentKmh()) {
            while (true) {
                value = currentKmh()
                delay(500)
            }
        }
        val over = RoadAlerts.overCamera(speed, ahead.limitKmh)
        val ink = if (over) Color.White else AlertInk
        AlertPill(if (over) SignRed else WarningAmber, fast = over || ahead.distanceM < 150) {
            Box(Modifier.size(48.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.SpeedCamera, AlertInk, Modifier.size(30.dp))
            }
            ahead.limitKmh?.takeIf { it > 0 }?.let { SpeedLimitSign(SpeedLimit(it, mph = false), 48.dp, over = over) }
            CarLabel(distanceText(ahead.distanceM, units), 24.sp, ink, weight = FontWeight.ExtraBold, tabularNumbers = true)
        }
    }
}

/** The alerts' flashing pill in [fill], its white edge glowing; [fast] flashes twice as fast. */
@Composable
private fun AlertPill(fill: Color, fast: Boolean, content: @Composable RowScope.() -> Unit) {
    val flash = rememberInfiniteTransition(label = "alert")
    val period = if (fast) 260 else 520
    val glow by flash.animateFloat(0.35f, 1f, infiniteRepeatable(tween(period, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .graphicsLayer { scaleX = 0.97f + 0.03f * glow; scaleY = scaleX }
            .shadow((6 + 10 * glow).dp, shape, ambientColor = fill, spotColor = fill)
            .background(fill.copy(alpha = 0.75f + 0.25f * glow), shape)
            .border(3.dp, Color.White.copy(alpha = glow), shape)
            .padding(start = 8.dp, end = 22.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Dark ink on the amber pill and in the white discs: fixed, the pill is the same by day and night. */
private val AlertInk = Color(0xFF1C1C1C)

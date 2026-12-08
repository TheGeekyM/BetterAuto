package com.simoneluconi.betterauto.ui.map

import android.os.SystemClock
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.car.VehicleData
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.MapSource
import com.simoneluconi.betterauto.map.cameras.CameraWatch
import com.simoneluconi.betterauto.map.roads.LimitGuess
import com.simoneluconi.betterauto.map.roads.RoadState
import com.simoneluconi.betterauto.map.roads.SpeedLimit
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * What the speed panel on the map shows, worked out apart from the drawing. Pure, so it is tested.
 */
object SpeedReadout {
    /** Over by more than this for the number to turn amber: the same margin as the speed chime's. */
    const val MARGIN_KMH = 5.0

    /**
     * The limit to show: the road's where the map data states it, else the one of a speed camera just ahead, else the
     * road's guessed one ([road] with [SpeedLimit.guessed], from [LimitGuess]).
     */
    fun limit(road: SpeedLimit?, cameraKmh: Int?): SpeedLimit? =
        road?.takeIf { !it.guessed } ?: cameraKmh?.takeIf { it > 0 }?.let { SpeedLimit(it, mph = false) } ?: road

    fun over(speedKmh: Double?, limit: SpeedLimit?): Boolean =
        speedKmh != null && limit != null && limit.value > 0 && speedKmh > limit.kmh + MARGIN_KMH

    /** The number as shown, in the driver's units. */
    fun shown(speedKmh: Double, imperial: Boolean): Int =
        (if (imperial) speedKmh / KM_PER_MILE else speedKmh).roundToInt().coerceAtLeast(0)

    private const val KM_PER_MILE = 1.609344
}

/**
 * The car's speed and the limit beside it, at the map's bottom left, as on a factory navigation screen: the speed
 * (the car's own while fresh, else the GPS's; nothing while only estimated) in a glass tile that turns amber over the
 * limit, the limit's sign pulsing meanwhile. The limit is the road's where the map data states it, else a speed
 * camera's just ahead ([CameraWatch]), else the guess the setting asks for ([LimitGuess], its sign marked as a guess).
 * Updated twice a second, in this leaf only.
 */
@Composable
fun SpeedAndLimit(road: RoadState?, showSpeed: Boolean, showLimit: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val settings = LauncherSettings.get(LocalContext.current)
    val unknown by settings.unknownLimit.collectAsStateWithLifecycle()
    val fixed by settings.fixedLimit.collectAsStateWithLifecycle()
    val roadLimit = LimitGuess.limit(road, unknown, fixed.kmh)
    val camera by CameraWatch.ahead.collectAsStateWithLifecycle()
    val speed by produceState<Double?>(null) {
        while (true) {
            value = currentKmh()
            delay(500)
        }
    }
    val limit = if (showLimit) SpeedReadout.limit(roadLimit, camera?.limitKmh) else null
    val over = SpeedReadout.over(speed, limit)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val kmh = speed
        if (showSpeed && kmh != null) {
            val shape = RoundedCornerShape(26.dp)
            Box(
                Modifier
                    .size(84.dp)
                    .shadow(6.dp, shape, clip = false)
                    .glass(shape) { it.glass }
                    .then(if (over) Modifier.border(3.dp, WarningAmber, shape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CarLabel(
                        SpeedReadout.shown(kmh, units.imperial).toString(), 34.sp, if (over) WarningAmber else colors.text,
                        weight = FontWeight.ExtraBold, tabularNumbers = true, shrinkToFit = true,
                    )
                    CarLabel(if (units.imperial) "mph" else "km/h", 14.sp, colors.text2, weight = FontWeight.Bold)
                }
            }
        }
        limit?.let { SpeedLimitSign(it, 84.dp, over = over) }
    }
}

/** The car's speed while fresh, else the GPS's; null when neither is known (an estimated position says nothing). */
internal fun currentKmh(): Double? {
    VehicleData.snapshot.value.speed?.takeIf { System.currentTimeMillis() - it.at < FRESH_MS }?.let { return it.value.kmh }
    val fix = MapLocation.fix.value ?: return null
    if (fix.source == MapSource.ESTIMATED || SystemClock.elapsedRealtime() - fix.at > FRESH_MS) return null
    return fix.speedMs?.let { it * 3.6 }
}

private const val FRESH_MS = 3_000L

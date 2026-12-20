package com.simoneluconi.betterauto.ui.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.assist.CabinKeeper
import com.simoneluconi.betterauto.car.CarControl
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.launcher.carZone
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.theme.glassKey
import com.simoneluconi.betterauto.ui.vehicle.rememberUnits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * The car's climate and volume on the home, through our head unit ([CarControl]): what it last said, read when the
 * home opens and after each press (no polling: every request is logged). Nothing without our head unit.
 */
object CarDock {
    /** The climate as `hvac.state` gives it; null fields: the car didn't say. */
    data class Hvac(
        val power: Boolean? = null, val ac: Boolean? = null, val auto: Boolean? = null, val tempC: Double? = null,
        val fan: Int? = null, val recirc: Boolean? = null, val defrost: Boolean? = null,
    )

    val hvac = MutableStateFlow<Hvac?>(null)
    /** The head unit's media volume as its last reply said: level to max. */
    val volume = MutableStateFlow<Pair<Int, Int>?>(null)

    fun parse(json: JSONObject): Hvac {
        fun bool(key: String) = if (json.has(key)) json.optBoolean(key) else null
        return Hvac(
            bool("power"), bool("ac"), bool("auto"),
            json.optDouble("temp").takeUnless { it.isNaN() },
            json.optInt("fan", -1).takeIf { it >= 0 },
            bool("recirc"), bool("defrost"),
        )
    }

    suspend fun refresh() {
        CarControl.request("hvac.state")?.takeIf { it.optBoolean("ok") }?.let { hvac.value = parse(it) }
    }

    suspend fun send(op: String, fields: JSONObject.() -> Unit) {
        CarControl.request(op, fields)
        refresh()
    }

    suspend fun volume(dir: String): Boolean {
        val reply = CarControl.request("volume") { put("dir", dir) }?.takeIf { it.optBoolean("ok") } ?: return false
        volume.value = reply.optInt("level") to reply.optInt("max").coerceAtLeast(1)
        return true
    }

    /**
     * The volume to [share] of its range (a tap on the bar). The car only steps it, so: step after step toward it,
     * each reply saying where it is; a first step up tells the range when it is not known yet.
     */
    // ponytail: one request per step (up to the car's max, ~30), a "volume.set" on the head unit if that is too slow
    suspend fun volumeTo(share: Float) {
        if (volume.value == null && !volume("up")) return
        repeat(MAX_STEPS) {
            val (level, max) = volume.value ?: return
            val target = stepsTo(share, max)
            if (level == target) return
            if (!volume(if (target > level) "up" else "down")) return
        }
    }

    /** The level [share] of the way along a bar of [max] steps. */
    fun stepsTo(share: Float, max: Int): Int = (share.coerceIn(0f, 1f) * max).roundToInt()

    private const val MAX_STEPS = 100
}

private val DockShape = RoundedCornerShape(28.dp)
private val KeyShape = RoundedCornerShape(16.dp)

/** The climate along the bottom: temperature down/up, A/C, Auto, the fan's level, recirculation, front defrost. */
@Composable
fun ClimateStrip(modifier: Modifier = Modifier, enabled: Boolean = true) = Unavailable(modifier, enabled) { ClimateStripContent(it) }

@Composable
private fun ClimateStripContent(modifier: Modifier) {
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val state by CarDock.hvac.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { CarDock.refresh() }
    val hvac = state ?: CarDock.Hvac()
    fun send(op: String, fields: JSONObject.() -> Unit) { scope.launch { CarDock.send(op, fields) } }
    Row(
        modifier.carZone().glass(DockShape).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconKey(CarIcons.Down, stringResource(R.string.climate_colder)) { send("hvac.temp") { put("delta", -1) } }
        CarLabel(hvac.tempC?.let { units.temperature(it) } ?: "--", 24.sp, colors.text, weight = FontWeight.Bold, tabularNumbers = true)
        IconKey(CarIcons.Up, stringResource(R.string.climate_warmer)) { send("hvac.temp") { put("delta", 1) } }
        Divider()
        TextKey(stringResource(R.string.climate_ac), hvac.ac == true) { send("hvac.ac") { put("on", hvac.ac != true) } }
        TextKey(stringResource(R.string.climate_auto), hvac.auto == true) { send("hvac.auto") { put("on", hvac.auto != true) } }
        Divider()
        IconKey(CarIcons.Minus, stringResource(R.string.climate_fan_down)) { send("hvac.fan") { put("delta", -1) } }
        CarIcon(CarIcons.Fan, colors.text2, Modifier.size(24.dp))
        FanBars(hvac.fan ?: 0)
        IconKey(CarIcons.Plus, stringResource(R.string.climate_fan_up)) { send("hvac.fan") { put("delta", 1) } }
        Divider()
        IconKey(CarIcons.Recirculate, stringResource(R.string.climate_recirc), hvac.recirc == true) { send("hvac.recirc") { put("on", hvac.recirc != true) } }
        IconKey(CarIcons.Defrost, stringResource(R.string.climate_defrost), hvac.defrost == true) { send("hvac.defrost") { put("on", hvac.defrost != true) } }
    }
}

/** Two tiles beside the radio: the climate's mode and temperature (a press turns Auto), and recirculation. */
@Composable
fun ClimateTiles(modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    val units = rememberUnits()
    val state by CarDock.hvac.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val hvac = state ?: CarDock.Hvac()
    Column(modifier.carZone().glass(DockShape).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val mode = stringResource(if (hvac.auto == true) R.string.climate_ac_auto else R.string.climate_ac)
        Tile(CarIcons.Fan, mode, hvac.tempC?.let { units.temperature(it) }, hvac.auto == true, Modifier.weight(1f)) {
            scope.launch { CarDock.send("hvac.auto") { put("on", hvac.auto != true) } }
        }
        // The keeper ([CabinKeeper]) on or off: on again at the default (Smart)
        // ponytail: the fixed temperatures are in the settings, not on the tile
        val settings = LauncherSettings.get(LocalContext.current)
        val keep by settings.keepCabin.collectAsStateWithLifecycle()
        val kept by CabinKeeper.target.collectAsStateWithLifecycle()
        val smart = keep == LauncherSettings.KEEP_CABIN_SMART
        val degrees = (kept ?: keep.takeIf { it > 0 })?.let { units.temperature(it.toDouble(), decimals = 0) }
        Tile(
            if (smart) CarIcons.Sparkle else CarIcons.Thermometer,
            stringResource(if (keep == 0) R.string.climate_keep_off else if (smart) R.string.climate_keep_smart else R.string.climate_keep),
            degrees.takeIf { keep != 0 }, keep != 0, Modifier.weight(1f),
        ) { settings.setKeepCabin(if (keep != 0) 0 else LauncherSettings.KEEP_CABIN_DEFAULT) }
    }
}

/** The head unit's volume: down, the level, up (the car steps it; there is no level to drag to). */
@Composable
fun VolumeStrip(modifier: Modifier = Modifier, enabled: Boolean = true) = Unavailable(modifier, enabled) { VolumeStripContent(it) }

@Composable
private fun VolumeStripContent(modifier: Modifier) {
    val colors = LocalCarColors.current
    val volume by CarDock.volume.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Row(
        modifier.carZone().glass(DockShape).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarIcon(CarIcons.Speaker, colors.text, Modifier.size(26.dp))
        IconKey(CarIcons.Minus, stringResource(R.string.volume_down)) { scope.launch { CarDock.volume("down") } }
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth()) {
                CarLabel(stringResource(R.string.volume_title), 13.sp, colors.text2, Modifier.weight(1f))
                volume?.let { CarLabel(it.first.toString(), 13.sp, colors.text2, tabularNumbers = true) }
            }
            val share = volume?.let { it.first.toFloat() / it.second } ?: 0f
            // A tap anywhere along it sets the volume there; a tall band to hit, the line drawn thin in it
            Box(
                Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) {
                    detectTapGestures { at -> scope.launch { CarDock.volumeTo(at.x / size.width) } }
                },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(colors.line)) {
                    Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(colors.accent))
                }
            }
        }
        IconKey(CarIcons.Plus, stringResource(R.string.volume_up)) { scope.launch { CarDock.volume("up") } }
    }
}

/**
 * [content] as it is when [enabled]; otherwise faded, out of the knob's way and of the finger's (a touch lands on the
 * cover over it), "Connect to the car" over it: the strip keeps its place on the home without the car.
 */
@Composable
private fun Unavailable(modifier: Modifier, enabled: Boolean, content: @Composable (Modifier) -> Unit) {
    if (enabled) return content(modifier)
    val colors = LocalCarColors.current
    // The glass stays whole over the map; only the buttons on it fade, the words on a pill of their own
    Box(modifier.glass(DockShape), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().alpha(DIMMED).focusProperties { canFocus = false; onEnter = { cancelFocusChange() } }) {
            content(Modifier.fillMaxSize())
        }
        // Takes the touches the faded buttons would have had
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
        CarLabel(
            stringResource(R.string.dock_connect_car), 17.sp, colors.text,
            Modifier.glass(CircleShape) { it.glass }.padding(horizontal = 18.dp, vertical = 8.dp), weight = FontWeight.Bold,
        )
    }
}

private const val DIMMED = 0.25f

@Composable
private fun Tile(icon: ImageVector, title: String, value: String?, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    Row(
        modifier.fillMaxWidth().carClickable(KeyShape, title, onClick = onClick).glassKey(KeyShape, if (active) colors.accent else null).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarIcon(icon, if (active) colors.accent else colors.text, Modifier.size(30.dp))
        Column {
            CarLabel(title, if (value == null) 20.sp else 15.sp, if (value == null) colors.text else colors.text2)
            value?.let { CarLabel(it, 22.sp, colors.text, weight = FontWeight.Bold, tabularNumbers = true) }
        }
    }
}

@Composable
private fun IconKey(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    Box(
        Modifier.carClickable(KeyShape, label, onClick = onClick).glassKey(KeyShape, if (active) colors.accent else null).size(48.dp),
        contentAlignment = Alignment.Center,
    ) { CarIcon(icon, if (active) colors.accent else colors.text, Modifier.size(24.dp)) }
}

@Composable
private fun TextKey(text: String, active: Boolean, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    Box(
        Modifier.carClickable(KeyShape, text, onClick = onClick).glassKey(KeyShape, if (active) colors.accent else null)
            .height(48.dp).widthIn(min = 64.dp).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { CarLabel(text, 17.sp, if (active) colors.accent else colors.text, weight = FontWeight.Bold) }
}

/** The fan's level as rising bars, lit up to [level] of [FAN_BARS]. */
@Composable
private fun FanBars(level: Int) {
    val colors = LocalCarColors.current
    Row(Modifier.height(24.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
        for (i in 1..FAN_BARS) {
            Box(Modifier.width(5.dp).fillMaxHeight(0.3f + 0.7f * i / FAN_BARS).clip(RoundedCornerShape(2.dp)).background(if (i <= level) colors.accent else colors.line))
        }
    }
}

@Composable
private fun RowScope.Divider() {
    Spacer(Modifier.width(1.dp).fillMaxHeight(0.5f).background(LocalCarColors.current.line))
}

private const val FAN_BARS = 7

package com.simoneluconi.betterauto.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.MapLocation
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.hazards.HazardJson
import com.simoneluconi.betterauto.map.hazards.HazardKind
import com.simoneluconi.betterauto.map.hazards.HazardStore
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.SignInk
import com.simoneluconi.betterauto.ui.theme.SignWhite
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import kotlin.math.roundToInt

/**
 * The map's "report" choice: a bump, a pothole, or nothing. Over the map like the trip choice, the knob on its first
 * answer, Back or a tap outside to close; gone by itself after a while (a choice nobody makes while driving).
 * [onPick] gets the kind; the screen says "saved" briefly afterwards.
 */
@Composable
internal fun HazardChoice(onPick: (HazardKind) -> Unit, onCancel: () -> Unit) {
    val colors = LocalCarColors.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { first.requestFocus() }
        delay(CHOICE_TIMEOUT_MS)
        onCancel()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.bg.copy(alpha = 0.35f))
            .pointerInput(Unit) { detectTapGestures { onCancel() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(18.dp)
                .widthIn(max = 520.dp)
                .shadow(10.dp, RoundedCornerShape(28.dp))
                .glass(RoundedCornerShape(28.dp)) { it.glass }
                .clip(RoundedCornerShape(28.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .navOverlay(first, onCancel)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CarLabel(stringResource(R.string.hazard_choice_title), 26.sp, colors.text, weight = FontWeight.ExtraBold, maxLines = 2, shrinkToFit = true)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KindPill(CarIcons.Bump, stringResource(R.string.hazard_bump), Modifier.weight(1f).focusRequester(first)) { onPick(HazardKind.BUMP) }
                KindPill(CarIcons.Pothole, stringResource(R.string.hazard_pothole), Modifier.weight(1f)) { onPick(HazardKind.POTHOLE) }
            }
            KindPill(null, stringResource(R.string.voice_call_cancel), Modifier.fillMaxWidth(), onCancel)
        }
    }
}

/** One answer: filled where the knob is (the fill never says "selected" elsewhere). */
@Composable
private fun KindPill(icon: ImageVector?, label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .carClickable(shape, label, onClick = onClick)
            .background(if (focused) colors.accent else colors.surface2, shape)
            .height(if (icon != null) 72.dp else 56.dp)
            .padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { CarIcon(it, if (focused) colors.onAccent else colors.text, Modifier.size(32.dp)) }
        CarLabel(label, 20.sp, if (focused) colors.onAccent else colors.text, weight = FontWeight.ExtraBold, maxLines = 1, shrinkToFit = true)
    }
}

/** "Saved 👍" for a moment over the map, after a report by the button. */
@Composable
internal fun HazardSaved(shown: Boolean, text: String, modifier: Modifier = Modifier) {
    val colors = LocalCarColors.current
    AnimatedVisibility(visible = shown, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        CarLabel(
            text, 20.sp, colors.text, weight = FontWeight.Bold, maxLines = 1,
            modifier = Modifier
                .glass(RoundedCornerShape(50)) { it.glass }
                .clip(RoundedCornerShape(50))
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

/**
 * The hazards to draw, as GeoJSON, while either hazard setting is on: those within a few kilometres of the car.
 * Worked out again only as the car crosses into another few hundred metres or the hazards change; off the main thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun hazardFeatures(context: Context): Flow<String> {
    val settings = LauncherSettings.get(context)
    return combine(settings.hazardReports, settings.hazardWarnings) { r, w -> r || w }.distinctUntilChanged().flatMapLatest { on ->
        if (!on) return@flatMapLatest flowOf(NO_HAZARDS)
        HazardStore.init(context)
        val cell = MapLocation.fix.filterNotNull()
            .map { (it.latitude * HAZARD_CELLS).roundToInt() to (it.longitude * HAZARD_CELLS).roundToInt() }
            .distinctUntilChanged()
        combine(HazardStore.hazards, cell) { hazards, _ -> hazards }
            .mapLatest { hazards ->
                val fix = MapLocation.fix.value ?: return@mapLatest NO_HAZARDS
                if (hazards.isEmpty()) return@mapLatest NO_HAZARDS
                withContext(Dispatchers.Default) {
                    val near = hazards.filter { distanceM(fix.latitude, fix.longitude, it.latitude, it.longitude) <= HAZARD_RADIUS_M }
                    HazardJson.geoJson(near, ::hazardImage)
                }
            }
    }
}

/** The hazards as small signs over the roads, under the maneuver's arrow and the car ([under], when there). */
internal fun showHazards(context: Context, style: Style, geoJson: String, under: String?) {
    val source = style.getSourceAs<GeoJsonSource>(HAZARD_SOURCE) ?: GeoJsonSource(HAZARD_SOURCE).also { s ->
        style.addSource(s)
        for (kind in HazardKind.entries) style.addImage(hazardImage(kind), hazardBitmap(context, kind))
        val layer = SymbolLayer(HAZARD_LAYER, HAZARD_SOURCE).withProperties(
            PropertyFactory.iconImage(Expression.get("icon")),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
            PropertyFactory.iconSize(Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(13, 0.6f), Expression.stop(17, 1f))),
        ).apply { minZoom = HAZARD_MIN_ZOOM }
        if (under != null) style.addLayerBelow(layer, under) else style.addLayer(layer)
    }
    source.setGeoJson(geoJson)
}

private fun hazardImage(kind: HazardKind) = "betterauto-hazard-${kind.key}"

/**
 * A hazard as a small warning sign, the same by day and night like a real one: a white triangle edged orange, the
 * bump (a hump on the road) or the pothole (a dark broken hole) in ink. Our own drawing.
 */
private fun hazardBitmap(context: Context, kind: HazardKind): Bitmap {
    val metrics = context.resources.displayMetrics
    val size = (metrics.density * HAZARD_ICON_DP).roundToInt().coerceAtLeast(12)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { density = metrics.densityDpi }
    val s = size.toFloat()
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.strokeJoin = Paint.Join.ROUND
    paint.strokeCap = Paint.Cap.ROUND
    val triangle = Path().apply {
        moveTo(s * 0.5f, s * 0.08f)
        lineTo(s * 0.94f, s * 0.88f)
        lineTo(s * 0.06f, s * 0.88f)
        close()
    }
    paint.style = Paint.Style.FILL
    paint.color = SignWhite.toArgb()
    canvas.drawPath(triangle, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = s * 0.09f
    paint.color = WarningAmber.toArgb()
    canvas.drawPath(triangle, paint)
    paint.color = SignInk.toArgb()
    when (kind) {
        HazardKind.BUMP -> {
            // The road, with the hump rising out of it
            paint.strokeWidth = s * 0.07f
            canvas.drawPath(Path().apply {
                moveTo(s * 0.22f, s * 0.74f)
                lineTo(s * 0.34f, s * 0.74f)
                cubicTo(s * 0.40f, s * 0.50f, s * 0.60f, s * 0.50f, s * 0.66f, s * 0.74f)
                lineTo(s * 0.78f, s * 0.74f)
            }, paint)
        }
        HazardKind.POTHOLE -> {
            paint.strokeWidth = s * 0.05f
            canvas.drawLine(s * 0.22f, s * 0.76f, s * 0.78f, s * 0.76f, paint)
            // The hole: dark, with a ragged rim
            paint.style = Paint.Style.FILL
            canvas.drawPath(Path().apply {
                moveTo(s * 0.30f, s * 0.64f)
                lineTo(s * 0.36f, s * 0.55f)
                lineTo(s * 0.43f, s * 0.59f)
                lineTo(s * 0.50f, s * 0.51f)
                lineTo(s * 0.57f, s * 0.58f)
                lineTo(s * 0.64f, s * 0.54f)
                lineTo(s * 0.70f, s * 0.64f)
                quadTo(s * 0.50f, s * 0.72f, s * 0.30f, s * 0.64f)
                close()
            }, paint)
        }
        HazardKind.OTHER -> {
            // "!"
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(s * 0.455f, s * 0.36f, s * 0.545f, s * 0.64f, s * 0.04f, s * 0.04f, paint)
            canvas.drawCircle(s * 0.5f, s * 0.74f, s * 0.05f, paint)
        }
    }
    return bitmap
}

private const val HAZARD_SOURCE = "betterauto-hazards"
private const val HAZARD_LAYER = "betterauto-hazards"
private const val HAZARD_ICON_DP = 30f
private const val HAZARD_MIN_ZOOM = 13f
private const val HAZARD_RADIUS_M = 3_000.0
private const val HAZARD_CELLS = 400.0
private const val CHOICE_TIMEOUT_MS = 12_000L
private const val NO_HAZARDS = """{"type":"FeatureCollection","features":[]}"""

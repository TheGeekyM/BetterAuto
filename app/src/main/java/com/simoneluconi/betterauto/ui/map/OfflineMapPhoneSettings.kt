package com.simoneluconi.betterauto.ui.map

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.Chip
import com.simoneluconi.betterauto.PhoneSwitchLine
import com.simoneluconi.betterauto.PillButton
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.OfflineArea
import com.simoneluconi.betterauto.map.OfflineMap
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import kotlinx.coroutines.launch
import java.text.NumberFormat

/**
 * Phone-only, inside its settings section: the map of Egypt kept for driving with no network ([OfflineMap]). Each
 * area with its size before downloading, then its progress; Wi-Fi only; delete.
 */
@Composable
fun OfflineMapPhoneSettings() {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    LaunchedEffect(Unit) { OfflineMap.init(context) }
    val regions by OfflineMap.regions.collectAsStateWithLifecycle()
    val wifiOnly by OfflineMap.wifiOnly.collectAsStateWithLifecycle()

    PhoneSwitchLine(stringResource(R.string.offline_map_wifi_only), stringResource(R.string.offline_map_wifi_only_desc), wifiOnly) {
        OfflineMap.setWifiOnly(context, !wifiOnly)
    }
    for (area in OfflineArea.entries) AreaCard(area, regions.firstOrNull { it.area == area })
    // Areas of an older build, or whose name was lost: still deletable
    regions.filter { it.area == null }.forEach { AreaCard(null, it) }
    OfflineMap.pinnedTiles(context)?.let(OfflineMap::versionDate)?.let {
        CarLabel(stringResource(R.string.offline_map_version, it), 14.sp, colors.text2, maxLines = 3)
    }
    CarLabel(stringResource(R.string.offline_map_note), 14.sp, colors.text2, maxLines = 6)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AreaCard(area: OfflineArea?, region: OfflineMap.Region?) {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var zoom by rememberSaveable(area) { mutableStateOf(area?.defaultMaxZoom ?: 0) }
    var problem by remember { mutableStateOf<Int?>(null) }
    var starting by remember { mutableStateOf(false) }
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CarLabel(
            stringResource(when (area) { OfflineArea.EGYPT -> R.string.offline_map_egypt; OfflineArea.CAIRO_GIZA -> R.string.offline_map_cairo; null -> R.string.offline_map_other }),
            16.sp, colors.text, weight = FontWeight.Bold,
        )
        if (region == null && area != null) {
            CarLabel(
                stringResource(if (area == OfflineArea.EGYPT) R.string.offline_map_egypt_desc else R.string.offline_map_cairo_desc),
                14.sp, colors.text2, maxLines = 3,
            )
            if (area.zoomChoices.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    area.zoomChoices.forEach { z -> Chip(stringResource(R.string.offline_map_zoom, z), z == zoom) { zoom = z } }
                }
            }
            CarLabel(
                stringResource(R.string.offline_map_estimate, NumberFormat.getIntegerInstance().format(area.tiles(zoom)), size(area.estimatedBytes(zoom))),
                14.sp, colors.text, maxLines = 2,
            )
            problem?.let { CarLabel(stringResource(it), 14.sp, colors.text, maxLines = 3) }
            PillButton(stringResource(if (area == OfflineArea.EGYPT) R.string.offline_map_download_egypt else R.string.offline_map_download_cairo), primary = true) {
                if (starting) return@PillButton
                if (OfflineMap.mustWait(context)) {
                    problem = R.string.offline_map_need_wifi
                    return@PillButton
                }
                starting = true
                problem = null
                scope.launch {
                    if (!OfflineMap.download(context, area, zoom)) problem = R.string.offline_map_not_started
                    starting = false
                }
            }
            return@Column
        }
        region ?: return@Column
        val percent = if (region.requiredResources > 0) (100 * region.doneResources / region.requiredResources).toInt().coerceIn(0, 100) else 0
        val line = when {
            region.complete -> stringResource(R.string.offline_map_done, size(region.bytes))
            region.problem == OfflineMap.Problem.TOO_BIG -> stringResource(R.string.offline_map_too_big)
            region.problem == OfflineMap.Problem.NO_WIFI -> stringResource(R.string.offline_map_waiting_wifi)
            region.problem == OfflineMap.Problem.FAILED -> stringResource(R.string.offline_map_failed)
            region.downloading -> stringResource(R.string.offline_map_progress, percent, size(region.bytes))
            else -> stringResource(R.string.offline_map_paused, size(region.bytes))
        }
        CarLabel(line, 14.sp, colors.text, maxLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!region.complete && !region.downloading && region.problem != OfflineMap.Problem.TOO_BIG) {
                PillButton(stringResource(R.string.offline_map_resume), primary = true) { OfflineMap.start(context, region.id) }
            }
            PillButton(stringResource(R.string.offline_map_delete), primary = false) { OfflineMap.delete(context, region.id) }
        }
    }
}

/** The areas kept, for the settings home. */
@Composable
fun offlineMapSummary(): String {
    val context = LocalContext.current
    LaunchedEffect(Unit) { OfflineMap.init(context) }
    val regions by OfflineMap.regions.collectAsStateWithLifecycle()
    if (regions.isEmpty()) return stringResource(R.string.offline_map_none)
    return regions.map {
        stringResource(when (it.area) { OfflineArea.EGYPT -> R.string.offline_map_egypt; OfflineArea.CAIRO_GIZA -> R.string.offline_map_cairo; null -> R.string.offline_map_other })
    }.joinToString(", ")
}

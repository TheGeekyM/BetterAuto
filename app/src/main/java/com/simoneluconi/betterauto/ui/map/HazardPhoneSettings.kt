package com.simoneluconi.betterauto.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.PillButton
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.hazards.HazardKind
import com.simoneluconi.betterauto.map.hazards.HazardStore
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import kotlinx.coroutines.delay

/**
 * Phone-only, inside its settings section: the driver's own bump and pothole reports ([HazardStore]), how many of each,
 * and "clear all" (a second tap to confirm). Nothing to export: they stay on the phone.
 */
@Composable
fun HazardPhoneSettings() {
    val colors = LocalCarColors.current
    val context = LocalContext.current
    LaunchedEffect(Unit) { HazardStore.init(context) }
    val hazards by HazardStore.hazards.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(confirm) {
        if (confirm) {
            delay(CONFIRM_MS)
            confirm = false
        }
    }
    if (hazards.isEmpty()) {
        CarLabel(stringResource(R.string.hazards_phone_none), 16.sp, colors.text, maxLines = 3)
        return
    }
    CarLabel(
        stringResource(
            R.string.hazards_phone_counts,
            hazards.count { it.kind == HazardKind.BUMP }, hazards.count { it.kind == HazardKind.POTHOLE }, hazards.count { it.kind == HazardKind.OTHER },
        ),
        16.sp, colors.text, weight = FontWeight.Bold, maxLines = 2,
    )
    PillButton(stringResource(if (confirm) R.string.hazards_phone_clear_confirm else R.string.hazards_phone_clear), primary = confirm) {
        if (confirm) {
            HazardStore.clear(context)
            confirm = false
        } else {
            confirm = true
        }
    }
}

/** How many reports are kept, for the settings home. */
@Composable
fun hazardSummary(): String {
    val context = LocalContext.current
    LaunchedEffect(Unit) { HazardStore.init(context) }
    val hazards by HazardStore.hazards.collectAsStateWithLifecycle()
    return stringResource(R.string.hazards_phone_summary, hazards.size)
}

private const val CONFIRM_MS = 5_000L

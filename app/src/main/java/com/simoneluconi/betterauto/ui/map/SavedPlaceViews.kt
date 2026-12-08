package com.simoneluconi.betterauto.ui.map

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.map.distanceM
import com.simoneluconi.betterauto.map.nav.Destination
import com.simoneluconi.betterauto.map.nav.Destinations
import com.simoneluconi.betterauto.map.nav.SavedPlace
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import kotlinx.coroutines.delay

/**
 * "Save as Home" and "Save as Work" for [place] (the destination panel's trip, the arrival card), side by side. The
 * one [place] already is shows as such, in the accent, and does nothing; replacing another saved place asks first
 * (a second press within a few seconds, as the panel's rows that end something).
 */
@Composable
internal fun SaveAsRow(place: Destination, modifier: Modifier = Modifier, height: Dp = 52.dp) {
    val context = LocalContext.current
    // The arrival card may come before anything else opened the store: saved only in memory otherwise
    remember { Destinations.init(context) }
    val saved by Destinations.saved.collectAsStateWithLifecycle()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        for (kind in SavedPlace.entries) {
            val current = saved[kind]
            val isThis = current != null && distanceM(current.latitude, current.longitude, place.latitude, place.longitude) < SAME_M
            SaveAsPill(kind, isThis, replaces = current != null && !isThis, height, Modifier.weight(1f)) {
                Destinations.save(kind, place)
                EventLog.log("Map: ${kind.name.lowercase()} saved")
            }
        }
    }
}

@Composable
private fun SaveAsPill(kind: SavedPlace, isThis: Boolean, replaces: Boolean, height: Dp, modifier: Modifier, onSave: () -> Unit) {
    val colors = LocalCarColors.current
    val shape = RoundedCornerShape(50)
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(asking) {
        if (asking) {
            delay(CONFIRM_MS)
            asking = false
        }
    }
    val label = stringResource(
        when {
            isThis -> if (kind == SavedPlace.HOME) R.string.nav_saved_as_home else R.string.nav_saved_as_work
            asking -> R.string.nav_save_replace
            else -> if (kind == SavedPlace.HOME) R.string.nav_save_as_home else R.string.nav_save_as_work
        },
    )
    val lit = isThis || asking
    Row(
        modifier
            .carClickable(shape, label) {
                when {
                    isThis -> Unit
                    replaces && !asking -> asking = true
                    else -> {
                        asking = false
                        onSave()
                    }
                }
            }
            .background(if (lit) colors.accent else colors.surface2, shape)
            .height(height)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        val ink = if (lit) colors.onAccent else colors.text
        CarIcon(if (kind == SavedPlace.HOME) CarIcons.Home else CarIcons.Work, ink, Modifier.size(22.dp))
        CarLabel(label, 17.sp, ink, weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true)
    }
}

private const val CONFIRM_MS = 4_000L
/** The same place, whatever it was called (as the recents count it). */
private const val SAME_M = 50.0

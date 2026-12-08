package com.simoneluconi.betterauto.history

import com.simoneluconi.betterauto.ui.theme.glassKey
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.PillButton
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.carcare.CarCare
import com.simoneluconi.betterauto.carcare.CareStore
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.carClickable
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import java.time.LocalDate
import java.time.ZoneId

/**
 * The phone app's "My days" card: today's places in a line; opened, a day's timeline (each stay with its times and
 * name, a tap shows it in the maps app), the km driven, a day earlier or later, and "Clear history". Opening a day is
 * when the geocoder may name the places the phone has no name for. Shown while the history is on or still holds
 * something, so it can always be cleared. In the car only the day's places, on "My car" while the car stands
 * (`ui/vehicle/MyCarScreen`), never the geocoder.
 */
@Composable
fun HistoryCard() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    LaunchedEffect(Unit) {
        VisitStore.init(context)
        CareStore.init(context)
    }
    val keep by LauncherSettings.get(context).historyKeep.collectAsStateWithLifecycle()
    val visits by VisitStore.visits.collectAsStateWithLifecycle()
    val trips by CareStore.trips.collectAsStateWithLifecycle()
    if (keep == HistoryKeep.OFF && visits.isEmpty()) return
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    var open by rememberSaveable { mutableStateOf(false) }
    var back by rememberSaveable { mutableStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    val date = today.minusDays(back.toLong())
    val now = System.currentTimeMillis()
    val home = remember(visits) { VisitPlaces.home(visits) }
    val known = remember(visits) { VisitPlaces.known(context) }
    fun name(v: Visit) = VisitPlaces.label(context.resources, PlaceNames.pick(v, home, known))
    val stays = VisitDays.day(visits, date, zone, now)
    // Only for the day being looked at, and only while it is open
    LaunchedEffect(open, date, stays.size) {
        if (open && stays.isNotEmpty()) VisitPlaces.lookUp(context, stays.map { it.visit }, home, known)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().carClickable(RoundedCornerShape(18.dp), stringResource(R.string.history_card_title)) { open = !open },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(44.dp).glassKey(CircleShape), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.Map, colors.text, Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CarLabel(stringResource(R.string.history_card_title), 18.sp, colors.text, weight = FontWeight.Bold)
                val line = when {
                    keep == HistoryKeep.OFF -> stringResource(R.string.history_card_off)
                    open -> stringResource(R.string.history_card_note)
                    else -> VisitDays.day(visits, today, zone, now).joinToString(" → ") { name(it.visit) }
                        .ifEmpty { stringResource(R.string.history_card_none_today) }
                }
                CarLabel(line, 14.sp, colors.text2, maxLines = if (open) 4 else 2)
            }
            CarIcon(CarIcons.Chevron, colors.text2, Modifier.size(22.dp).rotate(if (open) 270f else 90f))
        }
        if (open) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(stringResource(R.string.option_day_earlier), primary = false) { back++ }
                CarLabel(
                    dayLabel(context, date, today), 16.sp, colors.text, weight = FontWeight.Bold, maxLines = 1, shrinkToFit = true,
                    modifier = Modifier.weight(1f),
                )
                if (back > 0) PillButton(stringResource(R.string.option_day_later), primary = false) { back-- }
            }
            val day = VisitDays.bounds(date, zone)
            val km = trips.filter { it.start in day }.sumOf { it.km }
            if (km > 0) {
                CarLabel(stringResource(R.string.history_card_km, CarCare.distance(context, km, AppLocales.formats(context), voice = false)), 15.sp, colors.text2)
            }
            if (stays.isEmpty()) {
                CarLabel(stringResource(R.string.history_card_none), 15.sp, colors.text2, maxLines = 2)
            }
            stays.forEachIndexed { i, s ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
                StayRow(context, s, name(s.visit))
            }
            if (visits.isNotEmpty()) {
                PillButton(stringResource(if (clearing) R.string.history_clear_confirm else R.string.history_clear), primary = false) {
                    if (!clearing) {
                        clearing = true
                    } else {
                        VisitStore.clear()
                        clearing = false
                        EventLog.log("History: cleared")
                    }
                }
            }
        }
    }
}

@Composable
private fun StayRow(context: Context, s: DayStay, name: String) {
    val colors = LocalCarColors.current
    fun t(at: Long) = DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_TIME)
    val from = s.from
    val to = s.to
    val time = when {
        s.open && from != null -> stringResource(R.string.history_card_since, t(from))
        from != null && to != null -> "${t(from)} – ${t(to)}"
        from != null -> t(from)
        to != null -> stringResource(R.string.history_card_until, t(to))
        else -> ""
    }
    Column(
        Modifier.fillMaxWidth().carClickable(RoundedCornerShape(14.dp), name) {
            val v = s.visit
            val uri = Uri.parse("geo:${v.latitude},${v.longitude}?q=${v.latitude},${v.longitude}(${Uri.encode(name)})")
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { EventLog.log("History: no maps app") }
        }.padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        CarLabel(time, 14.sp, colors.text2, tabularNumbers = true)
        CarLabel(name, 16.sp, colors.text, weight = FontWeight.Bold, maxLines = 2)
    }
}

private fun dayLabel(context: Context, date: LocalDate, today: LocalDate): String = when (today.toEpochDay() - date.toEpochDay()) {
    0L -> context.getString(R.string.history_today)
    1L -> context.getString(R.string.history_yesterday)
    else -> DateUtils.formatDateTime(
        context, date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL,
    )
}

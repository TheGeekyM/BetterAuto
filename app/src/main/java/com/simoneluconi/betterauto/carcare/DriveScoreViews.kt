package com.simoneluconi.betterauto.carcare

import com.simoneluconi.betterauto.ui.theme.glassKey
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import java.time.ZoneId

/**
 * The phone app's "Driving score" card, beside "Trips & fuel": this week's score (weighted by distance), the change
 * from last week, the harsh brakes and accelerations, the minutes over the limit and idling, and one or two tips for
 * the week's weakest area. Hidden with the trip log off.
 */
@Composable
fun DrivingScoreCard() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    LaunchedEffect(Unit) { CareStore.init(context) }
    val on by LauncherSettings.get(context).careTrips.collectAsStateWithLifecycle()
    val trips by CareStore.trips.collectAsStateWithLifecycle()
    if (!on) return
    val locale = AppLocales.formats(context)
    val firstDay = remember { CarCare.firstDayOfWeek(context) }
    val (week, before) = remember(trips) { DriveScore.weeks(trips, System.currentTimeMillis(), ZoneId.systemDefault(), firstDay) }
    Column(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).glassKey(CircleShape), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.Gauge, colors.text, Modifier.size(22.dp))
            }
            CarLabel(stringResource(R.string.care_score_title), 18.sp, colors.text, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        val score = week.score
        if (score == null) {
            CarLabel(stringResource(R.string.care_score_empty), 15.sp, colors.text2, maxLines = 4)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CarLabel(String.format(locale, "%d", score), 40.sp, if (score < 60) WarningAmber else colors.accent, weight = FontWeight.ExtraBold, tabularNumbers = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CarLabel(stringResource(R.string.care_period_week), 15.sp, colors.text2, weight = FontWeight.Bold)
                val trend = DriveScore.trend(week, before)
                val text = when {
                    trend == null -> stringResource(R.string.care_score_trend_none)
                    trend > 0 -> stringResource(R.string.care_score_trend_up, String.format(locale, "%d", trend))
                    trend < 0 -> stringResource(R.string.care_score_trend_down, String.format(locale, "%d", -trend))
                    else -> stringResource(R.string.care_score_trend_same)
                }
                CarLabel(text, 15.sp, colors.text, weight = FontWeight.Bold, tabularNumbers = true, maxLines = 2)
            }
        }
        val s = week.stats
        val minutes = { ms: Long -> context.getString(R.string.care_score_minutes, String.format(locale, "%d", DriveScoring.minutes(ms))) }
        val rows = listOf(
            stringResource(R.string.care_score_brakes_label) to String.format(locale, "%d", s.harshBrakes),
            stringResource(R.string.care_score_accels_label) to String.format(locale, "%d", s.harshAccels),
            // Not known (no road with a known limit driven, no rpm from the car) is not zero
            stringResource(R.string.care_score_speeding_label) to (if (s.limitMs > 0) minutes(s.overMs) else "–"),
            stringResource(R.string.care_score_idling_label) to (s.idleMs?.let { minutes(it) } ?: "–"),
        )
        Column(Modifier.fillMaxWidth().background(colors.surface2, RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 4.dp)) {
            rows.forEachIndexed { i, (label, value) ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CarLabel(label, 15.sp, colors.text2, modifier = Modifier.weight(1f))
                    CarLabel(value, 16.sp, colors.text, weight = FontWeight.Bold, tabularNumbers = true)
                }
            }
        }
        CarLabel(stringResource(R.string.care_score_tips), 15.sp, colors.text2, weight = FontWeight.Bold)
        for (tip in DriveScore.tips(week.result)) {
            CarLabel("• " + DriveScoring.tipText(context.resources, tip), 15.sp, colors.text, maxLines = 3)
        }
        CarLabel(stringResource(R.string.care_score_note), 13.sp, colors.text2, maxLines = 3)
    }
}

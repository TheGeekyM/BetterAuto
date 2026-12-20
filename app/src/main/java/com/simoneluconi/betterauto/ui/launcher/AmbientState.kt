package com.simoneluconi.betterauto.ui.launcher

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import com.simoneluconi.betterauto.car.CarState
import com.simoneluconi.betterauto.settings.ThemeMode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.EventLog
import com.simoneluconi.betterauto.prayer.Prayer
import com.simoneluconi.betterauto.prayer.PrayerPlace
import com.simoneluconi.betterauto.prayer.Ramadan
import com.simoneluconi.betterauto.prayer.prayerDay
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.theme.AmbientLook
import com.simoneluconi.betterauto.ui.theme.AmbientRules
import com.simoneluconi.betterauto.ui.theme.AmbientTheme
import com.simoneluconi.betterauto.ui.theme.CarTheme
import com.simoneluconi.betterauto.ui.theme.SunDay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * The car's theme with the ambient accent ("Ambient theme" setting). The look is worked out here, on its own
 * [AmbientRules.STEP_SECONDS] step, so only this recomposes when it changes (and `CarTheme` fades it once).
 */
@Composable
fun AmbientCarTheme(settings: LauncherSettings, night: Boolean, content: @Composable () -> Unit) {
    CarTheme(night = night, ambient = rememberAmbientLook(settings), content = content)
}

/** The look for now, recomputed at each step and whenever a setting it depends on changes. */
@Composable
private fun rememberAmbientLook(settings: LauncherSettings): AmbientLook {
    val context = LocalContext.current.applicationContext
    val mode by settings.ambientTheme.collectAsStateWithLifecycle()
    val offset by settings.ramadanOffset.collectAsStateWithLifecycle()
    val method by settings.prayerMethod.collectAsStateWithLifecycle()
    val city by settings.prayerCity.collectAsStateWithLifecycle()
    val look by produceState(AmbientLook.Off, mode, offset, method, city) {
        if (mode == AmbientTheme.OFF) {
            value = AmbientLook.Off
            return@produceState
        }
        var logged: Pair<Boolean, Boolean>? = null
        while (true) {
            val next = withContext(Dispatchers.Default) { AmbientClock.lookAt(context, settings, mode, ZonedDateTime.now()) }
            // The same look again sets nothing: a state only notifies a change
            value = next
            // Logged when it turns on or off, not at every step
            val kind = next.ramadan to (next.accent != null)
            if (kind != logged) {
                EventLog.log("Ambient: ${mode.name.lowercase()}, ramadan ${next.ramadan}, accent ${if (next.accent == null) "own" else "ambient"}")
                logged = kind
            }
            val stepMs = AmbientRules.STEP_SECONDS * 1000
            delay(stepMs - System.currentTimeMillis() % stepMs + 500)
        }
    }
    return look
}

/**
 * Whether the sun is down where the car is, checked at each step; null until known or when the place gives no sun
 * times. The "Auto" theme falls back on it when the car sends no night signal (the preview on the phone).
 */
/**
 * Whether the screens are dark, by the Theme setting, on the car's screen and the phone's alike: Night and Day as
 * set; Auto the car's own signal first, without the car the sun where we are, then the phone's dark mode.
 */
@Composable
fun rememberThemeNight(settings: LauncherSettings): Boolean {
    val mode by settings.themeMode.collectAsStateWithLifecycle()
    val carNight by CarState.nightMode.collectAsStateWithLifecycle()
    val sunNight = rememberSunNight(settings)
    val systemDark = isSystemInDarkTheme()
    return when (mode) {
        ThemeMode.AUTO -> carNight ?: sunNight ?: systemDark
        ThemeMode.DAY -> false
        ThemeMode.NIGHT -> true
    }
}

@Composable
fun rememberSunNight(settings: LauncherSettings): Boolean? {
    val context = LocalContext.current.applicationContext
    val method by settings.prayerMethod.collectAsStateWithLifecycle()
    val city by settings.prayerCity.collectAsStateWithLifecycle()
    // Known for the first frame (the sun's times are a few sums): started on "unknown", the phone's light theme showed
    // and faded to dark a moment later
    val first = remember(method, city) { runCatching { AmbientClock.nightAt(context, settings, ZonedDateTime.now()) }.getOrNull() }
    val night by produceState(first, method, city) {
        while (true) {
            value = withContext(Dispatchers.Default) { AmbientClock.nightAt(context, settings, ZonedDateTime.now()) }
            val stepMs = AmbientRules.STEP_SECONDS * 1000
            delay(stepMs - System.currentTimeMillis() % stepMs + 500)
        }
    }
    return night
}

/** The ambient look at a moment, from the prayer times' sun at the car's place. */
internal object AmbientClock {
    fun lookAt(context: Context, settings: LauncherSettings, mode: AmbientTheme, now: ZonedDateTime): AmbientLook {
        val today = now.toLocalDate()
        val ramadan = mode.followsRamadan && Ramadan.isRamadan(today, settings.ramadanOffset.value)
        val sun = runCatching { sunDay(context, settings, today) }.getOrNull()
        return AmbientRules.look(mode, AmbientRules.step(now.toEpochSecond()), sun, ramadan)
    }

    fun nightAt(context: Context, settings: LauncherSettings, now: ZonedDateTime): Boolean? =
        runCatching { sunDay(context, settings, now.toLocalDate()) }.getOrNull()?.let { AmbientRules.night(now.toEpochSecond(), it) }

    private fun sunDay(context: Context, settings: LauncherSettings, date: LocalDate): SunDay? {
        val day = prayerDay(date, PrayerPlace.of(context, settings), settings)
        val sunrise = day[Prayer.SUNRISE] ?: return null
        val maghrib = day[Prayer.MAGHRIB] ?: return null
        return SunDay(day[Prayer.FAJR]?.toEpochSecond(), sunrise.toEpochSecond(), maghrib.toEpochSecond(), day[Prayer.ISHA]?.toEpochSecond())
    }
}
